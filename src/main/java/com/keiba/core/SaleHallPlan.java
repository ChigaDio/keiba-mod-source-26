package com.keiba.core;

import java.util.*;

/**
 * セール会場の設計図(Minecraft に依存しない幾何だけ)。ブロックの置き方は mc.world.SaleHallBuilder、NPC・席・馬の位置はここから決める。
 *
 * 会場ローカル座標: u=左右(会場の入口から奥を向いて、右が +u)、w=奥行き(入口が 0、奥が +)、h=高さ(床が 0)。
 * 原点は入口の中央の床。rot=0..3 で水平に回して、ワールド座標へ直す。
 *
 *   w=0..9    玄関ホール(受付・展示)
 *   w=10..41  競り場(奥にリングと司会台、手前に階段状の観覧席)
 *   w=42..43  馬の出入り口(リングの両脇から放牧地へ)
 *   w=44..62  放牧地(柵・芝・木)
 */
public final class SaleHallPlan {
    private SaleHallPlan() {}

    public static final int HALF_WIDTH = 30;          // 建物の左右半分(左右に、ラウンジの翼がある)
    public static final int HALL_DEPTH = 43;          // 建物の奥行き(w=0..42)
    public static final int YARD_DEPTH = 63;          // 放牧地の奥まで
    public static final int FORECOURT = 14;           // 玄関の前の広場(噴水・並木)の奥行き
    public static final int WALL_H = 16;
    public static final int RING_W = 34;              // リングの中心(w)
    public static final int RING_R = 4;
    public static final int STAGE_W = 40;             // 司会台
    public static final int SEAT_ROWS = 8;

    public static final class Spot {
        public final String name; public final int u, w, h;
        Spot(String n, int u, int w, int h) { name = n; this.u = u; this.w = w; this.h = h; }
    }

    /** 席: 列 row(0=リングに最も近い)、左右 u、高さ h、リングへ向く向き(=前方 +w)。 */
    public static final class Seat {
        public final int index, row, u, w, h;
        Seat(int index, int row, int u, int w, int h) { this.index = index; this.row = row; this.u = u; this.w = w; this.h = h; }
    }

    public static int seatW(int row) { return 27 - 2 * row; }
    public static int seatH(int row) { return 1 + row; }

    private static final List<Seat> SEATS;
    static {
        List<Seat> l = new ArrayList<>();
        int i = 0;
        for (int row = 0; row < SEAT_ROWS; row++)
            for (int u = -14; u <= 14; u += 2) {
                if (u == 0) continue;     // 中央は通路
                l.add(new Seat(i++, row, u, seatW(row), seatH(row)));
            }
        SEATS = Collections.unmodifiableList(l);
    }
    public static List<Seat> seats() { return SEATS; }

    private static final Map<String, Spot> SPOTS = new LinkedHashMap<>();
    private static void sp(String n, int u, int w, int h) { SPOTS.put(n, new Spot(n, u, w, h)); }
    static {
        sp("door", 0, 1, 0);              // 入口
        sp("reception1", -4, 6, 0); sp("reception2", 4, 6, 0);
        sp("receiver", 0, 3, 0);          // 受け取り係(馬を引き取りに行く人)の待機位置
        sp("ring", 0, RING_W, 0);         // 競りにかける馬が立つ位置
        sp("podium", 0, STAGE_W, 2);      // 司会者の位置(台の上)
        sp("handler", 3, RING_W + 1, 0);  // 馬を引く係の待機位置
        sp("gateL", -12, 42, 0); sp("gateR", 12, 42, 0);   // 馬の出入り口
        sp("paddock", 0, 53, 0);          // 放牧地の中心
        sp("exit", 0, 8, 0);              // 落札された馬を送り出す位置(玄関の内側)
        sp("clerk", 6, 12, 0);            // 場内係員
        // 地下の怪しい部屋(裏パスポートが要る)。入口は左のラウンジの壁ぎわの棚。部屋は土台の中にある
        sp("blk_door", -29, 20, 0);       // 入口の棚(ブロックの位置)
        sp("blk_up", -27, 20, 0);         // 出口から戻る地上の位置
        sp("blk_in", -22, 18, -6);        // 入ったときの位置
        sp("blk_out", -28, 19, -6);       // 出口の棚(ブロックの位置)
        sp("blk_shop", -22, 22, -6);      // 怪しい商人
        sp("ug_door", -16, 18, -6);       // 地下競馬場へ続く特別な扉(黒曜石の枠・ランク3以上の裏パスポートを持って右クリック)
    }
    public static Spot spot(String name) { return SPOTS.get(name); }
    public static Collection<Spot> spots() { return SPOTS.values(); }

    /** 放牧地で馬を離す位置(n 番目)。中心のまわりに散らす。 */
    public static int[] paddockSlot(int n) {
        int k = Math.floorMod(n, 24);
        int ring = k / 8, idx = k % 8;
        double ang = idx * Math.PI / 4 + ring * 0.4;
        double r = 2.5 + ring * 2.5;
        return new int[]{(int) Math.round(Math.cos(ang) * r * 1.8), 53 + (int) Math.round(Math.sin(ang) * r), 0};
    }

    // ------------------------------------------------------------------ 座標変換

    private static final int[][] FWD = {{0, 1}, {-1, 0}, {0, -1}, {1, 0}};   // rot ごとの「奥」の向き(dx, dz)

    public static int[] forward(int rot) { return FWD[Math.floorMod(rot, 4)]; }
    public static int[] right(int rot) { int[] f = forward(rot); return new int[]{-f[1], f[0]}; }

    /** ローカル(u,w,h) → ワールド(x,y,z)。 */
    public static int[] world(int ox, int oy, int oz, int rot, int u, int w, int h) {
        int[] f = forward(rot), r = right(rot);
        return new int[]{ox + r[0] * u + f[0] * w, oy + h, oz + r[1] * u + f[1] * w};
    }

    /** ワールド(x,z) → ローカル(u,w)。 */
    public static int[] local(int ox, int oz, int rot, int x, int z) {
        int[] f = forward(rot), r = right(rot);
        int dx = x - ox, dz = z - oz;
        return new int[]{dx * r[0] + dz * r[1], dx * f[0] + dz * f[1]};
    }

    public static int[] spotWorld(int ox, int oy, int oz, int rot, String name) {
        Spot s = SPOTS.get(name);
        return s == null ? null : world(ox, oy, oz, rot, s.u, s.w, s.h);
    }

    /** 建物と放牧地を含む範囲 [minX, minZ, maxX, maxZ](余白 pad つき)。 */
    public static int[] bounds(int ox, int oz, int rot, int pad) {
        int[][] c = {{-HALF_WIDTH - 2, -FORECOURT}, {HALF_WIDTH + 2, -FORECOURT}, {-HALF_WIDTH - 2, YARD_DEPTH + 1}, {HALF_WIDTH + 2, YARD_DEPTH + 1}};
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (int[] p : c) {
            int[] w = world(ox, 0, oz, rot, p[0], p[1], 0);
            minX = Math.min(minX, w[0]); maxX = Math.max(maxX, w[0]); minZ = Math.min(minZ, w[2]); maxZ = Math.max(maxZ, w[2]);
        }
        return new int[]{minX - pad, minZ - pad, maxX + pad, maxZ + pad};
    }

    /** 席の向き(席に座った人が見る方向 = リング方向)のワールド向き(dx, dz)。 */
    public static int[] seatLook(int rot) { return forward(rot); }
}
