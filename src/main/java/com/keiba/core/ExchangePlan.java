package com.keiba.core;

import java.util.*;

/**
 * 換金所の設計図(Minecraft に依存しない幾何だけ)。ブロックの置き方は mc.world.ExchangeBuilder。
 * 店ローカル座標: u=左右(入口から奥を向いて右が +u)、w=奥行き(入口の前の道が負、店の入口が w=2)、h=高さ(床が 0)。
 * 建物は u=-6..6, w=2..13。受付カウンターは w=8、両替商はカウンターの奥(w=10)に立つ。
 */
public final class ExchangePlan {
    private ExchangePlan() {}

    public static final int HALF_WIDTH = 8;
    public static final int DEPTH = 16;          // w=-2..15
    public static final int HEIGHT = 9;          // 保護する高さ
    public static final int WALL_U = 6, WALL_W0 = 2, WALL_W1 = 13, WALL_H = 4, COUNTER_W = 8;

    public static final class Spot {
        public final String name; public final int u, w, h;
        Spot(String n, int u, int w, int h) { name = n; this.u = u; this.w = w; this.h = h; }
    }
    private static final Map<String, Spot> SPOTS = new LinkedHashMap<>();
    private static void sp(String n, int u, int w, int h) { SPOTS.put(n, new Spot(n, u, w, h)); }
    static {
        sp("door", 0, 3, 0);       // 入口
        sp("teller", 0, 10, 0);    // 両替商
    }
    public static Spot spot(String name) { return SPOTS.get(name); }

    public static int[] world(int ox, int oy, int oz, int rot, int u, int w, int h) { return SaleHallPlan.world(ox, oy, oz, rot, u, w, h); }

    public static int[] spotWorld(int ox, int oy, int oz, int rot, String name) {
        Spot s = SPOTS.get(name);
        return s == null ? null : world(ox, oy, oz, rot, s.u, s.w, s.h);
    }

    /** 全体の範囲 [minX, minZ, maxX, maxZ](余白 pad つき)。 */
    public static int[] bounds(int ox, int oz, int rot, int pad) {
        int[][] c = {{-HALF_WIDTH, -2}, {HALF_WIDTH, -2}, {-HALF_WIDTH, DEPTH}, {HALF_WIDTH, DEPTH}};
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (int[] p : c) {
            int[] w = world(ox, 0, oz, rot, p[0], p[1], 0);
            minX = Math.min(minX, w[0]); maxX = Math.max(maxX, w[0]); minZ = Math.min(minZ, w[2]); maxZ = Math.max(maxZ, w[2]);
        }
        return new int[]{minX - pad, minZ - pad, maxX + pad, maxZ + pad};
    }

    /** 入口側(店の外)を向くヨー角(度)。 */
    public static float yawToGate(int rot) { return FarmPlan.yawToGate(rot); }
}
