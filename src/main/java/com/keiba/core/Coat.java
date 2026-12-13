package com.keiba.core;

import java.util.Map;

/**
 * 毛色・柄の遺伝子型と表現型。
 * 実際の馬の毛色遺伝に近い単純モデル(各遺伝子座は2アリル。ビットで表す)。
 * 仔は各座で両親から1アリルずつ受け取る。さらに COLOR_RANDOM_CHANCE の確率で「完全ランダムな毛色」になる。
 */
public final class Coat {
    // 遺伝子座のインデックス
    public static final int E = 0;   // 黒色素(あり=E_)
    public static final int A = 1;   // アグーチ(あり=鹿毛系)
    public static final int CR = 2;  // クリーム希釈(1コピー=パロミノ/月毛、2コピー=白っぽい)
    public static final int G = 3;   // 芦毛
    public static final int RN = 4;  // ローン
    public static final int TO = 5;  // トビアノ(パイント)
    public static final int DP = 6;  // 連銭(ダップル)
    public static final int W = 7;   // 白毛
    public static final int LOCI = 8;

    /** 各座の「優性アリルを持つ確率」(集団頻度)。 */
    private static final double[] FREQ = {0.62, 0.55, 0.10, 0.07, 0.05, 0.05, 0.06, 0.01};

    /** 各座2ビット: bit0=父由来, bit1=母由来。1=優性アリル(上の表の「あり」)。 */
    public int[] geno = new int[LOCI];
    /** 濃淡 0(淡)〜4(濃)。黒鹿毛/栃栗毛などの差を作る。 */
    public int shade = 2;
    /** 顔: 0なし 1星 2鼻梁 3流星 */
    public int face = 0;
    /** 四肢の白斑 0なし 1球節 2靴下 3長靴下 (左前,右前,左後,右後) */
    public int[] legs = new int[4];
    /** 柄の乱数種(テクスチャのノイズ用) */
    public long patternSeed = 1;

    public Coat copy() {
        Coat c = new Coat();
        c.geno = geno.clone(); c.shade = shade; c.face = face; c.legs = legs.clone(); c.patternSeed = patternSeed;
        return c;
    }

    // ------------------------------------------------------------ 生成
    public static Coat random(Rng rng) {
        Coat c = new Coat();
        for (int i = 0; i < LOCI; i++) {
            int b0 = rng.chance(FREQ[i]) ? 1 : 0;
            int b1 = rng.chance(FREQ[i]) ? 1 : 0;
            c.geno[i] = b0 | (b1 << 1);
        }
        // 2コピーのクリームや白毛は稀にしたいので、クリームは多くても1コピーに近づける
        if (c.geno[CR] == 3 && rng.chance(0.85)) c.geno[CR] = 1;
        c.shade = Math.max(0, Math.min(4, (int) Math.round(2 + rng.gaussian() * 1.1)));
        c.face = rng.chance(0.45) ? rng.nextInt(1, 3) : 0;
        for (int i = 0; i < 4; i++) c.legs[i] = rng.chance(0.3) ? rng.nextInt(1, 3) : 0;
        c.patternSeed = rng.nextLong();
        return c;
    }

    /** 両親から仔の毛色を作る。randomChance の確率で完全ランダム、そうでなければメンデル遺伝+微小変異。 */
    public static Coat inherit(Coat sire, Coat dam, Rng rng, double randomChance, double mutation) {
        if (rng.chance(randomChance)) return random(rng);
        Coat c = new Coat();
        for (int i = 0; i < LOCI; i++) {
            int a = pickAllele(sire.geno[i], rng);
            int b = pickAllele(dam.geno[i], rng);
            if (rng.chance(mutation)) a = rng.chance(FREQ[i]) ? 1 : 0;
            if (rng.chance(mutation)) b = rng.chance(FREQ[i]) ? 1 : 0;
            c.geno[i] = a | (b << 1);
        }
        // 濃淡は両親の平均付近
        c.shade = Math.max(0, Math.min(4, (int) Math.round((sire.shade + dam.shade) / 2.0 + rng.gaussian() * 0.7)));
        // 顔の模様
        Coat src = rng.chance(0.5) ? sire : dam;
        c.face = src.face;
        if (rng.chance(0.18)) c.face = Math.max(0, Math.min(3, c.face + (rng.chance(0.5) ? 1 : -1)));
        for (int i = 0; i < 4; i++) {
            Coat s2 = rng.chance(0.5) ? sire : dam;
            c.legs[i] = s2.legs[i];
            if (rng.chance(0.15)) c.legs[i] = Math.max(0, Math.min(3, c.legs[i] + (rng.chance(0.5) ? 1 : -1)));
        }
        c.patternSeed = rng.nextLong();
        return c;
    }

