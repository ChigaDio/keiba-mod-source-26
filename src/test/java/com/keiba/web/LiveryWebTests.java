package com.keiba.web;

import com.keiba.core.*;

import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;

/** マイページの勝負服・メンコ API(/my/api/livery)の検証。 */
public class LiveryWebTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static HttpClient http = HttpClient.newHttpClient();
    static String base;

    static class Resp { int code; Map<String, Object> j; String raw; String cookie; }

    static Resp call(String method, String path, Object body, String cookie, boolean xrw) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path));
        b.header("Content-Type", "application/json");
        if (cookie != null) b.header("Cookie", "keiba_my=" + cookie);
        if (xrw) b.header("X-Requested-With", "keiba");
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(Json.write(body)));
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        Resp o = new Resp(); o.code = r.statusCode(); o.raw = r.body();
        try { o.j = Json.parseObject(r.body()); } catch (RuntimeException e) { o.j = new LinkedHashMap<>(); }
        for (String sc : r.headers().allValues("Set-Cookie")) if (sc.startsWith("keiba_my=")) { o.cookie = sc.substring(9, sc.indexOf(';')); if (sc.contains("HttpOnly") && sc.contains("SameSite=Strict")) o.j.put("_flags", true); }
        return o;
    }
    static Resp get(String p, String c) throws Exception { return call("GET", p, null, c, false); }
    static Resp post(String p, Object b, String c) throws Exception { return call("POST", p, b, c, true); }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    @SuppressWarnings("unchecked")
    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-lvweb"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        WebAdmin web = new WebAdmin(data, new Scheduler(data, eco), eco, "tok-lv", 0);
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();
        long now = System.currentTimeMillis();
        String pw = web.accounts().provision("u-steve", "Steve", now);
        String pw2 = web.accounts().provision("u-alex", "Alex", now);
        Horse h = StarterHorses.foal(3, Enums.Sex.COLT, now - 3 * Training.CFG.yearMs, "lvh1", data.skills);
        h.ownerUuid = "u-steve"; h.ownerName = "Steve"; h.name = "テスト馬"; data.saveHorse(h);
        Horse o = StarterHorses.foal(4, Enums.Sex.COLT, now - 3 * Training.CFG.yearMs, "lvh2", data.skills);
        o.ownerUuid = "u-alex"; o.ownerName = "Alex"; o.name = "他人馬"; data.saveHorse(o);
        String ck = post("/my/api/login", Map.of("name", "Steve", "password", pw), null).cookie;

        check(get("/my/api/livery", null).code == 401, "未ログインは401");
        check(get("/silks.js", null).code == 200 && get("/silks.js", null).raw.contains("drawJockey"), "描画スクリプトが配信される");
        check(get("/my/", null).raw.contains("silks.js"), "マイページが silks.js を読む");
        Resp g = get("/my/api/livery", ck);
        check(g.code == 200 && !Json.b(g.j, "registered", true), "初めは未登録(自動の柄)");
        check(Json.list(g.j, "horses").size() == 1 && Json.list(g.j, "cloth").size() == 8, "自分の馬だけ・ゼッケン8色");
        check(!g.raw.contains("他人馬"), "他人の馬は出ない");
        check(Json.list(Json.obj(g.j, "options"), "patterns").size() == Livery.Pattern.values().length, "柄の選択肢");

        Map<String, Object> s = new Livery.Silks().toMap(); s.put("body", 0x1565C0); s.put("pattern", "SASH"); s.put("pattern2", 0xFDD835); s.put("capPattern", "DOT");
        check(call("POST", "/my/api/livery/silks", Map.of("silks", s), ck, false).code == 403, "変更系はヘッダ必須");
        Resp sv = post("/my/api/livery/silks", Map.of("silks", s), ck);
        check(Json.b(sv.j, "ok", false) && Json.b(sv.j, "registered", false), "勝負服を保存 " + sv.raw);
        check(data.silksOf("u-steve").pattern == Livery.Pattern.SASH && data.silksOf("u-alex") == null, "本人だけに保存される");
        check(!Json.b(post("/my/api/livery/silks", Map.of(), ck).j, "ok", true), "内容なしは失敗");
        Map<String, Object> junk = new LinkedHashMap<>(); junk.put("body", "red"); junk.put("pattern", "../../x"); junk.put("sleeve", 99999999999L);
        Resp jr = post("/my/api/livery/silks", Map.of("silks", junk), ck);
        check(Json.b(jr.j, "ok", false) && data.silksOf("u-steve").pattern == Livery.Pattern.SOLID && data.silksOf("u-steve").sleeve <= 0xFFFFFF, "でたらめな値は丸められる");

        Map<String, Object> mk = Map.of("pattern", "STRIPE", "color", 0xFFFFFF, "accent", 0xE53935);
        Resp m1 = post("/my/api/livery/menko/lvh1", Map.of("menko", mk), ck);
        check(Json.b(m1.j, "ok", false) && data.horse("lvh1").menko.pattern == Livery.MenkoPattern.STRIPE, "メンコを保存 " + m1.raw);
        check(!Json.b(post("/my/api/livery/menko/lvh2", Map.of("menko", mk), ck).j, "ok", true) && !data.horse("lvh2").menko.present(), "他人の馬のメンコは変えられない");
        check(!Json.b(post("/my/api/livery/menko/nonexist", Map.of("menko", mk), ck).j, "ok", true), "存在しない馬は失敗");
        check(post("/my/api/livery/nothing", Map.of(), ck).code == 404, "未知の操作は404");
        Resp rs = post("/my/api/livery/reset", Map.of(), ck);
        check(Json.b(rs.j, "ok", false) && data.silksOf("u-steve") == null, "初期に戻す");
        // 管理APIにはマイページのセッションで入れない
        check(get("/api/docs", ck).code == 401, "マイページのセッションでは管理APIに入れない");
        web.stop();
    }
}
