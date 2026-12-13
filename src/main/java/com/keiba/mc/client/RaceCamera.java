package com.keiba.mc.client;

import com.keiba.mc.client.ui.ClientActions;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/**
 * レースカメラ(クライアント側)。実際のカメラ位置はサーバーが「カメラ台(見えないエンティティ)」を動かして制御し、
 * クライアントはそのエンティティへカメラを切り替えるだけ(Minecraft#setCameraEntity、スペクテイターと同じ仕組み)。
 * mode: -1=解除 0=自由 1=先頭追従 2=推し馬追従 3=俯瞰 4=ゴール前 5=騎手視点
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

    public static void reset() { mode = -1; targetId = -1; }
}
