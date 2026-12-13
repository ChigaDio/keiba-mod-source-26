package com.keiba.core;

import com.keiba.core.Enums.*;
import java.util.*;

/** 才能8割・訓練2割、血統の効き、スキルポイント、荒れやすさ、管理画面の設定の検証。 */
public class LevelDesignTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static Horse foal(long seed, long birth, SkillLibrary lib) {
        Horse h = StarterHorses.foal(seed, Sex.COLT, birth, "t" + seed, lib);
        h.growth = Growth.NORMAL;
        return h;
    }

    static Horse parent(int pot, Sex sex, long seed) {
        Rng r = new Rng(seed);
        Horse h = new Horse(); h.id = "p" + seed; h.name = "P" + seed; h.sex = sex; h.lineage = "L" + seed % 5; h.retired = true;
        for (int i = 0; i < 5; i++) { h.potential.set(i, (int) Math.round(pot + r.gaussian() * 30)); h.stats.set(i, (int) (h.potential.get(i) * 0.9)); }
        h.apt = Aptitudes.all(Apt.B);
        Arrays.fill(h.ped, ""); h.ped[1] = h.id + "|" + h.name;
        return h;
    }

    public static void main(String[] a) {
        TradeSettings.reset();
        SkillLibrary lib = SkillLibrary.withDefaults();
        long Y = Training.CFG.yearMs;

        // ---- 才能8割: 何も訓練しなくても、完成年齢で素質の約8割に届く
        Horse h = foal(1, 0, lib);
        Training.mature(h, Math.round(5 * Y));
        double ratio = h.stats.total() / (double) h.potential.total();
        check(Math.abs(ratio - 0.8) < 0.02, "訓練なしで素質の約80%(" + String.format("%.3f", ratio) + ")");
        // 年齢の途中は段階的
        Horse g = foal(1, 0, lib);
        Training.mature(g, Math.round(2 * Y));
        double r2 = g.stats.total() / (double) g.potential.total();
        check(r2 > 0.25 && r2 < 0.6, "2歳では才能ぶんの途中まで(" + String.format("%.2f", r2) + ")");
        // 2回呼んでも変わらない
        int before = g.stats.total(); Training.mature(g, Math.round(2 * Y)); check(g.stats.total() == before, "mature は繰り返しても同じ");

        // ---- 訓練は残り2割の枠まで。才能ぶんを超えた分だけが訓練の成果
        Horse t = foal(2, 0, lib);
        Rng rng = new Rng(9);
        long now = Math.round(4.0 * Y);
        Training.mature(t, now);
        int natTotal = t.stats.total();
        for (int i = 0; i < 300; i++) {
            now += Training.CFG.cooldownMs + 1;
            t.fatigue = 0; t.mood = 1; t.injuredUntilMs = 0; t.health = 100;
            Training.train(t, Training.Kind.values()[i % 3], 5, null, now, rng);
        }
        Training.mature(t, now);
        double full = t.stats.total() / (double) t.potential.total();
        check(full > 0.85 && full <= 1.0, "訓練しきっても素質を超えない(" + String.format("%.3f", full) + ")");
        check(t.stats.total() > natTotal, "訓練すれば才能ぶんより伸びる");

        // 訓練したあとに歳をとっても、訓練ぶんは消えない
        Horse u = foal(3, 0, lib);
        Rng ru = new Rng(5);
        long tm = Math.round(2.0 * Y);
        Training.mature(u, tm);
        for (int i = 0; i < 20; i++) { tm += Training.CFG.cooldownMs + 1; u.fatigue = 0; u.mood = 1; Training.train(u, Training.Kind.SPEED, 3, null, tm, ru); }
        Training.mature(u, tm);
        int trained = u.stats.get(0) - (int) Math.round(Training.natural(u, 0, u.ageYears(tm, Y)));
        long later = Math.round(4.0 * Y);
        Training.mature(u, later);
        int trained2 = u.stats.get(0) - (int) Math.round(Training.natural(u, 0, u.ageYears(later, Y)));
        check(trained > 0 && Math.abs(trained2 - trained) <= 1, "歳をとっても訓練ぶんは残る(" + trained + "→" + trained2 + ")");

        // ---- 割合を変えられる
        TradeSettings.set("growth.talentShare", 100);
        Horse z = foal(4, 0, lib); Training.mature(z, Math.round(5 * Y));
        check(Math.abs(z.stats.total() / (double) z.potential.total() - 1.0) < 0.02, "才能100%なら訓練なしで素質いっぱい");
        TradeSettings.set("growth.talentShare", 50);
        Horse z2 = foal(4, 0, lib); Training.mature(z2, Math.round(5 * Y));
        check(Math.abs(z2.stats.total() / (double) z2.potential.total() - 0.5) < 0.02, "才能50%なら素質の半分");
        TradeSettings.reset();

        // ---- 古いデータ(nat なし)は能力を減らさない
        Horse old = foal(5, 0, lib);
        for (int i = 0; i < 5; i++) old.stats.set(i, old.potential.get(i));
        old.nat = null;
        Training.mature(old, Math.round(5 * Y));
        check(old.stats.total() == old.potential.total(), "古い馬の能力は下がらない");

        // ---- 血統: 親の素質が高いほど仔の素質が高い
        double[] avg = new double[3]; int[] pots = {400, 540, 800};
        for (int k = 0; k < 3; k++) {
            double s = 0; int n = 150;
            for (int i = 0; i < n; i++) s += Genetics.breed(parent(pots[k], Sex.COLT, i * 2 + 1), parent(pots[k], Sex.FILLY, i * 2 + 2), i * 31 + 5, 0, "f" + i, lib).potential.total() / 5.0;
            avg[k] = s / n;
        }
        check(avg[0] < avg[1] && avg[1] < avg[2], "親の素質に応じて仔の素質が上がる(" + Math.round(avg[0]) + "/" + Math.round(avg[1]) + "/" + Math.round(avg[2]) + ")");
        check(avg[2] - avg[0] > 200, "血統の差は大きく出る(差 " + Math.round(avg[2] - avg[0]) + ")");

        // ---- スキルポイント: レース結果でもらえ、量は設定できる
        RaceDef def = new RaceDef(); def.id = "x"; def.grade = Grade.MAIDEN; def.prize = 1000; def.winSkillPoints = 30;
        Horse s1 = foal(6, 0, lib), s2 = foal(7, 0, lib);
        Lifecycle.RaceOutcome o1 = Lifecycle.applyResult(s1, def, 1, 10, new Rng(1));
        Lifecycle.RaceOutcome o2 = Lifecycle.applyResult(s2, def, 10, 10, new Rng(1));
        check(o1.skillPoints > o2.skillPoints && o2.skillPoints == TradeSettings.i("sp.perRace"), "勝つほどスキルポイントが多い(" + o1.skillPoints + " > " + o2.skillPoints + ")");
        check(s1.skillPoints == o1.skillPoints, "馬にスキルポイントが入る");
        TradeSettings.set("sp.perRace", 50);
        Horse s3 = foal(8, 0, lib);
        check(Lifecycle.applyResult(s3, def, 10, 10, new Rng(1)).skillPoints == 50, "レースのスキルポイントは設定で変えられる");
        TradeSettings.reset();

        // ---- 管理画面の値が訓練設定へ反映される(明示した値だけ)
        double scale0 = Training.CFG.scale; long cd0 = Training.CFG.cooldownMs;
        Training.applySettings();
        check(Training.CFG.scale == scale0 && Training.CFG.cooldownMs == cd0, "未設定なら既存の設定のまま");
        TradeSettings.set("train.gainScale", 3.0); TradeSettings.set("train.cooldownMin", 10);
        Training.applySettings();
        check(Training.CFG.scale == 3.0 && Training.CFG.cooldownMs == 600_000L, "管理画面の訓練設定が反映される");
        Training.CFG.scale = scale0; Training.CFG.cooldownMs = cd0;
        TradeSettings.reset();

        // ---- 荒れやすさ: 値を上げるほど1番人気が勝たない
        double fav0 = favWinRate(lib, 0.0), fav5 = favWinRate(lib, 5.0), fav12 = favWinRate(lib, 12.0);
        check(fav0 > fav5 && fav5 > fav12, "荒れやすさを上げると本命が勝ちにくい(" + String.format("%.2f > %.2f > %.2f", fav0, fav5, fav12) + ")");
        TradeSettings.reset();

        // ---- COM馬の強さ倍率
        double lv1 = avgComStat(lib, 1.0, 1.0, Grade.MAIDEN), lv2 = avgComStat(lib, 0.5, 1.0, Grade.MAIDEN), lv3 = avgComStat(lib, 1.0, 0.5, Grade.MAIDEN), lv4 = avgComStat(lib, 1.0, 0.5, Grade.G1);
        check(lv2 < lv1 * 0.6 && lv3 < lv1 * 0.6, "COM馬の強さ倍率が効く(" + Math.round(lv1) + "→" + Math.round(lv2) + "/" + Math.round(lv3) + ")");
        double g1 = avgComStat(lib, 1.0, 1.0, Grade.G1);
        check(lv4 > g1 * 0.9, "初心者向けの倍率はG1に影響しない");
        TradeSettings.reset();

        // ---- 幼駒の強制デビュー
        long now0 = 10 * Y;
        Horse fo = foal(11, now0 - Math.round(0.5 * Y), lib);
        check(Lifecycle.debutBlock(fo, now0, Y) == null, "幼駒はデビューできる");
        double natBefore = fo.stats.total();
        check(Lifecycle.debut(fo, now0, Y) == null, "デビューできた");
        check(Math.abs(fo.ageYears(now0, Y) - 2.0) < 0.01 && fo.stage(now0, Y) == LifeStage.RACING, "2歳の競走馬になる");
        check(fo.stats.total() > natBefore, "2歳ぶんの才能が反映される");
        check(Lifecycle.debutBlock(fo, now0, Y) != null, "2歳になったら再度はできない");
        Horse fo2 = foal(12, now0 - Math.round(0.5 * Y), lib); fo2.saleRef = "club:x";
        check(Lifecycle.debutBlock(fo2, now0, Y) != null, "売りに出し中・募集中はできない");
        Horse fo3 = foal(13, now0 - Math.round(0.5 * Y), lib); fo3.retired = true;
        check(Lifecycle.debutBlock(fo3, now0, Y) != null, "引退馬はできない");

        // ---- G1・G2は荒れやすい(倍率)。準備時の値がレースに保存される
        RaceDef dg1 = new RaceDef(); dg1.grade = Grade.G1; RaceDef dm = new RaceDef(); dm.grade = Grade.MAIDEN;
        check(RaceFactory.chaosFor(dg1) > RaceFactory.chaosFor(dm), "G1は未勝利より荒れやすい設定");
        TradeSettings.set("race.chaos", 3); TradeSettings.set("race.chaosG1", 2);
        check(Math.abs(RaceFactory.chaosFor(dg1) - 6) < 1e-9 && Math.abs(RaceFactory.chaosFor(dm) - 3) < 1e-9, "荒れやすさの倍率が掛かる");
        RaceSpec rs = new RaceSpec(); rs.chaos = 7; TradeSettings.set("race.chaos", 1);
        check(rs.chaos() == 7, "レースに保存した値が優先される(あとから設定を変えても結果が変わらない)");
        TradeSettings.reset();

        // ---- 入門の幼駒の初期年齢の設定
        check(TradeSettings.get("starter.foalAgeYears") == 1.0, "標準は1歳の幼駒(営業時間が7時間でも、翌日にはデビューできる)");
        TradeSettings.set("starter.foalAgeYears", 1.0); check(TradeSettings.get("starter.foalAgeYears") == 1.0, "初期年齢を変えられる"); TradeSettings.reset();

        // ---- 出馬表の見立て(過去成績から、今日の条件での成績と近走の調子)
        RaceDef today = new RaceDef(); today.surface = Surface.TURF; today.distance = 1600;
        List<Object> past = new ArrayList<>();
        past.add(Json.map("rank", 1, "field", 10, "surface", "芝", "distance", 1600, "last3f", 34.5));
        past.add(Json.map("rank", 2, "field", 10, "surface", "芝", "distance", 1800, "last3f", 34.9));
        past.add(Json.map("rank", 8, "field", 10, "surface", "ダート", "distance", 1200, "last3f", 0.0));
        past.add(Json.map("rank", 9, "field", 10, "surface", "ダート", "distance", 1200, "last3f", 0.0));
        past.add(Json.map("rank", 9, "field", 12, "surface", "ダート", "distance", 1400, "last3f", 0.0));
        Map<String, Object> pf = com.keiba.web.RaceInfo.profile(past, today);
        check(Json.i(pf, "condRuns", 0) == 2 && Json.i(pf, "condWins", 0) == 1 && Json.i(pf, "condTop3", 0) == 2, "同じ馬場・距離±200mの成績を数える");
        check("上昇".equals(Json.str(pf, "trend", "")), "近走が良くなっていれば「上昇」");
        check(Math.abs(Json.d(pf, "best3f", 0) - 34.5) < 1e-9, "上がり最速");
        check(Json.str(pf, "note", "").contains("芝1600m前後"), "見立ての文章に条件が入る");
        check(Json.str(com.keiba.web.RaceInfo.profile(new ArrayList<>(), today), "note", "").contains("まだ走っていません"), "未出走は情報なし");

        // ---- 出走できるレースの穴
        TradeSettings.reset();
        List<RaceDef> allRaces = new ArrayList<>(DefaultRaces.all()); allRaces.addAll(DefaultRaces.autoRaces());
        List<String> probs = RaceCoverage.problems(allRaces, Y, 3);
        check(probs.isEmpty(), "初期のレース一覧に「出られるレースが3件未満」の馬はいない" + (probs.isEmpty() ? "" : " " + probs));
        int noManual = 0;
        for (RaceCoverage.Row r : RaceCoverage.analyze(allRaces, Y)) if (r.age <= 5 && r.manual == 0) noManual++;
        check(noManual == 0, "2〜5歳のどの馬にも通常レース(競馬場開催)がある(穴 " + noManual + ")");
        List<RaceDef> only = new ArrayList<>(); for (RaceDef r : DefaultRaces.all()) if (r.venueType != RaceDef.VenueType.OVERSEAS && !((r.ageRule == Enums.AgeRule.TWO_ONLY || r.ageRule == Enums.AgeRule.ANY) && r.minWins <= 0 && r.requiredTitles.isEmpty() && r.requiredWins.isEmpty())) only.add(r);
        check(RaceCoverage.analyze(only, Y).stream().anyMatch(r -> r.age == 2 && r.wins == 0 && r.manual == 0), "穴検出: 2歳(または年齢不問)の勝ち星なしで出られるレースを全部抜くと2歳の負け馬に通常レースが無くなる");
        // 標準の開催順(競馬場2か所・3つ先まで受付)で、どの年齢・勝ち数の馬も「いま出られるレース」が半分以上の確率である
        {
            List<RaceDef> alld = new ArrayList<>(DefaultRaces.all());
            Map<String, RaceDef> byId = new HashMap<>(); for (RaceDef r : alld) byId.put(r.id, r);
            long nowC = 1_000_000_000_000L; double worst = 1; String worstAt = "";
            for (int age = 2; age <= 7; age++) for (int w = 0; w <= 3; w++) {
                if (age == 2 && w > 1) continue;
                Horse hh = new Horse(); hh.id = "cv"; hh.sex = Sex.COLT; hh.birthMs = nowC - Math.round((age + 0.5) * Y); hh.wins = w; hh.runs = 3; hh.earnings = w * 3000L;
                double miss = 1;
                for (RaceDef d : DefaultRaces.autoRaces()) if (Eligibility.check(hh, d, nowC, Y) == null) miss = 0;   // 自動レースは、いつでも登録できる
                for (RaceDef.VenueType vt : new RaceDef.VenueType[]{RaceDef.VenueType.LOCAL, RaceDef.VenueType.CENTRAL}) {
                    List<String> rr = DefaultRaces.defaultRotation(vt, alld); int hit = 0;
                    for (int c = 0; c < rr.size(); c++) { boolean ok = false; for (int k = 0; k < 3; k++) { RaceDef d = byId.get(rr.get((c + k) % rr.size())); if (d != null && Eligibility.check(hh, d, nowC, Y) == null) ok = true; } if (ok) hit++; }
                    miss *= 1 - hit / (double) rr.size();
                }
                if (1 - miss < worst) { worst = 1 - miss; worstAt = age + "歳" + w + "勝"; }
            }
            check(worst >= 0.4, "標準の決まり(中央=G1・地方=G2/G3/ローカル・自動=新馬/未勝利/マイナーローカル)で、どの年齢・勝ち数でも出られるレースがある確率が40%以上(最低 " + Math.round(worst * 100) + "% = " + worstAt + ")");
        }
        List<String> rot = DefaultRaces.defaultRotation(RaceDef.VenueType.LOCAL, DefaultRaces.all());
        Map<String, Grade> gradeOf = new HashMap<>(); for (RaceDef r : DefaultRaces.all()) gradeOf.put(r.id, r.grade);
        check(rot.stream().noneMatch(id -> gradeOf.get(id) == Grade.MAIDEN || gradeOf.get(id) == Grade.MINOR_LOCAL || gradeOf.get(id) == Grade.COND || gradeOf.get(id) == Grade.OPEN), "競馬場の開催順に新馬・未勝利・マイナーローカル・条件戦・オープンは入らない(自動レースが受け持つ)");
        check(DefaultRaces.autoRaces().stream().filter(r -> r.grade == Grade.MAIDEN).count() >= 5 && DefaultRaces.autoRaces().stream().filter(r -> r.grade == Grade.MINOR_LOCAL).count() >= 4, "自動レースに新馬・未勝利・マイナーローカルが十分ある");

        // ---- 血統: 頭打ちにならない・最低〜最高からのランダム・運
        TradeSettings.reset();
        double[] q = new double[2000]; double[] ql = new double[2000];
        for (int i = 0; i < 2000; i++) {
            Horse sx = parent(800, Sex.COLT, i * 2 + 1), d1 = parent(800, Sex.FILLY, i * 2 + 2);
            q[i] = Genetics.breed(sx, d1, i * 31 + 5, 0, "f" + i, lib, 0).potential.total() / 5.0;
            ql[i] = Genetics.breed(sx, d1, i * 31 + 5, 0, "g" + i, lib, 1).potential.total() / 5.0;
        }
        Arrays.sort(q); Arrays.sort(ql);
        check(q[0] < 450, "強い馬同士でも、まれに最低馬寄りが生まれる(最低 " + Math.round(q[0]) + ")");
        check(q[1999] > 950, "強い馬同士からは、まれに親以上が生まれる(最高 " + Math.round(q[1999]) + ")");
        int above = 0; for (double x : q) if (x > 830) above++;
        int aboveL = 0; for (double x : ql) if (x > 830) aboveL++;
        check(aboveL > above * 1.3, "運が高いほど親を超える仔が増える(" + above + " → " + aboveL + ")");
        double ma = 0, mb = 0; for (int i = 0; i < 2000; i++) { ma += q[i]; mb += ql[i]; }
        check(mb > ma, "運が高いほど素質の平均が上がる(" + Math.round(ma / 2000) + " → " + Math.round(mb / 2000) + ")");
        TradeSettings.set("gen.wildPct", 0); TradeSettings.set("gen.topPct", 0); TradeSettings.set("gen.topPctLuck", 0);
        double[] n0 = new double[2000]; for (int i = 0; i < 2000; i++) n0[i] = Genetics.breed(parent(800, Sex.COLT, i * 2 + 1), parent(800, Sex.FILLY, i * 2 + 2), i * 31 + 5, 0, "n" + i, lib, 0).potential.total() / 5.0;
        Arrays.sort(n0);
        check(n0[1999] < q[1999] - 20 && n0[0] > q[0] + 20, "ランダム型・大当たりを0%にすると極端な仔が消える(設定が効く)");
        TradeSettings.reset();
        check(Genetics.luck(1, 0) < Genetics.luck(5, 100) && Genetics.luck(5, 100) <= 1 && Genetics.luck(1, 0) >= 0, "運は施設・能力で上がる(0〜1)");
        TradeSettings.set("gen.luckBase", 0.3);
        check(Genetics.luck(1, 0) >= 0.3 - 1e-9, "運の基本値が効く");
        TradeSettings.reset();
        // 世代の短さ・設定化
        check(Breeding.CFG.pregnancyMs <= 2 * 3600_000L && Training.CFG.yearMs <= 8 * 3600_000L, "標準の妊娠は2時間以内・馬の1歳は8時間以内");
        TradeSettings.set("breed.pregnancyHours", 0.5); Breeding.applySettings();
        check(Breeding.CFG.pregnancyMs == 1_800_000L, "妊娠期間を管理画面の設定で変えられる");
        TradeSettings.reset(); Breeding.CFG.pregnancyMs = 2L * 3600_000L;
        TradeSettings.set("ranch.upgrade2", 123); TradeSettings.set("ranch.cap1", 55); TradeSettings.set("ranch.renameFee", 77);
        check(Farm.costTo(2) == 123 && Math.abs(Farm.capAt(1) - 0.55) < 1e-9 && Ranch.renameFee() == 77, "施設強化費・訓練の上限・改名料が設定で変わる");
        TradeSettings.reset();

        // ---- 視聴者の定期収入の上限残高
        System.out.println("passed " + pass + ", failed " + fail);
        if (fail > 0) System.exit(1);
    }

    static double avgComStat(SkillLibrary lib, double all, double low, Grade grade) {
        TradeSettings.set("race.comScale", all); TradeSettings.set("race.comScaleLow", low);
        RaceDef d = new RaceDef(); d.grade = grade; d.distance = 1600; d.surface = Surface.TURF;
        Rng r = new Rng(3); double s = 0; int n = 200;
        for (int i = 0; i < n; i++) s += ComHorses.generate(d, Surface.TURF, 1600, r, lib, new HashSet<>()).stats.total() / 5.0;
        return s / n;
    }

    static double favWinRate(SkillLibrary lib, double chaos) {
        TradeSettings.set("race.chaos", chaos);
        RaceSpec spec = new RaceSpec();
        spec.course = BalanceHarness.course(Surface.TURF); spec.distance = 1600; spec.ground = Ground.GOOD; spec.weather = Weather.SUNNY;
        Style[] ss = Style.values();
        List<Entrant> f = new ArrayList<>();
        for (int i = 0; i < 10; i++) f.add(BalanceHarness.horse(i, ss[i % 4], 500 + i * 12));
        spec.seed = 1;
        Forecast fc = Forecast.run(spec, f, lib, 150, 0x5EED);
        int fav = 0; for (int i = 1; i < f.size(); i++) if (fc.winProb[i] > fc.winProb[fav]) fav = i;
        int wins = 0, n = 150;
        for (int k = 0; k < n; k++) { spec.seed = 1000 + k; if (RaceSimulator.run(spec, f, lib).horseAtRank(1) == fav) wins++; }
        return wins / (double) n;
    }
}
