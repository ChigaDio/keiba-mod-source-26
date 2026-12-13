package com.keiba.core;

import java.nio.file.Files;
import java.util.*;

/** 地下競馬のイベント(警察の手入れ・査察・ギャング・情報屋・大富豪・闇商人)の自己テスト。 */
public class UgEventsTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("UgEventsTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void passport(Store s, String uuid, int rank) { s.putMap(Store.NS_BLACK, uuid, Json.map("ever", true, "rank", rank)); }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-ugev"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        UgEvents ev = data.ugEvents;
        RaceDef ug = Underground.races().get(0);
        RaceInstance inst = new RaceInstance(); inst.id = "ugi1"; inst.raceId = ug.id; inst.venueId = Underground.VENUE_ID;
        passport(store, "u1", 1); passport(store, "u2", 5); passport(store, "u3", 1);
        long now = 10_000_000L;
        check(ev.activeKind(now) == null && ev.currentSeq() == 0, "最初はイベントなし");
        check(ev.view(null, "nobody", now) == null, "裏パスポートが無い人には見せない");

        // ---- 警察の手入れ
        Map<String, Object> e = ev.start(UgEvents.Kind.RAID, inst, now);
        check(e != null && ev.activeKind(now) == UgEvents.Kind.RAID && ev.currentSeq() == 1, "手入れが起きる");
        check(ev.start(UgEvents.Kind.SEIZE, inst, now) == null, "起きている間は重ならない");
        check(ev.blockedReason(inst, "u1", now) != null, "手入れ中は馬券・登録が止まる");
        RaceInstance normal = new RaceInstance(); normal.id = "n1"; normal.raceId = Jackpot.RACE_ID; normal.venueId = "tokyo";
        check(ev.blockedReason(normal, "u1", now) == null, "ふつうのレースは止まらない");
        eco.deposit("u1", 500_000_000L); eco.deposit("u2", 500_000_000L); eco.deposit("u3", 1_000L);
        long b0 = eco.balance("u1");
        UgEvents.Res r = ev.bribe(eco, "u1", now);
        check(r.ok && eco.balance("u1") == b0 - ev.bribeCost("u1"), "賄賂で見逃してもらえる(" + r.message + ")");
        check(ev.blockedReason(inst, "u1", now) == null, "手を回した人は通る");
        check(!ev.bribe(eco, "u1", now).ok, "二重には払えない");
        check(!ev.bribe(eco, "u3", now).ok, "お金が足りない人は払えない");
        check(!ev.bribe(eco, "nobody", now).ok, "裏パスポートが無い人は払えない");
        long f2 = ev.catchPresent(eco, "u2", now);
        check(f2 == 0, "ランクが高い人は見逃される");
        long f3 = ev.catchPresent(eco, "u3", now);
        check(f3 > 0 && f3 <= 1_000L && eco.balance("u3") == 1_000L - f3, "お金が足りなければ、ある分だけ罰金 (" + f3 + ")");
        check(ev.catchPresent(eco, "u3", now) == 0, "同じ手入れで二重に捕まらない");
        check(ev.catchPresent(eco, "u1", now) == 0, "手を回した人は捕まらない");
        Map<String, Object> v = ev.view(null, "u3", now);
        check(v != null && v.get("active") != null && Json.str(Json.obj(v, "active"), "kind", "").equals("RAID"), "画面用の情報");
        check(Json.b(Json.obj(v, "active"), "canBribe", false), "手を回せると表示");
        // 時間が過ぎると終わり
        long later = now + TradeSettings.l("ug.event.durMin") * 60_000L + 1;
        check(ev.activeKind(later) == null && ev.blockedReason(inst, "u3", later) == null, "時間が過ぎれば手入れは終わる");
        ev.tick(null, later);
        check(ev.view(null, "u3", later).get("active") == null, "終わると表示も消える");
        check(((List<?>) ev.view(null, "u3", later).get("history")).size() == 1, "履歴に残る");
        // 視聴者は費用が小さい
        check(ev.bribeCost("viewer:v1") < ev.bribeCost("u1"), "視聴者の費用は小さい");

        // ---- 特捜の査察
        now = later + 30L * 60_000L;
        ev.tick(null, now);   // 終了処理
        ev.start(UgEvents.Kind.SEIZE, inst, now);
        check(ev.brokerDiscountPct(now) == 0, "闇商人でなければ割引なし");
        List<Settlement.Payment> pays = new ArrayList<>();
        pays.add(new Settlement.Payment("u1", 1_000_000L, "的中払戻 地下 単勝"));
        pays.add(new Settlement.Payment("u2", 2_000_000L, "的中払戻 地下 単勝"));
        pays.add(new Settlement.Payment("u2", 5_000_000L, "地下 1着賞金", "h1"));
        ev.bribe(eco, "u1", now);
        List<String> msgs = new ArrayList<>();
        ev.onSettle(inst, pays, msgs, "u2", "h1", now);
        long seized = Math.round(2_000_000L * TradeSettings.get("ug.seizePct") / 100.0);
        check(pays.get(0).amount == 1_000_000L, "手を回した人は押収されない");
        check(pays.get(1).amount == 2_000_000L - seized, "払戻から一部が押収される (" + pays.get(1).amount + ")");
        check(pays.get(2).amount == 5_000_000L, "賞金は押収の対象外");
        check(!msgs.isEmpty(), "知らせが出る");
        List<Settlement.Payment> p2 = new ArrayList<>(pays);
        ev.onSettle(inst, p2, new ArrayList<>(), "u2", "h1", now);
        check(p2.get(1).amount == pays.get(1).amount, "二重に引かれない");

        // ---- ギャング
        now += 30L * 60_000L; ev.tick(null, now);
        ev.start(UgEvents.Kind.GANG, inst, now);
        List<Settlement.Payment> g = new ArrayList<>();
        g.add(new Settlement.Payment("u2", 10_000_000L, "地下 1着賞金", "h1"));
        g.add(new Settlement.Payment("u1", 1_000_000L, "的中払戻 地下 単勝"));
        ev.onSettle(inst, g, new ArrayList<>(), "u2", "h1", now);
        long cut = Math.round(10_000_000L * TradeSettings.get("ug.gangPct") / 100.0);
        check(g.get(0).amount == 10_000_000L - cut, "賞金の一部をギャングが持っていく");
        check(g.get(1).amount == 1_000_000L, "払戻には手を出さない");

        // ---- 大富豪
        now += 30L * 60_000L; ev.tick(null, now);
        ev.start(UgEvents.Kind.TYCOON, inst, now);
        List<Settlement.Payment> t = new ArrayList<>();
        t.add(new Settlement.Payment("u2", 1_000L, "地下 1着賞金", "h1"));
        ev.onSettle(inst, t, new ArrayList<>(), "u2", "h1", now);
        check(t.size() == 2 && t.get(1).amount == TradeSettings.l("ug.tycoonBonus") && t.get(1).playerId.equals("u2"), "優勝馬の馬主に祝儀");
        List<Settlement.Payment> t2 = new ArrayList<>();
        ev.start(UgEvents.Kind.TYCOON, inst, now);   // まだ起きている最中
        ev.onSettle(inst, t2, new ArrayList<>(), "cpu:abc", "h2", now);
        check(t2.isEmpty(), "CPUの馬主には出ない");

        // ---- 闇商人
        now += 30L * 60_000L; ev.tick(null, now);
        ev.start(UgEvents.Kind.BROKER, inst, now);
        check(ev.brokerDiscountPct(now) == TradeSettings.get("ug.brokerPct"), "闇商人の間は割引");
        BlackMarket bm = new BlackMarket(data, eco, null);
        eco.deposit("u2", 5_000_000_000L);
        String item = null;
        for (SpecialItems.Item it : SpecialItems.catalog()) if (it.kind != SpecialItems.Kind.PASSPORT && !it.hidden && it.rank <= 1) { item = it.id; break; }
        if (item != null) {
            long before = eco.balance("u2");
            Ranch.Res br = bm.buy("u2", item, 1, "", now);
            long paid = before - eco.balance("u2");
            long base = SpecialItems.get(item).price;
            check(br.ok && paid < base && paid >= 0, "割引で買える (" + paid + " < " + base + ")");
        }

        // ---- 情報屋
        now += 30L * 60_000L; ev.tick(null, now);
        ev.start(UgEvents.Kind.INFORMANT, inst, now);
        check(ev.tipFor(null, "u2", now).isEmpty(), "買う前は耳打ちなし");
        long bb = eco.balance("u2");
        check(ev.buyTip(eco, "u2", now).ok && eco.balance("u2") == bb - ev.tipCost("u2"), "情報を買える");
        check(!ev.buyTip(eco, "u2", now).ok, "二重には買えない");
        Map<String, Object> iv = Json.obj(ev.view(null, "u2", now), "active");
        check(Json.b(iv, "tipBought", false) && !Json.b(iv, "canBuyTip", true), "買った表示");

        // ---- 保存と読み込み
        GameData d2 = new GameData(store); d2.load();
        check(d2.ugEvents.activeKind(now) == UgEvents.Kind.INFORMANT && d2.ugEvents.currentSeq() == ev.currentSeq(), "再起動しても続く");
        check(Json.obj(d2.ugEvents.currentRaw(now), "buyers").containsKey("u2"), "買った人も残る");

        // ---- 設定で止められる
        TradeSettings.set("ug.event.enabled", 0);
        check(!UgEvents.enabled(), "設定で止められる");
        TradeSettings.reset();
        TradeSettings.set("ug.enabled", 0);
        check(ev.view(null, "u2", now) == null, "地下競馬を閉じると見えない");
        TradeSettings.reset();
        // 終了させる
        check(ev.endNow(now) && ev.activeKind(now) == null, "管理から終わらせられる");
    }
}
