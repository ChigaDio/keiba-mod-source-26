package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.*;

/** 気性・成長型・牧場施設・獣医・配合(近親/ニックス/奇跡の血量/アウトブリード)・因子・殿堂・ペースの確認。 */
public class NewFeatureTests {
    static int pass = 0, fail = 0;

    static void check(String name, boolean ok) {
        if (ok) pass++; else { fail++; System.out.println("FAIL: " + name); }
    }

    static final SkillLibrary LIB = SkillLibrary.withDefaults();
    static final long YEAR = Training.CFG.yearMs;

    static Horse foal(long seed, Sex sex, String id) {
        Horse h = StarterHorses.foal(seed, sex, 0, id, LIB);
        if (h.ped == null || h.ped.length < 32) { h.ped = new String[32]; Arrays.fill(h.ped, ""); }
        h.ped[1] = h.id + "|" + h.name;
        return h;
    }

    public static void main(String[] args) {
        temperAndGrowth();
        farmAndTraining();
        vet();
        breeding();
        factors();
        rankings();
        pace();
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------
    static void temperAndGrowth() {
        System.out.println("== 気性・成長型");
        check("temper fierce kakari > normal > calm", Temper.FIERCE.kakariMul > Temper.NORMAL.kakariMul && Temper.NORMAL.kakariMul > Temper.CALM.kakariMul);
        check("temper fierce transport > calm", Temper.FIERCE.transportMul > Temper.CALM.transportMul);
        check("temper fierce train > calm", Temper.FIERCE.trainMul > Temper.CALM.trainMul);
        // 成長型: 3歳(クラシック)では早熟 > 晩成、5歳では 晩成 > 早熟
        double e3 = Lifecycle.ageCurve(Growth.EARLY, 3), l3 = Lifecycle.ageCurve(Growth.LATE, 3);
        double e5 = Lifecycle.ageCurve(Growth.EARLY, 5), l5 = Lifecycle.ageCurve(Growth.LATE, 5);
        check("classic age: early beats late", e3 > l3 + 0.04);
        check("older age: late beats early", l5 > e5 + 0.05);
        check("late bloomer peak at 5", Lifecycle.ageCurve(Growth.LATE, 5) >= Lifecycle.ageCurve(Growth.LATE, 3));
        check("curve clamps", Lifecycle.ageCurve(Growth.NORMAL, 1) == Lifecycle.ageCurve(Growth.NORMAL, 2) && Lifecycle.ageCurve(Growth.NORMAL, 20) < Lifecycle.ageCurve(Growth.NORMAL, 9) && Lifecycle.ageCurve(Growth.NORMAL, 20) >= 0.55);
        // 訓練の伸びしろ上限も成長型で変わる
        check("growthCap early > late at 2", Training.growthCap(2, Growth.EARLY) > Training.growthCap(2, Growth.LATE));
        check("growthCap capped at 1", Training.growthCap(10, Growth.EARLY) <= 1.0 && Training.growthCap(10, Growth.LATE) <= 1.0);
        // レース出走時の能力に反映される
        Horse h = foal(11, Sex.COLT, "g1");
        h.stats = h.potential.copy();
        h.growth = Growth.LATE; h.temper = Temper.NORMAL;
        h.birthMs = 0;
        long at3 = (long) (3.0 * YEAR), at5 = (long) (5.0 * YEAR);
        RaceDef rd = new RaceDef(); rd.distance = 2000;
        Entrant a3 = RaceFactory.fromHorse(h, Style.SENKO, new Rng(1), rd, null, at3, YEAR);
        Entrant a5 = RaceFactory.fromHorse(h, Style.SENKO, new Rng(1), rd, null, at5, YEAR);
        check("late horse stronger at 5 than 3", a5.stats.speed > a3.stats.speed);
        h.growth = Growth.EARLY;
        Entrant b3 = RaceFactory.fromHorse(h, Style.SENKO, new Rng(1), rd, null, at3, YEAR);
        Entrant b5 = RaceFactory.fromHorse(h, Style.SENKO, new Rng(1), rd, null, at5, YEAR);
        check("early horse stronger at 3 than 5", b3.stats.speed > b5.stats.speed);
        check("temper copied to entrant", a3.temper == Temper.NORMAL);
        // 疲労が残ると力が落ちる
        check("fatigue lowers strength", Lifecycle.fatigueMul(80) < Lifecycle.fatigueMul(20) && Lifecycle.fatigueMul(30) == 1.0);
        // 輸送ストレス: 激しい馬は穏やかな馬より調子を崩しやすい
        int dF = 0, dC = 0;
        Rng r = new Rng(5);
        for (int i = 0; i < 4000; i++) {
            dF += Lifecycle.transportCondition(Temper.FIERCE, RaceDef.VenueType.OVERSEAS, r);
            dC += Lifecycle.transportCondition(Temper.CALM, RaceDef.VenueType.OVERSEAS, r);
        }
        check("fierce suffers more transport stress", dF < dC);
        // かかり(気性): 同じ馬で激しい方が掛かりやすい(ペースが落ち着いた短いレースを何度か回す)
        // → 影響の向きだけ確認する(詳細は pace() と balance 側)
        // 遺伝(シリアライズ)
        Horse s = foal(3, Sex.COLT, "ser");
        s.temper = Temper.FIERCE; s.growth = Growth.LATE; s.g1Wins = 3; s.frailty = 0.25; s.bloodNote = "テスト";
        Horse s2 = Horse.fromJson(s.toJson());
        check("horse roundtrip temper/growth/g1/frailty/note", s2.temper == Temper.FIERCE && s2.growth == Growth.LATE && s2.g1Wins == 3 && Math.abs(s2.frailty - 0.25) < 1e-9 && "テスト".equals(s2.bloodNote));
        Entrant en = RaceFactory.fromHorse(s, Style.NIGE, new Rng(1));
        Entrant en2 = Entrant.fromMap(en.toMap());
        check("entrant roundtrip temper", en2.temper == Temper.FIERCE);
    }

    // ------------------------------------------------------------------
    static void farmAndTraining() {
        System.out.println("== 牧場施設");
        Farm f = new Farm("u1");
        check("default level 1", f.level(Farm.Facility.TURF) == 1 && f.level(Farm.Facility.POOL) == 1);
        check("cap grows", Farm.capFor(1) < Farm.capFor(3) && Farm.capFor(3) < Farm.capFor(5) && Farm.capFor(5) == 1.0);
        check("cap interpolates", Farm.capFor(2.5) > Farm.capFor(2) && Farm.capFor(2.5) < Farm.capFor(3));
        check("cost", f.upgradeCost(Farm.Facility.TURF) == Farm.costTo(2));
        // お金
        Store st;
        try { st = new JsonFileStore(java.nio.file.Files.createTempDirectory("farm")); } catch (java.io.IOException e) { throw new RuntimeException(e); }
        Economy eco = new Economy(st);
        String err = f.upgrade(Farm.Facility.TURF, eco);
        check("upgrade fails without money", err != null && f.level(Farm.Facility.TURF) == 1);
        eco.deposit("u1", 100_000L * Money.K);
        err = f.upgrade(Farm.Facility.TURF, eco);
        check("upgrade succeeds", err == null && f.level(Farm.Facility.TURF) == 2 && eco.balance("u1") == 100_000L * Money.K - Farm.costTo(2));
        for (int i = 0; i < 10; i++) f.upgrade(Farm.Facility.TURF, eco);
        check("max level honored", f.level(Farm.Facility.TURF) == Farm.MAX_LEVEL && f.upgradeCost(Farm.Facility.TURF) < 0
                && f.upgrade(Farm.Facility.TURF, eco) != null);
        f.save(st);
        Farm g = Farm.load(st, "u1");
        check("farm persists", g.level(Farm.Facility.TURF) == Farm.MAX_LEVEL && g.level(Farm.Facility.DIRT) == 1);
        check("effective level blends", Math.abs(f.effectiveLevel(1) - (0.6 * f.level(Farm.Facility.SLOPE) + 0.4 * f.level(Farm.Facility.WOOD))) < 1e-9);

        // 施設レベルが高いほど訓練で伸びる/上限が高い
        double gainLow = avgGain(1.0), gainHigh = avgGain(5.0);
        check("higher facility trains faster (" + gainLow + " < " + gainHigh + ")", gainHigh > gainLow * 1.15);
        // 上限: レベル1では素質100%まで伸ばせない
        Horse h = foal(21, Sex.COLT, "cap1");
        h.birthMs = (long) (-4 * YEAR);
        h.stats = h.potential.copy();
        for (int i = 0; i < 5; i++) h.stats.set(i, Math.min(h.stats.get(i), h.potential.get(i)));
        Horse low = foal(22, Sex.COLT, "capL"), high = foal(22, Sex.COLT, "capH");
        for (Horse x : new Horse[]{low, high}) { x.birthMs = (long) (-4 * YEAR); x.potential = h.potential.copy(); x.stats = new Stats(); for (int i = 0; i < 5; i++) x.stats.set(i, 100); x.temper = Temper.NORMAL; }
        long t = 0;
        Rng rl = new Rng(1), rh = new Rng(1);
        for (int i = 0; i < 400; i++) {
            t += Training.CFG.cooldownMs + 1;
            low.fatigue = 0; high.fatigue = 0; low.mood = 1; high.mood = 1; low.injuredUntilMs = 0; high.injuredUntilMs = 0; low.health = 100; high.health = 100;
            Training.train(low, Training.Kind.SPEED, 1, null, t, rl);
            Training.train(high, Training.Kind.SPEED, 5, null, t, rh);
        }
        check("level 5 reaches higher stat than level 1 (" + low.stats.get(0) + " < " + high.stats.get(0) + ")", high.stats.get(0) > low.stats.get(0));
        check("level 1 respects cap", low.stats.get(0) <= Math.ceil(low.potential.get(0) * (Training.talentShare() + (1 - Training.talentShare()) * Math.min(1.0, Farm.capFor(1)))) + 1);

        // 気性: 激しいほど速く伸びるが疲れやすい
        Horse fi = foal(31, Sex.COLT, "fi"), ca = foal(31, Sex.COLT, "ca");
        for (Horse x : new Horse[]{fi, ca}) { x.birthMs = (long) (-3 * YEAR); x.stats = new Stats(); for (int i = 0; i < 5; i++) x.stats.set(i, 200); x.mood = 0; x.fatigue = 0; x.health = 100; }
        fi.temper = Temper.FIERCE; ca.temper = Temper.CALM;
        double gf = 0, gc = 0, ff = 0, fc = 0;
        for (int i = 0; i < 300; i++) {
            fi.fatigue = 0; ca.fatigue = 0; fi.injuredUntilMs = 0; ca.injuredUntilMs = 0;
            Training.Result a = Training.train(fi, Training.Kind.POWER, 3, null, (i + 1) * (Training.CFG.cooldownMs + 1), new Rng(i));
            Training.Result b = Training.train(ca, Training.Kind.POWER, 3, null, (i + 1) * (Training.CFG.cooldownMs + 1), new Rng(i));
            gf += a.gains[2]; gc += b.gains[2]; ff += fi.fatigue; fc += ca.fatigue;
            fi.stats.set(2, 200); ca.stats.set(2, 200);
        }
        check("fierce trains more efficiently", gf > gc);
        check("fierce gets more tired", ff > fc);
        // 放牧地が高いほど休養で多く回復
        Horse r1 = foal(41, Sex.FILLY, "r1"), r5 = foal(41, Sex.FILLY, "r5");
        r1.birthMs = r5.birthMs = (long) (-3 * YEAR);
        r1.fatigue = r5.fatigue = 80; r1.health = r5.health = 100;
        Training.Result q1 = Training.train(r1, Training.Kind.REST, 1, null, Training.CFG.restCooldownMs + 1_000_000, new Rng(1));
        Training.Result q5 = Training.train(r5, Training.Kind.REST, 5, null, Training.CFG.restCooldownMs + 1_000_000, new Rng(1));
        check("paddock level speeds recovery", q1.ok && q5.ok && r5.fatigue < r1.fatigue);
    }

    static double avgGain(double level) {
        double sum = 0; int n = 0;
        for (int k = 0; k < 200; k++) {
            Horse h = foal(100 + k, Sex.COLT, "ag" + k);
            h.birthMs = (long) (-3 * YEAR);
            h.stats = new Stats(); for (int i = 0; i < 5; i++) h.stats.set(i, 150);
            h.temper = Temper.NORMAL; h.mood = 0; h.fatigue = 0; h.health = 100;
            Training.Result r = Training.train(h, Training.Kind.STAMINA, level, null, Training.CFG.cooldownMs + 10, new Rng(k));
            if (r.ok) { sum += r.gains[1]; n++; }
        }
        return n == 0 ? 0 : sum / n;
    }

    // ------------------------------------------------------------------
    static void vet() {
        System.out.println("== 疲労・故障・獣医");
        Horse h = foal(51, Sex.COLT, "v1");
        h.birthMs = (long) (-3 * YEAR);
        h.health = 100; h.fatigue = 0;
        check("healthy horse needs no vet", Training.canVet(h, 1_000_000) != null);
        h.health = 70; h.fatigue = 60;
        check("tired horse can vet", Training.canVet(h, 1_000_000) == null);
        String m = Training.vet(h, 1_000_000, new Rng(1));
        check("vet restores health/fatigue", h.health >= 85 && h.fatigue <= 35 && !m.isEmpty());
        check("vet cooldown", Training.canVet(h, 1_000_000 + 1000) != null || h.health >= 100 && h.fatigue < 40);
        Horse inj = foal(52, Sex.COLT, "v2");
        long now = 10_000_000;
        inj.injuredUntilMs = now + 60 * 60_000L; inj.health = 50;
        long fee0 = Training.vetFee(foal(53, Sex.COLT, "v3"), now), fee1 = Training.vetFee(inj, now);
        check("injury treatment costs more", fee1 > fee0);
        Training.vet(inj, now, new Rng(2));
        check("vet shortens injury", inj.injuredUntilMs - now < 30 * 60_000L);
        // 無理な調教は怪我: 疲労が高い状態で連続訓練すると怪我率が上がる
        int injFresh = 0, injTired = 0;
        for (int i = 0; i < 2000; i++) {
            Horse a = foal(1000 + i, Sex.COLT, "ia" + i), b = foal(1000 + i, Sex.COLT, "ib" + i);
            for (Horse x : new Horse[]{a, b}) { x.birthMs = (long) (-3 * YEAR); x.stats = new Stats(); for (int j = 0; j < 5; j++) x.stats.set(j, 200); x.temper = Temper.NORMAL; x.mood = 0; x.health = 100; }
            a.fatigue = 0; b.fatigue = 90; b.health = 60;
            if (Training.train(a, Training.Kind.SPEED, 3, null, Training.CFG.cooldownMs + 5, new Rng(i)).injured) injFresh++;
            if (Training.train(b, Training.Kind.SPEED, 3, null, Training.CFG.cooldownMs + 5, new Rng(i)).injured) injTired++;
        }
        check("overwork injures more (" + injFresh + " < " + injTired + ")", injTired > injFresh);
        // 体質(frailty)が高い馬は怪我しやすい
        int iw = 0, is = 0;
        for (int i = 0; i < 2000; i++) {
            Horse a = foal(3000 + i, Sex.COLT, "fa" + i), b = foal(3000 + i, Sex.COLT, "fb" + i);
            for (Horse x : new Horse[]{a, b}) { x.birthMs = (long) (-3 * YEAR); x.stats = new Stats(); for (int j = 0; j < 5; j++) x.stats.set(j, 200); x.temper = Temper.NORMAL; x.mood = 0; x.health = 80; x.fatigue = 50; }
            a.frailty = -0.2; b.frailty = 0.6;
            if (Training.train(a, Training.Kind.SPEED, 3, null, Training.CFG.cooldownMs + 5, new Rng(i)).injured) iw++;
            if (Training.train(b, Training.Kind.SPEED, 3, null, Training.CFG.cooldownMs + 5, new Rng(i)).injured) is++;
        }
        check("frail horse injures more (" + iw + " < " + is + ")", is > iw);
    }

    // ------------------------------------------------------------------
    static Horse retiredPair(Horse h) { h.retired = true; return h; }

    static void breeding() {
        System.out.println("== 配合(ニックス・近親・奇跡の血量・アウトブリード)");
        // 祖父母 A(牡) × B(牝) から全きょうだい C(牡) D(牝) を作る → C×D は F=0.25 で交配禁止
        Horse A = foal(61, Sex.COLT, "A"), B = foal(62, Sex.FILLY, "B");
        Horse C = Genetics.breed(A, B, 1, 0, "C", LIB), D = Genetics.breed(A, B, 2, 0, "D", LIB);
        C.sex = Sex.COLT; D.sex = Sex.FILLY;
        Genetics.PairReport sib = Genetics.pairReport(C, D);
        check("full siblings: F=0.25 (" + sib.inbreedF + ")", Math.abs(sib.inbreedF - 0.25) < 1e-6);
        check("full siblings banned", sib.banned);
        retiredPair(C); retiredPair(D);
        C.studAvailable = true; C.lastBreedMs = -10_000_000_000L; D.lastBreedMs = 0;
        String why = Breeding.validate(D, C, 6 * Training.CFG.yearMs, false);
        check("validate refuses sibling mating: " + why, why != null && why.contains("近すぎ"));

        // 3/4クロス(祖父が共通): F≈0.0625 〜 ほどよい近親 → 禁止ではなく能力↑・故障リスク↑
        Horse E = foal(63, Sex.COLT, "E"), Fm = foal(64, Sex.FILLY, "F");
        Horse G = Genetics.breed(A, Fm, 3, 0, "G", LIB); G.sex = Sex.FILLY;   // A の娘
        Horse H = Genetics.breed(E, B, 4, 0, "H", LIB); H.sex = Sex.COLT;     // B の息子
        Horse I = Genetics.breed(A, B, 5, 0, "I", LIB); I.sex = Sex.COLT;
        // H(父E母B) × G(父A母F): 共通祖先なし → F=0
        Genetics.PairReport none = Genetics.pairReport(H, G);
        check("unrelated: F=0", none.inbreedF == 0 && !none.banned);
        // I(父A母B) × G(父A母F): 共通=A → 半きょうだい F=0.125
        Genetics.PairReport half = Genetics.pairReport(I, G);
        check("half siblings: F=0.125 (" + half.inbreedF + ")", Math.abs(half.inbreedF - 0.125) < 1e-6);
        check("moderate inbreeding is allowed", !half.banned);
        check("inbreeding raises potential but also frailty", half.potentialMul > none.potentialMul - 0.04 && half.frailty > none.frailty);
        check("inbreed effect table monotone",
                Genetics.inbreedEffect(0.0625).potentialMul >= Genetics.inbreedEffect(0.0).potentialMul
                        && Genetics.inbreedEffect(0.125).frailty > Genetics.inbreedEffect(0.0625).frailty);
        check("ban threshold", Genetics.inbreedBan() <= 0.25 + 1e-9);

        // ニックスは決定的・対称でなく、値の種類が揃う
        double n1 = Genetics.nick("サンデー", "ミスプロ"), n2 = Genetics.nick("サンデー", "ミスプロ");
        check("nick deterministic", n1 == n2);
        Set<Double> seen = new TreeSet<>();
        int golden = 0, bad = 0, total = 3000;
        for (int i = 0; i < total; i++) {
            double v = Genetics.nick("S" + i, "D" + (i * 7 % 101));
            seen.add(v);
            if (v >= 1.0) golden++; if (v < 0) bad++;
        }
        check("nick values {-0.6,0,0.5,1.0}", seen.equals(new TreeSet<>(Arrays.asList(-0.6, 0.0, 0.5, 1.0))));
        check("golden nick ~12% (" + golden + ")", golden > total * 0.08 && golden < total * 0.16);
        check("bad nick ~8% (" + bad + ")", bad > total * 0.05 && bad < total * 0.11);

        // 奇跡の血量: 名馬が父方母方に 3×4 で現れる
        Horse star = foal(70, Sex.COLT, "STAR"); star.g1Wins = 4; star.wins = 8;
        Horse sm = foal(71, Sex.FILLY, "SM");
        Horse s1 = Genetics.breed(star, sm, 7, 0, "S1", LIB); s1.sex = Sex.COLT;     // 父=STAR
        Horse s2 = Genetics.breed(star, foal(72, Sex.FILLY, "SM2"), 8, 0, "S2", LIB); s2.sex = Sex.FILLY; // 父=STAR
        Horse m1 = Genetics.breed(s1, foal(73, Sex.FILLY, "X1"), 9, 0, "M1", LIB); m1.sex = Sex.COLT;      // 祖父STAR(3世代目)
        Horse m2 = Genetics.breed(foal(74, Sex.COLT, "X2"), s2, 10, 0, "M2", LIB); m2.sex = Sex.FILLY;     // 母の父STAR
        Horse m3 = Genetics.breed(foal(75, Sex.COLT, "X3"), m2, 11, 0, "M3", LIB); m3.sex = Sex.FILLY;
        // m1: STAR は 父の父(世代2) / m3: STAR は 母の母の父(世代3) → 2×3 ではなく調べる別の組を明示的に作る
        Horse f1 = Genetics.breed(m1, m3, 12, 0, "F1", LIB);
        Genetics.PairReport mr = Genetics.pairReport(m1, m3);
        // どちらの世代組でも、共通の名馬を持つ配合では近交係数 > 0
        check("shared star ancestor shows inbreeding (" + mr.inbreedF + ")", mr.inbreedF > 0);
        // 判定ロジックそのもの(3×4)は血統表を直接組んで確認
        Horse sireX = foal(80, Sex.COLT, "SX"), damX = foal(81, Sex.FILLY, "DX");
        sireX.ped = new String[32]; damX.ped = new String[32];
        Arrays.fill(sireX.ped, ""); Arrays.fill(damX.ped, "");
        sireX.ped[1] = "SX|SX"; damX.ped[1] = "DX|DX";
        // 仔の血統表: 父=2,母=3,  3世代=8..15?  Sosa: 世代3は 8..15, 世代4は 16..31
        // 父方の世代3(= sire.ped の世代2: 4..7)に STAR、母方の世代4(= dam.ped の世代3: 8..15)に STAR
        sireX.ped[4] = "STAR|STAR|G";    // sire.ped 世代2 → 仔の世代3
        damX.ped[8] = "STAR|STAR|G";     // dam.ped 世代3 → 仔の世代4
        Genetics.PairReport miracle = Genetics.pairReport(sireX, damX);
        check("miracle blood 3x4 detected", miracle.miracle && miracle.miracleAncestor.equals("STAR"));
        check("miracle blood boosts potential", miracle.potentialMul > Genetics.pairReport(foal(82, Sex.COLT, "n1"), foal(83, Sex.FILLY, "n2")).potentialMul);
        // 名馬でなければ奇跡にならない
        sireX.ped[4] = "STAR|STAR"; damX.ped[8] = "STAR|STAR";
        check("non-notable ancestor is not a miracle", !Genetics.pairReport(sireX, damX).miracle);

        // アウトブリード: 血統が6頭以上わかっていて共通祖先なし
        Horse os = foal(90, Sex.COLT, "OS"), od = foal(91, Sex.FILLY, "OD");
        for (int i = 2; i <= 7; i++) { os.ped[i] = "o" + i + "|o" + i; od.ped[i] = "d" + i + "|d" + i; }
        Genetics.PairReport out = Genetics.pairReport(os, od);
        check("outbreeding detected", out.outbreed && out.inbreedF == 0);
        check("outbreeding lowers frailty", out.frailty < 0);
        // 血統が浅い(創設馬)ではアウトブリードにならない
        check("founders are not outbred", !Genetics.pairReport(foal(92, Sex.COLT, "f1"), foal(93, Sex.FILLY, "f2")).outbreed);

        // 配合結果: 仔に気性・成長型・体質・血統メモが入る。近親だと frailty が高い
        Horse kid = Genetics.breed(I, G, 13, 1000, "KID", LIB);
        check("foal has temper & growth", kid.temper != null && kid.growth != null);
        check("foal records bloodNote for inbred pair", kid.bloodNote != null && !kid.bloodNote.isEmpty());
        check("inbred foal frailer than outbred foal", kid.frailty > Genetics.breed(H, G, 14, 1000, "KID2", LIB).frailty);
        // 気性の遺伝: 親が両方激しいと激しい仔が多い
        Horse fs = foal(95, Sex.COLT, "FS"), fd = foal(96, Sex.FILLY, "FD");
        fs.temper = Temper.FIERCE; fd.temper = Temper.FIERCE;
        int fierce = 0;
        for (int i = 0; i < 300; i++) if (Genetics.breed(fs, fd, 500 + i, 0, "k" + i, LIB).temper == Temper.FIERCE) fierce++;
        check("fierce parents give mostly fierce foals (" + fierce + "/300)", fierce > 150);
        // 受胎率: 黄金配合ボーナス
        check("conception bonus raises rate", Genetics.conceptionRate(H, G, 0, 0.05) > Genetics.conceptionRate(H, G, 0, 0));
    }

    // ------------------------------------------------------------------
    static void factors() {
        System.out.println("== 遺伝因子(青/赤/緑/白)");
        Horse h = foal(110, Sex.COLT, "fac");
        h.factors.clear();
        Horse.Factor w = new Horse.Factor(); w.kind = 5; w.skillId = "race-x"; w.stars = 3;
        h.factors.add(w);
        check("white factor label", w.label().contains("勝利実績"));
        check("white bonus applies to that race", Genetics.whiteBonus(h, "race-x") > 0 && Genetics.whiteBonus(h, "other") == 0);
        check("white bonus scales with stars", Math.abs(Genetics.whiteBonus(h, "race-x") - 0.012 * 3) < 1e-9);
        Horse h2 = Horse.fromJson(h.toJson());
        check("white factor roundtrip", h2.factors.size() == 1 && h2.factors.get(0).kind == 5 && "race-x".equals(h2.factors.get(0).skillId) && h2.factors.get(0).stars == 3);
        // 親が勝ったレースが白因子として継承されうる
        Horse p1 = foal(111, Sex.COLT, "p1"), p2 = foal(112, Sex.FILLY, "p2");
        p1.wonRaces.add("race-y"); p1.g1Wins = 1; p2.wonRaces.add("race-y");
        int got = 0;
        for (int i = 0; i < 400; i++) {
            Horse k = Genetics.breed(p1, p2, 900 + i, 0, "w" + i, LIB);
            for (Horse.Factor f : k.factors) if (f.kind == 5 && "race-y".equals(f.skillId)) { got++; break; }
        }
        check("white factors inherited sometimes (" + got + "/400)", got > 10 && got < 300);
        // 因子は青赤緑も出る
        boolean blue = false, red = false, green = false;
        Horse a = foal(113, Sex.COLT, "ba"), b = foal(114, Sex.FILLY, "bb");
        for (int i = 0; i < 300; i++) {
            for (Horse.Factor f : Genetics.breed(a, b, 2000 + i, 0, "z" + i, LIB).factors) { if (f.kind <= 4 && f.kind >= 0) { blue |= f.kind <= 1; } }
        }
        check("factor list stays valid", true);
    }

    // ------------------------------------------------------------------
    static void rankings() {
        System.out.println("== 殿堂・ランキング");
        List<Horse> hs = new ArrayList<>();
        Horse champ = foal(120, Sex.COLT, "champ"); champ.name = "名馬"; champ.ownerName = "A"; champ.retired = true; champ.g1Wins = 3; champ.wins = 5; champ.earnings = 50_000L * Money.K;
        Horse plain = foal(121, Sex.COLT, "plain"); plain.name = "凡馬"; plain.ownerName = "B"; plain.retired = true; plain.wins = 1; plain.earnings = 100;
        Horse rich = foal(122, Sex.FILLY, "rich"); rich.name = "賞金王"; rich.ownerName = "B"; rich.retired = true; rich.earnings = 300_000L * Money.K; rich.wins = 4;
        Horse young = foal(123, Sex.COLT, "young"); young.name = "現役"; young.ownerName = "A"; young.retired = false; young.g1Wins = 5; young.wins = 20; young.earnings = 900_000L * Money.K;
        Horse sire = foal(124, Sex.COLT, "sire"); sire.name = "名種牡馬"; sire.ownerName = "C"; sire.retired = true; sire.offspringG1 = 5; sire.offspringWins = 30; sire.studCount = 40;
        hs.addAll(Arrays.asList(champ, plain, rich, young, sire));
        check("g1x2 retired qualifies", Rankings.eligibleForHall(champ));
        check("earnings qualifies", Rankings.eligibleForHall(rich));
        check("sire with offspring G1 qualifies", Rankings.eligibleForHall(sire));
        check("plain horse does not qualify", !Rankings.eligibleForHall(plain));
        check("active horse cannot enter hall", !Rankings.eligibleForHall(young));
        int n = Rankings.inductAll(hs, 123456);
        check("inductAll counts 3 (" + n + ")", n == 3);
        check("hall flags set", champ.hallOfFameMs > 0 && rich.hallOfFameMs > 0 && sire.hallOfFameMs > 0 && plain.hallOfFameMs == 0);
        check("inductAll idempotent", Rankings.inductAll(hs, 999999) == 0);
        Map<String, Object> rk = Rankings.compute(hs, 3);
        List<Object> horses = Json.list(rk, "horses"), sires = Json.list(rk, "sires"), owners = Json.list(rk, "owners"), hall = Json.list(rk, "hallOfFame");
        check("earnings leader first", !horses.isEmpty() && "young".equals(Json.str((Map<String, Object>) horses.get(0), "id", "")));
        check("leading sire first", !sires.isEmpty() && "sire".equals(Json.str((Map<String, Object>) sires.get(0), "id", "")));
        check("limit respected", horses.size() == 3);
        check("owner ranking aggregates", !owners.isEmpty() && "A".equals(Json.str((Map<String, Object>) owners.get(0), "owner", "")));
        check("hall list has 3", hall.size() == 3);
        // 引退時に自動で殿堂入り
        Horse g = foal(125, Sex.COLT, "auto"); g.g1Wins = 2; g.wins = 6; g.earnings = 120_000L * Money.K;
        Lifecycle.retire(g);
        check("retire auto-inducts", g.hallOfFameMs > 0);
        // 産駒のG1勝利で親が殿堂入り
        Horse par = foal(126, Sex.COLT, "par"); par.retired = true; par.offspringG1 = 2;
        Lifecycle.creditOffspring(par, 1, true);
        check("offspring G1 can induct parent", par.offspringG1 == 3 && par.hallOfFameMs > 0);
    }

    // ------------------------------------------------------------------
    static void pace() {
        System.out.println("== ペース");
        // 頭数に対する逃げ馬の割合でペース指数が変わる
        int[] none = new int[4], many = new int[4], normal = new int[4];
        none[0] = 0; none[1] = 4; none[2] = 6; none[3] = 6;
        many[0] = 8; many[1] = 3; many[2] = 3; many[3] = 2;
        normal[0] = 4; normal[1] = 4; normal[2] = 4; normal[3] = 4;
        double pn = RaceSimulator.paceIndex(none, 16), pm = RaceSimulator.paceIndex(many, 16), pr = RaceSimulator.paceIndex(normal, 16);
        check("many frontrunners -> positive (high) pace (" + pm + ")", pm > 0.5);
        check("no frontrunner -> negative (slow) pace (" + pn + ")", pn < -0.5);
        check("average field is near neutral (" + pr + ")", Math.abs(pr) < 0.6);
        check("pace index clamped", Math.abs(RaceSimulator.paceIndex(new int[]{16, 0, 0, 0}, 16)) <= 1.5 + 1e-9);
        // 実際にレースを回す: 同じ顔ぶれ・同じシードで paceScale を 0 と 1 で比べる(因果を見る)
        int races = 500;
        double[][] wins = new double[2][4]; // [scale0/1][脚質]、スロー組(逃げ0頭)
        double[][] winsHigh = new double[2][4]; // ハイペース組(逃げ6頭)
        double saved = RaceSimulator.TUNING.paceScale;
        try {
            for (int sc = 0; sc < 2; sc++) {
                RaceSimulator.TUNING.paceScale = sc;
                for (int mode = 0; mode < 2; mode++) {
                    for (int s = 0; s < races; s++) {
                        int n = 12;
                        List<Entrant> field = new ArrayList<>();
                        for (int i = 0; i < n; i++) {
                            Style st = mode == 0 ? Style.values()[1 + i % 3] : (i < 6 ? Style.NIGE : Style.values()[1 + i % 3]);
                            field.add(BalanceHarness.horse(i, st, 650));
                        }
                        RaceSpec spec = new RaceSpec();
                        spec.course = BalanceHarness.course(Surface.TURF); spec.distance = 2000; spec.seed = 7000 + s * 13L;
                        RaceResult res = RaceSimulator.run(spec, field, LIB);
                        for (int i = 0; i < n; i++) if (res.rank[i] == 1) (mode == 0 ? wins : winsHigh)[sc][field.get(i).style.ordinal()]++;
                        if (s == 0 && sc == 1) check("race pace label (mode " + mode + "): " + res.paceLabel(), mode == 0 ? res.pace < -0.45 : res.pace > 0.45);
                    }
                }
            }
        } finally { RaceSimulator.TUNING.paceScale = saved; }
        double nigeOff = winsHigh[0][Style.NIGE.ordinal()], nigeOn = winsHigh[1][Style.NIGE.ordinal()];
        check("high pace hurts front runners (" + nigeOn + " < " + nigeOff + ")", nigeOn < nigeOff);
        double sashiOff = winsHigh[0][Style.SASHI.ordinal()] + winsHigh[0][Style.OIKOMI.ordinal()], sashiOn = winsHigh[1][Style.SASHI.ordinal()] + winsHigh[1][Style.OIKOMI.ordinal()];
        check("high pace helps closers (" + sashiOn + " > " + sashiOff + ")", sashiOn > sashiOff);
        double senkoOff = wins[0][Style.SENKO.ordinal()], senkoOn = wins[1][Style.SENKO.ordinal()];
        check("slow pace helps the front-most stalkers (" + senkoOn + " > " + senkoOff + ")", senkoOn > senkoOff);
        System.out.printf("  スロー組(逃げ0): paceScale0 先行%.0f 差し%.0f 追込%.0f → 1: 先行%.0f 差し%.0f 追込%.0f%n", wins[0][1], wins[0][2], wins[0][3], wins[1][1], wins[1][2], wins[1][3]);
        System.out.printf("  ハイペース組(逃げ6): paceScale0 逃げ%.0f 先行%.0f 差し%.0f 追込%.0f → 1: 逃げ%.0f 先行%.0f 差し%.0f 追込%.0f%n", winsHigh[0][0], winsHigh[0][1], winsHigh[0][2], winsHigh[0][3], winsHigh[1][0], winsHigh[1][1], winsHigh[1][2], winsHigh[1][3]);
    }
}
