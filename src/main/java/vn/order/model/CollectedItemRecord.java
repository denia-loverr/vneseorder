package vn.order.model;

public record CollectedItemRecord(long id, long orderId, String itemBase64, long createdAt) {
}
