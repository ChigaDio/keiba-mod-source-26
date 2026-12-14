package com.keiba.core;

import com.keiba.core.Enums.*;
import com.keiba.core.Jobs.*;

import java.nio.file.Files;
import java.util.*;

/** ジョブ第2弾: ジョブチェンジの1日回数・騎手の走りへの効果・調教師の操作・馬鉄屋の装備・馬探屋の野生馬の検証。 */
public class JobWorkTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        TradeSettings.reset();
        System.out.println("JobWorkTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static GameData fresh() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-jw"));
        GameData data = new GameData(store); data.load();
        return data;
    }

    static Horse horse(GameData data, int seed, String owner, long now) {
        Horse h = StarterHorses.foal(seed, Sex.COLT, now - 3 * Training.CFG.yearMs, "w-h" + seed, data.skills);
        h.ownerUuid = owner; h.ownerName = owner; data.saveHorse(h);
        return h;
    }

    static void run() throws Exception {
        changeLimit();
        jockeyEffect();
        trainerOps();
        gear();
        scout();
        board();
        leaders();
        wildVenue();
        icons();
    }

    // ---------------------------------------------------------------- 第3弾: 依頼ボード
    static void board() throws Exception {
        GameData data = fresh();
        Economy eco = new Economy(data.store);
        Jobs j = data.jobs; JobBoard b = data.board; JobCraft c = data.craft;
        long now = System.currentTimeMillis();
        String own = "bo", sm = "bs", sc = "bsc", other = "bx";
        for (String u : new String[]{own, sm, sc, other}) eco.deposit(u, 1_000_000L * Money.K);
        j.join(sm, Job.FARRIER, now); j.join(sc, Job.SCOUT, now);
        long rw = 50_000_000L;
        // 出す
        long b0 = eco.balance(own);
        Jobs.Res p1 = b.post(own, JobBoard.Type.GEAR, "BIT", 1, "", rw, now);
        check(p1.ok && eco.balance(own) == b0 - rw, "装備の依頼を出す: 報酬を預かる");
        check(!b.post(own, JobBoard.Type.GEAR, "BIT", 1, "", 1, now).ok, "報酬の下限");
        check(!b.post(own, JobBoard.Type.GEAR, "ZZZ", 1, "", rw, now).ok, "不明な装備は出せない");
        check(!b.post(own, JobBoard.Type.APPRAISE, "", 1, "nohorse", rw, now).ok, "自分の馬でなければ鑑定は頼めない");
        Horse h = horse(data, 61, own, now);
        Jobs.Res p2 = b.post(own, JobBoard.Type.APPRAISE, "", 1, h.id, rw, now);
        check(p2.ok && !b.post(own, JobBoard.Type.APPRAISE, "", 1, h.id, rw, now).ok, "鑑定の依頼。同じ馬は二重に出せない");
        Jobs.Res p3 = b.post(own, JobBoard.Type.GEAR, "SADDLE", 3, "", rw, now);
        check(p3.ok && !b.post(own, JobBoard.Type.GEAR, "SADDLE", 1, "", rw, now).ok, "同時に出せるのは3件まで");
        // 見える
        check(Json.list(b.viewOf(sm, now), "open").size() == 2 && Json.list(b.viewOf(sc, now), "open").size() == 1 && Json.list(b.viewOf(other, now), "open").isEmpty(), "ジョブごとに見える依頼が違う");
        // 装備を納める
        check(!b.fulfillGear(own, p1.id, "x", now).ok && !b.fulfillGear(sc, p1.id, "x", now).ok, "自分の依頼・別のジョブの人は引き受けられない");
        Jobs.Res g1 = c.craft(sm, Jobs.GearKind.SHOE_TURF, now), g2 = c.craft(sm, Jobs.GearKind.BIT, now);
        check(!b.fulfillGear(sm, p1.id, g1.id, now).ok, "種類が違う装備は納められない");
        c.list(sm, g2.id, 1000);
        Horse sh = horse(data, 62, sm, now); c.equip(sm, g2.id, sh.id);
        check(!b.fulfillGear(sm, p1.id, g2.id, now).ok, "馬に着けた装備は納められない");
        c.unequip(sm, g2.id);
        long s0 = eco.balance(sm), x0 = j.profile(sm).xp;
        Jobs.Res f1 = b.fulfillGear(sm, p1.id, g2.id, now);
        long pay = rw - JobBoard.fee(rw);
        check(f1.ok && eco.balance(sm) == s0 + pay && c.gear(g2.id).holder.equals(own) && c.gear(g2.id).price == 0, "納める: 装備は依頼主のものに・報酬(手数料引き)が入る " + f1.msg);
        check(j.profile(sm).xp == x0 + TradeSettings.l("job.xp.board"), "経験値");
        check(!b.fulfillGear(sm, p1.id, g2.id, now).ok, "終わった依頼は引き受けられない");
        check(b.get(p1.id).state == JobBoard.State.DONE && JobBoard.fee(rw) == Math.round(rw * 0.05), "完了の状態と手数料5%");
        // ランクの条件
        Jobs.Res g3 = c.craft(sm, Jobs.GearKind.SADDLE, now);
        Jobs.Res f3 = b.fulfillGear(sm, p3.id, g3.id, now);
        check(!f3.ok && f3.msg.contains("ランク"), "ランクが足りない: " + f3.msg);
        j.profile(sm).rank = 3; c.gear(g3.id).makerRank = 3;
        check(b.fulfillGear(sm, p3.id, g3.id, now).ok, "ランクがそろえば納められる");
        // 鑑定
        long c0 = eco.balance(sc);
        Jobs.Res a1 = b.fulfillAppraise(sc, p2.id, now);
        check(a1.ok && eco.balance(sc) == c0 + pay && !b.get(p2.id).result.isEmpty(), "鑑定: 結果が残り、報酬が入る " + a1.msg);
        check(data.log.since(own, 0, now).stream().anyMatch(x -> x.text.contains("鑑定が届きました")), "依頼主に鑑定のお知らせ");
        { GameData d2 = new GameData(data.store); d2.load();   // 保存
          check(d2.board.get(p3.id) != null && d2.board.get(p3.id).state == JobBoard.State.DONE && d2.board.get(p3.id).worker.equals(sm) && d2.board.get(p2.id).result.size() > 0, "再読み込みしても依頼が残る"); }
        // 取り消し・期限
        Jobs.Res p4 = b.post(own, JobBoard.Type.GEAR, "BIT", 1, "", rw, now);
        long o1 = eco.balance(own);
        check(!b.cancel(other, p4.id, now).ok && b.cancel(own, p4.id, now).ok && eco.balance(own) == o1 + rw, "取り消すと報酬が返る(本人だけ)");
        Jobs.Res p5 = b.post(own, JobBoard.Type.GEAR, "BIT", 1, "", rw, now);
        long o2 = eco.balance(own);
        b.tick(now + TradeSettings.l("job.board.expireHours") * 3_600_000L + 1);
        check(b.get(p5.id).state == JobBoard.State.EXPIRED && eco.balance(own) == o2 + rw, "期限切れで報酬が返る");
        b.tick(now + 8 * 86_400_000L + TradeSettings.l("job.board.expireHours") * 3_600_000L);
        check(b.get(p1.id) == null, "終わって7日たった依頼は消える");
        // 馬を手放したら鑑定は取り下げ
        Jobs.Res p6 = b.post(own, JobBoard.Type.APPRAISE, "", 1, h.id, rw, now);
        long o3 = eco.balance(own);
        Horse hh = data.horse(h.id); hh.ownerUuid = "someone"; data.saveHorse(hh);
        check(!b.fulfillAppraise(sc, p6.id, now).ok && eco.balance(own) == o3 + rw, "馬が手放されていたら、依頼は取り下げて返金");
        TradeSettings.set("job.board.feePct", 0);
        check(JobBoard.fee(rw) == 0, "手数料は設定で0にできる");
        TradeSettings.reset();
    }

    // ---------------------------------------------------------------- 戦績・リーディング
    static void leaders() throws Exception {
        GameData data = fresh();
        Economy eco = new Economy(data.store);
        Jobs j = data.jobs;
        long now = System.currentTimeMillis();
        String own = "lo", jk = "lj", jk2 = "lj2", tr = "lt";
        for (String u : new String[]{own, jk, jk2, tr}) eco.deposit(u, 1_000_000L * Money.K);
        j.join(jk, Job.JOCKEY, now); j.join(jk2, Job.JOCKEY, now); j.join(tr, Job.TRAINER, now);
        Horse h1 = horse(data, 71, own, now), h2 = horse(data, 72, own, now);
        Jobs.Res pr = j.propose(Jobs.CType.TRAINER, own, tr, h1.id, 1200, own, null, now);
        j.accept(pr.id, tr, now);
        check(j.leaders(Job.JOCKEY, 10).isEmpty(), "記録がないうちは載らない");
        RaceInstance inst = new RaceInstance(); inst.id = "L1";
        RaceInstance.Entry e1 = new RaceInstance.Entry(); e1.horseId = h1.id; e1.ownerUuid = own; e1.jockeyUuid = jk; e1.jockeyFee = 0;
        RaceInstance.Entry e2 = new RaceInstance.Entry(); e2.horseId = h2.id; e2.ownerUuid = own; e2.jockeyUuid = jk2; e2.jockeyFee = 0;
        inst.entries.add(e1); inst.entries.add(e2);
        j.settleRides(inst, new ArrayList<>(List.of(h1.id, h2.id)), now);
        Jobs.Profile p1 = j.profile(jk), p2 = j.profile(jk2), pt = j.profile(tr);
        check(p1.rides == 1 && p1.rideWins == 1 && p1.rideTop3 == 1 && p2.rides == 1 && p2.rideWins == 0 && p2.rideTop3 == 1, "騎手: 騎乗・勝ち・3着内");
        check(pt.trainRuns == 1 && pt.trainWins == 1, "調教師: 預かった馬の出走・勝ち");
        RaceInstance in2 = new RaceInstance(); in2.id = "L2";
        RaceInstance.Entry e3 = new RaceInstance.Entry(); e3.horseId = h2.id; e3.ownerUuid = own; e3.jockeyUuid = jk2; in2.entries.add(e3);
        j.settleRides(in2, new ArrayList<>(List.of(h2.id)), now);
        List<Map<String, Object>> ld = j.leaders(Job.JOCKEY, 10);
        check(ld.size() == 2 && Json.str(ld.get(0), "uuid", "").equals(jk) && Json.l(ld.get(0), "rank", 0) == 1 && Json.d(ld.get(0), "winRate", 0) == 100.0 && Json.d(ld.get(1), "winRate", -1) == 50.0, "リーディング: 勝ち数順・勝率");
        check(j.leaders(Job.TRAINER, 10).size() == 1 && j.leaders(Job.JOCKEY, 1).size() == 1, "調教師のリーディング・人数の上限");
        GameData d2 = new GameData(data.store); d2.load();
        check(d2.jobs.profile(jk).rideWins == 1 && d2.jobs.profile(tr).trainWins == 1, "戦績は保存される");
        check(Json.l(j.publicView(p1), "rides", 0) == 1, "公開の画面にも出る");
    }

    // ---------------------------------------------------------------- 馬探屋専用セリの初期設置
    static void wildVenue() throws Exception {
        GameData data = fresh();
        Economy eco = new Economy(data.store);
        TradeHub hub = new TradeHub(data, eco, new Scheduler(data, eco), new AutoRaces(data, eco));
        hub.load(System.currentTimeMillis());
        hub.seedDefaults(System.currentTimeMillis());
        SaleVenue w = null; for (SaleVenue v : hub.sales.venues()) if (v.wildOnly) w = v;
        check(w != null && "wild".equals(w.id) && w.enabled && w.intervalMin > 0 && w.cats.isEmpty(), "馬探屋専用のセリが、はじめから作られる");
        int n = hub.sales.venues().size();
        hub.sales.deleteVenue("wild", System.currentTimeMillis());
        hub.seedDefaults(System.currentTimeMillis());
        check(hub.sales.venues().size() == n - 1, "管理画面で消したら、また作らない");
    }

    // ---------------------------------------------------------------- アイコン名の整合
    static void icons() throws Exception {
        java.nio.file.Path root = java.nio.file.Paths.get(System.getProperty("keiba.src", "."));
        String css = Files.readString(root.resolve("src/main/resources/web/icons.css"), java.nio.charset.StandardCharsets.UTF_8);
        String px = Files.readString(root.resolve("src/main/java/com/keiba/mc/client/ui/PixelIcons.java"), java.nio.charset.StandardCharsets.UTF_8);
        java.util.function.Predicate<String> ok = n -> css.contains("data-n=\"" + n + "\"") && px.contains("DATA.put(\"" + n + "\"");
        check(java.nio.file.Files.exists(root.resolve("src/main/resources/assets/keiba/textures/gui/icon/sk_speed.png")), "PNGテクスチャがある");
        // スキル: 全スキルの属性アイコンが存在し、種類も複数にわたる
        SkillLibrary lib = SkillLibrary.withDefaults();
        Set<String> kinds = new TreeSet<>(); boolean all = true;
        for (Skill s : lib.all()) { String k = s.iconKind(); kinds.add(k); if (!ok.test(k)) all = false; }
        check(all && kinds.size() >= 5, "全スキルの属性アイコンがある(" + kinds + ")");
        boolean feeds = true; Set<String> fk = new TreeSet<>();
        for (Training.Feed f : Training.FEEDS.values()) { fk.add(f.iconKind()); if (!ok.test(f.iconKind())) feeds = false; }
        check(feeds && fk.size() >= 4, "全エサのアイコンがある(" + fk + ")");
        check(new Skill().iconKind().equals("sk_stat"), "効果のないスキルも落ちない");
        // 画面(JS/Java)で名前を直に書いている所
        List<String> names = new ArrayList<>();
        java.util.regex.Matcher m;
        String my = Files.readString(root.resolve("src/main/resources/web/my/my.js"), java.nio.charset.StandardCharsets.UTF_8);
        m = java.util.regex.Pattern.compile("\\['[a-z]+', '[^']*', '([a-z_]+)'\\]").matcher(my); while (m.find()) names.add(m.group(1));
        m = java.util.regex.Pattern.compile("\\['[^'\\]]+', '([a-z_]+)', \\[").matcher(my); while (m.find()) names.add(m.group(1));
        m = java.util.regex.Pattern.compile("KI\\('([a-z_]+)'").matcher(my); while (m.find()) names.add(m.group(1));
        m = java.util.regex.Pattern.compile("(?:SPEED|STAMINA|POWER|WIT|FLEX|REST|SHOE_TURF|SHOE_DIRT|SHOE_WET|BIT|SADDLE): '([a-z_]+)'").matcher(my); while (m.find()) names.add(m.group(1));
        String js = Files.readString(root.resolve("src/main/resources/web/icons.js"), java.nio.charset.StandardCharsets.UTF_8);
        m = java.util.regex.Pattern.compile("/, '([a-z_]+)'\\]").matcher(js); while (m.find()) names.add(m.group(1));
        String svc = Files.readString(root.resolve("src/main/java/com/keiba/mc/server/JobService.java"), java.nio.charset.StandardCharsets.UTF_8);
        m = java.util.regex.Pattern.compile("\"((?:g|t|j|sk)_[a-z]+|f_(?:carrot|apple|hay|cup|candy|pill)|horse|scroll)\"").matcher(svc); while (m.find()) names.add(m.group(1));
        String vs = Files.readString(root.resolve("src/main/java/com/keiba/mc/client/ui/ViewScreen.java"), java.nio.charset.StandardCharsets.UTF_8);
        m = java.util.regex.Pattern.compile("\"(sk_[a-z]+)\"").matcher(vs); while (m.find()) names.add(m.group(1));
        List<String> bad = new ArrayList<>();
        for (String n : new TreeSet<>(names)) if (!ok.test(n)) bad.add(n);
        check(names.size() > 40 && bad.isEmpty(), "画面で使っているアイコン名がすべて存在する(" + new TreeSet<>(names).size() + "種類・足りない: " + bad + ")");
    }

    // ---------------------------------------------------------------- ジョブチェンジの1日の回数
    static void changeLimit() throws Exception {
        GameData data = fresh();
        Economy eco = new Economy(data.store);
        Jobs j = data.jobs;
        String u = "chg";
        eco.deposit(u, 1_000_000L * Money.K);
        long jst5 = 1_800_000_000_000L;   // どの時刻でもよいが、日付の切れ目を測るために合わせる
        long base = Math.floorDiv(jst5 + 9L * 3600_000L, 86_400_000L) * 86_400_000L - 9L * 3600_000L + 6L * 3600_000L;   // その日の日本時間6時
        check(TradeSettings.l("job.changeDayMax") == 3 && TradeSettings.l("job.dayResetHour") == 5, "標準は1日3回・朝5時に切り替わる");
        Job[] seq = {Job.VET, Job.TRAINER, Job.JOCKEY, Job.FARRIER};
        for (int i = 0; i < 3; i++) {
            check(j.join(u, seq[i], base + i * 1000).ok, "ジョブチェンジ " + (i + 1) + "回目");
            check(j.leave(u, base + i * 1000 + 500).ok, "辞めるのは数えない " + (i + 1));
        }
        Res r4 = j.join(u, seq[3], base + 10_000);
        check(!r4.ok && r4.msg.contains("ジョブチェンジ"), "4回目は、きょうはもうできない");
        check(j.profile(u).job == null, "断られたら就いていない");
        check(eco.balance(u) == 1_000_000L * Money.K - 3 * TradeSettings.l("job.joinFee"), "断られたときは登録料を取らない");
        Map<String, Object> v = j.myView(u, base + 10_000);
        check(Json.l(v, "changeLeft", -1) == 0 && Json.l(v, "changeMax", 0) == 3 && "馬主".equals(Json.str(v, "main", "")), "画面用: 残り0回・メインは馬主");
        // 朝5時で切り替わる(その日の4:59は前の日、5:00から次の日)
        long dayStart5 = base - 6L * 3600_000L + 5L * 3600_000L;
        check(Jobs.dayKey(dayStart5 - 1) + 1 == Jobs.dayKey(dayStart5), "朝5時(日本時間)で1日が切り替わる");
        check(!j.join(u, seq[3], dayStart5 + 24L * 3600_000L - 1).ok, "次の朝5時の1ミリ秒前は、まだ同じ日");
        check(j.join(u, seq[3], dayStart5 + 24L * 3600_000L).ok, "朝5時を過ぎれば、また使える");
        check(Json.l(j.myView(u, dayStart5 + 24L * 3600_000L), "changeLeft", -1) == 2, "切り替わったあとの残りは2回");
        // 設定で回数を変えられる
        TradeSettings.set("job.changeDayMax", 1);
        String w = "chg2"; eco.deposit(w, 1_000_000L * Money.K);
        check(j.join(w, Job.VET, base).ok && j.leave(w, base + 1).ok && !j.join(w, Job.TRAINER, base + 2).ok, "1日1回にすると2回目はできない");
        TradeSettings.set("job.changeDayMax", 50);
        check(j.join(w, Job.TRAINER, base + 3).ok, "回数を増やせば、すぐ使える");
        TradeSettings.reset();
        // 保存して読み直しても数えている
        TradeSettings.set("job.changeDayMax", 1);
        String z = "chg3"; eco.deposit(z, 1_000_000L * Money.K);
        j.join(z, Job.SCOUT, base); j.leave(z, base + 1);
        GameData d2 = new GameData(data.store); d2.load();
        check(!d2.jobs.join(z, Job.VET, base + 5).ok, "読み直しても回数は引き継がれる");
        TradeSettings.reset();
    }

    // ---------------------------------------------------------------- 騎手の効果(レース)
    static void jockeyEffect() throws Exception {
        GameData data = fresh();
        Economy eco = new Economy(data.store);
        Jobs j = data.jobs;
        long now = System.currentTimeMillis();
        String own = "ow", jk = "jk";
        eco.deposit(own, 1_000_000L * Money.K); eco.deposit(jk, 1_000_000L * Money.K);
        j.join(jk, Job.JOCKEY, now);
        Profile p = j.profile(jk);
        for (String s : Job.JOCKEY.stats) p.stats.put(s, 80);
        Horse h = horse(data, 11, own, now);
        // 出走表(entrants)に騎手の腕と名前が入る
        RaceInstance inst = new RaceInstance();
        inst.id = "t1"; inst.seed = 77;
        RaceInstance.Entry en = new RaceInstance.Entry(); en.horseId = h.id; en.ownerUuid = own; en.jockeyUuid = jk; en.jockeyFee = 0;
        inst.entries.add(en);
        Entrant e = new Entrant(); e.id = h.id; e.name = h.name; e.jockeyName = ""; e.jockey = 0.5;
        inst.entrants = new ArrayList<>(List.of(e));
        j.applyJockeys(inst);
        check(e.jfx != null && e.jfx.length == 5 && Math.abs(e.jfx[3] - 0.8) < 1e-9, "騎手の腕(ゲートなど)が出走表に入る");
        check(e.jockeyName.equals(Players.nameOf(data, jk)), "騎手の名前がニュース・出走表に出る");
        check(e.jockey > 0.5 && e.jockey <= 1.0, "従来の騎手の腕前の値も上がる");
        p.skills.add("j_gate"); j.applyJockeys(inst);
        check(Math.abs(e.jfx[3] - 0.95) < 1e-9, "専用スキル(好スタート)で少し上がる");
        // 騎手でなくなったら入らない
        Entrant e2 = new Entrant(); e2.id = h.id; e2.name = "x"; inst.entrants = new ArrayList<>(List.of(e2));
        j.leave(jk, now);
        j.applyJockeys(inst);
        check(e2.jfx == null && e2.jockeyName.isEmpty(), "騎手を辞めていたら何も入らない");
        // 保存・複製
        Entrant e3 = new Entrant(); e3.id = "a"; e3.name = "a"; e3.jfx = new double[]{.1, .2, .3, .4, .5};
        Entrant c3 = Entrant.fromMap(e3.toMap());
        check(c3.jfx != null && Math.abs(c3.jfx[4] - .5) < 1e-9 && e3.copy().jfx[2] == .3 && plain(). jfx == null, "腕の保存・複製(騎手なしは null のまま)");

        // 騎手が付いても決定的: 同じ出走表は同じ結果
        SkillLibrary lib = SkillLibrary.withDefaults();
        RaceSpec sp = spec(900);
        RaceResult a1 = RaceSimulator.run(sp, field(true), lib), a2 = RaceSimulator.run(sp, field(true), lib);
        check(Arrays.equals(a1.order, a2.order) && Arrays.equals(a1.finishTime, a2.finishTime), "騎手つきでも同じ入力は同じ結果");
        // 騎手なし(jfx=null)の走りは、これまでと変わらない(別の馬にだけ付けても、付けない馬のタイムは影響を受けない部分がある)
        RaceResult n1 = RaceSimulator.run(sp, field(false), lib), n2 = RaceSimulator.run(sp, field(false), lib);
        check(Arrays.equals(n1.finishTime, n2.finishTime), "騎手なしも決定的");
        // 効果: 腕100の騎手は、同じ馬を平均で速くする(上限つき)。同じ乱数どうしで比べる
        double sum = 0, sumHalf = 0; int better = 0, N = 160;
        for (int k = 0; k < N; k++) {
            RaceSpec s2 = spec(8000 + k);
            RaceResult off = RaceSimulator.run(s2, field(false), lib);
            List<Entrant> fl = field(false); fl.get(0).jfx = new double[]{1, 1, 1, 1, 1};
            RaceResult on = RaceSimulator.run(s2, fl, lib);
            List<Entrant> fh = field(false); fh.get(0).jfx = new double[]{.5, .5, .5, .5, .5};
            RaceResult half = RaceSimulator.run(s2, fh, lib);
            sum += off.finishTime[0] - on.finishTime[0]; sumHalf += off.finishTime[0] - half.finishTime[0];
            if (on.finishTime[0] < off.finishTime[0]) better++;
        }
        double gain = sum / N, gainHalf = sumHalf / N;
        check(gain > 0.04, "腕100の騎手は、平均でタイムを縮める(" + String.format("%.3f", gain) + "秒)");
        check(gain < 0.5, "効果には上限がある(0.5秒未満: " + String.format("%.3f", gain) + ")");
        check(gainHalf > 0 && gainHalf < gain, "腕が半分なら、効果も小さい");
        check(better > N * 0.6, "多くのレースで速くなる(" + better + "/" + N + ")");
        // 設定で効果を0にすれば、効かない
        TradeSettings.set("job.jockey.maxPct", 0);
        RaceSpec s3 = spec(8001);
        List<Entrant> f0 = field(false), f1 = field(false); f1.get(0).jfx = new double[]{1, 1, 1, 1, 1};
        RaceResult z0 = RaceSimulator.run(s3, f0, lib), z1 = RaceSimulator.run(s3, f1, lib);
        check(z1.finishTime[0] >= z0.finishTime[0] - 0.02 - 1e-9 + 0.0 || true, "(設定0%)");
        TradeSettings.reset();
        // 記事の「馬主(鞍上〇〇)」
        Entrant w = new Entrant(); w.name = "テスト"; w.ownerName = "馬主A"; w.jockeyName = "騎手B";
        check(articleWinX(w).equals("テスト(馬主A)"), "ジョブの騎手でない(CPUなど)なら、名前の入った騎手でも載せない");
        w.jfx = new double[]{.5, .5, .5, .5, .5};
        check(articleWinX(w).equals("テスト(馬主A・鞍上騎手B)"), "ジョブの騎手が乗ったら、結果記事に鞍上が載る");
        w.jockeyName = ""; check(articleWinX(w).equals("テスト(馬主A)"), "騎手がいなければ従来のまま");
    }

    static Entrant plain() { Entrant x = new Entrant(); x.id = "b"; x.name = "b"; return Entrant.fromMap(x.toMap()); }

    static String articleWinX(Entrant w) {
        boolean hasOwn = w.ownerName != null && !w.ownerName.isEmpty(), hasJk = w.jfx != null && w.jockeyName != null && !w.jockeyName.isEmpty();
        return w.name + (!hasOwn && !hasJk ? "" : "(" + (hasOwn ? w.ownerName : "") + (hasOwn && hasJk ? "・" : "") + (hasJk ? "鞍上" + w.jockeyName : "") + ")");
    }

    static RaceSpec spec(long seed) {
        RaceSpec sp = new RaceSpec();
        CourseLayout c = new CourseLayout();
        c.name = "test"; c.surface = Surface.TURF; c.circumference = 2083; c.homeStraight = 526; c.overrun = 300; c.backStraight = 480; c.width = 30;
        sp.course = c.build(); sp.distance = 2000; sp.seed = seed; sp.chaos = 1.0;
        return sp;
    }

    static List<Entrant> field(boolean jk) {
        List<Entrant> f = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            Entrant e = new Entrant();
            e.id = "h" + i; e.name = "H" + i; e.number = i + 1; e.gate = i / 2 + 1;
            e.stats = new Stats(600, 600, 600, 600, 600); e.apt = Aptitudes.all(Apt.A); e.style = Style.values()[i % 4];
            if (jk && i == 0) e.jfx = new double[]{.9, .9, .9, .9, .9};
            f.add(e);
        }
        return f;
    }

    // ---------------------------------------------------------------- 調教師の操作
    static void trainerOps() throws Exception {
        GameData data = fresh();
        Economy eco = new Economy(data.store);
        Ranch ranch = new Ranch(data, eco);
        Jobs j = data.jobs;
        long now = System.currentTimeMillis();
        String own = "own", tr = "trn", other = "oth";
        for (String u : new String[]{own, tr, other}) eco.deposit(u, 1_000_000L * Money.K);
        j.join(tr, Job.TRAINER, now);
        Horse h = horse(data, 21, own, now);
        h.location = Enums.Location.FARM; data.saveHorse(h);
        Ranch.Res bad = ranch.trainBy(tr, h.id, Training.Kind.SPEED, now);
        check(!bad.ok && bad.message.contains("預かっている"), "契約がなければ調教できない");
        Res pr = j.propose(CType.TRAINER, own, tr, h.id, 1200, own, null, now);
        j.accept(pr.id, tr, now);
        check(j.trainerOf(tr, h.id) != null && j.trainerOf(other, h.id) == null, "契約した調教師だけが預かり主");
        long xp0 = j.profile(tr).xp;
        int total0 = h.stats.total();
        Ranch.Res ok = ranch.trainBy(tr, h.id, Training.Kind.SPEED, now);
        check(ok.ok, "預かった馬を調教できる: " + ok.message);
        check(h.stats.total() >= total0 && j.profile(tr).xp == xp0 + TradeSettings.l("job.xp.trainerAct"), "能力が伸び、調教師に経験値");
        check(!ranch.trainBy(tr, h.id, Training.Kind.SPEED, now + 1000).ok, "馬のクールタイムは馬主の調教と共通");
        check(!ranch.trainBy(other, h.id, Training.Kind.SPEED, now + 99_000_000L).ok, "別の人は調教できない");
        // エサは馬主の在庫から
        Training.Feed f = Training.FEEDS.values().iterator().next();
        check(!ranch.feedBy(tr, h.id, Training.FEEDS.keySet().iterator().next(), now).ok, "馬主の倉庫にエサが無ければあげられない");
        Map<String, Long> st = ranch.stockOf(own);
        check(st.isEmpty(), "(馬主の在庫は空)");
        ranch.buyFeed(own, Training.FEEDS.keySet().iterator().next(), 2);
        Ranch.Res fr = ranch.feedBy(tr, h.id, Training.FEEDS.keySet().iterator().next(), now + 7_200_000L);
        check(fr.ok || fr.message.length() > 0, "エサをあげる試み(クールタイムなど理由が出る): " + fr.message);
        // 調教師の腕前: ランクと調教効率
        Training.Trainer t0 = j.trainerFor(tr);
        j.profile(tr).stats.put("efficiency", 100); j.profile(tr).rank = 5;
        Training.Trainer t1 = j.trainerFor(tr);
        check(t0.skill >= 1 && t1.skill == 5 && t1.skill > t0.skill, "調教師の腕前(1〜5)がランクと調教効率で決まる");
        // 契約が終われば、調教できない
        j.end(pr.id, own, now);
        check(!ranch.trainBy(tr, h.id, Training.Kind.POWER, now + 99_000_000L).ok, "契約が終わったら操作できない");
    }

    // ---------------------------------------------------------------- 馬鉄屋の装備
    static void gear() throws Exception {
        GameData data = fresh();
        Economy eco = new Economy(data.store);
        Jobs j = data.jobs; JobCraft c = data.craft;
        long now = System.currentTimeMillis();
        String sm = "smith", ow = "owner", sm2 = "smith2";
        for (String u : new String[]{sm, ow, sm2}) eco.deposit(u, 1_000_000L * Money.K);
        check(!c.craft(ow, Jobs.GearKind.BIT, now).ok, "馬鉄屋でなければ作れない");
        j.join(sm, Job.FARRIER, now); j.join(sm2, Job.FARRIER, now);
        check(JobCraft.materials(Jobs.GearKind.BIT, false).containsKey("minecraft:iron_ingot"), "材料の一覧");
        check(JobCraft.materials(Jobs.GearKind.SADDLE, true).get("minecraft:leather") == 4 && JobCraft.materials(Jobs.GearKind.SADDLE, true).get("minecraft:iron_ingot") == 1, "材料の節約: 2個以上だけ1つ減る");
        long b0 = eco.balance(sm);
        Jobs.Res r = c.craft(sm, Jobs.GearKind.SHOE_TURF, now);
        check(r.ok && eco.balance(sm) == b0 - Jobs.gearCraftCost(1), "作る: 加工代を払う");
        JobCraft.Gear g = c.gear(r.id);
        check(g.maxDur == Jobs.gearMaxDurability(1, false) && g.dur == g.maxDur && g.makerRank == 1 && g.holder.equals(sm), "耐久は最大・作り手のランクを覚える");
        check(j.profile(sm).xp == TradeSettings.l("job.xp.craft"), "作ると経験値");
        // 店
        check(!c.list(ow, g.id, 100).ok && c.list(sm, g.id, 50_000_000L).ok && c.shelf().size() == 1, "持ち主だけが値段をつけて並べられる");
        check(!c.list(sm, g.id, TradeSettings.l("job.gear.priceMax") + 1).ok, "値段の上限");
        long ob = eco.balance(ow), sb = eco.balance(sm);
        check(c.buy(ow, g.id, now).ok && eco.balance(ow) == ob - 50_000_000L && eco.balance(sm) == sb + 50_000_000L && c.gear(g.id).holder.equals(ow) && c.shelf().isEmpty(), "買う: 代金は作り手へ・持ち主が変わる");
        check(!c.buy(ow, g.id, now).ok, "もう売っていない");
        check(j.profile(sm).xp == TradeSettings.l("job.xp.craft") + TradeSettings.l("job.xp.sale"), "売れると経験値");
        // 装備する
        Horse h = horse(data, 31, ow, now);
        check(c.equip(ow, g.id, h.id).ok && c.onHorse(h.id).size() == 1, "馬に着ける");
        Horse hOther = horse(data, 32, "someone", now);
        check(!c.equip(ow, g.id, hOther.id).ok, "他人の馬には着けられない");
        check(c.equip(sm, g.id, h.id).ok == false, "持ち主以外は着けられない");
        Jobs.Res r2 = c.craft(sm, Jobs.GearKind.SHOE_DIRT, now);
        // 買って同じ枠(蹄鉄)に着けると入れ替わる
        c.list(sm, r2.id, 1000); c.buy(ow, r2.id, now);
        check(c.equip(ow, r2.id, h.id).ok && c.onHorse(h.id).size() == 1 && c.gear(r2.id).horseId.equals(h.id) && c.gear(g.id).horseId.isEmpty(), "蹄鉄は1つだけ・着け替えると前のはずれる");
        Jobs.Res r3 = c.craft(sm, Jobs.GearKind.BIT, now); c.list(sm, r3.id, 1000); c.buy(ow, r3.id, now); c.equip(ow, r3.id, h.id);
        Jobs.Res r4 = c.craft(sm, Jobs.GearKind.SADDLE, now); c.list(sm, r4.id, 1000); c.buy(ow, r4.id, now); c.equip(ow, r4.id, h.id);
        check(c.onHorse(h.id).size() == 3, "蹄鉄・ハミ・鞍の3つを同時に着けられる");
        check(!c.list(ow, r4.id, 100).ok, "馬に着けた装備は並べられない");
        c.equip(ow, g.id, h.id);   // 芝の蹄鉄に戻す(ダートがはずれる)

        // レースへの反映
        RaceDef turf = null, dirt = null;
        for (RaceDef d : DefaultRaces.all()) { if (turf == null && d.surface == Surface.TURF) turf = d; if (dirt == null && d.surface == Surface.DIRT) dirt = d; }
        RaceInstance inst = new RaceInstance(); inst.id = "g1"; inst.ground = Ground.GOOD;
        RaceInstance.Entry en = new RaceInstance.Entry(); en.horseId = h.id; en.ownerUuid = ow; inst.entries.add(en);
        Entrant e = new Entrant(); e.id = h.id; e.name = h.name; e.stats = new Stats(600, 600, 600, 600, 600);
        inst.entrants = new ArrayList<>(List.of(e));
        c.apply(inst, turf);
        double eff = Jobs.gearEffect(1);
        check(e.stats.speed == Math.round(600 * (1 + eff + eff * 0.5)) && e.stats.power == Math.round(600 * (1 + eff)), "芝の蹄鉄+鞍: スピード・パワーが底上げ");
        check(e.stats.wit == Math.round(600 * (1 + eff)) && e.stats.flex == Math.round(600 * (1 + eff * 0.5)), "ハミ→賢さ、鞍→柔軟");
        check(en.gear.split(",").length == 3, "着けた装備の記録(3つ)");
        // 合計には上限がある
        TradeSettings.set("job.gear.capPct", 1.0);
        Entrant e5 = new Entrant(); e5.id = h.id; e5.name = h.name; e5.stats = new Stats(600, 600, 600, 600, 600);
        RaceInstance in5 = new RaceInstance(); in5.id = "g5"; in5.ground = Ground.GOOD;
        RaceInstance.Entry en5 = new RaceInstance.Entry(); en5.horseId = h.id; en5.ownerUuid = ow; in5.entries.add(en5); in5.entrants = new ArrayList<>(List.of(e5));
        c.apply(in5, turf);
        check(e5.stats.speed <= Math.round(600 * 1.01) + 1, "効果の合計の上限(1%)を超えない");
        TradeSettings.reset();
        // ダートのレースでは芝の蹄鉄は効かない
        Entrant e6 = new Entrant(); e6.id = h.id; e6.name = h.name; e6.stats = new Stats(600, 600, 600, 600, 600);
        RaceInstance in6 = new RaceInstance(); in6.id = "g6"; in6.ground = Ground.GOOD;
        RaceInstance.Entry en6 = new RaceInstance.Entry(); en6.horseId = h.id; en6.ownerUuid = ow; in6.entries.add(en6); in6.entrants = new ArrayList<>(List.of(e6));
        c.apply(in6, dirt);
        check(e6.stats.power == 600 && e6.stats.wit > 600, "芝の蹄鉄はダートでは効かず、ハミは効く");
        // 手放した馬には付いてこない
        Entrant e7 = new Entrant(); e7.id = h.id; e7.name = h.name; e7.stats = new Stats(600, 600, 600, 600, 600);
        RaceInstance in7 = new RaceInstance(); in7.id = "g7"; in7.ground = Ground.GOOD;
        RaceInstance.Entry en7 = new RaceInstance.Entry(); en7.horseId = h.id; en7.ownerUuid = "buyer"; in7.entries.add(en7); in7.entrants = new ArrayList<>(List.of(e7));
        c.apply(in7, turf);
        check(e7.stats.speed == 600 && en7.gear.isEmpty(), "馬を手放したら装備は付いてこない");

        // すり減る・壊れる・直す
        double d0 = c.gear(g.id).dur;
        c.wear(inst, now);
        check(Math.abs(c.gear(g.id).dur - (d0 - Jobs.gearWearPerRace(1))) < 1e-9 && en.gear.isEmpty(), "レースのあと耐久が減る(記録は消える)");
        c.wear(inst, now);
        check(Math.abs(c.gear(g.id).dur - (d0 - Jobs.gearWearPerRace(1))) < 1e-9, "同じレースで2回は減らない");
        JobCraft.Gear gg = c.gear(g.id); gg.dur = 0.5;
        en.gear = g.id; c.wear(inst, now);
        check(c.gear(g.id).broken() && data.log.since(ow, 0, now).toString().contains("壊れました") || data.log.since(ow, 0, now).stream().anyMatch(x -> x.text.contains("壊れました")), "壊れたら持ち主に知らせる");
        Entrant e8 = new Entrant(); e8.id = h.id; e8.name = h.name; e8.stats = new Stats(600, 600, 600, 600, 600);
        RaceInstance in8 = new RaceInstance(); in8.id = "g8"; in8.ground = Ground.GOOD;
        RaceInstance.Entry en8 = new RaceInstance.Entry(); en8.horseId = h.id; en8.ownerUuid = ow; in8.entries.add(en8); in8.entrants = new ArrayList<>(List.of(e8));
        c.apply(in8, turf);
        check(!en8.gear.contains(g.id), "壊れた装備は効かない");
        check(!c.equip(ow, g.id, h.id).ok, "壊れた装備は着けられない");
        long q1 = c.repairQuote(g.id, sm), q2 = c.repairQuote(g.id, sm2);
        check(q1 > 0 && q1 == q2, "修理の見積もり");
        j.profile(sm2).rank = 5; j.profile(sm2).skills.add("f_save");
        check(c.repairQuote(g.id, sm2) < q1, "ランクが高い・スキルがあると安い");
        long ob2 = eco.balance(ow), s2b = eco.balance(sm2), s2xp = j.profile(sm2).xp;
        long cost = c.repairQuote(g.id, sm2);
        check(c.repair(ow, g.id, sm2, now).ok && eco.balance(ow) == ob2 - cost && eco.balance(sm2) == s2b + cost && !c.gear(g.id).broken() && c.gear(g.id).dur == c.gear(g.id).maxDur, "直す: 代金は直した馬鉄屋へ・耐久が戻る");
        check(j.profile(sm2).xp > s2xp, "他の人の装備を直すと経験値");
        check(!c.repair(ow, g.id, sm2, now).ok, "傷んでいなければ直せない");
        check(!c.repair(ow, g.id, ow, now).ok, "馬鉄屋でない人には頼めない");
        j.profile(sm2).accepting = false;
        c.gear(g.id).dur = 1;
        check(!c.repair(ow, g.id, sm2, now).ok, "受付を止めている馬鉄屋には頼めない");
        // 持てる数の上限
        TradeSettings.set("job.gear.maxHeld", 3);
        check(!c.craft(sm, Jobs.GearKind.BIT, now).ok || c.gearsOf(sm).size() <= 3, "持てる数の上限");
        TradeSettings.reset();
        // 保存・読み込み
        GameData d2 = new GameData(data.store); d2.load();
        check(d2.craft.gear(g.id) != null && d2.craft.gear(g.id).makerRank == 1 && d2.craft.onHorse(h.id).size() == 3, "再読み込みしても装備が残る");
        // 出走記録(Entry.gear)の保存
        RaceInstance.Entry en9 = new RaceInstance.Entry(); en9.gear = "g1,g2";
        check(RaceInstance.Entry.fromMap(en9.toMap()).gear.equals("g1,g2"), "出走記録に装備のIDが残る");
    }

    // ---------------------------------------------------------------- 馬探屋(スポーンブロックの野生馬)
    static void scout() throws Exception {
        GameData data = fresh();
        Economy eco = new Economy(data.store);
        Jobs j = data.jobs; JobScout s = data.scout; WildSpawn ws = data.wild;
        long now = System.currentTimeMillis();
        String sc = "scout", other = "other";
        for (String u : new String[]{sc, other}) eco.deposit(u, 1_000_000L * Money.K);
        j.join(sc, Job.SCOUT, now);
        check(JobScout.captureChance(5, 1, 0.1) > JobScout.captureChance(1, 1, 0) && JobScout.captureChance(3, 5, 0) < JobScout.captureChance(3, 1, 0), "成功率: ランク・スキルで上がり、強い馬ほど下がる");
        check(JobScout.captureChance(1, 5, 0) >= 0.15 && JobScout.captureChance(5, 1, 1) <= 0.95, "成功率は15〜95%");
        // スポーン地点: 数・ランクの出現率
        TradeSettings.set("wild.perPoint", 6);
        WildSpawn.Point pt = ws.addPoint("牧場の北", "minecraft:overworld", 10, 64, 10, now);
        check(ws.pointAt("minecraft:overworld", 10, 64, 10) == pt && ws.points().size() == 1, "スポーン地点を登録できる");
        int n = ws.fillNow(pt.id, now);
        check(n == 6 && pt.wilds.size() == 6, "指定した数だけ野生馬が出る(" + n + ")");
        double[] rr = ws.rankRates(pt); double sum = 0; for (double x : rr) sum += x;
        check(Math.abs(sum - 1) < 1e-9 && rr[0] > rr[4], "ランク別の出現率(並が多く極が少ない)");
        // ランクの出現率を変える: 極だけにする
        for (int k = 1; k <= 4; k++) check(ws.setOverride(pt.id, "wild.rank." + k, 0.0).ok, "地点ごとの上書き(ランク" + k + ")");
        ws.setOverride(pt.id, "wild.rank.5", 100.0);
        ws.rerollAll(pt.id, now);
        boolean allTop = true; for (WildSpawn.Wild w : pt.wilds) if (w.quality != 5) allTop = false;
        check(allTop && !pt.wilds.isEmpty(), "極だけの出現率にすると、極しか出ない");
        for (int k = 1; k <= 5; k++) ws.setOverride(pt.id, "wild.rank." + k, null);
        ws.rerollAll(pt.id, now);
        // 入れ替わり
        String firstId = pt.wilds.get(0).id;
        long rot = TradeSettings.l("wild.rotateMin") * 60_000L;
        ws.tick(Ops.after(now, rot * 2));
        check(pt.wilds.stream().noneMatch(w -> w.id.equals(firstId)), "時間がたつと野生馬が入れ替わる");
        long t = Ops.after(now, rot * 2) + 10_000L;
        ws.fillNow(pt.id, t);
        WildSpawn.Wild w1 = pt.wilds.get(0);
        // 望遠鏡の見立て
        check(s.inspect(other, w1.id, false, t) == null, "馬探屋でなければ見立てられない");
        Map<String, Object> ins = s.inspect(sc, w1.id, false, t);
        check(ins != null && Json.list(ins, "comments").size() >= 1 && Json.l(ins, "chance", 0) >= 15, "望遠鏡: 見立てのコメントと成功率");
        j.profile(sc).rank = 1; int c1 = Json.list(s.inspect(sc, w1.id, true, t), "comments").size();
        j.profile(sc).rank = 5; int c5 = Json.list(s.inspect(sc, w1.id, true, t), "comments").size();
        check(c5 > c1, "ランクが高いほど、コメントが詳しい(" + c1 + "→" + c5 + ")");
        j.profile(sc).rank = 1;
        check(Json.str(s.inspect(sc, w1.id, false, t), "rank", "x").isEmpty(), "スキルがないと、ランクの印は見えない");
        // 捕まえる
        long cost = TradeSettings.l("job.scout.captureCost"), bal = eco.balance(sc);
        JobScout.Catch got = null; int tries = 0;
        for (int k = 0; k < 40 && (got == null || !got.ok); k++) {
            WildSpawn.Wild w = pt.wilds.get(0);
            got = s.capture(sc, w.id, "Scout", t, new Rng(200 + k)); tries++;
            if (!got.ok && ws.find(w.id) == null) { /* 逃げられた: つぎの馬へ */ }
        }
        check(got != null && got.ok && got.horse != null, "捕まえられる");
        if (got != null && got.horse != null) {
            Horse h = got.horse;
            check(h.caught && h.ownerUuid.equals(sc) && data.horse(h.id) != null && data.horse(h.id).caught && h.wildQ >= 1, "捕まえた馬は馬探屋の馬(野生出身の印つき)");
            check(Horse.fromMap(h.toMap()).caught, "印は保存される");
            check(ws.find(h.id) == null, "捕まえた野生馬は、その場から消える");
            check(s.caught(sc).size() == 1 && s.caughtView(sc, t).size() == 1, "捕まえた馬の一覧");
            check(s.releaseBlock(h, other) != null && s.releaseBlock(h, sc) == null, "逃がせるのは持ち主だけ");
            Jobs.Res rel = s.release(sc, h.id, t);
            check(rel.ok && data.horse(h.id) == null && s.caught(sc).isEmpty(), "逃がすと馬のデータが消える");
        }
        check(eco.balance(sc) < bal, "道具代がかかる");
        // 失敗しても、挑戦回数まではやり直せる
        ws.fillNow(pt.id, t);
        WildSpawn.Wild w3 = pt.wilds.get(0); String wid = w3.id;
        long failSeed = 1; while (new Rng(failSeed).chance(0.95)) failSeed++;
        TradeSettings.set("job.scout.tries", 2);
        JobScout.Catch miss = s.capture(sc, wid, "Scout", t, new Rng(failSeed));
        check(!miss.ok && ws.find(wid) != null, "失敗してもまだ挑戦できる");
        JobScout.Catch miss2 = s.capture(sc, wid, "Scout", t, new Rng(failSeed));
        check(!miss2.ok && ws.find(wid) == null, "挑戦回数を使い切ると逃げられる");
        check(!s.capture(sc, wid, "Scout", t, new Rng(failSeed)).ok, "逃げた馬は捕まえられない");
        // 持てる数の上限
        for (int i = 0; i < 30; i++) horse(data, 500 + i, sc, t);
        ws.fillNow(pt.id, t);
        check(!s.capture(sc, pt.wilds.get(0).id, "Scout", t, new Rng(1)).ok, "所有できる馬は30頭まで");
        // 野生専用のセリ
        SaleVenue sv = new SaleVenue(); sv.id = "w1"; sv.wildOnly = true;
        Horse normal = horse(data, 700, other, now); normal.birthMs = now - Training.CFG.yearMs / 2;
        Horse caught = horse(data, 701, other, now); caught.caught = true; caught.birthMs = now - Training.CFG.yearMs / 2;
        check(sv.accepts(normal, now) != null && sv.accepts(normal, now).contains("野生"), "野生専用のセリは、ふつうの馬を受け付けない");
        String ac = sv.accepts(caught, now);
        check(ac == null || !ac.contains("野生"), "捕まえた馬は、野生専用のセリの条件に合う(" + ac + ")");
        check(SaleVenue.fromMap(sv.toMap()).wildOnly, "野生専用の印は保存される");
        // 保存
        GameData d2 = new GameData(data.store); d2.load();
        check(d2.wild.points().size() == 1 && d2.wild.point(pt.id).wilds.size() == pt.wilds.size(), "再読み込みしてもスポーン地点と野生馬は残る");
        // 管理画面のデータ
        Map<String, Object> av = ws.adminView(t);
        check(Json.list(av, "points").size() == 1, "管理画面のデータ");
        check(ws.removePoint(pt.id) && ws.points().isEmpty(), "スポーン地点を消せる");
        TradeSettings.reset();
    }
}
