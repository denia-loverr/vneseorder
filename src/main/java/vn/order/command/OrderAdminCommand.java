package vn.order.command;

import vn.order.OrderPlugin;
import vn.order.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;

public final class OrderAdminCommand implements CommandExecutor {

    private final OrderPlugin plugin;

    public OrderAdminCommand(OrderPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("vneseorder.admin")) {
            Text.send(sender, "&cBạn không có quyền.");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            plugin.reloadPlugin();
            Text.send(sender, "&aĐã tải lại cấu hình.");
            return true;
        }
        Text.send(sender, "&c/orderadmin reload");
        return true;
    }
}
