package com.keiba.core;

import com.keiba.core.Jobs.Job;

import java.util.*;

/**
 * 馬探屋: マイクラの世界に出ている野生の馬({@link WildSpawn})を、望遠鏡で見つけて、近づいて、捕まえる。
 * 望遠鏡: 遠くから、馬探屋のランクに応じた段階の見立てコメント(牧場レベルと同じしくみ)が分かる。ランクは、スキルで分かる。
 * 捕まえる: 近づいて投げ縄。道具代がかかり、成功率はランク・スキル・馬のランクで決まる。捕まえた馬は、その馬探屋の馬になる
 * (牧場へ迎えるのは mc 側)。捕まえた馬は、売る・セリに出す・逃がすことができる。
 * ここは計算と保存だけで、馬の姿・距離は mc 側が確かめる。
 */
public final class JobScout {
    /** 捕まえる成功率(0〜1)。effRank=馬探屋のランク(施設・イベントの上乗せ入り)、add=スキル・施設・イベントの上乗せ(0〜1の割合)。馬のランクが高い(強い)ほど下がる。 */
    public static double captureChance(double effRank, int quality, double add) {
        double p = 0.62 + 0.05 * (effRank - 1) - 0.08 * (quality - 1) + add;
        return Math.max(0.15, Math.min(0.95, p));
    }

    private final GameData data;
    private Economy eco;
    private Economy eco() { Economy e = eco; if (e == null) { e = new Economy(data.store); eco = e; } return e; }

    public JobScout(GameData data) { this.data = data; }

    /** 定期処理(Scheduler から): 野生馬の入れ替え。 */
    public void tick(long now) { data.wild.tick(now); }

    // ------------------------------------------------------------------ 馬探屋ごとの値(スキル・施設・イベントを入れたもの)

    private Jobs.Profile pro(String scout) { Jobs.Profile p = data.jobs.profile(scout); return p != null && p.job == Job.SCOUT ? p : null; }

    /** 望遠鏡で見える距離(ブロック)。 */
    public double scopeRange(String scout) { return TradeSettings.get("wild.scope.range") + data.jobs.sk(scout, "scope"); }
    /** 近づいて捕まえられる距離(ブロック)。 */
    public double captureRange(String scout) { return TradeSettings.get("wild.capture.range") + data.jobs.sk(scout, "range"); }
    /** 同じ馬に挑戦できる回数。 */
    public int triesMax(String scout) { return Math.max(1, TradeSettings.i("job.scout.tries") + (int) Math.round(data.jobs.sk(scout, "tries"))); }
    /** 持てる馬の数。 */
    public int capacity(String scout) { return 30 + (int) Math.round(data.jobs.sk(scout, "herd")) + JobFacility.scoutKeepAdd(data.fac.level(scout, Job.SCOUT)); }
    /** 捕まえる道具代。 */
    public long captureCost(String scout, long now) {
        double m = Math.max(0.1, 1.0 + data.jobs.sk(scout, "cost")) * JobFacility.scoutCdMul(data.fac.level(scout, Job.SCOUT)) * data.fair.scoutCdMul(now);
        return Math.round(TradeSettings.l("job.scout.captureCost") * m);
    }
    private double capAdd(String scout, long now) { return data.jobs.sk(scout, "cap") + JobFacility.scoutCapAdd(data.fac.level(scout, Job.SCOUT)) + data.fair.scoutCapAdd(now); }
    private double effRank(Jobs.Profile p, long now) { return p.rank + JobFacility.scoutRankAdd(data.fac.level(p.uuid, Job.SCOUT)) + data.fair.scoutRankAdd(now); }
    /** 望遠鏡で分かる見立ての段階(1〜5)。 */
    public int scopeLevel(String scout) {
        Jobs.Profile p = pro(scout);
        if (p == null) return 0;
        int lens = (int) Math.round(data.jobs.sk(scout, "lens"));
        return Math.max(1, Math.min(5, Math.min(Jobs.scoutLevel(p.rank), TradeSettings.i("wild.scope.maxLevel")) + lens));
    }
    /** 近づいて調べたときの見立ての段階(1〜5)。 */
    public int closeLevel(String scout) {
        Jobs.Profile p = pro(scout);
        return p == null ? 0 : Math.max(1, Math.min(5, Jobs.scoutLevel(p.rank) + (int) Math.round(data.jobs.sk(scout, "lens"))));
    }

    // ------------------------------------------------------------------ 見立て

