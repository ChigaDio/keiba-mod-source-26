package com.keiba.mc.client.render;

import com.keiba.core.DummyLook;

/**
 * 地下のダミー馬の「見た目」テクスチャ(128x128 ARGB)を手続き生成する。Minecraft に依存しない純Java。
 * 配置は {@link HorseParts}(毛色テクスチャと同じ表)。各箱の展開図を、見た目ごとの色と柄で塗る。
 * 同じ見た目でも個体の番号(variant)で色合い・目の色・たてがみの色が変わる。
 */
public final class LookPainter {
    private LookPainter() {}

    public static int[] paint(String look, int silks, int number) {
        DummyLook lk = DummyLook.of(look);
        int variant = DummyLook.variant(look);
        int[] px = new int[HorseParts.TEX_W * HorseParts.TEX_H];
        Ctx c = new Ctx(lk, variant, silks);
        for (HorseParts.Box b : HorseParts.all()) box(px, b, c);
        for (HorseParts.Box b : HorseParts.extras()) box(px, b, c);
        return px;
    }

    private static void box(int[] px, HorseParts.Box b, Ctx c) {
        int w = b.w, h = b.h, d = b.d;
        for (int ly = 0; ly < d; ly++) for (int lx = 0; lx < w; lx++) {
            put(px, b.u + d + lx, b.v + ly, c.shade(b, 0, lx, ly, w, d, b.u + d + lx, b.v + ly));
            put(px, b.u + d + w + lx, b.v + ly, c.shade(b, 1, lx, ly, w, d, b.u + d + w + lx, b.v + ly));
        }
        for (int ly = 0; ly < h; ly++) {
            for (int lx = 0; lx < d; lx++) {
                put(px, b.u + lx, b.v + d + ly, c.shade(b, 2, lx, ly, d, h, b.u + lx, b.v + d + ly));
                put(px, b.u + d + w + lx, b.v + d + ly, c.shade(b, 4, lx, ly, d, h, b.u + d + w + lx, b.v + d + ly));
            }
            for (int lx = 0; lx < w; lx++) {
                put(px, b.u + d + lx, b.v + d + ly, c.shade(b, 3, lx, ly, w, h, b.u + d + lx, b.v + d + ly));
                put(px, b.u + 2 * d + w + lx, b.v + d + ly, c.shade(b, 5, lx, ly, w, h, b.u + 2 * d + w + lx, b.v + d + ly));
            }
        }
    }

    private static void put(int[] px, int x, int y, int argb) {
        if (x >= 0 && y >= 0 && x < HorseParts.TEX_W && y < HorseParts.TEX_H) px[y * HorseParts.TEX_W + x] = argb;
    }

    // ================================================================ 色の道具
    static int rgb(int c) { return 0xFF000000 | (c & 0xFFFFFF); }

