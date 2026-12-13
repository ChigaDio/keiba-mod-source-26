package com.keiba.core;

import com.keiba.core.Enums.*;
import java.util.*;

/** 単走(他馬なし)での脚質別タイム。物理モデル単体のバランスを見る。 */
public class SoloHarness {
    public static void main(String[] a) {
        SkillLibrary lib = SkillLibrary.withDefaults();
        int[] dists = {1200, 1600, 2000, 2400, 3200};
        int[] stats = {400, 700, 1000};
        for (int stat : stats) {
            System.out.println("== 能力 " + stat);
            for (int D : dists) {
                StringBuilder sb = new StringBuilder(String.format("%dm: ", D));
                for (Style st : Style.values()) {
                    double tot = 0; int N = 60;
                    for (int k = 0; k < N; k++) {
                        Entrant e = BalanceHarness.horse(0, st, stat);
                        e.number = 1;
                        RaceSpec sp = new RaceSpec();
                        sp.course = BalanceHarness.course(Surface.TURF); sp.distance = D; sp.seed = 99 + k;
                        RaceResult r = RaceSimulator.run(sp, Arrays.asList(e), lib);
                        tot += r.finishTime[0];
                    }
                    sb.append(String.format("%s %.2fs  ", st.label, tot / N));
                }
                System.out.println(sb);
            }
        }
    }
}
