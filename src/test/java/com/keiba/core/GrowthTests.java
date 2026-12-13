package com.keiba.core;

import com.keiba.core.Enums.*;
import java.util.*;

/** 成長型(早熟・早め・普通・遅め・晩成)の確認: 5段階・保存の互換・ピークと衰え・訓練の効き・伸びしろの減り・レースへの反映・遺伝・設定・型どうしの釣り合い。 */
public class GrowthTests {
    static int pass = 0, fail = 0;
    static void check(String name, boolean ok) { if (ok) pass++; else { fail++; System.out.println("FAIL: " + name); } }
    static final SkillLibrary LIB = SkillLibrary.withDefaults();

    public static void main(String[] args) {
        TradeSettings.reset();
        Training.applySettings();
        types();
        curves();
        training();
        raceEntry();
        genetics();
        settings();
        balance();
        System.out.println("GrowthTests: " + pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }

    static void types() {
        System.out.println("== 5段階・保存の互換");
        Growth[] g = Growth.values();
        check("5 types", g.length == 5);
        check("order early→late", g[0] == Growth.EARLY && g[1] == Growth.SEMI_EARLY && g[2] == Growth.NORMAL && g[3] == Growth.SEMI_LATE && g[4] == Growth.LATE);
        check("labels", g[0].label.equals("早熟") && g[1].label.equals("早め") && g[2].label.equals("普通") && g[3].label.equals("遅め") && g[4].label.equals("晩成"));
        Horse h = StarterHorses.foal(5, Sex.COLT, 0, "gt1", LIB);
        for (Growth t : g) { h.growth = t; check("roundtrip " + t, Horse.fromJson(h.toJson()).growth == t); }
        // 旧版の保存データ(3種の名前・成長型なし・未知の名前)でも読める
        Map<String, Object> m = h.toMap();
        m.put("growth", "EARLY"); check("old EARLY loads", Horse.fromMap(m).growth == Growth.EARLY);
        m.put("growth", "LATE"); check("old LATE loads", Horse.fromMap(m).growth == Growth.LATE);
        m.remove("growth"); check("missing → NORMAL", Horse.fromMap(m).growth == Growth.NORMAL);
        m.put("growth", "SUPER_LATE"); check("unknown → NORMAL", Horse.fromMap(m).growth == Growth.NORMAL);
    }

    static void curves() {
        System.out.println("== 力の出方・時期");
        for (Growth t : Growth.values()) {
            double from = GrowthModel.peakFrom(t), to = GrowthModel.peakTo(t);
            double top = GrowthModel.raceMul(t, (from + to) / 2);
            check(t + " peak is the max", top >= GrowthModel.raceMul(t, 2.0) && top >= GrowthModel.raceMul(t, to + 2));
            check(t + " rises into peak", GrowthModel.raceMul(t, from) >= GrowthModel.raceMul(t, 2.0) - 1e-9);
            check(t + " declines after peak", GrowthModel.raceMul(t, to + 1) < top && GrowthModel.raceMul(t, to + 3) < GrowthModel.raceMul(t, to + 1));
            check(t + " floor", GrowthModel.raceMul(t, 40) >= 0.55);
            check(t + " phases", GrowthModel.phase(t, from - 0.2).equals("成長期") && GrowthModel.phase(t, (from + to) / 2).equals("充実期") && GrowthModel.phase(t, to + 0.5).equals("下降期") && GrowthModel.phase(t, to + 3).equals("晩年"));
        }
        Growth[] g = Growth.values();
        for (int i = 1; i < g.length; i++) {
            check("peak later: " + g[i], GrowthModel.peakFrom(g[i]) > GrowthModel.peakFrom(g[i - 1]) && GrowthModel.peakTo(g[i]) > GrowthModel.peakTo(g[i - 1]));
            check("mature later: " + g[i], GrowthModel.matureAge(g[i]) > GrowthModel.matureAge(g[i - 1]));
            check("decline slower: " + g[i], GrowthModel.aging(g[i]) <= GrowthModel.aging(g[i - 1]));
        }
        check("classic age: early ≥ semi-early > normal > semi-late > late at 3", mono(3.0, true) && GrowthModel.raceMul(Growth.EARLY, 3.0) > GrowthModel.raceMul(Growth.LATE, 3.0));
        check("old age: late > semi-late > normal > semi-early > early at 7", mono(7.0, false));
        check("immaturity falls to 0 by peak", GrowthModel.immaturity(Growth.LATE, 5.0) == 0 && GrowthModel.immaturity(Growth.LATE, 2.0) > 0.8);
        check("note text", GrowthModel.note(Growth.EARLY, 5.0).contains("下降期") && GrowthModel.note(Growth.EARLY, 5.0).contains("伸びしろ") && GrowthModel.note(Growth.LATE, 3.0).contains("成長期"));
        // 決まった年齢でも設定を変えるとカーブが動く
        TradeSettings.set("growth.peakToEarly", 5.0);
        check("setting moves peak end", GrowthModel.peakTo(Growth.EARLY) == 5.0 && GrowthModel.raceMul(Growth.EARLY, 4.5) == GrowthModel.raceMul(Growth.EARLY, 3.0));
        TradeSettings.reset();
    }

    static boolean mono(double age, boolean descending) {
        Growth[] g = Growth.values();
        for (int i = 1; i < g.length; i++) {
            double a = GrowthModel.raceMul(g[i - 1], age), b = GrowthModel.raceMul(g[i], age);
            if (descending ? !(a >= b - 1e-9 && (i > 1 ? a > b : true)) : !(a < b)) return false;
        }
        return true;
    }

    static void training() {
        System.out.println("== 訓練・伸びしろ");
        Growth t = Growth.EARLY;
        double to = GrowthModel.peakTo(t);
        check("train effect 1 in prime", GrowthModel.trainMul(t, to) == 1.0);
        check("train effect fades", GrowthModel.trainMul(t, to + 1) < 1.0 && GrowthModel.trainMul(t, to + 3) < GrowthModel.trainMul(t, to + 1) && GrowthModel.trainMul(t, 30) >= 0.05);
        check("early fades faster than late", GrowthModel.trainMul(Growth.EARLY, 6.0) < GrowthModel.trainMul(Growth.LATE, 6.0) + 1e-9 && GrowthModel.trainMul(Growth.EARLY, 6.0) < 1.0);
        check("potential 100% in prime", GrowthModel.potentialMul(t, to) == 1.0);
        check("potential decays", GrowthModel.potentialMul(t, to + 2) < 1.0 && GrowthModel.potentialMul(t, to + 4) < GrowthModel.potentialMul(t, to + 2));
        check("potential floor", GrowthModel.potentialMul(t, 60) >= 0.70 - 1e-9);
        check("injury risk rises with age", GrowthModel.injuryMul(t, to + 2) > 1.0 && GrowthModel.injuryMul(t, to - 1) == 1.0);
        // 同じ馬を、充実期と充実期を過ぎてからで同じ訓練をさせる → 過ぎたほうが伸びない
        double young = totalGain(Growth.EARLY, 2.8), old = totalGain(Growth.EARLY, 6.5);
        check("older horse gains less (" + young + " vs " + old + ")", old < young * 0.6);
        // 訓練枠は小さくなるが、すでに伸びた能力は下がらない
        Horse h = StarterHorses.foal(21, Sex.COLT, 0, "gt2", LIB);
        h.growth = Growth.EARLY;
        long Y = Training.CFG.yearMs, now = (long) (3.0 * Y), last = 0;
        Rng rng = new Rng(3); int k = 0;
        int[] before = null; boolean neverDown = true;
        for (long tm = 0; tm <= (long) (9 * Y); tm += Training.CFG.cooldownMs) {
            Training.tick(h, tm, last); last = tm;
            double age = tm / (double) Y;
            int[] now5 = {h.stats.speed, h.stats.stamina, h.stats.power, h.stats.wit, h.stats.flex};
            if (before != null) for (int i = 0; i < 5; i++) if (now5[i] < before[i]) neverDown = false;
            before = now5;
            if (age > 0.4 && h.fatigue <= 55) Training.train(h, Training.Kind.values()[k++ % 5], 3, null, tm, rng);
            else if (h.fatigue > 55) Training.train(h, Training.Kind.REST, 3, null, tm, rng);
        }
        check("stats never decrease over a life", neverDown);
        double ageEnd = 9.0;
        for (int i = 0; i < 5; i++) {
            double cap = Training.growthCap(ageEnd, h.growth);
            check("band shrinks stat " + i, Training.band(h, i, ageEnd) < Training.band(h, i) && Training.band(h, i, ageEnd) >= Training.band(h, i) * 0.70 - 1e-6 && cap <= 1.0);
        }
    }

    /** 同じ素質の馬が age 歳のとき、疲労ゼロで5種の訓練を1周したときの能力の伸びの合計(平均) */
    static double totalGain(Growth g, double age) {
        double sum = 0; int n = 0;
        long Y = Training.CFG.yearMs;
        for (int s = 0; s < 40; s++) {
            Horse h = StarterHorses.foal(100 + s, Sex.COLT, 0, "tg" + s, LIB);
            h.growth = g;
            long at = (long) (age * Y);
            Training.mature(h, at);
            // 才能ぶんだけの能力にそろえて、訓練の伸びだけを見る
            for (int i = 0; i < 5; i++) h.stats.set(i, (int) Math.round(Training.natural(h, i, age)));
            Rng rng = new Rng(7 + s);
            long t = at;
            for (Training.Kind kd : new Training.Kind[]{Training.Kind.SPEED, Training.Kind.STAMINA, Training.Kind.POWER, Training.Kind.WIT, Training.Kind.FLEX}) {
                h.fatigue = 0; h.mood = 0; h.injuredUntilMs = 0;
                int a0 = h.stats.total();
                t += Training.CFG.cooldownMs;
                Training.Result r = Training.train(h, kd, 3, null, t, rng);
                if (r.ok) { sum += h.stats.total() - a0; n++; }
            }
        }
        return n == 0 ? 0 : sum / n;
    }

    static void raceEntry() {
        System.out.println("== レースへの反映");
        long Y = Training.CFG.yearMs;
        Horse h = StarterHorses.foal(31, Sex.COLT, 0, "gt3", LIB);
        h.stats = h.potential.copy();
        h.nat = h.stats.copy();
        h.growth = Growth.LATE; h.fatigue = 0;
        RaceDef sprint = new RaceDef(); sprint.distance = 1200;
        RaceDef stayer = new RaceDef(); stayer.distance = 3200;
        long at2 = (long) (2.0 * Y);
        Entrant s = RaceFactory.fromHorse(h, Style.SENKO, new Rng(1), sprint, null, at2, Y);
        Entrant l = RaceFactory.fromHorse(h, Style.SENKO, new Rng(1), stayer, null, at2, Y);
        check("immature horse loses stamina in long race (" + s.stats.stamina + " > " + l.stats.stamina + ")", l.stats.stamina < s.stats.stamina);
        check("speed unaffected by distance", l.stats.speed == s.stats.speed);
        long at6 = (long) (6.0 * Y);
        Entrant s6 = RaceFactory.fromHorse(h, Style.SENKO, new Rng(1), sprint, null, at6, Y);
        Entrant l6 = RaceFactory.fromHorse(h, Style.SENKO, new Rng(1), stayer, null, at6, Y);
        check("prime horse no long-distance penalty", l6.stats.stamina == s6.stats.stamina);
        check("staminaMul 1 for sprint", GrowthModel.staminaMul(Growth.LATE, 2.0, 1200) == 1.0 && GrowthModel.staminaMul(Growth.LATE, 2.0, 3200) < 1.0);
        TradeSettings.set("growth.longPenalty", 0);
        check("penalty off", GrowthModel.staminaMul(Growth.LATE, 2.0, 3200) == 1.0);
        TradeSettings.reset();
    }

    static void genetics() {
        System.out.println("== 遺伝");
        Horse s = StarterHorses.foal(41, Sex.COLT, 0, "s", LIB), d = StarterHorses.foal(42, Sex.FILLY, 0, "d", LIB);
        int[] cnt = new int[5];
        Rng rng = new Rng(9);
        s.growth = Growth.EARLY; d.growth = Growth.LATE;
        for (int i = 0; i < 4000; i++) cnt[Genetics.inheritGrowth(s, d, rng).ordinal()]++;
        boolean all = true; for (int c : cnt) if (c < 80) all = false;
        check("all 5 types appear " + Arrays.toString(cnt), all);
        check("early×late blends to the middle more than either random pick", cnt[2] > cnt[1] && cnt[2] > cnt[3]);
        check("parents' own types are the most common", cnt[0] > cnt[2] * 0.9 && cnt[4] > cnt[2] * 0.9);
        s.growth = Growth.NORMAL; d.growth = Growth.NORMAL;
        int[] c2 = new int[5];
        for (int i = 0; i < 4000; i++) c2[Genetics.inheritGrowth(s, d, rng).ordinal()]++;
        check("normal×normal mostly normal " + Arrays.toString(c2), c2[2] > 0.6 * 4000 && c2[0] > 0 && c2[4] > 0);
        Horse f = Genetics.breed(s, d, 5, 0, "foal", LIB);
        check("foal has growth", f.growth != null);
    }

    static void settings() {
        System.out.println("== 管理画面の設定");
        int n = 0; boolean allGroup = true;
        for (TradeSettings.Def def : TradeSettings.defs()) if (def.key.startsWith("growth.") && !def.key.equals("growth.talentShare")) { n++; if (!"成長型".equals(def.group)) allGroup = false; }
        check("growth settings registered (" + n + ")", n >= 5 * 6 + 8);
        check("grouped as 成長型", allGroup);
        for (String sx : GrowthModel.SUFFIX) for (String f : GrowthModel.FIELD) check("setting exists growth." + f + sx, TradeSettings.def("growth." + f + sx) != null);
        check("defaults come from the model", TradeSettings.get("growth.peakFromLate") == GrowthModel.def("peakFrom", 4) && TradeSettings.get("growth.agingEarly") == GrowthModel.def("aging", 0));
    }

    /** 同じ素質・同じ訓練で型だけ変えて走らせ、どの型も極端に有利・不利にならないことを確かめる。 */
    static void balance() {
        System.out.println("== 型どうしの釣り合い(シミュレーション)");
        GrowthHarness.main(new String[]{"30", "240"});
        double[] life = GrowthHarness.LIFE;
        double mn = 1e9, mx = 0; for (double v : life) { mn = Math.min(mn, v); mx = Math.max(mx, v); }
        check("lifetime share of each type within 14–27% " + Arrays.toString(life), mn >= 14 && mx <= 27);
        double[][] by = GrowthHarness.BYAGE; // [年齢][型]
        int i3 = 2, i7 = 7;
        check("age 3: early type leads, late type trails", by[i3][0] > by[i3][4] && by[i3][0] > 20);
        check("age 7: late type leads, early type trails", by[i7][4] > by[i7][0] && by[i7][4] > 20);
        double lateYoung = (by[0][4] + by[1][4] + by[2][4]) / 3;
        check("late type still wins sometimes when young (" + lateYoung + "%)", lateYoung >= 3);
        double earlyOld = (by[7][0] + by[8][0] + by[9][0]) / 3;
        check("early type still wins sometimes when old (" + earlyOld + "%)", earlyOld >= 2);
    }
}
