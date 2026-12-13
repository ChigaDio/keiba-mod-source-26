package com.keiba.web;

import com.keiba.core.*;

import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;

/** 管理Webのバックアップ操作(状態・いますぐ保存・復元の予約・削除・設定)の検証。 */
public class BackupWebTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static HttpClient http = HttpClient.newHttpClient();
    static String base, TOKEN = "tok-backup";

    static HttpResponse<String> req(String method, String path, String body, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path));
        if (token != null) b.header("Authorization", "Bearer " + token);
        b.header("Content-Type", "application/json").header("X-Requested-With", "keiba");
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
        Path root = Files.createTempDirectory("keiba-bkweb");
        Store store = new JsonFileStore(root.resolve("data"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        WebAdmin web = new WebAdmin(data, sch, eco, TOKEN, 0);
        AutoRaces autos = new AutoRaces(data, eco); autos.load(System.currentTimeMillis());
        TradeHub hub = new TradeHub(data, eco, sch, autos); hub.load(System.currentTimeMillis());
        web.setAutoRaces(autos); web.setTradeHub(hub);
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();
        check(req("GET", "/api/backup", null, TOKEN).statusCode() == 404, "バックアップ未設定なら404");

        Backup bk = new Backup(root.resolve("data"), root.resolve("backups"), null);
        web.setBackup(bk);
        check(req("GET", "/api/backup", null, null).statusCode() == 401, "トークン無しは401");
        Map<String, Object> st = json(req("GET", "/api/backup", null, TOKEN));
        check(Json.b(st, "enabled", false) && Json.l(st, "intervalMin", 0) == 60 && Json.l(st, "maxDays", 0) == 7 && Json.list(st, "items").isEmpty(), "状態: 標準は60分ごと・7日・まだ0件");
        check(!Json.b(st, "canRestart", true), "再起動の仕組みが無ければ canRestart=false");

        HttpResponse<String> now = req("POST", "/api/backup/now", "{}", TOKEN);
        check(now.statusCode() == 200, "いますぐ保存");
        String name = Json.str(Json.obj(json(now), "item"), "name", "");
        check(name.endsWith("-manual.zip"), "名前に理由が入る " + name);
        check(Json.list(json(req("GET", "/api/backup", null, TOKEN)), "items").size() == 1, "一覧に出る");

        check(req("POST", "/api/backup/restore", "{\"name\":\"../etc/passwd\"}", TOKEN).statusCode() == 404, "不正な名前の復元は404");
        HttpResponse<String> rs = req("POST", "/api/backup/restore", "{\"name\":\"" + name + "\"}", TOKEN);
        check(rs.statusCode() == 200 && !Json.b(json(rs), "restarting", true), "復元を予約(再起動なし)");
        check(name.equals(Json.str(json(req("GET", "/api/backup", null, TOKEN)), "pending", "")), "状態に予約中が出る");
        check(Json.b(json(req("POST", "/api/backup/cancel", "{}", TOKEN)), "ok", false) && Backup.pending(root.resolve("backups")) == null, "予約を取り消せる");

        final boolean[] restarted = {false};
        bk.restartRequest = () -> restarted[0] = true;
        check(Json.b(json(req("GET", "/api/backup", null, TOKEN)), "canRestart", false), "再起動が使える環境なら canRestart=true");
        HttpResponse<String> rr = req("POST", "/api/backup/restore", "{\"name\":\"" + name + "\",\"restart\":true}", TOKEN);
        check(rr.statusCode() == 200 && Json.b(json(rr), "restarting", false) && restarted[0], "restart=true なら再起動を依頼する");
        bk.cancelRestore();

        check(req("POST", "/api/backup/delete", "{\"name\":\"" + name + "\"}", TOKEN).statusCode() == 200 && bk.list().isEmpty(), "削除できる");
        check(req("POST", "/api/backup/delete", "{\"name\":\"" + name + "\"}", TOKEN).statusCode() == 404, "もう無いものは404");
        check(req("POST", "/api/backup/nothing", "{}", TOKEN).statusCode() == 404, "未知の操作は404");

        // 設定は取引の設定から変えられる
        HttpResponse<String> put = req("PUT", "/api/trade-settings", "{\"values\":{\"backup.intervalMin\":15,\"backup.maxDays\":3}}", TOKEN);
        check(put.statusCode() == 200, "設定の保存");
        st = json(req("GET", "/api/backup", null, TOKEN));
        check(Json.l(st, "intervalMin", 0) == 15 && Json.l(st, "maxDays", 0) == 3, "間隔・日数が反映される");
        TradeSettings.reset();
        web.stop();
        System.out.println("done");
    }
}
