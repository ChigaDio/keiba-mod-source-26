package com.keiba.core;

import com.keiba.core.Jobs.*;
import com.keiba.core.TrainPlan.Game;

import java.nio.file.Files;
import java.util.*;

/** ジョブ第10版: 訓練場(ミニゲーム)・装備20種・スキル20種以上・獣医の止血・慈善の検証。 */
public class JobWorldTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        TradeSettings.reset();
        System.out.println("JobWorldTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static GameData fresh() throws Exception {
        TradeSettings.reset(); Ops.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-jw"));
        GameData data = new GameData(store); data.load();
        return data;
    }

    // ---------------------------------------------------------------- ミニゲームごとの難易度設定・制限時間・強制終了
    static void trainDifficulty() throws Exception {
        // 設定キーがぜんぶ「訓練場: ミニゲーム別」にあり、種目ごとに数値が違う
        for (String k : new String[]{"job.train.gate.s", "job.train.mash.s", "job.train.sprint.par", "job.train.posts.pS", "job.train.rhythm.stepMs",
                "job.train.menu.sec", "job.train.eye.sec", "job.train.blend.sec", "job.train.growth.sec", "job.train.care.sec", "job.train.menu.rounds"}) {
            TradeSettings.Def df = TradeSettings.def(k);
            check(df != null && df.group.equals("訓練場: ミニゲーム別"), "設定がある: " + k);
        }
        // 難しい既定: 画面種目は最初から制限時間つき、Sは全問正解が必要
        TradeSettings.reset();
        for (Game g : new Game[]{Game.MENU, Game.EYE, Game.GROWTH, Game.BLEND, Game.CARE}) {
            TrainGames.Session s = TrainGames.start(g, new Rng(3));
            check(s.limitSec > 0, g.label + ": 既定で制限時間がある");
            check(TrainGames.qGrade(g, 0.9) < 4, g.label + ": 1つでもミスするとSにならない");
            check(TrainGames.qGrade(g, 1.0) == 4, g.label + ": 全部できればS");
        }
        check(TrainGames.start(Game.RHYTHM, new Rng(3)).limitSec == 0, "リズムは制限時間なし(速さで難しくする)");
        // 設定を変えると効く
        TradeSettings.set("job.train.menu.rounds", 3);
        check(TrainGames.start(Game.MENU, new Rng(1)).frame().data.get("rounds").equals(3L), "問題数を設定で変えられる");
        TradeSettings.set("job.train.menu.pS", 60);
        check(TrainGames.qGrade(Game.MENU, 0.6) == 4, "Sの線を下げるとミスしてもS");
        TradeSettings.set("job.train.menu.sec", 0);
        check(TrainGames.start(Game.MENU, new Rng(1)).limitSec == 0, "制限時間を0にすると無制限");
        TradeSettings.set("job.train.rhythm.startLen", 6); TradeSettings.set("job.train.rhythm.lenStep", 2); TradeSettings.set("job.train.rhythm.stepMs", 300);
        Map<String, Object> rf = TrainGames.start(Game.RHYTHM, new Rng(2)).frame().data;
        check(rf.get("len").equals(6L) && rf.get("stepMs").equals(300L), "リズム: 合図の数と速さを設定で変えられる: " + rf.get("len") + "," + rf.get("stepMs"));
        TradeSettings.reset();
        // 制限時間: サーバーでも判定(時間切れの報告 / 大幅に遅れた回答は不正解)
        GameData d = fresh(); Economy eco = new Economy(d.store);
        long now = System.currentTimeMillis(); String tr = "wtd";
        eco.deposit(tr, 1_000_000L * Money.K); d.jobs.join(tr, Job.TRAINER, now);
        TradeSettings.set("job.train.cdSec", 0); TradeSettings.set("job.train.daily", 20);
        TradeSettings.set("job.train.menu.sec", 5); TradeSettings.set("job.train.menu.rounds", 3);
        check(d.train.startUi(tr, Game.MENU, now, new Rng(9)).ok, "制限時間つきで始められる");
        Map<String, Object> m1 = d.train.input(tr, "timeout", now + 100);   // 早すぎる「時間切れ」報告は無視
        check(Json.obj(m1, "data").get("q").equals(1L), "早すぎる時間切れは無視される");
        Map<String, Object> m2 = d.train.input(tr, "timeout", now + 5000);
        check(Json.obj(m2, "data").get("q").equals(2L) && "time".equals(Json.str(Json.obj(m2, "data"), "ev", "")), "時間切れで次の問題へ(不正解)");
        Map<String, Object> m3 = d.train.input(tr, "0", now + 5000 + 20000);   // 20秒後の回答は遅すぎ
        check(Json.obj(m3, "data").get("q").equals(3L), "制限を大きく過ぎた回答は不正解にされて進む");
        // 強制終了・ダウン用: 途中かどうか、forgetで消える
        check(d.train.active(tr), "途中の訓練がある");
        d.train.forget(tr);
        check(!d.train.active(tr) && d.train.frameOf(tr) == null, "強制終了で片付く");
        TradeSettings.reset();
    }

    static void run() throws Exception {
        trainDifficulty();
        skills();
        gears();
        grades();
        uiGames();
        trainCenter();
        worldGames();
        vet();
    }

    // ---------------------------------------------------------------- スキル
    static void skills() {
        for (Job j : Job.values()) {
            List<SkillDef> l = Jobs.skillsOf(j);
            check(l.size() >= 20, j.label + "のスキルは20種類以上: " + l.size());
            Set<String> ids = new HashSet<>();
            for (SkillDef s : l) ids.add(s.id);
            check(ids.size() == l.size(), j.label + ": スキルIDの重複なし");
            int maxRank = 0, deep = 0;
            for (SkillDef s : l) {
                if (!s.req.isEmpty()) {
                    SkillDef rq = Jobs.skill(s.req);
                    check(rq != null && rq.job == j, j.label + ":" + s.id + " の前提は同じジョブに実在する(" + s.req + ")");
                    if (rq != null) check(rq.minRank <= s.minRank, s.id + " は前提より低いランクでは覚えられない");
                    deep++;
                }
                check(s.minRank >= 1 && s.minRank <= 5 && s.cost >= 1 && s.cost <= 5, s.id + " のランク・コストが範囲内");
                check(!s.name.isEmpty() && !s.desc.isEmpty(), s.id + " に名前と説明がある");
                maxRank = Math.max(maxRank, s.minRank);
            }
            check(maxRank >= 5, j.label + ": 最上位ランクのスキルがある");
            check(deep >= 5, j.label + ": 段階のあるスキルが5つ以上: " + deep);
            // 前提の循環がない
            for (SkillDef s : l) {
                int n = 0; String cur = s.id;
                while (!Jobs.skill(cur).req.isEmpty() && n++ < 20) cur = Jobs.skill(cur).req;
                check(n < 20, s.id + " の前提が循環していない");
            }
        }
    }

    // ---------------------------------------------------------------- 装備
    static void gears() throws Exception {
        check(GearKind.values().length == 20, "装備は20種類: " + GearKind.values().length);
        Set<String> labels = new HashSet<>();
        for (GearKind k : GearKind.values()) {
            check(labels.add(k.label), k.label + " の名前が重複しない");
            check(!JobCraft.materials(k, false).isEmpty(), k.label + " の材料がある");
            check(k.minRank >= 1 && k.minRank <= 5, k.label + " の必要ランク");
            check(k.slot != null && !k.slot.isEmpty(), k.label + " のスロット");
        }
        long art = 0; for (GearKind k : GearKind.values()) if (k.art()) art++;
        check(art == 2, "お守り・飾りの装備は2種類: " + art);

        GameData d = fresh();
        Economy eco = new Economy(d.store);
        long now = System.currentTimeMillis();
        String sm = "gsm", ow = "gow";
        eco.deposit(sm, 1_000_000L * Money.K);
        d.jobs.join(sm, Job.FARRIER, now);
        Jobs.Res r1 = d.craft.craft(sm, GearKind.BANDAGE, now);
        check(!r1.ok || GearKind.BANDAGE.minRank <= 1, "ランクが足りない装備は作れない: " + r1.msg);
        d.jobs.profile(sm).rank = 5; d.jobs.profile(sm).skills.add("f_art");
        for (GearKind k : GearKind.values()) {
            Jobs.Res r = d.craft.craft(sm, k, now);
            if (!r.ok && r.msg.contains("材料")) continue;   // 材料はマイクラ側で消費する(core では確認しない)
            check(r.ok || r.msg.contains("持てる") || r.msg.contains("お金") || r.msg.contains("足りません"), k.label + " を作れる/理由が出る: " + r.msg);
        }
        check(!d.craft.craft(ow, GearKind.BIT, now).ok, "馬鉄屋でなければ作れない");
    }

    // ---------------------------------------------------------------- 成績
    static void grades() {
        check(TrainGames.gradeOfRatio(1.0) == 4 && TrainGames.gradeOfRatio(0.85) == 3 && TrainGames.gradeOfRatio(0.65) == 2 && TrainGames.gradeOfRatio(0.45) == 1 && TrainGames.gradeOfRatio(0.1) == 0, "割合から成績");
        check(TrainGames.gateGrade(80) >= TrainGames.gateGrade(300), "反応が速いほど成績が良い");
        check(TrainGames.gateGrade(1500) <= 1, "遅すぎる反応は低い成績");
        check(TrainGames.sprintGrade(40, 4000) >= TrainGames.sprintGrade(40, 20000), "速く走るほど成績が良い");
        check(TrainGames.mashGrade(60) >= TrainGames.mashGrade(5), "追った回数が多いほど成績が良い");
        for (int i = 0; i < TrainGames.GRADE.length; i++) check(TrainGames.GRADE[i].length() == 1, "成績の表記");
    }

    // ---------------------------------------------------------------- 画面のミニゲーム
    static void uiGames() {
        for (Game g : Game.values()) {
            if (g.world) continue;
            for (int seed = 1; seed <= 6; seed++) {
                TrainGames.Session s = TrainGames.start(g, new Rng(seed * 31L + g.ordinal()));
                int guard = 0;
                Rng pick = new Rng(seed);
                while (!s.done() && guard++ < 200) {
                    TrainGames.Frame f = s.frame();
                    check(!f.title.isEmpty() || !f.lines.isEmpty(), g.label + " の画面に表示がある");
                    if (f.buttons.isEmpty()) break;
                    s.input(f.buttons.get(pick.nextInt(f.buttons.size())).arg);
                }
                check(s.done(), g.label + " は最後まで遊べる(seed " + seed + ")");
                check(s.grade() >= 0 && s.grade() <= 4, g.label + " の成績が0〜4");
            }
        }
    }

    // ---------------------------------------------------------------- 訓練場(画面の種目)
    static void trainCenter() throws Exception {
        GameData d = fresh();
        Economy eco = new Economy(d.store);
        long now = System.currentTimeMillis();
        String tr = "wtr", jk = "wjk", no = "wno";
        eco.deposit(tr, 1_000_000L * Money.K); eco.deposit(jk, 1_000_000L * Money.K); eco.deposit(no, 1_000_000L * Money.K);
        d.jobs.join(tr, Job.TRAINER, now); d.jobs.join(jk, Job.JOCKEY, now);
        check(d.train.why(no, Game.MENU, now) != null, "ジョブに就いていない人は使えない");
        check(d.train.why(jk, Game.MENU, now) != null, "騎手は調教師の種目を使えない");
        check(d.train.why(tr, Game.MENU, now) == null, "調教師は調教師の種目を使える");

        TradeSettings.set("job.train.cdSec", 0);
        TradeSettings.set("job.train.daily", 3);
        long b0 = eco.balance(tr);
        Jobs.Res st = d.train.startUi(tr, Game.MENU, now, new Rng(5));
        check(st.ok, "画面の種目を始められる: " + st.msg);
        check(eco.balance(tr) == b0 - TradeSettings.l("job.train.fee"), "利用料を払う");
        check(d.train.frameOf(tr) != null, "画面がある");
        int guard = 0; Map<String, Object> last = null;
        while (guard++ < 200) {
            Map<String, Object> fr = d.train.frameOf(tr);
            if (fr == null) break;
            List<Object> bs = Json.list(fr, "buttons");
            if (bs.isEmpty()) break;
            @SuppressWarnings("unchecked") Map<String, Object> b = (Map<String, Object>) bs.get(0);
            last = d.train.input(tr, Json.str(b, "arg", ""), now);
            if (last != null && last.containsKey("result")) break;
        }
        check(last != null && last.containsKey("result"), "終わると成績の文が付く");
        check(d.jobs.profile(tr).trainTotal == 1, "訓練の回数が記録される");
        check(d.train.dailyLeft(tr, now) == 2, "きょうの残り回数が減る: " + d.train.dailyLeft(tr, now));
        check(d.train.session(tr) == null, "終わるとセッションが消える");

        // 経験がたまると能力が上がる
        Profile p = d.jobs.profile(tr);
        int s0 = p.stats.getOrDefault(Game.MENU.stat, 0);
        p.rank = 5;
        for (int i = 0; i < 40; i++) {
            p.trainDay = 0; p.trainCount = 0;
            d.train.finish(tr, Game.MENU, 4, now + i, "");
        }
        check(p.stats.getOrDefault(Game.MENU.stat, 0) > s0, "Sの成績を重ねると能力が上がる: " + s0 + " → " + p.stats.getOrDefault(Game.MENU.stat, 0));
        check(p.stats.getOrDefault(Game.MENU.stat, 0) <= Jobs.statCap(p.rank), "能力は上限を超えない");

        // 1日の回数
        TradeSettings.set("job.train.daily", 2);
        p.trainDay = Jobs.dayKey(now); p.trainCount = 2;
        check(d.train.dailyLeft(tr, now) == 0 && d.train.why(tr, Game.EYE, now) != null, "回数を使い切ると始められない");
        check(!d.train.startUi(tr, Game.EYE, now, new Rng(1)).ok, "回数切れでは払わず断られる");
        // 次の日には戻る
        check(d.train.dailyLeft(tr, now + 26L * 3600_000L) >= 1, "日が変わると回数が戻る");

        // 利用料が足りない
        String poor = "wpoor"; d.jobs.join(poor, Job.TRAINER, now);
        check(!d.train.startUi(poor, Game.CARE, now, new Rng(1)).ok, "利用料が足りないと始められない");

        // 台の登録
        TrainCenter.Site s = d.train.addSite("テスト訓練場", "minecraft:overworld", 100, 64, 100, 1);
        check(d.train.pendingBuilds().size() == 1 && s.wantBuild, "登録すると建築待ちになる");
        d.train.markBuilt(s.id, true);
        check(d.train.pendingBuilds().isEmpty() && d.train.site(s.id).built, "建て終えると建築済みになる");
        check(d.train.removeSite(s.id) && d.train.sites().isEmpty(), "登録を外せる");
        check(d.train.viewOf(tr, now).get("games") != null, "画面用のデータ");
    }

    // ---------------------------------------------------------------- 訓練場(世界の種目)
    static void worldGames() throws Exception {
        GameData d = fresh();
        Economy eco = new Economy(d.store);
        long now = System.currentTimeMillis();
        String jk = "wj1";
        eco.deposit(jk, 1_000_000L * Money.K);
        d.jobs.join(jk, Job.JOCKEY, now);
        TradeSettings.set("job.train.cdSec", 0);
        TrainCenter.Site site = d.train.addSite("世界", "minecraft:overworld", 0, 64, 0, 0);
        d.train.markBuilt(site.id, true);
        TrainPlan.Station gate = null, sprintStart = null, sprintGoal = null, mash = null;
        for (TrainPlan.Station t : TrainPlan.stations()) {
            if (t.kind == TrainPlan.Kind.GATE && gate == null) gate = t;
            if (t.kind == TrainPlan.Kind.SPRINT_START && sprintStart == null) sprintStart = t;
            if (t.kind == TrainPlan.Kind.SPRINT_GOAL && sprintGoal == null) sprintGoal = t;
            if (t.kind == TrainPlan.Kind.MASH && mash == null) mash = t;
        }
        check(gate != null && sprintStart != null && sprintGoal != null && mash != null, "台の配置に世界の種目がそろっている");
        int[] w = TrainCenter.worldOf(site, gate);
        TrainCenter.Hit hit = d.train.stationAt("minecraft:overworld", w[0], w[1], w[2]);
        check(hit != null && hit.station == gate, "座標から台を特定できる");
        check(d.train.stationAt("minecraft:overworld", 9999, 64, 9999) == null, "台でない場所は null");
        check(d.train.stationAt("minecraft:the_nether", w[0], w[1], w[2]) == null, "別のディメンションは別");

        // ゲート反応: 1回目で準備、ランプ前の2回目はフライング
        Jobs.Res a = d.train.gateClick(jk, hit, now, new Rng(3));
        check(a.ok, "ゲート: 準備できる: " + a.msg);
        Jobs.Res fly = d.train.gateClick(jk, hit, now + 10, new Rng(3));
        check(fly.id.equals("fly") || !fly.ok || fly.msg.contains("フライング"), "ランプ前に押すとフライング: " + fly.msg + "/" + fly.id);
        // ランプが点くのを待って押す
        long t = now + 100_000L;
        d.train.gateClick(jk, hit, t, new Rng(4));
        List<TrainCenter.Event> ev = new ArrayList<>();
        for (int i = 1; i <= 40 && ev.stream().noneMatch(e -> e.lamp); i++) ev = d.train.tick(t + i * 500L);
        check(ev.stream().anyMatch(e -> e.lamp) || d.train.lampOn(hit), "待つとランプが点く");
        Jobs.Res go = d.train.gateClick(jk, hit, t + 20_000L + 150, new Rng(4));
        check(go.ok || go.msg.length() > 0, "ランプのあとに押すと結果が返る: " + go.msg);

        // 坂路ダッシュ
        TradeSettings.set("job.train.daily", 20);
        TrainCenter.Hit hs = d.train.stationAt("minecraft:overworld", TrainCenter.worldOf(site, sprintStart)[0], TrainCenter.worldOf(site, sprintStart)[1], TrainCenter.worldOf(site, sprintStart)[2]);
        TrainCenter.Hit hg = d.train.stationAt("minecraft:overworld", TrainCenter.worldOf(site, sprintGoal)[0], TrainCenter.worldOf(site, sprintGoal)[1], TrainCenter.worldOf(site, sprintGoal)[2]);
        long t2 = now + 300_000L;
        check(d.train.sprintStart(jk, hs, t2).ok, "坂路: スタートできる");
        Jobs.Res goal = d.train.sprintGoal(jk, hg, t2 + 6000);
        check(goal.ok, "坂路: ゴールで成績が付く: " + goal.msg);
        check(!d.train.sprintGoal(jk, hg, t2 + 7000).ok, "スタートせずにゴールしても成績にならない");

        // 追い比べ
        TrainCenter.Hit hm = d.train.stationAt("minecraft:overworld", TrainCenter.worldOf(site, mash)[0], TrainCenter.worldOf(site, mash)[1], TrainCenter.worldOf(site, mash)[2]);
        long t3 = now + 600_000L;
        Jobs.Res m0 = d.train.mashClick(jk, hm, t3);
        check(m0.ok, "追い比べ: はじめられる: " + m0.msg);
        for (int i = 1; i <= 30; i++) d.train.mashClick(jk, hm, t3 + i * 200L);
        d.train.tick(t3 + (TradeSettings.l("job.train.mash.sec") + 2) * 1000L);
        check(d.jobs.profile(jk).trainTotal >= 2, "世界の種目も訓練の回数に入る: " + d.jobs.profile(jk).trainTotal);
        d.train.forget(jk);
        modernGames(d, jk, site, sprintStart, sprintGoal, now + 2_000_000L);
    }

    /** 専用画面になった種目(ゲート反応・追い比べ)・坂路の障害物と成績の付け直し・結果データ。 */
    static void modernGames(GameData d, String jk, TrainCenter.Site site, TrainPlan.Station sprintStart, TrainPlan.Station sprintGoal, long t) {
        TradeSettings.set("job.train.daily", 40); TradeSettings.set("job.train.cdSec", 0);
        // ゲート反応: 画面で測る
        Jobs.Res gb = d.train.gateBegin(jk, t, new Rng(9));
        check(gb.ok && gb.id.split(",").length == TradeSettings.i("job.train.gate.tries"), "ゲート: 待ち時間が回数ぶん届く: " + gb.id);
        for (String x : gb.id.split(",")) { long v = Long.parseLong(x); check(v >= TradeSettings.i("job.train.gate.minMs") && v <= TradeSettings.i("job.train.gate.maxMs"), "ゲート: 待ち時間は範囲内 " + v); }
        int n = (int) gb.n; long[] ms = new long[n]; long total = 0;
        for (int i = 0; i < n; i++) { ms[i] = 220; total += Long.parseLong(gb.id.split(",")[i]) + 220; }
        Jobs.Res bad = d.train.gateReport(jk, ms.clone(), t + 100);   // 実際の時間が足りない報告は無効
        check(!bad.ok, "ゲート: 時間が合わない報告は弾く");
        gb = d.train.gateBegin(jk, t + 1000, new Rng(9));
        total = 0; for (int i = 0; i < n; i++) total += Long.parseLong(gb.id.split(",")[i]) + 300;
        Jobs.Res gr = d.train.gateReport(jk, ms.clone(), t + 1000 + total + 800);
        check(gr.ok, "ゲート: 正しい報告は通る: " + gr.msg);
        Map<String, Object> res = d.train.takeResult(jk);
        check(res != null && "GATE".equals(res.get("game")) && Json.l(res, "grade", -1) >= 3, "ゲート: 220msの平均はA以上: " + res);
        check(d.train.takeResult(jk) == null, "結果は1回取り出すと消える");
        check(TrainGames.gateGradeAll(new long[]{0, 0, 0}) == 0, "ゲート: 全部ミスはD");
        check(TrainGames.gateGradeAll(new long[]{200, 0, 250}) < TrainGames.gateGradeAll(new long[]{200, 220, 250}), "ゲート: ミスがあると下がる");
        // 追い比べ: 画面で数える
        TradeSettings.set("job.train.mash.sec", 10);
        Jobs.Res mb = d.train.mashBegin(jk, t + 50_000L);
        check(mb.ok && mb.n == 10, "追い比べ: 制限時間が届く");
        check(!d.train.mashReport(jk, 50, t + 50_000L + 3000).ok, "追い比べ: 時間が足りない報告は弾く");
        d.train.mashBegin(jk, t + 60_000L);
        Jobs.Res mr = d.train.mashReport(jk, 100000, t + 60_000L + 10_500);
        res = d.train.takeResult(jk);
        check(mr.ok && res != null, "追い比べ: 通る");
        check(res != null && res.get("extra").toString().equals((int) (10 * TradeSettings.get("job.train.mash.cps")) + "回"), "追い比べ: 回数は1秒の上限で頭打ち: " + (res == null ? "" : res.get("extra")));
        // 坂路: 成績の付け直し(基準の速さで走り切ればS、障害物にぶつかって遅いと下がる)
        double dist = TrainPlan.dist(sprintStart, sprintGoal), par = TradeSettings.get("job.train.sprint.par");
        long ideal = (long) (dist / par * 1000);
        check(TrainGames.sprintGrade(dist, ideal) == 4, "坂路: 基準の速さでS");
        check(TrainGames.sprintGrade(dist, (long) (ideal / ((TradeSettings.get("job.train.sprint.rA") / 100.0 + 1) / 2))) == 3, "坂路: 少し遅いとA");
        check(TrainGames.sprintGrade(dist, (long) (ideal / ((TradeSettings.get("job.train.sprint.rB") + TradeSettings.get("job.train.sprint.rA")) / 200.0)) ) == 2, "坂路: もう少し遅いとB");
        check(TrainGames.sprintGrade(dist, (long) (ideal / ((TradeSettings.get("job.train.sprint.rC") + TradeSettings.get("job.train.sprint.rB")) / 200.0)) ) == 1, "坂路: さらに遅いとC");
        check(TrainGames.sprintGrade(dist, ideal * 3) == 0, "坂路: とても遅いとD");
        check(TrainGames.sprintGrade(dist, (long) (dist / 5.6 * 1000)) == 4, "坂路: ふつうのダッシュ(約5.6ブロック/秒)でSに届く(以前はCが上限だった)");
        // 障害物の位置: 数・間隔・範囲
        Set<Integer> counts = new HashSet<>();
        for (int s = 0; s < 40; s++) {
            List<int[]> sp = TrainCenter.hurdleSpots(sprintStart, sprintGoal, new Rng(s));
            counts.add(sp.size());
            check(sp.size() <= TradeSettings.i("job.train.sprint.hurdles") && sp.size() >= 2, "障害物: 数は範囲内 " + sp.size());
            int prev = -99;
            for (int[] h : sp) { check(h[1] >= sprintStart.w + 4 && h[1] <= sprintGoal.w - 4, "障害物: スタート・ゴールの近くには置かない " + h[1]); check(h[1] - prev >= 3, "障害物: 3ブロック以上あける"); check(h[0] == sprintStart.u, "障害物: 自分のレーン"); prev = h[1]; }
        }
        { List<int[]> a1 = TrainCenter.hurdleSpots(sprintStart, sprintGoal, new Rng(1)), a2 = TrainCenter.hurdleSpots(sprintStart, sprintGoal, new Rng(1));
          boolean same = a1.size() == a2.size(); for (int i = 0; same && i < a1.size(); i++) same = Arrays.equals(a1.get(i), a2.get(i));
          check(same, "障害物: 同じ種なら同じ配置"); }
        check(counts.size() >= 2, "障害物: 数が毎回かわる " + counts);
        TradeSettings.set("job.train.sprint.hurdles", 0);
        check(TrainCenter.hurdleSpots(sprintStart, sprintGoal, new Rng(1)).isEmpty(), "障害物: 0にすると出ない");
        TradeSettings.set("job.train.sprint.hurdles", 6);
        // 走っている最中の一覧
        int[] ws = TrainCenter.worldOf(site, sprintStart);
        TrainCenter.Hit hs = d.train.stationAt("minecraft:overworld", ws[0], ws[1], ws[2]);
        check(d.train.sprintStart(jk, hs, t + 100_000L).ok, "坂路: スタートできる");
        check(d.train.sprinting(jk) && d.train.runs().stream().anyMatch(r -> r.uuid.equals(jk) && r.game == TrainPlan.Game.SPRINT), "坂路: 走っている人の一覧に出る");
        d.train.cancelSprint(jk);
        check(!d.train.sprinting(jk), "坂路: やめられる");
        d.train.hurdleKeys(Arrays.asList("a|1|2|3", "b|4|5|6"));
        check(d.train.hurdleKeys().size() == 2 && d.train.hurdleKeys().contains("b|4|5|6"), "障害物の場所が保存される");
        d.train.hurdleKeys(new ArrayList<String>());
        check(d.train.hurdleKeys().isEmpty(), "障害物の保存を空にできる");
        // 画面ゲームの構造化データ(専用画面が絵にするため)
        for (TrainPlan.Game gm : TrainPlan.Game.values()) {
            if (gm.world) continue;
            TrainGames.Session s = TrainGames.start(gm, new Rng(77));
            Map<String, Object> f = s.frame().toMap();
            check(gm.name().equals(f.get("game")), gm + ": 画面データに種目名がある");
            Map<String, Object> dt = Json.obj(f, "data");
            check(!dt.isEmpty() && dt.containsKey("evN"), gm + ": 画面データがある");
        }
    }

    // ---------------------------------------------------------------- 獣医
    static void vet() throws Exception {
        GameData d = fresh();
        Economy eco = new Economy(d.store);
        long now = System.currentTimeMillis();
        String vt = "wv", pt = "wp", vt2 = "wv2";
        eco.deposit(vt, 1_000_000L * Money.K); eco.deposit(vt2, 1_000_000L * Money.K); eco.deposit(pt, 1_000_000L * Money.K);
        d.jobs.join(vt, Job.VET, now); d.jobs.join(vt2, Job.VET, now);
        d.downs.start(pt, "患者", "minecraft:overworld", 0, 64, 0, now);
        check(!d.downs.canRevive(pt, pt).ok, "自分は治せない");
        Jobs.Res s0 = d.downs.stabilize(vt, pt);
        check(s0.ok && s0.n == 0, "スキルなしの止血は延びない");
        long rem0 = d.downs.remainingSec(pt, now);
        d.downs.remove(pt);
        d.jobs.profile(vt).rank = 5; d.jobs.profile(vt).skills.add("v_stab1");
        Jobs.SkillDef sd = Jobs.skill("v_stab1");
        if (sd != null && sd.tags.containsKey("stab")) {
            d.downs.start(pt, "患者", "minecraft:overworld", 0, 64, 0, now);
            long before = d.downs.remainingSec(pt, now);
            Jobs.Res s1 = d.downs.stabilize(vt, pt);
            long after = d.downs.remainingSec(pt, now);
            check(s1.ok && s1.n > 0 && after == before + s1.n, "止血のスキルで残り時間が延びる(" + before + " → " + after + ")");
            Jobs.Res s2 = d.downs.stabilize(vt, pt);
            check(s2.ok && s2.n == 0 && d.downs.remainingSec(pt, now) == after, "止血は1回の倒れで1度だけ");
            d.downs.remove(pt);
        } else check(false, "止血のスキル(stab)がある");
        check(rem0 > 0, "ダウンの残り時間がある");

        // 慈善: 医療費なし
        d.downs.start(pt, "患者", "minecraft:overworld", 0, 64, 0, now);
        long vb = eco.balance(vt2), pb = eco.balance(pt);
        d.downs.revive(vt2, pt, now);
        check(eco.balance(pt) < pb && eco.balance(vt2) > vb, "ふつうは医療費を払う");
        Jobs.SkillDef ch = Jobs.skill("v_charity");
        if (ch != null) {
            d.jobs.profile(vt).skills.add("v_charity");
            d.downs.start(pt, "患者", "minecraft:overworld", 0, 64, 0, now);
            long vb2 = eco.balance(vt), pb2 = eco.balance(pt);
            d.downs.revive(vt, pt, now);
            check(eco.balance(pt) == pb2 && eco.balance(vt) == vb2, "慈善のスキルなら医療費は取らない");
        } else check(false, "慈善のスキル(v_charity)がある");

        // スキルのリセット
        Profile p = d.jobs.profile(vt);
        p.points = 0; int have = p.skills.size();
        eco.deposit(vt, 1_000_000L * Money.K);
        Jobs.Res rs = d.jobs.resetSkills(vt);
        check(rs.ok && p.skills.isEmpty() && p.points > 0, "スキルをリセットするとポイントが戻る: " + rs.msg + " (" + have + "個)");
        check(!d.jobs.resetSkills(vt).ok, "覚えていなければリセットできない");
    }
}
