package com.keiba.core;

import com.keiba.core.Jobs.Job;

import java.util.*;

/**
 * ジョブ施設: ジョブごとの専用施設を、お金を払って育てる(レベル0〜最大5)。
 * <ul>
 *   <li>馬鉄屋=鍛冶場: 装備の耐久アップ・加工代と修理代の割引</li>
 *   <li>馬探屋=捕獲小屋: 探せる間隔の短縮・捕まえる成功率アップ・良い馬の出やすさ・見つけた馬を持てる数</li>
 *   <li>調教師=調教コース: 調教の効きアップ・預かれる頭数</li>
 *   <li>騎手=騎乗練習場: 騎手の腕の効きアップ</li>
 *   <li>獣医=診療所: 蘇生の時間短縮・蘇生後の体力アップ</li>
 * </ul>
 * レベルNに上げるには、そのジョブでランクN以上が必要。施設はジョブを辞めても残る(ジョブごとに記録)。
 * 費用と効果はすべて {@link TradeSettings}(job.fac.*)。このクラスは計算と記録だけで、マイクラには触れない。
 */
public final class JobFacility {
    public static String nameOf(Job j) {
        switch (j) {
            case FARRIER: return "鍛冶場";
            case SCOUT: return "捕獲小屋";
            case TRAINER: return "調教コース";
            case JOCKEY: return "騎乗練習場";
            default: return "診療所";
        }
    }

    public static String iconOf(Job j) {
        switch (j) {
            case FARRIER: return "j_farrier";
            case SCOUT: return "j_scout";
            case TRAINER: return "j_trainer";
            case JOCKEY: return "j_jockey";
            default: return "j_vet";
        }
    }

    public static int maxLevel() { return Math.max(1, TradeSettings.i("job.fac.maxLevel")); }

    /** レベル lv に上げる(lv-1 から)ための費用。 */
    public static long costFor(int lv) {
        return Math.round(TradeSettings.get("job.fac.costBase") * Math.pow(Math.max(1.0, TradeSettings.get("job.fac.costMul")), Math.max(0, lv - 1)));
    }

    // ------------------------------------------------------------------ 効果(レベル → 倍率など)

    public static double durMul(int lv) { return 1.0 + lv * TradeSettings.get("job.fac.farrier.durPct") / 100.0; }
    public static double craftCostMul(int lv) { return Math.max(0.1, 1.0 - lv * TradeSettings.get("job.fac.farrier.costPct") / 100.0); }
    public static double repairCostMul(int lv) { return Math.max(0.1, 1.0 - lv * TradeSettings.get("job.fac.farrier.repairPct") / 100.0); }
    public static double scoutCdMul(int lv) { return Math.max(0.1, 1.0 - lv * TradeSettings.get("job.fac.scout.cdPct") / 100.0); }
    public static double scoutCapAdd(int lv) { return lv * TradeSettings.get("job.fac.scout.capPct") / 100.0; }
    public static int scoutKeepAdd(int lv) { return lv / Math.max(1, TradeSettings.i("job.fac.scout.keepEvery")); }
    public static double scoutRankAdd(int lv) { return lv * TradeSettings.get("job.fac.scout.rankX"); }
    public static double trainerGainMul(int lv) { return 1.0 + lv * TradeSettings.get("job.fac.trainer.gainPct") / 100.0; }
    public static int trainerCapAdd(int lv) { return lv * TradeSettings.i("job.fac.trainer.capAdd"); }
    public static double jockeyFxMul(int lv) { return 1.0 + lv * TradeSettings.get("job.fac.jockey.fxPct") / 100.0; }
    public static double vetSecMul(int lv) { return Math.max(0.1, 1.0 - lv * TradeSettings.get("job.fac.vet.secPct") / 100.0); }
    public static double vetHpAdd(int lv) { return lv * TradeSettings.get("job.fac.vet.hpPct") / 100.0; }

    /** そのレベルの効果を、画面用の文にする。 */
    public static List<String> effects(Job j, int lv) {
        List<String> l = new ArrayList<>();
        if (lv <= 0) { l.add("まだ建てていません"); return l; }
        switch (j) {
            case FARRIER:
                l.add("装備の耐久 +" + pc(durMul(lv) - 1) + "%");
                l.add("加工代 -" + pc(1 - craftCostMul(lv)) + "%・修理代 -" + pc(1 - repairCostMul(lv)) + "%");
                break;
            case SCOUT:
                l.add("捕まえる道具代 -" + pc(1 - scoutCdMul(lv)) + "%");
                l.add("捕まえる成功率 +" + pc(scoutCapAdd(lv)) + "ポイント");
                l.add("馬のあつかいが上手になる(ランク +" + (Math.round(scoutRankAdd(lv) * 100) / 100.0) + "相当)");
                if (scoutKeepAdd(lv) > 0) l.add("持てる馬の数 +" + scoutKeepAdd(lv));
                break;
            case TRAINER:
                l.add("調教の効き +" + pc(trainerGainMul(lv) - 1) + "%");
                if (trainerCapAdd(lv) > 0) l.add("預かれる頭数 +" + trainerCapAdd(lv));
                break;
            case JOCKEY:
                l.add("騎手の腕の効き +" + pc(jockeyFxMul(lv) - 1) + "%");
                break;
            default:
                l.add("蘇生にかかる時間 -" + pc(1 - vetSecMul(lv)) + "%");
                l.add("蘇生後の体力 +" + pc(vetHpAdd(lv)) + "ポイント");
        }
        return l;
    }

