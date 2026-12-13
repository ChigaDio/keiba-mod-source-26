package com.keiba.core;

import com.keiba.core.Enums.Sex;

import java.util.*;

/** リーディング(種牡馬・繁殖牝馬・馬・馬主)と殿堂。保存済みの馬データから都度計算する。 */
public final class Rankings {
    private Rankings() {}

    /** 殿堂入りの条件。引退した馬が、G1を2勝以上・通算10勝以上・賞金10万G以上・産駒のG1が3勝以上のどれかを満たす。 */
    public static int HOF_G1 = 2, HOF_WINS = 10, HOF_OFFSPRING_G1 = 3;
    public static long HOF_EARNINGS = 100_000L * Money.K;

    public static boolean eligibleForHall(Horse h) {
        if (!h.retired) return false;
        return h.g1Wins >= HOF_G1 || h.wins >= HOF_WINS || h.earnings >= HOF_EARNINGS || h.offspringG1 >= HOF_OFFSPRING_G1;
    }

    /** 引退馬の殿堂入りを(まだなら)付与する。付与した馬の数。 */
    public static int inductAll(Collection<Horse> horses, long nowMs) {
        int n = 0;
        for (Horse h : horses) if (h.hallOfFameMs == 0 && eligibleForHall(h)) { h.hallOfFameMs = nowMs; n++; }
        return n;
    }

    private static Map<String, Object> horseRow(Horse h) {
        return Json.map("id", h.id, "name", h.name, "owner", h.ownerName, "sex", h.sex.name(), "runs", h.runs, "wins", h.wins, "g1Wins", h.g1Wins,
                "earnings", h.earnings, "offspringWins", h.offspringWins, "offspringG1", h.offspringG1, "studCount", h.studCount,
                "studFee", h.studFee, "retired", h.retired, "hallOfFame", h.hallOfFameMs > 0, "lineage", h.lineage);
    }

    private static <T> List<Object> top(List<T> src, Comparator<T> cmp, int limit, java.util.function.Function<T, Object> f) {
        List<T> l = new ArrayList<>(src);
        l.sort(cmp);
        List<Object> out = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, l.size()); i++) out.add(f.apply(l.get(i)));
        return out;
    }

    /** 全ランキングをJSON向けのMapで返す。 */
    public static Map<String, Object> compute(Collection<Horse> all, int limit) {
        List<Horse> horses = new ArrayList<>(all);
        // 種牡馬: 産駒のG1勝利数 → 産駒の勝利数 → 種付け頭数
        List<Horse> sires = new ArrayList<>();
        List<Horse> dams = new ArrayList<>();
        for (Horse h : horses) {
            if (h.offspringWins <= 0 && h.studCount <= 0) continue;
            if (h.sex == Sex.COLT) sires.add(h); else if (h.sex == Sex.FILLY) dams.add(h);
        }
        Comparator<Horse> byOffspring = Comparator.<Horse>comparingInt(h -> -h.offspringG1).thenComparingInt(h -> -h.offspringWins).thenComparingInt(h -> -h.studCount).thenComparing(h -> h.id);
        // 馬: 賞金順
        Comparator<Horse> byEarnings = Comparator.<Horse>comparingLong(h -> -h.earnings).thenComparing(h -> h.id);
        // 馬主: 所有馬の賞金合計
        Map<String, long[]> owners = new HashMap<>(); // key=ownerName → {earnings, wins, g1, horses}
        for (Horse h : horses) {
            if (h.ownerName.isEmpty()) continue;
            long[] o = owners.computeIfAbsent(h.ownerName, k -> new long[4]);
            o[0] += h.earnings; o[1] += h.wins; o[2] += h.g1Wins; o[3]++;
        }
        List<Map.Entry<String, long[]>> ow = new ArrayList<>(owners.entrySet());
        List<Horse> hof = new ArrayList<>();
        for (Horse h : horses) if (h.hallOfFameMs > 0) hof.add(h);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sires", top(sires, byOffspring, limit, Rankings::horseRow));
        out.put("broodmares", top(dams, byOffspring, limit, Rankings::horseRow));
        out.put("horses", top(horses, byEarnings, limit, Rankings::horseRow));
        out.put("owners", top(ow, (a, b) -> a.getValue()[0] != b.getValue()[0] ? Long.compare(b.getValue()[0], a.getValue()[0]) : a.getKey().compareTo(b.getKey()), limit,
                e -> Json.map("owner", e.getKey(), "earnings", e.getValue()[0], "wins", e.getValue()[1], "g1Wins", e.getValue()[2], "horses", e.getValue()[3])));
        out.put("hallOfFame", top(hof, Comparator.<Horse>comparingLong(h -> h.hallOfFameMs).thenComparing(h -> h.id), 1000, Rankings::horseRow));
        return out;
    }
}
