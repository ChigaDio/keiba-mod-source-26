package com.keiba.web;

import com.keiba.core.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.*;

/** 管理Webの「ユーザー情報」(検索・お気に入り・1人ぶんの詳細)と、左メニューのタブ一覧の一致。 */
public class UserInfoWebTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static HttpClient http = HttpClient.newHttpClient();
    static String base;
    static final String TOKEN = "ui-admin-token";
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
    @SuppressWarnings("unchecked") static Map<String, Object> mp(Object o) { return (Map<String, Object>) o; }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-ui"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        data.bank.eco = eco; data.gang.eco = eco;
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

        String A = "11111111-aaaa-bbbb-cccc-000000000001", B = "22222222-aaaa-bbbb-cccc-000000000002";
        Players.set(store, A, "アリス"); Players.set(store, B, "Bob");
        eco.setBalance(A, 123_456_789L); eco.setBalance(B, 5_000L);

        check(raw("GET", "/api/userinfo", null, null, null).code == 401, "トークンなしは401");
        Resp l0 = adm("GET", "userinfo", null);
        check(l0.code == 200 && Json.list(l0.j, "favorites").isEmpty() && Json.l(l0.j, "total", 0) >= 2, "最初はお気に入りなし");

        // 検索: 名前の一部(日本語)・大文字小文字なし・UUIDの先頭・空は全員
        Resp s1 = adm("GET", "userinfo/search?q=" + java.net.URLEncoder.encode("アリ", "UTF-8"), null);
        check(Json.list(s1.j, "items").size() == 1 && Json.str(mp(Json.list(s1.j, "items").get(0)), "uuid", "").equals(A), "日本語の名前の一部で探せる");
        check(Json.list(adm("GET", "userinfo/search?q=BOB", null).j, "items").size() == 1, "大文字小文字は区別しない");
        check(Json.list(adm("GET", "userinfo/search?q=2222", null).j, "items").size() == 1, "UUIDの先頭で探せる");
        List<Object> allItems = Json.list(adm("GET", "userinfo/search?q=", null).j, "items");
        Set<String> allIds = new HashSet<>(); for (Object o : allItems) allIds.add(Json.str(mp(o), "uuid", ""));
        check(allIds.contains(A) && allIds.contains(B) && allItems.size() == Json.l(l0.j, "total", 0), "空なら全員(最近来た順)");
        check(Json.list(adm("GET", "userinfo/search?q=zzz", null).j, "items").isEmpty(), "見つからなければ空");
        Map<String, Object> c0 = mp(Json.list(s1.j, "items").get(0));
        check(Json.l(c0, "wallet", 0) == 123_456_789L && c0.containsKey("bank") && c0.containsKey("horses") && c0.containsKey("gang") && c0.containsKey("job") && c0.containsKey("online"), "一覧の1行に所持金・預金・馬・組織・ジョブ・オンライン");

        // お気に入り
        check(adm("POST", "userinfo/fav", Json.map("uuid", A, "on", true)).code == 200, "お気に入りに入れる");
        adm("POST", "userinfo/fav", Json.map("uuid", B, "on", true));
        Resp l1 = adm("GET", "userinfo", null);
        check(Json.list(l1.j, "favorites").size() == 2 && Json.str(mp(Json.list(l1.j, "favorites").get(0)), "uuid", "").equals(B), "新しく入れた人が先頭");
        check(Json.b(mp(Json.list(l1.j, "favorites").get(0)), "fav", false), "お気に入りの印がつく");
        adm("POST", "userinfo/fav", Json.map("uuid", A, "on", true));
        check(Json.list(adm("GET", "userinfo", null).j, "favorites").size() == 2, "同じ人を二度入れても増えない");
        adm("POST", "userinfo/fav", Json.map("uuid", A, "on", false));
        check(Json.list(adm("GET", "userinfo", null).j, "favorites").size() == 1, "外せる");
        check(adm("POST", "userinfo/fav", Json.map("uuid", "nobody", "on", true)).code == 404, "いない人は404");
        check(adm("GET", "userinfo/fav", null).code == 405, "favをGETは405");
        check(UserInfoApi.favorites(data).equals(Arrays.asList(B)), "ストアに保存される");

        // 詳細: 組織・ジョブなしの人
        Resp d = adm("GET", "userinfo/" + A, null);
        check(d.code == 200 && Json.str(d.j, "name", "").equals("アリス") && Json.l(d.j, "wallet", 0) == 123_456_789L, "詳細: 名前と所持金");
        for (String k : new String[]{"bank", "horses", "tickets", "farm", "gang", "job", "babel", "kpi", "online", "down", "fav"}) check(d.j.containsKey(k), "詳細に " + k);
        check(!Json.b(mp(d.j.get("gang")), "in", true) && !Json.b(mp(d.j.get("job")), "has", true), "組織もジョブもない");
        check(mp(d.j.get("bank")).containsKey("balance") && mp(d.j.get("bank")).containsKey("loan"), "銀行: 預金とローン");
        check(adm("GET", "userinfo/" + UUID.randomUUID(), null).code == 404, "知らないユーザーは404");

        // 組織に入ると詳細に出る
        eco.setBalance(A, 500_000_000L);
        Jobs.Res gr = data.gang.create(A, "アリス", "黒猫組", 0, now);
        check(gr.ok, "組織を作れる: " + gr.msg);
        Resp d2 = adm("GET", "userinfo/" + A, null);
        Map<String, Object> g = mp(d2.j.get("gang"));
        check(Json.b(g, "in", false) && Json.str(g, "name", "").equals("黒猫組") && Json.str(g, "role", "").length() > 0, "詳細: 組織名と役職");
        check(Json.str(mp(Json.list(adm("GET", "userinfo/search?q=" + java.net.URLEncoder.encode("アリ", "UTF-8"), null).j, "items").get(0)), "gang", "").equals("黒猫組"), "一覧の1行にも組織名");

        // バベルのチップ
        hub.babel.adminGrant(A, "アリス", true, true, now);
        Resp d3 = adm("GET", "userinfo/" + A, null);
        check(Json.b(mp(d3.j.get("babel")), "right", false) && Json.b(mp(d3.j.get("babel")), "passport", false), "詳細: バベルの権利とパスポート");

        // 左メニュー(nav-admin.js)の一覧が、app.js の TABS と同じ
        Path root = Path.of(System.getProperty("keiba.src", "."));
        String app = Files.readString(root.resolve("src/main/resources/web/app.js"), java.nio.charset.StandardCharsets.UTF_8);
        String nav = Files.readString(root.resolve("src/main/resources/web/nav-admin.js"), java.nio.charset.StandardCharsets.UTF_8);
        Matcher tm = Pattern.compile("const TABS = \\[(.*?)\\];", Pattern.DOTALL).matcher(app);
        check(tm.find(), "TABS が読める");
        Set<String> tabs = new LinkedHashSet<>();
        Matcher km = Pattern.compile("\\['([a-z0-9]+)',").matcher(tm.group(1));
        while (km.find()) tabs.add(km.group(1));
        String ng = nav.substring(nav.indexOf("const NAVG"), nav.indexOf("const NAVIC"));
        List<String> inNav = new ArrayList<>();
        Matcher gm = Pattern.compile("\\[(?:'[^']+'),\\s*'[a-z_]+',\\s*\\[(.*?)\\]\\]", Pattern.DOTALL).matcher(ng);
        while (gm.find()) { Matcher q = Pattern.compile("'([a-z0-9]+)'").matcher(gm.group(1)); while (q.find()) inNav.add(q.group(1)); }
        check(new HashSet<>(inNav).equals(tabs), "左メニューのタブ = TABS(" + inNav.size() + "/" + tabs.size() + ")");
        check(inNav.size() == new HashSet<>(inNav).size(), "左メニューに同じタブが二度出ない");
        Set<String> icKeys = new HashSet<>();
        Matcher im = Pattern.compile("\\b([a-z0-9]+): '[a-z_0-9]+'").matcher(nav.substring(nav.indexOf("const NAVIC"), nav.indexOf("const navIc")));
        while (im.find()) icKeys.add(im.group(1));
        check(icKeys.containsAll(tabs), "全タブにアイコンがある");
        String css = Files.readString(root.resolve("src/main/resources/web/icons.css"), java.nio.charset.StandardCharsets.UTF_8);
        Matcher am = Pattern.compile("'([a-z_0-9]+)'").matcher(nav.substring(nav.indexOf("const NAVIC"), nav.indexOf("const navIc")) + ng);
        Set<String> badIc = new TreeSet<>();
        while (am.find()) { String n = am.group(1); if (!tabs.contains(n) && !css.contains("data-n=\"" + n + "\"")) badIc.add(n); }
        check(badIc.isEmpty(), "アイコン名が icons.css にある: " + badIc);
        web.stop();
    }
}
