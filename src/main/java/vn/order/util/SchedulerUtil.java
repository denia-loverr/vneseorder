package vn.order.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class SchedulerUtil {
    private SchedulerUtil() {}
    public interface TaskHandle { void cancel(); }
    public static void runGlobal(Plugin plugin,Runnable run) {
        if(plugin.isEnabled()) Bukkit.getGlobalRegionScheduler().run(plugin,t->run.run());
    }
    public static void runAtLocation(Plugin plugin,Location loc,Runnable run) {
        if(plugin.isEnabled()) Bukkit.getRegionScheduler().run(plugin,loc,t->run.run());
    }
    public static void runPlayer(Plugin plugin,UUID id,Consumer<Player> run) {
        Player p=Bukkit.getPlayer(id);
        if(p!=null) runPlayer(plugin,p,()->run.accept(p));
    }
    public static void runPlayer(Plugin plugin,Player p,Runnable run) {
        if(plugin.isEnabled()) p.getScheduler().run(plugin,t->run.run(),null);
    }
    public static void runPlayerLater(Plugin plugin,Player p,Runnable run,long ticks) {
        if(plugin.isEnabled()) p.getScheduler().runDelayed(plugin,t->run.run(),null,Math.max(1,ticks));
    }
    public static TaskHandle runPlayerTimer(Plugin plugin,Player p,Runnable run,long delay,long period) {
        var task=p.getScheduler().runAtFixedRate(plugin,t->run.run(),null,Math.max(1,delay),Math.max(1,period));
        return ()->{if(task!=null)task.cancel();};
    }
    public static TaskHandle runAsyncTimer(Plugin plugin,Runnable run,long delay,long period) {
        return Bukkit.getAsyncScheduler().runAtFixedRate(plugin,t->run.run(),delay*50,period*50,TimeUnit.MILLISECONDS)::cancel;
    }
}
