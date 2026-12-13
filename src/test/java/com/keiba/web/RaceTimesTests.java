package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.*;

import java.nio.file.Files;
import java.util.*;

/** レースの時刻見積もり・複数レース登録・抽選を、Web(/my/api, /v/api)越しに確かめる。 */
public class RaceTimesTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    @SuppressWarnings("unchecked")
    static Map<String, Object> m(Object o) { return (Map<String, Object>) o; }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-times"));
        GameData data = new GameData(store); data.load();
        Venue v = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");
        v.rotation = DefaultRaces.defaultRotation(v.type, data.racesList()); data.saveVenue(v);
        for (String id : v.rotation) { RaceDef r = data.races.get(id); if (r == null) continue; r.ageRule = AgeRule.THREE_UP; r.sexRule = RaceDef.SexRule.ALL; r.minWins = 0; r.maxWins = -1; r.minEarnings = 0; r.requiredTitles.clear(); r.requiredWins.clear(); r.debutOnly = false; r.entryFee = 100; r.maxField = 4; r.minField = 4; data.saveRace(r); }
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.forecastSims = 40; sch.runWithoutPlayers = true; sch.lookAhead = 3;
        WebAdmin web = new WebAdmin(data, sch, eco, "admin-token-xyz", 0);
        long now = System.currentTimeMillis();
        sch.load(now); sch.tick(now);
        check(web.start(), "起動");
        MyPageTests.base = "http://127.0.0.1:" + web.port();
        String pw = web.accounts().provision("u-steve", "Steve", now);
        eco.setBalance("u-steve", 50000);
        for (int i = 0; i < 2; i++) {
            Horse h = StarterHorses.foal(40 + i, Sex.COLT, now - Math.round(3.0 * Training.CFG.yearMs), "h-s" + i, data.skills);
            h.ownerUuid = "u-steve"; h.ownerName = "Steve"; h.name = "テスト馬" + i; h.fatigue = 0; data.saveHorse(h);
        }
        String ck = MyPageTests.post("/my/api/login", Map.of("name", "Steve", "password", pw), null).cookie;

        // ---- スケジュール: 受付キューと時刻
        MyPageTests.Resp sc = MyPageTests.get("/my/api/schedule", ck);
        List<Object> reg = Json.list(sc.j, "registration");
        check(reg.size() == 3, "受付中+先のレースが3つ見える: " + reg.size());
        long prevClose = 0; boolean ordered = true, hasAll = true;
        for (Object o : reg) {
            Map<String, Object> r = m(o), t = m(r.get("times"));
            long c = Json.l(t, "tEntryClose", 0), bc = Json.l(t, "tBetClose", 0), st = Json.l(t, "tStart", 0), en = Json.l(t, "tEnd", 0);
            hasAll &= c > 0 && bc > c && st > bc && en > st && Json.l(t, "tResultEnd", 0) > en;
            ordered &= c >= prevClose; prevClose = c;
        }
        check(hasAll, "受付締切<馬券締切<発走<ゴール<結果 の順に時刻が入る");
        check(ordered, "先のレースほど締切が遅い");
        check(Json.i(m(m(reg.get(0)).get("times")), "queuePos", -1) == 0 && Json.i(m(m(reg.get(2)).get("times")), "queuePos", -1) == 2, "順番(queuePos)");
        long rem0 = Json.l(m(reg.get(0)), "remainingMs", -1), rem2 = Json.l(m(reg.get(2)), "remainingMs", -1);
        check(rem0 > 0 && rem2 > rem0, "残り時間は締切までの見積もり");

        // ---- 複数レースに同じ馬を登録 / 取り消し
        String i0 = Json.str(m(reg.get(0)), "instance", ""), i1 = Json.str(m(reg.get(1)), "instance", "");
        check(Json.b(MyPageTests.post("/my/api/race/enter", Map.of("instance", i0, "horse", "h-s0", "style", "SENKO"), ck).j, "ok", false), "1レース目に登録");
        check(Json.b(MyPageTests.post("/my/api/race/enter", Map.of("instance", i1, "horse", "h-s0", "style", "SASHI"), ck).j, "ok", false), "同じ馬を次のレースにも登録");
        check(!Json.b(MyPageTests.post("/my/api/race/enter", Map.of("instance", i1, "horse", "h-s0", "style", "SASHI"), ck).j, "ok", true), "同じレースへの二重登録は不可");
        reg = Json.list(MyPageTests.get("/my/api/schedule", ck).j, "registration");
        boolean e0 = false, e1 = false;
        for (Object o : reg) for (Object ho : Json.list(m(o), "horses")) {
            Map<String, Object> hm = m(ho);
            if (!Json.str(hm, "id", "").equals("h-s0")) continue;
            if (Json.str(m(o), "instance", "").equals(i0)) e0 = Json.b(hm, "entered", false) && Json.str(hm, "enteredStyle", "").equals("SENKO");
            if (Json.str(m(o), "instance", "").equals(i1)) e1 = Json.b(hm, "entered", false) && Json.str(hm, "enteredStyle", "").equals("SASHI");
        }
        check(e0 && e1, "どのレースに何の脚質で登録したかが見える");
        long bal = eco.balance("u-steve");
        check(Json.b(MyPageTests.post("/my/api/race/cancel", Map.of("instance", i1, "horse", "h-s0"), ck).j, "ok", false), "先のレースの登録を取り消せる");
        check(eco.balance("u-steve") == bal + 100, "取り消すと登録料が戻る");

        // ---- 馬券の画面にも時刻がつく(締切後)
        RaceInstance head = sch.instance(i0);
        // 発売前のレースは詳細を返さない。進めて発売に入ってから見る
        Json.map();
        long t = now;
        for (int k = 0; k < 600 && sch.prepared(i0) == null; k++) { t += 5_000; sch.tick(t); }
        check(sch.prepared(i0) != null || head.state == RaceInstance.State.DONE, "受付を終えると出走表ができる");
        if (sch.prepared(i0) != null) {
            MyPageTests.Resp d = MyPageTests.get("/my/api/betting/" + i0, ck);
            check(d.code == 200 && m(d.j.get("times")).containsKey("tBetClose"), "馬券の詳細にも時刻が入る");
            MyPageTests.Resp b = MyPageTests.get("/v/api/board", null);
            boolean any = false;
            for (Object o : Json.list(b.j, "items")) any |= m(o).containsKey("times");
            check(b.code == 200 && any, "視聴者向けの一覧にも時刻が入る");
        }

        // ---- 馬券の発売・締切の設定(管理コンソール)
        java.net.http.HttpClient hc = java.net.http.HttpClient.newHttpClient();
        java.util.function.BiFunction<String, String, Map<String, Object>> admin = (m, body) -> {
            try {
                var rq = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + web.port() + "/api/timing")).header("Authorization", "Bearer admin-token-xyz").header("X-Requested-With", "keiba").header("Content-Type", "application/json")
                        .method(m, body == null ? java.net.http.HttpRequest.BodyPublishers.noBody() : java.net.http.HttpRequest.BodyPublishers.ofString(body)).build();
                var rs = hc.send(rq, java.net.http.HttpResponse.BodyHandlers.ofString());
                return m(Json.parse(rs.body()));
            } catch (Exception ex) { throw new RuntimeException(ex); }
        };
        Map<String, Object> cur = admin.apply("GET", null);
        check(Json.l(cur, "betCloseLead", -1) == 0 && Json.l(cur, "lookAhead", 0) == 3, "進行の設定を取得できる");
        // 未変更の項目を送っても「変えた」扱いにならない
        admin.apply("PUT", Json.write(cur));
        check(!TradeSettings.isSet("race.prepSec") && !TradeSettings.isSet("race.betCloseLeadSec"), "変えていない項目は保存しない");
        Map<String, Object> res = admin.apply("PUT", "{\"registration\":300,\"betOpenDelay\":30,\"betCloseLead\":200}");
        check(Json.l(res, "registration", 0) == 300 && sch.timing.registration == 300_000, "受付時間をその場で変更");
        check(TradeSettings.isSet("race.registrationSec") && TradeSettings.l("race.betCloseLeadSec") == 200, "設定に保存される");
        check(Json.str(admin.apply("PUT", "{\"prep\":0}"), "error", "").length() > 0, "範囲外はエラー");

        // 発売開始の遅れと締切の前倒しが、売れる/売れないに効く
        RaceInstance ri = null;
        long tt = System.currentTimeMillis();
        sch.tick(tt);
        for (RaceInstance q : sch.all()) if (q.state == RaceInstance.State.REGISTRATION) { ri = q; break; }
        check(ri != null, "受付中のレースがある");
        long[] est = sch.estimate(ri, tt);
        long openAt = est[5], closeAt = est[1], startAt = est[2];
        check(openAt - est[0] == 30_000 && startAt - closeAt == 200_000, "見積もり: 発売は準備から30秒後・締切は発走の200秒前");
        // 時計を進めて、各時点で売れるか
        boolean okBefore = false, okMid = false, okAfter = true, sawPrepClosed = false;
        long t2 = tt;
        for (int k = 0; k < 4000 && t2 < closeAt + 20_000; k++) {
            t2 += 2_000; sch.tick(t2);
            RaceInstance cur2 = sch.instance(ri.id);
            if (cur2 == null || sch.prepared(ri.id) == null) continue;
            boolean open = sch.bettingOpen(cur2, t2);
            long[] e2 = sch.estimate(cur2, t2);
            if (t2 >= e2[0] && t2 < e2[5]) sawPrepClosed |= !open;
            if (t2 >= e2[5] + 4_000 && t2 < e2[1] - 4_000) okMid |= open;
            if (t2 >= e2[1] + 2_000 && open) okAfter = false;
        }
        check(sawPrepClosed, "準備が始まっても、発売開始までは売らない");
        check(okMid, "発売開始〜締切のあいだは売る");
        check(okAfter, "締切を過ぎたら売らない(ゲート入りの前でも)");
        web.stop();
    }
}
