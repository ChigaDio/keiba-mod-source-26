package com.keiba.core;

import com.keiba.core.DummyHorse.Cls;
import com.keiba.core.Enums.*;

import java.util.*;

/** ダミー馬の生成・選び方。 */
public final class Dummies {
    private Dummies() {}

    public static boolean enabled() { return TradeSettings.i("dummy.enabled") != 0; }

    /** 1頭作る(強さは クラスの標準 × ratio ± spread の「弱い方」。ばらつきは片側だけ強い馬が出ないよう上限を1.0に抑える)。 */
    public static DummyHorse generate(Cls cls, Rng rng, SkillLibrary lib, Set<String> usedNames, String id) {
        double ratio = TradeSettings.get("dummy.levelRatio"), spread = TradeSettings.get("dummy.levelSpread");
        double q = Math.max(0.55, Math.min(1.0, ratio + rng.gaussian() * spread));
        // 距離・馬場はばらばらに作る(使うときに、そのレースに合う馬を選ぶ)
        Surface sf = rng.chance(0.62) ? Surface.TURF : Surface.DIRT;
        int[] dists = {1200, 1400, 1600, 1800, 2000, 2400, 3000};
        int dist = dists[rng.nextInt(dists.length)];
        boolean top = cls == Cls.G1 || cls == Cls.G2;
        Entrant e = ComHorses.build(cls.baseLevel * q, top, 0.12, sf, dist, rng, lib, usedNames);
        DummyHorse d = new DummyHorse();
        d.id = id; d.name = e.name; d.cls = cls; d.stats = e.stats; d.apt = e.apt; d.style = e.style; d.skills = e.skills;
        d.silks = e.silks; d.jockeyName = e.jockeyName; d.temper = e.temper;
        return d;
    }

    /** そのクラスの空いているID(d_<クラス>_<番号>)。 */
    public static String nextId(Collection<DummyHorse> all, Cls cls) {
        int max = 0;
        String pre = "d_" + cls.name().toLowerCase() + "_";
        for (DummyHorse d : all) if (d.id.startsWith(pre)) { try { max = Math.max(max, Integer.parseInt(d.id.substring(pre.length()))); } catch (NumberFormatException ignore) { } }
        return pre + String.format("%03d", max + 1);
    }

    /** 事前データ: 各クラスに n 体。同じ引数なら毎回同じ顔ぶれになる。 */
    public static List<DummyHorse> defaults(int perClass, SkillLibrary lib) {
        List<DummyHorse> out = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (Cls c : Cls.values()) {
            if (c == Cls.UNDERGROUND) continue;   // 地下のダミー馬は Underground が別に用意する(50頭・それぞれ異名つき)
            Rng rng = new Rng(0xD0117L * 31 + c.ordinal() * 7919L);
            for (int i = 1; i <= perClass; i++) out.add(generate(c, rng, lib, used, "d_" + c.name().toLowerCase() + "_" + String.format("%03d", i)));
        }
        return out;
    }

    private static double fit(DummyHorse d, Surface sf, int distance) {
        double a = apt(d.apt.surface(sf)), b = apt(d.apt.distance(DistanceType.of(distance)));
        return a * b;
    }
    private static double apt(Apt a) { switch (a) { case S: case A: return 1.0; case B: return 0.7; case C: return 0.4; default: return 0.1; } }

    /**
     * 足りない頭数ぶんのダミー馬を選ぶ(同じ馬は2回出さない。馬場・距離が合う馬ほど選ばれやすい)。
     * @param used すでに出走している馬の名前(同名は避ける)
     * @return 選んだダミー馬。プールが足りなければ、足りないぶんだけ少なく返す
     */
    public static List<DummyHorse> pick(Collection<DummyHorse> pool, RaceDef def, Surface sf, int need, Rng rng, Set<String> used) {
        Cls cls = Cls.of(def);
        List<DummyHorse> cand = new ArrayList<>();
        for (DummyHorse d : pool) if (d.cls == cls && !used.contains(d.name)) cand.add(d);
        cand.sort(Comparator.comparing(d -> d.id));   // プールの並びに依らず、同じ乱数なら同じ結果
        List<DummyHorse> out = new ArrayList<>();
        while (out.size() < need && !cand.isEmpty()) {
            double sum = 0; double[] w = new double[cand.size()];
            for (int i = 0; i < w.length; i++) { w[i] = 0.15 + fit(cand.get(i), sf, def.distance); sum += w[i]; }
            double r = rng.nextDouble() * sum; int k = 0;
            for (; k < w.length - 1; k++) { r -= w[k]; if (r <= 0) break; }
            out.add(cand.remove(k));
        }
        return out;
    }

    /** クラスごとの件数と能力の平均(管理画面・テスト用)。 */
    public static Map<String, Object> stats(Collection<DummyHorse> all) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Cls c : Cls.values()) {
            int n = 0; long sum = 0; int min = Integer.MAX_VALUE, max = 0;
            for (DummyHorse d : all) if (d.cls == c) { n++; int t = d.stats.total() / 5; sum += t; min = Math.min(min, t); max = Math.max(max, t); }
            m.put(c.name(), Json.map("label", c.label, "count", n, "avg", n == 0 ? 0 : Math.round(sum / (double) n), "min", n == 0 ? 0 : min, "max", max, "base", c.baseLevel));
        }
        return m;
    }
}
