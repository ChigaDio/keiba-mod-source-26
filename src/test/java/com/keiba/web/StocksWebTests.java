package com.keiba.web;

import com.keiba.core.*;

import java.net.URI;
import java.net.http.*;
import java.nio.file.Files;
import java.util.*;

/** 株の Web API: 管理(作成・変更・消す・動かす)、ログインなしの閲覧、視聴者とプレイヤーの売買、公開ページの配信。 */
public class StocksWebTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static HttpClient http = HttpClient.newHttpClient();
    static String base;
    static final String TOKEN = "stocks-admin-token";
    static class Resp { int code; Map<String, Object> j; String raw; }

    static Resp call(String method, String path, Object body, String... hdr) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("Content-Type", "application/json");
        for (int i = 0; i + 1 < hdr.length; i += 2) b.header(hdr[i], hdr[i + 1]);
        if (!method.equals("GET")) b.header("X-Requested-With", "keiba");
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(Json.write(body)));
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        Resp o = new Resp(); o.code = r.statusCode(); o.raw = r.body();
        try { o.j = Json.parseObject(r.body()); } catch (RuntimeException e) { o.j = new LinkedHashMap<>(); }
        return o;
    }
    static Resp adm(String m, String p, Object b) throws Exception { return call(m, "/api/" + p, b, "Authorization", "Bearer " + TOKEN); }
    @SuppressWarnings("unchecked") static Map<String, Object> mp(Object o) { return (Map<String, Object>) o; }
    @SuppressWarnings("unchecked") static List<Object> ls(Object o) { return (List<Object>) o; }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-sw"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        sch.runWithoutPlayers = true;
        WebAdmin web = new WebAdmin(data, sch, eco, TOKEN, 0);
        long now = System.currentTimeMillis();
        AutoRaces ar = new AutoRaces(data, eco); ar.load(now); ar.tick(now); web.setAutoRaces(ar);
        TradeHub hub = new TradeHub(data, eco, sch, ar);
        hub.load(now); hub.seedDefaults(now);
        web.setTradeHub(hub);
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();

        // ---------- ログインなしで見られる
        Resp l0 = call("GET", "/v/api/stocks", null);
        check(l0.code == 200 && ls(l0.j.get("items")).size() == 6, "ログインなしで一覧(見本6銘柄)");
        Map<String, Object> first = mp(ls(l0.j.get("items")).get(0));
        String sid = (String) first.get("id");
        check(first.containsKey("spark") && !first.containsKey("holding"), "持ち株は出ない");
        Resp d0 = call("GET", "/v/api/stocks/" + sid + "?n=30&merge=1", null);
        check(d0.code == 200 && ls(d0.j.get("candles")).size() == 30 && d0.j.containsKey("tape"), "ログインなしで詳細・ローソク足");
        check(call("GET", "/v/api/stocks/zzz", null).code == 404, "ない銘柄は404");
        check(call("POST", "/v/api/stocks/" + sid + "/buy", Map.of("qty", 1), "X-Requested-With", "keiba").code == 401, "ログインなしの売買は401");
        check(call("GET", "/v/api/stocks/me", null).code == 401, "持ち株はログインが必要");

        // ---------- 視聴者
        Resp reg = call("POST", "/v/api/register", Map.of("name", "kabu1", "password", "pass-word-1"));
        String vt = (String) reg.j.get("token");
        check(reg.code == 200 && vt != null, "視聴者を登録");
        long bal0 = Json.l(reg.j, "balance", 0);
        Resp b1 = call("POST", "/v/api/stocks/" + sid + "/buy", Map.of("qty", 10), "X-Session", vt);
        check(b1.code == 200 && Boolean.TRUE.equals(b1.j.get("ok")), "視聴者が買う: " + b1.raw);
        check(Json.l(b1.j, "balance", 0) == bal0 - Json.l(b1.j, "total", 0) && Json.l(b1.j, "balance", 0) < bal0, "残高が減る");
        Resp me = call("GET", "/v/api/stocks/me", null, "X-Session", vt);
        check(ls(me.j.get("items")).size() == 1 && Json.l(mp(ls(me.j.get("items")).get(0)), "qty", 0) == 10, "持ち株に出る");
        Resp lv = call("GET", "/v/api/stocks", null, "X-Session", vt);
        check(mp(ls(lv.j.get("items")).get(0)).containsKey("holding") && Json.l(lv.j, "balance", 0) == Json.l(b1.j, "balance", 0), "ログインすると一覧に持ち株と残高");
        Resp bad = call("POST", "/v/api/stocks/" + sid + "/buy", Map.of("qty", 10_000_000), "X-Session", vt);
        check(Boolean.FALSE.equals(bad.j.get("ok")) && bad.j.get("error") != null, "上限超えは失敗: " + bad.j.get("error"));
        HttpRequest nr = HttpRequest.newBuilder(URI.create(base + "/v/api/stocks/" + sid + "/buy")).header("X-Session", vt).POST(HttpRequest.BodyPublishers.ofString("{\"qty\":1}")).build();
        check(http.send(nr, HttpResponse.BodyHandlers.ofString()).statusCode() == 403, "X-Requested-Withなしは403");
        Resp s1 = call("POST", "/v/api/stocks/" + sid + "/sell", Map.of("qty", 4), "X-Session", vt);
        check(Boolean.TRUE.equals(s1.j.get("ok")) && Json.l(s1.j, "balance", 0) > Json.l(b1.j, "balance", 0), "売ると残高が増える");

        // ---------- プレイヤー(マイページのセッション)
        String pw = web.accounts().provision("u-kabu", "Kabu", now);
        eco.setBalance("u-kabu", 50_000_000_000L);
        Resp lg = call("POST", "/my/api/login", Map.of("name", "Kabu", "password", pw));
        String pt = (String) lg.j.get("token");
        check(pt != null, "プレイヤーのログイン");
        Resp pb = call("POST", "/my/api/stocks/" + sid + "/buy", Map.of("qty", 5000), "X-Session", pt);
        check(Boolean.TRUE.equals(pb.j.get("ok")), "プレイヤーが買う: " + pb.raw);
        check(eco.balance("u-kabu") < 50_000_000_000L, "プレイヤーの残高が減る");
        check(call("GET", "/my/api/stocks", null, "X-Session", pt).code == 200 && ls(call("GET", "/my/api/stocks/me", null, "X-Session", pt).j.get("items")).size() == 1, "プレイヤーの一覧・持ち株");
        check(call("GET", "/my/api/stocks", null).code == 401, "マイページはログインなしだと401");
        Resp tape = call("GET", "/v/api/stocks/" + sid, null);
        check(ls(tape.j.get("tape")).size() >= 3, "売買の記録が見える(誰でも)");

        // ---------- 管理
        check(call("GET", "/api/stocks", null).code == 401, "管理APIはトークンが必要");
        Resp al = adm("GET", "stocks", null);
        check(al.code == 200 && ls(al.j.get("items")).size() == 6 && ls(al.j.get("kinds")).size() == 3, "管理の一覧");
        Resp mk = adm("POST", "stocks", Map.of("name", "管理で作った株", "code", "ADMN", "price", 500, "min", 300, "max", 800, "intervalMin", 30, "kind", "ABS", "moveAbs", 100, "backfill", 20));
        check(Boolean.TRUE.equals(mk.j.get("ok")), "作れる: " + mk.raw);
        String nid = (String) mk.j.get("id");
        Resp d1 = call("GET", "/v/api/stocks/" + nid + "?n=100", null);
        check(ls(d1.j.get("candles")).size() == 20 && Json.l(d1.j, "min", 0) == 300 && Json.l(d1.j, "max", 0) == 800, "公開ページに出る・チャートは20本");
        check(Boolean.FALSE.equals(adm("POST", "stocks", Map.of("name", "ダメ", "min", 900, "max", 300)).j.get("ok")), "最大値<最低値は失敗");
        check(Boolean.FALSE.equals(adm("POST", "stocks", Map.of("name", "管理で作った株", "min", 1, "max", 10)).j.get("ok")), "同名は失敗");
        Resp ed = adm("POST", "stocks", Map.of("id", nid, "name", "名前変更", "price", 650, "min", 300, "max", 800, "intervalMin", 15, "kind", "PCT", "movePct", 10));
        check(Boolean.TRUE.equals(ed.j.get("ok")), "直せる");
        check("名前変更".equals(call("GET", "/v/api/stocks/" + nid, null).j.get("name")) && Json.l(call("GET", "/v/api/stocks/" + nid, null).j, "intervalMin", 0) == 15, "直した内容が出る");
        long p = Json.l(adm("POST", "stocks/" + nid + "/step", Map.of("n", 5)).j, "price", 0);
        check(p >= 300 && p <= 800, "5回動かしても範囲内: " + p);
        check(Json.l(adm("POST", "stocks/" + nid + "/price", Map.of("price", 99999)).j, "price", 0) == 800, "値段の直接指定は最大値で止まる");
        // 持っている人がいる銘柄を消すと返金
        check(Boolean.TRUE.equals(call("POST", "/v/api/stocks/" + nid + "/buy", Map.of("qty", 3), "X-Session", vt).j.get("ok")), "管理で作った株を視聴者が買う");
        long beforeDel = eco.balance(Viewers.uuidFor("kabu1"));
        Resp del = adm("DELETE", "stocks/" + nid, null);
        check(Boolean.TRUE.equals(del.j.get("ok")) && Json.l(del.j, "refunded", 0) == 1 && eco.balance(Viewers.uuidFor("kabu1")) == beforeDel + 3 * 800, "消すと返金: " + del.raw);
        Thread.sleep(1700);   // 公開の一覧は1.5秒だけ使い回す
        check(call("GET", "/v/api/stocks/" + nid, null).code == 404 && adm("DELETE", "stocks/" + nid, null).code == 404, "消えている");
        // 設定が管理画面にある
        boolean grp = false; for (Object o : ls(adm("GET", "trade-settings", null).j.get("items"))) if ("株".equals(mp(o).get("group"))) grp = true;
        check(grp, "取引の設定に「株」のグループ");
        Resp off = adm("POST", "trade-settings", Map.of("values", Map.of("stock.enabled", 0)));
        check(off.code == 200 && Boolean.FALSE.equals(call("POST", "/v/api/stocks/" + sid + "/buy", Map.of("qty", 1), "X-Session", vt).j.get("ok")), "止めると売買できない");
        adm("POST", "trade-settings", Map.of("values", Map.of("stock.enabled", 1)));

        // ---------- 上場(牧場・馬主の株式会社)
        Resp c0 = call("GET", "/my/api/stocks/company", null, "X-Session", pt);
        check(c0.code == 200 && Boolean.TRUE.equals(c0.j.get("ok")) && Boolean.FALSE.equals(c0.j.get("listed")) && c0.j.get("value") instanceof Map, "上場の画面(まだ上場していない)");
        Resp cl0 = call("POST", "/my/api/stocks/company/list", Map.of("name", "カブ牧場", "code", "KABU"), "X-Session", pt);
        check(Boolean.FALSE.equals(cl0.j.get("ok")) && String.valueOf(cl0.j.get("error")).contains("頭"), "馬がいないと上場できない");
        Horse ch = new Horse(); ch.id = "co-h1"; ch.name = "カブノウマ"; ch.ownerUuid = "u-kabu"; ch.ownerName = "Kabu"; ch.earnings = 100_000_000L; ch.wins = 2;
        data.saveHorse(ch);
        Resp cl = call("POST", "/my/api/stocks/company/list", Map.of("name", "カブ牧場<b>", "code", "kabu", "desc", "テスト", "dividendPct", 5), "X-Session", pt);
        check(Boolean.TRUE.equals(cl.j.get("ok")) && Boolean.TRUE.equals(cl.j.get("listed")), "上場できる: " + cl.raw);
        Resp vl = call("GET", "/v/api/stocks", null);
        String cid = null; boolean tagged = false;
        for (Object o : ls(vl.j.get("items"))) { Map<String, Object> r = mp(o); if ("KABU".equals(r.get("code"))) { cid = (String) r.get("id"); tagged = r.get("company") instanceof Map; } }
        check(cid != null && tagged, "視聴者の一覧に上場企業が出る(会社の情報つき)");
        check(!String.valueOf(mp(ls(vl.j.get("items")).stream().filter(o -> "KABU".equals(mp(o).get("code"))).findFirst().get()).get("name")).contains("<"), "名前の<>は取り除かれる");
        check(Boolean.FALSE.equals(call("POST", "/my/api/stocks/" + cid + "/buy", Map.of("qty", 1), "X-Session", pt).j.get("ok")), "オーナーは自社株を買えない");
        check(Boolean.TRUE.equals(call("POST", "/v/api/stocks/" + cid + "/buy", Map.of("qty", 10), "X-Session", vt).j.get("ok")), "視聴者は買える");
        Resp vc = call("GET", "/v/api/stocks/company", null, "X-Session", vt);
        check(Boolean.TRUE.equals(vc.j.get("viewer")) && Boolean.FALSE.equals(vc.j.get("ok")), "視聴者は上場できない");
        check(call("GET", "/v/api/stocks/company", null).code == 401, "ログインなしは401");
        Resp up = call("POST", "/my/api/stocks/company/update", Map.of("name", "別の名前", "code", "ZZZZ"), "X-Session", pt);
        check(Boolean.FALSE.equals(up.j.get("ok")) && String.valueOf(up.j.get("error")).contains("時間"), "名前・コードの変更は間隔を空ける");
        Resp up2 = call("POST", "/my/api/stocks/company/update", Map.of("desc", "新しい紹介", "dividendPct", 7), "X-Session", pt);
        check(Boolean.TRUE.equals(up2.j.get("ok")), "紹介文と配当率は変えられる");
        Resp dl = call("POST", "/my/api/stocks/company/delist", Map.of(), "X-Session", pt);
        check(Boolean.TRUE.equals(dl.j.get("ok")) && Boolean.FALSE.equals(dl.j.get("listed")), "上場をやめる");

        // ---------- 公開ページ
        Resp pg = call("GET", "/stocks/", null);
        check(pg.code == 200 && pg.raw.contains("ターフ株式市場") && pg.raw.contains("stocks.js"), "公開ページ /stocks/");
        check(call("GET", "/stocks/stocks.js", null).code == 200 && call("GET", "/stocks/stocks.css", null).code == 200, "JS・CSS");
        web.stop();
    }
}
