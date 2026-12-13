package com.keiba.mc.client;

import com.keiba.mc.client.ui.ClientActions;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/**
 * レースカメラ(クライアント側)。実際のカメラ位置はサーバーが「カメラ台(見えないエンティティ)」を動かして制御し、
 * クライアントはそのエンティティへカメラを切り替えるだけ(Minecraft#setCameraEntity、スペクテイターと同じ仕組み)。
 * mode: -1=解除 0=自由 1=先頭追従 2=推し馬追従 3=俯瞰 4=ゴール前 5=騎手視点 7=実況 8=ドラマ
 * 黒帯(シネマスコープ風): ドラマカメラのとき(標準)・すべてのカメラ・なし を /keiba_bars で切り替える。画面の最背面のレイヤーに描く。
 */
public final class RaceCamera {
    private RaceCamera() {}

    private static int mode = -1;
    private static int targetId = -1;

    public static boolean active() { return mode >= 0 && targetId >= 0; }
    public static int mode() { return mode; }

    public static void onPacket(int m, int entityId, int horseNumber, String json) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (m < 0) { restore(); return; }
        Entity e = mc.level.getEntity(entityId);
        if (e == null) { return; }
        mode = m; targetId = entityId;
        mc.setCameraEntity(e);
    }

    /** Vキー: サーバーへ次のカメラモードを要求する。 */
    public static void cycle() {
        if (!active()) return;
        ClientActions.send("camera", "dir", 1);
    }

    public static void tick() {
        if (!active()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.level.getEntity(targetId) == null) restore();
    }

    private static void restore() {
        Minecraft mc = Minecraft.getInstance();
        mode = -1; targetId = -1;
        if (mc.player != null) mc.setCameraEntity(mc.player);
    }

    public static void reset() { mode = -1; targetId = -1; bar = 0; }

    // ---- 黒帯: 0=なし 1=ドラマカメラのときだけ(標準) 2=すべてのカメラ
    private static int barsMode = 1;
    private static double bar;          // 0〜1: いまの出具合(なめらかに出入りする)
    private static long barAt;

    public static void setBars(int m) { barsMode = Math.max(0, Math.min(2, m)); }

    private static boolean wantBars() {
        return active() && (barsMode == 2 || (barsMode == 1 && mode == 8));
    }

    /** 黒帯を描く。画面の高さの約11.5%を上下に。出入りは0.6秒ほどかけてなめらかに。 */
    public static void renderBars(net.minecraft.client.gui.GuiGraphicsExtractor g) {
        long now = System.currentTimeMillis();
        double dt = barAt == 0 ? 0 : Math.min(0.1, (now - barAt) / 1000.0);
        barAt = now;
        double goal = wantBars() ? 1 : 0;
        if (bar < goal) bar = Math.min(goal, bar + dt / 0.6);
        else if (bar > goal) bar = Math.max(goal, bar - dt / 0.4);
        if (bar <= 0.001) return;
        double e = bar * bar * (3 - 2 * bar);   // なめらかに
        int w = g.guiWidth(), h = g.guiHeight();
        int bh = (int) Math.round(h * 0.115 * e);
        if (bh <= 0) return;
        g.fill(0, 0, w, bh, 0xFF000000);
        g.fill(0, h - bh, w, h, 0xFF000000);
    }
}
