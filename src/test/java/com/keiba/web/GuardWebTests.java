package com.keiba.web;

import com.keiba.core.*;

import java.net.URI;
import java.net.http.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** 荒らし対策(HTTP関所・総当たり・管理API)と全体通知(マイページ・視聴者)の統合テスト。 */
public class GuardWebTests {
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
    /** 自分が別のIPから来たことにする(リバースプロキシの後ろの設定)。 */
    static Map<String, String> from(String ip, String... kv) { Map<String, String> m = h(kv); m.put("X-Forwarded-For", ip); return m; }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("GuardWebTests: pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        TradeSettings.reset();
        Path dir = Files.createTempDirectory("keiba-guardweb");
        Store store = new JsonFileStore(dir);
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        WebAdmin web = new WebAdmin(data, sch, eco, ADMIN, 0);
        web.setTrustProxy(true);
        Path log = dir.resolve("logs").resolve("guard.log");
        web.setGuardLog(log);
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();
        String pw = web.accounts().provision("u-steve", "Steve", 1000);

        // ---- 大量アクセス
        String bot = "203.0.113.5";
        int ok = 0, r429 = 0, r403 = 0;
        for (int i = 0; i < 200; i++) { Resp r = call("GET", "/v/api/info", null, from(bot)); if (r.code == 200) ok++; else if (r.code == 429) r429++; else if (r.code == 403) r403++; }
        check(ok == 150 && r429 + r403 == 50, "1つのIPから10秒に150回まで(通った " + ok + " / 429が " + r429 + " / 403が " + r403 + ")");
        Resp lim = call("GET", "/v/api/info", null, from(bot));
        check((lim.code == 429 || lim.code == 403) && lim.r.headers().firstValue("Retry-After").isPresent() && lim.raw.contains("retryAfterMs"), "断るときは Retry-After と理由を返す: " + lim.code);
        check(call("GET", "/v/api/info", null, from("203.0.113.6")).code == 200, "別のIPは影響を受けない");
        check(call("GET", "/v/api/info", null, h()).code == 200, "自分自身(127.0.0.1)は制限されない");

        // ---- 管理トークンの総当たり
        String bf = "203.0.113.20";
        int last = 0; for (int i = 0; i < 5; i++) last = call("GET", "/api/meta", null, from(bf, "X-Token", "wrong" + i)).code;
        check(last == 401, "間違いの5回目まではふつうに401");
        check(call("GET", "/api/meta", null, from(bf, "X-Token", ADMIN)).code == 403, "トークンを5回間違えたIPは、正しいトークンでも断られる(BAN)");
        check(call("GET", "/api/meta", null, from("203.0.113.21", "X-Token", ADMIN)).code == 200, "別のIPの正しいトークンは通る");
        for (int i = 0; i < 8; i++) call("GET", "/api/meta", null, from("203.0.113.22", "Cookie", "keiba_token=stale"));
        check(call("GET", "/api/meta", null, from("203.0.113.22", "X-Token", ADMIN)).code == 200, "古いクッキーが残っているだけの管理者はBANされない");

        // ---- マイページのログイン総当たり
        String lb = "203.0.113.30"; int code = 0;
        for (int i = 0; i < 12; i++) code = call("POST", "/my/api/login", Map.of("name", "Nobody" + i, "password", "x"), from(lb, "X-Requested-With", "keiba")).code;
        check(code == 401, "ログイン失敗はふつうに401(12回目まで)");
        check(call("POST", "/my/api/login", Map.of("name", "Steve", "password", pw), from(lb, "X-Requested-With", "keiba")).code == 403, "ログインを12回失敗したIPは、正しいパスワードでも断られる");
        Resp good = call("POST", "/my/api/login", Map.of("name", "Steve", "password", pw), from("203.0.113.31", "X-Requested-With", "keiba"));
        check(good.code == 200, "別のIPからは正しいパスワードでログインできる");
        String tok = String.valueOf(good.j.get("token"));

        // ---- 同時接続(遅いリクエストを張りつかせる攻撃)
        TradeSettings.set("guard.connPerIp", 2);
        List<java.net.Socket> socks = new ArrayList<>();
        // 本文を送らずに待つ POST を3本。1つのIPからの処理中は2つまで
        // (loopback は対象外なので、Guard を直接叩いて確かめる)
        Guard g = web.guard();
        check(g.acquire("203.0.113.40") && g.acquire("203.0.113.40") && !g.acquire("203.0.113.40"), "同時に処理するリクエストは設定の数まで");
        g.release("203.0.113.40"); g.release("203.0.113.40");
        TradeSettings.reset();

        // ---- Slowloris: 途中で止まった接続は一定時間で切られる
        System.setProperty("keiba.test", "1");
        try (java.net.Socket s = new java.net.Socket("127.0.0.1", web.port())) {
            s.setSoTimeout(40_000);
            s.getOutputStream().write("GET /v/api/info HTTP/1.1\r\nHost: x\r\nX-A: ".getBytes());
            s.getOutputStream().flush();
            long t0 = System.currentTimeMillis();
            int rd; try { rd = s.getInputStream().read(); } catch (java.net.SocketTimeoutException e) { rd = -2; }
            long dt = System.currentTimeMillis() - t0;
            check(rd != -2 && dt < 35_000, "ヘッダーを途中で止めた接続は " + dt / 1000 + " 秒で切られる(待ち続けない)");
        }

        // ---- 管理API: BAN・許可・ミュート・ワード・キック依頼
        Map<String, String> adm = h("X-Token", ADMIN, "X-Requested-With", "keiba");
        Resp snap = call("GET", "/api/guard", null, adm);
        check(snap.code == 200 && snap.j.containsKey("web") && snap.j.containsKey("chat") && snap.j.containsKey("grief") && Json.list(Json.obj(snap.j, "web"), "bans").size() >= 2, "荒らし対策の状況が見られる(自動BANが出ている)");
        check(call("POST", "/api/guard/ban", Map.of("key", "not-an-ip"), adm).code == 400, "IPの形が正しくなければ断る");
        check(call("POST", "/api/guard/ban", Map.of("key", "198.51.100.0/24", "minutes", 0, "reason", "荒らし"), adm).code == 200 && call("GET", "/v/api/info", null, from("198.51.100.77")).code == 403, "管理画面からIPの範囲をBAN → すぐ効く");
        check(call("POST", "/api/guard/allow", Map.of("key", "198.51.100.77"), adm).code == 200 && call("GET", "/v/api/info", null, from("198.51.100.77")).code == 200, "許可リストに入れたIPはBANの範囲内でも通る");
        check(call("POST", "/api/guard/unban", Map.of("key", "198.51.100.0/24"), adm).code == 200 && call("GET", "/v/api/info", null, from("198.51.100.9")).code == 200, "BAN解除");
        check(call("POST", "/api/guard/mute", Map.of("name", "Steve", "minutes", 10, "reason", "テスト"), adm).code == 200 && web.chatGuard().isMuted("u-steve", System.currentTimeMillis()), "名前でミュートできる");
        check(call("POST", "/api/guard/mute", Map.of("name", "Unknown_guy"), adm).code == 404, "知らないプレイヤーは404");
        check(call("POST", "/api/guard/unmute", Map.of("uuid", "u-steve"), adm).code == 200 && !web.chatGuard().isMuted("u-steve", System.currentTimeMillis()), "ミュート解除");
        check(call("POST", "/api/guard/words", Map.of("words", List.of("あいうえお", "abc")), adm).code == 200 && web.chatGuard().words().size() == 2, "禁止ワードを保存できる");
        check(call("POST", "/api/guard/kick", Map.of("name", "Steve", "reason", "荒らし"), adm).code == 200 && web.moderation().snapshot().get("pending").equals(1), "キックの依頼が積まれる");
        check(call("POST", "/api/guard/kick", Map.of("name", "x; op Steve"), adm).code == 400, "プレイヤー名に余計な文字があれば断る(コマンド注入対策)");
        check(call("GET", "/api/guard", null, h()).code == 401 && call("POST", "/api/guard/ban", Map.of("key", "1.2.3.4"), h("X-Requested-With", "keiba")).code == 401, "荒らし対策の管理APIはトークンが必要");
        Resp ts = call("GET", "/api/trade-settings", null, adm);
        long gcount = Json.list(ts.j, "items").stream().filter(o -> ((String) Json.obj0(o).get("group")).startsWith("荒らし対策")).count();
        check(gcount >= 40, "管理画面から変えられる数字が40個以上ある: " + gcount);
        Resp set = call("PUT", "/api/trade-settings", Map.of("values", Map.of("guard.getPerWindow", 20)), adm);
        int ok2 = 0; for (int i = 0; i < 30; i++) if (call("GET", "/v/api/info", null, from("203.0.113.90")).code == 200) ok2++;
        check(set.code == 200 && ok2 == 20, "上限の数字を変えるとすぐ反映される: " + ok2);
        TradeSettings.reset();

        // ---- ログ(fail2ban用)
        String logText = Files.exists(log) ? Files.readString(log) : "";
        check(logText.contains("KEIBA-GUARD BAN ip=203.0.113.20") && logText.contains("reason=admin-token-bruteforce") && logText.contains("ip=203.0.113.30"), "BANがguard.logに残る(fail2banが読む)");
        check(logText.lines().allMatch(l -> l.matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\S* KEIBA-GUARD (BAN|RANGE|CHAT|MUTE|GRIEF) .*")), "ログの形式が一定(fail2banの正規表現に合う)");

        // ---- 全体通知
        check(call("GET", "/v/api/announce", null, h()).code == 200 && Json.list(call("GET", "/v/api/announce", null, h()).j, "items").isEmpty(), "通知がないときは空");
        Resp bad = call("POST", "/api/broadcasts", Map.of("text", " "), adm);
        check(bad.code == 400, "本文が空なら断る");
        Resp post = call("POST", "/api/broadcasts", Map.of("kind", "event", "title", "ダービー", "text", "今夜21時から日本ダービー!", "hours", 24, "game", true), adm);
        check(post.code == 200, "管理画面から通知を送れる");
        List<Object> vi = Json.list(call("GET", "/v/api/announce", null, h()).j, "items");
        check(vi.size() == 1 && ((Map<?, ?>) vi.get(0)).get("text").equals("今夜21時から日本ダービー!"), "視聴者ページ向けに通知が出る(ログイン不要)");
        Resp me = call("GET", "/my/api/me", null, h("X-Session", tok));
        check(Json.list(me.j, "announce").size() == 1 && ((Map<?, ?>) Json.list(me.j, "announce").get(0)).get("kind").equals("event"), "マイページの me に通知が入る(バナー表示用)");
        check(web.broadcasts().gameSince(0, System.currentTimeMillis()).size() == 1, "ゲーム中の配信対象になる");
        Resp lst = call("GET", "/api/broadcasts", null, adm);
        long id = Json.l((Map<String, Object>) Json.list(lst.j, "items").get(0), "id", 0);
        check(call("POST", "/api/broadcasts", Map.of("text", "あとで消す", "hours", 1, "game", false), adm).code == 200, "ゲーム中に出さない通知");
        check(web.broadcasts().gameSince(0, System.currentTimeMillis()).size() == 1, "game=false はゲームに配られない");
        check(call("DELETE", "/api/broadcasts/" + id, null, adm).code == 200 && Json.list(call("GET", "/v/api/announce", null, h()).j, "items").size() == 1, "通知を消すと表示から消える");
        check(call("GET", "/api/broadcasts", null, h()).code == 401, "通知の管理にはトークンが必要");
        check(call("POST", "/my/api/broadcasts", Map.of("text", "のっとり"), h("X-Session", tok, "X-Requested-With", "keiba")).code != 200 && web.broadcasts().all().size() == 1, "一般のユーザーは通知を送れない");

        web.stop();
    }
}
