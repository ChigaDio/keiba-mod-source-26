package com.keiba.core;

import com.keiba.core.Enums.*;
import com.keiba.core.Skill.Rarity;

import java.util.*;

/** 標準スキル100種類以上: 定義の整合・脚質/距離の数合わせ・実際に発動するか・脚質バランスを壊していないか。 */
public class SkillPackTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static Entrant horse(int i, Style st, int stat, List<String> skills) {
        Entrant e = new Entrant();
        e.id = "h" + i; e.name = "H" + i; e.number = i + 1; e.gate = i / 2 + 1;
        e.stats = new Stats(stat, stat, stat, stat, stat);
        e.apt = Aptitudes.all(Apt.A);
        e.style = st; e.skills = new ArrayList<>(skills);
        return e;
    }

    public static void main(String[] args) {
        SkillLibrary lib = SkillLibrary.withDefaults();
        List<Skill> all = new ArrayList<>(); for (Skill s : lib.all()) all.add(s);
        check(all.size() >= 100, "標準スキルが100種類以上: " + all.size());
        check(new HashSet<>(all.stream().map(s -> s.id).toList()).size() == all.size(), "idが重複しない");
        check(new HashSet<>(all.stream().map(s -> s.name).toList()).size() == all.size(), "名前が重複しない");
        boolean desc = true, cost = true, eff = true;
        for (Skill s : all) {
            if (s.description == null || s.description.isEmpty()) desc = false;
            if (s.rarity == Rarity.UNIQUE ? s.cost != 0 : s.rarity == Rarity.RARE ? (s.cost < 180 || s.cost > 300) : (s.cost < 90 || s.cost > 170)) { cost = false; System.out.println("  cost " + s.id + " " + s.cost); }
            if (s.effects.isEmpty() || s.windowStart < 0 || s.windowEnd > 1 || s.windowStart >= s.windowEnd) { eff = false; System.out.println("  window " + s.id); }
        }
        check(desc, "全スキルに説明がある");
        check(cost, "コストが等級に合っている(通常90〜170・レア180〜300・固有0)");
        check(eff, "効果があり、判定区間が正しい");
        int rare = 0, uniq = 0; for (Skill s : all) { if (s.rarity == Rarity.RARE) rare++; if (s.rarity == Rarity.UNIQUE) uniq++; }
        check(rare >= 20 && uniq >= 10, "レア" + rare + "種・固有" + uniq + "種");

        // 脚質専用スキルは4脚質に同じ数、距離別も同じ数
        int[] byStyle = new int[4];
        for (Skill s : all) if (s.rarity != Rarity.UNIQUE) for (int k = 0; k < 4; k++) if (s.precondition.equals("running_style==" + Style.values()[k].name())) byStyle[k]++;
        boolean eq = true; for (int k = 1; k < 4; k++) if (byStyle[k] != byStyle[0]) eq = false;
        check(eq && byStyle[0] >= 6, "脚質専用スキルは4脚質に同じ数ずつ " + Arrays.toString(byStyle));
        String[] dist = {"SPRINT", "MILE", "MIDDLE", "LONG"}; int[] byDist = new int[4];
        for (Skill s : all) if (s.rarity != Rarity.UNIQUE) for (int k = 0; k < 4; k++) if (s.condition.startsWith("distance_type==" + dist[k])) byDist[k]++;
        eq = true; for (int k = 1; k < 4; k++) if (byDist[k] != byDist[0]) eq = false;
        check(eq && byDist[0] >= 3, "距離別スキルは4区分に同じ数ずつ " + Arrays.toString(byDist));

        // 実際に発動するか(天候・馬場・距離・コースをかえて大量に走らせる)
        Map<String, Integer> fired = new HashMap<>();
        List<String> ids = new ArrayList<>(); for (Skill s : all) ids.add(s.id);
        Rng rng = new Rng(2026);
        Weather[] ws = Weather.values(); Ground[] gs = Ground.values();
        int[] dists = {1200, 1600, 2000, 2400, 3000};
        int races = 900;
        for (int r = 0; r < races; r++) {
            int field = r % 3 == 0 ? 8 : r % 3 == 1 ? 12 : 16;
            List<Entrant> es = new ArrayList<>();
            for (int i = 0; i < field; i++) {
                List<String> sk = new ArrayList<>(); for (int q = 0; q < 12; q++) { String id = ids.get(rng.nextInt(ids.size())); if (!sk.contains(id)) sk.add(id); }
                es.add(horse(i, Style.values()[rng.nextInt(4)], 700, sk));
            }
            RaceSpec spec = new RaceSpec();
            spec.course = BalanceHarness.course(r % 4 == 0 ? Surface.DIRT : Surface.TURF); spec.distance = dists[r % dists.length]; spec.seed = 777 + r * 13L;
            spec.weather = ws[r % ws.length]; spec.ground = gs[(r / 4) % gs.length];
            RaceResult res = RaceSimulator.run(spec, es, lib);
            for (RaceResult.Event ev : res.events) {
                if (!ev.kind.equals("SKILL")) continue;
                int a = ev.text.indexOf('「'), b = ev.text.indexOf('」');
                if (a >= 0 && b > a) fired.merge(ev.text.substring(a + 1, b), 1, Integer::sum);
            }
        }
        List<String> silent = new ArrayList<>();
        for (Skill s : all) if (!fired.containsKey(s.name) && !s.condition.contains("slope")) silent.add(s.id);   // 坂の条件は、坂のないテスト用コースでは発動しない
        check(silent.size() <= all.size() * 0.03, "ほとんどのスキルが実際に発動する(未発動 " + silent.size() + "/" + all.size() + ": " + silent + ")");

        // 脚質バランス: 全馬同じ能力・スキルをランダムに持たせたとき、脚質ごとの勝ち数が偏りすぎない(基本36種のみの場合と比べる)
        List<Skill> base = all.subList(0, 36);
        for (int D : new int[]{1600, 2400}) {
            double[] w0 = balance(lib, base, D), w1 = balance(lib, all, D);
            StringBuilder a0 = new StringBuilder(), a1 = new StringBuilder(); double dev0 = 0, dev1 = 0;
            for (int k = 0; k < 4; k++) {
                a0.append(String.format("%s%.1f%% ", Style.values()[k].label, 100 * w0[k])); a1.append(String.format("%s%.1f%% ", Style.values()[k].label, 100 * w1[k]));
                dev0 += Math.abs(w0[k] - 0.25); dev1 += Math.abs(w1[k] - 0.25);
            }
            System.out.println("  " + D + "m 基本36種: " + a0 + " / 全スキル: " + a1);
            // 全馬同能力・同適性の素のレースは前の脚質が有利(スキルなしでも同じ)。スキルを増やしてそれを悪化させないことを確かめる
            check(dev1 <= dev0 + 0.06, D + "m: スキルを増やしても脚質の偏りが悪化しない(偏り合計 基本" + String.format("%.2f", dev0) + " → 全" + String.format("%.2f", dev1) + ")");
        }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    /** 全馬同能力・ランダムスキル(各4つ)のときの脚質別の勝ち割合。 */
    static double[] balance(SkillLibrary lib, List<Skill> pool, int D) {
        double[] wins = new double[4];
        Rng r2 = new Rng(555 + D);
        int R = 700;
        for (int r = 0; r < R; r++) {
            List<Entrant> es = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                List<String> sk = new ArrayList<>();
                for (int q = 0; q < 4; q++) { Skill s = pool.get(r2.nextInt(pool.size())); if (s.rarity != Rarity.UNIQUE && !sk.contains(s.id)) sk.add(s.id); }
                es.add(horse(i, Style.values()[i % 4], 700, sk));
            }
            Collections.shuffle(es, new Random(r2.nextLong()));
            for (int i = 0; i < es.size(); i++) es.get(i).number = i + 1;
            RaceSpec spec = new RaceSpec();
            spec.course = BalanceHarness.course(Surface.TURF); spec.distance = D; spec.seed = 31 + r * 7L + D;
            RaceResult res = RaceSimulator.run(spec, es, lib);
            for (int i = 0; i < es.size(); i++) if (res.rank[i] == 1) wins[es.get(i).style.ordinal()]++;
        }
        for (int k = 0; k < 4; k++) wins[k] /= R;
        return wins;
    }
}
