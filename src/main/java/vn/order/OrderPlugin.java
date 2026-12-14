package vn.order;

import vn.order.command.OrderAdminCommand;
import vn.order.command.OrderCommand;
import vn.order.config.ConfigRegistry;
import vn.order.db.DatabaseManager;
import vn.order.gui.GuiManager;
import vn.order.listener.GuiListener;
import vn.order.listener.PlayerListener;
import vn.order.service.OrderService;
import vn.order.service.InputService;
import vn.order.service.SoundService;
import vn.order.util.SchedulerUtil;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;

public final class OrderPlugin extends JavaPlugin {
    private ConfigRegistry configRegistry;
    private DatabaseManager databaseManager;
    private OrderService orderService;
    private InputService inputService;
    private SoundService soundService;
    private GuiManager guiManager;
    private SettingsHook settingsHook;
    private Economy economy;
    private volatile boolean orderSystemAvailable = true;

    @Override
    public void onEnable() {
        
        saveDefaultConfig();
        configRegistry = new ConfigRegistry(this);
        configRegistry.loadAll();
        if (!setupEconomy()) {
            getLogger().severe("Vault economy provider was not found.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        databaseManager = new DatabaseManager(this);
        databaseManager.start();
        orderService = new OrderService(this, databaseManager);
        inputService = new InputService(this);
        soundService = new SoundService(this);
        settingsHook = new SettingsHook(this);
        settingsHook.init();
        guiManager = new GuiManager(this, orderService, inputService, soundService);
        Bukkit.getPluginManager().registerEvents(inputService, this);
        orderService.startHousekeeping();

        Bukkit.getPluginManager().registerEvents(new GuiListener(this, guiManager), this);
        Bukkit.getPluginManager().registerEvents(new PlayerListener(guiManager, inputService), this);

        OrderCommand orderCommand = new OrderCommand(this);
        registerCommand("order", orderCommand);
        registerCommand("orders", orderCommand);
        PluginCommand admin = getCommand("orderadmin");
        if (admin != null) {
            admin.setExecutor(new OrderAdminCommand(this));
        }
    }

    @Override
    public void onDisable() {
        if (inputService != null) {
            inputService.clearAll();
        }
        if (guiManager != null) {
            guiManager.shutdown();
        }
        if (orderService != null) {
            orderService.shutdown();
        }
        if (databaseManager != null) {
            databaseManager.shutdown();
        }
    }

    public void reloadPlugin() {
        configRegistry.loadAll();
        guiManager.invalidateCaches();
    }

    private void registerCommand(String name, OrderCommand command) {
        PluginCommand pluginCommand = getCommand(name);
        if (pluginCommand != null) {
            pluginCommand.setExecutor(command);
            pluginCommand.setTabCompleter(command);
        }
    }

    private boolean setupEconomy() {
        RegisteredServiceProvider<Economy> provider = getServer().getServicesManager().getRegistration(Economy.class);
        if (provider == null || provider.getProvider() == null) {
            return false;
        }
        economy = provider.getProvider();
        return true;
    }

    public ConfigRegistry getConfigRegistry() {
        return configRegistry;
    }

    public DatabaseManager getDatabaseManager() {
        return databaseManager;
    }

    public OrderService getOrderService() {
        return orderService;
    }

    public InputService getInputService() {
        return inputService;
    }

    public GuiManager getGuiManager() {
        return guiManager;
    }

    public SoundService getSoundService() {
        return soundService;
    }

    public Economy getEconomy() {
        return economy;
    }

    public boolean orderNotificationsEnabled(UUID uuid) {
        return settingsHook == null || settingsHook.isEnabled(uuid, "ORDER_NOTIFICATION", true);
    }

    public boolean isOrderSystemAvailable() {
        return orderSystemAvailable;
    }

    public void setOrderSystemAvailable(boolean available) {
        boolean changed = this.orderSystemAvailable != available;
        this.orderSystemAvailable = available;
        if (changed && !available && guiManager != null) {
            SchedulerUtil.runGlobal(this, guiManager::closeOrderViewers);
        }
    }


}

