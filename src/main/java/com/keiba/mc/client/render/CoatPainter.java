package com.keiba.mc.client.render;

import com.keiba.core.Coat;

/**
 * 毛色(Coat)から競走馬のテクスチャ(128x128 ARGB)を手続き生成する。Minecraft に依存しない純Java。
 * UV の配置は {@link HorseParts} を参照。
 *
 * 表現: 基本色+3Dノイズの濃淡、連銭(ダップル)、ローン(白毛の混じり)、芦毛(年齢で白くなる greyness)、
 * パイント(トビアノ風の不規則な白斑)、四肢の白斑(legs)、顔の白斑(face: 別箱 mark に描く。模様の無い部分は透明)、
 * たてがみ・尾・蹄・鼻先・目、鞍掛け布(勝負服色と馬番)。
 */
public final class CoatPainter {
    private CoatPainter() {}

    // 面の番号(展開図の位置)
    static final int TOP = 0, BOTTOM = 1, NEGX = 2, FRONT = 3, POSX = 4, BACK = 5;

    private static final int WHITE = 0xF2F0EA;

    /** @param silks 0=鞍掛け布なし、それ以外は RGB  @param number 馬番(0=なし)  @param greyness 0..1(芦毛の白さ) */
    public static int[] paint(Coat coat, int silks, int number, float greyness) { return paint(coat, silks, number, greyness, null); }

    /** menko: 頭と耳をメンコの色・柄で覆う(null/NONE なら着けない)。 */
    public static int[] paint(Coat coat, int silks, int number, float greyness, com.keiba.core.Livery.Menko menko) {
        int[] px = new int[HorseParts.TEX_W * HorseParts.TEX_H];
        Ctx ctx = new Ctx(coat, silks, number, greyness);
        ctx.menko = menko != null && menko.present() ? menko : null;
        for (HorseParts.Box b : HorseParts.all()) {
            paintBox(px, b, ctx);
        }
        return px;
    }

    // ================================================================ 面ごとの走査
    private static void paintBox(int[] px, HorseParts.Box b, Ctx ctx) {
        int u = b.u, v = b.v, w = b.w, h = b.h, d = b.d;
        // TOP: 前が下
        for (int ly = 0; ly < d; ly++) for (int lx = 0; lx < w; lx++)
            put(px, u + d + lx, v + ly, ctx.shade(b, TOP, lx, ly, w, d, lx - w / 2f + .5f, -h / 2f, d / 2f - .5f - ly, u + d + lx, v + ly));
        // BOTTOM: 前が上
        for (int ly = 0; ly < d; ly++) for (int lx = 0; lx < w; lx++)
            put(px, u + d + w + lx, v + ly, ctx.shade(b, BOTTOM, lx, ly, w, d, lx - w / 2f + .5f, h / 2f, -d / 2f + .5f + ly, u + d + w + lx, v + ly));
        for (int ly = 0; ly < h; ly++) {
            float y = ly - h / 2f + .5f;
            // -X 面: 右端が前
            for (int lx = 0; lx < d; lx++)
                put(px, u + lx, v + d + ly, ctx.shade(b, NEGX, lx, ly, d, h, -w / 2f, y, d / 2f - .5f - lx, u + lx, v + d + ly));
            // 前面(-z)
            for (int lx = 0; lx < w; lx++)
                put(px, u + d + lx, v + d + ly, ctx.shade(b, FRONT, lx, ly, w, h, lx - w / 2f + .5f, y, -d / 2f, u + d + lx, v + d + ly));
            // +X 面: 左端が前
            for (int lx = 0; lx < d; lx++)
                put(px, u + d + w + lx, v + d + ly, ctx.shade(b, POSX, lx, ly, d, h, w / 2f, y, lx - d / 2f + .5f, u + d + w + lx, v + d + ly));
            // 背面(+z)
            for (int lx = 0; lx < w; lx++)
                put(px, u + 2 * d + w + lx, v + d + ly, ctx.shade(b, BACK, lx, ly, w, h, w / 2f - .5f - lx, y, d / 2f, u + 2 * d + w + lx, v + d + ly));
        }
    }

    private static void put(int[] px, int x, int y, int argb) {
        px[y * HorseParts.TEX_W + x] = argb;
    }

    // ================================================================ 色ユーティリティ
    static int opaque(int rgb) { return 0xFF000000 | (rgb & 0xFFFFFF); }

    static int lerp(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r = Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }

    static int scale(int c, float f) {
        int r = clamp255(Math.round(((c >> 16) & 255) * f));
        int g = clamp255(Math.round(((c >> 8) & 255) * f));
        int b = clamp255(Math.round((c & 255) * f));
        return (r << 16) | (g << 8) | b;
    }

