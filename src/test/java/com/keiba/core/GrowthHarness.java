package com.keiba.core;

import com.keiba.core.Enums.*;
import java.util.*;

/**
 * 成長型ごとの強さを比べる(同じ素質・同じ訓練の馬を、成長型だけ変えて年齢別に走らせる)。
 * 使い方: java ... com.keiba.core.GrowthHarness [馬の数=500] [1年齢あたりのレース数=600] [訓練の頻度=1.0(1=クールタイムごとに必ず)]
 * 見るもの: ①年齢ごとの平均能力(レースでの倍率込み) ②年齢ごとの勝ちシェア(全型が互角なら 1/型の数) ③一生の勝ちシェア(年齢の重みを足した合計)
 */
public class GrowthHarness {
    static CourseLayout course(Surface s) {
        CourseLayout c = new CourseLayout();
        c.name = "test"; c.surface = s; c.circumference = 2083; c.homeStraight = 526; c.overrun = 300; c.backStraight = 480; c.width = 30;
        return c.build();
    }

    /** 直近の実行結果: 一生の勝ちシェア%(型の順) と 年齢別の勝ちシェア */
    static double[] LIFE; static double[][] BYAGE; static double[] AGES;

    public static void main(String[] a) {
        ageRow.clear();
        int N = a.length > 0 ? Integer.parseInt(a[0]) : 500;
        int R = a.length > 1 ? Integer.parseInt(a[1]) : 600;
        double freq = a.length > 2 ? Double.parseDouble(a[2]) : 1.0;
        TradeSettings.reset();
        for (int i = 3; i < a.length; i++) { String[] kv = a[i].split("="); TradeSettings.set("growth." + kv[0], Double.parseDouble(kv[1])); }
        Training.applySettings();
        long yearMs = Training.CFG.yearMs, step = Training.CFG.cooldownMs;
        SkillLibrary lib = SkillLibrary.withDefaults();
        Growth[] types = Growth.values();
        double[] ages = {2.0, 2.5, 3.0, 3.5, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0};
        // snap[type][ageIndex] = その年齢での出走用スナップショット(馬ごと)
        List<List<List<Entrant>>> snap = new ArrayList<>();
        for (int t = 0; t < types.length; t++) { List<List<Entrant>> l = new ArrayList<>(); for (int k = 0; k < ages.length; k++) l.add(new ArrayList<>()); snap.add(l); }
        RaceDef def = new RaceDef(); def.id = "x"; def.venueType = RaceDef.VenueType.CENTRAL;
        double[][] avg = new double[types.length][ages.length];
        long t0 = System.currentTimeMillis();
        for (int i = 0; i < N; i++) {
            for (int t = 0; t < types.length; t++) {
                Horse h = StarterHorses.foal(9000 + i, i % 2 == 0 ? Sex.COLT : Sex.FILLY, 0, "g" + i + "_" + t, lib);
                h.growth = types[t];
                Rng rng = new Rng(777 + i);                 // 訓練の運は型が違っても同じ並びにする
                long now = 0, last = 0; int kind = 0, ai = 0;
                long end = (long) (9.0 * yearMs) + 1;
                while (now <= end) {
                    double age = now / (double) yearMs;
                    while (ai < ages.length && age >= ages[ai]) {
                        Entrant e = RaceFactory.fromHorse(h, h.style, new Rng(1), def, null2(), now, yearMs);
                        snap.get(t).get(ai).add(e);
                        avg[t][ai] += (e.stats.speed + e.stats.stamina + e.stats.power + e.stats.wit + e.stats.flex) / 5.0;
                        ai++;
                    }
                    Training.tick(h, now, last); last = now;
                    if (age >= 0.4 && age < 6.5 && rng.nextDouble() < freq) {
                        Training.Kind k;
                        if (h.fatigue > 55) k = Training.Kind.REST; else k = Training.Kind.values()[kind++ % 5];
                        Training.train(h, k, 3, null, now, rng);
                    }
                    now += step;
                }
            }
        }
        System.out.printf("育成 %d頭×%d型 (%.0f秒)  1歳=%.0f時間 訓練間隔=%d分 頻度%.0f%%%n", N, types.length, (System.currentTimeMillis() - t0) / 1000.0, yearMs / 3600000.0, step / 60000, freq * 100);
        System.out.println("---- 年齢ごとの平均能力(5能力の平均・年齢倍率込み)");
        StringBuilder hd = new StringBuilder("          ");
        for (double ag : ages) hd.append(String.format("%6.1f", ag));
        System.out.println(hd);
        for (int t = 0; t < types.length; t++) {
            StringBuilder sb = new StringBuilder(String.format("%-8s", types[t].label));
            for (int k = 0; k < ages.length; k++) sb.append(String.format("%6.0f", avg[t][k] / N));
            System.out.println(sb);
        }
        // 年齢ごとの勝ちシェア: 全型を等しく混ぜた18頭立てを R レース
        System.out.println("---- 年齢ごとの勝ちシェア%(互角なら " + String.format("%.1f", 100.0 / types.length) + ")");
        System.out.println(hd);
        double[] life = new double[types.length];
        int[] dists = {1600, 2000, 2400};
        for (int k = 0; k < ages.length; k++) {
            double[] wins = new double[types.length];
            Rng rng = new Rng(4242 + k);
            for (int r = 0; r < R; r++) {
                List<Entrant> es = new ArrayList<>(); int[] tp = new int[18];
                for (int j = 0; j < 18; j++) {
                    int t = rng.nextInt(types.length);
                    List<Entrant> pool = snap.get(t).get(k);
                    Entrant src = pool.get(rng.nextInt(pool.size()));
                    Entrant e = copy(src); e.number = j + 1; e.gate = j / 2 + 1; es.add(e); tp[j] = t;
                }
                RaceSpec spec = new RaceSpec();
                spec.course = course(Surface.TURF); spec.distance = dists[r % 3]; spec.seed = 100 + r * 31L + k * 7919L;
                RaceResult res = RaceSimulator.run(spec, es, lib);
                for (int j = 0; j < 18; j++) if (res.rank[j] == 1) wins[tp[j]]++;
            }
            for (int t = 0; t < types.length; t++) { life[t] += wins[t] / R; snap.get(t).get(k).size(); }
            for (int t = 0; t < types.length; t++) wins[t] = 100.0 * wins[t] / R;
            ageRow.add(wins);
        }
        for (int t = 0; t < types.length; t++) {
            StringBuilder sb = new StringBuilder(String.format("%-8s", types[t].label));
            for (int k = 0; k < ages.length; k++) sb.append(String.format("%6.1f", ageRow.get(k)[t]));
            System.out.println(sb);
        }
        AGES = ages; BYAGE = ageRow.toArray(new double[0][]);
        // 一生: 2〜3歳(クラシック期)・4〜5歳(盛り)・6歳以上 の3区間と、年数で重みをつけた合計
        System.out.println("---- 区間ごとの勝ちシェア%(その区間の平均)");
        int[][] seg = {{0, 4}, {4, 6}, {6, 10}};
        String[] segName = {"2〜3.5歳", "4〜5歳", "6〜9歳", "一生(年数重み)"};
        double[] w = {0.5, 0.5, 0.5, 0.5, 1, 1, 1, 1, 1, 1};     // 区間の長さで重み(2〜3.5歳は0.5年刻み)
        System.out.printf("%-8s", ""); for (String s : segName) System.out.printf("%14s", s); System.out.println();
        for (int t = 0; t < types.length; t++) {
            StringBuilder sb = new StringBuilder(String.format("%-8s", types[t].label));
            for (int[] sg : seg) { double s = 0; for (int k = sg[0]; k < sg[1]; k++) s += ageRow.get(k)[t]; sb.append(String.format("%14.1f", s / (sg[1] - sg[0]))); }
            double tot = 0, wsum = 0; for (int k = 0; k < ages.length; k++) { tot += ageRow.get(k)[t] * w[k]; wsum += w[k]; }
            sb.append(String.format("%14.1f", tot / wsum)); if (LIFE == null || LIFE.length != types.length) LIFE = new double[types.length]; LIFE[t] = tot / wsum;
            System.out.println(sb);
        }
    }

    static final List<double[]> ageRow = new ArrayList<>();

    static Venue null2() { return null; }

    static Entrant copy(Entrant s) {
        Entrant e = new Entrant();
        e.id = s.id; e.name = s.name; e.stats = s.stats.copy(); e.apt = s.apt.copy(); e.style = s.style; e.temper = s.temper;
        e.skills = new ArrayList<>(s.skills); e.player = true; e.condition = 0; e.jockey = 0.5;
        e.silks = s.silks; return e;
    }
}
