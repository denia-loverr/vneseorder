package vn.order.model;

public enum OrderCategory {
    ALL("All"),
    BLOCKS("Blocks"),
    TOOLS("Tools"),
    FOOD("Food"),
    COMBAT("Combat"),
    POTIONS("Potions"),
    BOOKS("Books"),
    INGREDIENTS("Ingredients"),
    UTILITIES("Utilities");

    private final String display;

    OrderCategory(String display) {
        this.display = display;
    }

    public String display() {
        return display;
    }

    public static OrderCategory byName(String input) {
        if (input == null) return ALL;
        for (OrderCategory value : values()) {
            if (value.name().equalsIgnoreCase(input) || value.display.equalsIgnoreCase(input)) {
                return value;
            }
        }
        return ALL;
    }
}
