package com.keiba.core;

import com.keiba.core.CpuOwner.Cat;
import com.keiba.core.Enums.*;

import java.util.*;

/**
 * 馬の値打ちの計算。種付け料の適正額(勝利レース・血統・兄弟姉妹の実績・産駒の実績から算出)と、馬の適正価格(幼駒・競走馬・種牡馬・繁殖牝馬)、
 * 値付けへのコメント(安すぎ・妥当・強気・高すぎ)を出す。売り手への助言・CPU馬主の判断・相場の目安に使う。
 * 兄弟・産駒・血統の参照のため、全馬のインデックスを30秒だけ使い回す。
 */
public final class Valuation {
    private Valuation() {}

    private static final long INDEX_TTL_MS = 30_000L;

    /**
     * 全馬の参照用インデックス。馬は何千頭にもなるので、作るときは項目(Map)の参照とID表だけ用意して、
     * Horse は必要になったものだけ作る(兄弟・産駒・祖先として実際に見るのはごく一部)。
     */
    public static final class Index {
        private final Map<String, Map<String, Object>> raws = new HashMap<>();
        private final Map<String, Horse> made = new java.util.concurrent.ConcurrentHashMap<>();
        private final Map<String, List<String>> sireIds = new HashMap<>();
        private final Map<String, List<String>> damIds = new HashMap<>();
        /** ID から Horse(無ければ null)。 */
        public final ById byId = new ById();
        long builtMs;
        /** 兄弟姉妹の点数の控え(この索引が生きている間だけ。人気種牡馬は産駒が多く、毎回数えると重い)。 */
        final Map<String, Double> sibMemo = new java.util.concurrent.ConcurrentHashMap<>();

        public final class ById {
            public Horse get(String id) {
                if (id == null) return null;
                Horse h = made.get(id);
                if (h != null) return h;
                Map<String, Object> m = raws.get(id);
                if (m == null) return null;
                h = Horse.fromMap(m);
                Horse prev = made.putIfAbsent(id, h);
                return prev != null ? prev : h;
            }
        }

        private List<Horse> horses(List<String> ids) {
            List<Horse> l = new ArrayList<>(ids.size());
            for (String id : ids) { Horse h = byId.get(id); if (h != null) l.add(h); }
            return l;
        }

        public List<Horse> siblings(Horse h) {
            Map<String, Horse> out = new LinkedHashMap<>();
            if (!h.damId.isEmpty()) for (Horse x : horses(damIds.getOrDefault(h.damId, List.of()))) if (!x.id.equals(h.id)) out.put(x.id, x);
            if (!h.sireId.isEmpty()) for (Horse x : horses(sireIds.getOrDefault(h.sireId, List.of()))) if (!x.id.equals(h.id)) out.putIfAbsent(x.id, x);
            return new ArrayList<>(out.values());
        }

        public boolean fullSibling(Horse a, Horse b) {
            return !a.damId.isEmpty() && a.damId.equals(b.damId) && !a.sireId.isEmpty() && a.sireId.equals(b.sireId);
        }

        public List<Horse> offspring(Horse h) {
            if (h.sex == Sex.FILLY) return horses(damIds.getOrDefault(h.id, List.of()));
            return horses(sireIds.getOrDefault(h.id, List.of()));
        }
    }

    private static final Map<GameData, Index> CACHE = new WeakHashMap<>();

    public static synchronized Index index(GameData data, long nowMs) {
        Index ix = CACHE.get(data);
        if (ix != null && Math.abs(nowMs - ix.builtMs) < INDEX_TTL_MS) return ix;
        final Index nx = new Index();
        nx.builtMs = nowMs;
        data.eachRaw((id, m) -> {
            nx.raws.put(id, m);
            String sid = Json.str(m, "sireId", ""), did = Json.str(m, "damId", "");
            if (!sid.isEmpty()) nx.sireIds.computeIfAbsent(sid, k -> new ArrayList<>()).add(id);
            if (!did.isEmpty()) nx.damIds.computeIfAbsent(did, k -> new ArrayList<>()).add(id);
        });
        CACHE.put(data, nx);
        return nx;
    }

    public static synchronized void invalidate(GameData data) { CACHE.remove(data); }

    // ------------------------------------------------------------------ 部品

    /** 競走成績の点数。勝ち数・G1・賞金・称号。 */
    public static double raceScore(Horse h) {
        return h.wins + 6.0 * h.g1Wins + Math.min(10.0, h.earnings / (15000.0 * Money.K)) + 0.5 * h.titles.size();
    }

