package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.Grade;

import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;

/** スポーツ紙「ターフスポーツ」とライバルのWeb(公開API・管理API・画面・入口)。 */
public class PaperWebTests {
    static int pass, fail;
    static final String ROOT = System.getProperty("keiba.src", Files.exists(Path.of("src/main")) ? "." : "/home/claude/keiba-mod");
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static HttpClient http = HttpClient.newHttpClient();
    static String base, TOKEN = "tok-paper";

    static HttpResponse<String> get(String path, boolean auth) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("X-Requested-With", "keiba");
        if (auth) b.header("Authorization", "Bearer " + TOKEN);
        return http.send(b.GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-paperweb"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        WebAdmin web = new WebAdmin(data, new Scheduler(data, eco), eco, TOKEN, 0);
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();

        // 空のとき
        HttpResponse<String> r = get("/v/api/paper", false);
        check(r.statusCode() == 200 && Json.list(Json.parseObject(r.body()), "items").isEmpty(), "記事が無くても200で空");
        check(get("/v/api/paper/999", false).statusCode() == 404, "無い記事は404");
        check(get("/v/api/paper/abc", false).statusCode() == 404, "数字でないIDは404");

        // データを入れる
        Map<String, Horse> hs = new HashMap<>(); Map<String, Integer> pw = new HashMap<>();
        for (String[] x : new String[][]{{"A", "アルファ", "u1", "甲"}, {"B", "ベータ", "u2", "乙"}}) { hs.put(x[0], RivalPaperTests.horse(x[0], x[1], x[2], x[3])); pw.put(x[0], 600); }
        long now = System.currentTimeMillis();
        for (int i = 0; i < 3; i++) {
            RaceFactory.Prepared q = RivalPaperTests.race("春の杯" + i, Grade.G3, RivalPaperTests.ids("X1", "A", "B", "X2", "X3", "X4", "X5", "X6"), pw, hs);
            data.records.onSettled(q, hs, new Settlement.Report(), null, now + i, false);
        }
        r = get("/v/api/paper?limit=50", false);
        Map<String, Object> j = Json.parseObject(r.body());
        List<Object> items = Json.list(j, "items");
        check(items.size() >= 4, "記事が公開APIで読める(" + items.size() + "件)");
        Map<String, Object> first = (Map<String, Object>) items.get(0);
        long id = Json.l(first, "id", 0);
        r = get("/v/api/paper/" + id, false);
        check(r.statusCode() == 200 && Json.str(Json.parseObject(r.body()), "headline", "").equals(Json.str(first, "headline", "x")), "記事1件を読める");
        check(Json.list(Json.parseObject(get("/v/api/paper?kind=rival", false).body()), "items").size() >= 1, "種類で絞れる(ライバル)");
        check(Json.list(Json.parseObject(get("/v/api/paper?kind=nothing", false).body()), "items").size() == items.size(), "知らない種類は無視して全件");
        check(Json.list(Json.parseObject(get("/v/api/paper?horse=A", false).body()), "items").size() >= 1 && Json.list(Json.parseObject(get("/v/api/paper?horse=ZZ", false).body()), "items").isEmpty(), "馬で絞れる");
        check(Json.list(Json.parseObject(get("/v/api/paper?limit=2", false).body()), "items").size() == 2, "件数を指定できる");
        long oldest = Json.l((Map<String, Object>) items.get(items.size() - 1), "id", 0);
        check(Json.list(Json.parseObject(get("/v/api/paper?before=" + oldest, false).body()), "items").isEmpty(), "before で古い側を読む");
        check(!r.body().contains("\"stats\"") && !r.body().contains("speed"), "能力値は含まれない");

        // ライバル
        r = get("/v/api/rivals", false);
        List<Object> rv = Json.list(Json.parseObject(r.body()), "items");
        check(r.statusCode() == 200 && rv.size() == 1 && !Json.str((Map<String, Object>) rv.get(0), "title", "").isEmpty(), "ライバルの一覧が公開APIで読める");
        r = get("/v/api/rivals?horse=A", false);
        List<Object> ra = Json.list(Json.parseObject(r.body()), "items");
        check(ra.size() == 1 && "ベータ".equals(Json.str((Map<String, Object>) ra.get(0), "otherName", "")), "馬ごとのライバル(相手が分かる)");

        // 管理API
        // 新しい種類の記事とランキング
        Articles.Article pk = new Articles.Article(); pk.kind = "pickup"; pk.tag = "horse"; pk.ms = now; pk.headline = "【注目馬】アルファ"; pk.lead = "リード"; pk.horses.add("A"); pk.horseNames.add("アルファ");
        data.articles.add(pk);
        Map<String, Object> pj = Json.parseObject(get("/v/api/paper?kind=pickup", false).body());
        check(Json.list(pj, "items").size() == 1 && "アルファ".equals(String.valueOf(Json.list(Json.obj0(Json.list(pj, "items").get(0)), "horseNames").get(0))), "kind=pickup で絞れ、horseNames が付く");
        for (String k : new String[]{"sale", "market", "news"}) check(get("/v/api/paper?kind=" + k, false).statusCode() == 200, "kind=" + k + " も受け付ける");
        r = get("/v/api/ranks?type=owner&period=daily", false);
        Map<String, Object> bj = Json.parseObject(r.body());
        check(r.statusCode() == 200 && Json.list(bj, "rows").size() >= 1 && Json.i(bj, "maxOffset", -1) == 0 && Json.list(bj, "days").size() == 1, "ランキング(馬主・デイリー)が公開APIで読める");
        for (String t : new String[]{"farm", "horse", "sire", "foal"})
            check(get("/v/api/ranks?type=" + t + "&period=weekly&offset=0&age=3&sex=filly", false).statusCode() == 200, "ランキング " + t + " (ウィークリー)");
        check(get("/v/api/ranks?type=zzz&period=zzz&offset=99", false).statusCode() == 200, "でたらめな指定でも200(既定にそろえる)");
        check(get("/api/ranks?type=owner", false).statusCode() == 401 && get("/api/ranks?type=owner", true).statusCode() == 200, "管理APIの ranks はトークンが要る");
        check(get("/api/paper", false).statusCode() == 401 && get("/api/rivals", false).statusCode() == 401, "管理APIはトークンが要る");
        check(get("/api/paper", true).statusCode() == 200 && get("/api/rivals?limit=5", true).statusCode() == 200, "管理APIは読める");

        // 画面と入口
        r = get("/paper/", false);
        check(r.statusCode() == 200 && r.body().contains("ターフスポーツ") && r.body().contains("paper.js") && r.body().contains("paper.css"), "/paper/ が開ける");
        check(get("/paper/paper.js", false).statusCode() == 200 && get("/paper/paper.css", false).statusCode() == 200, "画面のJS・CSS");
        String js = Files.readString(Path.of(ROOT, "src/main/resources/web/paper/paper.js"));
        check(js.contains("/v/api/paper") && js.contains("/v/api/rivals") && js.contains("ranks?type="), "画面は公開APIを使う");
        String adm = Files.readString(Path.of(ROOT, "src/main/resources/web/trade-admin.js")), app = Files.readString(Path.of(ROOT, "src/main/resources/web/app.js"));
        check(adm.contains("async function renderPaper") && app.contains("'スポーツ紙・ライバル'") && app.contains("renderPaper"), "管理ページにタブがある");
        String my = Files.readString(Path.of(ROOT, "src/main/resources/web/my/my.js"));
        check(my.contains("vPaper") && my.contains("/paper/") && my.contains("ライバル"), "マイページに入口とライバル欄がある");
        String dl = Files.readString(Path.of(ROOT, "src/main/resources/web/app/docs-link.js"));
        check(dl.contains("/paper/") && dl.contains("ターフスポーツ"), "視聴者ページのリンクがある");
        check(Files.readString(Path.of(ROOT, "client/src/docs-link.js")).equals(dl), "client/src の docs-link.js も同じ");
        web.stop();
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
