package com.keiba.core;

import com.keiba.core.Enums.Sex;

import java.util.HashSet;

/** 入門用の幼駒(牧場主端末で買える)。野生の両親から作るので血統表は空で、素質は控えめ。 */
public final class StarterHorses {
    private StarterHorses() {}

    private static Horse wildParent(String tag, Sex sex, Rng rng, int level) {
        Horse h = new Horse();
        h.id = "wild:" + tag; h.name = "野生の" + (sex == Sex.COLT ? "牡馬" : "牝馬"); h.sex = sex; h.wild = true; h.retired = true;
        for (int i = 0; i < 5; i++) {
            int v = (int) Math.round(level + rng.gaussian() * 45);
            h.potential.set(i, v); h.stats.set(i, (int) (v * 0.85));
        }
        // 入門用の血統は適性が素直(芝A・ダートB、距離はB中心、脚質は先行/差しが得意)。初心者でも勝負になるように
        h.apt = Aptitudes.all(Enums.Apt.C);
        h.apt.turf = Enums.Apt.A; h.apt.dirt = Enums.Apt.B;
        Enums.Apt[] d = {Enums.Apt.A, Enums.Apt.B, Enums.Apt.B, Enums.Apt.B};
        h.apt.sprint = d[rng.nextInt(4)]; h.apt.mile = d[rng.nextInt(4)]; h.apt.middle = d[rng.nextInt(4)]; h.apt.longD = Enums.Apt.C;
        h.apt.nige = Enums.Apt.C; h.apt.senko = Enums.Apt.A; h.apt.sashi = Enums.Apt.B; h.apt.oikomi = Enums.Apt.C;
        h.coat = Coat.random(rng);
        java.util.Arrays.fill(h.ped, "");
        h.ped[1] = h.id + "|" + h.name;
        return h;
    }

    /** 幼駒を1頭作る。同じ seed なら同じ馬(IDは呼び出し側で付ける)。 */
    public static Horse foal(long seed, Sex sex, long birthMs, String id, SkillLibrary lib) { return foal(seed, sex, birthMs, id, lib, 470); }

    /** 親の能力(parentLevel)を変えられる版。馬探屋が見つける野生の馬は、品質ごとにここを変える。 */
    public static Horse foal(long seed, Sex sex, long birthMs, String id, SkillLibrary lib, int parentLevel) {
        Rng rng = new Rng(seed);
        Horse sire = wildParent("s" + seed, Sex.COLT, rng, parentLevel);
        Horse dam = wildParent("d" + seed, Sex.FILLY, rng, parentLevel);
        Horse f = Genetics.breed(sire, dam, rng.nextLong(), birthMs, id, lib);
        f.sex = sex;
        f.name = ComHorses.name(rng, new HashSet<>());
        f.sireName = ""; f.damName = ""; f.sireId = ""; f.damId = "";
        f.bloodNote = ""; f.frailty = 0; // 創設馬: 仮の両親由来の血統メモ・体質は持たない
        f.ped = new String[f.ped.length];
        java.util.Arrays.fill(f.ped, "");
        f.ped[1] = f.id + "|" + f.name;
        return f;
    }
}
