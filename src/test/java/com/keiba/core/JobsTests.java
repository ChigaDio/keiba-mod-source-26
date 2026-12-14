package com.keiba.core;

import com.keiba.core.Enums.*;
import com.keiba.core.Jobs.*;

import java.nio.file.Files;
import java.util.*;

/** ジョブ(ランク・経験値・特訓・契約・賞金の分け前・騎乗料・出走登録の判定・レベルデザイン)の検証。 */
public class JobsTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        TradeSettings.reset();
        System.out.println("JobsTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static Horse horse(GameData data, int seed, String owner, long now) {
        Horse h = StarterHorses.foal(seed, Sex.COLT, now - 3 * Training.CFG.yearMs, "j-h" + seed, data.skills);
        h.ownerUuid = owner; h.ownerName = owner; data.saveHorse(h);
        return h;
    }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-jobs"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Jobs j = data.jobs;
        long now = 1_800_000_000_000L;
        String own = "own", tr = "trn", jk = "jky", vt = "vet";
        for (String u : new String[]{own, tr, jk, vt}) eco.deposit(u, 100_000_000_000L);

        // ---- 就く・辞める
        check(j.join(tr, Job.TRAINER, now).ok && j.is(tr, Job.TRAINER) && j.rankOf(tr) == 1, "調教師に就ける");
        check(!j.join(tr, Job.JOCKEY, now).ok, "ジョブは1つだけ");
        check(j.join(jk, Job.JOCKEY, now).ok && j.join(vt, Job.VET, now).ok, "騎手・獣医に就ける");
        check(eco.balance(tr) == 100_000_000_000L - TradeSettings.l("job.joinFee"), "登録料を払う");
        check(j.profile(tr).stats.size() == 5 && j.profile(jk).stats.size() == 5 && j.profile(vt).stats.isEmpty(), "能力値は騎手・調教師だけ");

        // ---- 経験値・ランク(1日の上限)
        long dayCap = TradeSettings.l("job.xp.dayCap");
        check(j.addXp(jk, 99999, now) == dayCap, "1日の経験値は上限まで");
        check(j.addXp(jk, 10, now) == 0, "同じ日は、もう入らない");
        check(j.addXp(jk, 10, now + 86_400_000L) == 10, "翌日はまた入る");
        check(j.rankOf(jk) == 2 && j.profile(jk).points == TradeSettings.i("job.points.start") + TradeSettings.i("job.points.perRank"), "ランクが上がるとポイントが入る");

        // ---- 特訓
        Rng rng = new Rng(7);
        int before = j.profile(jk).stats.get("gate");
        Res r = j.specialTrain(jk, "gate", rng, now);
        check(r.ok && j.profile(jk).stats.get("gate") > before, "特訓で能力が伸びる");
        check(!j.specialTrain(jk, "gate", rng, now + 60_000L).ok, "特訓には間隔がある");
        check(!j.specialTrain(jk, "xxx", rng, now + 10_000_000L).ok && !j.specialTrain(vt, "gate", rng, now).ok, "存在しない能力・獣医は特訓できない");
        // 上限
        Profile pj = j.profile(jk);
        pj.stats.put("pace", Jobs.statCap(pj.rank));
        check(!j.specialTrain(jk, "pace", rng, now + 20_000_000L).ok, "ランクの上限を超えて伸びない");
        // アイテム
        check(j.useItem(jk, "minecraft:golden_carrot", 1, now).ok == false, "騎手に調教師のアイテムは効かない");
        check(j.useItem(jk, "minecraft:sugar", 1, now).ok, "騎手に砂糖(ゲート)");
        check(!j.useItem(jk, "minecraft:rabbit_foot", 1, now).ok, "ランク不足のアイテムは使えない");
        Res rr = j.useItem(jk, "minecraft:honey_bottle", 99, now);
        check(rr.ok && Integer.parseInt(rr.id) <= TradeSettings.i("job.item.dayMax"), "1日に効く個数に上限");
        // スキル
        check(!j.learnSkill(jk, "j_final").ok, "ランクが足りないスキルは覚えられない");
        check(j.learnSkill(jk, "j_calm").ok && !j.learnSkill(jk, "j_calm").ok, "スキルを覚える(二重は不可)");
        check(!j.learnSkill(vt, "j_calm").ok, "他のジョブのスキルは覚えられない");

        // ---- 辞めて戻ると復活
        int rk = j.rankOf(jk); long xp = j.profile(jk).xp;
        check(j.leave(jk, now).ok && j.jobOf(jk) == null, "辞められる");
        check(j.join(jk, Job.JOCKEY, now).ok && j.rankOf(jk) == rk && j.profile(jk).xp == xp && j.has(jk, "j_calm"), "同じジョブに戻るとランクとスキルが残る");
        j.profile(jk).accepting = true;

        // ---- 契約: 調教師
        Horse h1 = horse(data, 101, own, now);
        Res p0 = j.propose(CType.TRAINER, own, jk, h1.id, 0, own, null, now);
        check(!p0.ok, "調教師でない相手とは調教の契約ができない");
        Res p1 = j.propose(CType.TRAINER, own, tr, h1.id, 2000, own, null, now);
        check(!p1.ok, "分け前が範囲(10〜15%)の外なら不可");
        Set<String> auto = new HashSet<>(List.of("LOCAL", "G3"));
        Res p2 = j.propose(CType.TRAINER, own, tr, h1.id, 1200, own, auto, now);
        check(p2.ok, "調教師に申し込める");
        String cid = p2.id;
        check(!j.accept(cid, own, now).ok, "申し込んだ本人は承認できない");
        check(j.activeContract(h1.id, CType.TRAINER) == null, "承認前は成立していない");
        check(j.accept(cid, tr, now).ok && j.activeContract(h1.id, CType.TRAINER) != null, "調教師が承認すると成立");
        check(!j.propose(CType.TRAINER, own, tr, h1.id, 1200, own, null, now).ok, "同じ馬に2つ目の調教師契約は不可");
        // 預かれる頭数(同じ馬主から5頭まで)
        int ok = 0; for (int i = 0; i < 8; i++) { Horse x = horse(data, 200 + i, own, now); if (j.propose(CType.TRAINER, own, tr, x.id, 1000, own, null, now).ok) ok++; }
        check(ok == TradeSettings.i("job.trainer.perOwner") - 1, "同じ馬主から預かれるのは5頭まで(申し込み中も数える): " + ok);
        // 条件の変更は承認制
        check(j.proposeChange(cid, own, 1500, now).ok && j.contract(cid).value == 1200, "変更の申し込みだけでは変わらない");
        check(!j.accept(cid, own, now).ok, "変更を申し込んだ本人は承認できない");
        check(j.accept(cid, tr, now).ok && j.contract(cid).value == 1500, "相手が承認すると変わる");
        check(j.proposeChange(cid, tr, 1000, now).ok && j.decline(cid, own, now).ok && j.contract(cid).value == 1500, "変更を断ると、そのまま");

        // ---- 出走登録の判定
        List<RaceDef> all = DefaultRaces.all();
        RaceDef g1 = null, g3 = null, loc = null, ug = null;
        for (RaceDef d : all) { if (d.grade == Grade.G1 && g1 == null) g1 = d; if (d.grade == Grade.G3 && g3 == null) g3 = d; if (d.grade == Grade.LOCAL && loc == null) loc = d; }
        for (RaceDef d : data.races.values()) if (Underground.isRace(d)) { ug = d; break; }
        Contract c1 = j.contract(cid);
        check(g3 == null || j.decideEntry(c1, g3).decision == Decision.AUTO, "契約の自動承認の格(G3)はそのまま出せる");
        check(g1 != null && j.decideEntry(c1, g1).decision == Decision.ASK, "それ以外の格(G1)は馬主の承認待ち");
        if (ug != null) {
            check(j.decideEntry(c1, ug).decision == Decision.DENIED, "裏パスポートが無ければ地下レースは出せない");
            Underground.class.getName();
        }
        EntryReq er = j.askEntry(c1, "inst1", "テスト杯", "SENKO", now);
        check(j.pendingReqsFor(own).size() == 1 && j.pendingReqsFor(tr).isEmpty(), "承認待ちは馬主に届く");
        j.resolveReq(er.id, "OK");
        check(j.pendingReqsFor(own).isEmpty(), "処理した申し込みは消える");

        // ---- 賞金の分け前
        long prize = 1_000_000_000L;
        List<Settlement.Payment> pays = new ArrayList<>();
        pays.add(new Settlement.Payment(own, prize, "テスト杯 1着賞金", h1.id));
        pays.add(new Settlement.Payment(own, 5, "馬券", ""));
        long trBefore = j.profile(tr).xp;
        List<Settlement.Payment> out = j.splitPayments(pays, now);
        long ownGot = 0, trGot = 0; for (Settlement.Payment p : out) { if (p.playerId.equals(own) && p.reason.contains("着賞金")) ownGot += p.amount; if (p.playerId.equals(tr)) trGot += p.amount; }
        check(trGot == prize * 1500 / 10000 && ownGot == prize - trGot, "賞金の15%が調教師へ、残りは馬主へ(合計は変わらない)");
        check(out.stream().mapToLong(p -> p.amount).sum() == pays.stream().mapToLong(p -> p.amount).sum(), "分けても合計は同じ");
        check(j.profile(tr).xp > trBefore, "調教師に経験値");
        // 契約が無い馬は、そのまま
        Horse h2 = horse(data, 301, own, now);
        List<Settlement.Payment> o2 = j.splitPayments(List.of(new Settlement.Payment(own, prize, "x 1着賞金", h2.id)), now);
        check(o2.size() == 1 && o2.get(0).amount == prize, "契約が無い馬の賞金はそのまま");

        // ---- 騎手の契約と騎乗料
        j.profile(jk).accepting = true;
        check(j.setRideFee(jk, 20_000_000L).ok && !j.setRideFee(jk, TradeSettings.l("job.jockey.feeMax") + 1).ok, "騎乗料を決める(上限あり)");
        Res jp = j.propose(CType.JOCKEY, own, jk, h1.id, 0, own, null, now);
        check(jp.ok && j.contract(jp.id).value == 20_000_000L, "騎乗料の指定が無ければ騎手の希望の額");
        check(j.accept(jp.id, jk, now).ok && j.activeContract(h1.id, CType.JOCKEY) != null, "騎手が承認すると主戦に");
        long ob = eco.balance(own), jb = eco.balance(jk);
        String[] chg = j.chargeRide(h1, own, now);
        check(chg != null && chg[0].equals(jk) && eco.balance(own) == ob - 20_000_000L, "出走登録で騎乗料を預かる");
        j.payRide(jk, 20_000_000L, true, now + 2 * 86_400_000L);
        check(eco.balance(jk) == jb + 20_000_000L, "レース後に騎手へ払う");
        check(j.chargeRide(h2, own, now) == null, "主戦のいない馬からは取らない");
        // 払えないと自動解除
        eco.setBalance(own, 0);
        check(j.chargeRide(h1, own, now) == null && j.activeContract(h1.id, CType.JOCKEY) == null, "騎乗料が払えないと契約は自動で終わる");
        eco.deposit(own, 100_000_000_000L);

        // ---- 解除・ジョブを辞める・馬の売却
        check(j.end(cid, own, now).ok && j.activeContract(h1.id, CType.TRAINER) == null, "馬主はいつでも契約を解除できる");
        Res again = j.propose(CType.TRAINER, own, tr, h1.id, 1000, tr, null, now);
        check(again.ok, "調教師の側から申し込むこともできる");
        check(!j.accept(again.id, tr, now).ok && j.accept(again.id, own, now).ok, "その場合は馬主が承認する");
        h1.ownerUuid = "other"; data.saveHorse(h1);
        j.tick(now + 1000);
        check(j.contract(again.id).state == CState.ENDED, "馬が手放されると契約は終わる");
        Horse h3 = horse(data, 401, own, now);
        Res pend = j.propose(CType.TRAINER, own, tr, h3.id, 1000, own, null, now);
        j.tick(now + TradeSettings.l("job.contract.pendingHours") * 3600_000L + 1);
        check(j.contract(pend.id).state == CState.ENDED, "申し込みは期限が来ると消える");
        Res pend2 = j.propose(CType.TRAINER, own, tr, h3.id, 1000, own, null, now);
        j.leave(tr, now);
        check(j.contract(pend2.id).state == CState.ENDED, "調教師が辞めると契約は終わる");

        // ---- 再読み込みしても残る
        GameData d2 = new GameData(store); d2.load();
        check(d2.jobs.is(jk, Job.JOCKEY) && d2.jobs.rankOf(jk) == rk && d2.jobs.contractsOf(own).size() >= 3, "保存と読み込み");

        // ---- ジョブが止まっているとき
        TradeSettings.set("job.enabled", 0);
        check(!j.join("zzz", Job.VET, now).ok && !j.propose(CType.TRAINER, own, jk, h3.id, 1000, own, null, now).ok, "止めているあいだは就けない・契約できない");
        TradeSettings.reset();

        raceFlow();
        downs();
        levelDesign(j, eco);
        gear();
    }

    /** 自動レースに実際に出して、騎乗料の預かり・返金・支払いと、調教師の分け前が動くか。 */
    static void raceFlow() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-jobs2"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        long now = System.currentTimeMillis();
        String own = "o1", jk = "j1", tr = "t1";
        for (String u : new String[]{own, jk, tr}) eco.deposit(u, 100_000L * Money.K);
        Jobs j = data.jobs;
        j.join(jk, Job.JOCKEY, now); j.join(tr, Job.TRAINER, now);
        j.setRideFee(jk, 10_000_000L);
        AutoRaces ar = new AutoRaces(data, eco); ar.load(now); ar.tick(now);
        Horse h = StarterHorses.foal(4242, Sex.COLT, now - Math.round(2.5 * Training.CFG.yearMs), "jf-h", data.skills);
        h.ownerUuid = own; h.ownerName = "O"; h.stats = new Stats(700, 700, 700, 700, 700); data.saveHorse(h);
        Res a = j.propose(CType.JOCKEY, own, jk, h.id, 0, own, null, now); check(a.ok && j.accept(a.id, jk, now).ok, "(レース)主戦の契約");
        Res b = j.propose(CType.TRAINER, own, tr, h.id, 1500, own, null, now); check(b.ok && j.accept(b.id, tr, now).ok, "(レース)調教師の契約");
        RaceInstance cur = ar.instanceOfRace("auto_debut_turf");
        long fee = data.races.get("auto_debut_turf").entryFee;
        long ob = eco.balance(own), jb = eco.balance(jk), tb = eco.balance(tr);
        check(ar.register(cur.id, own, "O", h, Style.SENKO, now) == null, "(レース)登録できる");
        check(eco.balance(own) == ob - fee - 10_000_000L, "(レース)騎乗料を預かる");
        check(cur.entryOf(h.id).jockeyUuid.equals(jk) && cur.entryOf(h.id).jockeyFee == 10_000_000L, "(レース)エントリーに騎手が残る");
        check(ar.cancel(cur.id, own, h.id, now) == null && eco.balance(own) == ob, "(レース)取り消すと騎乗料も返る");
        h = data.horse(h.id); String w2 = ar.register(cur.id, own, "O", h, Style.SENKO, now); check(w2 == null, "(レース)もう一度登録 " + w2);
        long close = cur.closeMs;
        ar.tick(close + 1);
        check(eco.balance(jk) == jb + 10_000_000L, "(レース)走ったら騎手に騎乗料");
        check(j.profile(jk).xp > 0, "(レース)騎手に経験値");
        long ownerGain = eco.balance(own) - (ob - fee - 10_000_000L), trGain = eco.balance(tr) - tb;
        check(trGain >= 0 && (trGain == 0 || ownerGain >= 0), "(レース)調教師の分け前は0以上: " + trGain);
        // 騎乗料が払えない
        eco.setBalance(own, 0);
        RaceInstance cur2 = ar.instanceOfRace("auto_debut_turf");
        h = data.horse(h.id); h.registeredRaceId = ""; data.saveHorse(h);
        String why = ar.register(cur2.id, own, "O", h, Style.SENKO, now);
        check(why != null, "(レース)お金がないと、登録料で止まる");
    }

    /** 獣医のダウン: 呼ぶ・受ける・蘇生(医療費・経験値)・諦める・時間切れ。 */
    static void downs() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-downs"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        long now = 1_800_000_000_000L;
        String pa = "pat", vt = "vet1", vt2 = "vet2", ot = "other";
        eco.deposit(pa, 1_000_000_000L); eco.deposit(vt, 100_000_000_000L); eco.deposit(vt2, 100_000_000_000L);
        data.jobs.join(vt, Job.VET, now); data.jobs.join(vt2, Job.VET, now);
        JobDowns dn = data.downs;
        check(JobDowns.enabled(), "(ダウン)標準で有効");
        dn.start(pa, "患者", "minecraft:overworld", 10, 64, 10, now);
        check(dn.isDown(pa) && dn.remainingSec(pa, now) == TradeSettings.l("job.vet.bleedSec"), "(ダウン)ダウンして残り時間が数えられる");
        check(dn.totalMs(pa) == TradeSettings.l("job.vet.bleedSec") * 1000L && dn.remainingMs(pa, now) == dn.totalMs(pa), "(ダウン)全長と残りがミリ秒で取れる(画面の秒数・インジケーター用)");
        check(dn.remainingMs(pa, now + 1500) == dn.totalMs(pa) - 1500 && dn.remainingMs(pa, now + dn.totalMs(pa) + 9999) == 0, "(ダウン)時間が進むと減り、0より下にならない");
        check(dn.remainingMs("nobody", now) == 0 && dn.totalMs("nobody") == 0, "(ダウン)倒れていない人は0");
        check(!dn.call(pa, List.of(), now).ok, "(ダウン)オンラインの獣医がいないと呼べない(諦めるだけ)");
        check(!dn.call(pa, List.of(ot), now).ok, "(ダウン)獣医でない人には届かない");
        check(dn.call(pa, List.of(vt, vt2), now).ok && dn.calls().size() == 1, "(ダウン)獣医を呼ぶと呼び出しに載る");
        check(!dn.call(pa, List.of(vt), now + 1000).ok, "(ダウン)続けて呼べない");
        check(!dn.accept(ot, pa, now).ok, "(ダウン)獣医でない人は受けられない");
        check(dn.accept(vt, pa, now).ok && dn.calls().isEmpty(), "(ダウン)受けると呼び出しの待ちから消える");
        check(!dn.accept(vt2, pa, now).ok, "(ダウン)ほかの獣医が向かっていると受けられない");
        dn.release(vt, pa);
        check(dn.accept(vt2, pa, now).ok, "(ダウン)向かうのをやめると別の獣医が受けられる");
        long vb = eco.balance(vt2), pb = eco.balance(pa);
        Jobs.Res r = dn.revive(vt2, pa, now + 30_000L);
        check(r.ok && !dn.isDown(pa), "(ダウン)蘇生するとダウンが消える");
        long fee = Jobs.vetFee(1);
        check(eco.balance(vt2) == vb + fee && eco.balance(pa) == pb - fee && r.n == fee, "(ダウン)医療費が患者から獣医へ");
        check(Integer.parseInt(r.id) >= 40 && data.jobs.profile(vt2).xp == TradeSettings.l("job.xp.revive"), "(ダウン)体力は4割以上・獣医に経験値");
        // 同じ人を続けて助けても経験値は入らない
        dn.start(pa, "患者", "minecraft:overworld", 0, 64, 0, now + 60_000L);
        long xp0 = data.jobs.profile(vt2).xp;
        check(dn.revive(vt2, pa, now + 90_000L).ok && data.jobs.profile(vt2).xp == xp0, "(ダウン)同じ人は続けて助けても経験値なし");
        // 払えない人でも助けられる(医療費は払える分だけ)
        eco.setBalance(pa, 0);
        dn.start(pa, "患者", "minecraft:overworld", 0, 64, 0, now + 100_000L);
        check(dn.revive(vt, pa, now + 110_000L).ok && eco.balance(pa) == 0, "(ダウン)お金がなくても助けられる");
        check(!dn.revive(vt, pa, now).ok && !dn.revive(vt, vt, now).ok, "(ダウン)ダウンしていない人・自分は助けられない");
        // 時間切れ・諦める
        dn.start(pa, "患者", "minecraft:overworld", 0, 64, 0, now);
        check(dn.takeExpired(now + TradeSettings.l("job.vet.bleedSec") * 1000L - 1).isEmpty(), "(ダウン)時間内は消えない");
        check(dn.takeExpired(now + TradeSettings.l("job.vet.bleedSec") * 1000L).size() == 1 && !dn.isDown(pa), "(ダウン)時間切れで、ふつうの死亡へ");
        dn.start(pa, "患者", "minecraft:overworld", 0, 64, 0, now);
        check(dn.remove(pa) != null && dn.remove(pa) == null, "(ダウン)諦める");
        TradeSettings.set("job.vet.on", 0);
        check(!JobDowns.enabled(), "(ダウン)設定で止められる");
        TradeSettings.reset();
        check(Jobs.reviveSeconds(1, false) > Jobs.reviveSeconds(5, true), "(ダウン)蘇生の長押しはランクで短くなる");
    }

    /** レベルデザイン: ランク5までの日数・能力値の上限・費用が、ねらいの範囲に収まっているか。 */
    static void levelDesign(Jobs j, Economy eco) {
        TradeSettings.reset();
        long cap = TradeSettings.l("job.xp.dayCap");
        int days = (int) Math.ceil(Jobs.xpFor(5) / (double) cap);
        check(days >= 14 && days <= 40, "最短でランク5まで" + days + "日(2〜6週間のねらい)");
        for (int r = 2; r <= 5; r++) check(Jobs.xpFor(r) > Jobs.xpFor(r - 1) * 1.5, "ランク" + r + "の必要経験値は前の1.5倍より多い");
        check(Jobs.statCap(1) == 32 && Jobs.statCap(5) == 100, "能力値の上限は32〜100");
        for (int r = 1; r <= 5; r++) check(Jobs.rankOf(Jobs.xpFor(r)) == r && (r == 1 || Jobs.rankOf(Jobs.xpFor(r) - 1) == r - 1), "ランクの境目" + r);
        // 特訓だけでランクの上限まで伸ばす手間(1つの能力: 初期値20 → 上限)
        double perTry = 1 + 0.4 + 0.1;
        for (int r = 1; r <= 5; r++) {
            double tries = (Jobs.statCap(r) - TradeSettings.i("job.stat.start")) / perTry;
            double hours = tries * TradeSettings.l("job.sp.cooldownMin") / 60.0;
            check(hours < 60, "ランク" + r + "の上限まで特訓で約" + Math.round(hours) + "時間");
        }
        long total = 0; int s = TradeSettings.i("job.stat.start"); while (s < 100) { total += Jobs.specialCost(s); s += 1; }
        check(total > 0 && total < 100 * TradeSettings.l("job.joinFee") * 10, "1つの能力を100まで特訓する費用は " + Money.fmt(total));
        // 騎手・調教師の効果は馬の能力を超えない
        Profile top = new Profile(); for (String k : Job.JOCKEY.stats) top.stats.put(k, 100);
        check(Jobs.jockeyBoost(top) < 0.10 && Jobs.trainerBoost(top) < 0.5, "騎手の補正は10%未満");
        check(Jobs.trainerCap(1) < Jobs.trainerCap(5), "ランクが高いほど預かれる頭数が多い");
        // 蘇生
        check(Jobs.reviveSeconds(5, true) < Jobs.reviveSeconds(1, false) && Jobs.reviveSeconds(5, true) >= 1.5, "蘇生はランクが高いほど速い");
        check(Jobs.reviveHpFrac(1, false) >= 0.4 - 1e-9 && Jobs.reviveHpFrac(5, true) <= 1.0, "蘇生の体力は4割〜");
        check(Jobs.vetFee(5) > Jobs.vetFee(1), "医療費はランクで高くなる");
    }

    static void gear() {
        TradeSettings.reset();
        check(Jobs.gearMaxDurability(5, false) > Jobs.gearMaxDurability(1, false) * 2.5, "高ランクの馬鉄屋の装備は長持ち");
        check(Jobs.gearWearPerRace(5) < Jobs.gearWearPerRace(1), "高ランクほど減りにくい");
        check(Jobs.gearEffect(5) > Jobs.gearEffect(1) && Jobs.gearEffect(5) * 5 > Jobs.gearEffectCap() * 0.8, "高ランクほど効果が高い・合計は上限で頭打ち");
        check(Jobs.gearRepairCost(5, 10) < Jobs.gearRepairCost(1, 10), "修理は高ランクほど安い");
        check(Jobs.gearRepairCost(1, 30) < Jobs.gearCraftCost(1), "修理は作り直すより安い");
    }
}
