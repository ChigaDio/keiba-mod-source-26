package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.util.*;

/** KPI・行動ログの自己テスト。 */
public class KpiTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static HttpClient http = HttpClient.newHttpClient();
    static String base;
    static final String TOKEN = "kpi-token-1";

    static HttpResponse<String> req(String method, String path, String body, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path));
        if (token != null) b.header("Authorization", "Bearer " + token);
        b.header("Content-Type", "application/json");
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }
    static Map<String, Object> get(String p) throws Exception { return Json.parseObject(req("GET", p, null, TOKEN).body()); }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-kpi"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.runWithoutPlayers = true;
        AutoRaces ar = new AutoRaces(data, eco);
        long now = System.currentTimeMillis(), y = Training.CFG.yearMs;
        ar.load(now); ar.tick(now);
        WebAdmin web = new WebAdmin(data, sch, eco, TOKEN, 0);
        web.setAutoRaces(ar);
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();
        Kpi k = data.kpi;
        Kpi.enabled = true; Kpi.retentionDays = 30;

        // ---- 記録と集計
        k.log("join", "u1", "Steve", null, 0, "", "mc", now);
        for (int i = 0; i < 950; i++) k.log("train", "u1", "Steve", "h1", 0, "SPEED", "web", now + i);
        k.log("bet", "u1", "Steve", "r1", 500, "単勝", "game", now);
        k.log("payout", "u1", "Steve", "r1", 1200, "的中", "game", now);
        k.log("join", "u2", "Alex", null, 0, "", "mc", now);
        k.log("leave", "u2", "Alex", null, 600_000, "", "mc", now + 1);
        k.flush(now + 2000);
        int segs = 0; for (String id : store.ids(Store.NS_KPI_EVENTS)) if (id.startsWith("ev-")) segs++;
        check(segs >= 3 && segs <= 4, "950件超は400件ごとのセグメントに分かれる(ファイル数 " + segs + ")");
        check(store.ids(Store.NS_KPI_EVENTS).size() < 10, "1イベント=1ファイルにならない");
        Map<String, Object> day = store.getMap(Store.NS_KPI_DAYS, Kpi.dayOf(now));
        check(day != null && Json.l(Json.obj(day, "counts"), "train", 0) == 950 && Json.l(Json.obj(day, "sums"), "bet", 0) == 500, "日次集計");
        check(Json.list(day, "users").size() == 2 && Json.l(day, "newUsers", 0) == 2, "アクティブ/新規ユーザー");
        Map<String, Object> u1 = k.userDoc("u1", now);
        check(u1 != null && Json.l(Json.obj(u1, "counts"), "train", 0) == 950 && Json.l(u1, "sessions", 0) == 1 && Json.l(u1, "days", 0) == 1, "ユーザー累計");
        check(Json.l(k.userDoc("u2", now), "playMs", 0) == 600_000, "プレイ時間(退出時の秒数)が累計される");
        List<Map<String, Object>> ev = k.events("bet", "", 0, 50);
        check(ev.size() == 1 && Json.str(ev.get(0), "d", "").equals("単勝"), "種類で絞り込み");
        check(k.events("", "u2", 0, 50).size() == 2, "ユーザーで絞り込み");
        check(k.events("", "", 0, 20).size() == 20 && Json.l(k.events("", "", 0, 3).get(0), "t", 0) >= Json.l(k.events("", "", 0, 3).get(2), "t", 0), "新しい順");
        k.logThrottled("v1", 60_000, "web_view", "u1", "Steve", "farm", "web", now);
        k.logThrottled("v1", 60_000, "web_view", "u1", "Steve", "farm", "web", now + 1000);
        k.flush(now + 3000);
        check(k.events("web_view", "", 0, 10).size() == 1, "同じ画面の連続表示は間引かれる");
        // 再起動後も同じセグメントの続きに書く
        Kpi k2 = new Kpi(store);
        int before = store.ids(Store.NS_KPI_EVENTS).size();
        k2.log("feed", "u1", "Steve", "h1", 0, "", "web", now + 5000); k2.flush(now + 6000);
        check(store.ids(Store.NS_KPI_EVENTS).size() == before, "再起動後は未満杯のセグメントに続けて書く");
        // 無効化
        Kpi.enabled = false; k.log("train", "u9", "X", null, 0, "", "web", now); k.flush(now + 7000);
        check(k.userDoc("u9", now) == null, "無効のときは記録しない");
        Kpi.enabled = true;

        // ---- 保持期間
        long old = now - 40L * 86_400_000L;
        store.putMap(Store.NS_KPI_EVENTS, "ev-" + Kpi.dayOf(old) + "-0001", Json.map("events", new ArrayList<Object>(List.of(Json.map("t", old, "ty", "train")))));
        store.putMap(Store.NS_KPI_DAYS, Kpi.dayOf(old), Json.map("day", Kpi.dayOf(old), "counts", new LinkedHashMap<String, Object>()));
        k.sweep(now);
        check(!store.ids(Store.NS_KPI_EVENTS).contains("ev-" + Kpi.dayOf(old) + "-0001"), "保持期間(30日)を過ぎたイベントは削除");
        check(store.ids(Store.NS_KPI_DAYS).contains(Kpi.dayOf(old)), "日次集計はイベントより長く残る");

        // ---- レース詳細(自動レース)
        for (int i = 0; i < 3; i++) {
            Horse h = StarterHorses.foal(300 + i, Sex.COLT, now - Math.round(2.5 * y), "h-k" + i, data.skills);
            h.ownerUuid = "u1"; h.ownerName = "Steve"; h.name = "ケー" + i; data.saveHorse(h);
        }
        RaceInstance mt = ar.instanceOfRace("auto_maiden_turf");
        check(ar.register(mt.id, "u1", "Steve", data.horse("h-k0"), Style.SENKO, now) == null, "出走登録");
        ar.tick(mt.closeMs + 1);
        k.flush(mt.closeMs + 2);
        List<Object> idx = k.raceIndex();
        check(!idx.isEmpty() && Json.b(Json.obj0(idx.get(0)), "auto", false), "レース索引に自動レースが入る");
        Map<String, Object> rd = k.raceDetail(Json.str(Json.obj0(idx.get(0)), "id", ""));
        check(rd != null && Json.list(rd, "order").size() >= 2 && Json.list(rd, "field").size() == Json.list(rd, "order").size() && !Json.str(rd, "headline", "").isEmpty(), "レース詳細(出走表・着順・新聞見出し)");
        check(Json.list(rd, "commentary").size() > 0, "実況ログが残る");
        check(k.events("race_enter", "", 0, 5).size() >= 1 && k.events("race_finish", "", 0, 5).size() >= 1, "出走登録とレース終了のイベント");

        // ---- 通常レース(馬券・払戻・レース詳細)
        sch.timing.registration = 1000; sch.timing.prep = 3_600_000L;
        Venue v = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");
        v.rotation = DefaultRaces.defaultRotation(v.type, data.racesList());
        data.saveVenue(v);
        long t = now;
        for (int i = 0; i < 40; i++) { t += 2000; sch.tick(t); }
        RaceInstance open = null;
        for (RaceInstance ri : sch.all()) if (Scheduler.bettingOpen(ri.state)) { open = ri; break; }
        check(open != null, "発売中のレースがある");
        if (open != null) {
            eco.deposit("u1", 100_000);
            check(sch.buy(open.id, "u1", "Steve", BetType.WIN, new int[]{1}, 500, t) == null, "馬券購入");
            check(k.events("bet", "u1", 0, 10).stream().anyMatch(e -> Json.l(e, "a", 0) == 500), "馬券購入が記録される");
            long guard = t;
            for (int i = 0; i < 20000 && !data.store.ids(Store.NS_KPI_RACES).contains(open.id); i++) { guard += 30_000; sch.tick(guard); }
            k.flush(guard + 1);
            Map<String, Object> nr = k.raceDetail(open.id);
            check(nr != null && Json.l(Json.obj(nr, "betting"), "bet", 0) == 500 && Json.l(Json.obj(nr, "betting"), "tickets", 0) == 1, "通常レースの詳細に馬券の集計が入る");
            check(nr != null && !Json.b(nr, "auto", true), "通常レースは自動ではない");
        }
        // ---- API
        Map<String, Object> sm = get("/api/kpi/summary?days=7");
        check(Json.list(sm, "series").size() == 7 && Json.l(Json.obj(sm, "totals"), "train", 0) == 950, "API: summary");
        check(Json.l(Json.obj(sm, "funnel"), "users", 0) == 2 && Json.l(Json.obj(sm, "funnel"), "bet", 0) == 1 && Json.l(Json.obj(sm, "funnel"), "won", 0) == 1, "API: ファネル");
        check(sm.get("live") instanceof Map && Json.obj(sm, "live").containsKey("moneyTotal"), "API: ゲームの現状");
        check(Json.list(get("/api/kpi/events?type=train&limit=10"), "items").size() == 10, "API: events");
        Map<String, Object> us = get("/api/kpi/users?sort=actions");
        check(Json.list(us, "items").size() == 2 && Json.str(Json.obj0(Json.list(us, "items").get(0)), "name", "").equals("Steve"), "API: users(活動順)");
        Map<String, Object> ud = get("/api/kpi/users/u1");
        check(Json.list(ud, "events").size() > 0 && Json.list(ud, "horses").size() >= 3, "API: ユーザー詳細");
        check(req("GET", "/api/kpi/users/nobody", null, TOKEN).statusCode() == 404, "API: 不明ユーザーは404");
        Map<String, Object> rl = get("/api/kpi/races");
        check(Json.list(rl, "items").size() >= 1, "API: races");
        check(get("/api/kpi/races/" + Json.str(Json.obj0(Json.list(rl, "items").get(0)), "id", "")).containsKey("order"), "API: race詳細");
        HttpResponse<String> csv = req("GET", "/api/kpi/export?kind=users", null, TOKEN);
        check(csv.statusCode() == 200 && csv.headers().firstValue("Content-Type").orElse("").startsWith("text/csv") && csv.body().contains("Steve") && csv.headers().firstValue("Content-Disposition").orElse("").contains("keiba-users.csv"), "API: CSV(ユーザー)");
        check(req("GET", "/api/kpi/export?kind=events", null, TOKEN).body().contains("train"), "API: CSV(行動ログ)");
        check(req("GET", "/api/kpi/export?kind=days&days=3", null, TOKEN).statusCode() == 200 && req("GET", "/api/kpi/export?kind=races", null, TOKEN).statusCode() == 200, "API: CSV(日次/レース)");
        check(req("GET", "/api/kpi/export?kind=zzz", null, TOKEN).statusCode() == 400, "API: 不明なkindは400");
        check(Kpi.csvCell("=SUM(A1)").startsWith("'") && Kpi.csvCell("a,b").equals("\"a,b\"") && Kpi.csvCell(-5L).equals("-5"), "CSVの式注入対策・エスケープ");
        check(req("GET", "/api/kpi/summary", null, null).statusCode() == 401 && req("GET", "/api/kpi/users", null, "bad").statusCode() == 401, "API: 認証が必要");
        Map<String, Object> st = Json.parseObject(req("POST", "/api/kpi/settings", "{\"retentionDays\":7,\"raceLogMax\":50}", TOKEN).body());
        check(Json.l(st, "retentionDays", 0) == 7 && Kpi.retentionDays == 7 && Kpi.raceLogMax == 50, "API: 設定変更");
        Kpi.retentionDays = 30; Kpi.raceLogMax = 500; k.saveSettings();
        check(req("POST", "/api/kpi/clear", "{}", TOKEN).statusCode() == 400, "API: 全削除は確認が必要");
        check(Json.b(Json.parseObject(req("POST", "/api/kpi/clear", "{\"confirm\":\"DELETE\"}", TOKEN).body()), "ok", false) && store.ids(Store.NS_KPI_USERS).isEmpty() && k.raceIndex().isEmpty(), "API: 全削除");
        System.out.println("passed " + pass + ", failed " + fail);
    }
}
