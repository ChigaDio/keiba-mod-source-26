package com.keiba.web;

import com.keiba.core.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.util.*;

/** 管理Webの「バベルの塔」API(場所・建築依頼・部屋の割り当て・チップ・権利書・景品)。 */
public class BabelWebTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static HttpClient http = HttpClient.newHttpClient();
    static String base;
    static final String TOKEN = "babel-admin-token";

    static class Resp { int code; Map<String, Object> j; }

    static Resp raw(String method, String path, Object body, String hdrName, String hdrVal) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path));
        b.header("Content-Type", "application/json");
        if (hdrName != null) b.header(hdrName, hdrVal);
        if (!method.equals("GET")) b.header("X-Requested-With", "keiba");
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(Json.write(body)));
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        Resp o = new Resp(); o.code = r.statusCode();
        try { o.j = Json.parseObject(r.body()); } catch (RuntimeException e) { o.j = new LinkedHashMap<>(); }
        return o;
    }
    static Resp adm(String m, String p, Object b) throws Exception { return raw(m, "/api/" + p, b, "Authorization", "Bearer " + TOKEN); }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    @SuppressWarnings("unchecked") static Map<String, Object> mp(Object o) { return (Map<String, Object>) o; }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-bw"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        sch.runWithoutPlayers = true;
        WebAdmin web = new WebAdmin(data, sch, eco, TOKEN, 0);
        AutoRaces ar = new AutoRaces(data, eco);
        long now = System.currentTimeMillis();
        ar.load(now); ar.tick(now);
        web.setAutoRaces(ar);
        TradeHub hub = new TradeHub(data, eco, sch, ar);
        hub.load(now); hub.seedDefaults(now);
        web.setTradeHub(hub);
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();

        check(raw("GET", "/api/babel", null, null, null).code == 401, "トークンなしは401");
        Resp g = adm("GET", "babel", null);
        check(g.code == 200 && g.j.get("tower") instanceof Map, "GET で状態が返る");
        check(Json.list(g.j, "floors").size() == BabelPlan.FLOORS, "階の一覧は21階");
        check(Json.list(g.j, "prizes").size() >= 10, "景品の標準が返る");
        check(!Json.b(mp(g.j.get("tower")), "placed", true), "最初は場所なし");

        // 管理タブレットと同じ操作をWebからも: レース進行・掃除・馬の回復
        check(raw("GET", "/api/race-ctl", null, null, null).code == 401, "レース進行: トークンなしは401");
        check(raw("GET", "/api/race-results", null, null, null).code == 401, "レース結果: トークンなしは401");
        Resp rr = adm("GET", "race-results", null);
        check(rr.code == 200 && rr.j.get("closed") instanceof List && Json.obj0(rr.j.get("options")).get("grades") instanceof List, "レース結果: 締切後のレースと選択肢");
        Resp rrs = adm("GET", "race-results/search?limit=5&grade=G1&name=%E3%83%86", null);
        check(rrs.code == 200 && rrs.j.get("items") instanceof List && rrs.j.containsKey("total"), "レース結果: 検索できる");
        check(adm("GET", "race-results/detail/none", null).code == 404, "レース結果: 無い記録は404");
        Resp rc = adm("GET", "race-ctl", null);
        check(rc.code == 200 && rc.j.get("races") instanceof List && rc.j.get("venues") instanceof List && rc.j.get("slots") instanceof List, "レース進行: 状態が返る");
        check(!Json.b(adm("POST", "race-ctl/skip", Json.map("instance", "nope", "to", "PADDOCK")).j, "ok", true), "レース進行: 無いレースは飛ばせない");
        check(!Json.b(adm("POST", "race-ctl/skip", Json.map("instance", "nope", "to", "XX")).j, "ok", true), "レース進行: 段階名が違うと断る");
        check(!Json.b(adm("POST", "race-ctl/next", Json.map("instance", "nope")).j, "ok", true), "レース進行: 無いレースは進められない");
        check(!Json.b(adm("POST", "race-ctl/open", Json.map("venue", "nope", "race", "")).j, "ok", true), "レース進行: 無い競馬場は開けない");
        check(!Json.b(adm("POST", "race-ctl/slot", Json.map("slot", "nope", "minutes", 5)).j, "ok", true), "レース進行: 無い開催枠は開けない");
        check(!Json.b(adm("POST", "race-ctl/heal", Json.map("horse", "nope")).j, "ok", true), "レース進行: 無い馬は回復できない");
        check(Json.b(adm("POST", "race-ctl/sweep", Json.map()).j, "ok", false) && store.getMap(Store.NS_META, "webreq").containsKey("sweep"), "掃除の依頼がゲームに渡る");
        check(adm("GET", "race-ctl", null).code == 200 && adm("PATCH", "race-ctl/skip", Json.map()).code >= 400, "レース進行: 未対応のメソッドは断る");
        Map<String, Object> bk0 = adm("GET", "bank", null).j;
        check(Json.list(bk0, "ranks").size() == Bank.LEVEL_MAX && bk0.containsKey("interestTotal") && bk0.containsKey("borrowers"), "銀行: ランクごとの人数・時間利子の合計が返る");
        Map<String, Object> ks0 = adm("GET", "kpi/summary?days=7", null).j;
        check(Json.obj(ks0, "types").containsKey("train_GATE") && Json.obj(ks0, "types").containsKey("train_CARE"), "KPI: 訓練ミニゲームの種類が並ぶ");

        Resp bad = adm("POST", "babel/build", Json.map());
        check(!Json.b(bad.j, "ok", true), "場所がないと建築は依頼できない: " + Json.str(bad.j, "message", ""));
        Resp bad2 = adm("POST", "babel/place", Json.map("dim", "minecraft:overworld", "x", 0, "y", 400, "z", 0));
        check(!Json.b(bad2.j, "ok", true), "高すぎる場所は断る");
        Resp pl = adm("POST", "babel/place", Json.map("dim", "minecraft:overworld", "x", 100, "y", 64, "z", -50, "build", true));
        check(Json.b(pl.j, "ok", false), "場所を決めて建築を依頼");
        Map<String, Object> t = mp(adm("GET", "babel", null).j.get("tower"));
        check(Json.b(t, "placed", false) && Json.b(t, "buildRequested", false) && Json.i(t, "x", 0) == 100 && Json.i(t, "z", 0) == -50, "場所と依頼が記録される");
        check(hub.babel.pendingBuild(), "建築待ちになる");

        // 部屋の割り当て・チップ・権利書
        Players.touch(store, "u-babel-1", "バベル太郎");
        Resp as = adm("POST", "babel/assign", Json.map("number", 601, "name", "バベル太郎"));
        check(Json.b(as.j, "ok", false), "空き部屋を割り当てられる: " + Json.str(as.j, "message", ""));
        check(hub.babel.owns("u-babel-1", 601) && hub.babel.hasRight("u-babel-1"), "持ち主と権利書が付く");
        Resp as2 = adm("POST", "babel/assign", Json.map("number", 601, "name", "バベル太郎"));
        check(!Json.b(as2.j, "ok", true), "借りられている部屋には割り当てられない");
        Resp as3 = adm("POST", "babel/assign", Json.map("number", 602, "name", "いない人"));
        check(!Json.b(as3.j, "ok", true), "知らない名前は断る");
        Resp ch = adm("POST", "babel/chips", Json.map("name", "バベル太郎", "delta", 5000));
        check(Json.b(ch.j, "ok", false) && Json.l(ch.j, "chips", 0) == 5000, "チップを増やせる");
        Resp ch2 = adm("POST", "babel/chips", Json.map("name", "バベル太郎", "delta", -99999));
        check(Json.l(ch2.j, "chips", -1) == 0, "チップはマイナスにならない");
        Resp gr = adm("POST", "babel/grant", Json.map("name", "バベル太郎", "passport", true));
        check(Json.b(gr.j, "ok", false) && hub.babel.hasPassport("u-babel-1"), "パスポートを渡せる");
        gr = adm("POST", "babel/grant", Json.map("name", "バベル太郎", "passport", false));
        check(!hub.babel.hasPassport("u-babel-1"), "パスポートを外せる");
        Map<String, Object> v = adm("GET", "babel", null).j;
        check(Json.list(v, "rooms").size() == 1 && Json.i(mp(v.get("totals")), "rights", 0) == 1, "一覧と合計に反映される");
        Resp rs = adm("POST", "babel/reset", Json.map("number", 601));
        check(Json.b(rs.j, "ok", false) && hub.babel.needReset().contains(601), "初期化を依頼できる");
        Resp rl = adm("POST", "babel/release", Json.map("number", 601));
        check(Json.b(rl.j, "ok", false) && !hub.babel.owns("u-babel-1", 601), "管理者が空けられる");
        Resp rl2 = adm("POST", "babel/release", Json.map("number", 601));
        check(!Json.b(rl2.j, "ok", true), "空いている部屋は空けられない");

        // スロットの台の設定(1〜6)
        {
            Map<String, Object> g0 = adm("GET", "babel", null).j;
            List<Object> slots = Json.list(g0, "slots");
            check(slots.size() == 36 && Json.i(Json.obj0(slots.get(0)), "setting", 0) == Json.i(g0, "slotDefault", -1), "台の一覧(36台)と標準の設定が返る");
            Resp s1 = adm("POST", "babel/slot", Json.map("key", "2:5", "setting", 6));
            check(Json.b(s1.j, "ok", false) && hub.babel.slotMachine("2:5").setting == 6, "台の設定を変えられる");
            Resp s2 = adm("POST", "babel/slot", Json.map("key", "2:5", "setting", 9));
            check(!Json.b(s2.j, "ok", true), "7以上は断る");
            Resp s3 = adm("POST", "babel/slot", Json.map("key", "2:77", "setting", 3));
            check(!Json.b(s3.j, "ok", true), "ない台は断る");
            Resp s4 = adm("POST", "babel/slot-all", Json.map("floor", 3, "setting", 1));
            check(Json.b(s4.j, "ok", false) && hub.babel.slotMachine("3:12").setting == 1 && hub.babel.slotMachine("2:5").setting == 6, "階ごとにまとめて変えられる");
            boolean found = false;
            for (Object o : Json.list(adm("GET", "babel", null).j, "slots")) { Map<String, Object> m = Json.obj0(o); if ("2:5".equals(Json.str(m, "key", "")) && Json.i(m, "setting", 0) == 6) found = true; }
            check(found, "一覧に反映される");
        }

        // 景品
        List<Object> pz = new ArrayList<>(Json.list(adm("GET", "babel", null).j, "prizes"));
        pz.add(Json.map("id", "x1", "name", "テスト景品", "item", "minecraft:apple", "count", 3, "chips", 7));
        Resp sp = adm("POST", "babel/prizes", Json.map("prizes", pz));
        check(Json.b(sp.j, "ok", false), "景品を保存: " + Json.str(sp.j, "message", ""));
        check(Json.list(adm("GET", "babel", null).j, "prizes").size() == pz.size(), "保存した景品が返る");
        List<Object> bad3 = new ArrayList<>(); bad3.add(Json.map("id", "e1", "name", "エメラルド", "item", "minecraft:emerald", "count", 1, "chips", 1));
        Resp sp2 = adm("POST", "babel/prizes", Json.map("prizes", bad3));
        check(!Json.b(sp2.j, "ok", true), "換金できる鉱物は景品にできない: " + Json.str(sp2.j, "message", ""));
        Resp df = adm("POST", "babel/prizes-default", Json.map());
        check(Json.b(df.j, "ok", false) && Json.list(adm("GET", "babel", null).j, "prizes").size() == Babel.defaultPrizes().size(), "標準に戻せる");

        Resp rm = adm("POST", "babel/remove", Json.map());
        check(Json.b(rm.j, "ok", false) && !Json.b(mp(adm("GET", "babel", null).j.get("tower")), "placed", true), "登録を消せる");
        check(adm("POST", "babel/nothing", Json.map()).code == 404, "知らないAPIは404");
        check(adm("DELETE", "babel/place", null).code == 405, "未対応のメソッドは405");
        web.stop();
    }
}