    static int lerp(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t), g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t), bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }

    static int scale(int c, float f) {
        int r = Math.min(255, Math.max(0, (int) (((c >> 16) & 255) * f))), g = Math.min(255, Math.max(0, (int) (((c >> 8) & 255) * f))), b = Math.min(255, Math.max(0, (int) ((c & 255) * f)));
        return (r << 16) | (g << 8) | b;
    }

    static float hash(int x, int y, int s) {
        int h = x * 374761393 + y * 668265263 + s * 1274126177;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }

    /** なめらかな値ノイズ(0〜1)。 */
    static float noise(float x, float y, int s) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y);
        float fx = x - xi, fy = y - yi;
        fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy);
        float a = hash(xi, yi, s), b = hash(xi + 1, yi, s), c = hash(xi, yi + 1, s), d = hash(xi + 1, yi + 1, s);
        return (a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy;
    }

    static float fbm(float x, float y, int s) { return noise(x, y, s) * .6f + noise(x * 2.1f, y * 2.1f, s + 7) * .3f + noise(x * 4.3f, y * 4.3f, s + 13) * .1f; }

    // ================================================================ 見た目ごとの塗り
    private static final class Ctx {
        final DummyLook look;
        final int v, silks;
        final int seed;

        Ctx(DummyLook look, int variant, int silks) { this.look = look; this.v = variant; this.silks = silks; this.seed = look.ordinal() * 31 + variant * 7; }

        boolean isHead(HorseParts.Kind k) { return k == HorseParts.Kind.HEAD; }

        int shade(HorseParts.Box b, int face, int lx, int ly, int fw, int fh, int u, int vv) {
            HorseParts.Kind k = b.kind;
            switch (k) {
                case MARK: return 0;                       // 顔の白斑の層は使わない
                case BLANKET: return silks == 0 ? 0 : rgb(blanket(lx, ly, fw, fh));
                case MANE: case FORELOCK: case TAIL: return rgb(mane(k, ly, fh, u, vv));
                case HORN: return rgb(horn(ly, fh, lx, face));
                case SPIKE: return rgb(spike(ly, fh));
                case WING_ARM: return rgb(wingArm(u, vv));
                case WING_MEM: return rgb(wingMem(face, lx, ly, fw, fh, u, vv));
                case HOOF: return rgb(hoof(u, vv));
                default: break;
            }
            int col = body(k, face, lx, ly, fw, fh, u, vv);
            if (k == HorseParts.Kind.HEAD && (face == 2 || face == 4)) col = headDetail(col, face, lx, ly, fw, fh);
            if (face == 1) col = scale(col, .85f);       // 下面は少し暗く
            return rgb(col);
        }

        int blanket(int lx, int ly, int fw, int fh) {
            boolean edge = lx == 0 || ly == 0 || lx == fw - 1 || ly == fh - 1;
            return edge ? scale(silks, .7f) : silks;
        }

        // ---- 体(胴・首・頭・脚・口先・耳)の地色と柄 ----
        int body(HorseParts.Kind k, int face, int lx, int ly, int fw, int fh, int u, int vv) {
            float n = fbm(u * .21f, vv * .21f, seed);
            float g = hash(u, vv, seed + 3);
            boolean leg = k == HorseParts.Kind.LEG_UPPER || k == HorseParts.Kind.LEG_LOWER;
            switch (look) {
                case OVERLORD: {
                    int base = lerp(0x0A0A0D, 0x1E1B22, n);
                    if (leg && ly > fh - 2) base = lerp(base, 0x3A2A10, .6f);   // 蹄の上に金の縁
                    if (!leg && hash(u / 2, vv / 2, seed + 5) > .93f) base = 0x5A1018;       // 血のような赤い斑
                    return base;
                }
                case CREEPER: {
                    float c = hash(u / 2, vv / 2, seed + 1);
                    int col = c < .34f ? 0x2E6B26 : c < .67f ? 0x4A9A3A : 0x69B84F;
                    return scale(col, .9f + v * .05f + (g - .5f) * .08f);
                }
                case GOLEM: {
                    int stone = v == 1 ? 0xC4C6C8 : v == 3 ? 0xA0A29D : 0x8A8C88;   // 1=鉄っぽい
                    int col = scale(stone, .88f + n * .24f);
                    if (u % 5 == 0 || vv % 5 == 0) col = scale(col, .82f);                // 石のつなぎ目
                    float moss = noise(u * .3f, vv * .3f, seed + 11);
                    if (v != 1 && moss > .68f) col = lerp(col, 0x477E3A, .75f);          // 蔦・苔
                    if (v == 3 && hash(u, vv, seed + 9) > .985f) col = 0xD83A3A;         // ひなげしの赤い花
                    return col;
                }
                case DRAGON: {
                    int base = lerp(0x0E0A14, 0x2B1A40, n);
                    int rowOff = (vv / 3) % 2 == 0 ? 0 : 2;
                    if ((u + rowOff) % 4 == 0 || vv % 3 == 0) base = scale(base, 1.35f);  // うろこの縁
                    return base;
                }
                case PEGASUS: {
                    int col = lerp(0xE9EDF2, 0xFFFFFF, n);
                    if (v == 2 && ly % 2 == 0) col = scale(col, .96f);
                    return scale(col, .95f + (g - .5f) * .06f);
                }
                case BICORN: return lerp(0x120C0E, 0x2A1519, n);
                case UNICORN: return lerp(0xF6EAF2, v % 2 == 0 ? 0xE9E4FA : 0xFFF2E2, n);
                case SKELETON: {
                    int col = lerp(0xE3E0CE, 0xBDBAA6, n);
                    if (k == HorseParts.Kind.BODY && (face == 2 || face == 4) && ly % 3 == 1) col = 0x3A382E;   // あばら骨のすき間
                    if (leg && fh > 3 && ly % 4 == 3) col = 0x6E6B58;                      // 関節
                    return col;
                }
                case ZOMBIE: {
                    int col = lerp(0x5D7C58, 0x405E40, n);
                    float rot = noise(u * .35f, vv * .35f, seed + 17);
                    if (rot > .66f) col = lerp(col, 0x6E5A38, .8f);                       // 腐った部分
                    if (hash(u, vv, seed + 21) > .975f) col = 0xD2CEB2;                    // 骨がのぞく
                    return col;
                }
                case MAGMA: {
                    int base = lerp(0x241615, 0x3A2420, n);
                    float crack = Math.abs(fbm(u * .17f, vv * .17f, seed + 23) - .5f);
                    if (crack < .045f) return crack < .02f ? 0xFFD54A : 0xFF7A1A;         // 溶岩の亀裂
                    return base;
                }
                case FROST: {
                    int col = lerp(0xA9D6EA, 0xE6F6FD, n);
                    if (hash(u, vv, seed + 29) > .955f) col = 0xFFFFFF;                    // 霜のきらめき
                    if (ly % 5 == 2 && g > .6f) col = lerp(col, 0x7DB8D6, .5f);
                    return col;
                }
                case WRAITH: {
                    int col = lerp(0x1B1E36, 0x4A527E, n);
                    if (noise(u * .4f, vv * .25f, seed + 31) > .7f) col = lerp(col, 0x8E9AD8, .5f);   // もやの濃淡
                    return col;
                }
                default: return lerp(0x6B4A32, 0x8A6240, n);
            }
        }

        // 頭の側面: 目(見た目ごとの色)。前端は NEGX で右端、POSX で左端。
        int headDetail(int col, int face, int lx, int ly, int fw, int fh) {
            int fd = face == 2 ? fw - 1 - lx : lx;       // 前端からの距離
            boolean eye = fd >= 2 && fd <= 3 && ly >= 2 && ly <= 3;
            switch (look) {
                case CREEPER: {
                    boolean e = fd >= 2 && fd <= 3 && ly >= 1 && ly <= 2;
                    boolean mouth = (fd >= 2 && fd <= 4 && ly == 3) || (fd >= 2 && fd <= 3 && ly == 4) || (fd == 1 && ly >= 4);
                    return e || mouth ? 0x08140A : col;
                }
                case SKELETON: return eye ? 0x0B0B0B : col;
                case ZOMBIE: return eye ? (fd == 3 ? 0xD8D4C0 : 0x1A1210) : col;
                case GOLEM: return eye ? 0x1D1D1D : col;
                default: break;
            }
            if (!eye) return col;
            return fd == 2 && ly == 2 ? 0xFFFFFF : eyeColor();
        }

        int eyeColor() {
            switch (look) {
                case OVERLORD: return v % 2 == 0 ? 0xFF2A1A : 0xFF8A1A;
                case DRAGON: return new int[] { 0xE040FB, 0xB26BFF, 0xFF3FA4, 0x7DF9FF, 0xA6FF4D }[v % 5];
                case PEGASUS: return 0x3A6EA5;
                case BICORN: return 0xFFB300;
                case UNICORN: return v % 2 == 0 ? 0x8E4FD6 : 0xE0559A;
                case MAGMA: return 0xFFE066;
                case FROST: return 0x1D4F91;
                case WRAITH: return 0xA8FFFF;
                default: return 0x17110F;
            }
        }

        int mane(HorseParts.Kind k, int ly, int fh, int u, int vv) {
            float t = fh <= 1 ? 0f : ly / (float) (fh - 1);   // 根元0 → 先端1
            float s = hash(u, 0, seed + 41);
            switch (look) {
                case OVERLORD: case MAGMA: {             // 炎のたてがみ・尾
                    int a = look == DummyLook.MAGMA ? 0xFFB020 : 0xFF3A12;
                    return lerp(lerp(0x7A0E08, a, t + (s - .5f) * .3f), 0xFFE070, Math.max(0f, t - .55f) * 1.6f);
                }
                case CREEPER: return scale(0x1F5A1A, .8f + s * .4f);
                case GOLEM: return lerp(0x3F7A33, 0x5FA04A, s);       // 蔦
                case DRAGON: return lerp(0x1A0F26, new int[] { 0x9B30FF, 0x6A2CB8, 0xD02FA0, 0x27B7C2, 0x6FC030 }[v % 5], t * .8f + s * .2f);
                case PEGASUS: return lerp(0xBFD6EE, 0xFFFFFF, s);
                case BICORN: return lerp(0x5A0A14, 0xA01828, s);
                case UNICORN: return new int[] { 0xFFB3D9, 0xB8E0FF, 0xD8C0FF, 0xFFF0B0, 0xB8F0D0 }[(int) (s * 5) % 5];
                case SKELETON: return lerp(0x77745F, 0xB9B6A0, s);
                case ZOMBIE: return lerp(0x20301F, 0x3C4F3A, s);
                case FROST: return lerp(0xD8F2FF, 0xFFFFFF, s);
                case WRAITH: return lerp(0x8E9AD8, 0xE0E8FF, t * .6f + s * .3f);
                default: return lerp(0x2A1E16, 0x4A3828, s);
            }
        }

        int horn(int ly, int fh, int lx, int face) {
            float t = fh <= 1 ? 0f : ly / (float) (fh - 1);
            boolean ring = (ly + lx) % 3 == 0;
            switch (look) {
                case UNICORN: return ring ? 0xFFE08A : lerp(0xFFF6D0, 0xFFC94D, t);
                case BICORN: return lerp(0x2A2024, 0xA01020, t * t);
                case FROST: return lerp(0xE6F6FD, 0x7DD0F2, t);
                default: return lerp(0xB9B6A0, 0x4A483A, t);
            }
        }

        int spike(int ly, int fh) {
            float t = fh <= 1 ? 0f : ly / (float) (fh - 1);
            return look == DummyLook.MAGMA ? lerp(0x7A1A08, 0xFF8A1A, 1f - t) : lerp(0x2B1A40, 0xC070FF, 1f - t);
        }

        int wingArm(int u, int vv) {
            switch (look) {
                case PEGASUS: return 0xDADDE3;
                case WRAITH: return 0x39406A;
                default: return lerp(0x1A1020, 0x3A2358, hash(u, vv, seed + 51));
            }
        }

        int wingMem(int face, int lx, int ly, int fw, int fh, int u, int vv) {
            float s = hash(u, vv, seed + 53);
            if (look == DummyLook.PEGASUS) {            // 羽根: 横に並ぶ段ごとに少しずつ色を変える
                int row = (face == 0 || face == 1) ? lx / 2 : ly;
                int col = row % 2 == 0 ? 0xFFFFFF : 0xE6EAF2;
                return (lx + ly) % 4 == 0 ? scale(col, .93f) : col;
            }
            if (look == DummyLook.WRAITH) {              // ぼろぼろの皮膜
                int col = lerp(0x2B2F55, 0x6F78B8, s);
                return ((lx * 3 + ly * 2) % 7 == 0) ? 0x151834 : col;
            }
            int vein = v % 5 == 1 ? 0x27B7C2 : 0xB04CFF;   // 竜の皮膜: 紫の血管
            int col = lerp(0x120A1C, 0x2E1A48, s);
            return (lx % 3 == 0 || ly % 4 == 0) ? lerp(col, vein, .55f) : col;
        }

        int hoof(int u, int vv) {
            switch (look) {
                case OVERLORD: return 0xA07A1C;
                case SKELETON: return 0x5E5B4A;
                case PEGASUS: return 0xE8D9A8;
                case FROST: return 0x4F86A8;
                case MAGMA: return 0xFF6A10;
                case GOLEM: return 0x555753;
                case WRAITH: return 0x7C86C8;
                default: return lerp(0x1A1414, 0x2B2020, hash(u, vv, seed + 61));
            }
        }
    }
}
