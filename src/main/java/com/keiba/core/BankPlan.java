package com.keiba.core;

import java.util.*;

/**
 * 銀行の設計図(Minecraft に依存しない幾何だけ)。ブロックの置き方は mc.world.BankBuilder。
 * 店ローカル座標: u=左右(入口から奥を向いて右が +u)、w=奥行き(入口の前の道が負、建物の入口が w=2)、h=高さ(地上の床が 0、地下は負)。
 * 小さな銀行(S)と大きな銀行(L)で寸法だけが違う。地下の金庫は、1階の階段(右手前)から降りる。
 */
public final class BankPlan {
    private BankPlan() {}

    public static final int W0 = 2;                 // 建物の入口の壁
    public static final int STEPS = 8;              // 階段の段数(地下の床まで)
    public static final int BASE_H = -9;            // 地下の床ブロックの高さ(立つのは -8)
    public static final int HEIGHT = 14;            // 保護する高さ(地上)
    public static final int DEPTH_DOWN = 12;        // 保護する深さ(地下)

    /** 大きさごとの寸法。 */
    public static final class Dim {
        public final String size;
        public final int u;            // 壁の位置(±u)
        public final int w1;           // 奥の壁
        public final int wh;           // 壁の高さ(屋根は h=wh)
        public final int counterW;     // 受付カウンターの奥行き位置
        public final int counterU0, counterU1;   // カウンターの左右の範囲
        public final int stairU0, stairU1, stairW0;   // 階段(u0..u1 の幅、w0 から奥へ STEPS 段)
        public final int bu, bw1;      // 地下の壁(±bu, w=W0+1..bw1)
        public final int partU;        // 金庫との仕切り壁の u
        public final int doorW;        // 金庫の扉の中央(w)
        public final int[] tellers;    // 受付窓口の u
        Dim(String size, int u, int w1, int wh, int counterW, int cu0, int cu1, int su0, int su1, int sw0, int bu, int bw1, int partU, int doorW, int[] tellers) {
            this.size = size; this.u = u; this.w1 = w1; this.wh = wh; this.counterW = counterW; counterU0 = cu0; counterU1 = cu1;
            stairU0 = su0; stairU1 = su1; stairW0 = sw0; this.bu = bu; this.bw1 = bw1; this.partU = partU; this.doorW = doorW; this.tellers = tellers;
        }
        public int halfWidth() { return u + 2; }
        public int depth() { return w1 + 2; }
        public boolean large() { return "L".equals(size); }
    }
    private static final Dim S = new Dim("S", 7, 15, 6, 8, -6, 6, 5, 6, 3, 7, 14, -1, 11, new int[]{-4, -1, 2});
    private static final Dim L = new Dim("L", 12, 26, 9, 14, -11, 11, 10, 11, 3, 12, 26, -3, 11, new int[]{-8, -4, 0, 4});

    public static Dim dim(String size) { return "L".equals(size) ? L : S; }

    /** 場所の名前 → ローカル座標。 */
    public static final class Spot {
        public final String name; public final int u, w, h;
        Spot(String n, int u, int w, int h) { name = n; this.u = u; this.w = w; this.h = h; }
    }

    /** 人(受付・警備員)の持ち場。警備員は先頭ほど先に置く(レベルが上がるほど増える)。 */
    public static List<Spot> guardSpots(String size) {
        Dim d = dim(size);
        List<Spot> l = new ArrayList<>();
        l.add(new Spot("g:vault", d.partU + 2, d.doorW, -8));          // 金庫の扉の前
        l.add(new Spot("g:door", -2, W0 + 2, 0));                      // 入口の内側(左)
        l.add(new Spot("g:door2", 2, W0 + 2, 0));                      // 入口の内側(右)
        l.add(new Spot("g:stair", d.stairU0 - 2, d.stairW0 + STEPS + 1, -8));   // 階段の下
        l.add(new Spot("g:hall", -d.u + 3, d.counterW - 3, 0));         // ロビーの端
        l.add(new Spot("g:back", -d.u + 3, d.counterW + 3, 0));        // 受付の奥(左)
        l.add(new Spot("g:corr", d.partU + 3, d.doorW - 4, -8));       // 地下の廊下
        l.add(new Spot("g:corr2", d.partU + 4, d.doorW + 2, -8));      // 地下の廊下の奥
        return l;
    }

    public static List<Spot> tellerSpots(String size) {
        Dim d = dim(size);
        List<Spot> l = new ArrayList<>();
        for (int i = 0; i < d.tellers.length; i++) l.add(new Spot("t" + i, d.tellers[i], d.counterW + 2, 0));
        return l;
    }

    /** 警備員の数(レベル1=2人 … 5=6人。持ち場の数まで)。 */
    public static int guardCount(String size, int level) {
        int n = (int) TradeSettings.l("bank.guard.base") + (int) TradeSettings.l("bank.guard.perLevel") * Math.max(1, Math.min(5, level));
        return Math.max(0, Math.min(Math.min(guardSpots(size).size(), (int) TradeSettings.l("bank.guard.max")), n));
    }

