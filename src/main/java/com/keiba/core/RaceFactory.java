package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.*;

/**
 * 登録受付が終わった時点で、出走表・予想・オッズ・結果(シミュレーション)をまとめて作る。
 * 出力は RaceInstance(保存用)の入力と、実行時だけ持つ Prepared(メモリ上)。
 * 同じ RaceInstance(seed と entrants)から Prepared を何度でも再構築でき、結果は常に同じになる。
 */
public final class RaceFactory {
    private RaceFactory() {}

    public static final class Prepared {
        public RaceInstance inst;
        public RaceDef def;
        public Venue venue;
        public RaceSpec spec;
        public List<Entrant> field;
        public RaceResult result;
        public Forecast forecast;
        public Betting.Pool pool;
        public Newspaper.Paper paper;
        public List<Announcer.Line> commentary;
        /** 馬番 → インデックス */
        public int[] numberToIndex;

        public int indexOfNumber(int number) { return numberToIndex[number]; }
    }

    /** 馬番の枠割り(JRA方式: 9頭以上は外枠から2頭ずつ)。 */
    public static int gateOf(int number, int n) {
        if (n <= 8) return number;
        int base = n / 8, rem = n % 8;
        int idx = 0;
        for (int g = 1; g <= 8; g++) {
            int cnt = base + (g > 8 - rem ? 1 : 0);
            if (number <= idx + cnt) return g;
            idx += cnt;
        }
        return 8;
    }

    /** 天候と馬場状態を決める(シードで固定)。 */
    public static void decideConditions(RaceInstance inst, RaceDef def, Venue venue) {
        Rng rng = Rng.derive(inst.seed, 0xC0FFEE);
        double rain = def.rainBias >= 0 ? def.rainBias : venue.rainBias;
        double r = rng.nextDouble();
        if (r < rain * 0.55) inst.weather = Weather.RAIN;
        else if (r < rain * 0.55 + 0.04 && rain > 0.15) inst.weather = Weather.SNOW;
        else if (rng.chance(0.3)) inst.weather = Weather.CLOUDY;
        else inst.weather = Weather.SUNNY;
        double w = rng.nextDouble();
        if (inst.weather == Weather.RAIN) inst.ground = w < 0.35 ? Ground.YIELDING : w < 0.75 ? Ground.SOFT : Ground.HEAVY;
        else if (inst.weather == Weather.SNOW) inst.ground = w < 0.5 ? Ground.SOFT : Ground.HEAVY;
        else inst.ground = w < 0.80 ? Ground.GOOD : w < 0.95 ? Ground.YIELDING : Ground.SOFT;
    }

    /** 受付終了: 馬をエントラントに変換し、COM馬で頭数を埋め、馬番を抽選して inst.entrants を確定する。 */
    public static void closeEntries(RaceInstance inst, RaceDef def, Venue venue, Map<String, Horse> horses,
                                    List<CpuHorseDef> cpuDefs, SkillLibrary lib, long nowMs, long yearMs) {
        closeEntries(inst, def, venue, horses, cpuDefs, Collections.emptyList(), lib, nowMs, yearMs);
    }

    /** dummies: クラスごとのダミー馬のプール。足りない頭数は、まずここから足す(無ければその場でCOM馬を作る)。 */
    public static void closeEntries(RaceInstance inst, RaceDef def, Venue venue, Map<String, Horse> horses,
                                    List<CpuHorseDef> cpuDefs, Collection<DummyHorse> dummies, SkillLibrary lib, long nowMs, long yearMs) {
        closeEntries(inst, def, venue, horses, cpuDefs, dummies, Collections.emptyList(), lib, nowMs, yearMs);
    }

