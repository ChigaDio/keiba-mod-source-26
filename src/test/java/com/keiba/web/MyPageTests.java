package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.util.*;

/** マイページ(/my/api)の自己テスト。 */
public class MyPageTests {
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

    static Horse horse(GameData data, String id, String owner, String ownerName, double age, long now, long seed) {
        Horse h = StarterHorses.foal(seed, seed % 2 == 0 ? Sex.COLT : Sex.FILLY, now - Math.round(age * Training.CFG.yearMs), id, data.skills);
        h.ownerUuid = owner; h.ownerName = ownerName; h.name = "テスト" + id;
        data.saveHorse(h);
        return h;
    }

    static void run() throws Exception {
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-my"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        sch.runWithoutPlayers = true;
        sch.timing.registration = 1000; sch.timing.prep = 3_600_000L;
        WebAdmin web = new WebAdmin(data, sch, eco, "admin-token-xyz", 0);
        AutoRaces ar = new AutoRaces(data, eco);
        long now = System.currentTimeMillis();
        ar.load(now); ar.tick(now);
        web.setAutoRaces(ar);
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();

        String pwSteve = web.accounts().provision("u-steve", "Steve", now);
        String pwAlex = web.accounts().provision("u-alex", "Alex", now);
        eco.setBalance("u-steve", 30000L * Money.K); eco.setBalance("u-alex", 5000L * Money.K);
        for (int i = 0; i < 3; i++) horse(data, "h-s" + i, "u-steve", "Steve", 3.0 + i, now, 40 + i);
        horse(data, "h-a0", "u-alex", "Alex", 3.0, now, 60);
        Horse young = horse(data, "h-sd", "u-steve", "Steve", 2.4, now, 70);

        // ---- 静的ページ
        Resp pg = get("/my/", null);
        check(pg.code == 200 && pg.raw.contains("マイ厩舎"), "マイページのHTML");
        check(get("/my/my.js", null).code == 200 && get("/my/my.css", null).code == 200, "JS/CSS");
        check(get("/my", null).code == 200 || get("/my", null).code == 302, "/my の転送");

        // ---- 認証
        Resp r = get("/my/api/me", null);
        check(r.code == 401 && Json.b(r.j, "login", false), "未ログインは401");
        check(call("POST", "/my/api/login", Map.of("name", "Steve", "password", pwSteve), null, false).code == 403, "X-Requested-Withなしは403");
        check(post("/my/api/login", Map.of("name", "Steve", "password", "wrong-pass9"), null).code == 401, "違うパスワードは401");
        check(post("/my/api/login", Map.of("name", "nobody", "password", "wrong-pass9"), null).code == 401, "存在しないIDも401");
        Resp li = post("/my/api/login", Map.of("name", "steve", "password", pwSteve), null);
        check(li.code == 200 && li.cookie != null && li.cookie.length() == 64, "ログイン成功(IDは大文字小文字を区別しない)");
        check(Json.b(li.j, "_flags", false), "Cookieは HttpOnly + SameSite=Strict");
        String ck = li.cookie;
        Resp me = get("/my/api/me", ck);
        check(me.code == 200 && Json.str(me.j, "name", "").equals("Steve") && Json.l(me.j, "balance", 0) == 30000L * Money.K, "me");
        check(get("/my/api/me", "0".repeat(64)).code == 401, "でたらめなセッションは401");
        check(call("POST", "/my/api/shop/buy", Map.of("feed", "minecraft:carrot", "count", 1), ck, false).code == 403, "変更系はヘッダ必須");
        check(get("/api/meta", ck).code == 401, "マイページのセッションでは管理APIに入れない");

        // ---- 馬
        Resp hl = get("/my/api/horses", ck);
        check(Json.list(hl.j, "items").size() == 4, "自分の馬だけ(4頭)");
        check(!hl.raw.contains("テストh-a0"), "他人の馬は含まれない");
        check(get("/my/api/horses/h-a0", ck).code == 404, "他人の馬の詳細は404");
        Resp hd = get("/my/api/horses/h-s0", ck);
        check(hd.code == 200 && Json.list(hd.j, "stats").size() == 5 && hd.j.get("can") instanceof Map, "詳細");
        check(post("/my/api/horses/h-a0/train", Map.of("kind", "SPEED"), ck).j.get("ok") == Boolean.FALSE, "他人の馬は訓練できない");
        Resp tr = post("/my/api/horses/h-s0/train", Map.of("kind", "SPEED"), ck);
        check(Json.b(tr.j, "ok", false), "訓練できる: " + tr.raw);
        check(!Json.b(post("/my/api/horses/h-s0/train", Map.of("kind", "SPEED"), ck).j, "ok", true), "クールダウン中は不可");
        check(Json.b(post("/my/api/horses/h-s1/rest", Map.of(), ck).j, "ok", false), "放牧");
        check(!Json.b(post("/my/api/horses/h-s2/train", Map.of("kind", "NOPE"), ck).j, "ok", true), "不正な種類は不可");
        // エサ
        check(!Json.b(post("/my/api/horses/h-s2/feed", Map.of("feed", "minecraft:carrot"), ck).j, "ok", true), "在庫なしは与えられない");
        Resp by = post("/my/api/shop/buy", Map.of("feed", "minecraft:carrot", "count", 3), ck);
        check(Json.b(by.j, "ok", false) && Json.l(by.j, "balance", 0) == 30000L * Money.K - 3 * Ranch.feedPrice("minecraft:carrot"), "エサを買う");
        check(!Json.b(post("/my/api/shop/buy", Map.of("feed", "minecraft:carrot", "count", 100000), ck).j, "ok", true), "数量の上限");
        check(!Json.b(post("/my/api/shop/buy", Map.of("feed", "minecraft:bedrock", "count", 1), ck).j, "ok", true), "未知のエサ");
        Resp fd = post("/my/api/horses/h-s2/feed", Map.of("feed", "minecraft:carrot"), ck);
        check(Json.b(fd.j, "ok", false), "エサを与える: " + fd.raw);
        Resp sh = get("/my/api/shop", ck);
        long stock = 0; for (Object o : Json.list(sh.j, "items")) { @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o; if (Json.str(m, "id", "").equals("minecraft:carrot")) stock = Json.l(m, "stock", 0); }
        check(stock == 2, "在庫が減る (" + stock + ")");
        // 改名・スキル
        check(Json.b(post("/my/api/horses/h-s0/rename", Map.of("name", "ホシノヒカリ"), ck).j, "ok", false), "改名");
        check(!Json.b(post("/my/api/horses/h-s0/rename", Map.of("name", "<script>"), ck).j, "ok", true), "危険な名前は不可");
        // 幼駒を強制的に競走馬にする(一覧と詳細に出る・他人の馬や成馬はできない)
        Horse foal = horse(data, "h-fl", "u-steve", "Steve", 0.6, now, 80);
        Resp lst = get("/my/api/horses", ck);
        boolean listed = false; for (Object o : Json.list(lst.j, "items")) { @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o; if ("h-fl".equals(m.get("id"))) listed = Json.b(m, "canDebut", false); }
        check(listed, "幼駒は一覧に「競走馬にできる」と出る");
        check(!Json.b(get("/my/api/horses/h-s0", ck).j, "canDebut", true), "成馬には出ない");
        check(!Json.b(post("/my/api/horses/h-a0/debut", Map.of(), ck).j, "ok", true), "他人の馬は競走馬にできない");
        check(!Json.b(post("/my/api/horses/h-s0/debut", Map.of(), ck).j, "ok", true), "すでに競走馬なら不可");
        Resp db = post("/my/api/horses/h-fl/debut", Map.of(), ck);
        check(Json.b(db.j, "ok", false), "幼駒を競走馬にできる");
        check(data.horse("h-fl").ageYears(System.currentTimeMillis(), Training.CFG.yearMs) >= 2.0, "年齢が2歳になる");
        check(!Json.b(post("/my/api/horses/h-fl/debut", Map.of(), ck).j, "ok", true), "2回目は不可");
        // 牧場
        Resp fm = get("/my/api/farm", ck);
        check(Json.list(fm.j, "facilities").size() == 6, "施設6種");
        check(Json.b(post("/my/api/farm/upgrade", Map.of("facility", "TURF"), ck).j, "ok", false), "施設強化");
        check(!Json.b(post("/my/api/farm/upgrade", Map.of("facility", "XXX"), ck).j, "ok", true), "不正な施設");

        // ---- スケジュール・自動レース
        Resp sc = get("/my/api/schedule", ck);
        check(Json.list(sc.j, "auto").size() >= 5, "自動レース一覧(新馬戦・未勝利戦・マイナーローカル)");
        String debut = null;
        for (Object o : Json.list(sc.j, "auto")) { @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o; if (Json.str(m, "raceId", "").equals("auto_debut_turf")) debut = Json.str(m, "instance", ""); }
        check(debut != null, "新馬戦(自動)がある");
        Resp en = post("/my/api/race/enter", Map.of("instance", debut, "horse", "h-sd", "style", "SENKO"), ck);
        check(Json.b(en.j, "ok", false), "自動レースに登録: " + en.raw);
        check(young.registeredRaceId.isEmpty() && data.horse("h-sd").registeredRaceId.equals(debut), "馬に登録が付く");
        check(!Json.b(post("/my/api/race/enter", Map.of("instance", debut, "horse", "h-a0", "style", "SENKO"), ck).j, "ok", true), "他人の馬は登録できない");
        check(!Json.b(post("/my/api/race/enter", Map.of("instance", debut, "horse", "h-s0", "style", "XX"), ck).j, "ok", true), "不正な脚質");
        check(Json.b(post("/my/api/race/cancel", Map.of("instance", debut, "horse", "h-sd"), ck).j, "ok", false), "取り消し");
        check(data.horse("h-sd").registeredRaceId.isEmpty(), "登録が外れる");
        // 条件を満たさないレース
        String minor = null;
        for (Object o : Json.list(get("/my/api/schedule", ck).j, "auto")) { @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o; if (Json.str(m, "raceId", "").equals("auto_debut_dirt")) minor = Json.str(m, "instance", ""); }
        data.horse("h-s0").injuredUntilMs = 0; // 乱数の怪我で別理由のエラーにならないように
        Resp bad = post("/my/api/race/enter", Map.of("instance", minor, "horse", "h-s0", "style", "SENKO"), ck);
        check(!Json.b(bad.j, "ok", true) && Json.str(bad.j, "error", "").contains("2歳"), "3歳以上の馬は新馬戦(ダート)に出られない: " + bad.raw);
        // 結果まで進める
        Resp en2 = post("/my/api/race/enter", Map.of("instance", debut, "horse", "h-sd", "style", "SENKO"), ck);
        check(Json.b(en2.j, "ok", false), "再登録");
        ar.tick(ar.instance(debut).closeMs + 1);
        Resp rs = get("/my/api/results", ck);
        check(Json.list(rs.j, "auto").size() == 1, "結果が出る");
        check(Json.list(get("/my/api/notices", ck).j, "items").size() >= 1, "お知らせが届く");
        check(Json.list(get("/my/api/results?scope=all", ck).j, "auto").size() == 1, "全体の結果");

        // ---- 馬券
        Venue v = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");
        v.rotation = DefaultRaces.defaultRotation(v.type, data.racesList());
        data.saveVenue(v);
        long t = now;
        for (int i = 0; i < 40; i++) { t += 2000; sch.tick(t); }
        try { Thread.sleep(Math.max(0, t - System.currentTimeMillis() + 50)); } catch (InterruptedException ie) {}   // 画面側は実時計を見るので、仮想時計に追いつくまで待つ
        Resp bl = get("/my/api/betting", ck);
        List<Object> open = Json.list(bl.j, "items");
        check(!open.isEmpty(), "発売中のレースがある");
        if (!open.isEmpty()) {
            @SuppressWarnings("unchecked") String inst = Json.str((Map<String, Object>) open.get(0), "instance", "");
            Resp bd = get("/my/api/betting/" + inst, ck);
            check(bd.code == 200 && Json.list(bd.j, "entrants").size() >= 4 && Json.list(bd.j, "betTypes").size() >= 5, "出馬表・パドック情報");
            @SuppressWarnings("unchecked") Map<String, Object> e0 = (Map<String, Object>) Json.list(bd.j, "entrants").get(0);
            check(e0.containsKey("look") && e0.containsKey("winOdds") && e0.containsKey("mark"), "パドック・オッズ・印");
            long b0 = eco.balance("u-steve");
            Resp bt = post("/my/api/bet", Map.of("instance", inst, "type", "WIN", "picks", List.of(1), "amount", 300), ck);
            check(Json.b(bt.j, "ok", false) && eco.balance("u-steve") == b0 - 300, "単勝を買う: " + bt.raw);
            check(!Json.b(post("/my/api/bet", Map.of("instance", inst, "type", "WIN", "picks", List.of(99), "amount", 100), ck).j, "ok", true), "存在しない馬番");
            check(!Json.b(post("/my/api/bet", Map.of("instance", inst, "type", "WIN", "picks", List.of(1), "amount", 50), ck).j, "ok", true), "100G未満は不可");
            check(!Json.b(post("/my/api/bet", Map.of("instance", inst, "type", "WIN", "picks", List.of(1), "amount", 9_999_999), ck).j, "ok", true), "所持金超過は不可");
            check(!Json.b(post("/my/api/bet", Map.of("instance", inst, "type", "TRIFECTA", "picks", List.of(1, 1, 2), "amount", 100), ck).j, "ok", true), "同じ馬の重複は不可");
            check(Json.list(get("/my/api/betting/" + inst, ck).j, "tickets").size() == 1, "自分の馬券が出る");
            check(Json.list(get("/my/api/tickets", ck).j, "tickets").size() >= 1, "馬券履歴");
            // ---- 本物風の券面
            Map<String, Object> mine0 = Json.obj0(Json.list(get("/my/api/betting/" + inst, ck).j, "tickets").get(0));
            Map<String, Object> fc = Json.obj0(mine0.get("face"));
            check("単勝".equals(fc.get("typeLabel")) && "01".equals(fc.get("combo")) && Json.l(fc, "amount", 0) == 300, "レース画面の馬券に券面(単勝・01・300G)");
            check(!Json.str(fc, "venueShort", "").isEmpty() && !Json.str(fc, "raceName", "").isEmpty() && Json.i(fc, "raceNo", 0) >= 1 && Json.i(fc, "raceNo", 0) <= 12, "券面に競馬場名・レース名・R");
            check(Json.str(fc, "serial", "").matches("\\d{4}-\\d{4}-\\d{4}") && !Json.str(fc, "horse", "").isEmpty() && Json.list(fc, "qr").size() >= 21, "券面に通し番号・馬名・2次元コード");
            Map<String, Object> hist0 = Json.obj0(Json.list(get("/my/api/tickets", ck).j, "tickets").get(0));
            check(Json.obj0(hist0.get("face")).get("serial") != null && Json.obj0(hist0.get("face")).get("serial").equals(fc.get("serial")), "履歴の券面も同じ通し番号");
            check(get("/my/ticket.js", null).code == 200 && get("/my/", null).raw.contains("ticket.js"), "ticket.js を配信・読み込む");
        }
        check(get("/my/api/betting/not-a-race", ck).code == 404, "存在しないレース");

        // ---- 牧場(建てる・改築・引っ越し・日課)
        Resp r0 = get("/my/api/ranchsite", ck);
        check(r0.code == 200 && !Json.b(r0.j, "has", true) && Json.list(r0.j, "levels").size() == 5, "牧場: 最初は持っていない");
        Resp rb = post("/my/api/ranchsite/build", Map.of("rot", 0), ck);
        check(Json.b(rb.j, "ok", false), "牧場を建てる申請 " + rb.raw);
        check(!Json.b(post("/my/api/ranchsite/build", Map.of("rot", 0), ck).j, "ok", true), "牧場はひとり1つ");
        Map<String, Object> rv = Json.obj(rb.j, "screen");
        check(Json.str(rv, "state", "").equals("PENDING_BUILD") && Json.b(rv, "pending", false), "建設待ちと表示");
        check(!Json.b(post("/my/api/ranchsite/upgrade", Map.of(), ck).j, "ok", true), "工事中は改築できない");
        for (RanchSite ps : web.ranch().sites.pending()) web.ranch().sites.complete(ps.ownerUuid, 70, now);
        Resp r1 = get("/my/api/ranchsite", ck);
        check(Json.str(r1.j, "state", "").equals("BUILT") && Json.i(r1.j, "level", 0) == 1 && Json.i(r1.j, "y", 0) == 70, "完成して営業中");
        check(Json.list(r1.j, "horses").size() >= 1, "馬の予定が出る");
        Map<String, Object> rh = (Map<String, Object>) Json.list(r1.j, "horses").get(0);
        check(Json.list(rh, "timeline").size() >= 5 && !Json.str(rh, "now", "").isEmpty(), "馬の1日の予定と今の様子");
        eco.setBalance("u-steve", 200_000L * Money.K);
        Resp ru = post("/my/api/ranchsite/upgrade", Map.of(), ck);
        check(Json.b(ru.j, "ok", false) && eco.balance("u-steve") == 200_000L * Money.K - RanchBlueprint.costTo(2), "Lv2へ改築の申請と費用");
        for (RanchSite ps : web.ranch().sites.pending()) web.ranch().sites.complete(ps.ownerUuid, 70, now);
        check(Json.i(get("/my/api/ranchsite", ck).j, "level", 0) == 2, "改築でLv2");
        Resp rm = post("/my/api/ranchsite/move", Map.of("rot", 1), ck);
        check(Json.b(rm.j, "ok", false), "引っ越しの申請 " + rm.raw);
        for (RanchSite ps : web.ranch().sites.pending()) web.ranch().sites.complete(ps.ownerUuid, 75, now);
        Resp r2 = get("/my/api/ranchsite", ck);
        check(Json.i(r2.j, "level", 0) == 2 && Json.i(r2.j, "moves", 0) == 1 && Json.i(r2.j, "y", 0) == 75 && Json.l(r2.j, "moveLeftMs", 0) > 0, "引っ越し後もレベルを維持・クールタイム");
        check(!Json.b(post("/my/api/ranchsite/move", Map.of("rot", 0), ck).j, "ok", true), "引っ越しは続けてできない");
        check(post("/my/api/ranchsite/bogus", Map.of(), ck).code == 404, "不明な操作は404");
        check(get("/my/api/ranchsite", null).code == 401, "ログインしていないと見られない");
        // ---- パスワード
        String ck2 = post("/my/api/login", Map.of("name", "Steve", "password", pwSteve), null).cookie;
        check(!Json.b(post("/my/api/password", Map.of("old", "bad", "new", "newpass123"), ck).j, "ok", true), "現在のパスワードが違う");
        check(!Json.b(post("/my/api/password", Map.of("old", pwSteve, "new", "short"), ck).j, "ok", true), "短すぎる");
        // ---- 種付け(Web)
        Horse bm = horse(data, "h-bm", "u-steve", "Steve", 4.0, now, 81), bs = horse(data, "h-bs", "u-steve", "Steve", 4.0, now, 80);
        Horse as = horse(data, "h-as", "u-alex", "Alex", 4.0, now, 82);
        for (Horse x : new Horse[]{bm, bs, as}) { Lifecycle.retire(x); data.saveHorse(x); }
        Resp bk = get("/my/api/breeding", ck);
        check(bk.code == 200 && Json.list(bk.j, "mares").size() == 1 && Json.str(bk.j, "selected", "").equals("h-bm"), "種付け画面: 牝馬が出る");
        check(Json.list(bk.j, "sires").size() >= 1 && Json.list(bk.j, "mine").size() == 1, "種付け画面: 種牡馬と自分の種牡馬");
        check(post("/my/api/breeding/breed", Map.of("mare", "h-bm", "sire", "h-as", "template", false), ck).j.get("ok") == Boolean.FALSE, "非公開の他人の馬では種付けできない");
        Resp sr = post("/my/api/horses/h-as/stud", Map.of("fee", 100L * Money.K, "available", true), ck);
        check(sr.code == 404, "他人の馬の種牡馬設定は404");
        Resp sm = post("/my/api/horses/h-bs/stud", Map.of("fee", 250L * Money.K, "available", true), ck);
        check(Json.b(sm.j, "ok", false), "自分の種牡馬を公開 " + sm.raw);
        check(post("/my/api/horses/h-bm/stud", Map.of("fee", 250L * Money.K, "available", true), ck).j.get("ok") == Boolean.FALSE, "牝馬は種牡馬にできない");
        // 他人(Alex)の公開馬を Steve が使うと料金が Alex に入る
        as.studAvailable = true; as.studFee = 300; data.saveHorse(as);
        long sb = eco.balance("u-steve"), ab = eco.balance("u-alex");
        Resp br = post("/my/api/breeding/breed", Map.of("mare", "h-bm", "sire", "h-as", "template", false), ck);
        check(Json.b(br.j, "ok", false), "公開中の他人の馬と種付け " + br.raw);
        check(eco.balance("u-steve") == sb - 300 && eco.balance("u-alex") == ab + 300, "種付け料が支払われる");
        check(data.horse("h-bm").lastBreedMs > 0, "種付け済みの記録");
        check(post("/my/api/breeding/breed", Map.of("mare", "h-bm", "sire", "h-bs", "template", false), ck).j.get("ok") == Boolean.FALSE, "休養/妊娠中の牝馬は続けて種付けできない");
        // 出産(受胎していなければ強制的に妊娠させる)
        Horse bmh = data.horse("h-bm");
        if (bmh.pregnantUntilMs <= 0) { bmh.lastBreedMs = 0; data.saveHorse(bmh); Resp b2 = post("/my/api/breeding/breed", Map.of("mare", "h-bm", "sire", "h-bs", "template", false), ck); check(Json.b(b2.j, "ok", false), "自分の種牡馬(公開中)と種付け"); bmh = data.horse("h-bm"); }
        if (bmh.pregnantUntilMs <= 0) { bmh.pregnantUntilMs = now - 1; bmh.pregnantSireData = bs.toJson(); bmh.pregnantSireId = bs.id; bmh.pregnantSireName = bs.name; bmh.pregnancySeed = 5; }
        else bmh.pregnantUntilMs = now - 1;
        data.saveHorse(bmh);
        int before = data.horsesOf("u-steve").size();
        List<Horse> born = web.ranch().deliverDue(now);
        check(born.size() == 1 && data.horsesOf("u-steve").size() == before + 1 && born.get(0).ownerUuid.equals("u-steve"), "出産: 仔馬が持ち主に生まれる");
        check(data.horse("h-bm").pregnantUntilMs == 0 && web.ranch().deliverDue(now).isEmpty(), "出産は一度だけ");
        check(get("/my/api/results?scope=mine", ck).raw.contains("仔馬を産みました"), "出産のお知らせ");

        Resp pc = post("/my/api/password", Map.of("old", pwSteve, "new", "newpass123"), ck);
        check(Json.b(pc.j, "ok", false) && pc.cookie != null, "変更できる・新しいCookieが出る");
        check(get("/my/api/me", ck2).code == 401 && get("/my/api/me", ck).code == 401, "古いセッションは無効");
        check(get("/my/api/me", pc.cookie).code == 200, "新しいセッションは有効");
        check(post("/my/api/login", Map.of("name", "Steve", "password", pwSteve), null).code == 401, "古いパスワードは使えない");
        check(post("/my/api/login", Map.of("name", "Steve", "password", "newpass123"), null).code == 200, "新しいパスワードでログイン");
        // ロックアウト
        for (int i = 0; i < 5; i++) post("/my/api/login", Map.of("name", "Alex", "password", "wrong-" + i + "aa"), null);
        Resp lk = post("/my/api/login", Map.of("name", "Alex", "password", pwAlex), null);
        check(lk.code == 401 && Json.l(lk.j, "retryAfterMs", 0) > 0, "連続失敗でロック");
        // ログアウト
        check(post("/my/api/logout", Map.of(), pc.cookie).code == 200 && get("/my/api/me", pc.cookie).code == 401, "ログアウト");

        // ---- 管理API
        HttpRequest ar1 = HttpRequest.newBuilder(URI.create(base + "/api/accounts/u-alex")).header("Authorization", "Bearer admin-token-xyz").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"Alex\"}")).build();
        Map<String, Object> rj = Json.parseObject(http.send(ar1, HttpResponse.BodyHandlers.ofString()).body());
        check(Json.str(rj, "password", "").length() == 12, "管理者がパスワードを再発行");
        check(web.accounts().login("Alex", Json.str(rj, "password", ""), now + 10 * 60_000L).token != null, "再発行したパスワードでログイン(ロック解除後)");
        HttpRequest ar2 = HttpRequest.newBuilder(URI.create(base + "/api/accounts")).header("Authorization", "Bearer admin-token-xyz").GET().build();
        String list = http.send(ar2, HttpResponse.BodyHandlers.ofString()).body();
        check(list.contains("Steve") && list.contains("Alex") && !list.contains("hash") && !list.contains("salt"), "アカウント一覧にハッシュは出ない");
        HttpRequest ar3 = HttpRequest.newBuilder(URI.create(base + "/api/auto-races")).header("Authorization", "Bearer admin-token-xyz").GET().build();
        Map<String, Object> aj = Json.parseObject(http.send(ar3, HttpResponse.BodyHandlers.ofString()).body());
        check(Json.list(aj, "open").size() >= 5 && Json.list(aj, "results").size() == 1, "管理: 自動レース");
        System.out.println("passed " + pass + ", failed " + fail);
    }
}
