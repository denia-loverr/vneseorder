package vn.order.model;

public enum OrderSort {
    MOST_PAID("Most Paid"),
    MOST_DELIVERED("Most Delivered"),
    RECENTLY_LISTED("Recently Listed"),
    MOST_MONEY_PER_ITEM("Most Money Per Item"),
    A_Z("A-Z"),
    Z_A("Z-A");

    private final String display;

    OrderSort(String display) {
        this.display = display;
    }

    public String display() {
        return display;
    }

    public static OrderSort byName(String input) {
        if (input == null) return MOST_PAID;
        for (OrderSort value : values()) {
            if (value.name().equalsIgnoreCase(input) || value.display.equalsIgnoreCase(input)) {
                return value;
            }
        }
        return MOST_PAID;
    }
}
