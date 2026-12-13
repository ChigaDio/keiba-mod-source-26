package com.keiba.web;

import com.keiba.core.*;

import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;

/** 管理Webのドキュメント(GET /api/docs)の検証。 */
public class DocsWebTests {
    static int pass, fail;
    static final String ROOT = System.getProperty("keiba.src", Files.exists(Path.of("src/main")) ? "." : "/home/claude/keiba-mod");
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static HttpClient http = HttpClient.newHttpClient();
    static String base, TOKEN = "tok-docs";

    static HttpResponse<String> req(String method, String path, String body, boolean auth) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("Content-Type", "application/json").header("X-Requested-With", "keiba");
        if (auth) b.header("Authorization", "Bearer " + TOKEN);
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-docsweb"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        WebAdmin web = new WebAdmin(data, new Scheduler(data, eco), eco, TOKEN, 0);
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();
        HttpResponse<String> r = req("GET", "/api/docs", null, true);
        check(r.statusCode() == 200, "GET docs は200");
        Map<String, Object> d = Json.parseObject(r.body());
        List<Object> secs = Json.list(d, "sections");
        check(secs.size() >= 10, "節が返る " + secs.size());
        check(r.body().contains("/keiba ranch demolish") && r.body().contains("牝馬三冠"), "コマンドと登録済みの三冠が入っている");
        check(req("GET", "/api/docs", null, false).statusCode() == 401, "トークン無しは401");
        check(req("POST", "/api/docs", "{}", true).statusCode() == 405, "POSTは405");
        // 画面側の部品がある
        String js = Files.readString(Path.of(ROOT, "src/main/resources/web/trade-admin.js"));
        check(js.contains("async function renderDocs"), "renderDocs がある");
        web.stop();
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
