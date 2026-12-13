package com.keiba.mc.client.render;

import com.keiba.core.VanillaLook;

/**
 * マイクラ本物の敵テクスチャ(ARGB)を、陰影を残したまま染め直し、模様(溶岩の亀裂・霜・斑点・縞・苔)を重ねる。
 * Minecraft に依存しない純Java。テクスチャの展開図の配置を知らなくても、絵全体にかける処理だけで作る。
 */
public final class VanillaLookPainter {
    private VanillaLookPainter() {}

    public static int[] recolor(int[] src, int w, int h, VanillaLook.Spec sp, int seed) {
        int[] out = new int[src.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = src[y * w + x];
                int a = c >>> 24;
                if (a == 0) { out[y * w + x] = 0; continue; }
                int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
                float l = (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
                // 染め: 元の明るさ(陰影)を残して、色だけ tint に寄せる
                int dyed = LookPainter.scale(sp.tint, 0.35f + l * 1.15f);
                int col = LookPainter.lerp(c & 0xFFFFFF, dyed, sp.amount);
                col = LookPainter.scale(col, sp.bright);
                col = pattern(col, x, y, sp, seed);
                out[y * w + x] = (a << 24) | (col & 0xFFFFFF);
            }
        }
        return out;
    }

    private static int pattern(int col, int x, int y, VanillaLook.Spec sp, int seed) {
        switch (sp.pattern) {
            case CRACKS: {
                float ridge = Math.abs(LookPainter.fbm(x * .14f, y * .14f, seed + 3) - .5f);
                if (ridge < .02f) return LookPainter.lerp(sp.patColor, 0xFFFFFF, .35f);
                if (ridge < .04f) return sp.patColor;
                return col;
            }
            case FROST: {
                if (LookPainter.hash(x, y, seed + 5) > .965f) return sp.patColor;
                float n = LookPainter.noise(x * .18f, y * .18f, seed + 7);
                return n > .68f ? LookPainter.lerp(col, sp.patColor, .4f) : col;
            }
            case SPOTS:
                return LookPainter.noise(x * .25f, y * .25f, seed + 9) > .78f ? LookPainter.lerp(col, sp.patColor, .8f) : col;
            case STRIPES:
                return ((y / 2) % 4 == 0 && LookPainter.noise(x * .2f, y * .5f, seed + 11) > .4f) ? LookPainter.lerp(col, sp.patColor, .55f) : col;
            case MOSS:
                return LookPainter.noise(x * .2f, y * .2f, seed + 13) > .66f ? LookPainter.lerp(col, sp.patColor, .75f) : col;
            default:
                return col;
        }
    }
}
