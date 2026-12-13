package com.keiba.core;

import com.keiba.core.Enums.*;
import java.util.*;

/** プレイヤー馬の優遇: 同能力700・16頭・脚質ランダム・うち1頭だけプレイヤー。期待勝率(1/16)に対する倍率。 args: races */
public class PlayerEdge {
    public static void main(String[] a) {
        int races = Integer.parseInt(a[0]);
        SkillLibrary lib = SkillLibrary.withDefaults();
        for (int D : new int[]{1200, 1600, 2000, 2400}) {
            Rng rng = new Rng(5 + D); double w = 0;
            for (int r = 0; r < races; r++) {
                List<Entrant> es = new ArrayList<>();
                for (int i = 0; i < 16; i++) es.add(BalanceHarness.horse(i, Style.values()[rng.nextInt(4)], 700));
                int p = rng.nextInt(16); es.get(p).player = true;
                RaceSpec spec = new RaceSpec();
                spec.course = BalanceHarness.course(Surface.TURF); spec.distance = D; spec.seed = 17L * r + D;
                RaceResult res = RaceSimulator.run(spec, es, lib);
                if (res.rank[p] == 1) w++;
            }
            System.out.printf("%dm: 勝率 %.2f%% → 倍率 %.2f%n", D, 100 * w / races, (w / races) * 16);
        }
    }
}
