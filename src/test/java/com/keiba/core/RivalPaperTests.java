package com.keiba.core;

import com.keiba.core.Enums.*;

import java.nio.file.Files;
import java.util.*;

/** ライバルシステム(成立の判定・関係異名)とスポーツ紙風の記事(テンプレート500種類以上)。 */
public class RivalPaperTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static int seqNo = 0;

    /** 8頭立てのレースを作る。ids の順が着順(先頭が1着)。stats は馬ごとの能力の合計。 */
    public static RaceFactory.Prepared race(String name, Grade g, List<String> ids, Map<String, Integer> power, Map<String, Horse> horses) {
        RaceFactory.Prepared p = new RaceFactory.Prepared();
        RaceDef def = new RaceDef(); def.id = "r" + (++seqNo); def.name = name; def.grade = g; def.surface = Surface.TURF; def.distance = 2000;
        p.def = def;
        p.inst = new RaceInstance(); p.inst.id = "inst" + seqNo; p.inst.seed = 1000 + seqNo; p.inst.ground = Ground.GOOD; p.inst.weather = Weather.SUNNY;
        int n = ids.size();
        p.field = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Entrant e = new Entrant();
            e.id = ids.get(i); e.name = horses.containsKey(e.id) ? horses.get(e.id).name : "COM" + i; e.number = i + 1; e.gate = i + 1;
            int pw = power.getOrDefault(e.id, 500);
            e.stats = new Stats(pw, pw, pw, pw, pw);
            e.style = Style.SENKO; e.jockeyName = "騎手" + i; e.ownerName = horses.containsKey(e.id) ? horses.get(e.id).ownerName : "";
            p.field.add(e);
        }
        RaceResult r = new RaceResult();
        r.n = n; r.distance = def.distance; r.order = new int[n]; r.rank = new int[n]; r.margin = new double[n]; r.last3f = new double[n]; r.finishTime = new double[n];
        for (int k = 0; k < n; k++) { r.order[k] = k; r.rank[k] = k + 1; r.margin[k] = k * 0.12; r.last3f[k] = 34.0 + k * 0.1; r.finishTime[k] = 120 + k * 0.12; }
        r.pace = 0.1;
        p.result = r;
        p.inst.finishTimes = r.finishTime.clone();
        return p;
    }

    public static Horse horse(String id, String name, String ownerUuid, String ownerName) {
        Horse h = new Horse(); h.id = id; h.name = name; h.ownerUuid = ownerUuid; h.ownerName = ownerName;
        return h;
    }

    public static List<String> ids(String... s) { return new ArrayList<>(Arrays.asList(s)); }

    public static void main(String[] args) throws Exception {
        // ---- 数: テンプレート500種類以上 / 関係異名500種類以上
        int tc = ArticleTemplates.count();
        check(tc >= 500, "記事テンプレートが500種類以上: " + tc);
        check(Articles.unresolved().isEmpty(), "未解決の差し込みがない: " + Articles.unresolved());
        Set<String> all = new HashSet<>();
        for (String[] pool : ArticleTemplates.all()) for (String t : pool) all.add(t);
        check(all.size() == tc, "テンプレートに重複がない(" + all.size() + "/" + tc + ")");
        Set<String> titles = Rivals.allTitles();
        check(titles.size() >= 500, "関係異名が500種類以上: " + titles.size());
        check(!titles.contains("") && titles.stream().noneMatch(t -> t.length() < 4 || t.length() > 30), "関係異名の長さが妥当");
        Rng r0 = new Rng(7);
        Set<String> seen = new HashSet<>();
        boolean inAll = true;
        for (int i = 0; i < 4000; i++) {
            Rivals.Ctx c = new Rivals.Ctx();
            c.grade = Grade.values()[r0.nextInt(Grade.values().length)]; c.surface = r0.chance(0.5) ? Surface.TURF : Surface.DIRT;
            c.dist = Enums.DistanceType.values()[r0.nextInt(4)]; c.weather = Weather.values()[r0.nextInt(4)];
            c.sameOwner = r0.chance(0.2); c.bothCpu = r0.chance(0.2); c.aw = r0.nextInt(5); c.bw = r0.nextInt(5); c.top3 = r0.nextInt(4); c.photo = r0.nextInt(2); c.meets = 2 + r0.nextInt(8);
            Rivals.Title t = Rivals.makeTitle(c, new Rng(i * 17L + 1));
            seen.add(t.text);
            if (!titles.contains(t.text)) inAll = false;
        }
        check(inAll, "生成した関係異名はすべて一覧の中にある");
        check(seen.size() >= 300, "生成した関係異名が多様(4000回で " + seen.size() + " 通り)");

        // ---- ライバル判定
        Path0 d = new Path0();
        Store store = new JsonFileStore(d.dir);
        GameData data = new GameData(store);
        data.load();
        Rivals rv = data.rivals;
        Map<String, Horse> hs = new HashMap<>();
        for (String[] a : new String[][]{{"A", "アルファ", "u1", "甲"}, {"B", "ベータ", "u2", "乙"}, {"C", "ガンマ", "cpu:1", "丙牧場"}, {"D", "デルタ", "cpu:2", "丁牧場"}, {"E", "イプシロン", "u1", "甲"}, {"Z", "ゼータ", "u9", "壬"}})
            hs.put(a[0], horse(a[0], a[1], a[2], a[3]));
        Map<String, Integer> pw = new HashMap<>();
        pw.put("A", 600); pw.put("B", 610); pw.put("C", 605); pw.put("D", 598); pw.put("E", 400); pw.put("Z", 590);
        long now = 5_000_000L;
        List<Rivals.Event> ev;
        // 1回目: AとBが2・3着(実力が近く、着順も隣)。まだ成立しない
        ev = rv.onRace(race("第1戦", Grade.G3, ids("X1", "A", "B", "X2", "X3", "X4", "X5", "X6"), pw, hs), hs, now);
        check(ev.isEmpty() && !rv.areRivals("A", "B"), "1回では成立しない");
        check(rv.between("A", "B") != null && Json.i(rv.between("A", "B"), "meets", 0) == 1, "対戦は数えている");
        // 2回目
        ev = rv.onRace(race("第2戦", Grade.G3, ids("X1", "B", "A", "X2", "X3", "X4", "X5", "X6"), pw, hs), hs, now + 1000);
        check(!rv.areRivals("A", "B") || ev.size() == 1, "2回目: 成立は上位同士の早い成立だけ");
        // 上位同士(3着以内)の接戦が2回 → 早い成立
        check(rv.areRivals("A", "B"), "2頭とも3着以内の接戦が2回で成立");
        check(ev.size() == 1 && ev.get(0).isNew(), "成立の出来事(NEW)が1件");
        Map<String, Object> ab = rv.between("A", "B");
        String title = Json.str(ab, "title", "");
        check(!title.isEmpty() && title.length() <= 30, "関係異名が付く: " + title);
        check(Json.i(ab, "aw", 0) == 1 && Json.i(ab, "bw", 0) == 1, "対戦成績は1勝1敗");
        // 保存と再読み込み
        Rivals rv2 = new Rivals(store);
        check(rv2.areRivals("A", "B") && title.equals(Json.str(rv2.between("A", "B"), "title", "")), "保存されて、読み込み直しても同じ");
        check(rv2.ofHorse("A", 10).size() == 1 && rv2.ofHorse("B", 10).size() == 1 && rv2.ofHorse("Z", 10).isEmpty(), "馬ごとのライバル一覧");
        // 3回目 → 再戦
        ev = rv.onRace(race("第3戦", Grade.G2, ids("A", "B", "X2", "X3", "X4", "X5", "X6", "X7"), pw, hs), hs, now + 2000);
        check(ev.size() == 1 && !ev.get(0).isNew() && ev.get(0).winnerId.equals("A"), "成立後は再戦(REMATCH)で、先着の馬が分かる");
        check(Json.i(rv.between("A", "B"), "meets", 0) == 3, "対戦数が増える");

        // 実力が離れた馬(E=400)とは成立しない
        for (int i = 0; i < 4; i++) rv.onRace(race("遠" + i, Grade.G3, ids("A", "E", "X2", "X3", "X4", "X5", "X6", "X7"), pw, hs), hs, now + 10_000 + i);
        check(!rv.areRivals("A", "E") && rv.between("A", "E") == null, "実力が離れた2頭は数えない");
        // 着順が離れる(3着差)
        for (int i = 0; i < 4; i++) rv.onRace(race("離" + i, Grade.G3, ids("A", "X2", "X3", "X4", "Z", "X5", "X6", "X7"), pw, hs), hs, now + 20_000 + i);
        check(!rv.areRivals("A", "Z") && rv.between("A", "Z") == null, "着順が離れた2頭は数えない");
        // COM馬(記録なし)とは成立しない
        for (int i = 0; i < 4; i++) rv.onRace(race("COM" + i, Grade.G3, ids("X1", "A", "X9", "X2", "X3", "X4", "X5", "X6"), pw, hs), hs, now + 30_000 + i);
        check(rv.ofHorse("A", 20).stream().allMatch(o -> !Json.str(Json.obj0(o), "otherId", "").startsWith("X")), "記録のないCOM馬はライバルにならない");
        // 最下位争いは数えない
        Map<String, Horse> hs2 = new HashMap<>(hs);
        for (int i = 0; i < 4; i++) rv.onRace(race("底" + i, Grade.G3, ids("X1", "X2", "X3", "X4", "X5", "X6", "Z", "B"), pw, hs2), hs2, now + 40_000 + i);
        check(!rv.areRivals("Z", "B"), "最下位争い同士はライバルにならない");

        // CPU馬主の馬同士(C と D)
        for (int i = 0; i < 3; i++) ev = rv.onRace(race("CPU" + i, Grade.OPEN, ids("X1", "X2", "C", "D", "X3", "X4", "X5", "X6"), pw, hs), hs, now + 50_000 + i);
        Map<String, Object> cd = rv.between("C", "D");
        check(cd != null && Json.b(cd, "est", false) && Json.b(cd, "aCpu", false) && Json.b(cd, "bCpu", false), "CPU馬主同士の馬もライバルになる");
        // CPU馬主の馬とプレイヤーの馬(A と C)
        for (int i = 0; i < 3; i++) ev = rv.onRace(race("混" + i, Grade.OPEN, ids("X1", "A", "C", "X3", "X4", "X5", "X6", "X7"), pw, hs), hs, now + 60_000 + i);
        Map<String, Object> ac = rv.between("A", "C");
        check(ac != null && Json.b(ac, "est", false) && Json.b(ac, "aCpu", false) != Json.b(ac, "bCpu", false), "CPU馬主の馬とプレイヤーの馬もライバルになる");
        // 同じ馬主(A と E は実力差があるので B と別の馬で)
        hs.put("F", horse("F", "ファイ", "u1", "甲")); pw.put("F", 603);
        for (int i = 0; i < 3; i++) rv.onRace(race("同" + i, Grade.G1, ids("X1", "A", "F", "X3", "X4", "X5", "X6", "X7"), pw, hs), hs, now + 70_000 + i);
        check(Json.b(rv.between("A", "F"), "sameOwner", false), "同じ馬主の2頭は sameOwner");
        // 設定: 成立回数を変えられる
        TradeSettings.set("rival.minMeets", 5);
        for (int i = 0; i < 3; i++) rv.onRace(race("設" + i, Grade.COND, ids("X1", "X2", "X3", "D", "B", "X5", "X6", "X7"), pw, hs), hs, now + 80_000 + i);
        check(!rv.areRivals("D", "B"), "成立回数を5にすると、3回では成立しない");
        TradeSettings.set("rival.minMeets", 3);
        // 上限
        TradeSettings.set("rival.keep", 50);
        for (int i = 0; i < 10; i++) { Horse h = horse("Q" + i, "キュー" + i, "u5", "戊"); hs.put(h.id, h); pw.put(h.id, 600); }
        for (int i = 0; i < 20; i++) rv.onRace(race("多" + i, Grade.COND, ids("Q0", "Q1", "Q2", "Q3", "Q4", "Q5", "Q6", "Q7"), pw, hs), hs, now + 90_000 + i);
        check(rv.count(false) <= 60, "記録の組数が上限に収まる: " + rv.count(false));
        TradeSettings.set("rival.keep", 2000);

        // 1頭のライバルは上限まで(既定4)
        Rivals rv5 = new Rivals(new JsonFileStore(Files.createTempDirectory("keiba-rv5")));
        Map<String, Horse> h5 = new HashMap<>(); Map<String, Integer> p5 = new HashMap<>();
        for (int i = 0; i < 7; i++) { Horse h = horse("M" + i, "エム" + i, "u" + i, "o"); h5.put(h.id, h); p5.put(h.id, 600); }
        for (int q = 1; q < 7; q++) for (int i = 0; i < 3; i++) rv5.onRace(race("上限" + q + i, Grade.COND, ids("X1", "M0", "M" + q, "X2", "X3", "X4", "X5", "X6"), p5, h5), h5, now + q * 100 + i);
        check(rv5.ofHorse("M0", 20).size() == TradeSettings.i("rival.maxPerHorse"), "1頭のライバルは上限まで: " + rv5.ofHorse("M0", 20).size());
        check(rv5.count(true) == TradeSettings.i("rival.maxPerHorse"), "上限に達した馬とは新しく成立しない");

        // ---- 記事
        Articles ar = data.articles;
        RaceFactory.Prepared pr = race("天皇賞テスト", Grade.G1, ids("A", "B", "C", "X1", "X2", "X3", "X4", "X5", "X6", "X7"), pw, hs);
        pr.venue = new Venue(); pr.venue.id = "tokyo"; pr.venue.name = "東京";
        pr.inst.finishTimes = new double[]{120.0, 120.1, 120.3, 120.5, 121, 121.2, 121.6, 122, 122.5, 123};
        Newspaper.Paper paper = new Newspaper.Paper();
        paper.raceName = pr.def.name; paper.venueName = "東京"; paper.conditions = "芝2000m・良・晴"; paper.pace = 0.8; paper.nigeCount = 3; paper.headline = "混戦";
        String[] marks = {"◎", "○", "▲", "△", "△", "", "☆", "", "", ""};
        for (int i = 0; i < 10; i++) {
            Newspaper.Entry e = new Newspaper.Entry();
            e.number = i + 1; e.gate = i + 1; e.name = pr.field.get(i).name; e.jockey = "騎手" + i; e.mark = marks[i]; e.comment = "好位から運べる。この距離は得意";
            e.winProb = 0.3 - i * 0.025; e.placeProb = 0.5 - i * 0.04; e.popularity = i + 1; e.styleLabel = "先行";
            paper.entries.add(e);
        }
        pr.paper = paper;
        Articles.Article pre = ar.preview(pr, hs, rv, now);
        check(pre != null && pre.kind.equals("preview") && !pre.headline.isEmpty() && !pre.lead.isEmpty() && pre.body.size() >= 4, "出走前の記事: " + (pre == null ? "null" : pre.headline));
        check(pre != null && !pre.plainText().contains("{") && !pre.plainText().contains("}"), "出走前の記事に未解決の差し込みがない");
        check(pre != null && pre.plainText().contains("天皇賞テスト"), "レース名が入る");
        check(pre != null && !pre.plainText().matches("(?s).*(スピード|スタミナ|パワー)[0-9].*"), "能力の数値は書かない");
        Articles.Article res = ar.result(pr, hs, false, 3, rv.onRace(pr, hs, now + 100_000), now);
        check(res != null && res.kind.equals("result") && res.body.size() >= 4 && res.body.get(res.body.size() - 1).startsWith("【着順】"), "結果の記事: " + (res == null ? "null" : res.headline));
        check(res != null && !res.plainText().contains("{"), "結果の記事に未解決の差し込みがない");
        check(res != null && res.plainText().contains("A".equals("A") ? "アルファ" : ""), "勝ち馬の名前が入る");
        check(ar.result(pr, hs, true, 0, null, now) != null, "自動処理レースでもG1は書く(既定はG3以上)");
        RaceFactory.Prepared minor = race("条件戦", Grade.COND, ids("A", "B", "C", "X1", "X2", "X3", "X4", "X5"), pw, hs);
        check(ar.result(minor, hs, true, 0, null, now) == null, "自動処理の条件戦は書かない");
        check(ar.result(minor, hs, false, 0, null, now) != null, "通常のレースは条件戦でも書く");

        // 多様性: 見出しの種類
        Set<String> heads = new HashSet<>(), leads = new HashSet<>(), tags = new HashSet<>();
        boolean clean = true, noJockey = true;
        for (int i = 0; i < 600; i++) {
            RaceFactory.Prepared q = race("乱数杯" + i, Grade.values()[i % Grade.values().length], ids("A", "B", "C", "X1", "X2", "X3", "X4", "X5", "X6", "X7"), pw, hs);
            q.inst.seed = 77_000L + i * 31L;
            q.venue = pr.venue; q.paper = paper;
            q.result.margin[1] = (i % 5 == 0) ? 0.01 : (i % 5 == 1) ? 1.6 : 0.3;
            q.inst.finishTimes = pr.inst.finishTimes;
            Articles.Article a = ar.result(q, hs, false, i % 4, null, now);
            Articles.Article b = ar.preview(q, hs, rv, now);
            for (Articles.Article x : new Articles.Article[]{a, b}) {
                if (x == null) continue;
                heads.add(x.headline); leads.add(x.lead); tags.add(x.kind + ":" + x.tag);
                if (x.plainText().matches("(?s).*(騎手|鞍上|手綱|騎乗|を背に).*")) noJockey = false;
                if (x.plainText().contains("{") || x.plainText().contains("}") || x.headline.isEmpty() || x.lead.isEmpty()) clean = false;
            }
        }
        check(clean, "600レース分の記事に、空の見出し・未解決の差し込みがない");
        check(noJockey, "記事に騎手の名前・騎手のコメントを書かない(騎手は設定されていない)");
        check(heads.size() >= 80, "見出しが多様(" + heads.size() + "通り)");
        check(leads.size() >= 40, "リードが多様(" + leads.size() + "通り)");
        check(tags.size() >= 6, "記事の種類(状況)が複数: " + tags);

        // ライバルの記事
        Rivals.Event first = null;
        Rivals rv3 = new Rivals(new JsonFileStore(Files.createTempDirectory("keiba-rv3")));
        List<Rivals.Event> all3 = new ArrayList<>();
        for (int i = 0; i < 3; i++) all3.addAll(rv3.onRace(race("決戦" + i, Grade.G2, ids("X1", "A", "B", "X3", "X4", "X5", "X6", "X7"), pw, hs), hs, now + i));
        for (Rivals.Event e : all3) if (e.isNew()) first = e;
        Articles.Article ra = ar.rival(first, "決戦2", "東京", "instX", now);
        check(first != null && ra != null && ra.kind.equals("rival") && ra.tag.equals("new") && ra.body.size() >= 3 && !ra.plainText().contains("{"), "ライバル成立の記事: " + (ra == null ? "null" : ra.headline));
        check(ra != null && ra.plainText().contains(Json.str(first.rival, "title", "")), "記事に関係異名が入る");
        Rivals.Event rem = rv3.onRace(race("再戦", Grade.G1, ids("A", "B", "X3", "X4", "X5", "X6", "X7", "X8"), pw, hs), hs, now + 9).get(0);
        Articles.Article rb = ar.rival(rem, "再戦", "東京", "instY", now);
        check(rb != null && rb.tag.equals("rematch") && !rb.plainText().contains("{") && !rb.lead.isEmpty(), "再戦の記事: " + (rb == null ? "null" : rb.headline));

        // 保存・並び・上限
        long before = ar.count();
        long id1 = ar.add(pre);
        check(ar.count() == before + 1 && ar.get(id1) != null && Json.str(ar.get(id1), "headline", "").equals(pre.headline), "記事を保存して取り出せる");
        List<Object> latest = ar.list(5, "", "", 0);
        check(!latest.isEmpty() && Json.l(Json.obj0(latest.get(0)), "id", 0) == id1, "新しい順");
        check(ar.list(50, "result", "", 0).stream().allMatch(o -> "result".equals(Json.str(Json.obj0(o), "kind", ""))), "種類で絞れる");
        check(!ar.list(20, "", "A", 0).isEmpty() && ar.list(20, "", "ZZZ", 0).isEmpty(), "馬で絞れる");
        TradeSettings.set("paper.keep", 20);
        for (int i = 0; i < 30; i++) ar.add(pre);
        check(ar.count() == 20, "記事は上限の件数だけ残す: " + ar.count());
        Articles ar2 = new Articles(store);
        check(ar2.count() == 20 && ar2.lastId() == ar.lastId(), "読み込み直しても同じ(" + ar2.count() + ")");
        TradeSettings.set("paper.keep", 400);

        // ---- Records に組み込まれている: レース確定でライバル・ニュース・記事が出る
        Store st4 = new JsonFileStore(Files.createTempDirectory("keiba-rv4"));
        GameData d4 = new GameData(st4); d4.load();
        Map<String, Horse> h4 = new HashMap<>(hs);
        int newsBefore = d4.news.list(500).size();
        for (int i = 0; i < 3; i++) {
            RaceFactory.Prepared q = race("統合" + i, Grade.G3, ids("X1", "A", "B", "X2", "X3", "X4", "X5", "X6"), pw, h4);
            d4.records.onSettled(q, h4, new Settlement.Report(), null, now + i * 1000L, false);
        }
        check(d4.rivals.areRivals("A", "B"), "Records.onSettled からライバルが成立する");
        boolean newsRival = false;
        for (Object o : d4.news.list(500)) if ("rival".equals(Json.str(Json.obj0(o), "kind", ""))) newsRival = true;
        check(newsRival, "ライバル成立のニュースが出る");
        check(d4.articles.count() >= 4 && !d4.articles.list(50, "rival", "", 0).isEmpty() && !d4.articles.list(50, "result", "", 0).isEmpty(), "結果の記事とライバルの記事が保存される(" + d4.articles.count() + "件)");

        System.out.println("passed " + pass + ", failed " + fail);
        if (fail > 0) System.exit(1);
    }

    static final class Path0 { final java.nio.file.Path dir; Path0() throws Exception { dir = Files.createTempDirectory("keiba-rival"); } }
}
