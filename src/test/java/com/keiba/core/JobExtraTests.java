package com.keiba.core;

import com.keiba.core.Enums.*;
import com.keiba.core.Jobs.*;

import java.nio.file.Files;
import java.util.*;

/** ジョブ第4弾: 施設・ジョブフェス・依頼ボードの拡張(指名・継続注文・血統探し・NPC依頼・信用)の検証。 */
public class JobExtraTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        TradeSettings.reset();
        System.out.println("JobExtraTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static GameData fresh() throws Exception {
        TradeSettings.reset(); Ops.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-jx"));
        GameData data = new GameData(store); data.load();
        return data;
    }

    static Horse horse(GameData data, int seed, String owner, long now) {
        Horse h = StarterHorses.foal(seed, Sex.COLT, now - 3 * Training.CFG.yearMs, "x-h" + seed, data.skills);
        h.ownerUuid = owner; h.ownerName = owner; data.saveHorse(h);
        return h;
    }

    static void run() throws Exception {
        facility();
        fair();
        target();
        standing();
        hunt();
        npc();
        forgeBonus();
    }

    static void fund(GameData d, long amt, String... us) { Economy e = new Economy(d.store); for (String u : us) e.deposit(u, amt); }

    // ---------------------------------------------------------------- 施設
    static void facility() throws Exception {
        GameData d = fresh();
        Economy eco = new Economy(d.store);
        long now = System.currentTimeMillis();
        String sm = "fa", sc = "fs", tr = "ft", jk = "fj", vt = "fv";
        fund(d, 1_000_000L * Money.K, sm, sc, tr, jk, vt);
        d.jobs.join(sm, Job.FARRIER, now); d.jobs.join(sc, Job.SCOUT, now); d.jobs.join(tr, Job.TRAINER, now); d.jobs.join(jk, Job.JOCKEY, now); d.jobs.join(vt, Job.VET, now);
        check(d.fac.level(sm, Job.FARRIER) == 0 && d.fac.levelNow(sm) == 0, "施設は、はじめレベル0");
        check(!d.fac.upgrade(sm, Job.SCOUT, now).ok, "就いていないジョブの施設は強化できない");
        long b0 = eco.balance(sm);
        Jobs.Res u1 = d.fac.upgrade(sm, Job.FARRIER, now);
        check(u1.ok && d.fac.level(sm, Job.FARRIER) == 1 && eco.balance(sm) == b0 - JobFacility.costFor(1), "鍛冶場Lv1: 費用を払う " + u1.msg);
        Jobs.Res u2 = d.fac.upgrade(sm, Job.FARRIER, now);
        check(!u2.ok && u2.msg.contains("ランク2"), "Lv2にはランク2が必要: " + u2.msg);
        d.jobs.profile(sm).rank = 2;
        check(d.fac.upgrade(sm, Job.FARRIER, now).ok && d.fac.level(sm, Job.FARRIER) == 2, "ランクが足りればLv2");
        check(JobFacility.costFor(2) == Math.round(JobFacility.costFor(1) * TradeSettings.get("job.fac.costMul")), "費用は倍率で増える");
        TradeSettings.set("job.fac.maxLevel", 2);
        check(!d.fac.upgrade(sm, Job.FARRIER, now).ok && d.fac.level(sm, Job.FARRIER) == 2, "最大レベルは設定で変えられる");
        TradeSettings.set("job.fac.maxLevel", 1);
        check(d.fac.level(sm, Job.FARRIER) == 1, "最大レベルを下げると、効果もその範囲に収まる");
        TradeSettings.reset();
        // 鍛冶場: 加工代・耐久
        long c0 = eco.balance(sm);
        Jobs.Res g = d.craft.craft(sm, Jobs.GearKind.BIT, now);
        long paid = c0 - eco.balance(sm);
        long plain = Jobs.gearCraftCost(d.jobs.profile(sm).rank);
        check(g.ok && paid == Math.round(plain * JobFacility.craftCostMul(2)) && paid < plain, "鍛冶場: 加工代が安くなる(" + paid + " < " + plain + ")");
        JobCraft.Gear gg = d.craft.gear(g.id);
        check(gg.maxDur == Math.round(Jobs.gearMaxDurability(2, false) * JobFacility.durMul(2)) && gg.maxDur > Jobs.gearMaxDurability(2, false), "鍛冶場: 装備が長持ち");
        // 捕獲小屋: 道具代・持てる数
        TradeSettings.set("job.fac.scout.cdPct", 10);
        d.jobs.profile(sc).rank = 3;
        long cap0 = d.scout.captureCost(sc, now);
        for (int i = 0; i < 3; i++) d.fac.upgrade(sc, Job.SCOUT, now);
        check(d.fac.level(sc, Job.SCOUT) == 3, "捕獲小屋Lv3");
        check(d.scout.captureCost(sc, now) < cap0 && d.scout.capacity(sc) == 31, "捕獲小屋: 道具代が安く、持てる数が増える(" + cap0 + "→" + d.scout.captureCost(sc, now) + ")");
        TradeSettings.reset();
        check(JobFacility.scoutKeepAdd(3) == 1 && JobFacility.scoutKeepAdd(4) == 2, "捕獲小屋: 2レベルごとに持てる数+1");
        // 調教コース・騎乗練習場・診療所
        d.jobs.profile(tr).rank = 2; d.fac.upgrade(tr, Job.TRAINER, now); d.fac.upgrade(tr, Job.TRAINER, now);
        check(d.jobs.trainerCapOf(tr, 2) == Jobs.trainerCap(2) + 2 && d.jobs.trainerFor(tr).mul > 1.05, "調教コース: 預かれる頭数と調教の効き");
        double vs0 = d.jobs.reviveSecondsOf(vt, false, now);
        d.fac.upgrade(vt, Job.VET, now);
        check(d.jobs.reviveSecondsOf(vt, false, now) < vs0, "診療所: 蘇生が速い");
        d.fac.upgrade(jk, Job.JOCKEY, now);
        check(d.fac.level(jk, Job.JOCKEY) == 1 && JobFacility.jockeyFxMul(1) > 1, "騎乗練習場");
        // 画面用・保存
        List<Object> vw = d.fac.viewOf(sm);
        check(vw.size() == 1 && Json.l((Map<String, Object>) vw.get(0), "level", -1) == 2 && ((Map<String, Object>) vw.get(0)).get("nextCost") != null, "画面用の表示");
        GameData d2 = new GameData(d.store); d2.load();
        check(d2.fac.level(sm, Job.FARRIER) == 2 || d2.fac.level(sm, Job.FARRIER) == 1, "施設は保存される");
        check(d2.fac.level(sc, Job.SCOUT) == 3 && d2.fac.level(tr, Job.TRAINER) == 2, "再読み込みしても残る");
        d.jobs.leave(sm, now);
        check(d.fac.level(sm, Job.FARRIER) == 2 && d.fac.levelNow(sm) == 0, "ジョブを辞めても施設は残るが、効果は働いているときだけ");
    }

    // ---------------------------------------------------------------- ジョブフェス
    static void fair() throws Exception {
        GameData d = fresh();
        Economy eco = new Economy(d.store);
        long t0 = 1_800_000_000_000L;
        String a = "ra", b = "rb", c = "rc", o = "ro";
        fund(d, 1_000_000L * Money.K, a, b, c, o);
        d.jobs.join(a, Job.SCOUT, t0); d.jobs.join(b, Job.SCOUT, t0); d.jobs.join(c, Job.SCOUT, t0); d.jobs.join(o, Job.JOCKEY, t0);
        TradeSettings.set("job.xp.dayCap", 100000);
        check(!d.fair.active(Job.SCOUT, t0) && d.fair.scoutCdMul(t0) == 1.0 && d.fair.xpMul(Job.SCOUT, t0) == 1.0, "開催していないときは効果なし");
        long x0 = d.jobs.profile(a).xp;
        d.jobs.addXp(a, 10, t0);
        check(d.jobs.profile(a).xp == x0 + 10, "フェス外は経験値そのまま");
        // 自動開催(ジョブごとにずれて始まる)
        TradeSettings.set("job.fair.everyMin", 60); TradeSettings.set("job.fair.durMin", 30);
        d.fair.tick(t0);
        check(!d.fair.active(Job.SCOUT, t0), "はじめて動いたときは、まだ始まらない");
        long every = 60 * 60_000L;
        d.fair.tick(t0 + every / 2);
        int started = 0; for (JobFair.Kind k : JobFair.Kind.values()) if (d.fair.active(k.job, t0 + every / 2)) started++;
        check(started >= 1 && started < JobFair.Kind.values().length, "ジョブごとに、ずれて始まる(" + started + "種類)");
        Set<JobFair.Kind> seen = new HashSet<>();
        for (long t = t0 + every / 2; t <= t0 + every; t += 60_000L) { d.fair.tick(t); for (JobFair.Kind k : JobFair.Kind.values()) if (d.fair.active(k.job, t)) seen.add(k); }
        check(seen.size() == JobFair.Kind.values().length, "1周のうちに全部が開く(" + seen.size() + "種類)");
        long tEnd = t0 + every + 1000;
        d.fair.tick(tEnd);
        check(!d.fair.active(Job.SCOUT, tEnd), "時間が来たら閉じる");
        // 手動開催・ポイント・表彰
        d.fair.tick(tEnd);
        TradeSettings.set("job.fair.on", 0);
        d.fair.tick(tEnd + every * 5);
        long tn = tEnd + every * 6;
        check(d.fair.startNow(JobFair.Kind.HERD, tn).ok && !d.fair.startNow(JobFair.Kind.HERD, tn).ok, "管理人: 強制開催(二重には開かない)");
        check(d.fair.active(Job.SCOUT, tn) && d.fair.scoutCdMul(tn) < 1 && d.fair.scoutCapAdd(tn) > 0 && d.fair.scoutRankAdd(tn) > 0, "野生馬の群れ: 効果が効く");
        long xa = d.jobs.profile(a).xp;
        d.jobs.addXp(a, 40, tn); d.jobs.addXp(b, 30, tn); d.jobs.addXp(c, 5, tn);
        check(d.jobs.profile(a).xp == xa + 60, "期間中は経験値+50%(40→60)");
        Map<String, Object> v = d.fair.viewOf(a, tn);
        List<Object> act = Json.list(v, "active");
        check(act.size() == 1 && Json.l((Map<String, Object>) act.get(0), "my", 0) == 40 && Json.l((Map<String, Object>) act.get(0), "myRank", 0) == 1 && Json.b((Map<String, Object>) act.get(0), "mine", false), "画面用: 自分のポイントと順位(元の量で数える)");
        check(Json.list(d.fair.viewOf(o, tn), "active").size() == 1 && !Json.b((Map<String, Object>) Json.list(d.fair.viewOf(o, tn), "active").get(0), "mine", true), "他のジョブの人にも開催は見える(自分向けではない)");
        d.jobs.addXp(o, 50, tn);   // 騎手の活動は、野生馬の群れには入らない
        long ba = eco.balance(a), bb = eco.balance(b), bc = eco.balance(c);
        check(d.fair.stopNow(JobFair.Kind.HERD, tn + 60_000).ok && !d.fair.stopNow(JobFair.Kind.HERD, tn + 60_000).ok, "管理人: 途中で締める");
        long join = TradeSettings.l("job.fair.joinPrize");
        check(eco.balance(a) == ba + TradeSettings.l("job.fair.prize1") + join, "1位: 賞金+参加賞");
        check(eco.balance(b) == bb + TradeSettings.l("job.fair.prize2") + join, "2位: 賞金+参加賞");
        check(eco.balance(c) == bc + join, "最低ポイント(20)に届かなければ参加賞だけ");
        check(!d.fair.active(Job.SCOUT, tn + 61_000) && d.fair.scoutCdMul(tn + 61_000) == 1.0, "締めると効果が消える");
        List<Object> rec = Json.list(d.fair.viewOf(a, tn + 120_000), "recent");
        check(!rec.isEmpty() && "HERD".equals(Json.str((Map<String, Object>) rec.get(0), "kind", "")) && Json.list((Map<String, Object>) rec.get(0), "results").size() == 3, "最近の結果に残る(参加3人)");
        // 保存
        d.fair.startNow(JobFair.Kind.FORGE, tn + 200_000); d.fair.score("sx", Job.FARRIER, 7, tn + 200_001);
        GameData d2 = new GameData(d.store); d2.load();
        check(d2.fair.active(Job.FARRIER, tn + 300_000) && Json.list(d2.fair.viewOf("sx", tn + 300_000), "active").size() == 1 && !Json.list(d2.fair.viewOf("a", tn), "recent").isEmpty(), "フェスの状態と履歴は保存される");
        // 各フェスの効果
        long t2 = tn + 400_000;
        d.fair.startNow(JobFair.Kind.TRAIN, t2); d.fair.startNow(JobFair.Kind.TRIAL, t2); d.fair.startNow(JobFair.Kind.RESCUE, t2);
        check(d.fair.trainGainMul(t2) > 1 && d.fair.trialFxMul(t2) > 1 && d.fair.rescueSecMul(t2) < 1 && d.fair.rescueHpAdd(t2) > 0 && d.fair.forgeCostMul(t2) < 1 && d.fair.forgeDurMul(t2) > 1, "5種類のフェスの効果");
        d.jobs.join("tt", Job.TRAINER, t2); fund(d, Money.K, "tt");
        check(d.jobs.trainerFor("tt", t2).mul > d.jobs.trainerFor("tt", 0).mul, "調教強化週間: 調教の効きが上がる");
        TradeSettings.set("job.fair.on", 1);
        TradeSettings.reset();
    }

    // ---------------------------------------------------------------- 指名
    @SuppressWarnings("unchecked")
    static void target() throws Exception {
        GameData d = fresh();
        Economy eco = new Economy(d.store);
        long now = System.currentTimeMillis();
        String own = "to", s1 = "t1", s2 = "t2", sm = "tsm";
        fund(d, 1_000_000L * Money.K, own, s1, s2, sm);
        d.jobs.join(s1, Job.SCOUT, now); d.jobs.join(s2, Job.SCOUT, now); d.jobs.join(sm, Job.FARRIER, now);
        Horse h = horse(d, 81, own, now);
        JobBoard.Spec sp = new JobBoard.Spec(); sp.type = JobBoard.Type.APPRAISE; sp.horseId = h.id; sp.reward = 50_000_000L; sp.target = own;
        check(!d.board.post(own, sp, now).ok, "自分は指名できない");
        sp.target = sm;
        check(!d.board.post(own, sp, now).ok, "別のジョブの人は指名できない");
        sp.target = "nobody";
        check(!d.board.post(own, sp, now).ok, "ジョブに就いていない人は指名できない");
        sp.target = s1;
        Jobs.Res p = d.board.post(own, sp, now);
        check(p.ok, "指名の依頼を出せる " + p.msg);
        check(Json.list(d.board.viewOf(s2, now), "open").isEmpty() && Json.list(d.board.viewOf(s1, now), "open").size() == 1, "指名された人にだけ見える");
        Map<String, Object> v = (Map<String, Object>) Json.list(d.board.viewOf(s1, now), "open").get(0);
        check(Json.b(v, "toMe", false) && Json.b(v, "canTake", false), "指名された人には「あなたへ」と出る");
        check(!d.board.fulfillAppraise(s2, p.id, now).ok && d.board.fulfillAppraise(s2, p.id, now).msg.contains("指名"), "他の馬探屋は引き受けられない");
        check(d.log.since(s1, 0, now).stream().anyMatch(x -> x.text.contains("指名")), "指名された人にお知らせ");
        long rep0 = d.jobs.profile(s1).rep;
        check(d.board.fulfillAppraise(s1, p.id, now).ok && d.jobs.profile(s1).rep == rep0 + TradeSettings.l("job.board.rep.perDone"), "指名の人は引き受けられる・信用が増える");
        List<Object> cands = d.board.candidates(Job.SCOUT, own);
        check(cands.size() == 2 && Json.l((Map<String, Object>) cands.get(0), "rep", 0) >= Json.l((Map<String, Object>) cands.get(1), "rep", 0) && Json.str((Map<String, Object>) cands.get(0), "name", "").length() > 0, "名指しできる人の一覧(信用の高い順)");
        check(d.board.candidates(Job.SCOUT, s1).size() == 1, "自分は一覧に出ない");
    }

    // ---------------------------------------------------------------- 継続注文
    @SuppressWarnings("unchecked")
    static void standing() throws Exception {
        GameData d = fresh();
        Economy eco = new Economy(d.store);
        long t0 = System.currentTimeMillis();
        String own = "so", sm = "ssm";
        fund(d, 1_000_000L * Money.K, own, sm);
        d.jobs.join(sm, Job.FARRIER, t0);
        long rw = 50_000_000L;
        JobBoard.Spec sp = new JobBoard.Spec(); sp.type = JobBoard.Type.GEAR; sp.kind = "BIT"; sp.reward = rw; sp.times = 3;
        long b0 = eco.balance(own);
        Jobs.Res p = d.board.post(own, sp, t0);
        check(p.ok && eco.balance(own) == b0 - 3 * rw, "継続注文: 回数ぶんの報酬を先に預かる " + p.msg);
        Map<String, Object> bv = d.board.viewOf(own, t0);
        check(Json.list(bv, "standing").size() == 1 && Json.list(bv, "mine").size() == 1, "1件目がすぐ出る");
        Map<String, Object> st = (Map<String, Object>) Json.list(bv, "standing").get(0);
        check(Json.l(st, "remaining", 0) == 2 && Json.l(st, "escrow", 0) == 2 * rw, "残り2回・預かり2回ぶん");
        // 同時に出せる数
        TradeSettings.set("job.board.stand.maxOpen", 1);
        check(!d.board.post(own, sp, t0).ok, "継続注文の同時数の上限");
        TradeSettings.set("job.board.stand.maxOpen", 2);
        sp.reward = 1; check(!d.board.post(own, sp, t0).ok, "継続注文も報酬の下限がある");
        sp.reward = rw;
        // 回数の上限
        sp.times = 500;
        long b1 = eco.balance(own);
        Jobs.Res big = d.board.post(own, sp, t0);
        check(big.ok && b1 - eco.balance(own) == TradeSettings.l("job.board.stand.maxTimes") * rw, "回数は上限に収まる");
        d.board.cancelStanding(own, big.id, t0);
        // 1件目を納品 → 次は間隔があくまで出ない
        Jobs.Res g = d.craft.craft(sm, Jobs.GearKind.BIT, t0);
        String rid = Json.str((Map<String, Object>) Json.list(bv, "mine").get(0), "id", "");
        check(d.board.fulfillGear(sm, rid, g.id, t0).ok, "継続注文の1件目を納品");
        d.board.tick(t0 + 60_000);
        check(Json.list(d.board.viewOf(own, t0 + 60_000), "mine").stream().filter(x -> "OPEN".equals(Json.str((Map<String, Object>) x, "state", ""))).count() == 0, "間隔があくまで次は出ない");
        long every = TradeSettings.l("job.board.stand.everyMin") * 60_000L;
        d.board.tick(t0 + every + 1000);
        long open = Json.list(d.board.viewOf(own, t0 + every + 1000), "mine").stream().filter(x -> "OPEN".equals(Json.str((Map<String, Object>) x, "state", ""))).count();
        check(open == 1 && Json.l((Map<String, Object>) Json.list(d.board.viewOf(own, t0 + every + 1000), "standing").get(0), "remaining", 0) == 1, "間隔があくと2件目が出る");
        // やめる: 出ている依頼と残りが返る
        long b2 = eco.balance(own);
        Jobs.Res c = d.board.cancelStanding(own, p.id, t0 + every + 2000);
        check(c.ok && eco.balance(own) == b2 + 2 * rw, "やめると、出ている分と残りが返る(2回ぶん)");
        check(!d.board.cancelStanding(own, p.id, t0).ok && !d.board.cancelStanding("x", p.id, t0).ok, "やめた注文・他人の注文は操作できない");
        // 期限切れが続くと終わる(返金)
        sp.times = 3; sp.kind = "SADDLE";
        long b3 = eco.balance(own);
        Jobs.Res p2 = d.board.post(own, sp, t0);
        long exp = TradeSettings.l("job.board.expireHours") * 3_600_000L;
        long t = t0;
        for (int i = 0; i < 3; i++) { t += exp + every + 1000; d.board.tick(t); d.board.tick(t + 1); }
        JobBoard.Standing s2 = d.board.standing(p2.id);
        check(s2 != null && !s2.active && eco.balance(own) == b3, "3回続けて期限切れで、注文が終わり全額が返る");
        // 鑑定は継続にできない
        Horse h = horse(d, 82, own, t0);
        JobBoard.Spec ap = new JobBoard.Spec(); ap.type = JobBoard.Type.APPRAISE; ap.horseId = h.id; ap.reward = rw; ap.times = 2;
        check(!d.board.post(own, ap, t0).ok, "鑑定は継続注文にできない");
        // 保存
        sp.times = 2; sp.kind = "BIT";
        Jobs.Res p3 = d.board.post(own, sp, t);
        GameData d2 = new GameData(d.store); d2.load();
        check(d2.board.standing(p3.id) != null && d2.board.standing(p3.id).active && d2.board.standing(p3.id).remaining == 1, "継続注文は保存される");
    }

    // ---------------------------------------------------------------- 血統探し(馬の引き渡し)
    @SuppressWarnings("unchecked")
    static void hunt() throws Exception {
        GameData d = fresh();
        Economy eco = new Economy(d.store);
        long now = System.currentTimeMillis();
        String own = "ho", sc = "hs", sc2 = "hs2";
        fund(d, 1_000_000L * Money.K, own, sc, sc2);
        d.jobs.join(sc, Job.SCOUT, now); d.jobs.join(sc2, Job.SCOUT, now);
        // 捕まえた馬には素質ランクが残る
        TradeSettings.set("job.scout.captureCost", 0);
        WildSpawn.Point wp = d.wild.addPoint("test", "minecraft:overworld", 0, 64, 0, now);
        d.wild.fillNow(wp.id, now);
        Horse got = null;
        for (int i = 0; i < 40 && got == null; i++) {
            if (wp.wilds.isEmpty()) d.wild.fillNow(wp.id, now);
            JobScout.Catch c = d.scout.capture(sc, wp.wilds.get(0).id, "hs", now, new Rng(200 + i));
            if (c.ok) got = c.horse;
        }
        check(got != null && got.caught && got.wildQ >= 1 && got.wildQ <= 5, "捕まえた馬に素質ランクが残る(★" + (got == null ? "-" : got.wildQ) + ")");
        Horse g = got;
        GameData d2 = new GameData(d.store); d2.load();
        check(d2.horse(g.id).wildQ == g.wildQ, "素質ランクは保存される");
        g.wildQ = 3; g.sex = Sex.COLT; g.style = Style.SASHI; g.growth = Growth.LATE; d.saveHorse(g);
        long rw = 60_000_000L;
        JobBoard.Spec sp = new JobBoard.Spec(); sp.type = JobBoard.Type.HUNT; sp.reward = rw; sp.minQ = 3; sp.sex = "COLT"; sp.style = "SASHI"; sp.growth = "LATE";
        JobBoard.Spec lo = new JobBoard.Spec(); lo.type = JobBoard.Type.HUNT; lo.reward = 1;
        check(!d.board.post(own, lo, now).ok, "血統探しの報酬の下限");
        sp.sex = "XX"; check(!d.board.post(own, sp, now).ok, "不正な条件は出せない"); sp.sex = "COLT";
        long b0 = eco.balance(own);
        Jobs.Res p = d.board.post(own, sp, now);
        check(p.ok && eco.balance(own) == b0 - rw && p.msg.contains("素質★3"), "血統探しの依頼を出す: " + p.msg);
        Map<String, Object> v = (Map<String, Object>) Json.list(d.board.viewOf(sc, now), "open").get(0);
        check("HUNT".equals(Json.str(v, "type", "")) && Json.str(v, "what", "").contains("牡馬") && Json.str(v, "what", "").contains("差し") && Json.str(v, "what", "").contains("晩成"), "条件が文になる: " + Json.str(v, "what", ""));
        // 条件に合わない
        g.wildQ = 2; d.saveHorse(g);
        check(d.board.fulfillHunt(sc, p.id, g.id, now).msg.contains("素質"), "素質が足りない");
        g.wildQ = 3; g.style = Style.NIGE; d.saveHorse(g);
        check(d.board.fulfillHunt(sc, p.id, g.id, now).msg.contains("脚質"), "脚質が合わない");
        g.style = Style.SASHI; g.sex = Sex.FILLY; d.saveHorse(g);
        check(d.board.fulfillHunt(sc, p.id, g.id, now).msg.contains("性別"), "性別が合わない");
        g.sex = Sex.COLT; g.growth = Growth.EARLY; d.saveHorse(g);
        check(d.board.fulfillHunt(sc, p.id, g.id, now).msg.contains("成長型"), "成長型が合わない");
        g.growth = Growth.LATE; g.caught = false; d.saveHorse(g);
        check(!d.board.fulfillHunt(sc, p.id, g.id, now).ok, "野生から捕まえた馬でなければ渡せない");
        g.caught = true; g.saleRef = "market:x"; d.saveHorse(g);
        check(!d.board.fulfillHunt(sc, p.id, g.id, now).ok, "売りに出している馬は渡せない");
        g.saleRef = ""; d.saveHorse(g);
        Horse other = horse(d, 83, own, now); other.caught = true; other.wildQ = 5; d.saveHorse(other);
        check(!d.board.fulfillHunt(sc, p.id, other.id, now).ok, "他人の馬は渡せない");
        check(!d.board.fulfillHunt(sc2, p.id, g.id, now).ok, "他の馬探屋の馬は渡せない");
        // 引き渡し
        int[] moved = {0}; d.board.onMoved = (hh, a, b) -> moved[0]++;
        long s0 = eco.balance(sc), xp0 = d.jobs.profile(sc).xp;
        Jobs.Res f = d.board.fulfillHunt(sc, p.id, g.id, now);
        Horse after = d.horse(g.id);
        check(f.ok && after.ownerUuid.equals(own) && !after.caught && after.location == Location.FARM, "馬が依頼主のものになる " + f.msg);
        check(eco.balance(sc) == s0 + rw - JobBoard.fee(rw), "報酬が入る(手数料を引く)");
        check(moved[0] == 1, "馬の移動が知らされる");
        check(d.jobs.profile(sc).xp > xp0 && d.board.get(p.id).state == JobBoard.State.DONE && d.board.get(p.id).delivered.equals(g.id), "経験値・完了・渡した馬の記録");
        check(d.log.since(own, 0, now).stream().anyMatch(x -> x.text.contains("探していた馬")), "依頼主にお知らせ");
        // 牧場がいっぱいのとき
        Horse h2 = horse(d, 84, sc, now); h2.caught = true; h2.wildQ = 4; d.saveHorse(h2);
        Jobs.Res p2 = d.board.post(own, sp, now);
        sp.style = "SASHI"; h2.style = Style.SASHI; h2.sex = Sex.COLT; h2.growth = Growth.LATE; d.saveHorse(h2);
        int keep = Ranch.maxHorses; Ranch.maxHorses = d.horsesOf(own).size();
        check(!d.board.fulfillHunt(sc, p2.id, h2.id, now).ok && d.horse(h2.id).ownerUuid.equals(sc), "依頼主の牧場がいっぱいなら渡せない");
        Ranch.maxHorses = keep;
        check(d.board.fulfillHunt(sc, p2.id, h2.id, now).ok, "空きができれば渡せる(素質★4は★3以上を満たす)");
        // 取り消しで返金
        Jobs.Res p3 = d.board.post(own, sp, now); long b3 = eco.balance(own);
        check(d.board.cancel(own, p3.id, now).ok && eco.balance(own) == b3 + rw, "血統探しも取り消しで返金");
        TradeSettings.reset();
    }

    // ---------------------------------------------------------------- NPC依頼
    @SuppressWarnings("unchecked")
    static void npc() throws Exception {
        GameData d = fresh();
        Economy eco = new Economy(d.store);
        long t0 = System.currentTimeMillis();
        String sm = "nsm", sc = "nsc", none = "nn";
        fund(d, 1_000_000L * Money.K, sm, sc, none);
        d.jobs.join(sm, Job.FARRIER, t0); d.jobs.join(sc, Job.SCOUT, t0);
        d.board.tick(t0);
        List<Object> o1 = Json.list(d.board.viewOf(sm, t0), "open"), o2 = Json.list(d.board.viewOf(sc, t0), "open");
        check(o1.size() == 1 && o2.size() == 1 && Json.b((Map<String, Object>) o1.get(0), "npc", false), "NPC依頼が、ジョブごとに出る");
        check("GEAR".equals(Json.str((Map<String, Object>) o1.get(0), "type", "")) && "APPRAISE".equals(Json.str((Map<String, Object>) o2.get(0), "type", "")), "馬鉄屋には装備・馬探屋には鑑定");
        check(Json.list(d.board.viewOf(none, t0), "open").isEmpty(), "ジョブに就いていない人には見えない");
        long every = TradeSettings.l("job.board.npc.everyMin") * 60_000L;
        d.board.tick(t0 + 1000);
        check(Json.list(d.board.viewOf(sm, t0 + 1000), "open").size() == 1, "間隔があくまで増えない");
        d.board.tick(t0 + every + 1000);
        check(Json.list(d.board.viewOf(sm, t0 + every + 1000), "open").size() == 2, "間隔があくと、もう1件(同時2件まで)");
        d.board.tick(t0 + 2 * every + 2000);
        check(Json.list(d.board.viewOf(sm, t0 + 2 * every + 2000), "open").size() == 2, "同時の数の上限");
        // 鑑定(NPCの馬)
        long tt = t0 + 1000;
        d.jobs.profile(sm).rank = 3; d.jobs.profile(sc).rank = 3;   // NPCの依頼は、ランク1〜3のどれか
        Map<String, Object> ar = (Map<String, Object>) Json.list(d.board.viewOf(sc, tt), "open").get(0);
        String aid = Json.str(ar, "id", "");
        long sb = eco.balance(sc), reward = Json.l(ar, "reward", 0);
        Jobs.Res f = d.board.fulfillAppraise(sc, aid, tt);
        check(f.ok && eco.balance(sc) == sb + reward - JobBoard.fee(reward) && !d.board.get(aid).result.isEmpty(), "NPCの鑑定: 報酬がサーバーから出て、結果が残る " + f.msg);
        check(Json.list(d.board.viewOf(sc, tt), "mine").isEmpty(), "NPCの依頼は依頼主の一覧には出ない");
        // 装備(納めた装備は消える)
        Map<String, Object> gr = (Map<String, Object>) Json.list(d.board.viewOf(sm, tt), "open").get(0);
        String gid = Json.str(gr, "id", ""); String kind = Json.str(gr, "kind", ""); int need = (int) Json.l(gr, "minRank", 1);
        Jobs.Res g = d.craft.craft(sm, Jobs.GearKind.valueOf(kind), tt);
        long mb = eco.balance(sm);
        Jobs.Res ff = d.board.fulfillGear(sm, gid, g.id, tt);
        check(ff.ok && d.craft.gear(g.id) == null && eco.balance(sm) == mb + Json.l(gr, "reward", 0) - JobBoard.fee(Json.l(gr, "reward", 0)), "NPCの装備: 納めた装備は消え、報酬が出る " + ff.msg);
        // 設定で止める・保存
        TradeSettings.set("job.board.npc.on", 0);
        d.board.tick(t0 + 10 * every);
        TradeSettings.set("job.board.npc.on", 1);
        GameData d2 = new GameData(d.store); d2.load();
        check(d2.board.get(aid).npc && d2.board.get(aid).state == JobBoard.State.DONE, "NPC依頼も保存される");
        // 期限切れでは何も返金されない(お金が動いていない)
        long bal = eco.balance(sm);
        d.board.tick(t0 + 100 * every);
        check(eco.balance(sm) == bal && Json.list(d.board.viewOf(sm, t0 + 100 * every), "open").stream().noneMatch(x -> Json.l((Map<String, Object>) x, "leftMin", 0) < 0), "NPC依頼の期限切れでお金は動かない");
    }

    // ---------------------------------------------------------------- 名工フェア: 依頼ボードの上乗せ
    @SuppressWarnings("unchecked")
    static void forgeBonus() throws Exception {
        GameData d = fresh();
        Economy eco = new Economy(d.store);
        long t0 = System.currentTimeMillis();
        String own = "fo", sm = "fsm";
        fund(d, 1_000_000L * Money.K, own, sm);
        d.jobs.join(sm, Job.FARRIER, t0);
        long rw = 100_000_000L;
        d.fair.startNow(JobFair.Kind.FORGE, t0);
        Jobs.Res p = d.board.post(own, JobBoard.Type.GEAR, "BIT", 1, "", rw, t0);
        Map<String, Object> v = (Map<String, Object>) Json.list(d.board.viewOf(sm, t0), "open").get(0);
        check(Math.round(Json.d(v, "bonusPct", 0)) == 20, "名工フェア: 上乗せの割合が画面に出る");
        Jobs.Res g = d.craft.craft(sm, Jobs.GearKind.BIT, t0);
        long b0 = eco.balance(sm);
        check(d.board.fulfillGear(sm, p.id, g.id, t0).ok, "納品");
        check(eco.balance(sm) == b0 + rw - JobBoard.fee(rw) + Math.round(rw * 0.20), "報酬に20%が上乗せされる(サーバーから)");
        check(d.fair.viewOf(sm, t0).get("active") != null && Json.list(d.fair.viewOf(sm, t0), "active").size() == 1, "フェス中の表示");
        long pts = Json.l((Map<String, Object>) Json.list(d.fair.viewOf(sm, t0), "active").get(0), "my", 0);
        check(pts >= TradeSettings.l("job.xp.board") + TradeSettings.l("job.xp.craft"), "加工と納品がポイントになる(" + pts + "pt)");
        TradeSettings.reset();
    }
}
