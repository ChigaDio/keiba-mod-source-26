package com.keiba.web;

import com.keiba.core.*;

import java.net.URI;
import java.net.http.*;
import java.nio.file.Files;
import java.util.*;

/** 競馬ヒストリー: 公開API(ログインなし)・一覧と検索・馬ごとの紹介文/年表/1走ごとの記録・COM馬・存在しない馬・公開ページ。 */
public class HistoryWebTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static HttpClient http = HttpClient.newHttpClient();
    static String base;
    static class Resp { int code; Map<String, Object> j; String raw; }
    static Resp get(String path) throws Exception {
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(base + path)).GET().build(), HttpResponse.BodyHandlers.ofString());
        Resp o = new Resp(); o.code = r.statusCode(); o.raw = r.body();
        try { o.j = Json.parseObject(r.body()); } catch (RuntimeException e) { o.j = new LinkedHashMap<>(); }
        return o;
    }
    @SuppressWarnings("unchecked") static List<Object> ls(Object o) { return (List<Object>) o; }
    @SuppressWarnings("unchecked") static Map<String, Object> mp(Object o) { return (Map<String, Object>) o; }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static Map<String, Object> rec(String race, String grade, long ms, int rank, int pop, double odds) {
        return Json.map("instance", "i" + ms, "race", race, "grade", grade, "gradeLabel", grade, "ms", ms, "venue", "東京競馬場", "surface", "芝", "distance", 2000, "name", "ヒスト一号",
                "rank", rank, "field", 12, "time", 120.5, "margin", rank == 1 ? 1.1 : 0.4, "last3f", 34.2, "pop", pop, "odds", odds, "jockey", "吉田", "style", "差し", "prize", 5000);
    }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-hw"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.runWithoutPlayers = true;
        WebAdmin web = new WebAdmin(data, sch, eco, "hw-token", 0);
        long now = System.currentTimeMillis();
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();

        Horse h = new Horse(); h.id = "hist-1"; h.name = "ヒスト一号"; h.sex = Enums.Sex.COLT; h.sireName = "父馬"; h.damName = "母馬"; h.ownerName = "歴史オーナー";
        h.birthMs = now - 3 * Training.CFG.yearMs; h.runs = 4; h.wins = 2; h.seconds = 1; h.g1Wins = 1; h.earnings = 20_000; h.titles.add("ターフの雷神");
        data.saveHorse(h);
        List<Object> items = new ArrayList<>();
        items.add(rec("有馬記念", "G1", now - 1000, 1, 7, 18.5));
        items.add(rec("京王杯", "G3", now - 2000, 2, 2, 3.1));
        items.add(rec("未勝利戦", "COND", now - 3000, 1, 1, 1.8));
        items.add(rec("新馬戦", "COND", now - 4000, 5, 3, 4.0));
        store.putMap(Records.NS_HORSE, "hist-1", Json.map("items", items));
        // COM馬: 馬の記録はなく、結果だけ残っている
        store.putMap(Records.NS_HORSE, "com-77", Json.map("items", List.of(rec("桜花賞", "G1", now - 500, 1, 1, 2.0))));

        Resp l = get("/v/api/history?sort=g1");
        check(l.code == 200 && ls(l.j.get("items")).stream().anyMatch(o -> "hist-1".equals(mp(o).get("id"))), "一覧にヒストリーのある馬が出る");
        check(ls(get("/v/api/history?q=" + java.net.URLEncoder.encode("ヒスト", "UTF-8")).j.get("items")).size() >= 1, "名前で検索");
        check(ls(get("/v/api/history?q=" + java.net.URLEncoder.encode("存在しない名前", "UTF-8")).j.get("items")).isEmpty(), "ない名前は空");
        for (String sort : new String[]{"wins", "earn", "new", "g1", "zzz"}) check(get("/v/api/history?sort=" + sort).code == 200, "並べ方 " + sort);

        Resp d = get("/v/api/history/hist-1");
        check(d.code == 200 && "ヒスト一号".equals(d.j.get("name")), "馬ごとのヒストリー: " + d.code);
        check(!Json.str(d.j, "intro", "").isEmpty() && !Json.str(d.j, "intro", "").contains("{") && !Json.str(d.j, "catch", "").isEmpty(), "紹介文とひとこと");
        check(ls(d.j.get("races")).size() == 4 && ls(d.j.get("timeline")).size() >= 4, "1走ごとの記録4・年表");
        check(!d.raw.contains("吉田") && !d.raw.contains("jockey"), "騎手の名前はAPIに出ない");
        check(Json.str(mp(ls(d.j.get("races")).get(0)), "race", "").equals("新馬戦") && Json.i(mp(ls(d.j.get("races")).get(0)), "debut", 0) == 1, "古い順・最初はデビュー");
        check(!Json.str(mp(ls(d.j.get("races")).get(3)), "remark", "").isEmpty(), "ひとこと");
        check(ls(d.j.get("timeline")).stream().anyMatch(o -> "g1".equals(mp(o).get("kind"))), "G1制覇が年表に出る");
        check(d.j.get("story") instanceof List && !ls(d.j.get("story")).isEmpty() && "birth".equals(mp(ls(d.j.get("story")).get(0)).get("kind")), "物語の章が付く(誕生から始まる)");
        check(ls(d.j.get("story")).stream().anyMatch(o -> "g1".equals(mp(o).get("kind"))), "G1の章が物語に出る");
        check(!d.raw.contains("吉田") && !d.raw.contains("騎手"), "物語にも騎手の名前は出ない");
        check(!d.raw.contains("\"stats\"") && !d.raw.contains("potential"), "能力の数値は出さない");
        Resp c = get("/v/api/history/com-77");
        check(c.code == 200 && "ヒスト一号".equals(c.j.get("name")) && ls(c.j.get("races")).size() == 1 && !Json.str(c.j, "intro", "").isEmpty(), "COM馬も結果だけで作れる");
        check(get("/v/api/history/nobody").code == 404, "ない馬は404");
        // 公開ページ
        Resp pg = get("/history/");
        check(pg.code == 200 && pg.raw.contains("競馬ヒストリー") && get("/history/history.js").code == 200 && get("/history/history.css").code == 200, "公開ページ");
        web.stop();
    }
}
