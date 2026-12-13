package com.keiba.core;

import com.keiba.core.Enums.*;
import java.util.*;

/** ペース補正の向きを確かめる(同じ顔ぶれ・シードで paceScale 0 と設定値を比較)。 args: hp0..3 late0..3 [races] */
public class PaceProbe {
    static double[][] run(int mode, int races, boolean on, SkillLibrary lib) {
        double[][] w = new double[1][4];
        RaceSimulator.TUNING.paceScale = on ? 1 : 0;
        for (int s = 0; s < races; s++) {
            int n = 12;
            List<Entrant> field = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Style st = mode == 0 ? Style.values()[1 + i % 3] : (i < 6 ? Style.NIGE : Style.values()[1 + i % 3]);
                field.add(BalanceHarness.horse(i, st, 650));
            }
            RaceSpec spec = new RaceSpec();
            spec.course = BalanceHarness.course(Surface.TURF); spec.distance = 2000; spec.seed = 7000 + s * 13L;
            RaceResult res = RaceSimulator.run(spec, field, lib);
            for (int i = 0; i < n; i++) if (res.rank[i] == 1) w[0][field.get(i).style.ordinal()]++;
        }
        return w;
    }

    public static void main(String[] a) {
        SkillLibrary lib = SkillLibrary.withDefaults();
        RaceSimulator.Tuning t = RaceSimulator.TUNING;
        for (int i = 0; i < 4; i++) t.paceHp[i] = Double.parseDouble(a[i]);
        for (int i = 0; i < 4; i++) t.paceLate[i] = Double.parseDouble(a[4 + i]);
        int races = a.length > 8 ? Integer.parseInt(a[8]) : 400;
        for (int mode = 0; mode < 2; mode++) {
            double[][] off = run(mode, races, false, lib), on = run(mode, races, true, lib);
            System.out.printf("%s: off 逃%.0f 先%.0f 差%.0f 追%.0f | on 逃%.0f 先%.0f 差%.0f 追%.0f%n", mode == 0 ? "slow(逃0)" : "high(逃6)",
                    off[0][0], off[0][1], off[0][2], off[0][3], on[0][0], on[0][1], on[0][2], on[0][3]);
        }
    }
}
