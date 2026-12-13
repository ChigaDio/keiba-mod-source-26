package com.keiba.core;

import java.util.*;

/** 騎手の名前は付けない: 出走馬の騎手名は空・乱数の並びは昔のまま・管理画面で決めたダミー馬の名前だけ残る。 */
public class JockeyFreeTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] args) throws Exception {
        // 名前は空、乱数は名前を作っていたときと同じだけ進む
        Rng a = new Rng(5), b = new Rng(5);
        for (int i = 0; i < 50; i++) {
            check(ComHorses.noJockeyName(a).isEmpty(), "名前は空");
            ComHorses.jockeyName(b);
            if (a.nextLong() != b.nextLong()) { check(false, "乱数の並びが変わった"); break; }
        }
        check(true, "乱数の並び");
        // COM馬の出走馬に名前は付かない(能力の騎手値は残る)
        Entrant e = ComHorses.build(60, false, 0.1, Enums.Surface.TURF, 2000, new Rng(9), new SkillLibrary(), new HashSet<>());
        check(e.jockeyName.isEmpty() && e.jockey > 0, "COM馬: 騎手名は空・騎手の腕は残る");
        // 管理画面でダミー馬に決めた名前は、そのまま出る
        DummyHorse d = new DummyHorse(); d.id = "d1"; d.name = "ダミー"; d.jockeyName = "設定した騎手";
        Entrant de = d.toEntrant(1.0, new Rng(1), 50);
        check("設定した騎手".equals(de.jockeyName), "管理画面で決めた名前は残る");
        DummyHorse d2 = new DummyHorse(); d2.id = "d2"; d2.name = "ダミー2";
        check(d2.toEntrant(1.0, new Rng(1), 50).jockeyName.isEmpty(), "決めていなければ空");
        // 記事の型に騎手の差し込み・語がない
        boolean none = true;
        for (String[] pool : ArticleTemplates.all()) for (String t : pool) if (t.matches("(?s).*(騎手|鞍上|手綱|騎乗|を背に|\\{(fav|dark|win)J\\}).*")) { none = false; System.out.println("  " + t); }
        check(none, "記事の型に騎手の語がない");
        System.out.println("JockeyFreeTests: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
