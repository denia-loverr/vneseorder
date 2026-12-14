package vn.order.listener;

import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import vn.order.OrderPlugin;
import vn.order.gui.*;
import vn.order.util.SchedulerUtil;

public final class GuiListener implements Listener {
    private final OrderPlugin plugin;
    private final GuiManager gui;
    public GuiListener(OrderPlugin plugin, GuiManager gui){this.plugin=plugin; this.gui=gui;}

    @EventHandler public void click(InventoryClickEvent event){
        if(!(event.getWhoClicked() instanceof Player p) || !(event.getView().getTopInventory().getHolder(false) instanceof OrderHolder h))return;
        if(h.screen()==Screen.DELIVER_ITEMS && plugin.isOrderSystemAvailable())return;
        boolean cancelled=event.isCancelled();
        event.setCancelled(true);
        int slot=event.getRawSlot();
        if(cancelled || !plugin.isOrderSystemAvailable() || slot<0 || slot>=event.getView().getTopInventory().getSize())return;
        if(event.getClick()!=ClickType.LEFT && event.getClick()!=ClickType.SHIFT_LEFT && event.getClick()!=ClickType.RIGHT)return;
        var current=event.getCurrentItem();
        if(current==null||current.isEmpty())return;
        var copy=current.clone();
        SchedulerUtil.runPlayer(plugin,p,()->{
            if(p.getOpenInventory().getTopInventory().getHolder(false)!=h || !plugin.isOrderSystemAvailable())return;
            switch(h.screen()){
                case MAIN -> gui.handleMainClick(p,h,slot);
                case YOUR_ORDERS -> gui.handleYourOrdersClick(p,h,slot);
                case NEW_ORDER -> gui.handleNewOrderClick(p,slot);
                case SELECT_ITEM -> gui.handleSelectItemClick(p,h,slot,copy);
                case EDIT_ORDER -> gui.handleEditOrderClick(p,slot,h);
                case COLLECT_ITEMS -> gui.handleCollectMenuClick(p,h,slot);
                case CONFIRM_DELIVERY -> gui.handleConfirmDeliveryClick(p,h,slot);
                case CANCEL_ORDER_CONFIRM -> gui.handleCancelOrderConfirmClick(p,h,slot);
                case CONFIRM_SELL -> gui.handleConfirmSellClick(p,h,slot);
                case PICK_ENCHANTS -> gui.handlePickEnchantsClick(p,h,slot);
                default -> { }
            }
        });
    }
    @EventHandler public void drag(InventoryDragEvent e){
        if (e.getView().getTopInventory().getHolder(false) instanceof OrderHolder h
                && (h.screen() != Screen.DELIVER_ITEMS || !plugin.isOrderSystemAvailable())) e.setCancelled(true);
    }
    @EventHandler public void close(InventoryCloseEvent e){
        if(!(e.getPlayer() instanceof Player p)||!(e.getInventory().getHolder(false) instanceof OrderHolder h))return;
        boolean suppressed=gui.consumeSuppressedEscClose(p.getUniqueId());
        boolean back=!suppressed && e.getReason()==InventoryCloseEvent.Reason.PLAYER && plugin.isEnabled() && plugin.isOrderSystemAvailable();
        if(h.screen()==Screen.DELIVER_ITEMS){
            if(back)gui.handleDeliverClose(p,h,e.getInventory());
            else {
                for(var stack:e.getInventory().getContents()) if(stack!=null&&!stack.isEmpty())p.give(stack.clone());
                e.getInventory().clear();
            }
            return;
        }
        if(h.screen()==Screen.CONFIRM_DELIVERY){
            gui.returnStaged(p);
            if(back)SchedulerUtil.runPlayer(plugin,p,()->gui.openDeliverItems(p,h.order()));
            return;
        }
        if(!back)return;
        SchedulerUtil.runPlayer(plugin,p,()->{
            if(p.getOpenInventory().getType()!=InventoryType.CRAFTING)return;
            switch(h.screen()){
                case YOUR_ORDERS -> gui.openMain(p,gui.lastMainState(p),null);
                case EDIT_ORDER,NEW_ORDER -> gui.openYourOrders(p,false);
                case SELECT_ITEM -> gui.openNewOrder(p,false);
                case PICK_ENCHANTS -> gui.openSelectItem(p,h.state().withPage(0),false);
                case COLLECT_ITEMS,CANCEL_ORDER_CONFIRM,CONFIRM_SELL -> plugin.getOrderService().getOrder(h.state().orderId()).thenAccept(order->SchedulerUtil.runPlayer(plugin,p,()->{
                    if(order!=null)gui.openEditOrder(p,order);
                }));
                default -> { }
            }
        });
    }
}
