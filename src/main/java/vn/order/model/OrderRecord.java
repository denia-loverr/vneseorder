package vn.order.model;

public record OrderRecord(
        long id,
        String ownerUuid,
        String ownerName,
        String itemBase64,
        String materialKey,
        String searchKey,
        String category,
        double priceEach,
        long totalAmount,
        long deliveredAmount,
        long createdAt,
        long expiresAt,
        long deleteAt,
        boolean completed
) {
    public long requestedAmount() {
        return Math.max(0L, totalAmount - deliveredAmount);
    }

    public boolean expiredForDeliver() {
        return System.currentTimeMillis() >= expiresAt || completed;
    }
}
