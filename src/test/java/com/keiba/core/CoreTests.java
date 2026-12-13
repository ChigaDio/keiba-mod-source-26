package com.keiba.core;

import com.keiba.core.Enums.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** 依存ライブラリなしで動くコアの自己テスト。`java com.keiba.core.CoreTests` で実行(失敗すると終了コード1)。 */
public class CoreTests {
    static int pass = 0, fail = 0;

    static void check(boolean ok, String name) {
        if (ok) { pass++; } else { fail++; System.out.println("  FAIL: " + name); }
    }

    static void section(String s) { System.out.println("== " + s); }

    public static void main(String[] a) throws Exception {
        rng(); json(); expr(); coat(); genetics(); betting(); replay(); eligibility(); store(); scheduler(); roundTrips();
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void rng() {
        section("Rng");
        Rng x = new Rng(42), y = new Rng(42), z = new Rng(43);
        boolean same = true, diff = false;
        for (int i = 0; i < 100; i++) { long p = x.nextLong(), q = y.nextLong(); if (p != q) same = false; if (p != z.nextLong()) diff = true; }
        check(same, "同じseedは同じ列"); check(diff, "違うseedは違う列");
        Rng d1 = Rng.derive(7, 1), d2 = Rng.derive(7, 2);
        check(d1.nextLong() != d2.nextLong(), "derive は salt ごとに独立");
        double s = 0; Rng g = new Rng(1);
        for (int i = 0; i < 20000; i++) s += g.gaussian();
        check(Math.abs(s / 20000) < 0.05, "gaussian 平均≈0");
    }

    static void json() {
        section("Json");
        Map<String, Object> m = Json.map("a", 1, "b", "日本語\"quote\"\n", "c", Arrays.asList(1.5, true, null), "d", Json.map("x", 3L));
        Map<String, Object> r = Json.parseObject(Json.write(m));
        check(Json.i(r, "a", 0) == 1, "int"); check("日本語\"quote\"\n".equals(Json.str(r, "b", "")), "文字列エスケープ");
        check(Json.list(r, "c").size() == 3, "配列"); check(Json.l(Json.obj(r, "d"), "x", 0) == 3, "入れ子");
        boolean threw = false;
        try { Json.parseObject("{bad"); } catch (RuntimeException e) { threw = true; }
        check(threw, "不正JSONは例外");
    }

    static Expr.Env env(double... v) { return i -> i < v.length ? v[i] : 0; }

    static void expr() {
        section("Expr");
        int ph = Expr.varIndex("phase"), orr = Expr.varIndex("order_rate");
        double[] v = new double[Expr.VARS.length];
        v[ph] = 2; v[orr] = 0.6;
        Expr.Env e = i -> v[i];
        check(Expr.compile("phase==2&&order_rate>=0.5").test(e), "AND");
        check(!Expr.compile("phase==1||order_rate<0.5").test(e), "OR");
        check(Expr.compile("!(phase==1)").test(e), "NOT");
        check(Expr.compile("").test(e), "空式は真");
        check(Math.abs(Expr.compile("phase*2+order_rate").eval(e) - 4.6) < 1e-9, "算術");
        check(Expr.compile("running_style==NIGE").test(i -> i == Expr.varIndex("running_style") ? 0 : 0), "定数 NIGE");
        boolean threw = false;
        try { Expr.compile("phase ==="); } catch (IllegalArgumentException ex) { threw = true; }
        check(threw, "構文エラー");
        threw = false;
        try { Expr.compile("unknown_var>1"); } catch (IllegalArgumentException ex) { threw = true; }
        check(threw, "未知の変数は例外");
    }

    static void coat() {
        section("Coat");
        Rng rng = new Rng(5);
        int sameAsParent = 0;
        Coat p1 = Coat.random(rng), p2 = Coat.random(rng);
        Map<String, Integer> kinds = new HashMap<>();
        for (int i = 0; i < 500; i++) {
            Coat c = Coat.inherit(p1, p2, rng, 0.1, 0.02);
            kinds.merge(c.key(), 1, Integer::sum);
        }
        check(!kinds.isEmpty(), "継承した毛色が得られる");
        Coat c = Coat.fromMap(p1.toMap());
        check(c.key().equals(p1.key()), "毛色JSON往復");
    }

    static Horse mk(String id, Sex sex, Stats st, long birth) {
        Horse h = new Horse();
        h.id = id; h.name = id; h.sex = sex; h.stats = st; h.potential = st.copy(); h.birthMs = birth;
        h.coat = Coat.random(new Rng(id.hashCode()));
        Arrays.fill(h.ped, ""); h.ped[1] = id + "|" + id;
        h.apt = new Aptitudes();
        return h;
    }

    static void genetics() {
        section("Genetics");
        SkillLibrary lib = SkillLibrary.withDefaults();
        Horse sire = StallionDef.defaults().get(0).toHorse();
        Horse dam = mk("mare1", Sex.FILLY, new Stats(600, 600, 600, 600, 600), 0);
        dam.retired = true;
        Horse f1 = Genetics.breed(sire, dam, 99, 1000, "foal1", lib);
        Horse f2 = Genetics.breed(sire, dam, 99, 1000, "foal1", lib);
        check(f1.toJson().equals(f2.toJson()), "同じseedなら同じ仔");
        check(f1.sireId.equals(sire.id) && f1.damId.equals(dam.id), "親ID");
        boolean ok = true;
        for (int i = 0; i < 5; i++) if (f1.potential.get(i) < 100 || f1.potential.get(i) > 1200) ok = false;
        check(ok, "素質が範囲内");
        // 全兄妹の掛け合わせ: 近交係数 > 0
        Horse a = Genetics.breed(sire, dam, 1, 0, "a", lib); a.sex = Sex.COLT;
        Horse b = Genetics.breed(sire, dam, 2, 0, "b", lib); b.sex = Sex.FILLY;
        Horse c = new Horse(); c.id = "c";
        String[] ped = Genetics.buildPedigree(c, a, b);
        double F = Genetics.inbreedingCoefficient(ped);
        check(F > 0.2 && F < 0.3, "全兄妹の近交係数≈0.25 (" + F + ")");
        Horse unrelated = mk("mare2", Sex.FILLY, new Stats(600, 600, 600, 600, 600), 0);
        double F0 = Genetics.inbreedingCoefficient(Genetics.buildPedigree(c, sire, unrelated));
        check(F0 == 0, "無関係なら近交0");
        // 繁殖ルール
        Horse young = mk("young", Sex.FILLY, new Stats(500, 500, 500, 500, 500), 0);
        check(Breeding.validate(young, sire, 0, true) != null, "未引退の牝馬は種付け不可");
        check(Breeding.validate(dam, sire, 10_000_000, true) == null, "引退牝馬は種付け可");
        Breeding.Result r = Breeding.breed(dam, sire, true, 0, 10_000_000, 3);
        check(r.ok, "種付け実行");
        if (r.conceived) {
            check(dam.pregnantUntilMs > 10_000_000, "妊娠");
            check(Breeding.deliverIfDue(dam, 10_000_000, lib, "x") == null, "出産前は生まれない");
            Horse foal = Breeding.deliverIfDue(dam, dam.pregnantUntilMs, lib, "x");
            check(foal != null && foal.sireId.equals(sire.id), "出産");
        }
    }

    static void betting() {
        section("Betting");
        int n = 10;
        Betting.Pool pool = new Betting.Pool(n);
        Rng rng = new Rng(3);
        for (int i = 0; i < 300; i++) {
            int x = 1 + rng.nextInt(n);
            pool.add(BetType.WIN, new int[]{x}, 100L * (1 + rng.nextInt(20)));
        }
        for (int i = 0; i < 200; i++) {
            int x = 1 + rng.nextInt(n), y = 1 + rng.nextInt(n);
            if (x == y) continue;
            pool.add(BetType.QUINELLA, new int[]{Math.min(x, y), Math.max(x, y)}, 100L * (1 + rng.nextInt(10)));
        }
        int[] order = {4, 7, 1, 9, 2, 3, 5, 6, 8, 10};
        Map<String, Map<String, Long>> pay = Betting.finalPayouts(pool, order);
        long total = pool.total.getOrDefault(BetType.WIN, 0L);
        long winPool = pool.on(BetType.WIN, new int[]{4});
        Betting.Ticket t = new Betting.Ticket();
        t.type = BetType.WIN; t.picks = new int[]{4}; t.amount = 1000;
        long p = Betting.payoutFor(t, pay, order, n);
        double exp = Math.max(Betting.minOdds(), total * (1 - Betting.TAKEOUT) / winPool);
        check(winPool == 0 || Math.abs(p - Math.floor(exp * 10) * 100) <= 100, "単勝払戻 = オッズ×賭金 (" + p + " vs " + exp * 1000 + ")");
        Betting.Ticket lose = new Betting.Ticket();
        lose.type = BetType.WIN; lose.picks = new int[]{5}; lose.amount = 1000;
        check(Betting.payoutFor(lose, pay, order, n) == 0, "外れは0");
        check(Betting.validate(BetType.WIN, new int[]{11}, n) != null, "存在しない馬番は不可");
        check(Betting.validate(BetType.QUINELLA, new int[]{3, 3}, n) != null, "同一馬番の連勝は不可");
        check(Betting.validate(BetType.WIN, new int[]{3}, n) == null, "正常な馬券");
    }

    static Entrant fieldHorse(int i, Style st, int stat) { return BalanceHarness.horse(i, st, stat); }

    static void replay() {
        section("Replay determinism");
        SkillLibrary lib = SkillLibrary.withDefaults();
        RaceSpec spec = new RaceSpec();
        spec.course = BalanceHarness.course(Surface.TURF); spec.distance = 2000; spec.seed = 123456789L;
        spec.ground = Ground.GOOD; spec.weather = Weather.SUNNY;
        Style[] ss = Style.values();
        List<Entrant> f1 = new ArrayList<>(), f2 = new ArrayList<>();
        for (int i = 0; i < 12; i++) { f1.add(fieldHorse(i, ss[i % 4], 600)); f2.add(fieldHorse(i, ss[i % 4], 600)); }
        RaceResult r1 = RaceSimulator.run(spec, f1, lib), r2 = RaceSimulator.run(spec, f2, lib);
        check(Arrays.equals(r1.order, r2.order), "着順が同じ");
        boolean times = true;
        for (int i = 0; i < r1.finishTime.length; i++) if (r1.finishTime[i] != r2.finishTime[i]) times = false;
        check(times, "タイムがビット単位で同じ");
        boolean frames = r1.frames == r2.frames;
        for (int h = 0; h < f1.size() && frames; h++)
            for (int fr = 0; fr < r1.frames; fr++) if (r1.pos[h][fr] != r2.pos[h][fr] || r1.lane[h][fr] != r2.lane[h][fr]) { frames = false; break; }
        check(frames, "全フレームの位置・レーンが同じ");
        spec.seed = 987654321L;
        RaceResult r3 = RaceSimulator.run(spec, f1, lib);
        boolean differs = !Arrays.equals(r1.order, r3.order);
        for (int i = 0; i < r1.finishTime.length; i++) if (r1.finishTime[i] != r3.finishTime[i]) differs = true;
        check(differs, "seedが違えば結果も変わる");
        // 物理の健全性
        double w = r1.finishTime[r1.order[0]] * RaceResult.timeScale();
        check(w > 105 && w < 135, "2000m の勝ちタイムが現実的 (" + w + "s)");
        check(r1.frames > 15 * 100, "リプレイのフレーム数");
        boolean mono = true;
        for (int h = 0; h < f1.size(); h++) for (int fr = 1; fr < r1.frames; fr++) if (r1.pos[h][fr] < r1.pos[h][fr - 1] - 1e-6) mono = false;
        check(mono, "馬が後退しない");
    }

    static void eligibility() {
        section("Eligibility");
        long year = 1_000_000L;
        long now = 10 * year;
        Horse h = mk("h", Sex.COLT, new Stats(500, 500, 500, 500, 500), now - 3 * year);
        RaceDef three = DefaultRaces.all().stream().filter(r -> r.id.equals("shunko_sho")).findFirst().get();
        RaceDef old = DefaultRaces.all().stream().filter(r -> r.id.equals("tenku_sho")).findFirst().get();
        check(Eligibility.check(h, three, now, year) == null, "3歳馬は3歳戦に出られる");
        check(Eligibility.check(h, old, now, year) == null, "3歳馬は古馬戦にも出られる");
        Eligibility.onEntered(h, old);
        check(h.senior, "古馬戦に出ると古馬になる");
        check(Eligibility.check(h, three, now, year) != null, "古馬は3歳限定戦に出られない");
        RaceDef once = DefaultRaces.all().stream().filter(r -> r.onceInLifetime && r.ageRule == AgeRule.THREE_ONLY).findFirst().get();
        Horse h2 = mk("h2", Sex.COLT, new Stats(500, 500, 500, 500, 500), now - 3 * year);
        check(Eligibility.check(h2, once, now, year) == null, "初回は出走可");
        Eligibility.onEntered(h2, once);
        check(Eligibility.check(h2, once, now, year) != null, "一生に一度のレースは再出走不可");
        RaceDef filly = DefaultRaces.all().stream().filter(r -> r.sexRule == RaceDef.SexRule.FILLY_ONLY).findFirst().get();
        check(Eligibility.check(mk("c", Sex.COLT, new Stats(500, 500, 500, 500, 500), now - 4 * year), filly, now, year) != null, "牡馬は牝馬限定戦に出られない");
        Horse maiden = mk("m", Sex.COLT, new Stats(500, 500, 500, 500, 500), now - 3 * year);
        maiden.wins = 1;
        RaceDef mdn = DefaultRaces.all().stream().filter(r -> r.id.equals("maiden_3yo")).findFirst().get();
        check(Eligibility.check(maiden, mdn, now, year) != null, "勝ち上がり馬は未勝利戦に出られない");
        Horse baby = mk("b", Sex.COLT, new Stats(500, 500, 500, 500, 500), now - year);
        check(Eligibility.check(baby, three, now, year) != null, "幼駒はレースに出られない");
        h2.retired = true;
        check(Eligibility.check(h2, old, now, year) != null, "引退馬は不可");
    }

    static void store() throws Exception {
        section("Store");
        Path dir = Files.createTempDirectory("keiba-test");
        Store s = new JsonFileStore(dir);
        s.put("ns", "a", "{\"v\":1}"); s.put("ns", "b/c d", "{\"v\":2}");
        check(s.ids("ns").size() == 2, "ids");
        check("{\"v\":1}".equals(s.get("ns", "a")), "get");
        s.close();
        Store s2 = new JsonFileStore(dir);
        check("{\"v\":2}".equals(s2.get("ns", "b/c d")), "再オープンしても残る(特殊文字ID)");
        check(s2.delete("ns", "a") && s2.get("ns", "a") == null, "delete");
        Economy eco = new Economy(s2);
        eco.deposit("p", 500);
        check(eco.balance("p") == 500, "入金");
        check(!eco.withdraw("p", 600) && eco.balance("p") == 500, "残高不足は何も変えない");
        check(eco.withdraw("p", 200) && eco.balance("p") == 300, "出金");
        check(eco.transfer("p", "q", 100) && eco.balance("q") == 100, "送金");
        s2.close();
    }

    static void roundTrips() {
        section("Round trips");
        for (RaceDef r : DefaultRaces.all()) {
            check(r.validate() == null, "既定レースが妥当: " + r.id);
            RaceDef r2 = RaceDef.fromMap(r.toMap());
            if (!Json.write(r.toMap()).equals(Json.write(r2.toMap()))) { check(false, "RaceDef 往復 " + r.id); }
        }
        for (VenueTemplates.Template t : VenueTemplates.all().values()) {
            Venue v = VenueTemplates.createVenue(t, t.id, t.name);
            Venue v2 = Venue.fromMap(v.toMap());
            check(Json.write(v.toMap()).equals(Json.write(v2.toMap())), "Venue 往復 " + t.id);
            for (CourseLayout c : v.courses.values()) {
                double len = c.loopLength();
                check(len > 1000 && len < 4000, "コース周長が妥当 " + t.id + " " + c.surface + " " + Math.round(len));
            }
        }
        SkillLibrary lib = SkillLibrary.withDefaults();
        for (Skill s : lib.all()) check(Json.write(Skill.fromMap(s.toMap()).toMap()).equals(Json.write(s.toMap())), "Skill 往復 " + s.id);
        for (StallionDef sd : StallionDef.defaults()) {
            Horse h = sd.toHorse();
            check(Horse.fromJson(h.toJson()).toJson().equals(h.toJson()), "Horse 往復 " + sd.id);
        }
    }

    // ---------------------------------------------------------------- スケジューラの通し試験
    static void scheduler() throws Exception {
        section("Scheduler end-to-end");
        Path dir = Files.createTempDirectory("keiba-sched");
        Store store = new JsonFileStore(dir);
        GameData data = new GameData(store);
        data.load();
        check(!data.races.isEmpty() && !data.stallions.isEmpty(), "既定データの投入");
        Venue v = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京");
        v.rotation = new ArrayList<>(List.of("shunko_sho", "mile_champ"));
        data.saveVenue(v);
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        sch.lookAhead = 1;
        sch.forecastSims = 20;
        long year = sch.yearMs;
        long t0 = 1_000_000_000L;
        // プレイヤー馬(3歳)
        Horse sire = data.stallions.get("brave_heart").toHorse();
        Horse dam = mk("dam", Sex.FILLY, new Stats(700, 700, 700, 700, 700), 0);
        Horse me = Genetics.breed(sire, dam, 77, t0 - 3 * year, "horse-me", data.skills);
        me.name = "テストホース"; me.ownerUuid = "u1"; me.ownerName = "Alice";
        me.stats = new Stats(800, 800, 800, 800, 800);
        data.saveHorse(me);
        eco.deposit("u1", 100_000); eco.deposit("u2", 100_000);
        final List<String> log = new ArrayList<>();
        final Settlement.Report[] rep = new Settlement.Report[1];
        sch.hooks = new Scheduler.Hooks() {
            public void stateChanged(RaceInstance i, RaceFactory.Prepared p, RaceInstance.State f) { log.add(i.raceId + ":" + i.state); }
            public void settled(RaceInstance i, RaceFactory.Prepared p, Settlement.Report r) { if (i.raceId.equals("shunko_sho")) rep[0] = r; }
            public void notifyPlayer(String id, String m) {}
        };
        sch.load(t0);
        long now = t0;
        sch.tick(now);
        List<RaceInstance> act = sch.activeOf("tokyo");
        check(act.size() == 1 && act.get(0).state == RaceInstance.State.REGISTRATION && act.get(0).raceId.equals("shunko_sho"), "最初のレースが受付開始");
        String instId = act.get(0).id;
        check(sch.register(instId, "u2", "Bob", me, Style.SENKO, now) != null, "他人の馬は登録できない");
        check(sch.register(instId, "u1", "Alice", me, Style.SENKO, now) == null, "登録成功");
        check(sch.register(instId, "u1", "Alice", me, Style.SENKO, now) != null, "二重登録は不可");
        check(sch.buy(instId, "u2", "Bob", BetType.WIN, new int[]{1}, 100, now) != null, "受付中は馬券を買えない");
        // 受付終了まで進める
        now += sch.timing.registration + 1000;
        sch.tick(now);
        RaceInstance inst = sch.instance(instId);
        check(inst.state == RaceInstance.State.PREP, "受付終了で出走表確定");
        check(inst.entrants.size() >= 8 && inst.entrants.size() <= 16, "COMで頭数が埋まる (" + inst.entrants.size() + ")");
        boolean hasMe = false; int mine = 0;
        for (Entrant e : inst.entrants) if (e.id.equals("horse-me")) { hasMe = true; mine = e.number; }
        check(hasMe, "プレイヤー馬が出走表に載る");
        check(sch.prepared(instId) != null && sch.prepared(instId).paper != null, "新聞が作られる");
        Horse mine2 = data.horse("horse-me");
        check(mine2.senior == false && mine2.registeredRaceId.equals(instId), "馬が登録状態");
        // 馬券
        check(sch.buy(instId, "u2", "Bob", BetType.WIN, new int[]{mine}, 1000, now) == null, "馬券購入");
        check(sch.buy(instId, "u2", "Bob", BetType.WIN, new int[]{mine}, 150, now) != null, "100G単位でない");
        check(sch.buy(instId, "u2", "Bob", BetType.WIN, new int[]{99}, 100, now) != null, "存在しない馬番");
        check(eco.balance("u2") == 99_000, "馬券代が引かれた");
        // 進行を最後まで
        Set<RaceInstance.State> seen = new LinkedHashSet<>();
        long end = now + 40 * 60_000L;
        while (now < end) {
            now += 1000;
            sch.tick(now);
            RaceInstance cur = sch.instance(instId);
            if (cur == null) break;
            seen.add(cur.state);
            if (cur.state == RaceInstance.State.PADDOCK) check(Scheduler.bettingOpen(cur.state), "パドックでは発売中");
        }
        check(sch.instance(instId) == null, "終了したレースは掃除される");
        check(seen.containsAll(List.of(RaceInstance.State.TRANSFER, RaceInstance.State.STABLE, RaceInstance.State.PADDOCK,
                RaceInstance.State.GATE, RaceInstance.State.RACING, RaceInstance.State.RESULT, RaceInstance.State.RETURN)), "全段階を通った " + seen);
        RaceInstance stored = RaceInstance.fromMap(store.getMap(Store.NS_INSTANCES, instId));
        check(stored.state == RaceInstance.State.DONE && stored.settled, "保存された結果は精算済み");
        Horse after = data.horse("horse-me");
        check(after.runs == 1 && after.registeredRaceId.isEmpty() && after.location == Location.FARM, "馬の戦績が更新され牧場に戻る");
        check(rep[0] != null, "settled フックが呼ばれた");
        // 払戻の整合
        boolean won = stored.finishNumbers[0] == mine;
        long bal = eco.balance("u2");
        if (won) check(bal > 99_000, "的中なら払戻が入る"); else check(bal == 99_000, "外れなら増えない");
        // 賞金
        long prizeA = eco.balance("u1") - 100_000;
        int rank = 0; for (int i = 0; i < stored.finishNumbers.length; i++) if (stored.finishNumbers[i] == mine) rank = i + 1;
        check(rank >= 1, "着順が記録されている");
        check(rank > 5 ? prizeA == Math.round(data.races.get("shunko_sho").prize * TradeSettings.get("race.participationPct") / 100.0) : prizeA > 0 || data.races.get("shunko_sho").prize * data.races.get("shunko_sho").prizeShare[rank - 1] == 0, "入着なら賞金が入る (rank " + rank + ", +" + prizeA + ")");
        // 同じ出走表から全く同じ結果を再現できる
        RaceFactory.Prepared rp = sch.replayOf(stored, now);
        int[] again = new int[rp.field.size()];
        for (int k = 0; k < again.length; k++) again[k] = rp.field.get(rp.result.order[k]).number;
        check(Arrays.equals(again, stored.finishNumbers), "保存データからレースを再現すると同じ着順");
        // 次のレースがローテーションの次になっている
        RaceInstance nxt = sch.activeOf("tokyo").isEmpty() ? null : sch.activeOf("tokyo").get(0);
        check(nxt != null && nxt.raceId.equals("mile_champ"), "ローテーションが進む " + (nxt == null ? "none" : nxt.raceId));
        // 再起動
        Scheduler sch2 = new Scheduler(data, eco);
        sch2.load(now);
        check(sch2.instance(nxt.id) != null && sch2.instance(nxt.id).state == nxt.state, "再起動後も同じ状態から続く");
        if (nxt.state.ordinal() >= RaceInstance.State.PREP.ordinal()) check(sch2.prepared(nxt.id) != null && Arrays.equals(sch2.instance(nxt.id).finishNumbers, nxt.finishNumbers), "再起動後に結果・オッズが再構築される");
        store.close();
    }
}
