package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.*;

/**
 * 他人の馬の「見え方」。能力値・性格・脚質・成長型・スキルは見せず、見る人の牧場レベルに応じたコメントだけを返す。
 * 血統・兄弟姉妹の現役馬・親の勝利レースは誰でも見える。コメントは牧場レベルが低いほど外れやすい(同じ馬を同じ人が見る限り毎回同じ)。
 * 自分の馬は全部見える(別のAPIで)。
 */
public final class Appraisal {
    private Appraisal() {}

    /** 牧場レベルごとに、コメントが当たる確率。 */
    private static final double[] ACCURACY = {0.0, 0.45, 0.58, 0.72, 0.86, 0.97};

    public static int levelOf(GameData data, String uuid) {
        int base = TradeSettings.i("appraisal.baseLevel");
        if (uuid == null || uuid.isEmpty()) return base;
        if (Viewers.isViewer(uuid)) return Math.max(0, Math.min(5, TradeSettings.i("viewer.appraisalLevel")));
        Map<String, Object> m = data.store.getMap(Store.NS_RANCH_SITES, uuid);
        if (m == null) return base;
        RanchSite s = RanchSite.fromMap(m);
        return s.built() ? Math.max(base, Math.max(1, Math.min(5, s.level))) : base;
    }

    /** 見立てが当たる確率(0〜1) */
    public static double accuracyOf(int level) { return accuracy(level); }

    private static double accuracy(int level) {
        double a = ACCURACY[Math.max(0, Math.min(5, level))];
        double n = TradeSettings.get("appraisal.noise");
        if (n <= 0) return level <= 0 ? 0 : 1.0;
        return Math.max(0, Math.min(1.0, 1.0 - (1.0 - a) * n));
    }

    private static Rng rng(Horse h, String viewer, String topic) {
        return new Rng(((long) h.id.hashCode() << 32) ^ (viewer == null ? 0 : viewer.hashCode()) ^ ((long) topic.hashCode() * 0x9E3779B1L));
    }

    private static String pick(Rng r, String[] a) { return a[r.nextInt(a.length)]; }

    /** 全体の印象(能力の高さ)。実際の素質に近い段階の文を返す。 */
    private static int tier(Horse h, long nowMs) {
        double v = Valuation.ability(h, nowMs, Training.CFG.yearMs);
        double pot = h.potential.total() / 5.0;
        double x = 0.5 * v + 0.5 * pot;
        return x < 300 ? 0 : x < 450 ? 1 : x < 600 ? 2 : x < 750 ? 3 : 4;
    }

    private static final String[] IMPRESSION = {
            "線が細く、期待は控えめに見える", "ごく普通の馬体。大きく化けるかは分からない", "素質を感じさせる馬体", "かなりの器に見える。目を引く馬", "ただならぬ雰囲気。一流になるかもしれない"};

    /**
     * 見る人から見たコメント一覧。level=見る人の牧場レベル(0〜5)。
     * 各コメントは「当たる確率」で本当のことを言い、外れると別のことを言う(わからないと言う場合もある)。
     */
    public static List<String> comments(Horse h, int level, String viewerUuid, long nowMs) {
        List<String> out = new ArrayList<>();
        if (level <= 0) { out.add("牧場がないので、この馬の様子は分かりません。血統だけを手がかりにしましょう。"); return out; }
        double acc = accuracy(level);
        // L1: 全体の印象
        int t = tier(h, nowMs);
        Rng r = rng(h, viewerUuid, "tier");
        if (r.nextDouble() >= acc) t = Math.max(0, Math.min(4, t + (r.chance(0.5) ? 1 : -1) * (1 + r.nextInt(2))));
        out.add("全体の印象: " + IMPRESSION[t] + "。");
        if (level >= 2) {
            Temper tp = h.temper; r = rng(h, viewerUuid, "temper");
            if (r.nextDouble() >= acc) tp = Temper.values()[r.nextInt(3)];
            out.add("性格: " + (tp == Temper.FIERCE ? "気が荒そうで、落ち着きがない" : tp == Temper.CALM ? "おっとりして穏やかに見える" : "ふつうの落ち着き") + "。");
        }
        if (level >= 3) {
            Growth g = h.growth; r = rng(h, viewerUuid, "growth");
            if (r.nextDouble() >= acc) g = Growth.values()[r.nextInt(Growth.values().length)];
            out.add("成長: " + growthLook(g) + "。");
        }
        if (level >= 4) {
            Style st = h.apt.bestStyle(); r = rng(h, viewerUuid, "style");
            if (r.nextDouble() >= acc) st = Style.values()[r.nextInt(4)];
            Surface sf = h.apt.turf.ordinal() <= h.apt.dirt.ordinal() ? Surface.TURF : Surface.DIRT;
            if (r.nextDouble() >= acc) sf = r.chance(0.5) ? Surface.TURF : Surface.DIRT;
            DistanceType bd = DistanceType.MILE; int bo = 9;
            for (DistanceType d : DistanceType.values()) if (h.apt.distance(d).ordinal() < bo) { bo = h.apt.distance(d).ordinal(); bd = d; }
            if (r.nextDouble() >= acc) bd = DistanceType.values()[r.nextInt(4)];
            out.add("走り: " + st.label + "の競馬が合いそう。" + sf.label + "向きで、" + bd.label + "が得意に見える。");
        }
        if (level >= 5) {
            r = rng(h, viewerUuid, "skill");
            int n = h.skills.size();
            if (r.nextDouble() >= acc) n = Math.max(0, n + (r.chance(0.5) ? 1 : -1));
            out.add("特別な武器: " + (n == 0 ? "目立つスキルは感じない" : n == 1 ? "切り札になりそうなスキルを1つ持っていそう" : "スキルを" + n + "つ以上持っていそう") + "。");
            int best = 0; for (int i = 1; i < 5; i++) if (h.potential.get(i) > h.potential.get(best)) best = i;
            if (r.nextDouble() >= acc) best = r.nextInt(5);
            out.add("体つき: " + Stats.NAMES[best] + "の素質が高そうに見える。");
        }
        if (level < 5) out.add("(牧場レベルが上がると、もっと詳しく分かります)");
        return out;
    }

