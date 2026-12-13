package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.*;

/** シンジケート(種牡馬の共同保有)の自己テスト。 */
public class SyndicateTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static final long T0 = TradeTests.T0, HOUR = 3_600_000L;

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("SyndicateTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        TradeSettings.reset();
        TradeTests.Env e = TradeTests.env();
        GameData data = e.data; Economy eco = e.eco; Syndicates sy = data.syndicates;
        Horse stud = TradeTests.playerHorse(e, "own", "名種牡馬", 901, Sex.COLT, 6, T0);
        stud.wins = 8; stud.g1Wins = 2; stud.earnings = 900000; Lifecycle.retire(stud); stud.studAvailable = true; stud.studFee = 50_000_000L; data.saveHorse(stud);
        Horse filly = TradeTests.playerHorse(e, "own", "牝馬", 902, Sex.FILLY, 5, T0);
        Horse young = TradeTests.playerHorse(e, "own", "若駒", 903, Sex.COLT, 3, T0);
        Horse other = TradeTests.playerHorse(e, "zzz", "他人の種牡馬", 904, Sex.COLT, 6, T0); Lifecycle.retire(other); data.saveHorse(other);

        // ---- 組成の条件
        check(sy.eligible(stud, "own") == null, "引退した牡馬は組める");
        check(sy.eligible(filly, "own") != null, "牝馬は組めない");
        check(sy.eligible(young, "own") != null, "現役の馬は組めない");
        check(sy.eligible(other, "own") != null, "他人の馬は組めない");
        Map<String, Object> sg = sy.suggest(stud, T0);
        check(Json.l(sg, "price", 0) >= TradeSettings.l("syn.minPrice") && Json.i(sg, "total", 0) >= 2, "おすすめの口数と価格");
        check(!sy.open("own", "Owner", stud.id, 1, 5_000_000, 0, T0).ok, "口数が少なすぎる");
        check(!sy.open("own", "Owner", stud.id, 40, 10, 0, T0).ok, "安すぎる");
        check(!sy.open("own", "Owner", filly.id, 40, 5_000_000, 0, T0).ok, "牝馬では組めない");
        Syndicates.Res o = sy.open("own", "Owner", stud.id, 40, 5_000_000, 0, T0);
        check(o.ok, "組成 " + o.message);
        Syndicates.Syn s = sy.get(o.id);
        check(s.ownerKeep >= 8 && s.available() == 40 - s.ownerKeep, "馬主が持つ口は最低2割(" + s.ownerKeep + ")");
        check(data.horse(stud.id).clubId.equals("syn:" + s.id), "馬に印が付く");
        check(!sy.open("own", "Owner", stud.id, 40, 5_000_000, 0, T0).ok, "二重には組めない");
        check(!e.market.list("own", "Owner", stud.id, 10_000_000L, new ArrayList<>(), new ArrayList<>(), 0, T0).ok, "シンジケートの馬は売れない");

        // ---- 口の購入(プレイヤーも視聴者も)
        eco.setBalance("p1", 1_000_000_000L); eco.setBalance("viewer:v1", 1_000_000_000L); eco.setBalance("own", 0);
        check(!sy.buy(eco, s.id, "own", "Owner", 1, T0).ok, "自分の口は買えない");
        check(!sy.buy(eco, s.id, "p1", "P1", 0, T0).ok, "0口は買えない");
        check(!sy.buy(eco, s.id, "p1", "P1", 99, T0).ok, "残りより多くは買えない");
        int maxHold = Math.max(1, (int) Math.floor(40 * TradeSettings.get("syn.maxHoldPct") / 100.0));
        check(!sy.buy(eco, s.id, "p1", "P1", maxHold + 1, T0).ok, "1人の上限(" + maxHold + "口)");
        check(sy.buy(eco, s.id, "p1", "P1", 4, T0).ok, "プレイヤーが買う");
        check(eco.balance("own") == 4 * 5_000_000L && eco.balance("p1") == 1_000_000_000L - 4 * 5_000_000L, "代金は馬主へ");
        check(sy.buy(eco, s.id, "viewer:v1", "V1", 6, T0).ok, "視聴者も買える");
        check(!sy.buy(eco, s.id, "p1", "P1", maxHold, T0).ok, "追加で上限を超えて買えない");
        eco.setBalance("poor", 10);
        check(!sy.buy(eco, s.id, "poor", "Poor", 1, T0).ok, "残高が足りない");

        // ---- 割引と配当
        long base = 50_000_000L;
        check(sy.memberFee("p1", data.horse(stud.id), base) == base - Math.round(base * TradeSettings.get("syn.memberDiscountPct") / 100.0), "出資者は種付け料が割引");
        check(sy.memberFee("nobody", data.horse(stud.id), base) == base, "出資者でなければ割引なし");
        long ownBefore = eco.balance("own"), p1b = eco.balance("p1"), v1b = eco.balance("viewer:v1");
        long gotOwner = sy.payFee(eco, data.horse(stud.id), "own", 10_000_000L, T0 + HOUR);
        long pool = Math.round(10_000_000L * TradeSettings.get("syn.feeSharePct") / 100.0);
        check(eco.balance("p1") - p1b == pool * 4 / 40, "p1(4口)の配当");
        check(eco.balance("viewer:v1") - v1b == pool * 6 / 40, "視聴者(6口)の配当");
        check(eco.balance("own") - ownBefore == gotOwner && gotOwner == 10_000_000L - pool * 4 / 40 - pool * 6 / 40, "残りは馬主へ");
        long sum = (eco.balance("p1") - p1b) + (eco.balance("viewer:v1") - v1b) + (eco.balance("own") - ownBefore);
        check(sum == 10_000_000L, "お金が増えも減りもしない");
        check(s.matings == 1 && s.feeTotal == 10_000_000L && s.earned.get("p1") == pool * 4 / 40, "配当の記録");
        // ふつうの種牡馬は全額を馬主へ
        long ob = eco.balance("zzz");
        sy.payFee(eco, data.horse(other.id), "zzz", 1_000_000L, T0);
        check(eco.balance("zzz") - ob == 1_000_000L, "シンジケートでない種牡馬は全額が馬主へ");

        // ---- 実際の種付け(Ranch.breed)
        Ranch rn = new Ranch(data, eco);
        Horse mare = TradeTests.playerHorse(e, "p1", "繁殖牝馬", 905, Sex.FILLY, 6, T0); Lifecycle.retire(mare); data.saveHorse(mare);
        long fee = data.horse(stud.id).studFee;
        eco.setBalance("p1", 1_000_000_000L);
        long ownB = eco.balance("own"), vB = eco.balance("viewer:v1"), pB = eco.balance("p1");
        Ranch.Res br = rn.breed("p1", mare.id, stud.id, false, T0 + 2 * HOUR);
        if (br.ok) {
            long expectFee = fee - Math.round(fee * TradeSettings.get("syn.memberDiscountPct") / 100.0);
            long p1Div = Math.round(expectFee * TradeSettings.get("syn.feeSharePct") / 100.0) * 4 / 40;
            check(pB - eco.balance("p1") == expectFee - p1Div, "実際の種付けで割引後の料金を払い、配当を受ける");
            check(eco.balance("viewer:v1") > vB, "種付けの配当が視聴者の出資者へ入る");
            check(eco.balance("own") > ownB, "馬主にも入る");
        } else check(false, "実際の種付け " + br.message);

        // ---- 口の転売
        check(!sy.listShares(s.id, "p1", "P1", 5, 6_000_000, T0).ok, "持っている口より多くは出せない");
        check(!sy.listShares(s.id, "nobody", "N", 1, 6_000_000, T0).ok, "持っていない人は出せない");
        Syndicates.Res l = sy.listShares(s.id, "p1", "P1", 2, 6_000_000, T0);
        check(l.ok, "転売の掲示");
        check(!sy.buyListing(eco, s.id, l.id, "p1", "P1", 1, T0).ok, "自分の掲示は買えない");
        check(!sy.buyListing(eco, s.id, l.id, "own", "Owner", 1, T0).ok, "馬主は口を買えない");
        check(!sy.buyListing(eco, s.id, l.id, "poor", "Poor", 1, T0).ok, "残高不足");
        eco.setBalance("p2", 100_000_000L);
        long sellerB = eco.balance("p1");
        Syndicates.Res bl = sy.buyListing(eco, s.id, l.id, "p2", "P2", 1, T0);
        check(bl.ok, "掲示の口を買う " + bl.message);
        long tf = Math.round(6_000_000L * TradeSettings.get("syn.tradeFeePct") / 100.0);
        check(eco.balance("p1") - sellerB == 6_000_000L - tf && eco.balance("p2") == 100_000_000L - 6_000_000L, "売り手は手数料を引いて受け取る");
        check(s.holders.get("p1") == 3 && s.holders.get("p2") == 1, "口が移る");
        check(s.listings.size() == 1 && s.listings.get(0).shares == 1, "掲示の残り");
        check(sy.unlist(s.id, l.id, "p2", T0).ok == false && sy.unlist(s.id, l.id, "p1", T0).ok, "取り下げは本人だけ");
        Map<String, Object> v = sy.view(s, "p1", T0);
        check(Json.i(Json.obj(v, "mine"), "shares", 0) == 3 && Json.i(v, "sold", 0) == s.sold(), "表示データ");
        check(sy.holdingsOf("viewer:v1").size() == 1 && sy.holdingsOf("p2").size() == 1, "出資している一覧");

        // ---- 解散・死去
        check(!sy.dissolve(s.id, "own", false, T0).ok, "出資者がいる間は解散できない");
        Horse d = data.horse(stud.id); d.deceased = true; data.saveHorse(d);
        sy.tick(T0 + 5 * HOUR);
        check(sy.get(s.id).state == Syndicates.State.ENDED && sy.activeOf(stud.id) == null, "種牡馬が亡くなると終了");
        check(data.horse(stud.id).clubId.isEmpty(), "印が外れる");
        check(!Notices.list(data.store, "viewer:v1", 20).isEmpty(), "出資者に知らせる");
        // 出資者がいなければ解散できる
        Horse st2 = TradeTests.playerHorse(e, "own", "二頭目", 906, Sex.COLT, 7, T0); Lifecycle.retire(st2); data.saveHorse(st2);
        Syndicates.Res o2 = sy.open("own", "Owner", st2.id, 10, 5_000_000, 0, T0);
        check(o2.ok && sy.dissolve(o2.id, "own", false, T0).ok && data.horse(st2.id).clubId.isEmpty(), "売れていなければ解散できる");
        // 設定
        TradeSettings.set("syn.enabled", 0);
        check(!sy.open("own", "Owner", st2.id, 10, 5_000_000, 0, T0).ok, "無効にすると組めない");
        TradeSettings.reset();
        // 再読み込み
        GameData d2 = new GameData(data.store); d2.load();
        check(d2.syndicates.get(s.id) != null && d2.syndicates.get(s.id).holders.size() == 3, "再起動しても残る");
        check(Syndicates.enabled(), "既定は有効");
    }
}
