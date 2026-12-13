package com.keiba.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * プレイヤーの牧場施設。6種類の施設にレベル(1〜5)があり、レベルが訓練の効きと「訓練で伸ばせる上限」を決める。
 * 値は Store の NS_FARMS にプレイヤーUUIDをキーに保存する。
 */
public final class Farm {
    public enum Facility {
        SLOPE("坂路", "パワー・スタミナの訓練。脚元を鍛える"),
        WOOD("ウッドチップ", "スタミナ・賢さの訓練。脚に優しい"),
        DIRT("ダートコース", "パワーの訓練"),
        TURF("芝コース", "スピードの訓練"),
        POOL("プール", "柔軟・スタミナの訓練。怪我をしにくい"),
        PADDOCK("放牧地", "休養の回復量と、やる気の回復");
        public final String label, note;
        Facility(String l, String n) { label = l; note = n; }
    }

    public static final int MAX_LEVEL = 5;
    /** レベル N-1 → N に上げる費用(G)。管理画面の「牧場・施設・料金」で変えられる。 */
    public static long costTo(int lv) { return lv < 2 || lv > MAX_LEVEL ? 0 : TradeSettings.l("ranch.upgrade" + lv); }
    /** レベルごとの「訓練で伸ばせる上限」(素質に対する割合)。 */
    public static double capAt(int lv) { return TradeSettings.get("ranch.cap" + Math.max(1, Math.min(MAX_LEVEL, lv))) / 100.0; }

    public final String ownerUuid;
    public String ownerName = "";
    public final int[] level = new int[Facility.values().length];

    public Farm(String ownerUuid) {
        this.ownerUuid = ownerUuid;
        java.util.Arrays.fill(level, 1);
    }

    public int level(Facility f) { return level[f.ordinal()]; }

    public void setLevel(Facility f, int lv) { level[f.ordinal()] = Math.max(1, Math.min(MAX_LEVEL, lv)); }

    public static double capFor(int lv) { return capAt(lv); }

    /** 実効レベル(小数)に対する上限係数(線形補間)。 */
    public static double capFor(double lv) {
        lv = Math.max(1, Math.min(MAX_LEVEL, lv));
        int a = (int) Math.floor(lv), b = Math.min(MAX_LEVEL, a + 1);
        return capAt(a) + (capAt(b) - capAt(a)) * (lv - a);
    }

    /** 次のレベルへの費用。最大なら -1。 */
    public long upgradeCost(Facility f) {
        int lv = level(f);
        return lv >= MAX_LEVEL ? -1 : costTo(lv + 1);
    }

    /** 訓練の種類ごとの主な施設(能力のindex: 0スピード 1スタミナ 2パワー 3賢さ 4柔軟)。 */
    public static Facility facilityFor(int stat) {
        switch (stat) {
            case 0: return Facility.TURF;
            case 1: return Facility.SLOPE;
            case 2: return Facility.DIRT;
            case 3: return Facility.WOOD;
            default: return Facility.POOL;
        }
    }

    /** 副次の施設(あれば、主施設との平均で効きを決める)。 */
    public static Facility secondaryFor(int stat) {
        switch (stat) {
            case 1: return Facility.WOOD;
            case 2: return Facility.SLOPE;
            case 4: return Facility.POOL;
            default: return null;
        }
    }

    /** その能力の訓練に効く実効レベル(主施設60% + 副施設40%。副施設がなければ主施設)。 */
    public double effectiveLevel(int stat) {
        Facility p = facilityFor(stat), s = secondaryFor(stat);
        if (s == null || s == p) return level(p);
        return 0.6 * level(p) + 0.4 * level(s);
    }

    public Map<String, Object> toMap() {
        List<Object> l = new ArrayList<>();
        for (int v : level) l.add(v);
        return Json.map("owner", ownerUuid, "ownerName", ownerName, "levels", l);
    }

    public static Farm fromMap(String uuid, Map<String, Object> m) {
        Farm f = new Farm(uuid);
        if (m == null) return f;
        f.ownerName = Json.str(m, "ownerName", "");
        List<Object> l = Json.list(m, "levels");
        for (int i = 0; i < Math.min(l.size(), f.level.length); i++) f.level[i] = Math.max(1, Math.min(MAX_LEVEL, ((Number) l.get(i)).intValue()));
        return f;
    }

    public static Farm load(Store s, String uuid) { return fromMap(uuid, s.getMap(Store.NS_FARMS, uuid)); }

    public void save(Store s) { s.putMap(Store.NS_FARMS, ownerUuid, toMap()); }

    /** アップグレード。お金が足りなければ理由を返す(成功は null)。 */
    public String upgrade(Facility f, Economy eco) {
        long cost = upgradeCost(f);
        if (cost < 0) return f.label + "は最高レベルです";
        if (!eco.withdraw(ownerUuid, cost)) return "お金が足りません(必要 " + Money.fmt(cost) + ")";
        level[f.ordinal()]++;
        return null;
    }
}
