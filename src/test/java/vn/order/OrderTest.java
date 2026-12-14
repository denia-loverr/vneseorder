package vn.order;

import java.util.*;
import java.sql.*;
import vn.order.util.MoneyUtil;
import vn.order.db.OrderSql;
import vn.order.db.Payout;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class OrderTest {
    @Test void amountAndPrice(){
        assertEquals(1500,MoneyUtil.parseLong("1.5k"));
        assertEquals(0.3,MoneyUtil.total(0.1,3));
        for(String bad:List.of("-1","NaN","Infinity","1.001","1e99")) assertThrows(NumberFormatException.class,()->MoneyUtil.parse(bad));
        assertThrows(ArithmeticException.class,()->MoneyUtil.parseLong("1.1"));
        assertThrows(IllegalArgumentException.class,()->MoneyUtil.total(40000000000000d,2));
    }
    @Test void staleDeliveryAndDuplicateClaims() throws Exception {
        UUID owner=UUID.randomUUID();
        try(var c=DriverManager.getConnection("jdbc:sqlite::memory:");var s=c.createStatement()){
            s.execute("CREATE TABLE orders(id INTEGER PRIMARY KEY,owner_uuid TEXT,completed INTEGER,delivered_amount INTEGER,total_amount INTEGER,expires_at INTEGER,delete_at INTEGER)");
            s.execute("CREATE TABLE order_items(id INTEGER PRIMARY KEY,order_id INTEGER,item_base64 TEXT)");
            s.execute("INSERT INTO orders VALUES(1,'"+owner+"',0,0,10,1000,9223372036854775807)");
            assertFalse(OrderSql.reserve(c,1,1,1000));
            assertTrue(OrderSql.reserve(c,1,7,1));
            assertFalse(OrderSql.reserve(c,1,7,1));
            assertTrue(OrderSql.reserve(c,1,3,1));
            assertFalse(OrderSql.reserve(c,1,1,1));
            s.execute("INSERT INTO order_items VALUES(1,1,'first'),(2,1,'second')");
            assertTrue(OrderSql.take(c,1,UUID.randomUUID(),List.of(1L)).isEmpty());
            assertTrue(OrderSql.take(c,1,owner,List.of(1L,3L)).isEmpty());
            assertEquals(List.of("first","second"),OrderSql.take(c,1,owner,List.of(1L,2L)));
            assertTrue(OrderSql.take(c,1,owner,List.of(1L)).isEmpty());
        }
    }

    @Test void concurrentReservationsCannotOverfill(@TempDir Path directory) throws Exception {
        String url = "jdbc:sqlite:" + directory.resolve("orders.db");
        try (var setup = DriverManager.getConnection(url); var statement = setup.createStatement()) {
            statement.execute("CREATE TABLE orders(id INTEGER PRIMARY KEY,completed INTEGER,delivered_amount INTEGER,total_amount INTEGER,expires_at INTEGER,delete_at INTEGER)");
            statement.execute("INSERT INTO orders VALUES(1,0,0,10,1000,2000)");
        }
        try (var first = DriverManager.getConnection(url); var second = DriverManager.getConnection(url);
             var executor = Executors.newFixedThreadPool(2)) {
            var ready = new CountDownLatch(2);
            var start = new CountDownLatch(1);
            var a = executor.submit(() -> reserveWhenReady(first, ready, start));
            var b = executor.submit(() -> reserveWhenReady(second, ready, start));
            try {
                assertTrue(ready.await(5, TimeUnit.SECONDS));
            } finally {
                start.countDown();
            }
            assertNotEquals(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            assertTrue(OrderSql.reserve(first, 1, 3, 1));
            assertFalse(OrderSql.reserve(second, 1, 1, 1));
        }
    }

    private boolean reserveWhenReady(Connection connection, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting to start reservation");
        return OrderSql.reserve(connection, 1, 7, 1);
    }

    @Test void salesPersistAndRejectedPaymentsRetryWithoutDuplicateClaims(@TempDir Path directory) throws Exception {
        String url = "jdbc:sqlite:" + directory.resolve("orders.db");
        UUID owner = UUID.randomUUID();
        var payment = new Payout(owner, 2.50, 1);
        try (var connection = DriverManager.getConnection(url); var statement = connection.createStatement()) {
            Payout.setup(connection);
            statement.execute("CREATE TABLE orders(id INTEGER PRIMARY KEY,owner_uuid TEXT,delete_at INTEGER)");
            statement.execute("CREATE TABLE order_items(id INTEGER PRIMARY KEY,order_id INTEGER,item_base64 TEXT)");
            statement.execute("INSERT INTO orders VALUES(1,'" + owner + "',9223372036854775807)");
            statement.execute("INSERT INTO order_items VALUES(1,1,'first'),(2,1,'second')");
            assertTrue(OrderSql.take(connection, 1, owner, List.of(1L, 3L), payment).isEmpty());
            assertTrue(Payout.due(connection, Long.MAX_VALUE).isEmpty());
            assertEquals(List.of("first"), OrderSql.take(connection, 1, owner, List.of(1L), payment));
            assertThrows(SQLException.class, () -> OrderSql.take(connection, 1, owner, List.of(2L), payment));
            assertEquals(List.of("second"), OrderSql.take(connection, 1, owner, List.of(2L)));
        }
        try (var connection = DriverManager.getConnection(url)) {
            assertEquals(List.of(payment), Payout.due(connection, Long.MAX_VALUE));
            long firstAttempt = System.currentTimeMillis();
            long retryAt = firstAttempt + 60_000L;
            assertTrue(payment.claim(connection, firstAttempt));
            assertFalse(payment.claim(connection, Long.MAX_VALUE));
            payment.recordResult(connection, firstAttempt, false, retryAt);
            payment.recordResult(connection, firstAttempt, false, retryAt + 10);
            assertFalse(payment.claim(connection, retryAt - 1));
            assertTrue(payment.claim(connection, retryAt));
            payment.recordResult(connection, firstAttempt, false, retryAt + 10);
            try (var reopened = DriverManager.getConnection(url)) {
                assertTrue(Payout.due(reopened, Long.MAX_VALUE).isEmpty());
                assertFalse(payment.claim(reopened, Long.MAX_VALUE));
                payment.recordResult(reopened, retryAt, true, 0);
                payment.recordResult(reopened, retryAt, true, 0);
                assertFalse(payment.claim(reopened, Long.MAX_VALUE));
            }
        }
    }

    @Test void legacyFractionalEscrowIsSplitWithoutRoundingEachDeliveryIndependently() {
        assertEquals(2, Payout.remainingCents(0.005, 3));
        assertEquals(1, Payout.remainingCents(0.005, 3) - Payout.remainingCents(0.005, 2));
        assertEquals(0, Payout.remainingCents(0.005, 2) - Payout.remainingCents(0.005, 1));
        assertEquals(1, Payout.remainingCents(0.005, 1));
    }
}
