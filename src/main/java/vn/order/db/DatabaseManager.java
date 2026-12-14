package vn.order.db;

import vn.order.OrderPlugin;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.bukkit.configuration.file.YamlConfiguration;
import vn.order.util.SchedulerUtil;

import java.io.File;
import java.sql.Connection;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;

public final class DatabaseManager {

    private final OrderPlugin plugin;
    private HikariDataSource dataSource;
    private ExecutorService sqlExecutor;
    private boolean mysql;
    private volatile boolean available = true;
    private volatile boolean bootstrapped = false;
    private volatile long lastMysqlTimeoutLogAt = 0L;
    private SchedulerUtil.TaskHandle healthTask;

    public DatabaseManager(OrderPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        YamlConfiguration cfg = plugin.getConfigRegistry().get("database.yml");
        HikariConfig hikari = new HikariConfig();
        String type = cfg.getString("database.type", "sqlite");
        mysql = "mysql".equalsIgnoreCase(type);
        if (mysql) {
            var ds=new com.mysql.cj.jdbc.MysqlDataSource();
            ds.setServerName(cfg.getString("database.mysql.host"));ds.setPort(cfg.getInt("database.mysql.port"));
            ds.setDatabaseName(cfg.getString("database.mysql.database"));hikari.setDataSource(ds);
            hikari.setUsername(cfg.getString("database.mysql.username"));
            hikari.setPassword(cfg.getString("database.mysql.password"));
        } else {
            File file = new File(plugin.getDataFolder(), cfg.getString("database.sqlite.file", "orders.db"));
            var ds=new org.sqlite.SQLiteDataSource();ds.setUrl("jdbc:sqlite:" + file.getAbsolutePath());hikari.setDataSource(ds);
        }
        hikari.setMaximumPoolSize(mysql?cfg.getInt("database.pool.maximum-pool-size", 8):1);
        hikari.setMinimumIdle(cfg.getInt("database.pool.minimum-idle", 1));
        hikari.setConnectionTimeout(cfg.getLong("database.pool.connection-timeout", 10000L));
        if (mysql) hikari.setInitializationFailTimeout(-1L);
        hikari.setPoolName("vneseorderPool");
        dataSource = new HikariDataSource(hikari);
        sqlExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "vneseorder-SQL");
            thread.setDaemon(true);
            return thread;
        });
        try {
            bootstrap();
            available = true;
            plugin.setOrderSystemAvailable(true);
        } catch (Exception exception) {
            if (!mysql) {
                throw exception;
            }
            handleMysqlFailure(exception);
        }
        startHealthMonitor();
    }

    private synchronized void bootstrap() {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            String auto = mysql ? "BIGINT PRIMARY KEY AUTO_INCREMENT" : "INTEGER PRIMARY KEY AUTOINCREMENT";
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS orders (" +
                    "id " + auto + "," +
                    "owner_uuid VARCHAR(36) NOT NULL," +
                    "owner_name VARCHAR(32) NOT NULL," +
                    "item_base64 LONGTEXT NOT NULL," +
                    "material_key VARCHAR(64) NOT NULL," +
                    "search_key TEXT NOT NULL," +
                    "category VARCHAR(32) NOT NULL," +
                    "price_each DOUBLE NOT NULL," +
                    "total_amount BIGINT NOT NULL," +
                    "delivered_amount BIGINT NOT NULL DEFAULT 0," +
                    "created_at BIGINT NOT NULL," +
                    "expires_at BIGINT NOT NULL," +
                    "delete_at BIGINT NOT NULL," +
                    "completed INTEGER NOT NULL DEFAULT 0)");
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS order_items (" +
                    "id " + auto + "," +
                    "order_id BIGINT NOT NULL," +
                    "item_base64 LONGTEXT NOT NULL," +
                    "created_at BIGINT NOT NULL)");
            index(connection,"orders","idx_orders_lookup","category, material_key, created_at");
            index(connection,"orders","idx_orders_owner","owner_uuid, created_at");
            index(connection,"order_items","idx_order_items_order","order_id, id");
            Payout.setup(connection);
            index(connection,"order_payouts","idx_order_payouts_due","state,due");
            try(var r=statement.executeQuery("SELECT id,recipient,cents FROM order_payouts WHERE state='PAYING'")){
                while(r.next())plugin.getLogger().severe("Kiểm tra Vault trước khi trả lại: "+r.getString(1)+" UUID="+r.getString(2)+" xu="+r.getLong(3));
            }
            bootstrapped = true;
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to bootstrap vneseorder database", exception);
        }
    }

    private void index(Connection c,String table,String name,String columns) throws java.sql.SQLException {
        try(var keys=c.getMetaData().getIndexInfo(c.getCatalog(),null,table,false,false)){
            while(keys.next()) if(name.equalsIgnoreCase(keys.getString("INDEX_NAME")))return;
        }
        try(var s=c.createStatement()){s.executeUpdate("CREATE INDEX "+name+" ON "+table+"("+columns+")");}
    }
    public <T> CompletableFuture<T> executeAsync(Function<Connection, T> task) {
        if (mysql && !available) {
            CompletableFuture<T> future = new CompletableFuture<>();
            future.completeExceptionally(new IllegalStateException("MySQL unavailable"));
            return future;
        }
        return submit(task);
    }

    // A Vault result still needs recording if a separate query marked MySQL unavailable.
    public <T> CompletableFuture<T> submit(Function<Connection, T> task) {
        try {
            return CompletableFuture.supplyAsync(() -> {
                try (Connection connection = dataSource.getConnection()) {
                    return task.apply(connection);
                } catch (Exception exception) {
                    if (mysql && isConnectionFailure(exception)) handleMysqlFailure(exception);
                    throw new IllegalStateException(exception);
                }
            }, sqlExecutor);
        } catch (RejectedExecutionException exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }

    private boolean isConnectionFailure(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.sql.SQLTransientConnectionException
                    || cause instanceof java.sql.SQLNonTransientConnectionException) return true;
            if (cause instanceof java.sql.SQLException sql && sql.getSQLState() != null
                    && sql.getSQLState().startsWith("08")) return true;
        }
        return false;
    }

    private void startHealthMonitor() {
        if (!mysql) return;
        if (healthTask != null) healthTask.cancel();
        healthTask = SchedulerUtil.runAsyncTimer(plugin, () -> {
            if (dataSource == null) return;
            try {
                try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
                    statement.execute("SELECT 1");
                }
                if (!bootstrapped) bootstrap();
                if (!available) {
                    available = true;
                    plugin.setOrderSystemAvailable(true);
                }
            } catch (Exception exception) {
                handleMysqlFailure(exception);
            }
        }, 20L, 20L * 5L);
    }

    private synchronized void handleMysqlFailure(Throwable throwable) {
        available = false;
        plugin.setOrderSystemAvailable(false);
        long now = System.currentTimeMillis();
        if (now - lastMysqlTimeoutLogAt >= 300000L) {
            lastMysqlTimeoutLogAt = now;
            plugin.getLogger().warning("&cMySQL Timed out. Please Connected!");
        }
    }

    public boolean isMysql() { return mysql; }
    public boolean isAvailable() { return available; }

    public void shutdown() {
        if (healthTask != null) {
            healthTask.cancel();
        }
        if (sqlExecutor != null) {
            sqlExecutor.shutdown();
            try { if(!sqlExecutor.awaitTermination(8, java.util.concurrent.TimeUnit.SECONDS))sqlExecutor.shutdownNow(); }
            catch(InterruptedException ex){ Thread.currentThread().interrupt(); }
        }
        if (dataSource != null) {
            dataSource.close();
        }
    }
}
