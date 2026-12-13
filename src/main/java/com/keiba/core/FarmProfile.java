package com.keiba.core;

import java.util.*;

/**
 * 生産施設牧場(コンピューターの生産牧場)に固有の設定と状態。CpuOwner の farm に入る(null なら普通のCPU馬主)。
 * 能力・好み・金持ち度などは CpuOwner 側の項目を共有する(目利き・判断・配合・交渉・金持ち度・好きな系統/脚質/スキル/距離など)。
 */
public final class FarmProfile {
    /** 牡馬・繁殖牝馬の最低頭数。これを下回ると、決まった時刻に自動で生成する。-1=全体設定 */
    public int minStallions = -1, minMares = -1;
    /** 所有の上限(幼駒・競走馬・牡馬・繁殖牝馬の合計)。1〜100。0=全体設定 */
    public int capTotal = 0;
    /** セールでなく売買サイトに出す比重(0〜100)。-1=全体設定 */
    public int marketPct = -1;
    /** 幼駒を売りに出すまでの育成期間(馬の年齢・年)。-1=全体設定 */
    public double trainYears = -1;
    /** 1日の定期収入(G)。-1=金持ち度から計算 */
    public long incomePerDay = -1;
    /** 取引の癖: 欲深さ(高いほど高く売りたがる)・人懐っこさ(高いほど友好度が上がりやすい・親しい人に甘い) */
    public int greed = 50, friendliness = 50;

    // ---- 建物(コマンド・Webで建てる)
    public boolean placed, built, buildRequested;
    public String dim = "minecraft:overworld";
    public int x, y, z, rot;

    // ---- 状態(自動で変わる)
    public long lastGenDay = -1, lastBreedMs, lastRunMs;
    /** 馬ID→これまでに出品した回数(売れ残りの判断に使う) */
    public Map<String, Integer> listed = new LinkedHashMap<>();
    /** 馬ID→売り先("market" なら売買サイト、それ以外はセール) */
    public Map<String, String> plan = new LinkedHashMap<>();

    public int minStallions() { return minStallions >= 0 ? minStallions : TradeSettings.i("farm.minStallions"); }
    public int minMares() { return minMares >= 0 ? minMares : TradeSettings.i("farm.minMares"); }
    public int cap() { return Math.max(1, Math.min(100, capTotal > 0 ? capTotal : TradeSettings.i("farm.cap"))); }
    public int marketPct() { return marketPct >= 0 ? marketPct : TradeSettings.i("farm.marketPct"); }
    public double trainYears() { return trainYears >= 0 ? trainYears : TradeSettings.get("farm.foalTrainYears"); }

    public void clampAll() {
        minStallions = Math.max(-1, Math.min(100, minStallions)); minMares = Math.max(-1, Math.min(100, minMares));
        capTotal = Math.max(0, Math.min(100, capTotal));
        marketPct = Math.max(-1, Math.min(100, marketPct));
        trainYears = trainYears < 0 ? -1 : Math.min(3.0, trainYears);
        incomePerDay = incomePerDay < 0 ? -1 : Math.min(Money.MAX_PRICE, incomePerDay);
        greed = CpuOwner.clamp100(greed); friendliness = CpuOwner.clamp100(friendliness);
        if (dim == null || dim.isEmpty()) dim = "minecraft:overworld";
        rot = Math.floorMod(rot, 4);
    }

    public Map<String, Object> toMap() {
        return Json.map("minStallions", minStallions, "minMares", minMares, "capTotal", capTotal, "marketPct", marketPct, "trainYears", trainYears,
                "incomePerDay", incomePerDay, "greed", greed, "friendliness", friendliness,
                "placed", placed, "built", built, "buildRequested", buildRequested, "dim", dim, "x", x, "y", y, "z", z, "rot", rot,
                "lastGenDay", lastGenDay, "lastBreedMs", lastBreedMs, "lastRunMs", lastRunMs,
                "listed", new LinkedHashMap<String, Object>(listed), "plan", new LinkedHashMap<String, Object>(plan));
    }

    public static FarmProfile fromMap(Map<String, Object> m) {
        FarmProfile f = new FarmProfile();
        f.minStallions = Json.i(m, "minStallions", -1); f.minMares = Json.i(m, "minMares", -1); f.capTotal = Json.i(m, "capTotal", 0);
        f.marketPct = Json.i(m, "marketPct", -1); f.trainYears = Json.d(m, "trainYears", -1); f.incomePerDay = Json.l(m, "incomePerDay", -1);
        f.greed = Json.i(m, "greed", 50); f.friendliness = Json.i(m, "friendliness", 50);
        f.placed = Json.b(m, "placed", false); f.built = Json.b(m, "built", false); f.buildRequested = Json.b(m, "buildRequested", false);
        f.dim = Json.str(m, "dim", "minecraft:overworld"); f.x = Json.i(m, "x", 0); f.y = Json.i(m, "y", 64); f.z = Json.i(m, "z", 0); f.rot = Json.i(m, "rot", 0);
        f.lastGenDay = Json.l(m, "lastGenDay", -1); f.lastBreedMs = Json.l(m, "lastBreedMs", 0); f.lastRunMs = Json.l(m, "lastRunMs", 0);
        Map<String, Object> li = Json.obj(m, "listed");
        for (Map.Entry<String, Object> e : li.entrySet()) if (e.getValue() instanceof Number) f.listed.put(e.getKey(), ((Number) e.getValue()).intValue());
        Map<String, Object> pl = Json.obj(m, "plan");
        for (Map.Entry<String, Object> e : pl.entrySet()) f.plan.put(e.getKey(), String.valueOf(e.getValue()));
        f.clampAll();
        return f;
    }
}