    /** 血統・兄弟姉妹・親の勝利レースなど、誰でも見える情報。 */
    public static Map<String, Object> publicInfo(GameData data, Horse h, long nowMs) {
        Valuation.Index ix = Valuation.index(data, nowMs);
        long yearMs = Training.CFG.yearMs;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", h.id); m.put("name", h.name); m.put("sex", h.sex.name()); m.put("sexLabel", h.sex.label);
        m.put("age", Math.round(h.ageYears(nowMs, yearMs) * 10) / 10.0); m.put("coat", h.coat.describe());
        m.put("lineage", h.lineage); m.put("ownerName", h.ownerName); m.put("bloodNote", h.bloodNote);
        List<Object> ped = new ArrayList<>();
        for (int i = 2; i <= 15 && i < h.ped.length; i++) ped.add(Genetics.pedName(h.ped[i]));
        m.put("pedigree", ped);
        m.put("sire", parentInfo(data, ix, h.sireId, h.sireName));
        m.put("dam", parentInfo(data, ix, h.damId, h.damName));
        List<Object> sibs = new ArrayList<>();
        List<Horse> all = ix.siblings(h);
        all.sort(Comparator.comparingDouble((Horse x) -> -Valuation.raceScore(x)).thenComparing(x -> x.id));
        for (Horse x : all) {
            if (x.deceased) continue;
            if (sibs.size() >= 12) break;
            sibs.add(Json.map("id", x.id, "name", x.name, "sex", x.sex.label, "active", !x.retired, "runs", x.runs, "wins", x.wins, "g1Wins", x.g1Wins,
                    "full", ix.fullSibling(h, x), "age", Math.round(x.ageYears(nowMs, yearMs) * 10) / 10.0));
        }
        m.put("siblings", sibs);
        if (h.retired || h.studCount > 0 || h.offspringWins > 0) {
            m.put("offspring", Json.map("count", ix.offspring(h).size(), "wins", h.offspringWins, "g1Wins", h.offspringG1));
        }
        m.put("record", Json.map("runs", h.runs, "wins", h.wins, "g1Wins", h.g1Wins, "earnings", h.earnings));
        return m;
    }

    private static Map<String, Object> parentInfo(GameData data, Valuation.Index ix, String id, String name) {
        Horse p = id.isEmpty() ? null : ix.byId.get(id);
        List<Object> won = new ArrayList<>();
        if (p != null) for (String rid : p.wonRaces) { RaceDef d = data.races.get(rid); won.add(d == null ? rid : d.name); }
        if (p == null) return Json.map("name", name.isEmpty() ? "不明" : name, "known", false, "wonRaces", won);
        return Json.map("id", p.id, "name", p.name, "known", true, "runs", p.runs, "wins", p.wins, "g1Wins", p.g1Wins, "wonRaces", won, "lineage", p.lineage);
    }

    /** 画面に出す全体: 公開情報 + コメント + 見る人のレベル。 */
    public static Map<String, Object> view(GameData data, Horse h, String viewerUuid, long nowMs) {
        int level = levelOf(data, viewerUuid);
        Map<String, Object> m = publicInfo(data, h, nowMs);
        m.put("viewerLevel", level);
        m.put("comments", new ArrayList<Object>(comments(h, level, viewerUuid, nowMs)));
        return m;
    }

    /** 成長型の見た目の印象(鑑定コメント) */
    static String growthLook(Growth g) {
        switch (g) {
            case EARLY: return "もう動けそう。完成が早く、若いうちから力を出す早熟タイプに見える";
            case SEMI_EARLY: return "体ができるのが早そう。3歳の春には形になる、やや早熟のタイプに見える";
            case SEMI_LATE: return "まだ緩さが残る。4歳以降に良くなりそうな、やや晩成のタイプに見える";
            case LATE: return "体が緩く、時間がかかりそう。じっくり育てる晩成タイプに見える";
            default: return "標準的な成長に見える";
        }
    }
}
