package com.keiba.web;

import com.keiba.core.*;

import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;

/** 管理Webのダミー馬(一覧・追加・編集・削除・入れ直し)の検証。 */
public class DummyWebTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static HttpClient http = HttpClient.newHttpClient();
    static String base, TOKEN = "tok-dummy";

    static HttpResponse<String> req(String method, String path, String body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("Authorization", "Bearer " + TOKEN)
                .header("Content-Type", "application/json").header("X-Requested-With", "keiba");
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }
    static Map<String, Object> json(HttpResponse<String> r) { return Json.parseObject(r.body()); }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-dmweb"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        WebAdmin web = new WebAdmin(data, sch, eco, TOKEN, 0);
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();

        Map<String, Object> all = json(req("GET", "/api/dummies", null));
        check(Json.list(all, "items").size() == 800 && Json.obj(all, "classes").size() == 8 && Json.b(all, "enabled", false), "全クラスの一覧(800体・8クラス=通常7+地下)");
        Map<String, Object> g1 = json(req("GET", "/api/dummies?cls=G1", null));
        check(Json.list(g1, "items").size() == 100 && Json.l(Json.obj(Json.obj(g1, "classes"), "G1"), "count", 0) == 100, "クラスで絞り込める");
        String firstId = Json.str((Map<String, Object>) Json.list(g1, "items").get(0), "id", "");
        Map<String, Object> one = json(req("GET", "/api/dummies/" + firstId, null));
        check(Json.str(one, "id", "").equals(firstId) && Json.obj(one, "stats") != null && Json.obj(one, "apt") != null, "1頭の詳細(能力・適性)");
        check(req("GET", "/api/dummies/nothing", null).statusCode() == 404, "いない馬は404");

        check(Json.l(json(req("POST", "/api/dummies/add", "{\"cls\":\"G3\",\"count\":7}")), "added", 0) == 7 && data.dummies.size() == 807, "自動で7体追加");
        check(req("POST", "/api/dummies/add", "{\"count\":3}").statusCode() == 400, "クラス未指定は400");
        check(data.dummies.containsKey("d_g3_107"), "IDは番号の続き");
        long avgBefore = Json.l(Json.obj(Json.obj(json(req("GET", "/api/dummies", null)), "classes"), "G3"), "avg", 0);
        check(avgBefore > 500 && avgBefore < 720, "追加分も含めたG3の平均は標準より弱い " + avgBefore);

        Map<String, Object> mine = new LinkedHashMap<>(one); mine.remove("id"); mine.put("name", "手作りダミー"); mine.put("cls", "MINOR");
        Map<String, Object> st = new LinkedHashMap<>(); st.put("speed", 420); st.put("stamina", 410); st.put("power", 400); st.put("wit", 390); st.put("flex", 380); mine.put("stats", st);
        HttpResponse<String> sv = req("POST", "/api/dummies/save", Json.write(Json.map("horse", mine)));
        String newId = Json.str(json(sv), "id", "");
        check(sv.statusCode() == 200 && newId.equals("d_minor_101") && data.dummies.get(newId).stats.speed == 420, "1頭つくれる(IDは自動)");
        mine.put("id", newId); mine.put("name", "手作りダミー改");
        check(req("POST", "/api/dummies/save", Json.write(Json.map("horse", mine))).statusCode() == 200 && data.dummies.get(newId).name.equals("手作りダミー改"), "編集できる");
        mine.put("name", ""); check(req("POST", "/api/dummies/save", Json.write(Json.map("horse", mine))).statusCode() == 400, "名前が空は400");
        Map<String, Object> huge = new LinkedHashMap<>(); huge.put("name", "ばけもの"); huge.put("cls", "G1"); huge.put("stats", Json.map("speed", 99999, "stamina", 0, "power", 400, "wit", 400, "flex", 400));
        String hid = Json.str(json(req("POST", "/api/dummies/save", Json.write(Json.map("horse", huge)))), "id", "");
        check(data.dummies.get(hid).stats.speed == 1200 && data.dummies.get(hid).stats.stamina == 1, "能力は1〜1200に収まる");

        check(req("POST", "/api/dummies/delete", "{\"id\":\"" + firstId + "\"}").statusCode() == 200 && !data.dummies.containsKey(firstId), "1体消せる");
        check(req("POST", "/api/dummies/delete", "{\"id\":\"" + firstId + "\"}").statusCode() == 404, "もういない馬は404");
        Map<String, Object> del = json(req("POST", "/api/dummies/delete", "{\"cls\":\"DEBUT\",\"all\":true}"));
        check(Json.l(del, "deleted", 0) == 100 && data.dummies.values().stream().noneMatch(d -> d.cls == DummyHorse.Cls.DEBUT), "クラスをまるごと消せる");
        Map<String, Object> rs = json(req("POST", "/api/dummies/reseed", "{}"));
        check(Json.l(rs, "added", 0) == 101 && data.dummies.values().stream().filter(d -> d.cls == DummyHorse.Cls.DEBUT).count() == 100, "入れ直しは足りないぶんだけ(新馬100体+消した1体)");
        Map<String, Object> rp = json(req("POST", "/api/dummies/reseed", "{\"replace\":true,\"perClass\":20}"));
        check(data.dummies.size() == 140 && Json.l(rp, "added", 0) == 140, "全部消して、クラスごと20体で作り直せる");
        check(req("POST", "/api/dummies/nothing", "{}").statusCode() == 404, "未知の操作は404");
        check(req("GET", "/api/dummies", null).statusCode() == 200, "作り直したあとも一覧が開く");
        web.stop();
    }
}
