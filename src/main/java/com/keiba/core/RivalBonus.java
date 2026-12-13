package com.keiba.core;

import java.util.*;

/**
 * ライバルのボーナス。ライバルになった馬は「血筋」でもつながる: 本馬どうしだけでなく、三代前(ひいじいちゃん)までの祖先どうしが
 * ライバルでも効き目が出る(例: 自分の曽祖父と相手の曽祖父がライバル / 自分の母と相手の祖母がライバル)。
 *
 * 効き目(strength)= Σ [ 祖先どうしのライバル ] (ancDecay ^ (世代a + 世代b)) × (1 + levelBonus × (段階 − 1))、上限 rival.maxStrength。
 *   本馬どうしがライバル(世代0+0)なら 1.0 × 段階の上乗せ。
 * 使い道:
 *   ・種付け: 種牡馬と牝馬の血筋がつながっていると、受胎率と配合の運が上がる(Breeding)。
 *   ・レース: 同じレースにライバルで結ばれた馬がいると、その馬だけ能力が少し上がる(Scheduler.closeEntriesPhase)。
 * 数値はすべて TradeSettings(rival.*)=管理画面の「ライバルのボーナス」。
 */
public final class RivalBonus {
    private RivalBonus() {}

    public static boolean enabled() { return TradeSettings.i("rival.bonusOn") > 0; }

    /** 馬と祖先(世代つき)。世代0=本馬、1=親、2=祖父母、3=曽祖父母。血統表は5世代まで。 */
    static Map<String, Integer> lineOf(Horse h, int gens) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (h == null || h.id == null) return out;
        out.put(h.id, 0);
        int max = Math.min(4, Math.max(0, gens));
        for (int sosa = 2; sosa < 32; sosa++) {
            int g = 31 - Integer.numberOfLeadingZeros(sosa);
            if (g > max) break;
            String e = h.ped == null ? null : h.ped[sosa];
            if (e == null || e.isEmpty()) continue;
            int i = e.indexOf('|');
            String id = i < 0 ? e : e.substring(0, i);
            if (id.isEmpty() || id.startsWith("wild:")) continue;
            out.putIfAbsent(id, g);
        }
        return out;
    }

    /** 2頭の血筋のつながりの強さ。つながりが無ければ 0。 */
    public static double strength(Rivals rv, Horse x, Horse y) {
        if (rv == null || x == null || y == null || !enabled() || x.id == null || x.id.equals(y.id)) return 0;
        int gens = TradeSettings.i("rival.bonusGen");
        double decay = TradeSettings.get("rival.ancDecayPct") / 100.0;
        double lv = TradeSettings.get("rival.levelBonusPct") / 100.0;
        Map<String, Integer> lx = lineOf(x, gens), ly = lineOf(y, gens);
        double sum = 0;
        for (Map.Entry<String, Integer> a : lx.entrySet()) {
            Map<String, Integer> ps = rv.partners(a.getKey());
            if (ps.isEmpty()) continue;
            for (Map.Entry<String, Integer> p : ps.entrySet()) {
                Integer gb = ly.get(p.getKey());
                if (gb == null || a.getKey().equals(p.getKey())) continue;
                sum += Math.pow(decay, a.getValue() + gb) * (1 + lv * (p.getValue() - 1));
            }
        }
        return Math.min(TradeSettings.get("rival.maxStrength"), sum);
    }

    /** 種付けの受胎率の上乗せ(0〜1。ポイントを割合にしたもの)。 */
    public static double conceptionBonus(double strength) {
        return Math.min(TradeSettings.get("rival.breedMaxPct"), strength * TradeSettings.get("rival.breedConceptionPct")) / 100.0;
    }

    /** 配合の運の上乗せ(0〜1)。 */
    public static double luckBonus(double strength) { return strength * TradeSettings.get("rival.breedLuckPct") / 100.0; }

    /**
     * 出走表の確定時に呼ぶ。ライバルで結ばれた馬どうしが同じレースにいれば、その馬の能力を少し上げる(出走表に焼き込む=再構築しても同じ結果)。
     * horses=記録のある馬。返り値=能力が上がった馬の数。
     */
    public static int applyToField(Rivals rv, List<Entrant> field, Map<String, Horse> horses) {
        if (rv == null || field == null || horses == null || !enabled()) return 0;
        int n = field.size();
        double[] st = new double[n];
        for (int i = 0; i < n; i++) {
            Horse hi = horses.get(field.get(i).id);
            if (hi == null) continue;
            for (int j = i + 1; j < n; j++) {
                Horse hj = horses.get(field.get(j).id);
                if (hj == null) continue;
                double s = strength(rv, hi, hj);
                if (s > 0) { st[i] += s; st[j] += s; }
            }
        }
        int cnt = 0;
        double base = TradeSettings.get("rival.raceBonusPct"), cap = TradeSettings.get("rival.raceBonusMaxPct");
        for (int i = 0; i < n; i++) {
            if (st[i] <= 0) continue;
            double pct = Math.min(cap, base * st[i]);
            if (pct <= 0) continue;
            Entrant e = field.get(i);
            Stats s = e.stats.copy();
            for (int k = 0; k < 5; k++) s.set(k, (int) Math.round(s.get(k) * (1 + pct / 100.0)));
            e.stats = s;
            cnt++;
        }
        return cnt;
    }

    /** 出走表のうち、ライバルで結ばれた馬の組(説明の記事用)。 */
    public static List<String[]> linkedPairs(Rivals rv, List<Entrant> field, Map<String, Horse> horses) {
        List<String[]> out = new ArrayList<>();
        if (rv == null || field == null || horses == null || !enabled()) return out;
        for (int i = 0; i < field.size(); i++) for (int j = i + 1; j < field.size(); j++) {
            Horse a = horses.get(field.get(i).id), b = horses.get(field.get(j).id);
            if (a == null || b == null) continue;
            if (strength(rv, a, b) > 0) out.add(new String[]{a.name, b.name, rv.areRivals(a.id, b.id) ? "direct" : "blood"});
        }
        return out;
    }
}