    /** 警備隊(敵モブ)の種類。番号は設定「bank.mob.typeN」の値。 */
    public static final String[] MOB_IDS = {"zombie", "husk", "vindicator", "piglin_brute", "wither_skeleton", "spider", "cave_spider", "ravager"};
    public static final String[] MOB_NAMES = {"ゾンビ", "ハスク", "ヴィンディケーター", "ピグリンブルート", "ウィザースケルトン", "クモ", "洞窟グモ", "ラヴェジャー"};

    /** 警備隊の仕様(レベル別。設定から読む)。 */
    public static final class MobSpec {
        public final int type, count; public final double hp, dmg, speed, armor;
        MobSpec(int type, int count, double hp, double dmg, double speed, double armor) { this.type = type; this.count = count; this.hp = hp; this.dmg = dmg; this.speed = speed; this.armor = armor; }
        public String id() { return MOB_IDS[type]; }
    }

    /** 警備隊の仕様。人数は、大きさ(S/L)の倍率と、世界の上限で決まる。 */
    public static MobSpec mobSpec(String size, int level) {
        int lv = Math.max(1, Math.min(5, level));
        int type = Math.max(0, Math.min(MOB_IDS.length - 1, TradeSettings.i("bank.mob.type" + lv)));
        double mul = TradeSettings.get("bank.mob.size" + ("L".equals(size) ? "MulL" : "MulS")) / 100.0;
        int count = (int) Math.max(0, Math.min(TradeSettings.l("bank.mob.cap"), Math.round(TradeSettings.get("bank.mob.count" + lv) * mul)));
        double hp = Math.max(1, TradeSettings.get("bank.mob.hp" + lv) * TradeSettings.get("bank.mob.hpMul") / 100.0);
        double dmg = Math.max(0, TradeSettings.get("bank.mob.dmg" + lv) * TradeSettings.get("bank.mob.hurtMul") / 100.0);
        return new MobSpec(type, count, hp, dmg, TradeSettings.get("bank.mob.spd" + lv) / 100.0, TradeSettings.get("bank.mob.armor" + lv));
    }

    /** 警備員のランク名と色(レベル順)。 */
    public static final String[] RANK = {"見習い警備", "警備員", "主任警備", "警備隊長", "特別警備隊"};
    public static final int[] RANK_COLOR = {0x8A8F98, 0x3E8E5A, 0x3A6FD8, 0x8A4FC8, 0xD03A3A};
    public static String rankName(int level) { return RANK[Math.max(1, Math.min(5, level)) - 1]; }
    public static int rankColor(int level) { return RANK_COLOR[Math.max(1, Math.min(5, level)) - 1]; }

    // ---- 座標変換(他の建物と同じ向きの規則)
    public static int[] world(int ox, int oy, int oz, int rot, int u, int w, int h) { return SaleHallPlan.world(ox, oy, oz, rot, u, w, h); }

    public static int[] spotWorld(Spot s, int ox, int oy, int oz, int rot) { return world(ox, oy, oz, rot, s.u, s.w, s.h); }

    /** 受付窓口として使える(右クリックで銀行の画面が開く)ローカル座標か。 */
    public static boolean isTeller(String size, int u, int w, int h) {
        Dim d = dim(size);
        if (u < d.counterU0 || u > d.counterU1) return false;
        return (w == d.counterW && h >= 0 && h <= 2) || (w == d.counterW - 1 && h >= 0 && h <= 1);   // カウンター・窓・客側の机の上
    }

    /** 金庫の扉(錠の板)のローカル座標か。扉は仕切りの壁、高さ -8..-6 の3×3、中央の h=-7。 */
    public static boolean isVaultLock(String size, int u, int w, int h) {
        Dim d = dim(size);
        return u == d.partU && w == d.doorW && h == -7;
    }

    /** 金庫の扉の面(ローカル、広さ)に含まれるか(扉の周りを右クリックしても開くように)。 */
    public static boolean isVaultDoor(String size, int u, int w, int h) {
        Dim d = dim(size);
        return u == d.partU && Math.abs(w - d.doorW) <= 1 && h >= -8 && h <= -6;
    }

    /** 全体の範囲 [minX, minZ, maxX, maxZ](余白 pad つき)。 */
    public static int[] bounds(String size, int ox, int oz, int rot, int pad) {
        Dim d = dim(size);
        int hw = d.halfWidth(), dp = d.depth();
        int[][] c = {{-hw, -2}, {hw, -2}, {-hw, dp}, {hw, dp}};
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (int[] p : c) {
            int[] w = world(ox, 0, oz, rot, p[0], p[1], 0);
            minX = Math.min(minX, w[0]); maxX = Math.max(maxX, w[0]); minZ = Math.min(minZ, w[2]); maxZ = Math.max(maxZ, w[2]);
        }
        return new int[]{minX - pad, minZ - pad, maxX + pad, maxZ + pad};
    }

    /** 入口側(店の外)を向くヨー角(度)。 */
    public static float yawToGate(int rot) { return FarmPlan.yawToGate(rot); }

    /** 受付や警備員が、建物の中を向く(入口と反対)ヨー角。 */
    public static float yawInside(int rot) { return yawToGate(rot) + 180f; }
}