    /** 野生の馬の見立て。close=true なら近づいて調べた段階(くわしい)、false なら望遠鏡の段階。馬探屋でなければ null。 */
    public Map<String, Object> inspect(String scout, String wildId, boolean close, long now) {
        Jobs.Profile p = pro(scout);
        WildSpawn.Wild w = data.wild.find(wildId);
        if (p == null || w == null || w.expiresMs <= now) return null;
        int level = close ? closeLevel(scout) : scopeLevel(scout);
        List<String> notes = Appraisal.comments(w.horse, level, scout, now);
        boolean sense = data.jobs.sk(scout, "sense") > 0;
        int tries = w.tries.getOrDefault(scout, 0);
        Map<String, Object> fz = fuzzy(scout, w, level, sense);
        return Json.map("rows", fz.get("rows"), "bars", fz.get("bars"), "skillsKnown", fz.get("skillsKnown"), "skillsHidden", fz.get("skillsHidden"), "rankText", fz.get("rankText"), "look", fz.get("look"),
                "id", w.id, "sex", w.horse.sex.label, "age", Math.round(w.horse.ageYears(now, Training.CFG.yearMs) * 10) / 10.0, "level", (long) level,
                "comments", new ArrayList<Object>(notes), "rank", sense ? WildSpawn.RANK_JA[w.quality] : "", "sense", sense,
                "tries", (long) tries, "triesMax", (long) triesMax(scout), "chance", Math.round(captureChance(effRank(p, now), w.quality, capAdd(scout, now)) * 100),
                "leftMin", Math.max(1, Ops.elapsed(now, w.expiresMs) / 60_000L), "cost", captureCost(scout, now));
    }

    // ------------------------------------------------------------------ 見立ての表示(ランク・スキルが低いほど、ぼんやり)

    /** 能力グラフの幅(±、0〜100の目盛り)。見立ての段階が低いほど広い。 */
    static double halfWidth(int level, boolean sense) { return new double[]{0, 38, 28, 19, 11, 6}[Math.max(1, Math.min(5, level))] * (sense ? 0.8 : 1.0); }
    /** 素質ランクの幅(いくつ分の範囲でしか分からないか)。 */
    static int rankWidth(int level, boolean sense) { return sense ? 1 : new int[]{0, 4, 3, 3, 2, 2}[Math.max(1, Math.min(5, level))]; }
    private static int hash(String s, int n) { return Math.floorMod(s.hashCode() * 0x9E3779B1, n); }

