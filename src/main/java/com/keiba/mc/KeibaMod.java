package com.keiba.mc;

import com.keiba.mc.block.ModBlocks;
import com.keiba.mc.cmd.KeibaCommands;
import com.keiba.mc.entity.ModEntities;
import com.keiba.mc.item.ModCreativeTabs;
import com.keiba.mc.item.ModEntityItems;
import com.keiba.mc.item.ModItems;
import com.keiba.mc.net.Net;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod(KeibaMod.MOD_ID)
public final class KeibaMod {
    public static final String MOD_ID = "keiba";

    public KeibaMod(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.LOCAL, KeibaConfig.SPEC, "keiba-common.toml");
        applyPendingRestore();
        ModBlocks.register(modBus);
        ModItems.register(modBus);
        ModEntityItems.register(modBus);
        ModCreativeTabs.register(modBus);
        ModEntities.register(modBus);
        modBus.addListener(ModEntities::onAttributes);
        modBus.addListener(Net::register);
        NeoForge.EVENT_BUS.register(this);
        NeoForge.EVENT_BUS.register(new com.keiba.mc.world.Protection());
        NeoForge.EVENT_BUS.register(new com.keiba.mc.world.AntiAbuse());
        NeoForge.EVENT_BUS.register(new com.keiba.mc.world.JobEvents());
    }

    /**
     * 管理Webで予約したバックアップからの復元を、ワールドを開く「前」(MODの読み込み時)に展開する。
     * 専用サーバーの起動時だけ。Dockerの起動スクリプトも同じ処理を先に行うので、どちらで行われても結果は同じ。
     */
    private static void applyPendingRestore() {
        try {
            java.nio.file.Path dir = java.nio.file.Paths.get("keiba-backups");
            if (com.keiba.core.Backup.pending(dir.toAbsolutePath().normalize()) == null)
                return;
            if (com.keiba.core.Backup.applyPending(dir, System.currentTimeMillis()))
                System.out.println("[keiba] バックアップから復元しました");
        } catch (Throwable t) {
            System.err.println("[keiba] バックアップからの復元に失敗しました(今のデータは変更していません): " + t.getMessage());
        }
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent e) {
        KeibaServer.start(e.getServer());
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent e) {
        KeibaServer.stop();
    }

    @SubscribeEvent
    public void onTick(ServerTickEvent.Post e) {
        KeibaServer k = KeibaServer.get();
        if (k != null)
            k.tick();
    }

    @SubscribeEvent
    public void onCommands(RegisterCommandsEvent e) {
        KeibaCommands.register(e.getDispatcher());
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        KeibaServer k = KeibaServer.get();
        if (k != null && e.getEntity() instanceof ServerPlayer sp) {
            k.director().onLogout(sp);
            if (k.babel() != null)
                k.babel().leave(sp);
            k.logLeave(sp);
            if (k.stage() != null)
                k.stage().onLogout(sp);
        }
    }

    /** セール会場の観覧席を右クリックしたら、座って入札画面を開く。 */
    @SubscribeEvent
    public void onRightClickBlock(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock e) {
        if (e.getLevel().isClientSide() || e.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND)
            return;
        KeibaServer k = KeibaServer.get();
        if (k != null && k.babel() != null && e.getEntity() instanceof ServerPlayer bb && !bb.isShiftKeyDown() && k.babel().onRightClick(bb, e.getPos())) { // バベルの塔: エレベーター・カジノ台・部屋のドア
            e.setCanceled(true);
            e.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
            return;
        }
        if (k != null && e.getEntity() instanceof ServerPlayer bk && !bk.isShiftKeyDown() && k.bank().onRightClick(bk, e.getPos())) {   // 銀行の窓口・金庫の扉
            e.setCanceled(true);
            e.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
            return;
        }
        if (k != null && k.black() != null && e.getEntity() instanceof ServerPlayer bp && k.black().doorInteract(bp, e.getPos())) { // 隠し扉(持っていない人には何も起きない)
            e.setCanceled(true);
            e.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
            return;
        }
        if (k == null || k.stage() == null || !(e.getEntity() instanceof ServerPlayer sp) || sp.isShiftKeyDown())
            return;
        if (k.stage().seatInteract(sp, e.getPos())) {
            e.setCanceled(true);
            e.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
        }
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        KeibaServer k = KeibaServer.get();
        if (k != null && e.getEntity() instanceof ServerPlayer sp) {
            if (k.kickIfClosed(sp))
                return;   // 営業時間の外(管理人以外)
            k.ranch().onLogin(sp);
            k.logJoin(sp);
            if (k.abuse() != null)
                k.abuse().onLogin(sp, k.now());
        }
    }

    /** /keiba コマンドの実行を行動ログへ(サブコマンド名だけ。パスワードなどの引数は記録しない)。 */
    @SubscribeEvent
    public void onCommand(CommandEvent e) {
        try {
            KeibaServer k = KeibaServer.get();
            if (k == null)
                return;
            String line = "/keiba";
            String[] w = line.split("\\s+");
            if (w.length == 0 || !w[0].equals("keiba"))
                return;
            String sub = w.length > 1 ? w[1] : "";
            if (sub.equals("web") && w.length > 2)
                sub = "web " + w[2];
            String uuid = "";
            String name = "(コンソール)";
            k.data().kpi.log("command", uuid, name, null, 0, "/keiba " + sub, "mc", k.now());
        } catch (Throwable ignored) {
        }
    }
}
