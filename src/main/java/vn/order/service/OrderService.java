package vn.order.service;

import vn.order.OrderPlugin;
import vn.order.db.DatabaseManager;
import vn.order.db.OrderSql;
import vn.order.db.Payout;
import vn.order.util.MoneyUtil;
import vn.order.util.Text;
import vn.order.model.CollectedItemRecord;
import vn.order.model.OrderCategory;
import vn.order.model.OrderRecord;
import vn.order.model.OrderSort;
import vn.order.util.ItemSerializer;
import vn.order.util.ItemUtil;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import vn.order.util.SchedulerUtil;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

public final class OrderService {

    private final OrderPlugin plugin;
    private final DatabaseManager databaseManager;
    private SchedulerUtil.TaskHandle housekeeping;
    private SchedulerUtil.TaskHandle payments;
    private final AtomicBoolean draining = new AtomicBoolean();
    private record PayoutAttempt(Payout payment, long claimedAt) {}
    private final ConcurrentHashMap<PayoutAttempt, Boolean> payoutResults = new ConcurrentHashMap<>();

    public OrderService(OrderPlugin plugin, DatabaseManager databaseManager) {
        this.plugin = plugin;
        this.databaseManager = databaseManager;
    }

    public void startHousekeeping() {
        payments=SchedulerUtil.runAsyncTimer(plugin,this::drain,10,20);
        housekeeping = SchedulerUtil.runAsyncTimer(plugin, () -> {
            if (plugin.isOrderSystemAvailable()) purgeExpiredOrders().exceptionally(error -> {
                plugin.getLogger().log(java.util.logging.Level.SEVERE, "Lỗi dọn đơn hết hạn", error);
                return null;
            });
        }, 20L * 60L, 20L * 300L);
    }

    public void shutdown() {
        if(payments!=null)payments.cancel();
        if (housekeeping != null) housekeeping.cancel();
    }