    /** invaders: 世界イベント(地下の悪魔の侵略)の侵略馬(最大3頭)。馬番はいちばん後ろになり、馬券の対象外。 */
    public static void closeEntries(RaceInstance inst, RaceDef def, Venue venue, Map<String, Horse> horses,
                                    List<CpuHorseDef> cpuDefs, Collection<DummyHorse> dummies, List<Entrant> invaders, SkillLibrary lib, long nowMs, long yearMs) {
        Rng rng = Rng.derive(inst.seed, 0xE17A);
        List<Entrant> field = new ArrayList<>();
        Set<String> usedNames = new HashSet<>();
        List<RaceInstance.Entry> kept = new ArrayList<>();
        for (RaceInstance.Entry en : inst.entries) {
            if (en.com) continue;
            Horse h = horses.get(en.horseId);
            if (h == null) continue;
            Entrant e = fromHorse(h, en.style, rng, def, venue, nowMs, yearMs);
            e.ownerName = en.ownerName;
            usedNames.add(e.name);
            field.add(e);
            kept.add(en);
        }
        inst.entries = kept;
        int players = field.size();
        // CPU馬(管理画面の指定馬を優先)
        int invN = invaders == null ? 0 : Math.min(3, invaders.size());
        for (int i = 0; i < invN; i++) usedNames.add(invaders.get(i).name);
        int target = Math.max(def.minField, Math.min(def.maxField, Math.max(players + 3, def.minField)));
        if (players >= def.maxField) target = def.maxField;
        target = Math.max(0, Math.min(target, def.maxField - invN));   // 侵略馬のぶんの枠をあける
        target = Math.max(target, def.minField - invN);
        List<CpuHorseDef> cands = new ArrayList<>();
        for (CpuHorseDef c : cpuDefs) if (c.raceIds.isEmpty() || c.raceIds.contains(def.id)) cands.add(c);
        Collections.shuffle(cands, new Random(rng.nextLong()));
        boolean ug = def.venueType == RaceDef.VenueType.UNDERGROUND;
        for (CpuHorseDef c : cands) {
            if (field.size() >= target) break;
            if (!def.cpuOk) break;   // CPU馬が出られないレース(カスタムレースの設定)
            if (ug && c.raceIds.isEmpty()) continue;   // 地下競馬には、汎用のCPU馬は出ない(出るのは指定された馬と、地下専用のダミー馬だけ)
            if (c.raceIds.isEmpty() && !rng.chance(0.25)) continue; // 汎用CPUは毎回は出ない
            if (!rng.chance(c.chance)) continue;
            Entrant e = c.toEntrant();
            if (e.jockeyName.isEmpty()) ComHorses.noJockeyName(rng);
            e.jockey = ComHorses.jockeySkill(rng, def.comLevelEffective());
            usedNames.add(e.name);
            field.add(e);
        }
        Surface surf = def.surface;
        // 規定の頭数に足りないぶんはダミー馬(そのクラスの、少し弱めの馬)で埋める
        if (field.size() < target && (Dummies.enabled() || ug) && dummies != null && !dummies.isEmpty()) {
            double strength = ug ? TradeSettings.get("ug.dummyScale") : ComHorses.comLevel(def) / Math.max(1.0, def.comLevelEffective());   // race.comScale などの設定を反映(地下は ug.dummyScale)
            for (DummyHorse d : Dummies.pick(dummies, def, surf, target - field.size(), rng, usedNames)) {
                usedNames.add(d.name);
                field.add(d.toEntrant(strength, rng, def.comLevelEffective()));
            }
        }
        while (field.size() < target) field.add(ComHorses.generate(def, surf, def.distance, rng, lib, usedNames));
        // 馬番の抽選(侵略馬以外をシャッフル。侵略馬はいちばん後ろの馬番)
        int others = field.size();
        for (int i = 0; i < invN; i++) { Entrant iv = invaders.get(i); iv.invader = true; field.add(iv); }
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < field.size(); i++) idx.add(i);
        Collections.shuffle(idx.subList(0, others), new Random(rng.nextLong()));
        if (invN > 1) Collections.shuffle(idx.subList(others, field.size()), new Random(rng.nextLong()));
        int n = field.size();
        List<Entrant> ordered = new ArrayList<>(Collections.nCopies(n, (Entrant) null));
        for (int k = 0; k < n; k++) {
            Entrant e = field.get(idx.get(k));
            e.number = k + 1;
            e.gate = gateOf(e.number, n);
            ordered.set(k, e);
        }
        // エントリーに馬番を反映
        Map<String, Entrant> byId = new HashMap<>();
        for (Entrant e : ordered) byId.put(e.id, e);
        for (RaceInstance.Entry en : inst.entries) {
            Entrant e = byId.get(en.horseId);
            if (e != null) { en.number = e.number; en.gate = e.gate; }
        }
        for (Entrant e : ordered) if (e.id.startsWith("com:") || e.id.startsWith("cpu:") || e.id.startsWith("dmy:")) {
            RaceInstance.Entry en = new RaceInstance.Entry();
            en.horseId = e.id; en.com = true; en.style = e.style; en.number = e.number; en.gate = e.gate; en.ownerName = "CPU";
            inst.entries.add(en);
        }
        inst.entrants = ordered;
    }

    /** 馬からレース用スナップショットを作る(年齢・疲労・勝利実績・輸送ストレスは反映しない簡易版)。 */
    public static Entrant fromHorse(Horse h, Style style, Rng rng) { return fromHorse(h, style, rng, null, null, 0, 0); }

    /**
     * 馬からレース用スナップショットを作る。成長型の年齢カーブ・疲れ・白因子(勝利実績)・気性・輸送ストレスを反映する。
     * def/venue が null なら反映しない。
     */
    public static Entrant fromHorse(Horse h, Style style, Rng rng, RaceDef def, Venue venue, long nowMs, long yearMs) {
        if (nowMs > 0) Training.mature(h, nowMs);
        Entrant e = new Entrant();
        e.id = h.id; e.name = h.name; e.look = h.look == null ? "" : h.look; e.stats = h.stats.copy(); e.apt = h.apt.copy(); e.style = style;
        e.temper = h.temper;
        if (def != null && yearMs > 0) {
            double m = Lifecycle.ageCurve(h.growth, h.ageYears(nowMs, yearMs)) * Lifecycle.fatigueMul(Math.min(100, h.fatigue + HorseFx.tired(h, nowMs))) * (1.0 + Genetics.whiteBonus(h, def.id));
            for (int i = 0; i < 5; i++) e.stats.set(i, (int) Math.round(e.stats.get(i) * m));
            // 成長途上の馬は長い距離で粘れない
            double sm = GrowthModel.staminaMul(h.growth, h.ageYears(nowMs, yearMs), def.distance);
            if (sm < 1.0) e.stats.set(1, (int) Math.round(e.stats.get(1) * sm));
        }
        // 闇市のアイテムの効果(能力の増減)。出走受付の締め切りの時点で決まる
        if (nowMs > 0 && !h.fx.isEmpty()) {
            for (int i = 0; i < 5; i++) {
                double pct = HorseFx.statPct(h, i, nowMs);
                if (pct != 0) e.stats.set(i, Math.max(1, (int) Math.round(e.stats.get(i) * (1.0 + pct / 100.0))));
            }
        }
        e.skills = new ArrayList<>(h.skills);
        e.player = true;
        int transport = def == null ? 0 : Lifecycle.transportCondition(h.temper, def.venueType, rng);
        e.condition = Math.max(-2, Math.min(2, h.mood + transport + (nowMs > 0 ? HorseFx.cond(h, nowMs) : 0)));
        e.jockeyName = ComHorses.noJockeyName(rng);
        e.jockey = Math.max(0.05, Math.min(1.0, h.jockeySkillPref + rng.gaussian() * 0.1));
        e.silks = ComHorses.randomSilks(rng);   // 乱数列を変えないため引くだけ。見た目は applyLiveries で決める
        e.silkOwner = h.ownerUuid;
        e.menko = h.menko.present() ? h.menko.copy() : null;
        return e;
    }

    /** クラスごとの荒れやすさ。G1・G2は強い馬が抜けやすいので、標準より荒れやすくする(管理画面で調整可)。 */
    public static double chaosFor(RaceDef def) {
        double base = TradeSettings.get("race.chaos");
        switch (def.grade) {
            case G1: return base * TradeSettings.get("race.chaosG1");
            case G2: return base * TradeSettings.get("race.chaosG2");
            default: return base;
        }
    }

    /** 出走表(inst.entrants)から結果・予想・オッズ・新聞を再構築する。決定的。 */
    public static Prepared prepare(RaceInstance inst, RaceDef def, Venue venue, SkillLibrary lib, Map<String, Horse> horses,
                                   List<Betting.Ticket> tickets, long nowMs, long yearMs, int forecastSims, long publicMoney) {
        Prepared p = new Prepared();
        p.inst = inst; p.def = def; p.venue = venue;
        p.field = inst.entrants;
        RaceSpec spec = new RaceSpec();
        spec.course = venue.course(def.surface);
        spec.distance = def.distance;
        spec.ground = inst.ground; spec.weather = inst.weather;
        spec.seed = inst.seed;
        if (inst.chaos <= 0) inst.chaos = chaosFor(def);
        spec.chaos = inst.chaos;
        p.spec = spec;
        int n = p.field.size();
        p.numberToIndex = new int[n + 2];
        for (int i = 0; i < n; i++) p.numberToIndex[p.field.get(i).number] = i;
        // 結果(本番)
        p.result = RaceSimulator.run(spec, p.field, lib);
        // 予想(別シード)
        p.forecast = Forecast.run(spec, p.field, lib, forecastSims, 0x5EED);
        // 売上プール
        p.pool = new Betting.Pool(n);
        int inv = 0; for (Entrant e : p.field) if (e.invader) inv++;
        p.pool.betSize = Math.max(0, n - inv);   // 侵略馬は馬券の対象外(馬番がいちばん後ろ)
        Rng prng = Rng.derive(inst.seed, 0xB37);
        Betting.addPublicMoney(p.pool, p.forecast, publicMoney, prng);
        if (tickets != null) for (Betting.Ticket t : tickets) p.pool.add(t.type, t.picks, t.amount);
        // 新聞・実況
        List<Horse> hl = new ArrayList<>();
        for (Entrant e : p.field) hl.add(horses == null ? null : horses.get(e.id));
        p.paper = Newspaper.generate(def.name, venue.name, spec, p.field, p.forecast, hl, nowMs, yearMs, Rng.derive(inst.seed, 0xBEEF));
        p.commentary = Announcer.generate(p.result, p.field, def.name, spec);
        // 着順の馬番
        int[] fo = new int[n];
        double[] ft = new double[n];
        for (int k = 0; k < n; k++) { fo[k] = p.field.get(p.result.order[k]).number; ft[k] = p.result.finishTime[p.result.order[k]] * RaceResult.timeScale(); }
        inst.finishNumbers = fo; inst.finishTimes = ft;
        return p;
    }

    /** 賞金表(馬番→賞金)。 */
    public static long prizeFor(RaceDef def, int rank) {
        if (rank < 1 || rank > 5) return 0;
        return Math.round(def.prize * def.prizeShare[rank - 1]);
    }
}
