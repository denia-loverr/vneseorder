package vn.order.listener;

import vn.order.gui.GuiManager;
import vn.order.service.InputService;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

public final class PlayerListener implements Listener {

    private final GuiManager guiManager;
    private final InputService inputService;

    public PlayerListener(GuiManager guiManager, InputService inputService) {
        this.guiManager = guiManager;
        this.inputService = inputService;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        guiManager.returnStaged(event.getPlayer());
        guiManager.clearPlayer(event.getPlayer().getUniqueId());
        inputService.clear(event.getPlayer().getUniqueId());
    }

}
