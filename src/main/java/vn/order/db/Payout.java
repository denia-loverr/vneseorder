package vn.order.db;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A payment is queued in the same transaction as the change to the order. */
public record Payout(UUID id, UUID owner, long cents, long order) {
    public Payout(UUID owner, double value, long order) {
        this(UUID.randomUUID(), owner, BigDecimal.valueOf(value).movePointRight(2).longValueExact(), order);
    }

    public static long remainingCents(double priceEach, long amount) {
        // Legacy orders could have more than two decimal places in their unit price.
        return BigDecimal.valueOf(priceEach).multiply(BigDecimal.valueOf(amount))
                .movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }
    public static void setup(Connection c) throws SQLException {
        try (var statement = c.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS order_payouts (id VARCHAR(36) PRIMARY KEY, recipient VARCHAR(36) NOT NULL, cents BIGINT NOT NULL, order_id BIGINT NOT NULL, due BIGINT NOT NULL, state VARCHAR(16) NOT NULL)");
        }
    }
    public void enqueue(Connection c, long due) throws SQLException {
        if (cents <= 0) throw new IllegalArgumentException("Invalid payment");
        try (var query = c.prepareStatement("INSERT INTO order_payouts(id,recipient,cents,order_id,due,state) VALUES(?,?,?,?,?,'READY')")) {
            query.setString(1, id.toString());
            query.setString(2, owner.toString());
            query.setLong(3, cents);
            query.setLong(4, order);
            query.setLong(5, due);
            query.executeUpdate();
        }
    }
    public static List<Payout> due(Connection c, long now) throws SQLException {
        List<Payout> rows = new ArrayList<>();
        try (var query = c.prepareStatement("SELECT id, recipient, cents, order_id FROM order_payouts WHERE state='READY' AND due<=? ORDER BY due LIMIT 32")) {
            query.setLong(1, now);
            try (var result = query.executeQuery()) {
                while (result.next()) {
                    rows.add(new Payout(UUID.fromString(result.getString("id")), UUID.fromString(result.getString("recipient")),
                            result.getLong("cents"), result.getLong("order_id")));
                }
            }
        }
        return rows;
    }
    public boolean claim(Connection c, long now) throws SQLException {
        try (var query = c.prepareStatement("UPDATE order_payouts SET state='PAYING', due=? WHERE id=? AND state='READY' AND due<=?")) {
            query.setLong(1, now);
            query.setString(2, id.toString());
            query.setLong(3, now);
            return query.executeUpdate() == 1;
        }
    }
    public void recordResult(Connection c, long claimedAt, boolean paid, long retryAt) throws SQLException {
        String sql = paid ? "DELETE FROM order_payouts WHERE id=? AND state='PAYING' AND due=?"
                : "UPDATE order_payouts SET state='READY', due=? WHERE id=? AND state='PAYING' AND due=?";
        try (var query = c.prepareStatement(sql)) {
            if (!paid) query.setLong(1, retryAt);
            query.setString(paid ? 1 : 2, id.toString());
            query.setLong(paid ? 2 : 3, claimedAt);
            query.executeUpdate();
        }
    }
}
