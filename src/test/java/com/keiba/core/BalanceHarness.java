package com.keiba.core;

import com.keiba.core.Enums.*;
import java.util.*;

/** 脚質・枠・プレイヤー優遇のバランスを大量シミュレーションで測る。 */
public class BalanceHarness {

    static CourseLayout course(Surface s) {
        CourseLayout c = new CourseLayout();
        c.name = "test"; c.surface = s; c.circumference = 2083; c.homeStraight = 526; c.overrun = 300; c.backStraight = 480; c.width = 30;
        return c.build();
    }

    static Entrant horse(int i, Style st, int stat) {
        Entrant e = new Entrant();
        e.id = "h" + i; e.name = "H" + i; e.number = i + 1; e.gate = i / 2 + 1;
        e.stats = new Stats(stat, stat, stat, stat, stat);
        e.apt = Aptitudes.all(Apt.A);
        e.style = st;
        return e;
    }

    public static void main(String[] args) {
        int races = args.length > 0 ? Integer.parseInt(args[0]) : 400;
        int FIELD = args.length > 1 ? Integer.parseInt(args[1]) : 18;
        int[] dists = {1200, 1600, 2000, 2400, 3200};
        int stat = 700;
        SkillLibrary lib = SkillLibrary.withDefaults();
        long t0 = System.currentTimeMillis();
        for (int D : dists) {
            double[] wins = new double[4]; double[] n = new double[4]; double[] place3 = new double[4];
            double[] gateWins = new double[18]; double[] gateN = new double[18]; double[] rk = new double[4];
            Rng rng = new Rng(12345 + D);
            for (int r = 0; r < races; r++) {
                int field = FIELD;
                List<Entrant> es = new ArrayList<>();
                for (int i = 0; i < field; i++) es.add(horse(i, Style.values()[rng.nextInt(4)], stat));
                // 馬番をシャッフル
                Collections.shuffle(es, new Random(rng.nextLong()));
                for (int i = 0; i < field; i++) { es.get(i).number = i + 1; }
                RaceSpec spec = new RaceSpec();
                spec.course = course(Surface.TURF); spec.distance = D; spec.seed = 1000 + r * 31L + D;
                RaceResult res = RaceSimulator.run(spec, es, lib);
                for (int i = 0; i < field; i++) {
                    int st = es.get(i).style.ordinal(); n[st]++;
                    rk[st] += res.rank[i] / (double) field; if (res.rank[i] == 1) wins[st]++;
                    if (res.rank[i] <= 3) place3[st]++;
                    gateN[es.get(i).number - 1]++;
                    if (res.rank[i] == 1) gateWins[es.get(i).number - 1]++;
                }
            }
            System.out.printf("== %dm (%d races, 18頭, 全馬同能力%d)%n", D, races, stat);
            for (int s = 0; s < 4; s++)
                System.out.printf("  %-4s 頭数%6.0f  勝率 %5.2f%% (期待%.2f%%)  複勝率 %5.2f%% (期待%.1f%%) 平均着順率 %.3f%n", Style.values()[s].label, n[s], 100 * wins[s] / n[s], 100.0 / FIELD, 100 * place3[s] / n[s], 300.0 / FIELD, rk[s] / n[s]);
            StringBuilder sb = new StringBuilder("  馬番別勝率: ");
            for (int g = 0; g + 2 < FIELD; g += 3) {
                double w = 0, c = 0; for (int k = g; k < g + 3; k++) { w += gateWins[k]; c += gateN[k]; }
                sb.append(String.format("%d-%d:%.1f%% ", g + 1, g + 3, 100 * w / c));
            }
            System.out.println(sb);
        }
        System.out.println("elapsed ms: " + (System.currentTimeMillis() - t0));
    }
}
