package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.*;
import com.keiba.core.RaceInstance.State;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.util.*;

/** 視聴者API(/v/api)・一口馬主・開催枠・事務所・CORS の統合テスト。 */
public class ViewerTests {
    static final long V0 = TradeSettings.l("viewer.startG");
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static HttpClient http = HttpClient.newHttpClient();
    static String base;
    static final String ADMIN = "admin-token-xyz";

    static class Resp { int code; Map<String, Object> j; String raw; HttpResponse<String> r; }

    static Resp call(String method, String path, Object body, Map<String, String> headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path));
        b.header("Content-Type", "application/json");
        for (Map.Entry<String, String> e : headers.entrySet()) b.header(e.getKey(), e.getValue());
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(Json.write(body)));
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        Resp o = new Resp(); o.code = r.statusCode(); o.raw = r.body(); o.r = r;
        try { o.j = Json.parseObject(r.body()); } catch (RuntimeException e) { o.j = new LinkedHashMap<>(); }
        return o;
    }
    static Map<String, String> h(String... kv) { Map<String, String> m = new LinkedHashMap<>(); for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]); return m; }
    static Resp vget(String p, String tok) throws Exception { return call("GET", "/v/api/" + p, null, tok == null ? h() : h("X-Session", tok)); }
    static Resp vpost(String p, Object b, String tok) throws Exception { return call("POST", "/v/api/" + p, b, tok == null ? h("X-Requested-With", "keiba") : h("X-Requested-With", "keiba", "X-Session", tok)); }
    static Resp mget(String p, String tok) throws Exception { return call("GET", "/my/api/" + p, null, h("X-Session", tok)); }
    static Resp mpost(String p, Object b, String tok) throws Exception { return call("POST", "/my/api/" + p, b, h("X-Requested-With", "keiba", "X-Session", tok)); }
    static Resp aget(String p) throws Exception { return call("GET", "/api/" + p, null, h("X-Token", ADMIN)); }
    static Resp apost(String p, Object b) throws Exception { return call("POST", "/api/" + p, b, h("X-Token", ADMIN, "X-Requested-With", "keiba")); }
    @SuppressWarnings("unchecked") static List<Map<String, Object>> items(Resp r) { List<Map<String, Object>> l = new ArrayList<>(); for (Object o : Json.list(r.j, "items")) l.add((Map<String, Object>) o); return l; }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("ViewerTests: pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static Horse horse(GameData data, String id, String owner, String ownerName, double age, long now, long seed) {
        Horse h = StarterHorses.foal(seed, seed % 2 == 0 ? Sex.COLT : Sex.FILLY, now - Math.round(age * Training.CFG.yearMs), id, data.skills);
        h.ownerUuid = owner; h.ownerName = ownerName; h.name = "テスト" + id;
        data.saveHorse(h);
        return h;
    }

    static long clock;
    static void tickTo(Scheduler sch, long to, long step) { while (clock < to) { clock = Math.min(to, clock + step); sch.tick(clock); } }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-viewer"));
        GameData data = new GameData(store); data.load();
        TradeSettings.set("quest.enabled", 0);   // クエストの報酬で残高が変わらないように
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        sch.runWithoutPlayers = true; sch.forecastSims = 80;
        sch.timing.registration = 1000; sch.timing.prep = 300_000L; sch.timing.transfer = 5000; sch.timing.stable = 5000; sch.timing.paddock = 5000; sch.timing.gate = 3000;
        sch.timing.result = 5000; sch.timing.back = 3000;
        Venue v = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");
        v.rotation = DefaultRaces.defaultRotation(v.type, data.racesList());
        data.saveVenue(v);
        WebAdmin web = new WebAdmin(data, sch, eco, ADMIN, 0);
        web.setAllowedOrigins(List.of("https://ui.example.com/"));
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();
        clock = System.currentTimeMillis();
        long t0 = clock;
        TradeHub hub = new TradeHub(data, eco, sch, new AutoRaces(data, eco));
        web.setTradeHub(hub);

        String pwSteve = web.accounts().provision("u-steve", "Steve", clock);
        String pwAlex = web.accounts().provision("u-alex", "Alex", clock);
        eco.setBalance("u-steve", 30000L * Money.K); eco.setBalance("u-alex", 5000L * Money.K);
        Horse sH = horse(data, "h-s0", "u-steve", "Steve", 3.0, clock, 40);
        Horse aH = horse(data, "h-a0", "u-alex", "Alex", 3.0, clock, 60);

        // ---- 公開API(ログイン不要)
        Resp info = vget("info", null);
        check(info.code == 200 && Json.l(info.j, "startG", 0) == V0 && Json.l(info.j, "incomeG", 0) == TradeSettings.l("viewer.incomeG"), "info: 初期残高・定期収入");
        check(vget("board", null).code == 200 && vget("news", null).code == 200 && vget("slots", null).code == 200 && vget("ranking/pred", null).code == 200, "公開GETが開く");
        check(vget("me", null).code == 401, "未ログインの me は401");
        check(vget("nothing", null).code == 404, "存在しないAPIは404");
        check(call("GET", "/v/api/board", null, h("X-Token", ADMIN)).code == 200, "管理トークンがあっても公開APIは同じ");

        // ---- 登録・ログイン
        check(call("POST", "/v/api/register", Map.of("name", "viewer1", "password", "pass-word-1"), h()).code == 403, "X-Requested-Withなしは403");
        Resp bad = vpost("register", Map.of("name", "ab", "password", "pass-word-1"), null);
        check(bad.code == 401 && !Json.str(bad.j, "error", "").isEmpty(), "短すぎるIDは拒否");
        check(vpost("register", Map.of("name", "bad id!", "password", "pass-word-1"), null).code == 401, "使えない文字は拒否");
        check(vpost("register", Map.of("name", "viewer1", "password", "short"), null).code == 401, "短いパスワードは拒否");
        check(vpost("register", Map.of("name", "Steve", "password", "pass-word-1"), null).code == 401, "プレイヤーのIDと同じ名前は拒否");
        Resp reg = vpost("register", Map.of("name", "Viewer1", "password", "pass-word-1"), null);
        check(reg.code == 200 && Json.b(reg.j, "ok", false) && Json.str(reg.j, "token", "").length() == 64 && Json.l(reg.j, "balance", 0) == V0, "登録: 初期残高 " + V0 + "G: " + reg.raw);
        String tok = Json.str(reg.j, "token", "");
        check(vpost("register", Map.of("name", "viewer1", "password", "pass-word-2"), null).code == 401, "同じID(大文字小文字無視)は拒否");
        Resp me = vget("me", tok);
        check(me.code == 200 && Json.str(me.j, "name", "").equals("Viewer1") && Json.l(me.j, "balance", 0) == V0, "me");
        check(Viewers.isViewer("viewer:viewer1") && eco.balance("viewer:viewer1") == V0, "財布は viewer: 接頭辞");
        check(vpost("login", Map.of("name", "viewer1", "password", "wrong-pass-9"), null).code == 401, "違うパスワードは401");
        Resp lg = vpost("login", Map.of("name", "VIEWER1", "password", "pass-word-1"), null);
        check(lg.code == 200 && Json.str(lg.j, "token", "").length() == 64, "再ログイン(localStorageのID/パスワードで)");
        String tok2 = Json.str(lg.j, "token", "");
        check(vpost("logout", Map.of(), tok2).code == 200 && vget("me", tok2).code == 401 && vget("me", tok).code == 200, "ログアウトはその端末だけ");
        check(vget("me", "0".repeat(64)).code == 401, "でたらめなトークンは401");
        // マイページ/管理者の認証と混ざらない
        check(call("GET", "/my/api/me", null, h("X-Session", tok)).code == 401, "視聴者トークンでマイページには入れない");
        check(call("GET", "/api/meta", null, h("X-Session", tok)).code == 401, "視聴者トークンで管理APIには入れない");

        // ---- 定期収入
        long next = Json.l(me.j, "nextIncomeMs", 0);
        long rt = System.currentTimeMillis() + 3 * 3600_000L + 1000;
        long got = web.viewers().accrue("viewer:viewer1", rt);
        check(got == 3 * TradeSettings.l("viewer.incomeG") && eco.balance("viewer:viewer1") == V0 + got, "3時間で " + got + "G の定期収入 (60分ごと)");
        long cap = TradeSettings.l("viewer.incomeCap") * TradeSettings.l("viewer.incomeG");
        long got2 = web.viewers().accrue("viewer:viewer1", rt + 1000L * 3600_000L);
        check(got2 == cap, "放置しても上限(" + cap + "G)まで");
        eco.setBalance("viewer:viewer1", V0);

        // ---- レース進行 → 発売
        tickTo(sch, clock + 20_000L, 2000);
        try { Thread.sleep(Math.max(0, clock - System.currentTimeMillis() + 50)); } catch (InterruptedException ie) {}   // 画面側は実時計を見る
        Resp board = vget("board", null);
        List<Map<String, Object>> open = new ArrayList<>();
        for (Map<String, Object> m : items(board)) if (Json.b(m, "betting", false)) open.add(m);
        check(!open.isEmpty(), "発売中のレースがある");
        String inst = Json.str(open.get(0), "instance", "");
        Resp det = vget("race/" + inst, null);
        check(det.code == 200 && Json.list(det.j, "entrants").size() >= 4, "未ログインでも出馬表を見られる");
        check(!det.raw.contains("\"ownStats\"") && !det.raw.contains("\"stamina\"") && !det.raw.contains("\"potential\""), "能力値は出ない");
        @SuppressWarnings("unchecked") Map<String, Object> e0 = (Map<String, Object>) Json.list(det.j, "entrants").get(0);
        check(e0.containsKey("results") && e0.containsKey("record") && e0.containsKey("comments") && e0.containsKey("horseId"), "過去成績・戦績・コメントが付く");
        // 買う
        long b0 = eco.balance("viewer:viewer1");
        Resp bet = vpost("bet", Map.of("instance", inst, "type", "WIN", "picks", List.of(1), "amount", 300), tok);
        check(Json.b(bet.j, "ok", false) && eco.balance("viewer:viewer1") == b0 - 300, "単勝を買う: " + bet.raw);
        check(vpost("bet", Map.of("instance", inst, "type", "WIN", "picks", List.of(1), "amount", 300), null).code == 401, "未ログインは買えない");
        check(!Json.b(vpost("bet", Map.of("instance", inst, "type", "WIN", "picks", List.of(1), "amount", 50), tok).j, "ok", true), "100G未満は不可");
        check(!Json.b(vpost("bet", Map.of("instance", inst, "type", "WIN", "picks", List.of(1), "amount", 999_999), tok).j, "ok", true), "所持金超過は不可");
        TradeSettings.set("viewer.maxBet", 500);
        eco.setBalance("viewer:viewer1", 10000);
        check(!Json.b(vpost("bet", Map.of("instance", inst, "type", "WIN", "picks", List.of(2), "amount", 600), tok).j, "ok", true), "視聴者の1枚上限(maxBet)");
        check(Json.l(vget("race/" + inst, tok).j, "maxBet", 0) == 500, "上限が画面にも出る");
        TradeSettings.set("viewer.maxBet", 20000L * Money.KV);
        // 全頭の単勝を買って必ず当てる
        int nField = Json.list(det.j, "entrants").size();
        for (int n = 1; n <= nField; n++) check(Json.b(vpost("bet", Map.of("instance", inst, "type", "WIN", "picks", List.of(n), "amount", 100), tok).j, "ok", false), "全頭買い " + n);
        long afterBuy = eco.balance("viewer:viewer1");
        Resp tk = vget("tickets", tok);
        check(items(tk).size() == nField + 1 && Json.l(Json.map(), "x", 0) == 0, "馬券履歴 " + items(tk).size());
        // プレイヤー(マイページ)も同じ画面データ
        String steveTok;
        Resp li = call("POST", "/my/api/login", Map.of("name", "Steve", "password", pwSteve), h("X-Requested-With", "keiba"));
        steveTok = Json.str(li.j, "token", "");
        check(li.code == 200 && steveTok.length() == 64, "マイページのログインがトークンを返す");
        Resp sd = mget("betting/" + inst, steveTok);
        check(sd.code == 200 && Json.list(sd.j, "entrants").size() == nField, "マイページの馬券画面も同じデータ");
        long sb = eco.balance("u-steve");
        check(Json.b(mpost("bet", Map.of("instance", inst, "type", "WIN", "picks", List.of(1), "amount", 200), steveTok).j, "ok", false) && eco.balance("u-steve") == sb - 200, "プレイヤーも買える(X-Session)");

        // ---- パドック中(RACINGより前)は再生データが出ない
        check(vget("replay/" + inst, null).code == 409, "発走前は再生データを出さない(ネタバレ防止)");
        check(mget("watch/" + inst, steveTok).code == 409, "マイページの観戦も発走前は出さない");
        check(call("GET", "/my/api/watch/" + inst, null, h()).code == 401, "マイページの観戦はログインが必要");
        Resp lv = vget("live/tokyo", null);
        check(lv.code == 200 && Json.str(lv.j, "instance", "").equals(inst) && !lv.raw.contains("\"order\""), "OBS用 live: 発走前は着順を出さない");

        // ---- 走行中・結果
        RaceInstance ri = sch.instance(inst);
        while (ri.state != State.RACING && clock < t0 + 3600_000L) tickTo(sch, clock + 1000, 1000);
        Resp rp = vget("replay/" + inst, null);
        check(rp.code == 200 && Json.list(rp.j, "horses").size() == nField && Json.i(rp.j, "frames", 0) > 10, "走行中は再生データが出る frames=" + Json.i(rp.j, "frames", 0));
        check(Json.list(rp.j, "commentary").size() > 0, "実況つき");
        Resp mw = mget("watch/" + inst, steveTok);
        check(mw.code == 200 && Json.list(mw.j, "horses").size() == nField && Json.list(mw.j, "commentary").size() == Json.list(rp.j, "commentary").size(), "マイページでも走行中に順位データと実況が取れる");
        int orderLines = 0; String firstOrd = "";
        for (Object o : Json.list(mw.j, "commentary")) { @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o; if (Json.i(m, "kind", 0) == 1) { orderLines++; if (firstOrd.isEmpty()) firstOrd = Json.str(m, "text", ""); } }
        check(orderLines >= 5, "前から順に読み上げる実況(kind=1)が含まれる " + orderLines + "行 例:" + firstOrd);
        while (sch.instance(inst) != null && clock < t0 + 3600_000L) tickTo(sch, clock + 1000, 1000);
        check(sch.instance(inst) == null, "レースが最後まで進む");
        Resp res = vget("result/" + inst, null);
        check(res.code == 200 && Json.list(res.j, "order").size() == nField, "結果が記録される");
        check(items(vget("results", null)).size() >= 1, "結果一覧");
        long afterPay = eco.balance("viewer:viewer1");
        check(afterPay > afterBuy, "当たり馬券の払い戻しが残高に入る (" + afterBuy + " → " + afterPay + ")");
        Resp tk2 = vget("tickets", tok);
        boolean anySettled = false; for (Map<String, Object> t : items(tk2)) if (Json.b(t, "settled", false) && Json.l(t, "payout", 0) > 0) anySettled = true;
        check(anySettled, "履歴に払戻が出る");
        @SuppressWarnings("unchecked") Map<String, Object> all = (Map<String, Object>) tk2.j.get("pred");
        @SuppressWarnings("unchecked") Map<String, Object> allm = (Map<String, Object>) all.get("all");
        check(Json.i(allm, "n", 0) == nField + 1 && Json.i(allm, "hits", 0) >= 1, "予想成績 n=" + Json.i(allm, "n", 0));
        boolean inRank = false; for (Map<String, Object> r : items(vget("ranking/pred?who=viewers&period=all", null))) if (Json.str(r, "name", "").equals("Viewer1")) inRank = true;
        check(inRank, "予想ランキングに載る");
        check(Json.list(vget("notices", tok).j, "items").size() >= 0 && vget("notices", tok).code == 200, "お知らせ");
        // 馬の成績
        String wid = Json.str((Map<String, Object>) Json.list(res.j, "order").get(0), "horseId", "");
        Resp hh = vget("horse/" + wid, null);
        check(hh.code == 200 && !Json.list(hh.j, "results").isEmpty() && !hh.raw.contains("\"ownStats\""), "馬のページ: 成績あり・能力は出ない");
        check(vget("horse/nonexist", null).code == 404, "存在しない馬は404");
        check(Json.b(vpost("cheer", Map.of("horse", wid), tok).j, "ok", false) && Json.i(vget("horse/" + wid, null).j, "cheers", 0) == 1, "応援");
        TradeSettings.set("viewer.cheerPerDay", 1);
        check(!Json.b(vpost("cheer", Map.of("horse", wid), tok).j, "ok", true), "応援は1日の回数制限");
        TradeSettings.set("viewer.cheerPerDay", 5);

        // ---- 実況席(管理者が許可)
        check(!Json.b(vpost("cast", Map.of("instance", inst, "text", "いけ!"), tok).j, "ok", true), "許可なしは実況できない");
        check(Json.b(apost("viewers/viewer1/caster", Map.of("on", true)).j, "ok", false), "管理者が実況席を許可");
        check(Json.b(vpost("cast", Map.of("instance", inst, "text", "ゴール前、並んだ!"), tok).j, "ok", false) && Json.list(vget("cast?instance=" + inst, null).j, "items").size() == 1, "実況を投稿・取得");
        check(!Json.b(vpost("cast", Map.of("instance", inst, "text", "x".repeat(200)), tok).j, "ok", true), "長すぎる実況は不可");

        // ---- 一口馬主
        Horse foal = horse(data, "h-foal", "u-steve", "Steve", 0.4, clock, 80);
        Resp cl = mget("club", steveTok);
        boolean offerable = false; for (Object o : Json.list(cl.j, "offerable")) { @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o; if (Json.str(m, "id", "").equals("h-foal") && Json.b(m, "ok", false)) offerable = true; }
        check(offerable, "幼駒は一口にできる");
        check(!Json.b(mpost("club/offer", Map.of("horse", "h-a0", "total", 10, "price", 100, "keep", 1, "hours", 1), steveTok).j, "ok", true), "他人の馬は不可");
        check(!Json.b(mpost("club/offer", Map.of("horse", "h-foal", "total", 10, "price", 1, "keep", 1, "hours", 1), steveTok).j, "ok", true), "安すぎる1口は不可");
        Resp off = mpost("club/offer", Map.of("horse", "h-foal", "total", 10, "price", 20_000, "keep", 0, "hours", 1, "namePoll", true), steveTok);
        check(Json.b(off.j, "ok", false), "一口の募集: " + off.raw);
        String cid = Json.str(off.j, "id", "");
        check(!data.horse("h-foal").saleRef.isEmpty() && data.horse("h-foal").runs == 0, "募集中の馬は売却・出走できない");
        check(!Json.b(mpost("club/offer", Map.of("horse", "h-foal", "total", 10, "price", 20_000, "keep", 0, "hours", 1), steveTok).j, "ok", true), "二重募集は不可");
        Resp cls = vget("clubs", null);
        check(items(cls).size() == 1 && Json.str(items(cls).get(0), "id", "").equals(cid), "視聴者から募集が見える");
        Resp cd = vget("club/" + cid, tok);
        check(cd.code == 200 && cd.j.containsKey("horse") && !cd.raw.contains("\"ownStats\""), "募集の詳細に馬の情報(能力なし)");
        TradeSettings.set("quest.enabled", 0);   // クエストの報酬で残高が変わらないように
        eco.setBalance("viewer:viewer1", 300_000);
        check(Json.b(vpost("club/buy", Map.of("offer", cid, "n", 2), tok).j, "ok", false) && eco.balance("viewer:viewer1") == 300_000 - 40_000 && eco.balance("u-steve") >= 30000L * Money.K - 200L * Money.K + 40_000 - 0, "視聴者が2口(4万G)出資、馬主に入金");
        check(!Json.b(vpost("club/buy", Map.of("offer", cid, "n", 9), tok).j, "ok", true), "持ち口の上限(40%)を超えられない");
        check(!Json.b(vpost("club/buy", Map.of("offer", cid, "n", 1), null).j, "ok", true), "未ログインは出資できない");
        check(Json.b(vpost("club/name", Map.of("offer", cid, "name", "ユメノツバサ"), tok).j, "ok", false), "出資者が馬名を提案");
        check(!Json.b(mpost("club/name", Map.of("offer", cid, "name", "ホゲホゲ"), steveTok).j, "ok", true), "出資していない人は提案できない");
        Resp reg2 = vpost("register", Map.of("name", "viewer2", "password", "pass-word-2"), null);
        String tok3 = Json.str(reg2.j, "token", "");
        check(Json.b(vpost("club/buy", Map.of("offer", cid, "n", 3), tok3).j, "ok", false), "2人目が3口");
        check(Json.b(vpost("club/name", Map.of("offer", cid, "name", "サクラハヤテ"), tok3).j, "ok", false) && Json.b(vpost("club/vote", Map.of("offer", cid, "name", "サクラハヤテ"), tok3).j, "ok", false), "別の候補を出して投票");
        // 3口 vs 2口 → サクラハヤテが勝つ
        long refundTest = eco.balance("viewer:viewer1");
        data.club.tick(clock + 3600_000L + 1000);
        Horse fh = data.horse("h-foal");
        check(fh.name.equals("サクラハヤテ"), "締切で票の多い馬名に決まる: " + fh.name);
        check(fh.saleRef.isEmpty() && fh.clubId.equals(cid), "募集が終わると一口の馬になる");
        check(fh.ageYears(clock + 3600_000L + 1000, Training.CFG.yearMs) >= 1.99, "幼駒がすぐ競走馬(2歳)になる " + fh.ageYears(clock + 3600_000L + 1000, Training.CFG.yearMs));
        check(data.club.get(cid).state == Club.State.ACTIVE, "募集は運用中");
        check(!Json.b(mpost("sales/list", Map.of("horse", "h-foal", "price", 1000), steveTok).j, "ok", true), "一口の馬は売れない");
        // 賞金分配: 10% 馬主、残りを口数比例(5/10口が出資者)
        long v1 = eco.balance("viewer:viewer1"), v2 = eco.balance("viewer:viewer2"), st = eco.balance("u-steve");
        data.club.pay(eco, new Settlement.Payment("u-steve", 10000, "テスト賞金", "h-foal"), clock);
        check(eco.balance("viewer:viewer1") - v1 == 1800 && eco.balance("viewer:viewer2") - v2 == 2700, "賞金を口数で分配 (+" + (eco.balance("viewer:viewer1") - v1) + ", +" + (eco.balance("viewer:viewer2") - v2) + ")");
        check(eco.balance("u-steve") - st == 10000 - 1800 - 2700, "馬主は10%+持ち口分を受け取る");
        Resp my = vget("me", tok);
        check(!Json.list(my.j, "holdings").isEmpty(), "出資馬がmeに出る");
        // 通常の馬の賞金は従来どおり
        long st2 = eco.balance("u-steve");
        data.club.pay(eco, new Settlement.Payment("u-steve", 500, "通常", "h-s0"), clock);
        check(eco.balance("u-steve") - st2 == 500, "一口でない馬の賞金はそのまま");
        // 取り消し→返金
        Horse f2 = horse(data, "h-foal2", "u-steve", "Steve", 0.2, clock, 82);
        Resp off2 = mpost("club/offer", Map.of("horse", "h-foal2", "total", 4, "price", 10_000, "keep", 1, "hours", 2), steveTok);
        String cid2 = Json.str(off2.j, "id", "");
        eco.setBalance("viewer:viewer1", 100_000);
        vpost("club/buy", Map.of("offer", cid2, "n", 1), tok);
        check(eco.balance("viewer:viewer1") == 90_000, "出資");
        check(Json.b(mpost("club/cancel", Map.of("offer", cid2), steveTok).j, "ok", false) && eco.balance("viewer:viewer1") == 100_000 && data.horse("h-foal2").saleRef.isEmpty(), "取り消しで返金・馬は元に戻る");
        // 全口売れたら即確定
        Horse f3 = horse(data, "h-foal3", "u-alex", "Alex", 0.2, clock, 84);
        eco.setBalance("u-alex", 100);
        String aTok = Json.str(call("POST", "/my/api/login", Map.of("name", "Alex", "password", pwAlex), h("X-Requested-With", "keiba")).j, "token", "");
        Resp off3 = mpost("club/offer", Map.of("horse", "h-foal3", "total", 4, "price", 10_000, "keep", 0, "hours", 5), aTok);
        // keepは最低10%に引き上げ(4口なら1口)
        check(Json.b(off3.j, "ok", false) && data.club.get(Json.str(off3.j, "id", "")).ownerKeep >= 1, "馬主の持ち口は最低ライン");
        eco.setBalance("viewer:viewer2", 500_000); eco.setBalance("viewer:viewer1", 500_000);
        TradeSettings.set("club.maxHoldPct", 100);
        vpost("club/buy", Map.of("offer", Json.str(off3.j, "id", ""), "n", 3), tok3);
        check(data.club.get(Json.str(off3.j, "id", "")).state == Club.State.ACTIVE && !data.horse("h-foal3").clubId.isEmpty(), "完売した瞬間に競走馬になる");
        TradeSettings.set("club.maxHoldPct", 40);

        // ---- 事務所対抗
        Resp tm = mpost("team/create", Map.of("name", "ステーブルS", "color", "#336699"), steveTok);
        check(Json.b(tm.j, "ok", false), "事務所を作る: " + tm.raw);
        String teamId = Json.str(tm.j, "id", "");
        check(Json.b(mpost("team/join", Map.of("team", teamId), aTok).j, "ok", false), "参加");
        check(!Json.b(mpost("team/create", Map.of("name", "二つ目", "color", "#000000"), steveTok).j, "ok", true), "掛け持ちは不可");
        Resp tv = mget("team", steveTok);
        check(tv.j.get("mine") != null && Json.b(tv.j, "leader", false), "代表として見える");
        check(items(vget("teams", null)).size() == 1, "視聴者にも事務所一覧");
        check(vget("ranking/teams", null).code == 200, "事務所ランキング");
        check(!Json.b(mpost("team/kick", Map.of("uuid", "u-steve"), aTok).j, "ok", true), "代表以外は外せない");
        check(Json.b(mpost("team/leave", Map.of(), aTok).j, "ok", false), "脱退");

        // ---- 開催枠(競馬の日)
        long T = clock + 2 * 3600_000L;
        String raceId = v.rotation.get(0);
        for (String rid : v.rotation) { RaceDef rd = data.races.get(rid); if (rd != null && rd.ageRule == Enums.AgeRule.THREE_ONLY && rd.sexRule == RaceDef.SexRule.ALL && rd.minWins <= 0 && rd.requiredTitles.isEmpty() && rd.requiredWins.isEmpty()) { raceId = rid; break; } }   // 3歳馬が出られる重賞(開催順の先頭は2歳戦のことがある)
        Map<String, Object> slot = new LinkedHashMap<>(Json.map("id", "derby1", "name", "配信者ダービー", "venueId", "tokyo", "raceId", raceId, "sponsor", "テスト商会", "note", "招待戦",
                "enabled", true, "dayMask", 0, "minuteOfDay", 0, "onceMs", T, "leadMin", 60, "bonusPrize", 5000, "invite", List.of("Steve")));
        check(Json.b(apost("slots", slot).j, "ok", false), "開催枠を管理APIで作る");
        check(aget("slots").code == 200 && Json.list(aget("slots").j, "items").size() == 1, "枠の一覧");
        check(apost("slots", Json.map("id", "bad slot")).code == 400, "不正な枠は400");
        check(items(vget("slots", null)).size() == 1 && Json.l(items(vget("slots", null)).get(0), "bonus", 0) == 5000, "視聴者に枠のお知らせ");
        tickTo(sch, T - 3600_000L + 5000, 5000);
        RaceInstance si = null; for (RaceInstance i : sch.all()) if ("derby1".equals(i.slotId)) si = i;
        check(si != null && si.state == State.REGISTRATION, "枠の1時間前に出走登録が開く");
        if (si != null) {
            check(sch.register(si.id, "u-alex", "Alex", aH, Style.SENKO, clock) != null, "招待されていない人は登録できない");
            String rr = sch.register(si.id, "u-steve", "Steve", sH, Style.SENKO, clock);
            check(rr == null, "招待された人は登録できる: " + rr);
            check(si.closeMs == T, "締切は枠の開始時刻");
            tickTo(sch, T - 60_000L, 5000);
            check(sch.instance(si.id).state == State.REGISTRATION, "開始時刻まで受付が続く");
            check(vget("board", null).raw.contains("配信者ダービー"), "開催表に枠名が出る");
            // 通常ローテーションは枠が近いあいだ受付を閉じない
            tickTo(sch, T + 2000, 1000);
            check(sch.instance(si.id).state.ordinal() >= State.PREP.ordinal(), "時刻になると受付締切→発売 " + sch.instance(si.id).state);
            long sb2 = eco.balance("u-steve");
            while (sch.instance(si.id) != null && clock < T + 3600_000L) tickTo(sch, clock + 1000, 1000);
            check(sch.instance(si.id) == null, "枠のレースも最後まで進む");
            Map<String, Object> lg2 = data.records.raceLogOf(si.id);
            check(lg2 != null && "derby1".equals(Json.str(lg2, "slot", "")), "結果に枠が記録される");
            boolean news = false; for (Map<String, Object> n : items(vget("news", null))) if (Json.str(n, "text", "").contains("ダービー") || Json.str(n, "text", "").contains(Json.str(lg2, "name", "?"))) news = true;
            check(news, "枠のレースはニュースになる");
            String winOwner = ""; for (Object o : Json.list(lg2, "order")) { @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o; if (Json.i(m, "rank", 0) == 1) winOwner = Json.str(m, "owner", ""); }
            if (winOwner.equals("Steve")) check(eco.balance("u-steve") - sb2 >= 5000, "優勝するとスポンサー賞が入る");
            else check(true, "優勝は他の馬(スポンサー賞は優勝馬の馬主へ)");
        }
        check(Json.b(call("DELETE", "/api/slots/derby1", null, h("X-Token", ADMIN, "X-Requested-With", "keiba")).j, "ok", false), "枠を削除");

        // ---- 管理: 視聴者・一口・ニュース・事務所
        check(Json.list(aget("viewers").j, "items").size() == 2, "管理: 視聴者一覧");
        Resp rs = apost("viewers/viewer2/reset", Map.of());
        String newPw = Json.str(rs.j, "password", "");
        check(newPw.length() >= 8 && vpost("login", Map.of("name", "viewer2", "password", newPw), null).code == 200 && vpost("login", Map.of("name", "viewer2", "password", "pass-word-2"), null).code == 401, "管理: パスワード再発行");
        check(Json.l(apost("viewers/viewer2/balance", Map.of("set", 777)).j, "balance", 0) == 777, "管理: 残高設定");
        check(Json.b(apost("news", Map.of("text", "今夜は競馬の日!")).j, "ok", false) && items(aget("news")).get(0).toString().contains("競馬の日"), "管理: お知らせ投稿");
        check(items(aget("clubs")).size() >= 3 && aget("ceremonies").code == 200 && aget("teams").code == 200, "管理: 一口・引退式・事務所の一覧");
        Horse f4 = horse(data, "h-foal4", "u-steve", "Steve", 0.2, clock, 86);
        String cid4 = Json.str(mpost("club/offer", Map.of("horse", "h-foal4", "total", 4, "price", 10_000, "keep", 1, "hours", 2), steveTok).j, "id", "");
        check(Json.b(apost("clubs/" + cid4 + "/cancel", Map.of()).j, "ok", false), "管理: 募集を取り消せる");
        check(Json.b(call("DELETE", "/api/viewers/viewer2", null, h("X-Token", ADMIN, "X-Requested-With", "keiba")).j, "ok", false) && vpost("login", Map.of("name", "viewer2", "password", newPw), null).code == 401, "管理: 視聴者削除");

        // ---- CORS(別ホストの画面から呼べる)
        Resp pf = call("OPTIONS", "/v/api/bet", null, h("Origin", "https://ui.example.com", "Access-Control-Request-Method", "POST"));
        check(pf.code == 204 && "https://ui.example.com".equals(pf.r.headers().firstValue("Access-Control-Allow-Origin").orElse("")), "許可したオリジンのプリフライトは204");
        check(pf.r.headers().firstValue("Access-Control-Allow-Headers").orElse("").contains("X-Session"), "X-Session を許可");
        Resp pf2 = call("OPTIONS", "/v/api/bet", null, h("Origin", "https://evil.example.com"));
        check(pf2.code == 403 && pf2.r.headers().firstValue("Access-Control-Allow-Origin").isEmpty(), "許可していないオリジンは拒否");
        Resp g = call("GET", "/v/api/board", null, h("Origin", "https://ui.example.com"));
        check("https://ui.example.com".equals(g.r.headers().firstValue("Access-Control-Allow-Origin").orElse("")), "GET応答にもCORSヘッダ");
        Resp g2 = call("GET", "/v/api/board", null, h("Origin", "https://evil.example.com"));
        check(g2.r.headers().firstValue("Access-Control-Allow-Origin").isEmpty(), "不許可オリジンにはヘッダを付けない");
        check(!g.r.headers().firstValue("Access-Control-Allow-Credentials").isPresent(), "クッキー(資格情報)は許可しない");
        web.setAllowedOrigins(List.of("*"));
        check("*".equals(call("GET", "/v/api/board", null, h("Origin", "https://any.example")).r.headers().firstValue("Access-Control-Allow-Origin").orElse("")), "* 指定");
        // 管理APIは別ホストからもトークンがなければ入れない
        check(call("GET", "/api/meta", null, h("Origin", "https://any.example")).code == 401, "CORSがあっても管理APIは認証必須");

        // ---- 登録の濫用対策(IPごと)
        int blocked = 0; for (int i = 0; i < 20; i++) { Resp r = vpost("register", Map.of("name", "spam" + i, "password", "pass-word-" + i), null); if (r.code == 429) blocked++; }
        check(blocked > 0, "同じIPからの大量登録は止まる (" + blocked + "件拒否)");
        web.stop();
    }
}