    /** 能力の平均(1〜1200の目盛り)。若駒は素質で見積もる。 */
    public static double ability(Horse h, long nowMs, long yearMs) {
        double st = h.stats.total() / 5.0, pot = h.potential.total() / 5.0;
        double age = h.ageYears(nowMs, yearMs);
        if (age < 2.0 && !h.retired) return pot * 0.85;
        if (!h.retired && age < 4.0) return 0.65 * st + 0.35 * pot * 0.95;
        return st;
    }

    /** 血統(3代)の実績点。知っている祖先の競走成績を、世代が遠いほど軽くして足す。 */
    public static double pedigreeScore(Index ix, Horse h) {
        double s = 0;
        for (int pos = 2; pos <= 15 && pos < h.ped.length; pos++) {
            String e = h.ped[pos];
            if (e == null || e.isEmpty()) continue;
            double w = pos <= 3 ? 0.5 : pos <= 7 ? 0.25 : 0.12;
            String id = e.contains("|") ? e.substring(0, e.indexOf('|')) : e;
            Horse a = ix.byId.get(id);
            if (a != null) s += w * raceScore(a);
            else if (id.startsWith("anc:")) s += w * 2.0;   // 種牡馬名鑑の祖先は名馬扱い
        }
        return Math.min(25.0, s);
    }

    /** 兄弟姉妹の実績点(全きょうだいは重く、半きょうだいは軽く。上位5頭の平均)。 */
    public static double siblingScore(Index ix, Horse h) {
        String key = h.id + "|" + h.damId + "|" + h.sireId;
        Double memo = ix.sibMemo.get(key);
        if (memo != null) return memo;
        double r = siblingScoreRaw(ix, h);
        ix.sibMemo.put(key, r);
        return r;
    }

    private static double siblingScoreRaw(Index ix, Horse h) {
        List<Double> v = new ArrayList<>();
        for (Horse x : ix.siblings(h)) v.add(raceScore(x) * (ix.fullSibling(h, x) ? 1.0 : 0.5));
        if (v.isEmpty()) return 0;
        v.sort(Comparator.reverseOrder());
        double sum = 0; int n = Math.min(5, v.size());
        for (int i = 0; i < n; i++) sum += v.get(i);
        return sum / n;
    }

    /** 産駒の実績点(上位5頭の平均)。 */
    public static double offspringScore(Index ix, Horse h) {
        List<Double> v = new ArrayList<>();
        for (Horse x : ix.offspring(h)) v.add(raceScore(x));
        if (v.isEmpty()) return 0;
        v.sort(Comparator.reverseOrder());
        double sum = 0; int n = Math.min(5, v.size());
        for (int i = 0; i < n; i++) sum += v.get(i);
        return sum / n;
    }

    private static long round10(double v) { return Money.roundPrice(v); }

    private static double breedAgeFactor(Horse h, long nowMs, long yearMs) {
        double left = Lifecycle.MAX_BREED_AGE + 1 - h.ageYears(nowMs, yearMs);
        return Math.max(0.25, Math.min(1.0, left / 10.0));
    }

    // ------------------------------------------------------------------ 値段

    /** 種牡馬の適正な種付け料(G)。勝利レース・血統・兄弟姉妹・産駒の実績から。 */
    public static long studFair(GameData data, Horse stud, long nowMs) {
        Index ix = index(data, nowMs);
        double s = ability(stud, nowMs, Training.CFG.yearMs) / 100.0
                + 0.30 * raceScore(stud) + 0.25 * pedigreeScore(ix, stud) + 0.25 * siblingScore(ix, stud)
                + 0.40 * offspringScore(ix, stud) + 0.04 * stud.offspringWins + 0.25 * stud.offspringG1;
        return round10(6.0 * Money.K * s * s * TradeSettings.get("val.studScale"));
    }

    /** 種付け料の内訳(コメント用)。 */
    public static Map<String, Object> studBreakdown(GameData data, Horse stud, long nowMs) {
        Index ix = index(data, nowMs);
        return Json.map("ability", Math.round(ability(stud, nowMs, Training.CFG.yearMs)), "race", round1(raceScore(stud)),
                "pedigree", round1(pedigreeScore(ix, stud)), "siblings", round1(siblingScore(ix, stud)),
                "offspring", round1(offspringScore(ix, stud)), "offspringCount", ix.offspring(stud).size(),
                "offspringWins", stud.offspringWins, "offspringG1", stud.offspringG1);
    }

    private static double round1(double v) { return Math.round(v * 10.0) / 10.0; }

    /** 馬の適正価格(G)。区分は馬の状態から決まる。 */
    public static long horseFair(GameData data, Horse h, long nowMs) {
        Cat c = CpuOwner.catOf(h, nowMs, Training.CFG.yearMs);
        return horseFair(data, h, c == null ? Cat.RACER : c, nowMs);
    }

