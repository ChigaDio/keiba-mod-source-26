package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.BetType;

import java.net.URI;
import java.net.http.*;
import java.nio.file.Files;
import java.util.*;

/** 視聴者バッジ: 116種の定義・数え方(連勝/連敗/万馬券/収支)・観戦/ログイン・プロフィールの公開と安全・共有カード(SVG)・HTTP経路。 */
public class BadgesTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static HttpClient http = HttpClient.newHttpClient();
    static String base;
    static class Resp { int code; Map<String, Object> j; String raw; String ct; }
    static Resp call(String method, String path, Object body, String tok) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("Content-Type", "application/json");
        if (method.equals("POST")) b.header("X-Requested-With", "keiba");
        if (tok != null) b.header("X-Session", tok);
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(Json.write(body)));
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        Resp o = new Resp(); o.code = r.statusCode(); o.raw = r.body(); o.ct = r.headers().firstValue("Content-Type").orElse("");
        try { o.j = Json.parseObject(r.body()); } catch (RuntimeException e) { o.j = new LinkedHashMap<>(); }
        return o;
    }
    @SuppressWarnings("unchecked") static List<Object> ls(Object o) { return (List<Object>) o; }
    @SuppressWarnings("unchecked") static Map<String, Object> mp(Object o) { return (Map<String, Object>) o; }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("BadgesTests: pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static final long T0 = 1_800_000_000_000L;
    static int seq;
    static Betting.Ticket tk(String who, BetType type, long amount, long payout, long ms) {
        Betting.Ticket t = new Betting.Ticket();
        t.id = "t" + (++seq); t.playerId = who; t.playerName = who; t.raceInstanceId = "r" + seq; t.type = type; t.picks = new int[]{1}; t.amount = amount; t.payout = payout; t.settled = true; t.createdMs = ms;
        return t;
    }
    static boolean has(Map<String, Object> mine, String id) {
        for (Object o : ls(mine.get("items"))) if (id.equals(mp(o).get("id"))) return mp(o).containsKey("at");
        return false;
    }

    static void run() throws Exception {
        TradeSettings.reset();
        // ---------- 定義
        check(Badges.DEFS.size() >= 100, "バッジは100種類以上: " + Badges.DEFS.size());
        Set<String> ids = new HashSet<>(), names = new HashSet<>();
        boolean allText = true; boolean tiers = true;
        for (Badges.Def d : Badges.DEFS) {
            ids.add(d.id); names.add(d.name);
            if (d.name.isBlank() || d.desc.isBlank() || d.icon.isBlank() || !Badges.GROUPS.contains(d.group)) allText = false;
            if (d.tier < 1 || d.tier > 5) tiers = false;
        }
        check(ids.size() == Badges.DEFS.size(), "IDは重複しない");
        check(names.size() == Badges.DEFS.size(), "名前も重複しない");
        check(allText && tiers, "名前・説明・アイコン・グループ・ランク(1〜5)がそろう");
        check(Badges.def("hits_1") != null && "初的中".equals(Badges.def("hits_1").name), "初的中");
        check(Badges.def("manba_1") != null && Badges.def("manba_1").name.contains("万馬券"), "万馬券");
        check(Badges.def("lsBest_100") != null && Badges.def("lsBest_100").name.contains("100連敗"), "100連敗(!)");
        check(Badges.def("wsBest_100") != null && Badges.def("wsBest_100").name.equals("全レース観戦"), "全レース観戦");

        Store store = new JsonFileStore(Files.createTempDirectory("keiba-badge"));
        GameData data = new GameData(store); data.load();
        Badges b = data.badges;
        long unit = TradeSettings.l("viewer.startG");
        String u = Viewers.uuidFor("Taro_Keiba");

        // ---------- 馬券・的中・連勝/連敗(1レース = 1回で数える)
        b.onBet(tk(u, BetType.WIN, 100, 0, T0), false, T0);
        b.onBet(tk(u, BetType.TRIO, 100, 0, T0), true, T0);
        Map<String, Object> m = b.mine(u, T0);
        check(has(m, "bets_1"), "はじめの一枚");
        check(Json.l(mp(m.get("stats")), "bets", 0) == 2, "馬券2枚");
        b.onSettled(List.of(tk(u, BetType.WIN, 100, 150, T0), tk(u, BetType.PLACE, 100, 0, T0 + 1)), false, T0 + 10);   // 1レースに2枚(片方当たり) → 当たりレース
        m = b.mine(u, T0 + 10);
        check(has(m, "hits_1"), "初的中");
        check(has(m, "th_WIN") && !has(m, "th_PLACE"), "当てた券種だけ「的中」");
        check(Json.l(mp(m.get("stats")), "hsBest", 0) == 1, "連続的中は1レース");
        b.onSettled(List.of(tk(u, BetType.WIN, 100, 300, T0)), true, T0 + 20);
        b.onSettled(List.of(tk(u, BetType.WIN, 100, 200, T0)), false, T0 + 30);
        m = b.mine(u, T0 + 30);
        check(has(m, "hsBest_3"), "三連続的中(レース単位)");
        check(has(m, "g1Hits_1"), "G1初的中");
        check(has(m, "smallHits_10") == false, "低配当バッジはまだ");
        // 万馬券は100倍以上
        b.onSettled(List.of(tk(u, BetType.TRIFECTA, 100, 9_999, T0)), false, T0 + 40);
        check(!has(b.mine(u, T0 + 40), "manba_1"), "99倍は万馬券ではない");
        b.onSettled(List.of(tk(u, BetType.TRIFECTA, 100, 10_000, T0)), false, T0 + 50);
        m = b.mine(u, T0 + 50);
        check(has(m, "manba_1") && has(m, "th_TRIFECTA") && has(m, "ratioMax_50"), "万馬券(100倍)");
        check(!has(m, "ratioMax_300"), "300倍はまだ");

        // ---------- 100連敗
        for (int i = 0; i < 99; i++) b.onSettled(List.of(tk(u, BetType.WIN, 100, 0, T0)), false, T0 + 100 + i);
        m = b.mine(u, T0 + 300);
        check(has(m, "lsBest_50") && !has(m, "lsBest_100"), "99連敗ではまだ");
        check(Json.l(mp(m.get("stats")), "hsBest", 0) == 5, "連続的中の最高は5(途切れても記録は残る)");
        b.onSettled(List.of(tk(u, BetType.WIN, 100, 0, T0)), false, T0 + 400);
        check(has(b.mine(u, T0 + 400), "lsBest_100"), "100連敗(!)");
        boolean noted = false;
        for (Object o : Notices.list(store, u, 400)) if (String.valueOf(mp(o).get("text")).contains("100連敗")) noted = true;
        check(noted, "獲得はお知らせに届く");
        // 同じバッジは二重に付かず、再計算でも時刻は変わらない
        long at = ((Number) mp(find(b.mine(u, T0 + 400), "lsBest_100")).get("at")).longValue();
        b.onSettled(List.of(tk(u, BetType.WIN, 100, 0, T0)), false, T0 + 999);
        check(((Number) mp(find(b.mine(u, T0 + 999), "lsBest_100")).get("at")).longValue() == at, "獲得時刻は最初のまま");

        // ---------- お金のしきい値は初期残金に比例(設定を変えるとついてくる)
        long big = unit * 10;
        b.onSettled(List.of(tk(u, BetType.WIN, big, big * 2, T0)), false, T0 + 1000);
        check(has(b.mine(u, T0 + 1000), "payMax_10"), "初期残金の10倍の払戻");
        check(has(b.mine(u, T0 + 1000), "net_10") && !has(b.mine(u, T0 + 1000), "netLoss_10"), "プラス収支(マイナスのバッジは付かない)");

        // ---------- 視聴者以外は数えない
        b.onBet(tk("player-uuid", BetType.WIN, 100, 0, T0), false, T0);
        b.onSettled(List.of(tk("player-uuid", BetType.WIN, 100, 500, T0)), false, T0);
        check(store.getMap(Badges.NS, "player-uuid") != null, "オーナー(プレイヤー)のIDにも記録する");
        b.onBet(tk("cpu:abc", BetType.WIN, 100, 0, T0), false, T0);
        check(store.getMap(Badges.NS, "cpu:abc") == null, "CPU馬主のIDには記録しない");

        // ---------- 観戦
        String w = Viewers.uuidFor("watcher");
        b.onWatch(w, "inst1", true, T0);
        b.onWatch(w, "inst1", true, T0 + 1000);   // 同じレースの再読み込みは数えない
        check(Json.l(mp(b.mine(w, T0 + 2000).get("stats")), "watch", 0) == 1, "同じレースは1回");
        long gap = TradeSettings.l("viewer.watchGapMin") * 60_000L;
        for (int i = 2; i <= 5; i++) b.onWatch(w, "inst" + i, true, T0 + i * (gap / 2));
        check(has(b.mine(w, T0 + 3_000_000), "wsBest_5"), "間を空けず5レース=続けて観戦");
        b.onWatch(w, "inst6", true, T0 + 6 * (gap / 2) + gap * 3);   // 間が空く → 連続はやり直し
        Map<String, Object> wm = b.mine(w, T0 + 4_000_000);
        check(Json.l(mp(wm.get("stats")), "watch", 0) == 6 && !has(wm, "wsBest_10"), "間が空くと連続は途切れる");
        for (int i = 0; i < 60; i++) b.onWatch(w, "old" + i, false, T0);   // 終わったレースの再生はライブ連続には効かない
        check(!has(b.mine(w, T0 + 5_000_000), "wsBest_10") && has(b.mine(w, T0 + 5_000_000), "watch_50"), "録画の再生は観戦数だけ増える");

        // ---------- ログイン(日本時間の日付)
        String lg = Viewers.uuidFor("loginer");
        long jst0 = java.time.ZonedDateTime.of(2027, 1, 5, 2, 0, 0, 0, java.time.ZoneId.of("Asia/Tokyo")).toInstant().toEpochMilli();   // 深夜2時
        b.onLogin(lg, jst0, unit);
        b.onLogin(lg, jst0 + 3600_000L, unit);        // 同じ日は増えない
        b.onLogin(lg, jst0 + 86400_000L + 4 * 3600_000L, unit);     // 翌日(早朝6時)
        b.onLogin(lg, jst0 + 2 * 86400_000L, unit);
        Map<String, Object> lm = b.mine(lg, jst0 + 3 * 86400_000L);
        check(Json.l(mp(lm.get("stats")), "loginDays", 0) == 3, "合計3日");
        check(has(lm, "loginBest_3") && has(lm, "night_1") && has(lm, "early_1"), "三日連続・深夜・早朝");
        b.onLogin(lg, jst0 + 5 * 86400_000L, unit);   // 1日あいた
        check(!has(b.mine(lg, jst0 + 6 * 86400_000L), "loginBest_7"), "あいたら連続は戻る");
        b.onBalance(lg, unit * 100, jst0 + 5 * 86400_000L);
        check(has(b.mine(lg, jst0 + 6 * 86400_000L), "balMax_100") && !has(b.mine(lg, jst0), "balMax_1000"), "残金のバッジ");

        // ---------- 営業時間を使っているとき: 開店の直後=早起き、閉店のまぎわ=夜更かし(時刻の指定ではなく、営業時間の中での位置)
        {
            java.time.ZoneId jz = java.time.ZoneId.of("Asia/Tokyo");
            java.util.function.BiFunction<Integer, Integer, Long> opsAt = (hh, mm) -> java.time.ZonedDateTime.of(2027, 1, 10, hh, mm, 0, 0, jz).toInstant().toEpochMilli();
            Ops.epoch = jst0 - 30L * 86_400_000L;
            String e1 = Viewers.uuidFor("opsEarly"), n1 = Viewers.uuidFor("opsNight"), m1 = Viewers.uuidFor("opsMid");
            b.onLogin(e1, opsAt.apply(19, 10), unit);
            b.onLogin(n1, opsAt.apply(25 - 24, 30) + 86_400_000L, unit);   // 翌日の1:30(閉店の30分前)
            b.onLogin(m1, opsAt.apply(22, 0), unit);
            check(has(b.mine(e1, opsAt.apply(20, 0)), "early_1") && !has(b.mine(e1, opsAt.apply(20, 0)), "night_1"), "営業時間: 開店の直後のログインは早起き");
            check(has(b.mine(n1, opsAt.apply(20, 0) + 86_400_000L), "night_1"), "営業時間: 閉店のまぎわのログインは夜更かし");
            check(!has(b.mine(m1, opsAt.apply(23, 0)), "early_1") && !has(b.mine(m1, opsAt.apply(23, 0)), "night_1"), "営業時間: まんなかは、どちらでもない");
            Ops.reset();
        }

        // ---------- 応援・株・一口・実況
        String c = Viewers.uuidFor("fan");
        for (int i = 0; i < 25; i++) b.onCheer(c, "horse-" + i, T0 + i);
        b.onCast(c, T0); b.onVote(c, T0); b.onClubBuy(c, 5, T0); b.onClubEarn(c, unit, T0);
        for (int i = 0; i < 4; i++) b.onStock(c, "s" + (i % 3), T0);
        Map<String, Object> cm = b.mine(c, T0 + 100);
        check(has(cm, "cheers_10") && has(cm, "cheerHorses_20"), "応援は馬の種類も数える");
        check(has(cm, "casts_1") && has(cm, "votes_1") && has(cm, "clubShares_5") && has(cm, "clubEarn_1"), "実況・名付け・一口・分配金");
        check(has(cm, "stockTrades_1") && has(cm, "stockDistinct_3") && !has(cm, "stockTrades_10"), "株は回数と銘柄数");
        check(has(cm, "collect_10"), "コレクション(10個)");

        // ---------- プロフィール: 既定は非公開・自己紹介の掃除・ピン留め
        check(b.publicProfile("fan", T0) == null, "既定は非公開");
        check(b.publicProfile("nobody", T0) == null, "存在しない人も同じく見えない");
        String evil = "<script>alert(1)</script>&\"'\u0000‮" + "あ".repeat(60);
        check(b.setProfile(c, evil, true, List.of("cheers_10", "casts_1", "bets_5000", "cheers_10", "votes_1", "collect_10"), T0 + 200) == null, "更新できる");
        Map<String, Object> mine = b.mine(c, T0 + 200);
        String bio = Json.str(mine, "bio", "");
        check(bio.codePointCount(0, bio.length()) <= Badges.BIO_MAX && bio.indexOf('\u0000') < 0, "自己紹介は40字まで・制御文字は除く");
        check(ls(mine.get("pin")).size() == 3 && !ls(mine.get("pin")).contains("bets_5000"), "ピン留めは獲得済みだけ・最大3・重複なし");
        check(has(mine, "bio"), "自己紹介バッジ");
        Map<String, Object> pub = b.publicProfile("fan", T0 + 200);
        check(pub != null && Json.i(pub, "earned", 0) > 5, "公開すると見える");
        check(!Json.write(pub).contains("balance") && !Json.write(pub).contains("net") && !Json.write(pub).contains("viewer:"), "お金・内部IDは載らない");
        pub.put("name", "fan");
        String svg = b.cardSvg(pub);
        check(svg.startsWith("<svg") && svg.contains("1200") && !svg.contains("<script"), "SVGカード");
        try {
            javax.xml.parsers.DocumentBuilderFactory f = javax.xml.parsers.DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.newDocumentBuilder().parse(new java.io.ByteArrayInputStream(svg.getBytes("UTF-8")));
            check(true, "SVGは整ったXML");
        } catch (Exception ex) { check(false, "SVGがXMLとして壊れている: " + ex.getMessage()); }
        b.setProfile(c, null, false, null, T0 + 300);
        check(b.publicProfile("fan", T0 + 300) == null, "非公開に戻せる");
        check(Badges.esc("<a href=\"x\">&'").equals("&lt;a href=&quot;x&quot;&gt;&amp;&#39;"), "エスケープ");

        // ---------- 希少度
        Map<String, Double> rar = b.rarity(T0 + 400);
        check(rar.get("cheers_10") > 0 && rar.get("cheers_10") <= 100 && rar.get("lsBest_100") > 0, "希少度は獲得者の割合(%)");

        // ---------- HTTP
        Scheduler sch = new Scheduler(data, new Economy(store)); sch.runWithoutPlayers = true;
        Economy eco = new Economy(store);
        WebAdmin web = new WebAdmin(data, sch, eco, "badge-token", 0);
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();
        try {
            check(call("GET", "/v/api/badges", null, null).code == 401, "バッジ一覧はログインが必要");
            Resp reg = call("POST", "/v/api/register", Map.of("name", "Hana_Chan", "password", "pass-word-1"), null);
            String tok = String.valueOf(reg.j.get("token"));
            check(reg.code == 200 && !tok.isEmpty(), "登録");
            Resp bg = call("GET", "/v/api/badges", null, tok);
            check(bg.code == 200 && ls(bg.j.get("items")).size() == Badges.DEFS.size() && Json.i(bg.j, "total", 0) == Badges.DEFS.size(), "一覧に全種類");
            Resp me = call("GET", "/v/api/me", null, tok);
            check(me.code == 200, "me");
            check(has(call("GET", "/v/api/badges", null, tok).j, "loginDays_3") == false, "ログイン1日目");
            check(call("GET", "/v/api/profile/Hana_Chan", null, null).code == 404, "非公開は404");
            check(call("GET", "/v/api/profile/Hana_Chan.svg", null, null).code == 404, "非公開のカードも404");
            Resp up = call("POST", "/v/api/profile", Map.of("bio", "よろしく <b>!</b>", "pub", true, "pin", List.of("nothing")), tok);
            check(up.code == 200 && Json.b(up.j, "pub", false), "公開にする");
            Resp pr = call("GET", "/v/api/profile/hana_chan", null, null);   // 大文字小文字を区別しない
            check(pr.code == 200 && "Hana_Chan".equals(pr.j.get("name")) && String.valueOf(pr.j.get("bio")).contains("よろしく"), "公開プロフィール(正しい綴りで表示)");
            Resp sv = call("GET", "/v/api/profile/Hana_Chan.svg", null, null);
            check(sv.code == 200 && sv.ct.startsWith("image/svg+xml") && sv.raw.contains("Hana_Chan") && !sv.raw.contains("<b>"), "SVGカードの配信");
            check(call("GET", "/v/api/profile/%E3%81%82%E3%81%84%E3%81%86", null, null).code == 404, "存在しない名前は404");
            check(call("GET", "/v/api/profile/..%2F..%2Fetc", null, null).code == 404, "不正な名前は404");
            check(call("POST", "/v/api/share", Map.of(), tok).code == 200 && has(call("GET", "/v/api/badges", null, tok).j, "shared"), "共有するとバッジ");
            check(call("POST", "/v/api/profile", Map.of("bio", "x"), null).code == 401, "ログインなしでは書き換えられない");
        } finally { web.stop(); }
        System.out.println("(badges=" + Badges.DEFS.size() + ")");
    }

    static Object find(Map<String, Object> mine, String id) {
        for (Object o : ls(mine.get("items"))) if (id.equals(mp(o).get("id"))) return o;
        return null;
    }
}
