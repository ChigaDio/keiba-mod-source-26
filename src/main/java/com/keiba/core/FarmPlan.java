package com.keiba.core;

import java.util.*;

/**
 * 生産牧場の設計図(Minecraft に依存しない幾何だけ)。ブロックの置き方は mc.world.FarmBuilder、NPC・馬の位置はここから決める。
 *
 * 牧場ローカル座標: u=左右(門から奥を向いて、右が +u)、w=奥行き(門が 0、奥が +)、h=高さ(地面の上が 0)。
 * 原点は門の中央の地面。rot=0..3 で水平に回してワールド座標へ直す(向きの変換は SaleHallPlan と同じ)。
 *
 *   w=0        門(柵の切れ目)
 *   w=6..16    母屋(u=-7..7)。玄関は w=6 の中央。牧場主は家の中の玄関近くに立つ
 *   w=20..34   厩舎(u=-16..-5)。入口は手前(w=20)側。厩務員がいる
 *   w=19..42   放牧地(u=4..17)。馬が放される
 */
public final class FarmPlan {
    private FarmPlan() {}

    public static final int HALF_WIDTH = 18;
    public static final int DEPTH = 44;           // w=0..43
    public static final int HOUSE_U0 = -7, HOUSE_U1 = 7, HOUSE_W0 = 6, HOUSE_W1 = 16, HOUSE_WALL = 4;
    public static final int BARN_U0 = -16, BARN_U1 = -5, BARN_W0 = 21, BARN_W1 = 35, BARN_WALL = 5;
    public static final int PAD_U0 = 5, PAD_U1 = 17, PAD_W0 = 20, PAD_W1 = 42;
    public static final int HEIGHT = 12;          // 保護する高さ

    public static final class Spot {
        public final String name; public final int u, w, h;
        Spot(String n, int u, int w, int h) { name = n; this.u = u; this.w = w; this.h = h; }
    }

    private static final Map<String, Spot> SPOTS = new LinkedHashMap<>();
    private static void sp(String n, int u, int w, int h) { SPOTS.put(n, new Spot(n, u, w, h)); }
    static {
        sp("door", 0, 2, 0);             // 門の内側(来た人が立つ位置)
        sp("owner", 0, 9, 0);            // 牧場主(家の中、玄関の正面)
        sp("groom", -9, 24, 0);          // 厩務員(厩舎の中)
        sp("paddock", 11, 31, 0);        // 放牧地の中心
    }
    public static Spot spot(String name) { return SPOTS.get(name); }
    public static Collection<Spot> spots() { return SPOTS.values(); }

    /** 放牧地で馬を置く位置(n 番目、最大 24 か所)。 */
    public static int[] paddockSlot(int n) {
        int k = Math.floorMod(n, 24);
        int col = k % 4, row = k / 4;
        return new int[]{PAD_U0 + 2 + col * 3, PAD_W0 + 3 + row * 3, 0};
    }

    /** 馬房(厩舎の中の n 番目、最大 10 か所)。 */
    public static int[] stallSlot(int n) {
        int k = Math.floorMod(n, 10);
        return new int[]{BARN_U0 + 2 + (k % 5) * 2, BARN_W0 + 3 + (k / 5) * 6, 0};
    }

    /** 建物の内側(柵の中)か。ローカル座標。 */
    public static boolean inside(int u, int w) { return u >= -HALF_WIDTH && u <= HALF_WIDTH && w >= 0 && w < DEPTH; }

    // ------------------------------------------------------------------ 座標変換(SaleHallPlan と同じ向きの決め方)

    public static int[] world(int ox, int oy, int oz, int rot, int u, int w, int h) { return SaleHallPlan.world(ox, oy, oz, rot, u, w, h); }
    public static int[] local(int ox, int oz, int rot, int x, int z) { return SaleHallPlan.local(ox, oz, rot, x, z); }

    public static int[] spotWorld(int ox, int oy, int oz, int rot, String name) {
        Spot s = SPOTS.get(name);
        return s == null ? null : world(ox, oy, oz, rot, s.u, s.w, s.h);
    }

    /** 牧場全体の範囲 [minX, minZ, maxX, maxZ](余白 pad つき)。 */
    public static int[] bounds(int ox, int oz, int rot, int pad) {
        int[][] c = {{-HALF_WIDTH - 2, -3}, {HALF_WIDTH + 2, -3}, {-HALF_WIDTH - 2, DEPTH + 1}, {HALF_WIDTH + 2, DEPTH + 1}};
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (int[] p : c) {
            int[] w = world(ox, 0, oz, rot, p[0], p[1], 0);
            minX = Math.min(minX, w[0]); maxX = Math.max(maxX, w[0]); minZ = Math.min(minZ, w[2]); maxZ = Math.max(maxZ, w[2]);
        }
        return new int[]{minX - pad, minZ - pad, maxX + pad, maxZ + pad};
    }

    /** 牧場主が見る向き(家の中から門のほう)のヨー角(度)。 */
    public static float yawToGate(int rot) {
        int[] f = SaleHallPlan.forward(rot);
        return (float) Math.toDegrees(Math.atan2(f[0], -f[1]));
    }
    /** 奥へ向く向きのヨー角(度)。 */
    public static float yawToBack(int rot) {
        int[] f = SaleHallPlan.forward(rot);
        return (float) Math.toDegrees(Math.atan2(-f[0], f[1]));
    }
}
