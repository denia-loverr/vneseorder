package vn.order.gui;

import vn.order.OrderPlugin;
import vn.order.model.CollectedItemRecord;
import vn.order.model.OrderCategory;
import vn.order.model.OrderRecord;
import vn.order.model.OrderSort;
import vn.order.service.OrderService;
import vn.order.service.InputService;
import vn.order.service.SoundService;
import vn.order.util.ItemSerializer;
import vn.order.util.ItemUtil;
import vn.order.util.MoneyUtil;
import vn.order.util.SchedulerUtil;
import vn.order.util.Text;
import vn.order.util.TimeUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public final class GuiManager {

    public static final List<OrderCategory> MAIN_FILTERS = List.of(OrderCategory.ALL, OrderCategory.BLOCKS, OrderCategory.TOOLS, OrderCategory.FOOD, OrderCategory.COMBAT, OrderCategory.POTIONS, OrderCategory.BOOKS, OrderCategory.INGREDIENTS, OrderCategory.UTILITIES);
    public static final List<OrderSort> MAIN_SORTS = List.of(OrderSort.MOST_PAID, OrderSort.MOST_DELIVERED, OrderSort.RECENTLY_LISTED, OrderSort.MOST_MONEY_PER_ITEM);
    public static final List<OrderSort> SELECT_SORTS = List.of(OrderSort.A_Z, OrderSort.Z_A);

    private final OrderPlugin plugin;
    private final OrderService orderService;
    private final InputService inputService;
    private final SoundService soundService;
    private final Map<UUID, OrderHolder.ViewState> lastMainState = new ConcurrentHashMap<>();
    private final Map<UUID, NewOrderDraft> drafts = new ConcurrentHashMap<>();
    private final Map<UUID, List<ItemStack>> stagedDeliveries = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> creating=ConcurrentHashMap.newKeySet();
    private final java.util.Set<UUID> suppressNextEscClose = ConcurrentHashMap.newKeySet();

    public GuiManager(OrderPlugin plugin, OrderService orderService, InputService inputService, SoundService soundService) {
        this.plugin = plugin;
        this.orderService = orderService;
        this.inputService = inputService;
        this.soundService = soundService;
    }

    public void invalidateCaches() {
    }

    public void shutdown() {
        stagedDeliveries.clear();
        drafts.clear();





    }

    public OrderHolder.ViewState lastMainState(Player player) {
        return lastMainState.getOrDefault(player.getUniqueId(), new OrderHolder.ViewState(0, null, OrderCategory.ALL, OrderSort.MOST_PAID, 0L, 0));
    }

    public void clearPlayer(UUID uniqueId) {
        stagedDeliveries.remove(uniqueId);
        lastMainState.remove(uniqueId);
        drafts.remove(uniqueId);







        suppressNextEscClose.remove(uniqueId);
    }

    public boolean consumeSuppressedEscClose(UUID uniqueId) {
        return suppressNextEscClose.remove(uniqueId);
    }

    private void openTrackedInventory(Player player, Inventory inventory) {
        if (!plugin.isOrderSystemAvailable()) {
            player.closeInventory();
            return;
        }
        if (player.getOpenInventory() != null && player.getOpenInventory().getTopInventory() != null
                && player.getOpenInventory().getTopInventory().getHolder() instanceof OrderHolder) {
            suppressNextEscClose.add(player.getUniqueId());
        }
        if(player.getOpenInventory().getTopInventory().getHolder(false) instanceof OrderHolder old &&
                (old.screen()==Screen.DELIVER_ITEMS||old.screen()==Screen.CONFIRM_DELIVERY)) {
            suppressNextEscClose.remove(player.getUniqueId());
            return;
        }
        player.openInventory(inventory);
    }

    public void closeOrderViewers() {
        for (Player online : Bukkit.getOnlinePlayers()) {
            SchedulerUtil.runPlayer(plugin, online, () -> {
                if (online.getOpenInventory() != null && online.getOpenInventory().getTopInventory() != null
                        && online.getOpenInventory().getTopInventory().getHolder() instanceof OrderHolder) {
                    online.closeInventory();
                }
            });
        }
    }

    public void openMain(Player player, OrderHolder.ViewState state, String sound) {
        lastMainState.put(player.getUniqueId(), state);
        orderService.listActiveOrders(state.search(), state.category(), state.sort()).thenAccept(orders -> SchedulerUtil.runPlayer(plugin, player, () -> {
            int page = Math.max(0, state.page());
            OrderHolder.ViewState resolved = state.withTotalEntries(orders.size());
            OrderHolder holder = new OrderHolder(Screen.MAIN, resolved);
            Inventory inventory = Bukkit.createInventory(holder, 54, Text.color(title("orders-main", "title", "%pages%", String.valueOf(page + 1))));
            List<Long> pageIds = new ArrayList<>();
            int start = page * 45;
            for (int i = 0; i < 45 && start + i < orders.size(); i++) {
                OrderRecord order = orders.get(start + i);
                inventory.setItem(i, buildMainOrderIcon(order));
                pageIds.add(order.id());
            }
            holder.setPageOrderIds(pageIds);
            inventory.setItem(47, button(Material.CAULDRON, "orders-main", "sort", sortLore(MAIN_SORTS, state.sort())));
            inventory.setItem(48, button(Material.HOPPER, "orders-main", "filter", categoryLore(state.category())));
            inventory.setItem(49, button(Material.MAP, "orders-main", "refresh", lore("orders-main", "refresh.lore")));
            inventory.setItem(50, button(Material.OAK_SIGN, "orders-main", "search", lore("orders-main", "search.lore")));
            inventory.setItem(51, button(Material.CHEST, "orders-main", "your-orders", lore("orders-main", "your-orders.lore")));
            applyPaging(inventory, page, orders.size(), "orders-main");
            openTrackedInventory(player, inventory);
            if (sound != null) soundService.play(player, sound);
        }));
    }

    public void openYourOrders(Player player) {
        openYourOrders(player, true);
    }

    public void openYourOrders(Player player, boolean playSound) {
        openYourOrders(player,playSound,0);
    }
    private void openYourOrders(Player player,boolean playSound,int requested) {
        orderService.listPlayerOrders(player.getUniqueId()).thenAccept(orders -> SchedulerUtil.runPlayer(plugin, player, () -> {
            int page=Math.clamp(requested,0,Math.max(0,(orders.size()-1)/45));
            OrderHolder holder = new OrderHolder(Screen.YOUR_ORDERS, new OrderHolder.ViewState(page, null, OrderCategory.ALL, OrderSort.MOST_PAID, 0L, orders.size()));
            Inventory inventory = Bukkit.createInventory(holder, 54, Text.color(title("your-orders", "title")+" (Page "+(page+1)+")"));
            int slot = 0;
            var visible=orders.stream().skip(page*45L).limit(45).toList();
            for (OrderRecord order : visible) {
                inventory.setItem(slot, buildOwnedOrderIcon(order));
                slot++;
            }
            inventory.setItem(49, button(Material.MAP, "your-orders", "new-order", lore("your-orders", "new-order.lore")));
            applyPaging(inventory,page,orders.size(),"orders-main");
            holder.setPageOrderIds(visible.stream().map(OrderRecord::id).toList());
            openTrackedInventory(player, inventory);
            if (playSound) soundService.play(player, "button-click");
        }));
    }

    public void openNewOrder(Player player) {
        openNewOrder(player, true);
    }

    public void openNewOrder(Player player, boolean playSound) {
        NewOrderDraft draft = drafts.computeIfAbsent(player.getUniqueId(), it -> new NewOrderDraft());
        OrderHolder holder = new OrderHolder(Screen.NEW_ORDER, new OrderHolder.ViewState(0, null, OrderCategory.ALL, OrderSort.A_Z, 0L, 0));
        holder.setSelectedItem(draft.item());
        holder.setSelectedAmount(draft.amount());
        holder.setSelectedPrice(draft.priceEach());
        Inventory inventory = Bukkit.createInventory(holder, 27, Text.color(title("new-order", "title")));
        inventory.setItem(10, button(Material.RED_STAINED_GLASS_PANE, "new-order", "cancel", lore("new-order", "cancel.lore")));
        ItemStack selected = draft.item() == null ? new ItemStack(Material.STONE) : draft.item().clone();
        Text.item(selected, name("new-order", "item.name"), loreReplace("new-order", "item.lore", "%selected%", draft.item() == null ? "Chưa chọn" : ItemUtil.displayName(draft.item())));
        inventory.setItem(12, selected);
        inventory.setItem(13, button(Material.CHEST, "new-order", "amount", loreReplace("new-order", "amount.lore", "%amount%", MoneyUtil.format(draft.amount()))));
        inventory.setItem(14, button(Material.EMERALD, "new-order", "price", loreReplace("new-order", "price.lore", "%price%", MoneyUtil.format(draft.priceEach()))));
        inventory.setItem(16, button(Material.LIME_STAINED_GLASS_PANE, "new-order", "confirm", loreReplace("new-order", "confirm.lore", "%total%", MoneyUtil.format(draft.amount() * draft.priceEach()))));
        openTrackedInventory(player, inventory);
        if (playSound) soundService.play(player, "button-click");
    }

    public void openSelectItem(Player player, OrderHolder.ViewState state) {
        openSelectItem(player, state, true);
    }

    public void openSelectItem(Player player, OrderHolder.ViewState state, boolean playSound) {
        List<Material> materials = Arrays.stream(Material.values())
                .filter(Material::isItem)
                .filter(material -> material != Material.AIR)
                .filter(material -> state.category() == OrderCategory.ALL || ItemUtil.categoryOf(material) == state.category())
                .filter(material -> state.search() == null || material.name().replace('_', ' ').toLowerCase(Locale.ROOT).contains(state.search().toLowerCase(Locale.ROOT)))
                .sorted(state.sort() == OrderSort.Z_A ? Comparator.comparing(Material::name).reversed() : Comparator.comparing(Material::name))
                .collect(Collectors.toList());
        OrderHolder holder = new OrderHolder(Screen.SELECT_ITEM, state.withTotalEntries(materials.size()));
        Inventory inventory = Bukkit.createInventory(holder, 54, Text.color(title("select-item", "title")+" (Page "+(state.page()+1)+")"));
        int start = state.page() * 45;
        List<Long> pageIds = new ArrayList<>();
        for (int i = 0; i < 45 && start + i < materials.size(); i++) {
            Material material = materials.get(start + i);
            inventory.setItem(i, Text.item(new ItemStack(material), "&f" + ItemUtil.displayName(new ItemStack(material)), List.of(Text.color("&fChọn vật phẩm"))));
            pageIds.add((long) material.ordinal());
        }
        holder.setPageOrderIds(pageIds);
        inventory.setItem(48, button(Material.CAULDRON, "select-item", "sort", sortLore(SELECT_SORTS, state.sort())));
        inventory.setItem(49, button(Material.HOPPER, "select-item", "filter", categoryLore(state.category())));
        inventory.setItem(50, button(Material.OAK_SIGN, "select-item", "search", lore("select-item", "search.lore")));
        applyPaging(inventory, state.page(), materials.size(), "select-item");
        openTrackedInventory(player, inventory);
        if (playSound) soundService.play(player, "button-click");
    }

    public void openEditOrder(Player player, OrderRecord order) {
        OrderHolder holder = new OrderHolder(Screen.EDIT_ORDER, new OrderHolder.ViewState(0, null, OrderCategory.ALL, OrderSort.MOST_PAID, order.id(), 0));
        Inventory inventory = Bukkit.createInventory(holder, 27, Text.color(title("edit-order", "title")));
        int[] fillers = {0, 1, 2, 9, 11, 18, 19, 20};
        for (int slot : fillers) inventory.setItem(slot, new ItemStack(Material.GRAY_STAINED_GLASS_PANE));
        inventory.setItem(10, buildOwnedOrderIcon(order));
        orderService.loadCollectedItems(order.id()).thenAccept(items -> SchedulerUtil.runPlayer(plugin, player, () -> {
            boolean cancellable = isOrderCancellable(order);
            int collectSlot = cancellable ? 15 : 13;
            if (items.isEmpty()) {
                inventory.setItem(collectSlot, Text.item(new ItemStack(Material.BARRIER), Text.color("&#FF0000ᴛʀốɴɢ"), List.of(Text.color("&fChưa có hàng để nhận"))));
            } else {
                inventory.setItem(collectSlot, button(Material.CHEST, "edit-order", "collect", collectPreviewLore(items)));
            }
            if (cancellable) {
                inventory.setItem(13, button(Material.RED_CONCRETE, "edit-order", "cancel-order", lore("edit-order", "cancel-order.lore")));
            }
            openTrackedInventory(player, inventory);
            soundService.play(player, "button-click");
        }));
    }

    public void openCollectItems(Player player, OrderRecord order, int page) {
        if(!order.ownerUuid().equals(player.getUniqueId().toString()))return;
        orderService.loadCollectedItems(order.id()).thenAccept(items -> SchedulerUtil.runPlayer(plugin, player, () -> {
            if(page>0 && page*45>=items.size()){openCollectItems(player,order,page-1);return;}
            OrderHolder holder = new OrderHolder(Screen.COLLECT_ITEMS, new OrderHolder.ViewState(page, null, OrderCategory.ALL, OrderSort.MOST_PAID, order.id(), items.size()));
            holder.order(order);
            Inventory inventory = Bukkit.createInventory(holder, 6 * 9, Text.color(title("collect-items", "title")+" (Page "+(page+1)+")"));
            int start = page * 45;
            List<Long> ids = new ArrayList<>();
            for (int i = 0; i < 45 && start + i < items.size(); i++) {
                CollectedItemRecord record = items.get(start + i);
                inventory.setItem(i, ItemSerializer.deserialize(record.itemBase64()));
                ids.add(record.id());
            }
            holder.setPageOrderIds(ids);
            for (int slot = 45; slot <= 53; slot++) inventory.setItem(slot, new ItemStack(Material.GRAY_STAINED_GLASS_PANE));
            inventory.setItem(49, button(Material.EMERALD, "collect-items", "sell-all", lore("collect-items", "sell-all.lore")));
            inventory.setItem(52, button(Material.DROPPER, "collect-items", "drop-loot", lore("collect-items", "drop-loot.lore")));
            if (page > 0) {
                inventory.setItem(45, Text.item(new ItemStack(Material.ARROW), name("collect-items", "previous-page.name"), lore("collect-items", "previous-page.lore")));
            }
            if ((page + 1) * 45 < items.size()) {
                inventory.setItem(53, Text.item(new ItemStack(Material.ARROW), name("collect-items", "next-page.name"), lore("collect-items", "next-page.lore")));
            }
            openTrackedInventory(player, inventory);
            soundService.play(player, "button-click");
        }));
    }

    public void openDeliverItems(Player player, OrderRecord order) {
        openDeliverItems(player, order, null);
    }

    public void openDeliverItems(Player player, OrderRecord order, List<ItemStack> prefills) {
        OrderHolder holder = new OrderHolder(Screen.DELIVER_ITEMS, lastMainState(player).withOrderId(order.id()));
        holder.order(order);
        Inventory inventory = Bukkit.createInventory(holder, 4 * 9, Text.color(title("deliver-items", "title")));
        if (prefills != null) {
            int slot = 0;
            for (ItemStack item : prefills) {
                if (slot >= 36) break;
                inventory.setItem(slot++, item);
            }
        }
        openTrackedInventory(player, inventory);
        soundService.play(player, "button-click");
    }

    public void openConfirmDelivery(Player player, OrderRecord order, List<ItemStack> deliverables) {
        long amount = deliverables.stream().mapToLong(ItemStack::getAmount).sum();
        OrderHolder holder = new OrderHolder(Screen.CONFIRM_DELIVERY, lastMainState(player).withOrderId(order.id()));
        holder.order(order);
        holder.setStagedDeliveryAmount(amount);
        Inventory inventory = Bukkit.createInventory(holder, 27, Text.color(title("confirm-delivery", "title")));
        inventory.setItem(11, button(Material.RED_STAINED_GLASS_PANE, "confirm-delivery", "cancel", lore("confirm-delivery", "cancel.lore")));
        ItemStack item = buildConfirmDeliveryIcon(order, amount);
        inventory.setItem(13, item);
        inventory.setItem(15, button(Material.LIME_STAINED_GLASS_PANE, "confirm-delivery", "confirm", loreReplace("confirm-delivery", "confirm.lore", "%total_earn%", MoneyUtil.format(order.priceEach() * amount))));


        openTrackedInventory(player, inventory);
        soundService.play(player, "button-click");
    }

    public void openCancelOrderConfirm(Player player, OrderRecord order) {
        OrderHolder holder = new OrderHolder(Screen.CANCEL_ORDER_CONFIRM, lastMainState(player).withOrderId(order.id()));
        Inventory inventory = Bukkit.createInventory(holder, 27, Text.color(title("cancel-order-confirm", "title")));
        inventory.setItem(11, button(Material.RED_STAINED_GLASS_PANE, "cancel-order-confirm", "cancel", lore("cancel-order-confirm", "cancel.lore")));
        inventory.setItem(13, buildOwnedOrderIcon(order));
        inventory.setItem(15, button(Material.LIME_STAINED_GLASS_PANE, "cancel-order-confirm", "confirm", lore("cancel-order-confirm", "confirm.lore")));
        openTrackedInventory(player, inventory);
        soundService.play(player, "button-click");
    }

    public boolean handleMainClick(Player player, OrderHolder holder, int rawSlot) {
        OrderHolder.ViewState state = holder.state();
        if (rawSlot == 45 && state.page() > 0) {
            openMain(player, state.withPage(state.page() - 1), "page-turn");
            return true;
        }
        if (rawSlot == 47) {
            int next = (MAIN_SORTS.indexOf(state.sort()) + 1) % MAIN_SORTS.size();
            openMain(player, state.withSort(MAIN_SORTS.get(next)), "button-click");
            return true;
        }
        if (rawSlot == 48) {
            int next = (MAIN_FILTERS.indexOf(state.category()) + 1) % MAIN_FILTERS.size();
            openMain(player, state.withCategory(MAIN_FILTERS.get(next)), "button-click");
            return true;
        }
        if (rawSlot == 49) {
            openMain(player, state, "refresh");
            return true;
        }
        if (rawSlot == 50) {
            player.closeInventory();
            inputService.openSearch(player, input -> openMain(player, state.withSearch(input.isBlank() ? null : input), null));
            return true;
        }
        if (rawSlot == 51) {
            openYourOrders(player);
            return true;
        }
        if (rawSlot == 53 && ((state.page() + 1) * 45) < state.totalEntries()) {
            openMain(player, state.withPage(state.page() + 1), "page-turn");
            return true;
        }
        if (rawSlot >= 0 && rawSlot < 45 && rawSlot < holder.pageOrderIds().size()) {
            long orderId = holder.pageOrderIds().get(rawSlot);
            orderService.getOrder(orderId).thenAccept(order -> SchedulerUtil.runPlayer(plugin, player, () -> {
                if (order == null) return;
                if (order.ownerUuid().equals(player.getUniqueId().toString())) openEditOrder(player, order);
                else openDeliverItems(player, order);
            }));
            return true;
        }
        return false;
    }

    public boolean handleYourOrdersClick(Player player, OrderHolder holder, int rawSlot) {
        if(rawSlot==45 || rawSlot==53){openYourOrders(player,true,holder.state().page()+(rawSlot==45?-1:1));return true;}
        if (rawSlot < 0 || rawSlot>=45 && rawSlot!=49) return false;
        if (rawSlot < holder.pageOrderIds().size()) {
            long orderId = holder.pageOrderIds().get(rawSlot);
            orderService.getOrder(orderId).thenAccept(order -> SchedulerUtil.runPlayer(plugin, player, () -> {
                if (order != null) openEditOrder(player, order);
            }));
            return true;
        }
        openNewOrder(player);
        return true;
    }

    public boolean handleNewOrderClick(Player player, int rawSlot) {
        NewOrderDraft draft = drafts.computeIfAbsent(player.getUniqueId(), it -> new NewOrderDraft());
        if (rawSlot == 10) {
            openYourOrders(player);
            return true;
        }
        if (rawSlot == 12) {
            openSelectItem(player, new OrderHolder.ViewState(0, null, OrderCategory.ALL, OrderSort.A_Z, 0L, 0));
            return true;
        }
        if (rawSlot == 13) {
            suppressNextEscClose.add(player.getUniqueId());
            player.closeInventory();
            inputService.openAmount(player, input -> {
                if(input.isBlank()){openNewOrder(player,false);return;}
                try {
                    long maxAmount = plugin.getConfigRegistry().get("config.yml").getLong("order.max-amount", 10_000_000L);
                    long amount = MoneyUtil.parseLong(input);
                    if(amount<=0 || amount>maxAmount)throw new IllegalArgumentException();
                    draft.setAmount(amount);
                } catch (Exception ignored) {
                    Text.send(player,"&cSố lượng không hợp lệ.");soundService.play(player,"fail");
                }
                openNewOrder(player, false);
            });
            return true;
        }
        if (rawSlot == 14) {
            suppressNextEscClose.add(player.getUniqueId());
            player.closeInventory();
            inputService.openPrice(player, input -> {
                if(input.isBlank()){openNewOrder(player,false);return;}
                try {
                    double unit=MoneyUtil.total(MoneyUtil.parse(input),1);
                    if(unit<=0)throw new IllegalArgumentException();
                    draft.setPriceEach(unit);
                } catch (Exception ignored) {
                    Text.send(player,"&cĐơn giá không hợp lệ.");soundService.play(player,"fail");
                }
                openNewOrder(player, false);
            });
            return true;
        }
        if (rawSlot == 16) {
            if (draft.item() == null || draft.amount() <= 0L || draft.priceEach() <= 0D) return true;
            if(!creating.add(player.getUniqueId()))return true;
            int maxOrders = getPlayerOrderLimit(player);
            if (maxOrders >= 0) {
                UUID owner = player.getUniqueId();
                Runnable release = () -> creating.remove(owner);
                Inventory menu = player.getOpenInventory().getTopInventory();
                orderService.countOpenOrders(owner).whenComplete((count, error) -> {
                    if (!plugin.isEnabled()) {
                        release.run();
                        return;
                    }
                    try {
                        if (player.getScheduler().run(plugin, task -> {
                            if (drafts.get(owner) != draft || player.getOpenInventory().getTopInventory() != menu) {
                                release.run();
                                return;
                            }
                            if (error != null || !plugin.isOrderSystemAvailable()) {
                                release.run();
                                operationFailed(player);
                                return;
                            }
                            if (count >= maxOrders) {
                                release.run();
                                Text.send(player, plugin.getConfigRegistry().messages().get("errors.order-limit"));
                                soundService.play(player, "fail");
                                return;
                            }
                            createDraftOrder(player, draft);
                        }, release) == null) release.run();
                    } catch (org.bukkit.plugin.IllegalPluginAccessException disabled) {
                        release.run();
                    }
                });
            } else {
                createDraftOrder(player, draft);
            }
            return true;
        }
        return false;
    }

    public boolean handleSelectItemClick(Player player, OrderHolder holder, int rawSlot, ItemStack clicked) {
        OrderHolder.ViewState state = holder.state();
        if (rawSlot == 45 && state.page() > 0) {
            openSelectItem(player, state.withPage(state.page() - 1));
            return true;
        }
        if (rawSlot == 48) {
            int next = (SELECT_SORTS.indexOf(state.sort()) + 1) % SELECT_SORTS.size();
            openSelectItem(player, state.withSort(SELECT_SORTS.get(next)));
            return true;
        }
        if (rawSlot == 49) {
            int next = (MAIN_FILTERS.indexOf(state.category()) + 1) % MAIN_FILTERS.size();
            openSelectItem(player, state.withCategory(MAIN_FILTERS.get(next)));
            return true;
        }
        if (rawSlot == 50) {
            suppressNextEscClose.add(player.getUniqueId());
            player.closeInventory();
            inputService.openSearch(player, input -> openSelectItem(player, state.withSearch(input.isBlank() ? null : input), false));
            return true;
        }
        if (rawSlot == 53 && ((state.page() + 1) * 45) < state.totalEntries()) {
            openSelectItem(player, state.withPage(state.page() + 1));
            return true;
        }
        if (rawSlot >= 0 && rawSlot < 45 && clicked != null && clicked.getType() != Material.AIR) {
            NewOrderDraft draft = drafts.computeIfAbsent(player.getUniqueId(), it -> new NewOrderDraft());
            ItemStack selected = new ItemStack(clicked.getType());
            selected.setAmount(1);
            draft.setPriceEach(priceOf(selected));
            if (ItemUtil.isEnchantPickRequired(selected)) {
                draft.setPendingBaseItem(selected);
                openPickEnchants(player, state.withPage(0), selected);
            } else {
                draft.setItem(selected);
                openNewOrder(player);
            }
            return true;
        }
        return false;
    }

    public boolean handleEditOrderClick(Player player, int rawSlot, OrderHolder holder) {
        orderService.getOrder(holder.state().orderId()).thenAccept(order -> SchedulerUtil.runPlayer(plugin, player, () -> {
            if (order == null) return;
            boolean cancellable = isOrderCancellable(order);
            if (cancellable && rawSlot == 13) {
                openCancelOrderConfirm(player, order);
                return;
            }
            int collectSlot = cancellable ? 15 : 13;
            if (rawSlot == collectSlot) {
                orderService.loadCollectedItems(order.id()).thenAccept(items -> SchedulerUtil.runPlayer(plugin, player, () -> {
                    if (items == null || items.isEmpty()) {
                        soundService.play(player, "fail");
                        return;
                    }
                    
                    openCollectItems(player, order, 0);
                }));
            }
        }));
        return true;
    }

    public boolean handleCollectMenuClick(Player player, OrderHolder holder, int rawSlot) {
        if (rawSlot == 45 && holder.state().page() > 0) {
            orderService.getOrder(holder.state().orderId()).thenAccept(order -> SchedulerUtil.runPlayer(plugin, player, () -> {
                if (order != null) { openCollectItems(player, order, holder.state().page() - 1); }
            }));
            return true;
        }
        if (rawSlot == 49) {
            orderService.getOrder(holder.state().orderId()).thenAccept(order -> SchedulerUtil.runPlayer(plugin, player, () -> { if (order != null) { openConfirmSell(player, order); } }));
            return true;
        }
        if(rawSlot==52 || (rawSlot>=0 && rawSlot<holder.pageOrderIds().size())){
            boolean drop=rawSlot==52;
            if(!drop && player.getInventory().firstEmpty()<0){Text.send(player,"&cCần một ô trống.");return true;}
            var ids=drop?List.copyOf(holder.pageOrderIds()):List.of(holder.pageOrderIds().get(rawSlot));
            var order=holder.order();
            var base=player.getEyeLocation().clone().add(player.getLocation().getDirection().multiply(plugin.getConfigRegistry().get("config.yml").getDouble("order.collect-drop-distance",0.6)));
            var velocity=player.getLocation().getDirection().multiply(plugin.getConfigRegistry().get("config.yml").getDouble("order.collect-drop-velocity",0.28));
            orderService.take(order.id(),player.getUniqueId(),ids).whenComplete((items, error) -> {
                if (error != null || items.isEmpty()) {
                    SchedulerUtil.runPlayer(plugin, player, () -> {
                        operationFailed(player);
                        if (error == null && player.getOpenInventory().getTopInventory().getHolder(false) == holder) {
                            openCollectItems(player, order, holder.state().page());
                        }
                    });
                    return;
                }
                Runnable dropItems=()->SchedulerUtil.runAtLocation(plugin,base,()->{
                    for(String data:items)base.getWorld().dropItem(base,ItemSerializer.deserialize(data)).setVelocity(velocity.clone());
                });
                if(drop)dropItems.run();
                if(player.getScheduler().run(plugin,t->{
                    if(!drop)for(String data:items)giveOrDrop(player,ItemSerializer.deserialize(data));
                    if(player.getOpenInventory().getTopInventory().getHolder(false)==holder)openCollectItems(player,order,holder.state().page());
                },drop?null:dropItems)==null && !drop)dropItems.run();
            });
            return true;
        }
        if (rawSlot == 53 && ((holder.state().page() + 1) * 45) < holder.state().totalEntries()) {
            orderService.getOrder(holder.state().orderId()).thenAccept(order -> SchedulerUtil.runPlayer(plugin, player, () -> {
                if (order != null) { openCollectItems(player, order, holder.state().page() + 1); }
            }));
            return true;
        }
        return false;
    }

    public boolean handleConfirmDeliveryClick(Player player, OrderHolder holder,int rawSlot){
        if(rawSlot==11){player.closeInventory();SchedulerUtil.runPlayer(plugin,player,()->openDeliverItems(player,holder.order()));return true;}
        if(rawSlot!=15)return false;
        var staged=stagedDeliveries.remove(player.getUniqueId());
        if(staged==null)return true;
        player.closeInventory();
        animateDeliver(player,holder.order(),staged);
        return true;
    }

    public void returnStaged(Player p){
        var items=stagedDeliveries.remove(p.getUniqueId());
        if(items!=null)p.give(items,true);
    }

    public void handleDeliverClose(Player player,OrderHolder holder,Inventory inventory){
        var inputs=Arrays.stream(inventory.getContents()).filter(i->i!=null&&!i.isEmpty()).map(ItemStack::clone).toList();
        var order=holder.order();
        var extraction=ItemUtil.extractDeliverable(inputs,order);
        inventory.clear();
        for(var returned:extraction.returns())giveOrDrop(player,returned);
        var items=extraction.deliverables();
        if(items.isEmpty()){SchedulerUtil.runPlayer(plugin,player,()->openMain(player,lastMainState(player),null));return;}
        returnStaged(player);
        stagedDeliveries.put(player.getUniqueId(),items);
        SchedulerUtil.runPlayer(plugin,player,()->{
            if(stagedDeliveries.get(player.getUniqueId())!=items)return;
            if(player.getOpenInventory().getType()!=org.bukkit.event.inventory.InventoryType.CRAFTING){returnStaged(player);return;}
            openConfirmDelivery(player,order,items);
            if(!(player.getOpenInventory().getTopInventory().getHolder(false) instanceof OrderHolder view) || view.screen()!=Screen.CONFIRM_DELIVERY)returnStaged(player);
        });
    }

    public void giveOrDrop(Player player, ItemStack item) {
        PlayerInventory inventory = player.getInventory();
        HashMap<Integer, ItemStack> extra = inventory.addItem(item);
        if (!extra.isEmpty()) {
            org.bukkit.Location dropLocation = player.getLocation().clone();
            for (ItemStack stack : extra.values()) dropLocation.getWorld().dropItemNaturally(dropLocation, stack);
        }
    }

    private void animateDeliver(Player player, OrderRecord order, List<ItemStack> staged) {
        String itemName = ItemUtil.displayName(ItemSerializer.deserialize(order.itemBase64()));
        final String[] frames = {"&7Đang giao hàng.", "&7Đang giao hàng..", "&7Đang giao hàng..."};
        long frameIntervalTicks = Math.max(1L, plugin.getConfigRegistry().get("config.yml").getLong("order.delivery-animation-ticks", 20L));
        long completeDelayTicks = Math.clamp(plugin.getConfigRegistry().get("config.yml").getLong("order.delivery-complete-delay-ticks", 60L),0,1200);
        soundService.play(player, "delivering");
        final java.util.concurrent.atomic.AtomicBoolean finished = new java.util.concurrent.atomic.AtomicBoolean(false);
        final SchedulerUtil.TaskHandle animationTask;
        if (completeDelayTicks > 0L) {
            animationTask = SchedulerUtil.runPlayerTimer(plugin, player, new Runnable() {
                long tick = 0L;

                @Override
                public void run() {
                    if (finished.get() || !player.isOnline() || tick >= completeDelayTicks) {
                        return;
                    }
                    int frameIndex = (int) ((tick / frameIntervalTicks) % frames.length);
                    player.sendActionBar(Text.component(frames[frameIndex]));
                    tick++;
                }
            }, 0L, 1L);
        } else {
            animationTask = null;
        }

        UUID courier=player.getUniqueId();
        var location=player.getLocation().clone();
        orderService.deliver(order,courier,staged,completeDelayTicks).whenComplete((delivery,error)->{
            if(error!=null || delivery.amount()==0){
                finished.set(true);
                if(animationTask!=null)animationTask.cancel();
                if(error!=null)plugin.getLogger().log(java.util.logging.Level.SEVERE,"Giao hàng thất bại: "+order.id(),error);
                if (OrderService.UncertainCommit.happened(error)) {
                    SchedulerUtil.runPlayer(plugin, player, () -> {
                        Text.send(player, "&cChưa xác định được kết quả giao đơn #" + order.id() + ". Hãy báo quản trị viên kiểm tra.");
                        soundService.play(player, "fail");
                    });
                    return;
                }
                Runnable fallback=()->SchedulerUtil.runAtLocation(plugin,location,()->staged.forEach(i->location.getWorld().dropItemNaturally(location,i)));
                if(player.getScheduler().run(plugin,t->{player.give(staged,true);Text.send(player,"&cĐơn đã thay đổi. Đã trả lại hàng.");},fallback)==null)fallback.run();
                return;
            }
            if(animationTask!=null && plugin.isEnabled())Bukkit.getGlobalRegionScheduler().runDelayed(plugin,t->animationTask.cancel(),completeDelayTicks);
            try {
                UUID ownerId = UUID.fromString(order.ownerUuid());
                if (!ownerId.equals(player.getUniqueId())) {
                    String deliveredMsg = plugin.getConfigRegistry().messages().get("success.order-delivered")
                            .replace("%deliverer%", player.getName())
                             .replace("%amount_formatted%", MoneyUtil.format(delivery.amount()))
                            .replace("%item%", itemName);
                    SchedulerUtil.runPlayer(plugin, ownerId, owner -> {
                        if (plugin.orderNotificationsEnabled(owner.getUniqueId())) {
                            Text.send(owner, deliveredMsg);
                        }
                    });
                }
            } catch (Exception ignored) {
            }
            if (delivery.completed()) {
                UUID ownerId = UUID.fromString(order.ownerUuid());
                String completedMsg = plugin.getConfigRegistry().messages().get("success.order-complete")
                        .replace("%item%", itemName);
                SchedulerUtil.runPlayer(plugin, ownerId, owner -> {
                    if (plugin.orderNotificationsEnabled(ownerId)) Text.send(owner, completedMsg);
                });
            }
            SchedulerUtil.runPlayer(plugin, player, () -> {
                if (player.getOpenInventory().getType() == org.bukkit.event.inventory.InventoryType.CRAFTING) {
                    openMain(player, lastMainState(player), null);
                }
            });
        });
    }

    public boolean handleCancelOrderConfirmClick(Player player, OrderHolder holder, int rawSlot) {
        if (rawSlot == 11) {
            
            player.closeInventory();
            SchedulerUtil.runPlayer(plugin, player, () -> openYourOrders(player, false));
            return true;
        }
        if (rawSlot != 15) return false;
        
        player.closeInventory();
        orderService.getOrder(holder.state().orderId()).thenAccept(order -> SchedulerUtil.runPlayer(plugin, player, () -> {
            if (order == null) return;
            if(!order.ownerUuid().equals(player.getUniqueId().toString()))return;
            orderService.cancelOrder(order).whenComplete((success, error) -> SchedulerUtil.runPlayer(plugin,player,()->{
                    if (error != null) { operationFailed(player); return; }
                    openYourOrders(player,false);
                    String successMessage = order.requestedAmount() > 0 ? "&aĐã hủy đơn, tiền hoàn đang chờ xử lý." : "&aĐã hủy đơn.";
                    Text.send(player,success?successMessage:"&cĐơn đã thay đổi, hãy thử lại.");
                    soundService.play(player,success?"success":"fail");
            }));
        }));
        return true;
    }

    public void openConfirmSell(Player player, OrderRecord order) {
        orderService.loadCollectedItems(order.id()).thenAccept(items -> SchedulerUtil.runPlayer(plugin, player, () -> {
            if (items.isEmpty()) { operationFailed(player); return; }
            double earn;
            try {
                double unit = priceOf(ItemSerializer.deserialize(order.itemBase64()));
                long quantity = items.stream().mapToLong(r -> ItemSerializer.deserialize(r.itemBase64()).getAmount()).sum();
                earn = MoneyUtil.total(unit, quantity);
            } catch (IllegalArgumentException | ArithmeticException error) {
                operationFailed(player);
                return;
            }
            if (earn <= 0) {
                Text.send(player,"&cVật phẩm này không thể bán.");
                soundService.play(player,"fail");
                return;
            }
            OrderHolder holder = new OrderHolder(Screen.CONFIRM_SELL, new OrderHolder.ViewState(0, null, OrderCategory.ALL, OrderSort.MOST_PAID, order.id(), items.size()));
            holder.order(order);holder.setSelectedPrice(earn);holder.setPageOrderIds(items.stream().map(CollectedItemRecord::id).toList());
            Inventory inventory = Bukkit.createInventory(holder, 27, Text.color(title("confirm-sell", "title")));
            inventory.setItem(11, Text.item(new ItemStack(Material.RED_STAINED_GLASS_PANE), Text.color("&#FF0000ʜủʏ"), List.of(Text.color("&fQuay lại"))));
            ItemStack icon = ItemSerializer.deserialize(order.itemBase64()).clone();
            inventory.setItem(13, Text.item(icon, "&f" + ItemUtil.displayName(icon), List.of(Text.color("&#74F6B1" + MoneyUtil.format(order.requestedAmount()) + " &fcần mua"))));
            inventory.setItem(15, Text.item(new ItemStack(Material.LIME_STAINED_GLASS_PANE), Text.color("&axáᴄ ɴʜậɴ"), List.of(Text.color("&fBán tất cả"), Text.color("&8($" + MoneyUtil.format(earn) + ")"))));
            openTrackedInventory(player, inventory);
            soundService.play(player, "button-click");
        }));
    }

    public boolean handleConfirmSellClick(Player player, OrderHolder holder, int rawSlot) {
        if (rawSlot == 11) {
            
            player.closeInventory();
            orderService.getOrder(holder.state().orderId()).thenAccept(order -> SchedulerUtil.runPlayer(plugin, player, () -> { if (order != null) openEditOrder(player, order); }));
            return true;
        }
        if (rawSlot != 15) return false;
        
        player.closeInventory();
        var owner=player.getUniqueId();
        if(holder.selectedPrice()<=0 || holder.pageOrderIds().isEmpty())return true;
        var payment=new vn.order.db.Payout(owner,holder.selectedPrice(),holder.order().id());
        orderService.take(holder.order().id(),owner,holder.pageOrderIds(),payment).whenComplete((items, error) -> SchedulerUtil.runPlayer(plugin,player,()->{
            if (error != null) { operationFailed(player); return; }
            if (items.isEmpty()) {
                Text.send(player,"&cKho hàng đã thay đổi.");
                soundService.play(player,"fail");
            } else {
                Text.send(player,"&aĐã bán hàng, tiền đang chờ xử lý.");
                soundService.play(player,"success");
            }
            openEditOrder(player,holder.order());
        }));
        return true;
    }

    private record EnchantChoice(org.bukkit.enchantments.Enchantment enchantment, int level) {}

    private List<EnchantChoice> enchantChoices(ItemStack baseItem) {
        List<EnchantChoice> choices = new ArrayList<>();
        for (var enchantment : ItemUtil.applicableEnchantments(baseItem)) {
            int max = Math.max(1, enchantment.getMaxLevel());
            for (int level = 1; level <= max; level++) {
                choices.add(new EnchantChoice(enchantment, level));
            }
        }
        return choices;
    }

    public void openPickEnchants(Player player, OrderHolder.ViewState state, ItemStack baseItem) {
        List<EnchantChoice> choices = enchantChoices(baseItem);
        OrderHolder holder = new OrderHolder(Screen.PICK_ENCHANTS, state.withTotalEntries(choices.size()).withOrderId(0L));
        Inventory inventory = Bukkit.createInventory(holder, 54, Text.color(title("pick-enchants", "title")+" (Page "+(state.page()+1)+")"));
        for (int slot : new int[]{1,9,10,45,46,47,48,49,50,51,52,53}) inventory.setItem(slot, new ItemStack(Material.GRAY_STAINED_GLASS_PANE));
        inventory.setItem(0, Text.item(baseItem.clone(), orderItemDisplayName(baseItem), ItemUtil.enchantLines(baseItem)));
        int[] content = new int[]{11,12,13,14,15,16,17,20,21,22,23,24,25,26,29,30,31,32,33,34,35,38,39,40,41,42,43,44};
        int start = state.page() * content.length;
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < content.length && start + i < choices.size(); i++) {
            EnchantChoice choice = choices.get(start + i);
            int current = baseItem.getEnchantmentLevel(choice.enchantment());
            boolean selected = current == choice.level();
            ItemStack book = new ItemStack(Material.ENCHANTED_BOOK);
            org.bukkit.inventory.meta.ItemMeta meta = book.getItemMeta();
            if (meta instanceof org.bukkit.inventory.meta.EnchantmentStorageMeta storageMeta) {
                storageMeta.addStoredEnchant(choice.enchantment(), choice.level(), true);
                storageMeta.setDisplayName(Text.color("&f" + vanillaEnchantName(choice.enchantment(), choice.level())));
                java.util.List<String> customLore = new java.util.ArrayList<>();
                customLore.add(Text.color(selected ? "&aĐã chọn" : "&fChọn vật phẩm"));
                storageMeta.setLore(customLore.stream().map(Text::color).toList());
                book.setItemMeta(storageMeta);
            }
            inventory.setItem(content[i], book);
            ids.add((long) (start + i));
        }
        holder.setPageOrderIds(ids);
        inventory.setItem(46, button(Material.RED_STAINED_GLASS_PANE, "pick-enchants", "cancel", lore("pick-enchants", "cancel.lore")));
        inventory.setItem(52, Text.item(new ItemStack(Material.LIME_STAINED_GLASS_PANE), Text.color("&axáᴄ ɴʜậɴ"), List.of(Text.color("&fXác nhận phù phép"))));
        if (state.page() > 0) inventory.setItem(45, Text.item(new ItemStack(Material.ARROW), Text.color("&#74F6B1ᴛʀướᴄ"), List.of(Text.color("&fXem trang trước"))));
        if ((state.page() + 1) * content.length < choices.size()) inventory.setItem(53, Text.item(new ItemStack(Material.ARROW), Text.color("&#74F6B1sᴀᴜ"), List.of(Text.color("&fXem trang sau"))));
        openTrackedInventory(player, inventory);
        soundService.play(player, "button-click");
    }

    public boolean handlePickEnchantsClick(Player player, OrderHolder holder, int rawSlot) {
        NewOrderDraft draft = drafts.computeIfAbsent(player.getUniqueId(), it -> new NewOrderDraft());
        ItemStack baseItem = draft.pendingBaseItem() == null ? draft.item() : draft.pendingBaseItem();
        if (baseItem == null) {
            
            openSelectItem(player, holder.state(), false);
            return true;
        }
        List<EnchantChoice> choices = enchantChoices(baseItem);
        int[] content = new int[]{11,12,13,14,15,16,17,20,21,22,23,24,25,26,29,30,31,32,33,34,35,38,39,40,41,42,43,44};
        if (rawSlot == 46) {
            
            openSelectItem(player, holder.state(), false);
            return true;
        }
        if (rawSlot == 52) {
            draft.setItem(baseItem);
            draft.setPendingBaseItem(null);
            draft.setPriceEach(priceOf(baseItem));
            
            openNewOrder(player, false);
            return true;
        }
        if (rawSlot == 45 && holder.state().page() > 0) {
            
            openPickEnchants(player, holder.state().withPage(holder.state().page()-1), baseItem);
            return true;
        }
        if (rawSlot == 53 && ((holder.state().page()+1)*content.length) < choices.size()) {
            
            openPickEnchants(player, holder.state().withPage(holder.state().page()+1), baseItem);
            return true;
        }
        for (int i = 0; i < content.length; i++) {
            if (rawSlot != content[i]) continue;
            int idx = holder.state().page()*content.length + i;
            if (idx >= choices.size()) return true;
            EnchantChoice choice = choices.get(idx);
            ItemStack updated = baseItem.clone();
            ItemMeta meta = updated.getItemMeta();
            if (meta != null) {
                meta.removeEnchant(choice.enchantment());
                updated.setItemMeta(meta);
            }
            int current = baseItem.getEnchantmentLevel(choice.enchantment());
            if (current != choice.level()) {
                updated.addUnsafeEnchantment(choice.enchantment(), choice.level());
                try {
                    player.playSound(player.getLocation(), org.bukkit.Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1.0f, 1.0f);
                } catch (IllegalArgumentException ignored) {
                }
            }
            draft.setPendingBaseItem(updated);
            
            openPickEnchants(player, holder.state(), updated);
            return true;
        }
        return false;
    }

    private String orderItemDisplayName(ItemStack stack) {
        if (stack == null) return "&fUnknown";
        boolean enchanted = !ItemUtil.enchantLines(stack).isEmpty();
        return (enchanted ? "&b" : "&f") + ItemUtil.displayName(stack);
    }

    private String vanillaEnchantName(org.bukkit.enchantments.Enchantment enchantment, int level) {
        String key;
        try {
            key = enchantment.getKey().getKey();
        } catch (Throwable ignored) {
            key = enchantment.getName().toLowerCase(Locale.ROOT);
        }
        String baseName = Arrays.stream(key.split("_"))
                .filter(part -> !part.isBlank())
                .map(part -> Character.toUpperCase(part.charAt(0)) + part.substring(1).toLowerCase(Locale.ROOT))
                .collect(Collectors.joining(" "));
        return baseName + ' ' + toRoman(Math.max(1, level));
    }

    private String toRoman(int number) {
        int[] values = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
        String[] numerals = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};
        StringBuilder builder = new StringBuilder();
        int remaining = number;
        for (int i = 0; i < values.length; i++) {
            while (remaining >= values[i]) {
                builder.append(numerals[i]);
                remaining -= values[i];
            }
        }
        return builder.toString();
    }

    private double priceOf(ItemStack item) {
        var prices = plugin.getConfigRegistry().get("prices.yml");
        String key = item.getType().name().toUpperCase(Locale.ROOT);
        String legacyPath = "prices.items." + key;
        if (prices.contains(legacyPath)) {
            return prices.getDouble(legacyPath, prices.getDouble("prices.default", 0D));
        }

        String itemId = item.getType().getKey().toString();
        double fallback = prices.getDouble("prices.default", 0D);
        List<String> entryKeys = new ArrayList<>(prices.getStringList("prices"));
        if (entryKeys.isEmpty()) {
            entryKeys = prices.getKeys(false).stream()
                    .filter(entry -> !"prices".equals(entry))
                    .filter(entry -> prices.contains(entry + ".item.id"))
                    .collect(Collectors.toCollection(ArrayList::new));
        }
        for (String entry : entryKeys) {
            if (!itemId.equalsIgnoreCase(prices.getString(entry + ".item.id", "")) && !key.equalsIgnoreCase(prices.getString(entry + ".item.type", ""))) {
                continue;
            }
            if (prices.contains(entry + ".item.components")) {
                continue;
            }
            return prices.getDouble(entry + ".price", fallback);
        }
        return fallback;
    }

    private ItemStack buildMainOrderIcon(OrderRecord order) {
        ItemStack stack = ItemSerializer.deserialize(order.itemBase64()).clone();
        List<String> lore = new ArrayList<>();
        lore.addAll(ItemUtil.enchantLines(stack));
        lore.add("");
        lore.add("&a$" + MoneyUtil.format(order.priceEach()) + " &fmỗi món");
        lore.add("&#74F6B1" + MoneyUtil.format(order.deliveredAmount()) + "/" + MoneyUtil.format(order.totalAmount()) + " &fđã giao");
        lore.add("");
        lore.add("&7Giao cho " + order.ownerName() + ' ' + ItemUtil.displayName(stack));
        return Text.item(stack, orderItemDisplayName(stack), lore);
    }

    private ItemStack buildOwnedOrderIcon(OrderRecord order) {
        ItemStack stack = ItemSerializer.deserialize(order.itemBase64()).clone();
        List<String> lore = new ArrayList<>();
        lore.addAll(ItemUtil.enchantLines(stack));
        lore.add("&#74F6B1" + MoneyUtil.format(order.requestedAmount()) + " &fcần mua");
        lore.add("");
        lore.add("&a$" + MoneyUtil.format(order.priceEach()) + " &fmỗi món");
        lore.add("&#74F6B1" + MoneyUtil.format(order.deliveredAmount()) + "/" + MoneyUtil.format(order.totalAmount()) + " &fđã giao");
        lore.add("");
        if (order.completed() || System.currentTimeMillis() >= order.expiresAt()) {
            lore.add("&7Đã kết thúc");
            lore.add("&c" + TimeUtil.formatRemaining(order.deleteAt()) + " đến khi xóa");
        } else {
            lore.add("&8" + TimeUtil.formatRemaining(order.expiresAt()) + " đến khi hết hạn");
        }
        return Text.item(stack, orderItemDisplayName(stack), lore);
    }

    private ItemStack buildConfirmDeliveryIcon(OrderRecord order, long amount) {
        ItemStack stack = ItemSerializer.deserialize(order.itemBase64()).clone();
        List<String> lore = new ArrayList<>();
        lore.add("&#74F6B1" + MoneyUtil.format(order.requestedAmount()) + " &fcần mua");
        lore.add("");
        lore.add("&a$" + MoneyUtil.format(order.priceEach()) + " &fmỗi món");
        lore.add("&fĐang giao &#74F6B1" + MoneyUtil.format(amount) + " &f" + ItemUtil.displayName(stack));
        return Text.item(stack, orderItemDisplayName(stack), lore);
    }

    private List<String> collectPreviewLore(List<CollectedItemRecord> items) {
        List<String> lore = new ArrayList<>(lore("edit-order", "collect.lore"));
        int maxPreviewLines = Math.max(1, plugin.getConfigRegistry().get("config.yml").getInt("order.collect-preview-lines", 6));
        int lines = 0;
        for (CollectedItemRecord record : items) {
            if (lines >= maxPreviewLines) break;
            ItemStack stack = ItemSerializer.deserialize(record.itemBase64());
            lore.add("&7" + ItemUtil.displayName(stack) + " x" + Math.min(64, stack.getAmount()));
            lines++;
        }
        if (items.size() > maxPreviewLines) lore.add("&7và " + (items.size() - maxPreviewLines) + " món khác");
        return lore;
    }

    private boolean isOrderCancellable(OrderRecord order) {
        return !order.completed() && System.currentTimeMillis() < order.expiresAt() && order.requestedAmount() > 0L;
    }

    private int getPlayerOrderLimit(Player player) {
        int best = -1;
        for (org.bukkit.permissions.PermissionAttachmentInfo info : player.getEffectivePermissions()) {
            if (!info.getValue()) continue;
            String permission = info.getPermission().toLowerCase(Locale.ROOT);
            if (!permission.startsWith("order.limit.")) continue;
            try {
                int parsed = Integer.parseInt(permission.substring("order.limit.".length()));
                if (best == -1 || parsed > best) best = parsed;
            } catch (NumberFormatException ignored) {
            }
        }
        if(player.hasPermission("order.limit.*"))return -1;
        return best<0?plugin.getConfigRegistry().get("config.yml").getInt("order.default-limit",5):best;
    }

    private void createDraftOrder(Player player, NewOrderDraft draft) {
        UUID id=player.getUniqueId();
        double total;
        try { total=MoneyUtil.total(draft.priceEach(),draft.amount()); }
        catch(RuntimeException ex){creating.remove(id);Text.send(player,"&cSố tiền không hợp lệ.");return;}
        if (!plugin.isOrderSystemAvailable() || total <= 0) {
            creating.remove(id);
            operationFailed(player);
            return;
        }
        boolean withdrawn;
        try {
            withdrawn = plugin.getEconomy().withdrawPlayer(player,total).transactionSuccess();
        } catch (RuntimeException error) {
            creating.remove(id);
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Cần đối soát trừ tiền tạo đơn: " + id + " $" + total, error);
            operationFailed(player);
            return;
        }
        if (!withdrawn) {
            creating.remove(id);
            Text.send(player,plugin.getConfigRegistry().messages().get("errors.not-enough-money"));
            soundService.play(player,"fail");return;
        }
        drafts.remove(id,draft);
        suppressNextEscClose.add(id);
        player.closeInventory();
        orderService.createOrder(player,draft.item().clone(),draft.amount(),draft.priceEach()).whenComplete((ok,ex)->{
            creating.remove(id);
            if(ex!=null){
                plugin.getLogger().log(java.util.logging.Level.SEVERE,"Lỗi tạo đơn "+id+" $"+total,ex);
                if (OrderService.UncertainCommit.happened(ex)) {
                    SchedulerUtil.runPlayer(plugin, player, () -> {
                        Text.send(player, "&cChưa xác định được kết quả tạo đơn. Hãy báo quản trị viên kiểm tra khoản tiền đã trừ.");
                        soundService.play(player, "fail");
                    });
                    return;
                }
                orderService.queueCreationRefund(id, total).whenComplete((unused, refundError) -> {
                    if (refundError != null) {
                        plugin.getLogger().log(java.util.logging.Level.SEVERE, "Cần đối soát khoản hoàn tiền tạo đơn: " + id + " $" + total, refundError);
                    }
                    SchedulerUtil.runPlayer(plugin, player, () -> {
                        Text.send(player, refundError == null ? "&cKhông thể tạo đơn. Tiền hoàn đang chờ xử lý." : "&cKhông thể tạo đơn. Hãy báo quản trị viên để kiểm tra khoản hoàn tiền.");
                        soundService.play(player,"fail");
                    });
                });
                return;
            }
            SchedulerUtil.runPlayer(plugin,player,()->{
                openYourOrders(player,false);
                Text.send(player,plugin.getConfigRegistry().messages().get("success.order-created"));
                soundService.play(player,"success");
            });
        });
    }

    private void operationFailed(Player player) {
        Text.send(player, "&cKhông thể xử lý thao tác. Hãy thử lại.");
        soundService.play(player, "fail");
    }

    private ItemStack button(Material material, String gui, String key, List<String> lore) {
        return Text.item(new ItemStack(material), name(gui, key + ".name"), lore);
    }

    private List<String> sortLore(List<OrderSort> options, OrderSort selected) {
        var labels = plugin.getConfigRegistry().messages().config();
        return options.stream().map(sort -> (sort == selected ? "&#74F6B1• " : "&f• ")
                + labels.getString("sort-labels." + sort.name().toLowerCase(Locale.ROOT), sort.display())).toList();
    }

    private List<String> categoryLore(OrderCategory selected) {
        var labels = plugin.getConfigRegistry().messages().config();
        return MAIN_FILTERS.stream().map(category -> (category == selected ? "&#74F6B1• " : "&f• ")
                + labels.getString("category-labels." + category.name().toLowerCase(Locale.ROOT), category.display())).toList();
    }

    private void applyPaging(Inventory inventory, int page, int totalEntries, String gui) {
        if (page > 0) inventory.setItem(45, Text.item(new ItemStack(Material.ARROW), name(gui, "previous-page.name"), lore(gui, "previous-page.lore")));
        if ((page + 1) * 45 < totalEntries) inventory.setItem(53, Text.item(new ItemStack(Material.ARROW), name(gui, "next-page.name"), lore(gui, "next-page.lore")));
    }

    private String title(String gui, String path, String... replacements) {
        String value = plugin.getConfigRegistry().gui(gui).getString(path, gui);
        for (int i = 0; i + 1 < replacements.length; i += 2) value = value.replace(replacements[i], replacements[i + 1]);
        return value;
    }

    private String name(String gui, String path) {
        return plugin.getConfigRegistry().gui(gui).getString(path, path);
    }

    private List<String> lore(String gui, String path) {
        return plugin.getConfigRegistry().gui(gui).getStringList(path);
    }

    private List<String> loreReplace(String gui, String path, String token, String value) {
        return lore(gui, path).stream().map(line -> line.replace(token, value)).collect(Collectors.toList());
    }

    public static final class NewOrderDraft {
        private ItemStack item;
        private long amount;
        private double priceEach;
        private ItemStack pendingBaseItem;
        public ItemStack item() { return item; }
        public long amount() { return amount; }
        public double priceEach() { return priceEach; }
        public void setItem(ItemStack item) { this.item = item; }
        public void setAmount(long amount) { this.amount = amount; }
        public void setPriceEach(double priceEach) { this.priceEach = priceEach; }
        public ItemStack pendingBaseItem() { return pendingBaseItem; }
        public void setPendingBaseItem(ItemStack pendingBaseItem) { this.pendingBaseItem = pendingBaseItem; }
    }
}
