package com.keiba.core;

import com.keiba.core.Enums.Sex;

public class StarterHorseTests {
    public static void main(String[] a) {
        SkillLibrary lib = SkillLibrary.withDefaults();
        Horse x = StarterHorses.foal(1, Sex.FILLY, 0, "t1", lib), y = StarterHorses.foal(1, Sex.FILLY, 0, "t1", lib);
        boolean ok = x.toJson().equals(y.toJson()) && x.sex == Sex.FILLY && x.id.equals("t1") && !x.name.isEmpty();
        double avg = 0; int n = 200;
        for (int i = 0; i < n; i++) { Horse h = StarterHorses.foal(i, Sex.COLT, 0, "x" + i, lib); avg += h.potential.total() / 5.0; ok &= h.potential.total() / 5.0 > 250; }
        avg /= n;
        ok &= avg > 380 && avg < 560;
        System.out.println("starter avg potential " + Math.round(avg) + " -> " + (ok ? "OK" : "FAIL"));
        System.exit(ok ? 0 : 1);
    }
}