    /**
     * 画面用の見立て: 左のグラフ(素質のおおよそ)と、右の項目(系統・脚質・成長・ランクなど)、スキル。
     * 数値は出さない。段階が低いと「???」や広い範囲になる。同じ馬・同じ人には、いつも同じ表示(のぞくたびに変わらない)。
     */
    Map<String, Object> fuzzy(String scout, WildSpawn.Wild w, int level, boolean sense) {
        Horse h = w.horse;
        List<Object> rows = new ArrayList<>();
        rows.add(Json.map("k", "毛色", "v", h.coat.japaneseName()));
        boolean spec = DummyLook.special(h.look);
        String look = spec ? DummyLook.of(h.look).label : "ふつうの姿";
        rows.add(Json.map("k", "姿", "v", look));
        rows.add(Json.map("k", "系統", "v", level >= 2 ? (h.lineage.isEmpty() ? "系統なし" : h.lineage) : "???"));
        rows.add(Json.map("k", "脚質", "v", level >= 2 ? h.style.label : "???"));
        rows.add(Json.map("k", "成長タイプ", "v", level >= 3 ? h.growth.label : "???"));
        int W = rankWidth(level, sense), q = w.quality;
        String rt;
        if (W <= 1) rt = WildSpawn.RANK_JA[q];
        else {
            int minLo = Math.max(1, q - W + 1), maxLo = Math.min(q, 6 - W);
            int lo = minLo + hash(w.id + scout + "rank", Math.max(1, maxLo - minLo + 1));
            rt = WildSpawn.RANK_JA[lo] + "〜" + WildSpawn.RANK_JA[Math.min(5, lo + W - 1)];
        }
        rows.add(Json.map("k", "素質ランク", "v", rt));
        double hw = halfWidth(level, sense);
        List<Object> bars = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            double pct = Math.max(0, Math.min(100, (h.potential.get(i) - 200) / 6.0));
            double off = (hash(w.id + scout + "bar" + i, 1001) / 1000.0 * 2 - 1) * hw * 0.6;
            double c = pct + off;
            bars.add(Json.map("k", Stats.NAMES[i], "lo", Math.round(Math.max(0, c - hw)), "hi", Math.round(Math.min(100, c + hw))));
        }
        List<Object> known = new ArrayList<>();
        int total = h.skills.size(), show = level >= 5 ? total : level >= 4 ? (total + 1) / 2 : 0;
        for (int i = 0; i < show; i++) { Skill s = data.skills == null ? null : data.skills.get(h.skills.get(i)); known.add(s == null ? "???" : s.name); }
        int hidden = level >= 3 ? total - show : -1;   // -1 = 数も分からない
        return Json.map("rows", rows, "bars", bars, "skillsKnown", known, "skillsHidden", (long) hidden, "rankText", rt, "look", look);
    }

    // ------------------------------------------------------------------ 捕まえる

    /** 捕まえる結果。horse が入っていれば成功(牧場へ迎えるのは呼び出し側)。 */
    public static final class Catch {
        public final boolean ok; public final String msg; public final Horse horse;
        Catch(boolean ok, String msg, Horse horse) { this.ok = ok; this.msg = msg; this.horse = horse; }
    }

    public synchronized Catch capture(String scout, String wildId, String scoutName, long now, Rng rng) {
        Jobs.Profile p = pro(scout);
        if (!Jobs.enabled()) return new Catch(false, "ジョブは、いまお休み中です", null);
        if (p == null) return new Catch(false, "馬探屋だけの仕事です", null);
        WildSpawn.Wild w = data.wild.find(wildId);
        if (w == null || w.expiresMs <= now) return new Catch(false, "その馬は、もう去ってしまいました", null);
        int mine = 0; for (Horse h : data.horsesOf(scout)) if (!h.deceased) mine++;
        if (mine >= capacity(scout)) return new Catch(false, "持てる馬がいっぱいです(" + capacity(scout) + "頭まで)。売るか逃がしましょう", null);
        long cost = captureCost(scout, now);
        if (cost > 0 && !eco().withdraw(scout, cost)) return new Catch(false, "道具代(" + Money.fmt(cost) + ")が足りません", null);
        int tries = w.tries.merge(scout, 1, Integer::sum);
        double chance = captureChance(effRank(p, now), w.quality, capAdd(scout, now));
        if (!rng.chance(chance)) {
            if (tries >= triesMax(scout)) { data.wild.take(w.id, now); return new Catch(false, "逃げられてしまいました…", null); }
            data.wild.touch();
            return new Catch(false, "惜しい! 振りほどかれました(あと" + (triesMax(scout) - tries) + "回挑戦できます)", null);
        }
        Horse h = w.horse;
        h.id = "h-" + Long.toHexString(rng.nextLong() & 0xFFFFFFFFFFFFL);
        h.ownerUuid = scout; h.ownerName = scoutName; h.caught = true; h.wildQ = w.quality;
        h.ped[1] = h.id + "|" + h.name;
        data.wild.take(w.id, now);
        data.jobs.addXp(scout, TradeSettings.l("job.xp.scout"), now);
        data.saveHorse(h);
        return new Catch(true, "「" + h.name + "」(" + h.sex.label + "・" + WildSpawn.RANK_JA[h.wildQ] + ")を捕まえました!", h);
    }

    // ------------------------------------------------------------------ 捕まえた馬の管理(売る・セリに出す・逃がす)

    /** その人が捕まえた馬(いま手元にいるもの)。 */
    public List<Horse> caught(String uuid) {
        List<Horse> l = new ArrayList<>();
        for (Horse h : data.horsesOf(uuid)) if (!h.deceased && h.caught) l.add(h);
        return l;
    }

    /** 逃がせない理由(なければ null)。 */
    public String releaseBlock(Horse h, String uuid) {
        if (h == null || h.deceased || !uuid.equals(h.ownerUuid)) return "あなたの馬ではありません";
        if (!h.caught) return "逃がせるのは、野生から捕まえた馬だけです(ほかの馬は、売るか引退させてください)";
        if (!h.saleRef.isEmpty()) return "売りに出している馬は逃がせません";
        if (!h.clubId.isEmpty()) return "一口馬主・シンジケートの馬は逃がせません";
        if (!h.registeredRaceId.isEmpty()) return "レースに登録している馬は逃がせません";
        if (h.pregnantUntilMs > 0) return "妊娠中の馬は逃がせません";
        if (data.jobs.liveContract(h.id, Jobs.CType.TRAINER) != null || data.jobs.liveContract(h.id, Jobs.CType.JOCKEY) != null) return "調教師・騎手との契約がある馬は逃がせません";
        return null;
    }

    /** 逃がす(馬のデータを消す)。実体を消すのは mc 側。 */
    public synchronized Jobs.Res release(String uuid, String horseId, long now) {
        Horse h = data.horse(horseId);
        String why = releaseBlock(h, uuid);
        if (why != null) return new Jobs.Res(false, why, "");
        data.craft.releaseHorse(h.id);
        data.deleteHorse(h.id);
        Valuation.invalidate(data);
        data.log.add(uuid, "job", "🌾 「" + h.name + "」を野に逃がしました", now);
        return new Jobs.Res(true, "「" + h.name + "」を野に逃がしました", h.id);
    }

    public List<Object> caughtView(String uuid, long now) {
        List<Object> l = new ArrayList<>();
        for (Horse h : caught(uuid)) {
            l.add(Json.map("id", h.id, "name", h.name, "sex", h.sex.name(), "sexLabel", h.sex.label, "age", Math.round(h.ageYears(now, Training.CFG.yearMs) * 10) / 10.0,
                    "q", (long) h.wildQ, "rank", h.wildQ >= 1 && h.wildQ <= 5 ? WildSpawn.RANK_JA[h.wildQ] : "", "lineage", h.lineage.isEmpty() ? "系統なし" : h.lineage,
                    "style", h.style.name(), "styleLabel", h.style.label, "growth", h.growth.name(), "growthLabel", h.growth.label, "coat", h.coat.japaneseName(),
                    "onSale", !h.saleRef.isEmpty(), "club", !h.clubId.isEmpty(), "canRelease", releaseBlock(h, uuid) == null, "releaseNote", releaseBlock(h, uuid) == null ? "" : releaseBlock(h, uuid)));
        }
        return l;
    }
}