    /** {@link #recolor} で指定できる毛色・模様の種類(闇市の毛色アイテムが使う)。 */
    public static final java.util.List<String> RECOLOR_KINDS = java.util.List.of("chestnut", "bay", "darkbay", "black", "palomino", "buckskin", "grey", "white", "roan", "pinto", "dapple", "random");

    /**
     * 毛色を指定の種類に変えた新しい毛色を返す(顔の模様・足の白斑・模様の種は残す)。
     * chestnut=栗毛 / bay=鹿毛 / darkbay=黒鹿毛 / black=青毛 / palomino=月毛 / buckskin=河原毛 / grey=芦毛 / white=白毛 /
     * roan=ローン・pinto=パイント・dapple=連銭(いまの毛色に模様を足す) / random=完全に引き直す。
     */
    public Coat recolor(String kind, Rng rng) {
        if ("random".equals(kind)) { Coat r = random(rng); r.face = face; r.legs = legs.clone(); return r; }
        Coat c = copy();
        switch (kind) {
            case "roan": c.geno[RN] = 1; return c;
            case "pinto": c.geno[TO] = 1; return c;
            case "dapple": c.geno[DP] = 1; return c;
            case "grey": c.geno[W] = 0; c.geno[G] = 1; return c;
            case "white": c.geno[W] = 1; return c;
            default: break;
        }
        // 単色: 芦毛・白毛・模様をいったん外してから、色の遺伝子を決める
        c.geno[G] = 0; c.geno[W] = 0; c.geno[RN] = 0; c.geno[TO] = 0; c.geno[DP] = 0; c.geno[CR] = 0;
        switch (kind) {
            case "chestnut": c.geno[E] = 0; c.shade = 2; break;
            case "bay": c.geno[E] = 1; c.geno[A] = 1; c.shade = 2; break;
            case "darkbay": c.geno[E] = 1; c.geno[A] = 1; c.shade = 3; break;
            case "black": c.geno[E] = 1; c.geno[A] = 0; c.shade = 2; break;
            case "palomino": c.geno[E] = 0; c.geno[CR] = 1; c.shade = 2; break;
            case "buckskin": c.geno[E] = 1; c.geno[A] = 1; c.geno[CR] = 1; c.shade = 2; break;
            default: throw new IllegalArgumentException("知らない毛色: " + kind);
        }
        return c;
    }

    private static int pickAllele(int g, Rng rng) {
        return rng.chance(0.5) ? (g & 1) : ((g >> 1) & 1);
    }

    // ------------------------------------------------------------ 表現型
    private int n(int locus) { return Integer.bitCount(geno[locus]); }
    private boolean has(int locus) { return geno[locus] != 0; }

    public boolean isWhite() { return has(W); }
    public boolean isGrey() { return !isWhite() && has(G); }
    public boolean isRoan() { return !isWhite() && has(RN); }
    public boolean isPinto() { return !isWhite() && has(TO); }
    public boolean isDapple() { return has(DP); }

    /** 基本毛色(白毛・芦毛を除く): 0栗 1鹿 2黒 */
    public int baseKind() {
        if (!has(E)) return 0;
        return has(A) ? 1 : 2;
    }

    /** 日本の競馬での毛色名。 */
    public String japaneseName() {
        if (isWhite()) return "白毛";
        if (isGrey()) return "芦毛";
        int cream = n(CR);
        int k = baseKind();
        if (cream >= 2) return "白っぽい月毛";
        if (cream == 1) return k == 0 ? "月毛" : k == 1 ? "河原毛" : "薄墨毛";
        String base;
        if (k == 0) base = shade >= 4 ? "栃栗毛" : "栗毛";
        else if (k == 1) base = shade >= 4 ? "青鹿毛" : shade >= 3 ? "黒鹿毛" : "鹿毛";
        else base = "青毛";
        return base;
    }