    private static String pc(double frac) { return String.valueOf(Math.round(frac * 1000) / 10.0).replaceAll("\\.0$", ""); }

    // ------------------------------------------------------------------ 記録

    private final GameData data;
    private Economy eco;
    private boolean loaded;
    private final Map<String, Map<String, Integer>> levels = new LinkedHashMap<>();   // uuid -> (JOB -> レベル)

    public JobFacility(GameData data) { this.data = data; }

    private Economy eco() { Economy e = eco; if (e == null) { e = new Economy(data.store); eco = e; } return e; }

    @SuppressWarnings("unchecked")
    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        Map<String, Object> m = data.store.getMap(Store.NS_META, "jobfac");
        if (m == null) return;
        for (Map.Entry<String, Object> e : m.entrySet()) {
            if (!(e.getValue() instanceof Map)) continue;
            Map<String, Integer> lv = new LinkedHashMap<>();
            for (Map.Entry<String, Object> x : ((Map<String, Object>) e.getValue()).entrySet()) if (x.getValue() instanceof Number n) lv.put(x.getKey(), n.intValue());
            levels.put(e.getKey(), lv);
        }
    }

    private void save() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, Integer>> e : levels.entrySet()) m.put(e.getKey(), new LinkedHashMap<String, Object>(e.getValue()));
        data.store.putMap(Store.NS_META, "jobfac", m);
    }

    /** その人の、そのジョブの施設レベル(0=なし)。設定で最大レベルを下げたときは、その範囲に収める。 */
    public synchronized int level(String uuid, Job j) {
        load();
        if (uuid == null || j == null) return 0;
        Map<String, Integer> m = levels.get(uuid);
        int lv = m == null ? 0 : m.getOrDefault(j.name(), 0);
        return Math.max(0, Math.min(maxLevel(), lv));
    }

    /** いまのジョブの施設レベル(そのジョブに就いていなければ 0)。効果は、そのジョブで働いているときだけ効く。 */
    public int levelNow(String uuid) {
        Jobs.Profile p = data.jobs.profile(uuid);
        return p == null || p.job == null ? 0 : level(uuid, p.job);
    }

    public synchronized Jobs.Res upgrade(String uuid, Job j, long now) {
        load();
        if (!Jobs.enabled()) return new Jobs.Res(false, "ジョブは、いまお休み中です", "");
        Jobs.Profile p = data.jobs.profile(uuid);
        if (j == null || p == null || p.job != j) return new Jobs.Res(false, "その施設は、" + (j == null ? "" : j.label) + "に就いている人だけが強化できます", "");
        int lv = level(uuid, j);
        if (lv >= maxLevel()) return new Jobs.Res(false, nameOf(j) + "は、もう最大レベルです", "");
        int next = lv + 1;
        if (p.rank < next) return new Jobs.Res(false, nameOf(j) + "のレベル" + next + "には、" + j.label + "のランク" + next + "(" + Jobs.RANK_NAME[Math.min(Jobs.MAX_RANK, next)] + ")以上が必要です", "");
        long cost = costFor(next);
        if (cost > 0 && !eco().withdraw(uuid, cost)) return new Jobs.Res(false, "建設費(" + Money.fmt(cost) + ")が足りません", "");
        levels.computeIfAbsent(uuid, k -> new LinkedHashMap<>()).put(j.name(), next);
        save();
        data.log.add(uuid, "job", "🏗 " + nameOf(j) + "がレベル" + next + "になりました(" + String.join("・", effects(j, next)) + ")", now);
        return new Jobs.Res(true, nameOf(j) + "をレベル" + next + "に強化しました(" + Money.fmt(cost) + ")", j.name());
    }

    /** 画面用: 自分の全ジョブぶんの施設(いまのジョブには strong=true)。 */
    public synchronized List<Object> viewOf(String uuid) {
        load();
        Jobs.Profile p = data.jobs.profile(uuid);
        List<Object> l = new ArrayList<>();
        for (Job j : Job.values()) {
            int lv = level(uuid, j), max = maxLevel();
            boolean cur = p != null && p.job == j;
            if (!cur && lv == 0) continue;
            Map<String, Object> m = Json.map("job", j.name(), "jobLabel", j.label, "name", nameOf(j), "icon", iconOf(j), "level", (long) lv, "max", (long) max, "current", cur,
                    "effects", new ArrayList<Object>(effects(j, lv)));
            if (lv < max) {
                m.put("nextCost", costFor(lv + 1)); m.put("nextEffects", new ArrayList<Object>(effects(j, lv + 1))); m.put("needRank", (long) (lv + 1));
                m.put("canUpgrade", cur && p.rank >= lv + 1);
                m.put("reason", !cur ? "この施設は、" + j.label + "に就いているときに強化できます" : p.rank < lv + 1 ? "ランク" + (lv + 1) + "以上が必要です" : "");
            }
            l.add(m);
        }
        return l;
    }
}
