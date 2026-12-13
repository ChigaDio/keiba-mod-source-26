package com.keiba.core;

import com.keiba.core.Enums.*;
import java.util.*;

/**
 * 脚質のじゃんけん: 逃げ馬の頭数(の多い/少ない)別に、脚質ごとの1頭あたり勝率(期待値=1頭あたり1/頭数)を測る。
 * 脚質は馬ごとに独立一様、能力は混合ばらつき(Calib4 と同じ)。 args: races [fieldSize] [seed]
 */
public class PaceRps {
    public static void main(String[] a) {
        int races = Integer.parseInt(a[0]);
        int n = a.length > 1 ? Integer.parseInt(a[1]) : 16;
        long seed = a.length > 2 ? Long.parseLong(a[2]) : 99;
        String late = System.getProperty("late");
        if (late != null) { String[] q = late.split(","); for (int i = 0; i < 4; i++) RaceSimulator.TUNING.paceLate[i] = Double.parseDouble(q[i]); }
        String hp = System.getProperty("hp");
        if (hp != null) { String[] q = hp.split(","); for (int i = 0; i < 4; i++) RaceSimulator.TUNING.paceHp[i] = Double.parseDouble(q[i]); }
        System.out.println("paceLate=" + Arrays.toString(RaceSimulator.TUNING.paceLate) + " paceHp=" + Arrays.toString(RaceSimulator.TUNING.paceHp));
        SkillLibrary lib = SkillLibrary.withDefaults();
        List<CourseLayout> courses = new ArrayList<>();
        for (Surface sf : new Surface[]{Surface.TURF, Surface.DIRT}) courses.add(BalanceHarness.course(sf));
        int[] dists = {1200, 1600, 2000, 2400};
        // bins: 逃げ頭数 0-1(少), 2-4(普通), 5+(多)
        String[] binName = {"逃げ0〜1頭(スロー)", "逃げ2〜4頭(平均)", "逃げ5頭以上(ハイ)"};
        double[][] wins = new double[3][4], heads = new double[3][4]; double[] cnt = new double[3];
        Rng rng = new Rng(seed);
        for (int r = 0; r < races; r++) {
            int D = dists[rng.nextInt(dists.length)];
            double level = 500 + rng.nextInt(400), spread = Math.exp(Math.log(0.03) + rng.nextDouble() * (Math.log(0.30) - Math.log(0.03)));
            List<Entrant> es = new ArrayList<>(); int nige = 0;
            for (int i = 0; i < n; i++) {
                Style st = Style.values()[rng.nextInt(4)];
                if (st == Style.NIGE) nige++;
                int stat = (int) Math.max(100, Math.min(1100, level * (1 + spread * (rng.nextDouble() * 2 - 1))));
                es.add(BalanceHarness.horse(i, st, stat));
            }
            RaceSpec spec = new RaceSpec();
            spec.course = courses.get(rng.nextInt(courses.size())); spec.distance = D; spec.seed = 31L * r + seed;
            RaceResult res = RaceSimulator.run(spec, es, lib);
            int b = nige <= 1 ? 0 : nige <= 4 ? 1 : 2;
            cnt[b]++;
            for (int i = 0; i < n; i++) {
                int s = es.get(i).style.ordinal(); heads[b][s]++;
                if (res.rank[i] == 1) wins[b][s]++;
            }
        }
        System.out.printf("pace RPS (%d races, %d頭, ability spread mixed). 1頭あたり勝率(期待 %.1f%%)%n", races, n, 100.0 / n);
        for (int b = 0; b < 3; b++) {
            System.out.printf("  %-20s レース数%5.0f ", binName[b], cnt[b]);
            for (int s = 0; s < 4; s++) System.out.printf(" %s %5.2f%%(n=%.0f)", Style.values()[s].label, heads[b][s] == 0 ? 0 : 100 * wins[b][s] / heads[b][s], heads[b][s]);
            System.out.println();
        }
    }
}
