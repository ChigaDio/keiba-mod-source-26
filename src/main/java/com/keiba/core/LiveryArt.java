package com.keiba.core;

/**
 * 勝負服・メンコ・ゼッケンの「ドット絵」を作る(タブレット画面のプレビュー用)。
 * 戻り値は 幅×高さ の ARGB(0 は透明)。マイページの silks.js と同じ形・同じ柄。
 */
public final class LiveryArt {
    private LiveryArt() {}

    public static final int W = 48, H = 64;

    private static void px(int[] a, int x, int y, int w, int h, int rgb) {
        for (int yy = y; yy < y + h; yy++) for (int xx = x; xx < x + w; xx++) if (xx >= 0 && xx < W && yy >= 0 && yy < H) a[yy * W + xx] = 0xFF000000 | (rgb & 0xFFFFFF);
    }

    /** 騎手(勝負服・袖・帽子)。 */
    public static int[] jockey(Livery.Silks s) {
        int[] a = new int[W * H];
        int skin = 0xF1C9A0, white = 0xF5F5F5, boot = 0x2B1B12;
        px(a, 16, 42, 7, 14, white); px(a, 25, 42, 7, 14, white); px(a, 15, 54, 8, 8, boot); px(a, 25, 54, 8, 8, boot);
        for (int y = 0; y < 24; y++) for (int x = 0; x < 20; x++) px(a, 14 + x, 20 + y, 1, 1, s.bodyAt(x, y, 20, 24));
        for (int y = 0; y < 20; y++) for (int x = 0; x < 8; x++) { px(a, 6 + x, 21 + y, 1, 1, s.sleeveAt(x, y, 8, 20)); px(a, 34 + x, 21 + y, 1, 1, s.sleeveAt(x, y, 8, 20)); }
        px(a, 6, 41, 8, 4, skin); px(a, 34, 41, 8, 4, skin);
        px(a, 18, 8, 12, 12, skin); px(a, 21, 13, 2, 2, 0x222222); px(a, 26, 13, 2, 2, 0x222222);
        for (int y = 0; y < 9; y++) for (int x = 0; x < 16; x++) px(a, 16 + x, 1 + y, 1, 1, s.capAt(x, y, 16, 9));
        px(a, 14, 9, 20, 2, s.cap);
        return a;
    }

    /** 馬の顔(正面)とメンコ。coat は毛色。 */
    public static int[] menko(Livery.Menko m, int coat) {
        int[] a = new int[W * H];
        int dark = 0x2A1A10;
        px(a, 12, 2, 6, 12, coat); px(a, 30, 2, 6, 12, coat);
        px(a, 12, 12, 24, 22, coat); px(a, 15, 34, 18, 16, coat); px(a, 17, 50, 14, 10, coat);
        px(a, 19, 55, 3, 3, dark); px(a, 26, 55, 3, 3, dark);
        if (m != null && m.present()) {
            for (int y = 0; y < 12; y++) for (int x = 0; x < 6; x++) { px(a, 12 + x, 2 + y, 1, 1, m.colorAt(x, y, 6, 12)); px(a, 30 + x, 2 + y, 1, 1, m.colorAt(x, y, 6, 12)); }
            for (int y = 0; y < 22; y++) for (int x = 0; x < 24; x++) px(a, 12 + x, 12 + y, 1, 1, m.colorAt(x, y, 24, 22));
            for (int y = 0; y < 6; y++) for (int x = 0; x < 18; x++) px(a, 15 + x, 34 + y, 1, 1, m.colorAt(x, y, 18, 6));
            px(a, 14, 20, 6, 5, coat); px(a, 28, 20, 6, 5, coat);
        }
        px(a, 16, 21, 3, 3, dark); px(a, 29, 21, 3, 3, dark);
        return a;
    }
}
