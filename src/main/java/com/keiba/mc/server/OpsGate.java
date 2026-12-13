package com.keiba.mc.server;

import com.keiba.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * 営業時間の門番(管理Webの「営業時間」)。営業時間の外では、ゲームの処理をすべて止め、管理人以外をキックする。
 * 止めるもの: レース・CPU馬主・牧場・世界イベント・馬の年齢・クエストなど(KeibaServer.tick の先頭で止める)。
 * 開店のときは、止まっていたぶんだけレースの時計をずらし、受付が一瞬で終わらないようにする。
 * Minecraft の世界そのもの(時間・モブなど)は止まらない。
 */
final class OpsGate {
    private final KeibaServer ks;
    private long handledClose = Long.MIN_VALUE;
    private long warnedFor = -1, lastCallFor = -1;
    private long lastOpenState = -1;   // 0=閉 1=開

    OpsGate(KeibaServer ks) { this.ks = ks; }

    /** OP(権限レベル2以上)か、管理Webの「営業時間外も入れる人」にいる人。 */
    static boolean isAdmin(ServerPlayer p) {
        try {
            if (p.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)) return true;
        } catch (Throwable ignored) { }
        return Ops.isAllowed(p.getGameProfile().name());
    }

    /** ログインした人が、営業時間外に入れない人なら、キックする。キックしたら true。 */
    boolean kickIfClosed(ServerPlayer p, long now) {
        if (!Ops.kicking(now) || isAdmin(p)) return false;
        p.connection.disconnect(Component.literal(Ops.closedMessage(now)));
        return true;
    }

    private void tell(String msg, String title) {
        for (ServerPlayer p : new ArrayList<>(ks.server().getPlayerList().getPlayers())) {
            p.sendSystemMessage(Component.literal(msg));
            if (title != null) {
                try { p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(title))); } catch (Throwable ignored) { }
            }
        }
    }

    private void loadState() {
        if (handledClose != Long.MIN_VALUE) return;
        java.util.Map<String, Object> m = ks.data().store.getMap(Store.NS_META, "ops_state");
        handledClose = m == null ? Long.MIN_VALUE + 1 : Json.l(m, "handledClose", Long.MIN_VALUE + 1);
    }

    private void saveState() { ks.data().store.putMap(Store.NS_META, "ops_state", Json.map("handledClose", handledClose)); }

    /** 毎tick呼ぶ。true なら、この tick のゲームの処理は行わない(営業時間外)。 */
    boolean gate(long now, long tickCount) {
        Scheduler sch = ks.scheduler();
        if (!Ops.active()) { if (sch != null) sch.holdNew = false; lastOpenState = -1; return false; }
        boolean frozen = Ops.frozen(now);
        if (tickCount % 20 == 0) {
            try { second(now, frozen); } catch (Throwable t) { KeibaServer.LOG.error("[keiba] ops.gate", t); }
        }
        return frozen;
    }

    private void second(long now, boolean frozen) {
        Scheduler sch = ks.scheduler();
        boolean open = Ops.isOpen(now);
        // 管理人以外を外へ(営業時間外)
        if (Ops.kicking(now)) {
            for (ServerPlayer p : new ArrayList<>(ks.server().getPlayerList().getPlayers()))
                if (!isAdmin(p)) p.connection.disconnect(Component.literal(Ops.closedMessage(now)));
        }
        if (frozen) {
            if (sch != null) sch.holdNew = true;
            try { ks.data().kpi.flush(now); } catch (Throwable ignored) { }
            Backup bk = ks.backup();
            if (bk != null) { try { bk.tick(now); } catch (Throwable t) { KeibaServer.LOG.error("[keiba] backup.tick", t); } }
            if (lastOpenState != 0) { lastOpenState = 0; ks.data().kpi.log("ops_close", "", "", null, 0, "営業終了 " + Ops.windowText(), "sys", now); }
            return;
        }
        // 開店
        loadState();
        long lc = Ops.lastClose(now);
        if (handledClose == Long.MIN_VALUE + 1) { handledClose = lc; saveState(); }   // はじめて使うとき(ずらさない)
        if (lc > handledClose) {
            if (sch != null) sch.shiftAfterClose(lc, Ops.nextOpen(lc) - lc);
            handledClose = lc; saveState();
            tell("§a§l[営業開始] §r§aきょうの営業を始めました(" + Ops.windowText() + ")", "§a営業開始");
            ks.data().kpi.log("ops_open", "", "", null, 0, "営業開始 " + Ops.windowText(), "sys", now);
        }
        lastOpenState = 1;
        // 閉店のお知らせとラストコール
        long close = Ops.closeAt(now);
        boolean last = Ops.lastCall(now);
        if (sch != null) sch.holdNew = last;
        if (close > 0 && last && lastCallFor != close) {
            lastCallFor = close;
            tell("§6§l[ラストコール] §r§6まもなく閉店です。新しいレースは始めません(いまのレースは最後まで行います)", null);
        }
        long warn = TradeSettings.l("ops.warnMin") * 60_000L;
        if (close > 0 && warn > 0 && close - now <= warn && warnedFor != close) {
            warnedFor = close;
            tell("§c§l[閉店のお知らせ] §r§cあと" + Math.max(1, (close - now + 30_000L) / 60_000L) + "分で営業を終わります(管理人以外は退出になります)", "§c閉店まもなく");
        }
    }
}
