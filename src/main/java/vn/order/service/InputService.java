package vn.order.service;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.registry.data.dialog.*;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import vn.order.OrderPlugin;
import vn.order.util.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import static net.kyori.adventure.text.Component.text;

public final class InputService implements Listener {
    private final OrderPlugin plugin;
    private record Request(boolean chat, Consumer<String> callback) {}
    private final Map<UUID,Request> requests=new ConcurrentHashMap<>();
    public InputService(OrderPlugin plugin){this.plugin=plugin;}
    public void clear(UUID id){requests.remove(id);}
    public void clearAll(){requests.clear();}
    public void openSearch(Player p,Consumer<String> callback){open(p,"Tìm kiếm",callback);}
    public void openAmount(Player p,Consumer<String> callback){open(p,"Số lượng",callback);}
    public void openPrice(Player p,Consumer<String> callback){open(p,"Giá mỗi món",callback);}
    private void open(Player p,String label,Consumer<String> callback){
        boolean chat=Bukkit.getPluginManager().isPluginEnabled("ViaVersion") && com.viaversion.viaversion.api.Via.getAPI().getPlayerProtocolVersion(p.getUniqueId()).getVersion()<771;
        var req=new Request(chat,callback);requests.put(p.getUniqueId(),req);
        if(chat){
            Text.send(p,"&a"+label+": nhập vào chat hoặc gõ hủy.");
            SchedulerUtil.runPlayerLater(plugin,p,()->answer(p,req,""),600);return;
        }
        var base=DialogBase.builder(text(label)).canCloseWithEscape(true).inputs(List.of(DialogInput.text("value",260,text(label),true,"",64,null))).build();
        var once=ClickCallback.Options.builder().uses(1).build();
        var ok=ActionButton.builder(text("Xác nhận")).width(260).action(DialogAction.customClick((response,who)->{
            if(who==p)answer(p,req,Objects.toString(response.getText("value"),"").strip());
        },once)).build();
        var back=ActionButton.builder(text("Quay lại")).width(260).action(DialogAction.customClick((response,who)->{
            if(who==p)answer(p,req,"");
        },once)).build();
        p.showDialog(Dialog.create(f->f.empty().base(base).type(DialogType.multiAction(List.of(ok),back,1))));
    }
    private void answer(Player p,Request req,String answer){
        if(requests.remove(p.getUniqueId(),req)) SchedulerUtil.runPlayer(plugin,p,()->req.callback.accept(answer));
    }
    @EventHandler(priority=EventPriority.LOWEST) public void chat(AsyncChatEvent event){
        Player p=event.getPlayer();var req=requests.get(p.getUniqueId());
        if(req==null||!req.chat)return;
        event.setCancelled(true);
        String value=PlainTextComponentSerializer.plainText().serialize(event.message()).strip();
        answer(p,req,value.equalsIgnoreCase("hủy")?"":value);
    }
}