    public static long horseFair(GameData data, Horse h, Cat c, long nowMs) {
        Index ix = index(data, nowMs);
        long yearMs = Training.CFG.yearMs;
        double ab = ability(h, nowMs, yearMs) / 100.0;
        double v;
        switch (c) {
            case FOAL: {
                double s = ab + 0.25 * pedigreeScore(ix, h) + 0.20 * siblingScore(ix, h);
                v = 40.0 * Money.K * Math.pow(Math.max(0.5, s), 1.8) * TradeSettings.get("val.marketFoal");
                break;
            }
            case STALLION: {
                v = studFair(data, h, nowMs) * 5.0 * breedAgeFactor(h, nowMs, yearMs) * TradeSettings.get("val.marketStallion");
                break;
            }
            case MARE: {
                double s = ab + 0.30 * raceScore(h) + 0.30 * pedigreeScore(ix, h) + 0.50 * offspringScore(ix, h) + 0.1 * h.offspringWins;
                v = 30.0 * Money.K * Math.pow(Math.max(0.5, s), 1.9) * breedAgeFactor(h, nowMs, yearMs) * TradeSettings.get("val.marketMare");
                break;
            }
            default: {
                double s = ab + 0.10 * raceScore(h) + 0.08 * pedigreeScore(ix, h);
                v = (45.0 * Money.K * Math.pow(Math.max(0.5, s), 1.9) + 0.15 * h.earnings + 80.0 * Money.K * h.wins + 900.0 * Money.K * h.g1Wins) * TradeSettings.get("val.marketRacer");
                break;
            }
        }
        return round10(v * TradeSettings.get("val.horseScale"));
    }

    // ------------------------------------------------------------------ コメント

    /**
     * 値付けへの助言。kind: stud(種付け料) / sale(セールの最低価格) / market(売買サイトの売値)。
     * 返す Map: fair(適正)・low/high(妥当な幅)・ratio・level(-2〜2)・comment。
     */
    public static Map<String, Object> advice(String kind, long price, long fair) {
        double ratio = fair <= 0 ? 1.0 : price / (double) fair;
        int level;
        if (ratio < 0.45) level = -2; else if (ratio < 0.8) level = -1; else if (ratio <= 1.25) level = 0; else if (ratio <= 1.8) level = 1; else level = 2;
        String c;
        switch (kind) {
            case "stud":
                c = level == -2 ? "安すぎます。申し込みが殺到しますが、馬の値打ちに見合いません。"
                        : level == -1 ? "お手頃な種付け料です。たくさん申し込みがあるでしょう。"
                        : level == 0 ? "妥当な種付け料です。実績に見合っています。"
                        : level == 1 ? "強気の種付け料です。種付けする人は限られそうです。"
                        : "高すぎます。実績に比べて、種付けする人はほとんどいないでしょう。";
                break;
            case "market":
                c = level == -2 ? "かなり安い値段です。すぐ売れますが、損をしているかもしれません。"
                        : level == -1 ? "相場よりお手頃です。買い手が見つかりやすいでしょう。"
                        : level == 0 ? "相場どおりの値段です。"
                        : level == 1 ? "相場より強気です。売れるまで時間がかかるかもしれません。"
                        : "相場よりかなり高いです。買い手はつきにくいでしょう。";
                break;
            default:
                c = level == -2 ? "最低価格がかなり低いです。落札はされやすいですが、安く手放すことになりそうです。"
                        : level == -1 ? "お手頃な最低価格です。競りが盛り上がりやすいでしょう。"
                        : level == 0 ? "妥当な最低価格です。"
                        : level == 1 ? "強気な最低価格です。買い手が付かず売れ残るおそれがあります。"
                        : "最低価格が高すぎます。まず売れ残るでしょう。";
        }
        return Json.map("fair", fair, "low", round10(fair * 0.8), "high", round10(fair * 1.25), "ratio", Math.round(ratio * 100) / 100.0,
                "level", level, "comment", c);
    }

    /** 種付け料の助言(内訳つき)。 */
    public static Map<String, Object> studAdvice(GameData data, Horse stud, long fee, long nowMs) {
        long fair = studFair(data, stud, nowMs);
        Map<String, Object> m = new LinkedHashMap<>(advice("stud", fee, fair));
        m.put("breakdown", studBreakdown(data, stud, nowMs));
        return m;
    }

    /** セール・売買サイトの価格への助言。 */
    public static Map<String, Object> priceAdvice(GameData data, Horse h, String kind, long price, long nowMs) {
        return advice(kind, price, horseFair(data, h, nowMs));
    }
}
