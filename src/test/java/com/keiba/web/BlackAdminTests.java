package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.*;
import com.keiba.core.SpecialItems.Item;
import java.util.*;

/** 闇市の管理(アイテムの効果・価格の変更、新規追加、全体の倍率、エサの変更と追加)。 */
public class BlackAdminTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    @SuppressWarnings("unchecked")
    static Map<String, Object> call(Store st, String method, String path, Map<String, Object> in) {
        String[] seg = path.split("/");
        return (Map<String, Object>) BlackAdminApi.handle(st, method, seg, in);
    }
    static Item find(String id) { return SpecialItems.get(id); }
    static boolean ok(Map<String, Object> r) { return Json.b(r, "ok", false); }

    public static void main(String[] a) throws Exception {
        TradeSettings.reset(); BlackConfig.clear();
        TradeSettings.set("black.talkGapSec", 0);
        Store store = new JsonFileStore(java.nio.file.Files.createTempDirectory("keiba-blackadm"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        BlackMarket bm = new BlackMarket(data, eco, null);
        String U = "u-a";
        eco.setBalance(U, 90_000_000_000_000L);
        store.putMap(Store.NS_BLACK, U, Json.map("ever", true, "rank", 5));
        long now = System.currentTimeMillis();

        // ---- 一覧
        Map<String, Object> v = call(store, "GET", "black-items", Json.map());
        List<Object> rows = Json.list(v, "items");
        check(rows.size() >= 40 && Json.obj(v, "scales").containsKey("price") && Json.list(v, "kinds").size() >= 7, "一覧に標準のアイテムと全体の倍率が出る: " + rows.size());
        long feedRows = rows.stream().filter(o -> Json.b(Json.obj0(o), "feed", false)).count();
        check(feedRows >= 5, "強いエサのアイテムも一覧に出る: " + feedRows);

        // ---- 標準アイテムの効果・価格・名前を変える
        Item before = find("boost_r1");
        Map<String, Object> r = call(store, "POST", "black-items", Json.map("id", "boost_r1", "pct", 9, "races", 4, "price", 7_500_000, "name", "闘志の薬(4レース)"));
        check(ok(r), "標準アイテムを変更できる: " + r);
        Item after = find("boost_r1");
        check(after.pct == 9.0 && after.races == 4 && after.price == 7_500_000L && after.name.equals("闘志の薬(4レース)"), "効果・持続・価格・名前が変わる: " + after.pct + "/" + after.races + "/" + after.price);
        check(after.text.contains("+9%") && after.text.contains("次の4レース"), "説明文も新しい数値になる: " + after.text);
        check(!after.text.contains("締め切") && !after.text.contains("結果は"), "説明文に「結果は締め切りで決まる」とは書かない");
        check(Json.b(Json.obj0(((Map<?, ?>) rows.stream().filter(o -> "boost_r1".equals(Json.str(Json.obj0(Json.obj0(o).get("item")), "id", ""))).findFirst().get())), "changed", false) == false, "(変更前の一覧は変更なし)");
        // 保存して読み直しても残る
        BlackConfig.load(store);
        check(find("boost_r1").pct == 9.0 && find("boost_r1").price == 7_500_000L, "保存され、読み込み直しても残る");
        // 全体の倍率
        TradeSettings.set("black.priceScale", 2.0);
        check(find("boost_r1").price == 15_000_000L, "全体の値段の倍率がかかる");
        r = call(store, "POST", "black-items/scale", Json.map("key", "price", "mult", 0.5));
        check(ok(r) || r.containsKey("message"), "倍率を掛けられる");
        check(Math.abs(TradeSettings.get("black.priceScale") - 1.0) < 1e-9 && find("boost_r1").price == 7_500_000L, "倍率 ×0.5 を掛けると 2→1 になる: " + TradeSettings.get("black.priceScale"));
        r = call(store, "POST", "black-items/scale", Json.map("key", "effect", "value", 2.0));
        check(find("boost_r1").pct == 18.0 && find("boost_r1").text.contains("+18%"), "効き目の倍率で、効果と説明文がそろって変わる: " + find("boost_r1").text);
        call(store, "POST", "black-items/scale", Json.map("key", "effect", "value", 1.0));
        check(!ok(call(store, "POST", "black-items/scale", Json.map("key", "nonexistent", "mult", 2))), "知らない倍率キーは断る");
        // 標準に戻す
        r = call(store, "DELETE", "black-items/boost_r1", null);
        check(ok(r) && find("boost_r1").pct == before.pct && find("boost_r1").races == before.races && find("boost_r1").price == before.price, "標準に戻せる");
        check(!ok(call(store, "DELETE", "black-items/coat_bay", null)), "変更していない標準アイテムは削除できない");

        // ---- 変更の検証(足りない値は断る)
        r = call(store, "POST", "black-items", Json.map("id", "boost_r1", "pct", 0));
        check(!ok(r) && Json.str(r, "error", "").contains("割合"), "効果が0%になる変更は断る: " + r.get("error"));
        r = call(store, "POST", "black-items", Json.map("id", "boost_r1", "races", 0, "minutes", 0));
        check(!ok(r), "持続が無くなる変更は断る");
        check(find("boost_r1").pct == before.pct, "断った変更は反映されない");

        // ---- 販売停止
        call(store, "POST", "black-items", Json.map("id", "coat_bay", "hidden", true));
        check(find("coat_bay") != null && find("coat_bay").hidden && SpecialItems.onSale().stream().noneMatch(i -> i.id.equals("coat_bay")), "販売停止にしても、持っている人は使える(お店には並ばない)");
        check(!bm.buy(U, "coat_bay", 1, "sale", now).ok, "販売停止のアイテムは買えない");
        call(store, "POST", "black-items", Json.map("id", "coat_bay", "hidden", false));
        check(bm.buy(U, "coat_bay", 1, "sale", now).ok, "販売を再開すると買える");

        // ---- 新しいアイテム
        Map<String, Object> mk = Json.map("create", true, "id", "boost_x", "name", "神速の薬", "kind", "BOOST", "rank", 2, "price", 4_000_000, "stat", 0, "pct", 20, "minutes", 15, "races", 0);
        r = call(store, "POST", "black-items", mk);
        check(ok(r), "新しいアイテムを追加できる: " + r.get("error"));
        Item x = find("boost_x");
        check(x != null && x.kind == SpecialItems.Kind.BOOST && x.stat == 0 && x.pct == 20 && x.minutes == 15 && !x.builtin && x.raceRelated, "追加したアイテムの中身");
        check(x.text.contains("スピード") && x.text.contains("+20%") && x.text.contains("15分") && x.text.contains("出走受付中のみ"), "追加アイテムの説明文が自動で正しく作られる: " + x.text);
        check(x.price == 4_000_000L && x.rank == 2, "価格とランク");
        check(!ok(call(store, "POST", "black-items", mk)), "同じIDは追加できない");
        Map<String, Object> bad = new LinkedHashMap<>(mk); bad.put("id", "Bad ID");
        check(!ok(call(store, "POST", "black-items", bad)), "IDの形が違うと断る");
        bad = new LinkedHashMap<>(mk); bad.put("id", "coat_bay");
        check(!ok(call(store, "POST", "black-items", bad)), "標準のIDとは重ねられない");
        bad = new LinkedHashMap<>(mk); bad.put("id", "boost_y"); bad.put("pct", 0);
        check(!ok(call(store, "POST", "black-items", bad)), "効果の無い追加は断る");
        bad = new LinkedHashMap<>(mk); bad.put("id", "boost_z"); bad.put("kind", "PASSPORT");
        check(!ok(call(store, "POST", "black-items", bad)), "パスポートは作れない");
        // 追加した他の種類
        check(ok(call(store, "POST", "black-items", Json.map("create", true, "id", "sab_x", "name", "霧の粉", "kind", "SABOTAGE", "sabType", "stat", "rank", 3, "price", 5_000_000, "stat", 1, "pct", 7, "races", 2))), "妨害を追加");
        check(find("sab_x").pct == -7 && find("sab_x").hostile && find("sab_x").text.contains("スタミナ") && find("sab_x").text.contains("−7%"), "妨害の説明: " + find("sab_x").text);
        check(ok(call(store, "POST", "black-items", Json.map("create", true, "id", "tune_x", "name", "回復水", "kind", "TUNE", "rank", 1, "price", 1_000_000, "fatigue", 50, "health", 10))), "調子・疲れを追加");
        check(find("tune_x").text.contains("疲れを50減らす") && find("tune_x").text.contains("健康を10回復"), "調子の説明: " + find("tune_x").text);
        check(ok(call(store, "POST", "black-items", Json.map("create", true, "id", "coat_x", "name", "白の粉", "kind", "COAT", "coat", "white", "rank", 5, "price", 1_000_000))), "毛色を追加");
        check(ok(call(store, "POST", "black-items", Json.map("create", true, "id", "ward_x", "name", "お守り", "kind", "WARD", "rank", 1, "price", 1_000_000, "uses", 2, "minutes", 600))), "護符を追加");
        check(find("ward_x").text.contains("2回ぶん防ぐ") && find("ward_x").text.contains("10時間"), "護符の説明: " + find("ward_x").text);
        // プレビュー
        r = call(store, "POST", "black-items/preview", Json.map("create", true, "kind", "AGE", "ageDelta", -2, "rank", 3, "price", 3_000_000, "name", "テスト"));
        check(ok(r) && Json.str(Json.obj(r, "item"), "text", "").contains("2歳 若返"), "保存せずに説明文を試し見できる: " + r);
        check(find("preview_item") == null, "プレビューでは保存されない");
        r = call(store, "POST", "black-items/preview", Json.map("id", "boost_spd", "pct", 30));
        check(ok(r) && Json.str(Json.obj(r, "item"), "text", "").contains("+30%") && find("boost_spd").pct == 12, "標準アイテムのプレビューも、保存はされない");
        // 買って使う(追加アイテム)
        Horse h = StarterHorses.foal(5, Sex.COLT, now - Math.round(3 * Training.CFG.yearMs), "hx", data.skills);
        h.ownerUuid = U; h.ownerName = "A"; h.name = "テスト馬"; h.fatigue = 80; h.health = 100; h.mood = 0; data.saveHorse(h);
        check(bm.buy(U, "boost_x", 2, "sale", now).ok && bm.count(U, "boost_x") == 2, "追加アイテムをお店で買える");
        check(bm.buy(U, "tune_x", 1, "sale", now).ok && bm.use(U, "hx", "tune_x", now, true).ok && data.horse("hx").fatigue == 30, "追加アイテムを使うと、効果が出る(疲れ80→30): " + data.horse("hx").fatigue);
        check(bm.use(U, "hx", "boost_x", now, true).ok && HorseFx.statPct(data.horse("hx"), 0, now) >= 19.9, "能力アップの追加アイテムが、レースの能力に効く");
        // ランク
        store.putMap(Store.NS_BLACK, "u-low", Json.map("ever", true, "rank", 1)); eco.setBalance("u-low", 9_000_000_000_000L);
        check(!bm.buy("u-low", "boost_x", 1, "sale", now).ok, "ランクが足りないと、追加アイテムも買えない");
        // 変更と削除
        r = call(store, "POST", "black-items", Json.map("id", "boost_x", "pct", 25, "name", "神速の薬・改"));
        check(ok(r) && find("boost_x").pct == 25 && find("boost_x").name.equals("神速の薬・改") && find("boost_x").kind == SpecialItems.Kind.BOOST, "追加アイテムを後から変更できる");
        BlackConfig.load(store);
        check(find("boost_x") != null && find("boost_x").pct == 25 && find("sab_x") != null, "追加アイテムは保存・読み込みで残る");
        check(ok(call(store, "DELETE", "black-items/boost_x", null)) && find("boost_x") == null, "追加アイテムを削除できる");

        // ---- 強いエサのアイテム(ランク・名前・販売停止)
        Item ga = find("feed:golden_apple");
        check(ga != null, "強いエサのアイテムがある");
        r = call(store, "POST", "black-items", Json.map("id", "feed:golden_apple", "rank", 5, "name", "黄金の林檎"));
        check(ok(r) && find("feed:golden_apple").rank == 5 && find("feed:golden_apple").name.equals("黄金の林檎"), "強いエサのランク・名前を変えられる");
        call(store, "DELETE", "black-items/feed:golden_apple", null);
        check(find("feed:golden_apple").rank == ga.rank, "エサのアイテムも標準に戻せる");

        // ---- エサの効果・価格・非売品
        Map<String, Object> fv = call(store, "GET", "black-feeds", Json.map());
        check(Json.list(fv, "items").size() >= 50, "エサの一覧: " + Json.list(fv, "items").size());
        Training.Feed g0 = Training.FEEDS.get("minecraft:golden_apple");
        r = call(store, "POST", "black-feeds", Json.map("id", "minecraft:golden_apple", "buffMul", 1.8, "buffMin", 45, "fatigue", 60, "price", 5_000_000));
        Training.Feed g1 = Training.FEEDS.get("minecraft:golden_apple");
        check(ok(r) && g1.buffMul == 1.8 && g1.buffMs == 45 * 60_000L && g1.fatigue == 60 && Ranch.FEED_PRICE.get("minecraft:golden_apple") == 5_000_000L, "エサの効果・価格を変えられる");
        check(g1.mood == g0.mood && g1.health == g0.health, "変えていない項目は、そのまま");
        Item gi = find("feed:golden_apple");
        check(gi.text.contains("疲れ-60") && gi.text.contains("×1.8") && gi.text.contains("45分"), "闇市のエサの説明文も新しい効果になる: " + gi.text);
        check(Ranch.isPremiumFeed("minecraft:golden_apple"), "強いまま非売品");
        BlackConfig.load(store);
        check(Training.FEEDS.get("minecraft:golden_apple").buffMul == 1.8, "エサの変更は保存される");
        // 非売品の指定
        r = call(store, "POST", "black-feeds", Json.map("id", "minecraft:golden_apple", "premium", 0));
        check(!Ranch.isPremiumFeed("minecraft:golden_apple") && SpecialItems.catalog().stream().noneMatch(i -> i.id.equals("feed:golden_apple")), "「ふつうに売る」にすると、闇市からショップへ移る");
        r = call(store, "POST", "black-feeds", Json.map("id", "minecraft:carrot", "premium", 1));
        check(Ranch.isPremiumFeed("minecraft:carrot") && find("feed:carrot") != null, "弱いエサでも「非売品」にできる");
        // 新しいエサ
        r = call(store, "POST", "black-feeds", Json.map("create", true, "id", "modx:super_hay", "label", "クッキー", "fatigue", 10, "health", 2, "mood", 1, "fullness", 8, "buffKind", 0, "buffMul", 1.4, "buffMin", 30, "price", 900_000, "premium", 1));
        check(ok(r) && Training.FEEDS.containsKey("modx:super_hay") && Ranch.FEED_PRICE.get("modx:super_hay") == 900_000L, "新しいエサを追加できる: " + r.get("error"));
        check(find("feed:modx:super_hay") != null && find("feed:modx:super_hay").text.contains("スピード") && find("feed:modx:super_hay").text.contains("×1.4"), "追加した強いエサが闇市に並ぶ: " + (find("feed:modx:super_hay") == null ? "なし" : find("feed:modx:super_hay").text));
        check(!ok(call(store, "POST", "black-feeds", Json.map("create", true, "id", "bad id", "label", "x"))), "エサのIDの形が違うと断る");
        check(!ok(call(store, "POST", "black-feeds", Json.map("create", true, "id", "modx:super_hay", "label", "x"))), "同じエサは追加できない");
        BlackConfig.load(store);
        check(Training.FEEDS.containsKey("modx:super_hay"), "追加したエサも保存される");
        check(bm.buy(U, "feed:modx:super_hay", 1, "course", now).ok, "追加したエサを闇市で買える");
        check(ok(call(store, "DELETE", "black-feeds/modx:super_hay", null)) && !Training.FEEDS.containsKey("modx:super_hay") && !Ranch.FEED_PRICE.containsKey("modx:super_hay"), "追加したエサを削除できる");
        check(!ok(call(store, "DELETE", "black-feeds/minecraft:wheat", null)), "標準のエサは(変えていなければ)削除も戻しもできない");
        call(store, "DELETE", "black-feeds/minecraft:golden_apple", null); call(store, "DELETE", "black-feeds/minecraft:carrot", null);
        check(Training.FEEDS.get("minecraft:golden_apple").buffMul == g0.buffMul && Ranch.isPremiumFeed("minecraft:golden_apple") && !Ranch.isPremiumFeed("minecraft:carrot"), "エサを標準に戻せる");
        // エサ単体の価格の倍率(ショップ)
        long shopBase = Ranch.feedPrice("minecraft:carrot");
        call(store, "POST", "black-items/scale", Json.map("key", "feedShop", "mult", 3));
        check(Ranch.feedPrice("minecraft:carrot") == shopBase * 3, "ふつうのエサの値段も、倍率で一律に変えられる");
        call(store, "POST", "black-items/scale", Json.map("key", "feedShop", "value", 1));

        // ---- 裏パスポート: 値段の変更と、管理者の付与(補填)
        @SuppressWarnings("unchecked") java.util.function.BiFunction<String, Map<String, Object>, Map<String, Object>> pp = (path, in) -> (Map<String, Object>) BlackAdminApi.handle(store, bm, "POST", path.split("/"), in);
        Map<String, Object> pv = call(store, "GET", "black-passport", Json.map());
        check(Json.list(pv, "settings").size() == BlackAdminApi.PASSPORT_KEYS.length && Json.i(pv, "maxRank", 0) == SpecialItems.MAX_RANK, "パスポートの設定(値段・再発行・ランクの費用・話しかける回数)が一覧に出る");
        Map<String, Object> ps = pp.apply("black-passport/setting", Json.map("key", "black.passportPrice", "value", 123_000_000));
        check(ok(ps) && TradeSettings.get("black.passportPrice") == 123_000_000.0 && String.valueOf(ps.get("message")).contains("にしました"), "パスポートの値段を変えられる: " + ps);
        BlackMarket bm2 = new BlackMarket(data, eco, null);
        eco.setBalance("u-new", 500_000_000L);
        for (int i = 0; i < 12; i++) bm2.talk("u-new", "tokyo", now + i);
        long b0 = eco.balance("u-new");
        check(bm2.buyPassport("u-new", "tokyo", now + 20).ok && eco.balance("u-new") == b0 - 123_000_000L, "変えた値段で、買うときに引かれる");
        check(!ok(pp.apply("black-passport/setting", Json.map("key", "black.passportPrice", "value", -5))) && !ok(pp.apply("black-passport/setting", Json.map("key", "black.talkNeeded", "value", 9999))), "範囲外の値は断る");
        check(!ok(pp.apply("black-passport/setting", Json.map("key", "black.enabled", "value", 0))) && TradeSettings.get("black.enabled") == 1, "パスポートと関係のない設定は、ここからは変えられない");
        TradeSettings.reset(); BlackConfig.clear();
        // 付与
        check(!bm.everHad("u-help") && !bm.hasPending("u-help"), "付与前は持っていない");
        Map<String, Object> gr = pp.apply("black-passport/grant", Json.map("uuid", "u-help", "rank", 3));
        check(ok(gr) && bm.everHad("u-help") && bm.rank("u-help") == 3 && bm.hasPending("u-help") && eco.balance("u-help") == 0, "付与するとお金なし・話しかけなしで入手済み(ランク3)・渡す待ちになる: " + gr);
        check(bm.takePending("u-help") && !bm.hasPending("u-help") && !bm.takePending("u-help"), "渡すと待ちは消える(2回は渡さない)");
        Ranch.Res again = bm.adminGrant("u-help", 1, now, "admin");
        check(again.ok && bm.rank("u-help") == 3 && bm.hasPending("u-help") && again.message.contains("もう一度"), "持っている人への補填は、ランクを下げずに、もう一度渡す: " + again.message);
        check(bm.adminGrant("u-help", 5, now, "admin").ok && bm.rank("u-help") == 5, "ランクを高く指定すると上がる");
        check(!ok(pp.apply("black-passport/grant", Json.map("uuid", "", "rank", 1))), "プレイヤー未指定は断る");
        check(!ok((Map<String, Object>) BlackAdminApi.handle(store, null, "POST", "black-passport/grant".split("/"), Json.map("uuid", "x", "rank", 1))), "闇市が使えない(取引機能なし)ときは断る");
        check(bm.adminGrant("u-help2", 99, now, "admin").ok && bm.rank("u-help2") == SpecialItems.MAX_RANK, "ランクは最高を超えない");

        BlackConfig.clear(); TradeSettings.reset();
        System.out.println("BlackAdminTests pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
