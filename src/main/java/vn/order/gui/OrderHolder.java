package vn.order.gui;

import vn.order.model.OrderCategory;
import vn.order.model.OrderRecord;
import vn.order.model.OrderSort;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

public final class OrderHolder implements InventoryHolder {

    private final Screen screen;
    private OrderRecord order;
    public OrderRecord order(){return order;}
    public void order(OrderRecord order){this.order=order;}
    private final ViewState state;
    private List<Long> pageOrderIds = new ArrayList<>();
    private ItemStack selectedItem;
    private long selectedAmount;
    private double selectedPrice;
    private long stagedDeliveryAmount;
    private String meta = "";

    public OrderHolder(Screen screen, ViewState state) {
        this.screen = screen;
        this.state = state;
    }

    @Override
    public Inventory getInventory() {
        return null;
    }

    public Screen screen() {
        return screen;
    }

    public ViewState state() {
        return state;
    }

    public List<Long> pageOrderIds() {
        return pageOrderIds;
    }

    public void setPageOrderIds(List<Long> pageOrderIds) {
        this.pageOrderIds = pageOrderIds;
    }

    public ItemStack selectedItem() {
        return selectedItem;
    }

    public void setSelectedItem(ItemStack selectedItem) {
        this.selectedItem = selectedItem;
    }

    public long selectedAmount() {
        return selectedAmount;
    }

    public void setSelectedAmount(long selectedAmount) {
        this.selectedAmount = selectedAmount;
    }

    public double selectedPrice() {
        return selectedPrice;
    }

    public void setSelectedPrice(double selectedPrice) {
        this.selectedPrice = selectedPrice;
    }

    public long stagedDeliveryAmount() {
        return stagedDeliveryAmount;
    }

    public void setStagedDeliveryAmount(long stagedDeliveryAmount) {
        this.stagedDeliveryAmount = stagedDeliveryAmount;
    }

    public String meta() { return meta; }
    public void setMeta(String meta) { this.meta = meta == null ? "" : meta; }

    public record ViewState(
            int page,
            String search,
            OrderCategory category,
            OrderSort sort,
            long orderId,
            int totalEntries
    ) {
        public ViewState {
            if (category == null) category = OrderCategory.ALL;
            if (sort == null) sort = OrderSort.MOST_PAID;
        }

        public ViewState withPage(int page) {
            return new ViewState(Math.max(page, 0), search, category, sort, orderId, totalEntries);
        }

        public ViewState withSearch(String search) {
            return new ViewState(0, search, category, sort, orderId, totalEntries);
        }

        public ViewState withCategory(OrderCategory category) {
            return new ViewState(0, search, category, sort, orderId, totalEntries);
        }

        public ViewState withSort(OrderSort sort) {
            return new ViewState(0, search, category, sort, orderId, totalEntries);
        }

        public ViewState withOrderId(long orderId) {
            return new ViewState(page, search, category, sort, orderId, totalEntries);
        }

        public ViewState withTotalEntries(int totalEntries) {
            return new ViewState(page, search, category, sort, orderId, totalEntries);
        }
    }
}
