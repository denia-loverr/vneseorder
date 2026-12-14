package vn.order.command;

import org.bukkit.entity.Player;
import vn.order.OrderPlugin;
import vn.order.gui.OrderHolder;
import vn.order.model.OrderCategory;
import vn.order.model.OrderSort;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.Collections;
import java.util.List;

public final class OrderCommand implements CommandExecutor, TabCompleter {

    private final OrderPlugin plugin;

    public OrderCommand(OrderPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Chỉ người chơi mới dùng được.");
            return true;
        }
        if (!plugin.isOrderSystemAvailable()) {
            return true;
        }
        plugin.getInputService().clear(player.getUniqueId());
        String search = null;
        if (args.length > 0) {
            search = String.join(" ", args).trim();
            if (search.isEmpty()) search = null;
        }
        plugin.getGuiManager().openMain(player, new OrderHolder.ViewState(0, search, OrderCategory.ALL, OrderSort.MOST_PAID, 0L, 0), null);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return Collections.singletonList("<từ khóa>");
        return Collections.emptyList();
    }
}