    public CompletableFuture<List<OrderRecord>> listActiveOrders(String search, OrderCategory category, OrderSort sort) {
        return databaseManager.executeAsync(connection -> {
            List<OrderRecord> list = new ArrayList<>();
            long now = System.currentTimeMillis();
            String normalizedSearch = search == null ? null : search.toLowerCase(Locale.ROOT).trim();
            String sql = "SELECT * FROM orders WHERE delete_at>? AND completed=0 AND expires_at>?";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, now);
                ps.setLong(2, now);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        OrderRecord record = map(rs);
                        if (category != null && category != OrderCategory.ALL && !record.category().equalsIgnoreCase(category.display())) continue;
                        if (normalizedSearch != null && !normalizedSearch.isBlank()) {
                            boolean itemMatch = record.searchKey().contains(normalizedSearch);
                            boolean ownerMatch = record.ownerName() != null && record.ownerName().toLowerCase(Locale.ROOT).contains(normalizedSearch);
                            if (!itemMatch && !ownerMatch) continue;
                        }
                        list.add(record);
                    }
                }
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
            return sort(list, sort);
        });
    }

    public CompletableFuture<List<OrderRecord>> listPlayerOrders(UUID uniqueId) {
        return databaseManager.executeAsync(connection -> {
            List<OrderRecord> list = new ArrayList<>();
            String sql = "SELECT * FROM orders WHERE owner_uuid=? AND delete_at>? AND (completed=0 OR EXISTS (SELECT 1 FROM order_items oi WHERE oi.order_id=orders.id)) ORDER BY created_at DESC";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, uniqueId.toString());
                ps.setLong(2, System.currentTimeMillis());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        list.add(map(rs));
                    }
                }
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
            return list;
        });
    }

    public CompletableFuture<Integer> countOpenOrders(UUID uniqueId) {
        return databaseManager.executeAsync(connection -> {
            long now = System.currentTimeMillis();
            try (PreparedStatement ps = connection.prepareStatement("SELECT COUNT(*) AS total FROM orders WHERE owner_uuid=? AND completed=0 AND expires_at>? AND delete_at>?")) {
                ps.setString(1, uniqueId.toString());
                ps.setLong(2, now);
                ps.setLong(3, now);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return rs.getInt("total");
                }
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
            return 0;
        });
    }

    public CompletableFuture<OrderRecord> getOrder(long orderId) {
        return databaseManager.executeAsync(connection -> {
            try (PreparedStatement ps = connection.prepareStatement("SELECT * FROM orders WHERE id=?")) {
                ps.setLong(1, orderId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return map(rs);
                }
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
            return null;
        });
    }

    public CompletableFuture<Boolean> createOrder(Player player, ItemStack item, long amount, double priceEach) {
        UUID ownerId = player.getUniqueId();
        String ownerName = player.getName();
        return databaseManager.executeAsync(connection -> {
            long now = System.currentTimeMillis();
            int expireDays = plugin.getConfigRegistry().get("config.yml").getInt("order.expire-days", 7);
            int deleteDays = plugin.getConfigRegistry().get("config.yml").getInt("order.delete-after-completed-days", 60);
            try (PreparedStatement ps = connection.prepareStatement("INSERT INTO orders(owner_uuid, owner_name, item_base64, material_key, search_key, category, price_each, total_amount, delivered_amount, created_at, expires_at, delete_at, completed) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                connection.setAutoCommit(false);
                ps.setString(1, ownerId.toString());
                ps.setString(2, ownerName);
                ps.setString(3, ItemSerializer.serialize(item));
                ps.setString(4, item.getType().name());
                ps.setString(5, buildSearchKey(item));
                ps.setString(6, ItemUtil.categoryOf(item.getType()).display());
                ps.setDouble(7, priceEach);
                ps.setLong(8, amount);
                ps.setLong(9, 0L);
                ps.setLong(10, now);
                ps.setLong(11, now + expireDays * 24L * 60L * 60L * 1000L);
                ps.setLong(12, now + deleteDays * 24L * 60L * 60L * 1000L);
                ps.setInt(13, 0);
                ps.executeUpdate();
                try {
                    connection.commit();
                } catch (java.sql.SQLException error) {
                    throw new UncertainCommit("Chưa rõ kết quả tạo đơn của " + ownerId + " lúc " + now, error);
                }
                return true;
            } catch (Exception exception) {
                try { if (!connection.getAutoCommit()) connection.rollback(); }
                catch (java.sql.SQLException rollback) { exception.addSuppressed(rollback); }
                throw new IllegalStateException(exception);
            }
        });
    }

    public CompletableFuture<Boolean> cancelOrder(OrderRecord order) {
        return databaseManager.executeAsync(connection -> {
            long now = System.currentTimeMillis();
            int deleteDays = plugin.getConfigRegistry().get("config.yml").getInt("order.delete-after-completed-days", 60);
            try (PreparedStatement ps = connection.prepareStatement("UPDATE orders SET total_amount=delivered_amount, completed=1, expires_at=?, delete_at=? WHERE id=? AND completed=0 AND owner_uuid=? AND delivered_amount=? AND total_amount=?")) {
                connection.setAutoCommit(false);
                ps.setLong(1, now);
                ps.setLong(2, now + deleteDays * 24L * 60L * 60L * 1000L);
                ps.setLong(3,order.id());ps.setString(4,order.ownerUuid());ps.setLong(5,order.deliveredAmount());ps.setLong(6,order.totalAmount());
                if(ps.executeUpdate()!=1){connection.rollback();return false;}
                long refund = Payout.remainingCents(order.priceEach(), order.requestedAmount());
                if (refund > 0) {
                    new Payout(UUID.randomUUID(), UUID.fromString(order.ownerUuid()), refund, order.id()).enqueue(connection, now);
                }
                connection.commit();return true;
            } catch (Exception exception) {
                try{connection.rollback();}catch(java.sql.SQLException rollback){exception.addSuppressed(rollback);}
                throw new IllegalStateException(exception);
            }
        });
    }

    public CompletableFuture<List<CollectedItemRecord>> loadCollectedItems(long orderId) {
        return databaseManager.executeAsync(connection -> {
            List<CollectedItemRecord> items = new ArrayList<>();
            try (PreparedStatement ps = connection.prepareStatement("SELECT * FROM order_items WHERE order_id=? ORDER BY id ASC")) {
                ps.setLong(1, orderId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        items.add(new CollectedItemRecord(rs.getLong("id"), rs.getLong("order_id"), rs.getString("item_base64"), rs.getLong("created_at")));
                    }
                }
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
            return items;
        });
    }

    public record Delivery(long amount, boolean completed) {}

    public static final class UncertainCommit extends IllegalStateException {
        private UncertainCommit(String message, Throwable cause) {
            super(message, cause);
        }

        public static boolean happened(Throwable error) {
            for (Throwable cause = error; cause != null; cause = cause.getCause()) {
                if (cause instanceof UncertainCommit) return true;
            }
            return false;
        }
    }

    public CompletableFuture<Delivery> deliver(OrderRecord order,UUID courier,List<ItemStack> deliverables,long delay) {
        long orderId=order.id();
        if(courier.toString().equals(order.ownerUuid()))return CompletableFuture.completedFuture(new Delivery(0, false));
        return databaseManager.executeAsync(connection -> {
            long delivered = deliverables.stream().mapToLong(ItemStack::getAmount).sum();
            UUID payoutId = UUID.randomUUID();
            try {
                connection.setAutoCommit(false);
                try (PreparedStatement addItem = connection.prepareStatement("INSERT INTO order_items(order_id, item_base64, created_at) VALUES(?,?,?)");
                     PreparedStatement remaining = connection.prepareStatement("SELECT total_amount-delivered_amount FROM orders WHERE id=?")) {
                    long now = System.currentTimeMillis();
                    if (!OrderSql.reserve(connection, orderId, delivered, now)) {
                        connection.rollback();
                        return new Delivery(0, false);
                    }
                    for (ItemStack stack : deliverables) {
                        addItem.setLong(1, orderId);
                        addItem.setString(2, ItemSerializer.serialize(stack));
                        addItem.setLong(3, now);
                        addItem.addBatch();
                    }
                    addItem.executeBatch();
                    remaining.setLong(1, orderId);
                    long after;
                    try (ResultSet row = remaining.executeQuery()) {
                        if (!row.next()) throw new java.sql.SQLException("Order disappeared: " + orderId);
                        after = row.getLong(1);
                        long cents = Payout.remainingCents(order.priceEach(), after + delivered)
                                - Payout.remainingCents(order.priceEach(), after);
                        if (cents > 0) {
                            new Payout(payoutId, courier, cents, orderId).enqueue(connection, now + delay * 50L);
                        }
                    }
                    try {
                        connection.commit();
                    } catch (java.sql.SQLException error) {
                        throw new UncertainCommit("Đối soát giao hàng: đơn #" + orderId + ", người giao=" + courier
                                + ", số lượng=" + delivered + ", mã thanh toán=" + payoutId, error);
                    }
                    return new Delivery(delivered, after == 0);
                } catch (Exception exception) {
                    try { connection.rollback(); }
                    catch (java.sql.SQLException rollback) { exception.addSuppressed(rollback); }
                    throw exception;
                }
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        });
    }

    public CompletableFuture<Integer> countCollectedItems(long orderId) {
        return databaseManager.executeAsync(connection -> {
            try (PreparedStatement ps = connection.prepareStatement("SELECT COUNT(*) AS total FROM order_items WHERE order_id=?")) {
                ps.setLong(1, orderId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return rs.getInt("total");
                }
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
            return 0;
        });
    }

    public CompletableFuture<List<String>> take(long orderId, UUID owner, List<Long> ids) {
        return take(orderId,owner,ids,null);
    }
    public CompletableFuture<List<String>> take(long orderId, UUID owner, List<Long> ids,Payout payout) {
        return databaseManager.executeAsync(connection -> {
            try {
                return OrderSql.take(connection, orderId, owner, ids, payout, items -> {
                    if (payout == null) items.forEach(ItemSerializer::deserialize);
                });
            }
            catch(java.sql.SQLException ex){throw new IllegalStateException(ex);}
        });
    }

    public CompletableFuture<Void> purgeExpiredOrders() {
        return databaseManager.executeAsync(connection -> {
            long now = System.currentTimeMillis();
            try (PreparedStatement expire = connection.prepareStatement("SELECT * FROM orders WHERE completed=0 AND expires_at<=?");
                 PreparedStatement deleteOrderItems = connection.prepareStatement("DELETE FROM order_items WHERE order_id IN (SELECT id FROM orders WHERE completed=1 AND delete_at<=?)");
                 PreparedStatement deleteOrders = connection.prepareStatement("DELETE FROM orders WHERE completed=1 AND delete_at<=?")) {
                expire.setLong(1, now);
                try(var rows=expire.executeQuery()){
                    while(rows.next()){
                        var order=map(rows);
                        cancelOrder(order).exceptionally(error -> {
                            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Lỗi hoàn tiền đơn hết hạn #" + order.id(), error);
                            return false;
                        });
                    }
                }
                connection.setAutoCommit(false);
                deleteOrderItems.setLong(1, now);
                deleteOrderItems.executeUpdate();
                deleteOrders.setLong(1, now);
                deleteOrders.executeUpdate();
                connection.commit();
            } catch (Exception exception) {
                try { if (!connection.getAutoCommit()) connection.rollback(); }
                catch (java.sql.SQLException rollback) { exception.addSuppressed(rollback); }
                throw new IllegalStateException(exception);
            }
            return null;
        });
    }

    private void drain(){
        if (!plugin.isOrderSystemAvailable() || !plugin.isEnabled() || !draining.compareAndSet(false, true)) return;
        databaseManager.executeAsync(c->{
            try{
                long now=System.currentTimeMillis();
                for (var result : payoutResults.entrySet()) {
                    recordPayoutResult(c, result.getKey(), result.getValue());
                }
                for(Payout payment:Payout.due(c,now)){
                    if(!plugin.isEnabled())break;
                    if (!payment.claim(c, now)) continue;
                    try {
                        org.bukkit.Bukkit.getGlobalRegionScheduler().run(plugin, task -> pay(new PayoutAttempt(payment, now)));
                    } catch (org.bukkit.plugin.IllegalPluginAccessException disabled) {
                        payment.recordResult(c, now, false, now + 1);
                        break;
                    }
                }
                return true;
            }catch(java.sql.SQLException ex){throw new IllegalStateException(ex);}
        }).whenComplete((result, error) -> {
            draining.set(false);
            if (error != null) plugin.getLogger().log(java.util.logging.Level.SEVERE, "Lỗi lấy khoản chờ trả", error);
        });
    }

    public CompletableFuture<Void> queueCreationRefund(UUID owner, double value) {
        return databaseManager.submit(connection -> {
            try {
                new Payout(owner, value, 0).enqueue(connection, System.currentTimeMillis());
                return null;
            } catch (java.sql.SQLException error) {
                throw new IllegalStateException(error);
            }
        });
    }

    private void recordPayoutResult(java.sql.Connection connection, PayoutAttempt attempt, boolean paid) throws java.sql.SQLException {
        attempt.payment().recordResult(connection, attempt.claimedAt(), paid, System.currentTimeMillis() + 60_000L);
        payoutResults.remove(attempt, paid);
    }

    private void pay(PayoutAttempt attempt){
        Payout payment = attempt.payment();
        double value=payment.cents()/100.0;
        try{
            var result=plugin.getEconomy().depositPlayer(org.bukkit.Bukkit.getOfflinePlayer(payment.owner()),value);
            if(result.type==null)throw new IllegalStateException("Thiếu trạng thái Vault");
            boolean paid=result.transactionSuccess();
            payoutResults.put(attempt, paid);
            databaseManager.submit(c->{
                try {
                    Boolean pending = payoutResults.get(attempt);
                    if (pending != null) recordPayoutResult(c, attempt, pending);
                    return true;
                } catch(java.sql.SQLException ex){throw new IllegalStateException(ex);}
            }).exceptionally(ex->{plugin.getLogger().log(java.util.logging.Level.SEVERE,"Đối soát "+payment+" paid="+paid,ex);return false;});
            SchedulerUtil.runPlayer(plugin,payment.owner(),p->{
                Text.send(p,paid?"&a+$"+MoneyUtil.format(value):"&cChưa nhận được tiền. Sẽ thử lại sau 60 giây.");
                plugin.getSoundService().play(p,paid?"delivered":"fail");
            });
        }catch(RuntimeException ex){
            plugin.getLogger().log(java.util.logging.Level.SEVERE,"Vault chưa rõ kết quả, cần đối soát "+payment,ex);
        }
    }
    private List<OrderRecord> sort(List<OrderRecord> list, OrderSort sort) {
        OrderSort effective = sort == null ? OrderSort.MOST_PAID : sort;
        return switch (effective) {
            case MOST_DELIVERED -> list.stream().sorted((a, b) -> Long.compare(b.deliveredAmount(), a.deliveredAmount())).collect(Collectors.toList());
            case RECENTLY_LISTED -> list.stream().sorted((a, b) -> Long.compare(b.createdAt(), a.createdAt())).collect(Collectors.toList());
            case MOST_PAID -> list.stream().sorted((a,b)->Double.compare(b.totalAmount()*b.priceEach(),a.totalAmount()*a.priceEach())).toList();
            case MOST_MONEY_PER_ITEM -> list.stream().sorted((a, b) -> Double.compare(b.priceEach(), a.priceEach())).collect(Collectors.toList());
            case A_Z -> list.stream().sorted((a, b) -> a.materialKey().compareToIgnoreCase(b.materialKey())).collect(Collectors.toList());
            case Z_A -> list.stream().sorted((a, b) -> b.materialKey().compareToIgnoreCase(a.materialKey())).collect(Collectors.toList());
        };
    }

    private String buildSearchKey(ItemStack item) {
        StringBuilder builder = new StringBuilder(item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' '));
        builder.append(' ').append(ItemUtil.displayName(item).toLowerCase(Locale.ROOT));
        for (String enchant : ItemUtil.enchantLines(item)) {
            builder.append(' ').append(enchant.toLowerCase(Locale.ROOT));
        }
        return builder.toString();
    }

    private OrderRecord map(ResultSet rs) throws Exception {
        return new OrderRecord(
                rs.getLong("id"),
                rs.getString("owner_uuid"),
                rs.getString("owner_name"),
                rs.getString("item_base64"),
                rs.getString("material_key"),
                rs.getString("search_key"),
                rs.getString("category"),
                rs.getDouble("price_each"),
                rs.getLong("total_amount"),
                rs.getLong("delivered_amount"),
                rs.getLong("created_at"),
                rs.getLong("expires_at"),
                rs.getLong("delete_at"),
                rs.getInt("completed") == 1
        );
    }
}
