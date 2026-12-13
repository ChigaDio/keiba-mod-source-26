package com.keiba.mc.world;

import com.keiba.core.ChatGuard;
import com.keiba.core.GriefGuard;
import com.keiba.mc.server.AbuseService;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;

/**
 * 荒らし対策のゲーム側の入口(チャット・ブロックの破壊/設置・TNT/溶岩/火)。判定は com.keiba.core の
 * ChatGuard / GriefGuard。OP(権限レベル2以上)は対象外。設定は管理画面の「荒らし対策」タブ。
 * 競馬場・牧場を壊せなくする保護は Protection(別)。こちらはワールド全体を見る。
 */
public final class AntiAbuse {
    private static boolean exempt(ServerPlayer p) {
        return p.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);
    }

    private static AbuseService svc() {
        KeibaServer k = KeibaServer.get();
        return k == null ? null : k.abuse();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onChat(ServerChatEvent e) {
        AbuseService s = svc();
        ServerPlayer p = e.getPlayer();
        if (s == null || exempt(p))
            return;
        ChatGuard.Result r = s.chat().check(p.getStringUUID(), p.getGameProfile().name(), e.getRawText(),
                System.currentTimeMillis());
        if (r.allow)
            return;
        e.setCanceled(true);
        AbuseService.apply(p, r.tell, r.kick);
    }

    private void judge(AbuseService s, ServerPlayer p, GriefGuard.Kind kind,
            net.neoforged.bus.api.ICancellableEvent e) {
        GriefGuard.Result r = s.grief().check(kind, p.getStringUUID(), p.getGameProfile().name(),
                System.currentTimeMillis());
        if (r.cancel)
            e.setCanceled(true);
        if (!r.tell.isEmpty() || r.kick)
            AbuseService.apply(p, r.tell, r.kick);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onBreak(BreakBlockEvent e) {
        AbuseService s = svc();
        if (s != null && e.getPlayer() instanceof ServerPlayer p && !exempt(p) && !e.isCanceled())
            judge(s, p, GriefGuard.Kind.BREAK, e);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onPlace(BlockEvent.EntityPlaceEvent e) {
        AbuseService s = svc();
        if (s != null && e.getEntity() instanceof ServerPlayer p && !exempt(p) && !e.isCanceled())
            judge(s, p, GriefGuard.Kind.PLACE, e);
    }

    /** TNT・火打石・火の玉(右クリックしたブロックへの使用)。 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onUseOnBlock(PlayerInteractEvent.RightClickBlock e) {
        AbuseService s = svc();
        if (s == null || e.isCanceled() || !(e.getEntity() instanceof ServerPlayer p) || exempt(p))
            return;
        Item it = e.getItemStack().getItem();
        GriefGuard.Kind k = it == Items.TNT ? GriefGuard.Kind.TNT
                : (it == Items.FLINT_AND_STEEL || it == Items.FIRE_CHARGE) ? GriefGuard.Kind.FIRE : null;
        if (k != null)
            judge(s, p, k, e);
    }

    /** 溶岩バケツ。 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onUseItem(PlayerInteractEvent.RightClickItem e) {
        AbuseService s = svc();
        if (s == null || e.isCanceled() || !(e.getEntity() instanceof ServerPlayer p) || exempt(p))
            return;
        if (e.getItemStack().getItem() == Items.LAVA_BUCKET)
            judge(s, p, GriefGuard.Kind.LAVA, e);
    }
}