    /** 全身の基本色(RGB)。 */
    public int bodyColor() {
        if (isWhite()) return 0xF2F0EA;
        if (isGrey()) return 0xB9BDC1;
        int cream = n(CR);
        int k = baseKind();
        int s = shade;
        if (cream >= 2) return 0xEBDDBE;
        int c;
        if (k == 0) c = lerp(0xC87A3A, 0x6E3B22, s / 4.0);          // 栗毛 〜 栃栗毛
        else if (k == 1) c = lerp(0xA5622C, 0x3F2418, s / 4.0);     // 鹿毛 〜 青鹿毛
        else c = lerp(0x2A2A2E, 0x151517, s / 4.0);                   // 青毛
        if (cream == 1) {
            if (k == 0) c = lerp(0xE8C27A, 0xD8AE62, s / 4.0);        // 月毛
            else if (k == 1) c = lerp(0xD1A964, 0xB8904F, s / 4.0);   // 河原毛
            else c = lerp(0x6A6258, 0x4E473F, s / 4.0);               // 薄墨毛
        }
        return c;
    }

    /** 四肢の先・鼻先・たてがみ以外の「ポイント」色。 */
    public int pointColor() {
        if (isWhite()) return 0xE0DDD6;
        if (isGrey()) return 0x8E9296;
        int k = baseKind();
        int cream = n(CR);
        if (cream >= 2) return 0xDACBA8;
        if (k == 1) return cream == 1 ? 0x2B2420 : 0x1B1512;       // 鹿毛系は黒いポイント
        if (k == 2) return 0x101012;
        return bodyColor();                                          // 栗毛系はポイントも同色
    }

    /** たてがみ・尾の色。 */
    public int maneColor() {
        if (isWhite()) return 0xF2F0EA;
        if (isGrey()) return 0x9AA0A6;
        int k = baseKind();
        int cream = n(CR);
        if (cream >= 2) return 0xF4ECD8;
        if (k == 0) return cream == 1 ? 0xF1E6CB : lerp(0xD79A58, 0x4A2A1A, shade / 4.0); // 栗毛は淡い/亜麻色〜濃い
        if (k == 1) return cream == 1 ? 0x2B2420 : 0x1A1512;
        return 0x101012;
    }

    private static int lerp(int a, int b, double t) {
        int r = (int) Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }

    public String describe() {
        StringBuilder sb = new StringBuilder(japaneseName());
        if (isRoan()) sb.append("・ローン");
        if (isPinto()) sb.append("・パイント");
        if (isDapple()) sb.append("・連銭");
        String[] fn = {"", "星", "鼻梁", "流星"};
        if (face > 0) sb.append(" ").append(fn[face]);
        int socks = 0;
        for (int l : legs) if (l > 0) socks++;
        if (socks > 0) sb.append(" 白斑").append(socks).append("肢");
        return sb.toString();
    }

    /** テクスチャキャッシュ用のキー。 */
    public String key() {
        StringBuilder sb = new StringBuilder();
        for (int g : geno) sb.append(g);
        sb.append('/').append(shade).append('/').append(face).append('/');
        for (int l : legs) sb.append(l);
        sb.append('/').append(patternSeed);
        return sb.toString();
    }

    // ------------------------------------------------------------ JSON
    public Map<String, Object> toMap() {
        java.util.List<Object> g = new java.util.ArrayList<>();
        for (int x : geno) g.add(x);
        java.util.List<Object> l = new java.util.ArrayList<>();
        for (int x : legs) l.add(x);
        return Json.map("geno", g, "shade", shade, "face", face, "legs", l, "seed", patternSeed);
    }

    public static Coat fromMap(Map<String, Object> m) {
        Coat c = new Coat();
        java.util.List<Object> g = Json.list(m, "geno");
        for (int i = 0; i < Math.min(LOCI, g.size()); i++) c.geno[i] = ((Number) g.get(i)).intValue();
        c.shade = Json.i(m, "shade", 2);
        c.face = Json.i(m, "face", 0);
        java.util.List<Object> l = Json.list(m, "legs");
        for (int i = 0; i < Math.min(4, l.size()); i++) c.legs[i] = ((Number) l.get(i)).intValue();
        c.patternSeed = Json.l(m, "seed", 1);
        return c;
    }
}
