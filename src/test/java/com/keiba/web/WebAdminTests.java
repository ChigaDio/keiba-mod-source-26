package com.keiba.web;

import com.keiba.core.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.util.*;

/** 管理Webの自己テスト。`java com.keiba.web.WebAdminTests`(失敗で終了コード1)。 */
public class WebAdminTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static HttpClient http = HttpClient.newHttpClient();
    static String base;
    static String TOKEN = "secret-token-123";

    static HttpResponse<String> req(String method, String path, String body, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path));
        if (token != null) b.header("Authorization", "Bearer " + token);
        b.header("Content-Type", "application/json");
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
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-web"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        WebAdmin web = new WebAdmin(data, sch, eco, TOKEN, 0);
        check(new WebAdmin(data, sch, eco, "", 0).start() == false, "トークン空では起動しない");
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();

        check(req("GET", "/api/meta", null, null).statusCode() == 401, "トークン無しは401");
        check(req("GET", "/api/meta", null, "wrong").statusCode() == 401, "違うトークンは401");
        HttpResponse<String> m = req("GET", "/api/meta", null, TOKEN);
        check(m.statusCode() == 200 && Json.list(json(m), "exprVars").size() > 20, "meta");
        check(Json.list(json(m), "templates").size() >= 20, "テンプレート一覧");

        // レース CRUD
        Map<String, Object> race = data.races.get("cond_1w").toMap();
        race.put("id", "test_race"); race.put("name", "テスト杯"); race.put("distance", 2400);
        check(req("PUT", "/api/races/test_race", Json.write(race), TOKEN).statusCode() == 200, "レース作成");
        check(data.races.containsKey("test_race") && data.races.get("test_race").distance == 2400, "反映された");
        check(Json.str(json(req("GET", "/api/races/test_race", null, TOKEN)), "name", "").equals("テスト杯"), "取得");
        race.put("distance", 10);
        HttpResponse<String> bad = req("PUT", "/api/races/test_race", Json.write(race), TOKEN);
        check(bad.statusCode() == 400, "不正な距離は400 (" + bad.statusCode() + ")");
        check(req("PUT", "/api/races/bad%20id", Json.write(race), TOKEN).statusCode() == 400, "不正なIDは400");
        check(req("POST", "/api/races/test_race/preview", "{\"seed\":5}", TOKEN).statusCode() == 200, "試走");
        HttpResponse<String> pv = req("POST", "/api/races/cond_1w/preview", "{\"seed\":5}", TOKEN);
        check(Json.list(json(pv), "order").size() >= 8, "試走の着順 (" + pv.body().substring(0, Math.min(80, pv.body().length())) + ")");
        check(req("DELETE", "/api/races/test_race", null, TOKEN).statusCode() == 200 && !data.races.containsKey("test_race"), "削除");
        check(req("DELETE", "/api/races/test_race", null, TOKEN).statusCode() == 404, "二重削除は404");

        // 種牡馬 / CPU / 称号 / 三冠 / スキル
        Map<String, Object> st = data.stallions.get("brave_heart").toMap(); st.put("id", "my_stud"); st.put("fee", 777);
        check(req("PUT", "/api/stallions/my_stud", Json.write(st), TOKEN).statusCode() == 200 && data.stallions.get("my_stud").fee == 777, "種牡馬");
        CpuHorseDef cd = new CpuHorseDef(); cd.id = "rival"; cd.name = "ライバル号"; cd.nickname = "宿敵";
        check(req("PUT", "/api/cpu/rival", Json.write(cd.toMap()), TOKEN).statusCode() == 200 && data.cpuHorses.containsKey("rival"), "CPU馬");
        Map<String, Object> ti = data.titles.values().iterator().next().toMap(); ti.put("id", "t_x"); ti.put("name", "新称号");
        check(req("PUT", "/api/titles/t_x", Json.write(ti), TOKEN).statusCode() == 200 && data.titles.containsKey("t_x"), "称号");
        Map<String, Object> cr = data.crowns.values().iterator().next().toMap(); cr.put("id", "c_x"); cr.put("name", "独自三冠");
        check(req("PUT", "/api/crowns/c_x", Json.write(cr), TOKEN).statusCode() == 200 && data.crowns.containsKey("c_x"), "三冠");
        Map<String, Object> sk = data.skills.get("kick").toMap(); sk.put("id", "my_skill"); sk.put("name", "テスト技");
        check(req("PUT", "/api/skills/my_skill", Json.write(sk), TOKEN).statusCode() == 200 && data.skills.get("my_skill") != null, "スキル");
        sk.put("condition", "phase ===");
        check(req("PUT", "/api/skills/my_skill", Json.write(sk), TOKEN).statusCode() == 400, "不正な条件式は400");
        check(json(req("POST", "/api/skills-validate", "{\"expr\":\"phase>=2 && order_rate<0.5\"}", TOKEN)).get("ok").equals(Boolean.TRUE), "式検証OK");
        check(req("POST", "/api/skills-validate", "{\"expr\":\"nope>1\"}", TOKEN).statusCode() == 400, "式検証NG");

        // 競馬場・スケジュール・タイミング・ウォレット
        HttpResponse<String> vr = req("POST", "/api/venue-from-template", "{\"templateId\":\"tokyo\",\"id\":\"tk\",\"name\":\"東京\"}", TOKEN);
        check(vr.statusCode() == 200 && data.venues.containsKey("tk") && !data.venues.get("tk").rotation.isEmpty(), "テンプレから競馬場");
        check(req("POST", "/api/venue-from-template", "{\"templateId\":\"tokyo\",\"id\":\"tk\"}", TOKEN).statusCode() == 409, "ID重複は409");
        check(req("POST", "/api/venue-rotation", "{\"venueId\":\"tk\",\"rotation\":[\"cond_1w\",\"derby_trial\"]}", TOKEN).statusCode() == 200 && data.venues.get("tk").rotation.size() == 2, "ローテーション更新");
        check(req("POST", "/api/venue-rotation", "{\"venueId\":\"tk\",\"rotation\":[\"nonexistent\"]}", TOKEN).statusCode() == 400, "存在しないレースは400");
        check(Json.list(json(req("GET", "/api/schedule", null, TOKEN)), "venues").size() == 1, "schedule");
        check(json(req("PUT", "/api/timing", "{\"registration\":30}", TOKEN)).get("registration").toString().startsWith("30"), "タイミング更新");
        check(sch.timing.registration == 30_000, "タイミングが反映");
        check(req("PUT", "/api/timing", "{\"registration\":0}", TOKEN).statusCode() == 400, "不正なタイミング");
        check(Json.l(json(req("POST", "/api/wallet/u-1", "{\"amount\":500}", TOKEN)), "balance", 0) == 500, "ウォレット付与");

        // 馬・プレイヤー・馬券・ランキング・殿堂
        SkillLibrary lib = SkillLibrary.withDefaults();
        Horse hz = StarterHorses.foal(7, Enums.Sex.COLT, 0, "web_h1", lib);
        hz.name = "ウェブ号"; hz.ownerUuid = "u-9"; hz.ownerName = "Steve"; hz.g1Wins = 2; hz.wins = 6; hz.retired = true; hz.earnings = 150_000;
        data.saveHorse(hz);
        Players.touch(store, "u-9", "Steve");
        eco.deposit("u-9", 4200);
        Farm fz = Farm.load(store, "u-9"); fz.setLevel(Farm.Facility.POOL, 3); fz.save(store);
        Betting.Ticket tk = new Betting.Ticket();
        tk.id = "tk1"; tk.playerId = "u-9"; tk.playerName = "Steve"; tk.raceInstanceId = "inst-none"; tk.type = Enums.BetType.WIN; tk.picks = new int[]{3}; tk.amount = 300; tk.createdMs = 5;
        store.putMap(Store.NS_TICKETS, tk.id, tk.toMap());

        HttpResponse<String> hl = req("GET", "/api/horses?owner=u-9", null, TOKEN);
        check(hl.statusCode() == 200 && hl.body().contains("web_h1"), "馬一覧(持ち主フィルタ)");
        HttpResponse<String> hd = req("GET", "/api/horses/web_h1", null, TOKEN);
        Map<String, Object> hdm = json(hd);
        check(hd.statusCode() == 200 && Json.str(hdm, "temperLabel", "").length() > 0 && Json.str(hdm, "growthLabel", "").length() > 0, "馬の詳細に気性・成長型ラベル");
        check(req("GET", "/api/horses/nope", null, TOKEN).statusCode() == 404, "存在しない馬は404");
        Map<String, Object> ed = new LinkedHashMap<>();
        ed.put("name", "改名号"); ed.put("temper", "FIERCE"); ed.put("growth", "LATE"); ed.put("g1Wins", 5); ed.put("fatigue", 33);
        HttpResponse<String> er = req("PUT", "/api/horses/web_h1", Json.write(ed), TOKEN);
        check(er.statusCode() == 200, "馬の編集 (" + er.statusCode() + " " + er.body() + ")");
        Horse after = data.horse("web_h1");
        check(after != null && after.name.equals("改名号") && after.temper == Enums.Temper.FIERCE && after.growth == Enums.Growth.LATE && after.g1Wins == 5 && after.fatigue == 33, "編集が反映");
        check(after.ownerUuid.equals("u-9") && after.id.equals("web_h1"), "持ち主とIDは変わらない");
        ed.put("temper", "WILD");
        check(req("PUT", "/api/horses/web_h1", Json.write(ed), TOKEN).statusCode() == 400, "不正な気性は400");
        Map<String, Object> bn = new LinkedHashMap<>(); bn.put("name", "   ");
        check(req("PUT", "/api/horses/web_h1", Json.write(bn), TOKEN).statusCode() == 400, "空の馬名は400");
        Map<String, Object> st2 = new LinkedHashMap<>(); st2.put("stats", Json.map("speed", 99999, "stamina", 0, "power", 500, "wit", 500, "flex", 500));
        check(req("PUT", "/api/horses/web_h1", Json.write(st2), TOKEN).statusCode() == 200 && data.horse("web_h1").stats.speed == 1200 && data.horse("web_h1").stats.stamina >= 1, "能力は1〜1200に丸められる");

        HttpResponse<String> pl = req("GET", "/api/players", null, TOKEN);
        check(pl.statusCode() == 200 && pl.body().contains("u-9") && pl.body().contains("Steve"), "プレイヤー一覧");
        Map<String, Object> pd = json(req("GET", "/api/players/u-9", null, TOKEN));
        check(Json.l(pd, "balance", 0) == 4200 && Json.list(pd, "horses").size() == 1 && Json.list(pd, "tickets").size() == 1, "プレイヤー詳細(所持金・馬・馬券)");
        check(Json.l(pd, "totalBet", 0) == 300, "馬券の賭け金合計");
        check(req("GET", "/api/players/nobody", null, TOKEN).statusCode() == 404, "存在しないプレイヤーは404");
        Map<String, Object> pe = new LinkedHashMap<>(); pe.put("balance", 777); pe.put("farm", Json.map("SLOPE", 4)); pe.put("name", "Alex");
        check(req("PUT", "/api/players/u-9", Json.write(pe), TOKEN).statusCode() == 200 && eco.balance("u-9") == 777, "所持金の編集");
        check(Farm.load(store, "u-9").level(Farm.Facility.SLOPE) == 4 && Farm.load(store, "u-9").level(Farm.Facility.POOL) == 3, "施設レベルの編集");
        check(Players.nameOf(data, "u-9").equals("Alex"), "名前の編集");
        check(req("PUT", "/api/players/u-9", Json.write(Json.map("farm", Json.map("SLOPE", 9))), TOKEN).statusCode() == 400, "施設レベル範囲外は400");
        check(req("PUT", "/api/players/u-9", "{\"balance\":-5}", TOKEN).statusCode() == 400, "負の所持金は400");
        check(Json.l(json(req("PUT", "/api/wallet/u-9", "{\"set\":1000}", TOKEN)), "balance", 0) == 1000 && eco.balance("u-9") == 1000, "ウォレットの直接設定");
        HttpResponse<String> tr = req("GET", "/api/tickets?player=u-9&limit=10", null, TOKEN);
        check(tr.statusCode() == 200 && tr.body().contains("tk1"), "馬券一覧");
        check(Json.list(json(req("GET", "/api/tickets?player=someone-else", null, TOKEN)), "tickets").isEmpty(), "馬券のプレイヤー絞り込み");

        Map<String, Object> rk = json(req("GET", "/api/rankings?limit=5", null, TOKEN));
        check(Json.list(rk, "horses").size() >= 1 && rk.containsKey("sires") && rk.containsKey("owners") && rk.containsKey("hallOfFame"), "ランキング");
        check(json(req("POST", "/api/hall-induct", "{}", TOKEN)).get("inducted") != null, "殿堂入り処理");
        check(data.horse("web_h1").hallOfFameMs > 0, "条件を満たした馬が殿堂入り");
        Map<String, Object> hr = json(req("GET", "/api/rankings", null, TOKEN));
        check(Json.list(hr, "hallOfFame").size() == 1, "殿堂一覧");
        check(req("DELETE", "/api/horses/web_h1", null, TOKEN).statusCode() == 200 && data.horse("web_h1") == null, "馬の削除");
        check(req("DELETE", "/api/horses/web_h1", null, TOKEN).statusCode() == 404, "二重削除は404");
        check(req("GET", "/api/horses", null, null).statusCode() == 401, "馬一覧はトークン必須");
        check(Json.list(json(req("GET", "/api/meta", null, TOKEN)), "tempers").size() == 3 && Json.list(json(req("GET", "/api/meta", null, TOKEN)), "facilities").size() == 6, "metaに気性・施設");

        // 静的ファイル
        HttpResponse<String> idx = req("GET", "/", null, null);
        check(idx.statusCode() == 200 && idx.body().contains("管理コンソール"), "index.html");
        check(req("GET", "/app.js", null, null).statusCode() == 200, "app.js");
        check(req("GET", "/style.css", null, null).statusCode() == 200, "style.css");
        check(req("GET", "/../secret", null, null).statusCode() == 404, "パストラバーサル(1)");
        check(req("GET", "/%2e%2e/x", null, null).statusCode() == 404, "パストラバーサル(2)");
        check(req("GET", "/nothing.js", null, null).statusCode() == 404, "存在しないファイル");
        boolean refused;
        try { HttpResponse<String> big = req("PUT", "/api/races/x", "x".repeat(2_000_000), TOKEN); refused = big.statusCode() == 413 || big.statusCode() == 400; }
        catch (java.io.IOException e) { refused = true; /* サーバーが途中で切断 */ }
        check(refused, "巨大ボディは拒否");

        web.stop(); store.close();
    }
}
