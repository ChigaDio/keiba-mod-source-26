package com.keiba.core;

import java.nio.file.Files;
import java.util.*;

/** 銀行: 預金・手数料・金庫への積み立て・死亡ペナルティ・融資・利息・金庫破りのミニゲーム・保存。 */
public class BankTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static final long H = 3_600_000L;

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        TradeSettings.reset();
        System.out.println("BankTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static GameData fresh() throws Exception {
        TradeSettings.reset(); Ops.reset();
        GameData d = new GameData(new JsonFileStore(Files.createTempDirectory("keiba-bank"))); d.load();
        d.bank.eco = new Economy(d.store);
        return d;
    }

    static Bank.Branch built(GameData d, String name, String size) {
        Bank.Branch b = d.bank.addBranch(name, size, "minecraft:overworld", 0, 64, 0, 0);
        d.bank.markBuilt(b.id, true);
        return d.bank.branch(b.id);
    }

    static void run() throws Exception {
        accounts();
        vault();
        death();
        loans();
        interest();
        heist();
        persistence();
        sizeAndMobs();
        ranks();
    }

    /** 会員ランク: 昇格・時間ごとの利子(入金−出金)・手数料の倍率・融資枠・タブレット/マイページ解禁。 */
    static void ranks() throws Exception {
        GameData d = fresh();
        Bank k = d.bank;
        built(d, "本店", "L");
        long now = 100_000_000_000L - (100_000_000_000L % (60 * 60_000L));   // 間隔(60分)のはじまり
        check(k.rank("u1") == 1, "はじめはランク1");
        check(k.remoteBlock("u1") != null && !k.remoteOk("u1"), "ランク1は、タブレット・マイページで預金額を見るだけ");
        check(!k.upgrade("u1", now).ok, "お金がなければ昇格できない");
        // 昇格(費用は財布から・金庫へ)
        long c2 = Bank.rankCost(2), c3 = Bank.rankCost(3);
        check(c2 == 50_000_000L && c3 == 200_000_000L, "既定の昇格費用: " + c2 + "/" + c3);
        k.eco.setBalance("u1", 5_000_000_000L);
        long v0 = k.vaultTotal();
        Jobs.Res up = k.upgrade("u1", now);
        check(up.ok && k.rank("u1") == 2 && k.eco.balance("u1") == 5_000_000_000L - c2 && k.vaultTotal() == v0 + c2, "ランク2に昇格し、費用は金庫に入る: " + up.msg);
        check(k.upgrade("u1", now).ok && k.rank("u1") == 3, "ランク3");
        check(k.remoteOk("u1") && k.remoteBlock("u1") == null, "ランク3(既定)で、タブレット・マイページから操作できる");
        Map<String, Object> vr = k.viewRemote("u1", now);
        check(!Json.b(vr, "remoteLocked", true) && vr.containsKey("loanLimit"), "解禁ランクなら、全部の項目が見える");
        k.setRank("u3", 1);
        Map<String, Object> vl = k.viewRemote("u3", now);
        check(Json.b(vl, "remoteLocked", false) && vl.containsKey("balance") && !vl.containsKey("loanLimit") && !vl.containsKey("wallet") && !vl.containsKey("history") && Json.str(vl, "lockMsg", "").contains("ランク3"), "解禁ランク未満は、預金額とランクの案内だけ");
        TradeSettings.set("bank.rank.remote", 4.0);
        check(!k.remoteOk("u1") && k.remoteBlock("u1").contains("ランク4"), "解禁ランクは設定で変えられる");
        TradeSettings.set("bank.rank.remote", 3.0);
        check(k.upgrade("u1", now).ok && k.upgrade("u1", now).ok && k.rank("u1") == 5, "ランク5まで");
        check(!k.upgrade("u1", now).ok && k.rank("u1") == 5, "最大は5");
        Map<String, Object> v = k.view("u1", now);
        Map<String, Object> ri = Json.obj(v, "rank");
        check(Json.i(ri, "rank", 0) == 5 && Json.list(ri, "ladder").size() == 5 && Json.l(ri, "nextCost", -1) == 0, "表示用データ: ランク5・段は5つ・次の費用なし");
        // 手数料の倍率(ランク5=無料、ランク1=基本のまま)
        k.eco.setBalance("u1", 1_000_000_000L); k.eco.setBalance("u2", 1_000_000_000L);
        k.deposit("u1", 1_000_000_000L, now); k.deposit("u2", 1_000_000_000L, now);
        Jobs.Res w1 = k.withdraw("u1", 100_000_000L, true, now), w2 = k.withdraw("u2", 100_000_000L, true, now);
        check(w1.ok && w1.n == 100_000_000L, "ランク5は引き出し手数料が無料");
        check(w2.ok && w2.n == 99_000_000L, "ランク1は基本の手数料(1%)");
        // ランク別の融資枠・利息
        long lim1 = k.loanLimit("u2"), lim5 = k.loanLimit("u1");
        check(lim5 == Math.round(lim1 * 3.0), "融資枠はランクの倍率で増える: " + lim1 + " → " + lim5);
        TradeSettings.set("bank.rank.loanMin", 3.0);
        check(!k.borrow("u2", 1_000_000L, now).ok && k.borrow("u1", 1_000_000L, now).ok, "融資を受けられるランクは設定で決まる");
        TradeSettings.set("bank.rank.loanMin", 1.0);
        // 時間ごとの利子: その間の(入金−出金)×利率
        d = fresh(); k = d.bank; built(d, "本店", "L");
        k.setRank("a", 3); k.setRank("b", 1);
        k.eco.setBalance("a", 10_000_000_000L); k.eco.setBalance("b", 10_000_000_000L);
        long t0 = now;
        k.tick(t0);
        k.deposit("a", 1_000_000_000L, t0); k.withdraw("a", 400_000_000L, true, t0 + 60_000);
        k.deposit("b", 1_000_000_000L, t0);
        long balA = k.balance("a");
        k.tick(t0 + 30 * 60_000L);
        check(k.balance("a") == balA, "間隔の途中では利子は付かない");
        List<Bank.Notice> ns = k.tick(t0 + 61 * 60_000L);
        long expectA = Math.round(600_000_000L * 0.10 / 100.0);   // ランク3の既定: 0.10%
        check(k.balance("a") == balA + expectA && expectA == 600_000L, "利子 = (入金−出金) × 利率: " + (k.balance("a") - balA));
        check(k.balance("b") == 1_000_000_000L, "ランク1(利率0)は利子なし: " + k.balance("b"));
        boolean told = false; for (Bank.Notice n : ns) if (n.uuid.equals("a") && n.text.contains("会員の利子")) told = true;
        check(told, "利子が付いたことを知らせる");
        long balA2 = k.balance("a");
        k.tick(t0 + 125 * 60_000L);
        check(k.balance("a") == balA2, "次の間隔で入金がなければ、利子は付かない(同じお金に何度も付かない)");
        // 引き出しのほうが多い間隔は 0
        k.deposit("a", 100_000_000L, t0 + 130 * 60_000L); k.withdraw("a", 500_000_000L, true, t0 + 131 * 60_000L);
        long balA3 = k.balance("a");
        k.tick(t0 + 190 * 60_000L);
        check(k.balance("a") == balA3, "入金−出金がマイナスの間隔は、利子なし");
        // 上限・設定
        TradeSettings.set("bank.rank.interestCap", 100_000.0);
        k.deposit("a", 1_000_000_000L, t0 + 200 * 60_000L);
        long balA4 = k.balance("a");
        k.tick(t0 + 261 * 60_000L);
        check(k.balance("a") - balA4 == 100_000L, "1回の利子の上限");
        TradeSettings.set("bank.rank.interestCap", 3_000_000.0);
        // 金庫から払う設定: 金庫が空なら付かない
        TradeSettings.set("bank.rank.fromVault", 1.0);
        for (Bank.Branch bb : k.builtBranches()) k.setVault(bb.id, 0);
        k.deposit("a", 1_000_000_000L, t0 + 270 * 60_000L);
        long balA5 = k.balance("a");
        k.tick(t0 + 331 * 60_000L);
        check(k.balance("a") == balA5, "「金庫から払う」で金庫が空なら、利子は付かない");
        TradeSettings.set("bank.rank.on", 0.0);
        check(k.rank("a") == 1, "ランクを止めると、全員ランク1の扱い");
        // 保存
        TradeSettings.reset();
        GameData d2 = new GameData(d.store); d2.load(); d2.bank.eco = new Economy(d2.store);
        check(d2.bank.rank("a") == 3 && d2.bank.view("a", t0).containsKey("rank"), "ランクは保存される");
    }

    static void sizeAndMobs() throws Exception {
        GameData d = fresh();
        Bank.Branch s = built(d, "小", "S"), l = built(d, "大", "L");
        check(Math.abs(Bank.heistPct(s) - 7.5) < 1e-9 && Math.abs(Bank.heistPct(l) - 15.0) < 1e-9, "盗める割合: 小さな銀行は大きな銀行の半分(既定)");
        check(Bank.heistCap(s) == 150_000_000L && Bank.heistCap(l) == 500_000_000L, "盗める上限: 小は30%・大は100%");
        TradeSettings.set("bank.heist.pctMulS", 200.0); TradeSettings.set("bank.heist.capMulL", 10.0);
        check(Math.abs(Bank.heistPct(s) - 30.0) < 1e-9 && Bank.heistCap(l) == 50_000_000L, "倍率は設定で変えられる");
        TradeSettings.reset();
        // 同じ金庫の額・同じ警報なら、大きな銀行のほうが多く盗める
        long now = 90_000_000_000L; long vault = 1_000_000_000L;
        for (Bank.Branch b : new Bank.Branch[]{s, l}) d.bank.setVault(b.id, vault);
        long[] got = new long[2];
        for (int k = 0; k < 2; k++) {
            Bank.Branch b = k == 0 ? s : l;
            d.bank.eco.setBalance("p" + k, 0L);
            check(d.bank.startHeist("p" + k, b.id, 5L + k, 0, now + k * 100 * H).ok, "挑戦を始められる(" + b.size + ")");
            java.lang.reflect.Field hf = Bank.class.getDeclaredField("heists"); hf.setAccessible(true);
            Object h = ((Map<?, ?>) hf.get(d.bank)).get("p" + k);
            java.lang.reflect.Field okF = h.getClass().getDeclaredField("ok"), dn = h.getClass().getDeclaredField("done");
            okF.setAccessible(true); dn.setAccessible(true); okF.setBoolean(h, true); dn.setBoolean(h, true);
            java.lang.reflect.Method fm = Bank.class.getDeclaredMethod("finish", String.class, h.getClass(), long.class); fm.setAccessible(true);
            fm.invoke(d.bank, "p" + k, h, now + k * 100 * H);
            Bank.HeistResult r = d.bank.takeResult("p" + k);
            got[k] = r == null ? -1 : r.loot;
        }
        check(got[0] > 0 && got[1] > got[0], "大きな銀行のほうが、盗める額が多い: " + got[0] + " < " + got[1]);
        check(d.bank.heistOn(s.id) == false, "終われば、挑戦中ではない");
        // 警備隊の仕様
        TradeSettings.reset();
        BankPlan.MobSpec a = BankPlan.mobSpec("S", 1), c = BankPlan.mobSpec("L", 5);
        check(a.id().equals("zombie") && c.id().equals("wither_skeleton"), "レベルで種類が変わる");
        check(a.count == 2 && c.count == 9, "人数: 小は100%・大は150%(" + a.count + "," + c.count + ")");
        check(c.hp > a.hp && c.dmg > a.dmg && c.speed > a.speed && c.armor > a.armor, "レベルが高いほど強い");
        TradeSettings.set("bank.mob.count3", 20.0); TradeSettings.set("bank.mob.cap", 7.0);
        check(BankPlan.mobSpec("L", 3).count == 7, "世界の上限で、人数が切られる");
        TradeSettings.set("bank.mob.hpMul", 200.0); TradeSettings.set("bank.mob.hurtMul", 0.0);
        check(BankPlan.mobSpec("S", 1).hp == 40.0 && BankPlan.mobSpec("S", 1).dmg == 0.0, "体力・攻撃力の全体倍率");
        TradeSettings.set("bank.mob.type1", 7.0);
        check(BankPlan.mobSpec("S", 1).id().equals("ravager"), "種類を変えられる");
        for (int i = 0; i < BankPlan.MOB_IDS.length; i++) check(BankPlan.MOB_IDS[i].matches("[a-z_]+") && !BankPlan.MOB_NAMES[i].isEmpty(), "種類の名前");
        TradeSettings.reset();
    }

    static void accounts() throws Exception {
        GameData d = fresh(); long now = 1_000_000L;
        d.bank.eco.deposit("u1", 100_000_000L);
        Bank b = d.bank;
        check(!b.deposit("u1", 0, now).ok && !b.deposit("u1", 999_999_999L, now).ok, "0円・足りない金額は預けられない");
        check(b.deposit("u1", 40_000_000L, now).ok && b.balance("u1") == 40_000_000L && d.bank.eco.balance("u1") == 60_000_000L, "預け入れ");
        // 手数料は金庫へ(支店があるとき)
        Bank.Branch br = built(d, "A", "S");
        TradeSettings.set("bank.fee.deposit", 10.0);
        check(b.deposit("u1", 10_000_000L, now).ok && b.balance("u1") == 49_000_000L && d.bank.branch(br.id).vault == 1_000_000L, "預け入れの手数料は金庫へ");
        TradeSettings.set("bank.fee.deposit", 0.0);
        // 引き出し: 窓口1%・遠隔3%
        long w0 = d.bank.eco.balance("u1");
        check(b.withdraw("u1", 10_000_000L, true, now).ok && d.bank.eco.balance("u1") == w0 + 9_900_000L, "窓口の引き出しは手数料1%");
        long w1 = d.bank.eco.balance("u1");
        check(b.withdraw("u1", 10_000_000L, false, now).ok && d.bank.eco.balance("u1") == w1 + 9_700_000L, "遠隔の引き出しは手数料3%");
        check(!b.withdraw("u1", 999_000_000_000L, true, now).ok, "預金より多くは引き出せない");
        check(b.balance("u1") == 29_000_000L, "預金の残り");
        // 預金は金庫・強盗と無関係(vault を空にしても預金は残る)
        d.bank.setVault(br.id, 0);
        check(b.balance("u1") == 29_000_000L, "金庫が空でも預金は減らない");
        TradeSettings.set("bank.on", 0.0);
        check(!b.deposit("u1", 100, now).ok && !b.withdraw("u1", 100, true, now).ok, "bank.on=0 で止まる");
    }

    static void vault() throws Exception {
        GameData d = fresh();
        Bank b = d.bank;
        check(b.spread(1000) == 0, "支店がなければ積めない(消える)");
        Bank.Branch s = built(d, "S", "S"), l = built(d, "L", "L");
        check(s.level == 1 && l.level == 3, "レベルの初期値は小1・大3");
        long put = b.spread(1001);
        check(put == 1001 && b.vaultTotal() == 1001 && b.branch(s.id).vault == 501 && b.branch(l.id).vault == 500, "均等に分ける(あまりは先頭へ)");
        // 馬券の売上の 5%
        long before = b.vaultTotal();
        b.onTurnover(2_000_000L);
        check(b.vaultTotal() - before == 100_000L, "売上の5%が積まれる");
        // 上限
        b.setVault(s.id, 0); b.setVault(l.id, 0);
        long capS = Bank.vaultCap(b.branch(s.id));
        long p2 = b.spread(capS * 10);
        check(b.branch(s.id).vault == capS && p2 <= capS + Bank.vaultCap(b.branch(l.id)), "金庫には上限がある");
        check(Bank.vaultCap(b.branch(l.id)) == 3 * Bank.vaultCap(b.branch(s.id)), "上限はレベルに比例");
        // 建っていない支店には積まない
        Bank.Branch u = b.addBranch("U", "S", "minecraft:overworld", 9, 64, 9, 0);
        check(b.builtBranches().size() == 2 && b.branch(u.id).vault == 0, "建っていない支店は対象外");
        check(b.rename(u.id, "新店") && b.setLevel(u.id, 9) && b.branch(u.id).level == 5, "名前・レベルの変更(レベルは5まで)");
        check(b.near("minecraft:overworld", 1, 64, 1, 8) != null && b.near("minecraft:overworld", 500, 64, 500, 8) == null && b.near("minecraft:nether", 1, 64, 1, 8) == null, "場所から支店を引ける");
        TradeSettings.set("bank.vault.betPct", 0.0);
        long t0 = b.vaultTotal(); b.onTurnover(10_000_000L);
        check(b.vaultTotal() == t0, "betPct=0 なら積まない");
    }

    static void death() throws Exception {
        GameData d = fresh(); long now = 5_000_000L;
        Bank b = d.bank; Economy e = b.eco;
        built(d, "A", "S");
        e.setBalance("p", 400_000_000L);
        long loss = b.deathPenalty("p", "P", false, now);
        check(loss == 200_000_000L && e.balance("p") == 200_000_000L && b.vaultTotal() == 200_000_000L, "所持金の50%を失い、金庫に入る");
        e.setBalance("p", 2_000_000_000L);
        long loss2 = b.deathPenalty("p", "P", false, now);
        check(loss2 == 300_000_000L && e.balance("p") == 1_700_000_000L, "失う額には上限がある");
        e.setBalance("p", 500_000L);
        check(b.deathPenalty("p", "P", false, now) == 0 && e.balance("p") == 500_000L, "少額は失わない");
        e.setBalance("p", 400_000_000L);
        check(b.deathPenalty("p", "P", true, now) == 0 && e.balance("p") == 400_000_000L, "安全地帯では失わない");
        // 預金は失わない
        e.setBalance("q", 100_000_000L); b.deposit("q", 100_000_000L, now); e.setBalance("q", 10_000_000L);
        b.deathPenalty("q", "Q", false, now);
        check(b.balance("q") == 100_000_000L, "預金は死んでも減らない");
        TradeSettings.set("bank.death.pct", 0.0); e.setBalance("p", 400_000_000L);
        check(b.deathPenalty("p", "P", false, now) == 0, "割合0なら失わない");
        TradeSettings.set("bank.death.pct", 100.0); TradeSettings.set("bank.death.cap", 0.0); e.setBalance("p", 400_000_000L);
        check(b.deathPenalty("p", "P", false, now) == 400_000_000L, "上限0=無制限・100%");
        TradeSettings.set("bank.on", 0.0); e.setBalance("p", 400_000_000L);
        check(b.deathPenalty("p", "P", false, now) == 0, "bank.on=0 なら失わない");
    }

    static void loans() throws Exception {
        GameData d = fresh(); long now = 10_000_000L;
        Bank b = d.bank; Economy e = b.eco;
        Bank.Branch br = built(d, "A", "L");
        check(!b.borrow("u", 1_000_000L, now).ok, "金庫が空だと借りられない");
        b.setVault(br.id, 1_000_000_000L);
        check(b.loanLimit("u") == 20_000_000L, "はじめの限度額");
        check(!b.borrow("u", 30_000_000L, now).ok, "限度額を超えては借りられない");
        check(b.borrow("u", 20_000_000L, now).ok && e.balance("u") == 20_000_000L && b.branch(br.id).vault == 980_000_000L, "借りると金庫から出る");
        check(!b.borrow("u", 1_000_000L, now).ok, "借りているうちは重ねて借りられない");
        check(b.hasLoan("u") && b.owed("u", now) == 20_000_000L, "その日のうちは元金のまま");
        long later = now + 2 * 86_400_000L;
        check(b.owed("u", later) == Math.round(20_000_000L * (1 + 0.02 * 2)), "2日で利息2日分: " + b.owed("u", later));
        e.deposit("u", 5_000_000L);
        check(b.repay("u", later).ok && !b.hasLoan("u") && b.loanLimit("u") == 40_000_000L, "期限内に返すと信用が上がる");
        check(b.branch(br.id).vault > 980_000_000L, "返した分は金庫に戻る");
        // 期限切れ: 財布→預金の順に自動回収
        check(b.borrow("u", 40_000_000L, later).ok, "限度額が増えて借りられる");
        e.setBalance("u", 10_000_000L); b.eco.deposit("u", 0);
        e.deposit("u", 30_000_000L); b.deposit("u", 25_000_000L, later);   // 財布 15M・預金 25M
        long due = later + 6 * 86_400_000L;
        List<Bank.Notice> ns = b.tick(due);
        check(!ns.isEmpty() && ns.stream().anyMatch(n -> n.uuid.equals("u") && n.text.contains("回収")), "期限が過ぎたら回収の知らせ");
        long owed40 = Math.round(40_000_000L * (1 + 0.02 * 6));
        check(e.balance("u") == 0 && b.balance("u") == 0 && b.hasLoan("u"), "財布と預金を回収してもまだ足りない: 財布 " + e.balance("u") + " 預金 " + b.balance("u"));
        check(b.loanLimit("u") < 40_000_000L, "遅れると信用が下がる");
        check(owed40 > 40_000_000L, "利息は元金より増える");
        TradeSettings.set("bank.loan.on", 0.0);
        check(!b.borrow("z", 1_000_000L, due).ok, "loan.on=0 で止まる");
    }

    static void interest() throws Exception {
        GameData d = fresh(); long now = 20_000_000_000L;
        Bank b = d.bank; Economy e = b.eco;
        Bank.Branch br = built(d, "A", "L");
        e.setBalance("u", 1_000_000_000L); b.deposit("u", 1_000_000_000L, now);
        b.setVault(br.id, 100_000_000L);
        b.tick(now);   // 初回の日: 利息が付く
        check(b.balance("u") == 1_000_000_000L + 1_000_000L, "利息 0.1%: " + b.balance("u"));
        check(b.branch(br.id).vault == 99_000_000L, "利息は金庫から出る");
        b.tick(now + 1000);
        check(b.balance("u") == 1_001_000_000L, "同じ日に二重には付かない");
        long vb = b.vaultTotal(); b.setVault(br.id, 0);
        b.tick(now + 86_400_000L);
        check(b.balance("u") == 1_001_000_000L, "金庫が空なら利息は付かない");
        TradeSettings.set("bank.interest.pct", 0.0); b.setVault(br.id, vb);
        b.tick(now + 2 * 86_400_000L);
        check(b.balance("u") == 1_001_000_000L, "利息0なら付かない");
    }

    // 配線の問題を解く(答えはサーバー内にあるので、テストは内部を読んで解く)
    static long T;
    static void solveAll(Bank b, String u, Bank.Branch br) throws Exception {
        java.lang.reflect.Field f = Bank.class.getDeclaredField("heists"); f.setAccessible(true);
        @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) f.get(b);
        Object h = m.get(u);
        java.lang.reflect.Field target = h.getClass().getDeclaredField("target"); target.setAccessible(true);
        b.heistInput(u, "w" + target.getInt(h), T);
        java.lang.reflect.Field lock = h.getClass().getDeclaredField("lock"); lock.setAccessible(true);
        @SuppressWarnings("unchecked") List<Integer> lk = (List<Integer>) lock.get(h);
        for (int p : lk) b.heistInput(u, "p" + p, T);
        java.lang.reflect.Field code = h.getClass().getDeclaredField("code"); code.setAccessible(true);
        java.lang.reflect.Field cur = h.getClass().getDeclaredField("cur"); cur.setAccessible(true);
        int c = code.getInt(h);
        while (cur.getInt(h) != c) b.heistInput(u, cur.getInt(h) < c ? (c - cur.getInt(h) >= 10 ? "+10" : "+1") : (cur.getInt(h) - c >= 10 ? "-10" : "-1"), T);
        b.heistInput(u, "ok", T);
    }

    static void heist() throws Exception {
        GameData d = fresh(); long now = 50_000_000_000L;
        Bank b = d.bank; Economy e = b.eco;
        Bank.Branch br = built(d, "A", "L");
        check(b.heistBlock("t", br.id, now) != null && b.heistBlock("t", br.id, now).contains("お金"), "金庫が空だと挑めない");
        b.setVault(br.id, 1_000_000_000L);
        check(b.heistBlock("t", "nope", now) != null, "ない銀行には挑めない");
        // ---- 成功(警報なし): 金庫の15%
        check(b.startHeist("t", br.id, 123L, 0, now).ok && b.inHeist("t"), "挑戦開始");
        check(b.heistBlock("t2", br.id, now) != null && b.heistBlock("t2", br.id, now).contains("挑戦中"), "同じ金庫に同時には挑めない");
        TrainGames.Frame f0 = b.heistFrame("t");
        check(f0.title.contains("1/3") && f0.buttons.size() == 5 && f0.lines.size() >= 3, "最初の画面: 配線の5本と手がかり");
        T = now; solveAll(b, "t", br);
        Bank.HeistResult r = b.takeResult("t");
        check(r != null && r.ok && r.alarms == 0 && r.loot == 150_000_000L && e.balance("t") == 150_000_000L, "成功: 金庫の15%を手に入れる: " + (r == null ? null : r.loot));
        check(b.branch(br.id).vault == 850_000_000L && !b.inHeist("t"), "金庫から減る");
        check(b.heistBlock("t", br.id, now + 1000) != null, "すぐには再挑戦できない");
        check(b.heistBlock("t2", br.id, now + 1000) != null && b.heistBlock("t2", br.id, now + 1000).contains("警備"), "同じ金庫は、別の人もしばらく挑めない");
        check(b.heistBlock("t", br.id, now + 13 * H) == null, "クールダウンが過ぎれば挑める");
        // ---- 失敗: 配線を3回まちがえる → 罰金(財布10%、上限5000万)と警報
        e.setBalance("x", 300_000_000L);
        long n2 = now + 20 * H;
        check(b.startHeist("x", br.id, 77L, 0, n2).ok, "挑戦(失敗用)");
        java.lang.reflect.Field hf = Bank.class.getDeclaredField("heists"); hf.setAccessible(true);
        @SuppressWarnings("unchecked") Map<String, Object> hm = (Map<String, Object>) hf.get(b);
        Object h = hm.get("x"); java.lang.reflect.Field tg = h.getClass().getDeclaredField("target"); tg.setAccessible(true);
        int tgt = tg.getInt(h), wrong = 0;
        for (int i = 0; i < 5 && wrong < 3; i++) if (i != tgt) { b.heistInput("x", "w" + i, n2); wrong++; }
        Bank.HeistResult rf = b.takeResult("x");
        check(rf != null && !rf.ok && rf.alarms == 3 && rf.fine == 30_000_000L && e.balance("x") == 270_000_000L, "失敗: 罰金は財布の10%: " + (rf == null ? null : rf.fine));
        check(b.alarmOn(br.id, n2 + 60_000L) && !b.alarmOn(br.id, n2 + 11 * 60_000L), "警報は10分間鳴る");
        // ---- 警報つきの成功(取り分が減る)
        long n3 = n2 + 40 * H;
        long v0 = b.branch(br.id).vault;
        b.startHeist("y", br.id, 9L, 0, n3);
        Object hy = hm.get("y"); int ty = tg.getInt(hy);
        int bad = ty == 0 ? 1 : 0;
        b.heistInput("y", "w" + bad, n3);
        T = n3; solveAll(b, "y", br);
        Bank.HeistResult ry = b.takeResult("y");
        check(ry != null && ry.ok && ry.alarms == 1 && ry.loot == Math.round(v0 * 0.15 * 0.75), "警報1回の成功は取り分が75%: " + (ry == null ? null : ry.loot));
        // ---- 上限
        TradeSettings.set("bank.heist.cap", 1_000_000.0); long n4 = n3 + 40 * H;
        b.setVault(br.id, 1_000_000_000L);
        b.startHeist("z", br.id, 5L, 0, n4); T = n4; solveAll(b, "z", br);
        Bank.HeistResult rz = b.takeResult("z");
        check(rz != null && rz.ok && rz.loot == 1_000_000L, "1回に盗める額の上限");
        // ---- 途中でやめる
        long n5 = n4 + 40 * H; e.setBalance("w", 100_000_000L);
        b.startHeist("w", br.id, 3L, 0, n5);
        b.heistAbort("w", n5);
        Bank.HeistResult rw = b.takeResult("w");
        check(rw != null && !rw.ok && rw.fine == 5_000_000L && !b.inHeist("w"), "やめると罰金は半分: " + (rw == null ? null : rw.fine));
        // ---- 手がかりだけで1本に決まる(曖昧でない): 何度作っても、手がかりを全部満たすのは目的の線だけ
        for (long seed = 0; seed < 300; seed++) {
            Object hh = newHeist(br.id, seed);
            java.lang.reflect.Field pf = hh.getClass().getDeclaredField("clues"); pf.setAccessible(true);
            @SuppressWarnings("unchecked") List<String> cl = (List<String>) pf.get(hh);
            check(!cl.isEmpty() && cl.size() <= 6, "手がかりの数: " + cl.size());
            java.lang.reflect.Field af = hh.getClass().getDeclaredField("aliveCount"); af.setAccessible(true);
            check(af.getInt(hh) == 1, "手がかりで目的の線が1本に決まる(seed " + seed + ")");
        }
        // ---- 鍵の失敗(ミスで警報)・暗証の失敗
        long n6 = n5 + 40 * H;
        TradeSettings.set("bank.heist.maxAlarm", 1.0);
        b.startHeist("k", br.id, 11L, 0, n6);
        Object hk = hm.get("k"); b.heistInput("k", "w" + tg.getInt(hk), n6);
        java.lang.reflect.Field lk = hk.getClass().getDeclaredField("lock"); lk.setAccessible(true);
        @SuppressWarnings("unchecked") List<Integer> lock = (List<Integer>) lk.get(hk);
        List<Integer> wrongOrder = new ArrayList<>(lock); Collections.reverse(wrongOrder);
        if (wrongOrder.equals(lock)) { wrongOrder.clear(); wrongOrder.addAll(Arrays.asList(1, 2, 3, 4)); Collections.rotate(wrongOrder, 1); }
        for (int i = 0; i < 6; i++) { for (int p : new ArrayList<>(wrongOrder)) b.heistInput("k", "p" + p, n6); }
        Bank.HeistResult rk = b.takeResult("k");
        check(rk != null && !rk.ok && rk.alarms == 1, "鍵を開けられないと警報(maxAlarm=1 なら失敗)");
        // 助け(aid)で試行が増える
        TradeSettings.reset(); long n7 = n6 + 80 * H;
        b.setVault(br.id, 1_000_000_000L);
        b.startHeist("a", br.id, 21L, 3, n7);
        Object ha = hm.get("a"); b.heistInput("a", "w" + tg.getInt(ha), n7);
        java.lang.reflect.Field tr = ha.getClass().getDeclaredField("tries"); tr.setAccessible(true);
        check(tr.getInt(ha) == 9, "仲間の助けで、鍵のやり直しが増える");
        b.heistAbort("a", n7); b.takeResult("a");
        TradeSettings.set("bank.heist.on", 0.0);
        check(b.heistBlock("t", br.id, n7 + 100 * H) != null, "heist.on=0 で止まる");
    }

    static Object newHeist(String branchId, long seed) throws Exception {
        Class<?> c = Class.forName("com.keiba.core.Bank$Heist");
        java.lang.reflect.Constructor<?> k = c.getDeclaredConstructor(String.class, Rng.class, int.class); k.setAccessible(true);
        return k.newInstance(branchId, new Rng(seed), 0);
    }

    static void persistence() throws Exception {
        GameData d = fresh(); long now = 90_000_000_000L;
        Bank.Branch br = built(d, "永続", "L");
        d.bank.setVault(br.id, 123_000_000L);
        d.bank.eco.setBalance("u", 50_000_000L); d.bank.deposit("u", 50_000_000L, now);
        d.bank.setLevel(br.id, 4);
        GameData d2 = new GameData(d.store); d2.load(); d2.bank.eco = new Economy(d.store);
        Bank.Branch b2 = d2.bank.branch(br.id);
        check(b2 != null && b2.built && b2.vault == 123_000_000L && b2.level == 4 && b2.large() && b2.name.equals("永続"), "支店・金庫は再起動しても残る");
        check(d2.bank.balance("u") == 50_000_000L, "預金は再起動しても残る");
        check(d2.bank.addBranch("次", "S", "minecraft:overworld", 1, 1, 1, 5).id.equals("bk2") && d2.bank.branch("bk2").rot == 1, "支店IDは続き番号・向きは0〜3");
        Map<String, Object> v = d2.bank.view("u", now);
        check(((Number) v.get("balance")).longValue() == 50_000_000L && ((List<?>) v.get("branches")).size() == 2, "画面用の表示");
        check(((Number) d2.bank.adminView().get("deposits")).longValue() == 50_000_000L, "管理の表示: 預金の合計");
        check(d2.bank.removeBranch("bk2") && d2.bank.branch("bk2") == null, "支店を外せる");
    }
}