    private static int clamp255(int v) { return v < 0 ? 0 : Math.min(v, 255); }

    static float clamp01(float v) { return v < 0 ? 0 : Math.min(v, 1f); }

    static int luminance(int c) {
        return (((c >> 16) & 255) * 299 + ((c >> 8) & 255) * 587 + (c & 255) * 114) / 1000;
    }

    // ================================================================ ノイズ
    static float hash(long seed, int a, int b, int c) {
        long z = seed ^ (a * 0x632BE59BD9B4E019L) ^ (b * 0x9E3779B97F4A7C15L) ^ (c * 0xD1B54A32D192ED03L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        return (float) ((z >>> 40) / (double) (1L << 24));
    }

    private static float smooth(float t) { return t * t * (3f - 2f * t); }

    static float value3(long seed, float x, float y, float z) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y), zi = (int) Math.floor(z);
        float fx = smooth(x - xi), fy = smooth(y - yi), fz = smooth(z - zi);
        float c000 = hash(seed, xi, yi, zi), c100 = hash(seed, xi + 1, yi, zi);
        float c010 = hash(seed, xi, yi + 1, zi), c110 = hash(seed, xi + 1, yi + 1, zi);
        float c001 = hash(seed, xi, yi, zi + 1), c101 = hash(seed, xi + 1, yi, zi + 1);
        float c011 = hash(seed, xi, yi + 1, zi + 1), c111 = hash(seed, xi + 1, yi + 1, zi + 1);
        float x00 = c000 + (c100 - c000) * fx, x10 = c010 + (c110 - c010) * fx;
        float x01 = c001 + (c101 - c001) * fx, x11 = c011 + (c111 - c011) * fx;
        float y0 = x00 + (x10 - x00) * fy, y1 = x01 + (x11 - x01) * fy;
        return y0 + (y1 - y0) * fz;
    }

    static float fbm(long seed, float x, float y, float z, int octaves) {
        float sum = 0, amp = 1, norm = 0;
        for (int i = 0; i < octaves; i++) {
            sum += amp * value3(seed + i * 7919L, x, y, z);
            norm += amp;
            amp *= 0.5f; x *= 2f; y *= 2f; z *= 2f;
        }
        return sum / norm;
    }

    // ================================================================ 文脈(毛色ごとの前計算)
    private static final class Ctx {
        final Coat c;
        final int silks, number;
        com.keiba.core.Livery.Menko menko;
        final float grey;
        final boolean isGrey, isWhite, isRoan, isPinto, isDapple;
        final long s1, s2, s3, s4, s5;
        final int body, point, mane;

        Ctx(Coat coat, int silks, int number, float greyness) {
            this.c = coat;
            this.silks = silks;
            this.number = number;
            this.grey = clamp01(greyness);
            this.isWhite = coat.isWhite();
            this.isGrey = coat.isGrey();
            this.isRoan = coat.isRoan();
            this.isPinto = coat.isPinto();
            this.isDapple = coat.isDapple();
            long s = coat.patternSeed;
            s1 = s * 0x9E3779B97F4A7C15L + 11;
            s2 = s * 0xC2B2AE3D27D4EB4FL + 23;
            s3 = s * 0x165667B19E3779F9L + 37;
            s4 = s * 0x85EBCA77C2B2AE63L + 41;
            s5 = s * 0x27D4EB2F165667C5L + 53;
            int kind = coat.baseKind();
            if (isGrey) {
                int[] dark = {0x8A5230, 0x6B3F22, 0x2C2C30};
                int light = lerp(coat.bodyColor(), 0xE6E8EA, 0.55f);
                body = lerp(dark[kind], light, grey);
                point = lerp(0x1C1A1B, coat.pointColor(), grey * grey);
                int[] darkMane = {0xB57A3F, 0x1A1512, 0x101012};
                mane = lerp(darkMane[kind], coat.maneColor(), grey);
            } else {
                body = coat.bodyColor();
                point = coat.pointColor();
                mane = coat.maneColor();
            }
        }

        // ---- 白い部分の色 ----
        int whiteAt(int px, int py) {
            return scale(WHITE, 0.97f + hash(s4, px, py, 5) * 0.06f);
        }

        /** 体の毛色(柄込み)。gx,gy,gz は体全体で連続する3D座標。 */
        int coatAt(float gx, float gy, float gz, int px, int py, float roanF, boolean patterns) {
            float low = fbm(s1, gx * .11f, gy * .11f, gz * .11f, 2);
            float fine = hash(s2, px, py, 0);
            float lum = 1f + (low - .5f) * .14f + (fine - .5f) * .07f;
            lum *= 1f + .05f * clamp01((gy - 5f) / 7f);
            if (patterns && isDapple) {
                float dd = fbm(s2, gx * .42f, gy * .42f, gz * .42f, 2);
                if (dd > .56f) lum *= 1f + (dd - .56f) * 1.0f;
                else if (dd < .42f) lum *= 1f - (.42f - dd) * .9f;
            }
            int col = scale(body, lum);
            if (isGrey && grey > .5f) {
                // 年を取ると斑点(ごま塩)が出る
                if (hash(s3, px, py, 1) < .08f * (grey - .35f)) col = scale(col, .80f);
            }
            if (!isWhite && isRoan && hash(s3, px, py, 2) < .28f * roanF) {
                col = lerp(col, 0xF2F0EC, .5f + .3f * hash(s4, px, py, 3));
            }
            if (patterns && isPinto && pintoWhite(gx, gy, gz, px, py)) col = whiteAt(px, py);
            return col;
        }

        boolean pintoWhite(float gx, float gy, float gz, int px, int py) {
            float n = fbm(s5, gx * .07f + 5f, gy * .09f, gz * .10f, 3);
            n += (hash(s2, px, py, 7) - .5f) * .05f;
            return n > .55f;
        }

        // ---- 箱ごとの塗り分け ----
        int shade(HorseParts.Box b, int face, int lx, int ly, int fw, int fh, float x, float y, float z, int px, int py) {
            float gx = b.gx + x, gy = b.gy + y, gz = b.gz + z;
            float t = (y + b.h / 2f) / b.h;   // 箱の上端0〜下端1
            switch (b.kind) {
                case BODY:
                case NECK:
                    return opaque(coatAt(gx, gy, gz, px, py, 1f, true));
                case HEAD: {
                    int col = coatAt(gx, gy, gz, px, py, .5f, false);
                    if (face == BOTTOM) col = scale(col, 1.06f);
                    if ((face == NEGX || face == POSX) && eye(face, lx, ly, fw, 3, 2) != 0) {
                        int e = eye(face, lx, ly, fw, 3, 2);
                        col = e == 2 ? 0x77685C : 0x17110F;
                    } else if (menko != null) {
                        col = menkoAt(face, lx, ly, fw, fh);
                    }
                    return opaque(col);
                }
                case MUZZLE: {
                    int col = lerp(coatAt(gx, gy, gz, px, py, .3f, false), point, .6f);
                    if (face == FRONT) col = scale(col, .85f);
                    return opaque(col);
                }
                case LIP: {
                    int col = lerp(point, 0x3B2B2B, .5f);
                    if (c.face == 3 || (isPinto && c.face >= 2)) col = lerp(0xD9B1A8, WHITE, .2f + .2f * hash(s4, px, py, 9));
                    if (face == FRONT && ly == 1 && (lx == 0 || lx == fw - 1)) col = 0x1B1313;
                    return opaque(col);
                }
                case EAR: {
                    float tip = 1f - t;
                    int col = lerp(coatAt(gx, gy, gz, px, py, .2f, false), point, .25f + .6f * tip);
                    if (face == FRONT) col = lerp(col, 0x8A5F58, .45f);
                    if (menko != null) col = menkoAt(face, lx, ly, fw, fh);
                    return opaque(col);
                }
                case MARK:
                    if (menko != null) return 0;     // メンコで流星などは隠れる
                    return markPixel(face, lx, ly, fw, fh, px, py);
                case MANE:
                case FORELOCK:
                case TAIL: {
                    float strand = hash(s4, px, 0, 17);
                    float lum = 1f + (strand - .5f) * .38f + (hash(s2, px, py, 19) - .5f) * .12f;
                    return opaque(scale(mane, lum));
                }
                case BLANKET:
                    return opaque(blanket(face, lx, ly, fw, fh, px, py));
                case LEG_UPPER:
                case LEG_LOWER:
                    return opaque(leg(b, face, t, gx, gy, gz, px, py));
                case HOOF:
                default:
                    return opaque(hoof(b, face, px, py));
            }
        }

        /** メンコの色(面ごとの座標で柄を決める。下面は少し暗く)。 */
        private int menkoAt(int face, int lx, int ly, int fw, int fh) {
            int col = menko.colorAt(lx, ly, Math.max(1, fw), Math.max(1, fh));
            return face == BOTTOM ? scale(col, .85f) : col;
        }

        /** 目: face 側面の 2x2 ピクセル。戻り値 0=なし 1=暗い 2=ハイライト。fd=前端からの距離。 */
        private int eye(int face, int lx, int ly, int fw, int fdStart, int lyStart) {
            int fd = face == NEGX ? (fw - 1 - lx) : lx;
            if (fd >= fdStart && fd <= fdStart + 1 && ly >= lyStart && ly <= lyStart + 1) {
                return (fd == fdStart + 1 && ly == lyStart) ? 2 : 1;
            }
            return 0;
        }

        private int leg(HorseParts.Box b, int face, float t, float gx, float gy, float gz, int px, int py) {
            int lvl = c.legs[b.leg];
            if (isPinto && lvl < 2) lvl = 2;   // トビアノは四肢が白い
            int body = coatAt(gx, gy, gz, px, py, .5f, !isPinto);
            float pf;
            if (b.kind == HorseParts.Kind.LEG_UPPER) pf = .5f * smooth(clamp01((t - .45f) / .55f));
            else pf = .55f + .45f * t;
            int col = lerp(body, point, pf);
            // 白斑の境界は不規則に
            float e = (hash(s2, px, py, 29) - .5f) * .12f + (fbm(s1, gx * .3f, gy * .3f, gz * .3f, 2) - .5f) * .2f;
            boolean white = false;
            if (b.kind == HorseParts.Kind.LEG_LOWER) {
                if (lvl == 1) white = t + e > .72f;
                else if (lvl >= 2) white = t + e > .04f;
            } else if (lvl >= 3) {
                white = t + e > .5f;
            }
            if (white) col = whiteAt(px, py);
            return col;
        }

        private int hoof(HorseParts.Box b, int face, int px, int py) {
            int lvl = c.legs[b.leg];
            if (isPinto && lvl < 2) lvl = 2;
            boolean pale = lvl >= 1 || isWhite;
            int col = pale ? 0xCFC4B3 : 0x2D2622;
            col = scale(col, 1f + (hash(s4, px, 0, 31) - .5f) * .25f);
            if (face == BOTTOM) col = scale(col, .6f);
            return col;
        }

        // ---- 顔の白斑(別箱 mark の上面に描く。模様の無い所は透明) ----
        private int markPixel(int face, int lx, int ly, int fw, int fh, int px, int py) {
            int f = c.face;
            if (f <= 0) return 0;
            float jitter = hash(s4, px, py, 41);
            boolean on = false;
            if (face == TOP) {
                int k = 13 - ly;                 // 前端=0, 後端=13
                int ax = Math.abs(lx - 1);       // 中心列=0
                if (f == 1) {                    // 星
                    float dk = Math.abs(k - 10.5f) / 1.9f;
                    float dx = ax / 1.4f;
                    on = dk * dk + dx * dx < 1f + (jitter - .5f) * .6f;
                } else if (f == 2) {             // 鼻梁(細い筋)
                    on = ax == 0 && k <= 9 && !(k == 0 && jitter < .5f) && !(k >= 8 && jitter < .35f);
                } else {                         // 流星(長く太い)
                    if (ax == 0) on = k >= 1 && k <= 12;
                    else on = k >= 3 && k <= 10 && jitter > .22f;
                }
            } else if (face == FRONT) {
                on = f >= 2;
            }
            if (!on) return 0;
            return opaque(scale(WHITE, .97f + jitter * .06f));
        }

        // ---- 鞍掛け布 ----
        private int blanket(int face, int lx, int ly, int fw, int fh, int px, int py) {
            int base = silks == 0 ? 0x888888 : silks;
            int trim = luminance(base) > 150 ? 0x202020 : 0xF2F2F2;
            int col = scale(base, .96f + hash(s2, px, py, 43) * .08f);
            boolean border = false;
            if (face == TOP) border = lx == 0 || lx == fw - 1 || ly == 0 || ly == fh - 1;
            else if (face == NEGX || face == POSX) border = ly == 0 || ly == fh - 1;
            else if (face == FRONT || face == BACK) border = ly == fh - 1;
            if (border) col = trim;
            if (number > 0 && (face == NEGX || face == POSX) && digitPixel(number, lx, ly, fw)) col = trim;
            return col;
        }

        private static final String[] FONT = {
                "111101101101111", "010110010010111", "111001111100111", "111001111001111", "101101111001001",
                "111100111001111", "111100111101111", "111001001001001", "111101111101111", "111101111001111"};

        /** 3x5 ピクセルフォントで 1〜2 桁の馬番を描く(面は幅7・高さ7)。 */
        private boolean digitPixel(int n, int lx, int ly, int fw) {
            if (ly < 1 || ly > 5) return false;
            int row = ly - 1;
            int tens = n / 10 % 10, ones = n % 10;
            if (n >= 10) {
                if (lx >= 0 && lx <= 2) return FONT[tens].charAt(row * 3 + lx) == '1';
                if (lx >= 4 && lx <= 6) return FONT[ones].charAt(row * 3 + lx - 4) == '1';
                return false;
            }
            int off = (fw - 3) / 2;
            if (lx >= off && lx < off + 3) return FONT[ones].charAt(row * 3 + lx - off) == '1';
            return false;
        }
    }
}
