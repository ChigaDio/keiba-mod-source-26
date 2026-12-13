package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.*;

import java.nio.file.Files;
import java.util.*;

/** 闇市のマイページAPI(/my/api/black)と、me の blackEver、強いエサの非表示。 */
public class BlackWebTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static TradeWebTests.Resp my(String m, String p, Object b, String ck) throws Exception { return TradeWebTests.my(m, p, b, ck); }
    @SuppressWarnings("unchecked") static Map<String, Object> mp(Object o) { return (Map<String, Object>) o; }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        TradeSettings.reset();
        TradeSettings.set("black.talkGapSec", 0);
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-bw"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.runWithoutPlayers = true;
        WebAdmin web = new WebAdmin(data, sch, eco, TradeWebTests.TOKEN, 0);
        AutoRaces ar = new AutoRaces(data, eco);
        long now = System.currentTimeMillis();
        ar.load(now); ar.tick(now);
        web.setAutoRaces(ar);
        TradeHub hub = new TradeHub(data, eco, sch, ar);
        hub.load(now); hub.seedDefaults(now);
        web.setTradeHub(hub);
        check(web.start(), "起動");
        TradeWebTests.base = "http://127.0.0.1:" + web.port();
        BlackMarket bm = hub.black;
        TradeSettings.set("black.talkGapSec", 0);

        String pw = web.accounts().provision("u-steve", "Steve", now);
        String ck = TradeWebTests.raw("POST", "/my/api/login", Map.of("name", "Steve", "password", pw), null, null).cookie;
        check(ck != null, "ログイン");
        eco.setBalance("u-steve", 900_000_000L * Money.K);
        Horse h = StarterHorses.foal(11, Sex.COLT, now - Math.round(3.0 * Training.CFG.yearMs), "bw1", data.skills);
        h.ownerUuid = "u-steve"; h.ownerName = "Steve"; h.name = "ブラック試験馬"; h.mood = 0; h.fatigue = 0; data.saveHorse(h);

        check(TradeWebTests.raw("GET", "/my/api/black", null, null, null).code == 401, "未ログインは401");
        TradeWebTests.Resp me0 = my("GET", "me", null, ck);
        check(me0.code == 200 && !Json.b(me0.j, "blackEver", true), "パスポート前は blackEver=false(闇市のメニューは出ない)");
        TradeWebTests.Resp b0 = my("GET", "black", null, ck);
        check(b0.code == 404, "パスポートを持ったことがない人には、闇市のAPIが存在しない(404)");

        // ---- 強いエサは、ショップの一覧に出ない
        TradeWebTests.Resp shop = my("GET", "shop", null, ck);
        boolean leak = false;
        if (shop.code == 200) {
            for (Object o : Json.list(shop.j, "items")) { Map<String, Object> f = mp(o); if (Ranch.isPremiumFeed(Json.str(f, "id", "")) && !Json.b(f, "notForSale", false)) leak = true; }
        }
        check(shop.code == 200 && !leak, "ショップの一覧に強いエサは売り物として出ない");

        // ---- パスポートを手に入れる
        for (int i = 0; i < 10; i++) bm.talk("u-steve", "tokyo", now + i);
        check(bm.buyPassport("u-steve", "tokyo", now).ok, "パスポートを買う");
        TradeWebTests.Resp me1 = my("GET", "me", null, ck);
        check(Json.b(me1.j, "blackEver", false), "手に入れたあとは blackEver=true");
        TradeWebTests.Resp b1 = my("GET", "black", null, ck);
        check(Json.b(b1.j, "ever", false) && Json.i(b1.j, "rank", 0) == 1 && Json.list(b1.j, "ranks").size() == SpecialItems.MAX_RANK, "ランク1・ランク表が返る");
        check(Json.list(b1.j, "horses").size() == 1 && Json.list(b1.j, "horses").stream().allMatch(o -> mp(o).containsKey("fx") && mp(o).containsKey("locked")), "自分の馬と効果の一覧が返る");

        // ---- アイテムを使う: 画面の説明文がカタログ文と同じ
        bm.give("u-steve", "tune_mood", 1);
        TradeWebTests.Resp b2 = my("GET", "black", null, ck);
        Map<String, Object> bagItem = null;
        for (Object o : Json.list(b2.j, "bag")) if (Json.str(mp(o), "id", "").equals("tune_mood")) bagItem = mp(o);
        check(bagItem != null && Json.str(bagItem, "text", "").equals(SpecialItems.get("tune_mood").text) && !Json.str(bagItem, "glyph", "").isEmpty() && Json.i(bagItem, "color", -1) >= 0, "持ち物にテキスト・色・字が付く(見た目を自動で作れる)");
        check(Json.list(bagItem, "lines").size() >= 2 && Json.list(bagItem, "lines").stream().noneMatch(o -> String.valueOf(o).contains("締め切")), "説明は行ごとに分かれ、「結果は締め切りで決まる」とは書かない");
        // いまの既定では、マイページからは使えない(設定 black.useViaUi=0)。コードは残してあり、1にすれば使える
        check(!Json.b(b2.j, "useViaUi", true), "画面のデータに、使えない印(useViaUi=false)が付く");
        TradeWebTests.Resp u0 = my("POST", "black/use", Map.of("item", "tune_mood", "horse", "bw1"), ck);
        check(!Json.b(u0.j, "ok", true) && Json.str(u0.j, "error", "").contains("使えません") && bm.count("u-steve", "tune_mood") == 1, "既定ではマイページからアイテムを使えず、持ち物も減らない: " + u0.raw);
        TradeWebTests.Resp s0 = my("POST", "black/sabotage", Map.of("item", "tune_mood", "target", "bw1"), ck);
        check(!Json.b(s0.j, "ok", true) && Json.str(s0.j, "error", "").contains("使えません"), "妨害もマイページからは使えない");
        TradeSettings.set("black.useViaUi", 1);
        check(Json.b(my("GET", "black", null, ck).j, "useViaUi", false), "設定を1にすると、使える印になる");
        TradeWebTests.Resp u1 = my("POST", "black/use", Map.of("item", "tune_mood", "horse", "bw1"), ck);
        check(u1.code == 200 && Json.b(u1.j, "ok", false) && bm.count("u-steve", "tune_mood") == 0, "使うと持ち物が減る: " + u1.raw);
        check(mp(u1.j.get("screen")).containsKey("bag"), "使ったあとの最新の画面が返る");
        TradeWebTests.Resp u2 = my("POST", "black/use", Map.of("item", "tune_mood", "horse", "bw1"), ck);
        check(u2.code == 200 && !Json.b(u2.j, "ok", true) && Json.str(u2.j, "error", "").length() > 0, "持っていないものは使えない");
        TradeWebTests.Resp u3 = my("POST", "black/use", Map.of("item", "tune_mood", "horse", "nope"), ck);
        check(!Json.b(u3.j, "ok", true), "他人・存在しない馬には使えない");

        // ---- 他人の馬への妨害は、出走受付中の馬だけ
        bm.give("u-steve", "sab_tire", 1);
        TradeWebTests.Resp s1 = my("POST", "black/sabotage", Map.of("item", "sab_tire", "target", "bw1"), ck);
        check(!Json.b(s1.j, "ok", true) && bm.count("u-steve", "sab_tire") == 1, "自分の馬や受付外の馬には妨害できず、アイテムも減らない");

        // ---- ランクを上げる
        long bal = eco.balance("u-steve");
        TradeWebTests.Resp r1 = my("POST", "black/rank", Map.of(), ck);
        check(Json.b(r1.j, "ok", false) && Json.i(mp(r1.j.get("screen")), "rank", 0) == 2 && eco.balance("u-steve") == bal - bm.rankCost(2), "ランクを上げるとお金が減る: " + r1.raw);
        eco.setBalance("u-steve", 0);
        TradeWebTests.Resp r2 = my("POST", "black/rank", Map.of(), ck);
        check(!Json.b(r2.j, "ok", true) && bm.rank("u-steve") == 2, "お金が足りないと上がらない");
        check(my("POST", "black/zzz", Map.of(), ck).code == 404, "未知の操作は404");
        check(TradeWebTests.raw("POST", "/my/api/black/use", Map.of("item", "x"), null, null).code == 401, "未ログインの操作は401");
        web.stop();
    }
}
