package com.keiba.web;

import com.keiba.core.*;

import java.net.URI;
import java.net.http.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** 負荷対策のWeb側: 画面ファイルの 304/gzip、共有応答の gzip、ログイン検査が満員のときの 503、再起動後もログインが続く。 */
public class PerfWebTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    static String base;

    static HttpResponse<byte[]> req(String method, String path, String body, String... hdr) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path));
        for (int i = 0; i + 1 < hdr.length; i += 2) b.header(hdr[i], hdr[i + 1]);
        if (body != null) b.header("Content-Type", "application/json");
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
    }
    static String gunzip(byte[] b) throws Exception { try (GZIPInputStream z = new GZIPInputStream(new java.io.ByteArrayInputStream(b))) { return new String(z.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8); } }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        TradeSettings.reset();
        java.nio.file.Path dir = Files.createTempDirectory("keiba-pw");
        Store store = new JsonFileStore(dir, true);
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.runWithoutPlayers = true;
        WebAdmin web = new WebAdmin(data, sch, eco, "pw-token", 0);
        TradeHub hub = new TradeHub(data, eco, sch, new AutoRaces(data, eco)); hub.load(System.currentTimeMillis()); hub.seedDefaults(System.currentTimeMillis());
        web.setTradeHub(hub);
        long now = System.currentTimeMillis();
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();

        // ---- 画面ファイル
        HttpResponse<byte[]> p1 = req("GET", "/stocks/stocks.js", null);
        String et = p1.headers().firstValue("ETag").orElse("");
        check(p1.statusCode() == 200 && !et.isEmpty(), "画面ファイルに ETag がある");
        check(p1.headers().firstValue("Cache-Control").orElse("").contains("no-cache"), "毎回確かめさせる設定のまま");
        HttpResponse<byte[]> p2 = req("GET", "/stocks/stocks.js", null, "If-None-Match", et);
        check(p2.statusCode() == 304 && p2.body().length == 0, "変わっていなければ 304 で本文なし");
        HttpResponse<byte[]> p3 = req("GET", "/stocks/stocks.js", null, "If-None-Match", "\"other\"");
        check(p3.statusCode() == 200 && p3.body().length == p1.body().length, "ETag が違えば本文を返す");
        HttpResponse<byte[]> g = req("GET", "/stocks/stocks.js", null, "Accept-Encoding", "gzip");
        check("gzip".equals(g.headers().firstValue("Content-Encoding").orElse("")) && g.body().length < p1.body().length / 2, "gzip なら小さくなる(" + p1.body().length + "→" + g.body().length + ")");
        check(gunzip(g.body()).equals(new String(p1.body(), java.nio.charset.StandardCharsets.UTF_8)), "gzip を戻すと同じ中身");
        check(req("GET", "/stocks/nothing.js", null).statusCode() == 404, "無いファイルは 404");
        check(req("GET", "/%2e%2e/etc/passwd", null).statusCode() == 404, "上の階層は見せない");

        // ---- 共有の応答(誰が見ても同じもの)
        HttpResponse<byte[]> s1 = req("GET", "/v/api/stocks", null);
        HttpResponse<byte[]> s2 = req("GET", "/v/api/stocks", null, "Accept-Encoding", "gzip");
        check(s1.statusCode() == 200 && s1.headers().firstValue("Content-Type").orElse("").startsWith("application/json"), "共有の応答は JSON");
        check(s2.headers().firstValue("Content-Encoding").orElse("").equals("gzip") && gunzip(s2.body()).equals(new String(s1.body(), java.nio.charset.StandardCharsets.UTF_8)), "共有の応答は gzip でも同じ中身");
        check(Json.parseObject(new String(s1.body(), java.nio.charset.StandardCharsets.UTF_8)).containsKey("items"), "中身は一覧");
        HttpResponse<byte[]> small = req("GET", "/v/api/announce", null, "Accept-Encoding", "gzip");
        check(small.statusCode() == 200, "小さな応答も返る");

        // ---- ログイン: 検査が満員なら 503 と待ち時間、パスワード違いは 401
        HttpResponse<byte[]> reg = req("POST", "/v/api/register", "{\"name\":\"perfviewer\",\"password\":\"perf-pass-1\"}", "X-Requested-With", "keiba");
        check(reg.statusCode() == 200, "登録(" + reg.statusCode() + ")");
        String tok = Json.str(Json.parseObject(new String(reg.body(), java.nio.charset.StandardCharsets.UTF_8)), "token", "");
        check(!tok.isEmpty(), "トークンが返る");
        check(req("GET", "/v/api/me", null, "X-Session", tok).statusCode() == 200, "トークンで入れる");
        check(req("POST", "/v/api/login", "{\"name\":\"perfviewer\",\"password\":\"wrong-pass\"}", "X-Requested-With", "keiba").statusCode() == 401, "パスワード違いは 401");
        int permits = Accounts.HASH_SLOTS.availablePermits();
        Accounts.HASH_SLOTS.acquire(permits);
        try {
            HttpResponse<byte[]> busy = req("POST", "/v/api/login", "{\"name\":\"perfviewer\",\"password\":\"perf-pass-1\"}", "X-Requested-With", "keiba");
            Map<String, Object> bj = Json.parseObject(new String(busy.body(), java.nio.charset.StandardCharsets.UTF_8));
            check(busy.statusCode() == 503 && Json.l(bj, "retryAfterMs", 0) > 0, "満員なら 503 と待ち時間(" + busy.statusCode() + ")");
            check(req("GET", "/v/api/me", null, "X-Session", tok).statusCode() == 200, "満員でも、入っている人の通信は通る");
        } finally { Accounts.HASH_SLOTS.release(permits); }
        check(req("POST", "/v/api/login", "{\"name\":\"perfviewer\",\"password\":\"perf-pass-1\"}", "X-Requested-With", "keiba").statusCode() == 200, "空けば入れる(失敗として数えられていない)");

        // ---- 再起動(止めて、同じデータで起動し直す)しても、入ったまま
        web.stop(); store.close(); JsonFileStore.flushAll();
        Thread.sleep(200);
        Store store2 = new JsonFileStore(dir, true);
        GameData data2 = new GameData(store2); data2.load();
        Economy eco2 = new Economy(store2);
        Scheduler sch2 = new Scheduler(data2, eco2); sch2.runWithoutPlayers = true;
        WebAdmin web2 = new WebAdmin(data2, sch2, eco2, "pw-token", 0);
        check(web2.start(), "再起動");
        base = "http://127.0.0.1:" + web2.port();
        check(req("GET", "/v/api/me", null, "X-Session", tok).statusCode() == 200, "再起動しても、トークンのまま入れる");
        web2.stop(); store2.close();
    }
}
