package com.keiba.mc.client.render;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 競走馬モデルの「箱(cuboid)」一覧とテクスチャアトラス(128x128)上の配置。
 * モデル(KeibaHorseModel)とテクスチャ描画(CoatPainter)が同じ表を使う。Minecraft に依存しない純Java。
 *
 * <h3>UV レイアウト</h3>
 * 各箱は幅 w・高さ h・奥行 d に対し (2d+2w) x (d+h) ピクセルの展開図を占める(標準のマイクラ式):
 * <pre>
 *            u+d      u+d+w
 *   v      [ TOP  ] [BOTTOM]
 *   v+d [-X ][FRONT][ +X  ][BACK]     (-X: u..u+d, FRONT(-z): u+d..u+d+w, +X: u+d+w..u+2d+w, BACK(+z): u+2d+w..)
 * </pre>
 * 展開図の置き場所は下の棚詰め(shelf packing)で決定論的に決まる。サイズは整数のみ(UVのにじみ防止)。
 * 脚は FL(左前)/FR(右前)/HL(左後)/HR(右後) の4本ぶん別々の領域を持つ(靴下の描き分けのため)。
 * anchor (gx,gy,gz) は静止姿勢でのおおよその中心座標(px、y下向き)で、柄ノイズを体全体で連続させるために使う。
 */
public final class HorseParts {
    private HorseParts() {}

    public static final int TEX_W = 128;
    public static final int TEX_H = 128;

    public enum Kind { BODY, NECK, HEAD, MUZZLE, LIP, EAR, MARK, MANE, FORELOCK, TAIL, BLANKET, LEG_UPPER, LEG_LOWER, HOOF }

    /** 脚のインデックス */
    public static final int FL = 0, FR = 1, HL = 2, HR = 3;

    public static final class Box {
        public final String name;
        public final int w, h, d;
        public final int u, v;
        public final Kind kind;
        public final int leg;              // -1 または 0..3
        public final float gx, gy, gz;     // 柄ノイズ用アンカー

        Box(String name, int w, int h, int d, int u, int v, Kind kind, int leg, float gx, float gy, float gz) {
            this.name = name; this.w = w; this.h = h; this.d = d; this.u = u; this.v = v;
            this.kind = kind; this.leg = leg; this.gx = gx; this.gy = gy; this.gz = gz;
        }

        public int regionW() { return 2 * d + 2 * w; }
        public int regionH() { return d + h; }
    }

    private static final Map<String, Box> MAP = new LinkedHashMap<>();
    private static int curX = 0, curY = 0, rowH = 0;

    private static Box add(String name, int w, int h, int d, Kind kind, int leg, float gx, float gy, float gz) {
        int rw = 2 * d + 2 * w, rh = d + h;
        if (curX + rw > TEX_W) { curX = 0; curY += rowH; rowH = 0; }
        if (curY + rh > TEX_H) throw new IllegalStateException("horse atlas overflow at " + name);
        Box b = new Box(name, w, h, d, curX, curY, kind, leg, gx, gy, gz);
        curX += rw;
        rowH = Math.max(rowH, rh);
        MAP.put(name, b);
        return b;
    }

    static {
        // --- 胴 ---
        add("chest", 9, 13, 9, Kind.BODY, -1, 0, 5.5f, -9.5f);
        add("barrel", 8, 11, 10, Kind.BODY, -1, 0, 5.5f, 0f);
        add("croup", 9, 11, 9, Kind.BODY, -1, 0, 5f, 8.5f);
        // --- 首・頭 ---
        add("neck_lo", 5, 7, 7, Kind.NECK, -1, 0, -1.6f, -13.9f);
        add("neck_up", 4, 6, 5, Kind.NECK, -1, 0, -6f, -18f);
        add("skull", 5, 6, 7, Kind.HEAD, -1, 0, -6f, -20f);
        add("muzzle", 4, 4, 7, Kind.MUZZLE, -1, 0, -2f, -26f);
        add("lip", 4, 3, 2, Kind.LIP, -1, 0, -1.5f, -29f);
        add("ear", 2, 4, 1, Kind.EAR, -1, 0, -11f, -18f);
        add("mark", 3, 1, 14, Kind.MARK, -1, 0, -8f, -23f);
        add("mane", 1, 5, 3, Kind.MANE, -1, 0, -6f, -14f);
        add("forelock", 2, 3, 2, Kind.FORELOCK, -1, 0, -8f, -22f);
        // --- 尾 ---
        add("tail1", 3, 5, 3, Kind.TAIL, -1, 0, 3f, 15f);
        add("tail2", 3, 6, 3, Kind.TAIL, -1, 0, 8f, 18f);
        add("tail3", 2, 6, 2, Kind.TAIL, -1, 0, 14f, 18f);
        // --- 鞍掛け布(勝負服色) ---
        add("blanket", 10, 7, 7, Kind.BLANKET, -1, 0, 2.5f, 0f);
        // --- 脚(FL, FR, HL, HR) ---
        String[] ln = {"fl", "fr", "hl", "hr"};
        for (int i = 0; i < 4; i++) {
            boolean front = i < 2;
            float sx = (i % 2 == 0) ? 2.4f : -2.4f;
            float z = front ? -9.5f : 8.5f;
            if (front) {
                add(ln[i] + "_upper", 4, 6, 4, Kind.LEG_UPPER, i, sx, 12f, z);
            } else {
                add(ln[i] + "_upper", 4, 8, 5, Kind.LEG_UPPER, i, sx, 11f, z);
            }
            add(ln[i] + "_lower", 3, 7, 3, Kind.LEG_LOWER, i, sx, 18.5f, z);
            add(ln[i] + "_hoof", 4, 2, 4, Kind.HOOF, i, sx, 23f, z);
        }
    }

    public static Box get(String name) {
        Box b = MAP.get(name);
        if (b == null) throw new IllegalArgumentException("no such horse part: " + name);
        return b;
    }

    public static Collection<Box> all() {
        return Collections.unmodifiableCollection(MAP.values());
    }
}
