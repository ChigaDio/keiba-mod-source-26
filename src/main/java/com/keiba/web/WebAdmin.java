package com.keiba.web;

import com.keiba.core.*;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * 管理用Webサーバー(JDK標準の com.sun.net.httpserver のみ使用)。
 * レース・競馬場・種牡馬・CPU馬・異名・三冠(栄光)・スキル・開催タイミングを、ブラウザから編集できる。
 * 認証はトークン(Authorization: Bearer / X-Token ヘッダ、Cookie、または初回アクセス時の ?token=)。
 */
public final class WebAdmin {
    private final GameData data;
    private final Scheduler scheduler;
    private final Economy economy;
    private final String token;
    private int port;
    private String bindAddress = "127.0.0.1";
    private Consumer<String> logger = s -> {};
    private HttpServer server;
    private final WebPlayers players;
    final Accounts accounts;
    final Ranch ranch;
    final KpiApi kpiApi;
    volatile AutoRaces autoRaces;
    volatile Backup backup;
    final TradeApi tradeApi;
    private final MyPage myPage;
    final Viewers viewers;
    final RaceInfo raceInfo;
    private final ViewerApi viewerApi;
    private final StreamerAdmin streamerAdmin;
    private volatile Set<String> allowedOrigins = Set.of();
    private volatile boolean trustProxy;

    static final int MAX_BODY = 1 << 20;

    static {
        // JDK標準のHTTPサーバーは、既定だと「ゆっくり送ってくる接続」をいつまでも待つ(Slowloris)。待ち時間に上限をつける。
        System.setProperty("sun.net.httpserver.maxReqTime", System.getProperty("sun.net.httpserver.maxReqTime", "20"));
        System.setProperty("sun.net.httpserver.maxRspTime", System.getProperty("sun.net.httpserver.maxRspTime", "120"));
        System.setProperty("sun.net.httpserver.idleInterval", System.getProperty("sun.net.httpserver.idleInterval", "20"));
        System.setProperty("sun.net.httpserver.maxIdleConnections", System.getProperty("sun.net.httpserver.maxIdleConnections", "200"));
    }

    /** 荒らし対策と全体通知。ゲーム側(チャット・破壊の監視、通知の配信)からも使う。 */
    private final Guard guard;
    private final ChatGuard chatGuard;
    private final GriefGuard griefGuard;
    private final Moderation moderation = new Moderation();
    private final Broadcasts broadcasts;
    private volatile java.nio.file.Path guardLog;
    private volatile long lastPrune;
    public Guard guard() { return guard; }
    public ChatGuard chatGuard() { return chatGuard; }
    public GriefGuard griefGuard() { return griefGuard; }
    public Moderation moderation() { return moderation; }
    public Broadcasts broadcasts() { return broadcasts; }

    /** BAN・ミュート・違反の1行ログの出力先(fail2ban が読む)。5MBを超えたら .1 に回す。 */
    public void setGuardLog(java.nio.file.Path file) {
        this.guardLog = file;
        java.util.function.Consumer<String> sink = line -> {
            java.nio.file.Path f = guardLog;
            if (f == null) return;
            synchronized (this) {
                try {
                    if (f.getParent() != null) java.nio.file.Files.createDirectories(f.getParent());
                    if (java.nio.file.Files.exists(f) && java.nio.file.Files.size(f) > 5_000_000L) java.nio.file.Files.move(f, f.resolveSibling(f.getFileName() + ".1"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    java.nio.file.Files.writeString(f, line + System.lineSeparator(), StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
                } catch (IOException e) { /* ログが書けなくても動き続ける */ }
            }
        };
        guard.setLogSink(sink); chatGuard.setLogSink(sink); griefGuard.setLogSink(sink);
    }

    public WebAdmin(GameData data, Scheduler scheduler, Economy economy, String token, int port) {
        this.data = data; this.scheduler = scheduler; this.economy = economy; this.players = new WebPlayers(data, economy); this.accounts = new Accounts(data.store); this.ranch = new Ranch(data, economy); this.kpiApi = new KpiApi(data, economy); this.tradeApi = new TradeApi(data, economy); this.myPage = new MyPage(this, data, economy, ranch, players); this.viewers = new Viewers(data, economy, this.accounts); this.raceInfo = new RaceInfo(data, scheduler, economy, this.viewers); this.viewerApi = new ViewerApi(this, data, economy, this.viewers, this.raceInfo); this.streamerAdmin = new StreamerAdmin(data, economy, this.viewers); this.token = token == null ? "" : token; this.port = port;
        TradeSettings.load(data.store);
        this.guard = new Guard(data.store); this.chatGuard = new ChatGuard(data.store); this.griefGuard = new GriefGuard(data.store); this.broadcasts = new Broadcasts(data.store);
    }

    public void setBindAddress(String a) { if (a != null && !a.isBlank()) bindAddress = a; }
    public void setLogger(Consumer<String> l) { if (l != null) logger = l; }
    public int port() { return port; }
    public void setAutoRaces(AutoRaces a) { this.autoRaces = a; }
    public void setTradeHub(TradeHub h) { tradeApi.setHub(h); }
    public void setBackup(Backup b) { this.backup = b; }
    public TradeHub tradeHub() { return tradeApi.hub(); }
    public Accounts accounts() { return accounts; }
    public Viewers viewers() { return viewers; }
    /** 別ホストの画面(React/Tauri/静的ホスティング)から呼ぶことを許すオリジン。"*" は全許可(トークン認証なのでクッキーは送られない)。 */
    public void setAllowedOrigins(Collection<String> origins) {
        Set<String> s = new HashSet<>();
        if (origins != null) for (String o : origins) { String t = o == null ? "" : o.trim(); while (t.endsWith("/")) t = t.substring(0, t.length() - 1); if (!t.isEmpty()) s.add(t); }
        allowedOrigins = s;
    }
    /** リバースプロキシ/トンネルの後ろで動かすとき true。IPは CF-Connecting-IP / X-Forwarded-For の右端から取る。 */
    public void setTrustProxy(boolean b) { trustProxy = b; }

    String clientIp(HttpExchange ex) {
        if (trustProxy) {
            String cf = ex.getRequestHeaders().getFirst("CF-Connecting-IP");
            if (cf != null && !cf.isBlank() && cf.length() < 64) return cf.trim();
            String xf = ex.getRequestHeaders().getFirst("X-Forwarded-For");
            if (xf != null && !xf.isBlank()) { String[] p = xf.split(","); String last = p[p.length - 1].trim(); if (!last.isEmpty() && last.length() < 64) return last; }
        }
        return ex.getRemoteAddress().getAddress().getHostAddress();
    }

    private boolean applyCors(HttpExchange ex) {
        String origin = ex.getRequestHeaders().getFirst("Origin");
        if (origin == null) return false;
        Set<String> a = allowedOrigins;
        if (!(a.contains("*") || a.contains(origin))) return false;
        Headers h = ex.getResponseHeaders();
        h.add("Access-Control-Allow-Origin", a.contains("*") ? "*" : origin);
        h.add("Vary", "Origin");
        h.add("Access-Control-Allow-Headers", "Content-Type, X-Token, X-Requested-With, X-Session, Authorization");
        h.add("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
        h.add("Access-Control-Max-Age", "600");
        return true;
    }
    public Ranch ranch() { return ranch; }
    Scheduler scheduler() { return scheduler; }

    public synchronized boolean start() throws IOException {
        if (token.isBlank()) { logger.accept("[keiba-web] トークンが空のため管理Webを起動しません"); return false; }
        server = HttpServer.create(new InetSocketAddress(bindAddress, port), 0);
        port = server.getAddress().getPort();
        server.createContext("/", this::handle);
        // 処理スレッドは固定数+順番待ちの上限つき。あふれた分は捨てる(待たせ続けない)
        server.setExecutor(new java.util.concurrent.ThreadPoolExecutor(8, 8, 60, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.ArrayBlockingQueue<>(512),
                r -> { Thread t = new Thread(r, "keiba-web"); t.setDaemon(true); return t; }, (r, e) -> { }));
        server.start();
        logger.accept("[keiba-web] http://" + bindAddress + ":" + port + "/ で起動しました");
        return true;
    }

    public synchronized void stop() { if (server != null) { server.stop(0); server = null; } Accounts.flushAllSessions(); }

    // ------------------------------------------------------------------ routing

    private void handle(HttpExchange ex) throws IOException {
        // 関所: BAN・アクセス回数・同時接続を、中身を読む前に調べる(いちばん安く断る)
        long gnow = System.currentTimeMillis();
        String gip = clientIp(ex);
        String gm = ex.getRequestMethod();
        Guard.Verdict gv = guard.check(gip, !(gm.equals("GET") || gm.equals("HEAD") || gm.equals("OPTIONS")), gnow);
        if (!gv.ok) { reject(ex, gv.status, gv.reason, gv.retryAfterSec); return; }
        if (!guard.acquire(gip)) { reject(ex, 429, "同時に送られたリクエストが多すぎます", 2); return; }
        if (gnow - lastPrune > 60_000L) { lastPrune = gnow; guard.prune(gnow, false); chatGuard.prune(gnow); griefGuard.prune(gnow); }
        try { handle0(ex, gip); } finally { guard.release(gip); }
    }

    private void reject(HttpExchange ex, int status, String msg, long retryAfterSec) throws IOException {
        try {
            ex.getResponseHeaders().add("Retry-After", String.valueOf(Math.max(1, retryAfterSec)));
            sendJson(ex, status, Json.map("ok", false, "error", msg, "retryAfterMs", retryAfterSec * 1000L));
        } finally { ex.close(); }
    }

    private void handle0(HttpExchange ex, String gip) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            boolean cors = applyCors(ex);
            if (method.equals("OPTIONS")) { ex.sendResponseHeaders(cors ? 204 : 403, -1); return; }
            if ((path.startsWith("/v/api/") || path.startsWith("/my/api/")) && !method.equals("GET") && Ops.frozen(System.currentTimeMillis())
                    && !path.matches("/(v|my)/api/(login|logout|register)")) {
                // 営業時間の外は、ゲームの操作を受け付けない(ログインなどだけできる)
                sendJson(ex, 503, Json.map("ok", false, "closed", true, "error", Ops.closedMessage(System.currentTimeMillis()))); return;
            }
            if (path.startsWith("/v/api/")) { viewerApi.handle(ex, path.substring(7)); return; }
            if (path.startsWith("/my/api/")) { myPage.handle(ex, path.substring(8)); return; }
            if (path.equals("/app")) { ex.getResponseHeaders().add("Location", "/app/"); ex.sendResponseHeaders(302, -1); ex.close(); return; }
            if (path.equals("/my")) { ex.getResponseHeaders().add("Location", "/my/"); ex.sendResponseHeaders(302, -1); ex.close(); return; }
            if (!path.startsWith("/api/")) {
                if (!method.equals("GET") && !method.equals("HEAD")) { send(ex, 405, "text/plain", "method not allowed"); return; }
                // 初回の ?token= はクッキーに入れてリダイレクト(URL からトークンを消す)
                String q = ex.getRequestURI().getRawQuery();
                if (q != null && q.startsWith("token=")) {
                    String t = java.net.URLDecoder.decode(q.substring(6).split("&")[0], StandardCharsets.UTF_8);
                    if (!authOk(t)) guard.tokenFailed(gip, System.currentTimeMillis());
                    if (authOk(t)) {
                        guard.tokenOk(gip);
                        ex.getResponseHeaders().add("Set-Cookie", "keiba_token=" + t + "; Path=/; HttpOnly; SameSite=Strict");
                        ex.getResponseHeaders().add("Location", "/");
                        ex.sendResponseHeaders(302, -1); ex.close(); return;
                    }
                }
                serveStatic(ex, path);
                return;
            }
            if (!authorized(ex)) {
                if (tokenPresented(ex)) guard.tokenFailed(gip, System.currentTimeMillis());   // トークンを付けて間違えた = 総当たりの疑い
                sendJson(ex, 401, Json.map("ok", false, "error", "認証が必要です")); return;
            }
            String body = "";
            if (method.equals("POST") || method.equals("PUT")) body = readBody(ex);
            Object res = route(method, path.substring(5), body, ex.getRequestURI().getRawQuery());
            if (res instanceof Raw raw) {
                ex.getResponseHeaders().add("Content-Disposition", "attachment; filename=\"" + raw.filename + "\"");
                send(ex, 200, raw.contentType, raw.body);
            } else sendJson(ex, 200, res);
        } catch (HttpError e) {
            sendJson(ex, e.status, Json.map("ok", false, "error", e.getMessage()));
        } catch (IllegalArgumentException | ClassCastException | NullPointerException e) {
            sendJson(ex, 400, Json.map("ok", false, "error", e.getMessage() == null ? e.toString() : e.getMessage()));
        } catch (Throwable e) {
            logger.accept("[keiba-web] error: " + e);
            sendJson(ex, 500, Json.map("ok", false, "error", "内部エラー: " + e));
        } finally {
            ex.close();
        }
    }

    /** JSON以外の応答(CSVのダウンロードなど)。 */
    static final class Raw {
        final String contentType, body, filename;
        Raw(String ct, String body, String filename) { this.contentType = ct; this.body = body; this.filename = filename; }
    }

    static final class HttpError extends RuntimeException {
        final int status;
        HttpError(int s, String m) { super(m); status = s; }
    }

    private boolean authOk(String t) {
        return t != null && MessageDigest.isEqual(t.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean tokenPresented(HttpExchange ex) {
        Headers h = ex.getRequestHeaders();
        String a = h.getFirst("Authorization");
        if ((a != null && a.startsWith("Bearer ") && a.length() > 7) || (h.getFirst("X-Token") != null && !h.getFirst("X-Token").isBlank())) return true;
        return false;   // クッキーは数えない(古いクッキーが残っているだけの管理者を、BANしてしまわないため)
    }

    private boolean authorized(HttpExchange ex) {
        Headers h = ex.getRequestHeaders();
        String a = h.getFirst("Authorization");
        if (a != null && a.startsWith("Bearer ") && authOk(a.substring(7).trim())) return true;
        if (authOk(h.getFirst("X-Token"))) return true;
        String c = h.getFirst("Cookie");
        if (c != null) for (String p : c.split(";")) {
            p = p.trim();
            if (p.startsWith("keiba_token=") && authOk(p.substring(12))) return true;
        }
        return false;
    }

    static String readBody(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BODY) throw new HttpError(413, "リクエストが大きすぎます");
            }
            return out.toString(StandardCharsets.UTF_8);
        }
    }

    private void serveStatic(HttpExchange ex, String path) throws IOException {
        if (path.equals("/") || path.isEmpty()) path = "/index.html";
        if (path.equals("/my/")) path = "/my/index.html";
        if (path.endsWith("/") && path.length() > 1) path = path + "index.html";
        if (path.contains("..") || path.contains("\\") || path.contains("//") || !path.matches("/[A-Za-z0-9_./-]+")) { send(ex, 404, "text/plain", "not found"); return; }
        StaticFile f = STATIC.get(path);
        if (f == null) {
            try (InputStream in = WebAdmin.class.getResourceAsStream("/web" + path)) {
                if (in == null) { send(ex, 404, "text/plain", "not found"); return; }
                f = new StaticFile(path, in.readAllBytes());
            }
            STATIC.put(path, f);
        }
        ex.getResponseHeaders().add("Content-Type", f.ct);
        // 毎回「変わっていないか」を確かめさせる(ETag が同じなら 304 で本文は送らない)。画像は1時間そのまま使わせる
        ex.getResponseHeaders().add("Cache-Control", path.startsWith("/docs/img/") ? "public, max-age=3600" : "no-cache");
        ex.getResponseHeaders().add("ETag", f.etag);
        String inm = ex.getRequestHeaders().getFirst("If-None-Match");
        if (f.etag.equals(inm)) { ex.sendResponseHeaders(304, -1); return; }
        if (ex.getRequestMethod().equals("HEAD")) { ex.sendResponseHeaders(200, -1); return; }
        byte[] b = f.raw;
        String ae = ex.getRequestHeaders().getFirst("Accept-Encoding");
        if (f.gz != null && ae != null && ae.contains("gzip")) { b = f.gz; ex.getResponseHeaders().add("Content-Encoding", "gzip"); }
        ex.getResponseHeaders().add("Vary", "Accept-Encoding");
        ex.sendResponseHeaders(200, b.length);
        ex.getResponseBody().write(b);
    }

    /** 画面のファイル(js・css・html・画像)。読み込みと圧縮は最初の1回だけ。 */
    private static final java.util.concurrent.ConcurrentHashMap<String, StaticFile> STATIC = new java.util.concurrent.ConcurrentHashMap<>();

    private static final class StaticFile {
        final byte[] raw; final byte[] gz; final String ct, etag;
        StaticFile(String path, byte[] raw) throws IOException {
            this.raw = raw;
            ct = path.endsWith(".html") ? "text/html; charset=utf-8" : path.endsWith(".js") ? "application/javascript; charset=utf-8"
                    : path.endsWith(".css") ? "text/css; charset=utf-8" : path.endsWith(".svg") ? "image/svg+xml"
                    : path.endsWith(".jpg") || path.endsWith(".jpeg") ? "image/jpeg" : path.endsWith(".png") ? "image/png" : path.endsWith(".webp") ? "image/webp" : "application/octet-stream";
            boolean text = ct.startsWith("text/") || ct.startsWith("application/javascript") || ct.equals("image/svg+xml");
            if (text && raw.length >= 512) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(raw.length / 3 + 64);
                try (java.util.zip.GZIPOutputStream z = new java.util.zip.GZIPOutputStream(bo)) { z.write(raw); }
                gz = bo.toByteArray();
            } else gz = null;
            etag = "\"" + Long.toHexString(java.util.Arrays.hashCode(raw) & 0xffffffffL) + "-" + Integer.toHexString(raw.length) + "\"";
        }
    }

    static void send(HttpExchange ex, int code, String ct, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", ct + "; charset=utf-8");
        ex.sendResponseHeaders(code, b.length);
        ex.getResponseBody().write(b);
    }

    static void sendJson(HttpExchange ex, int code, Object o) throws IOException {
        if (o instanceof Pre p) { p.send(ex, code); return; }
        send(ex, code, "application/json", Json.write(o));
    }

    /** 書き出し済みのJSON。みんなに同じ内容を返す応答(キャッシュ)は、1回だけ作って使い回す。gzip対応のブラウザには、圧縮済みも1回だけ作って使い回す。 */
    static final class Pre {
        final byte[] raw; private volatile byte[] gz;
        Pre(String json) { raw = json.getBytes(StandardCharsets.UTF_8); }
        void send(HttpExchange ex, int code) throws IOException {
            byte[] b = raw;
            String ae = ex.getRequestHeaders().getFirst("Accept-Encoding");
            if (raw.length >= 1024 && ae != null && ae.contains("gzip")) {
                byte[] g = gz;
                if (g == null) {
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(raw.length / 3 + 64);
                    try (java.util.zip.GZIPOutputStream z = new java.util.zip.GZIPOutputStream(bo)) { z.write(raw); }
                    gz = g = bo.toByteArray();
                }
                ex.getResponseHeaders().add("Content-Encoding", "gzip");
                ex.getResponseHeaders().add("Vary", "Accept-Encoding");
                b = g;
            }
            ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
            ex.sendResponseHeaders(code, b.length);
            ex.getResponseBody().write(b);
        }
    }

    // ------------------------------------------------------------------ API

    /** 汎用CRUDの対象。 */
    private interface Coll {
        List<String> ids();
        Map<String, Object> get(String id);
        void save(Map<String, Object> m);
        void delete(String id);
    }

    private Coll coll(String name) {
        switch (name) {
            case "races": return new Coll() {
                public List<String> ids() { return new ArrayList<>(new TreeSet<>(data.races.keySet())); }
                public Map<String, Object> get(String id) { RaceDef r = data.races.get(id); return r == null ? null : r.toMap(); }
                public void save(Map<String, Object> m) { data.saveRace(RaceDef.fromMap(m)); }
                public void delete(String id) { data.deleteRace(id); }
            };
            case "venues": return new Coll() {
                public List<String> ids() { return new ArrayList<>(new TreeSet<>(data.venues.keySet())); }
                public Map<String, Object> get(String id) { Venue v = data.venues.get(id); return v == null ? null : v.toMap(); }
                public void save(Map<String, Object> m) { data.saveVenue(Venue.fromMap(m)); }
                public void delete(String id) { data.deleteVenue(id); }
            };
            case "stallions": return new Coll() {
                public List<String> ids() { return new ArrayList<>(new TreeSet<>(data.stallions.keySet())); }
                public Map<String, Object> get(String id) { StallionDef s = data.stallions.get(id); return s == null ? null : s.toMap(); }
                public void save(Map<String, Object> m) { data.saveStallion(StallionDef.fromMap(m)); }
                public void delete(String id) { data.deleteStallion(id); }
            };
            case "cpu": return new Coll() {
                public List<String> ids() { return new ArrayList<>(new TreeSet<>(data.cpuHorses.keySet())); }
                public Map<String, Object> get(String id) { CpuHorseDef c = data.cpuHorses.get(id); return c == null ? null : c.toMap(); }
                public void save(Map<String, Object> m) { data.saveCpu(CpuHorseDef.fromMap(m)); }
                public void delete(String id) { data.deleteCpu(id); }
            };
            case "titles": return new Coll() {
                public List<String> ids() { return new ArrayList<>(new TreeSet<>(data.titles.keySet())); }
                public Map<String, Object> get(String id) { Titles.TitleDef t = data.titles.get(id); return t == null ? null : t.toMap(); }
                public void save(Map<String, Object> m) { data.saveTitle(Titles.TitleDef.fromMap(m)); }
                public void delete(String id) { data.deleteTitle(id); }
            };
            case "crowns": return new Coll() {
                public List<String> ids() { return new ArrayList<>(new TreeSet<>(data.crowns.keySet())); }
                public Map<String, Object> get(String id) { Titles.CrownDef c = data.crowns.get(id); return c == null ? null : c.toMap(); }
                public void save(Map<String, Object> m) { data.saveCrown(Titles.CrownDef.fromMap(m)); }
                public void delete(String id) { data.deleteCrown(id); }
            };
            case "skills": return new Coll() {
                public List<String> ids() { return new ArrayList<>(new TreeSet<>(data.skills.ids())); }
                public Map<String, Object> get(String id) { Skill s = data.skills.get(id); return s == null ? null : s.toMap(); }
                public void save(Map<String, Object> m) { data.saveSkill(Skill.fromMap(m)); }
                public void delete(String id) { data.deleteSkill(id); }
            };
            case "slots": return new Coll() {
                public List<String> ids() { return new ArrayList<>(new TreeSet<>(data.slots.keySet())); }
                public Map<String, Object> get(String id) { EventSlot e = data.slots.get(id); return e == null ? null : e.toMap(); }
                public void save(Map<String, Object> m) { data.saveSlot(EventSlot.fromMap(m)); }
                public void delete(String id) { data.deleteSlot(id); }
            };
            default: return null;
        }
    }

    private static final Set<String> ID_OK_CHARS = null;

    static void checkId(String id) {
        if (id == null || !id.matches("[A-Za-z0-9_.-]{1,64}")) throw new IllegalArgumentException("IDは英数字・_・-・. の1〜64文字にしてください");
    }

    @SuppressWarnings("unchecked")
    // ------------------------------------------------------------------ 荒らし対策・全体通知(管理画面)

    /** プレイヤー名(Minecraftのユーザー名)→UUID。マイページのアカウント、なければKPIの記録から探す。 */
    private String uuidByName(String name) {
        String u = accounts.uuidOfName(name);
        if (u != null) return u;
        for (String id : data.store.ids(Store.NS_KPI_USERS)) {
            Map<String, Object> d = data.store.getMap(Store.NS_KPI_USERS, id);
            if (d != null && name.equalsIgnoreCase(Json.str(d, "name", ""))) return id;
        }
        return null;
    }

    private Object guardApi(String method, String[] seg, Map<String, Object> in) {
        long now = System.currentTimeMillis();
        String act = seg.length > 1 ? seg[1] : "";
        if (method.equals("GET") && act.isEmpty())
            return Json.map("web", guard.snapshot(now), "chat", chatGuard.snapshot(now), "grief", griefGuard.snapshot(now), "moderation", moderation.snapshot(), "logFile", guardLog == null ? "" : guardLog.toString(), "trustProxy", trustProxy, "now", now);
        if (!method.equals("POST") && !method.equals("PUT")) throw new HttpError(405, "未対応の操作です");
        switch (act) {
            case "ban": {
                String key = Json.str(in, "key", "").trim();
                if (!Guard.validKey(key)) throw new IllegalArgumentException("IPアドレス(例 203.0.113.5)かIPv4の範囲(例 203.0.113.0/24)で入力してください");
                guard.ban(key, Math.max(0, Json.l(in, "minutes", 0)), Json.str(in, "reason", "管理者のBAN").trim(), false, now);
                return Json.map("ok", true);
            }
            case "unban": return Json.map("ok", guard.unban(Json.str(in, "key", "")));
            case "allow": {
                String key = Json.str(in, "key", "").trim();
                if (!Guard.validKey(key)) throw new IllegalArgumentException("IPアドレスかIPv4の範囲で入力してください");
                guard.allow(key); return Json.map("ok", true);
            }
            case "disallow": return Json.map("ok", guard.disallow(Json.str(in, "key", "")));
            case "words": {
                List<String> w = new ArrayList<>();
                for (Object o : Json.list(in, "words")) w.add(String.valueOf(o));
                chatGuard.setWords(w);
                return Json.map("ok", true, "count", chatGuard.words().size());
            }
            case "mute": {
                String name = Json.str(in, "name", "").trim();
                String uuid = uuidByName(name);
                if (uuid == null) throw new HttpError(404, "そのプレイヤーを知りません(一度ゲームに入った人だけ指定できます)");
                chatGuard.mute(uuid, name, Math.max(0, Json.l(in, "minutes", 30)), Json.str(in, "reason", "").trim(), "管理者", now);
                return Json.map("ok", true);
            }
            case "unmute": return Json.map("ok", chatGuard.unmute(Json.str(in, "uuid", "")));
            case "unlock": griefGuard.unlock(Json.str(in, "uuid", "")); return Json.map("ok", true);
            case "kick": case "ban-player": case "pardon": {
                String type = act.equals("ban-player") ? "ban" : act;
                long id = moderation.push(type, Json.str(in, "name", ""), Json.str(in, "reason", ""), now);
                return Json.map("ok", true, "id", id, "message", "ゲームのサーバーに依頼しました(1秒ほどで実行されます。ゲームを動かしていない環境では実行されません)");
            }
            default: throw new HttpError(404, "未対応の操作です");
        }
    }

    private Object broadcastApi(String method, String[] seg, Map<String, Object> in) {
        long now = System.currentTimeMillis();
        if (method.equals("GET")) return Json.map("items", broadcasts.all(), "kinds", Broadcasts.KINDS, "now", now);
        if (method.equals("POST") && seg.length == 1) {
            long id = broadcasts.post(Json.str(in, "kind", "info"), Json.str(in, "title", ""), Json.str(in, "text", ""), Math.max(0, Json.l(in, "hours", 24)), Json.b(in, "game", true), "管理者", now);
            data.kpi.log("broadcast", "", "管理者", null, 0, Json.str(in, "text", "").replaceAll("[\\p{Cntrl}]", " "), "web", now);
            return Json.map("ok", true, "id", id);
        }
        if (method.equals("DELETE") && seg.length == 2) {
            long id; try { id = Long.parseLong(seg[1]); } catch (NumberFormatException e) { throw new HttpError(404, "見つかりません"); }
            if (!broadcasts.delete(id)) throw new HttpError(404, "見つかりません");
            return Json.map("ok", true);
        }
        throw new HttpError(405, "未対応の操作です");
    }

    private Object route(String method, String path, String body, String query) {
        String[] seg = path.split("/");
        String head = seg[0];
        Map<String, Object> in = body.isBlank() ? new LinkedHashMap<>() : Json.parseObject(body);

        Coll c = coll(head);
        if (c != null) {
            if (seg.length == 1) {
                if (method.equals("GET")) {
                    List<Object> out = new ArrayList<>();
                    for (String id : c.ids()) out.add(c.get(id));
                    return Json.map("items", out);
                }
                if (method.equals("POST") || method.equals("PUT")) {
                    checkId(Json.str(in, "id", null));
                    c.save(in);
                    return Json.map("ok", true, "item", c.get(Json.str(in, "id", null)));
                }
            } else if (seg.length == 2) {
                String id = seg[1];
                if (method.equals("GET")) {
                    Map<String, Object> m = c.get(id);
                    if (m == null) throw new HttpError(404, "見つかりません: " + id);
                    return m;
                }
                if (method.equals("PUT") || method.equals("POST")) {
                    in.put("id", id);
                    checkId(id);
                    c.save(in);
                    return Json.map("ok", true, "item", c.get(id));
                }
                if (method.equals("DELETE")) {
                    if (c.get(id) == null) throw new HttpError(404, "見つかりません: " + id);
                    if (head.equals("venues") && !scheduler.activeOf(id).isEmpty()) throw new HttpError(409, "開催中のレースがあるため削除できません");
                    c.delete(id);
                    return Json.map("ok", true);
                }
            } else if (seg.length == 3 && head.equals("races") && seg[2].equals("preview") && method.equals("POST")) {
                RaceDef def = data.races.get(seg[1]);
                if (def == null) def = RaceDef.fromMap(in);
                return preview(def, Json.l(in, "seed", System.nanoTime()));
            }
            throw new HttpError(405, "未対応の操作です");
        }
        switch (head) {
            case "meta": return meta();
            case "skills-validate": return validateExpr(Json.str(in, "expr", ""));
            case "schedule": return schedule();
            case "timing": return timing(method, in);
            case "kpi": return kpiApi.handle(method, seg, in, query);
            case "race-ctl": return RaceCtlApi.handle(data, scheduler, method, seg, in, System.currentTimeMillis());
            case "race-results": return raceResults(seg, query);
            case "paper": return PaperApi.paper(data, seg, query);
            case "rivals": return PaperApi.rivals(data, query);
            case "ranks": return PaperApi.board(data, query, System.currentTimeMillis());
            case "guard": return guardApi(method, seg, in);
            case "broadcasts": return broadcastApi(method, seg, in);
            case "viewers": case "teams": case "clubs": case "news": case "ceremonies":
                return streamerAdmin.handle(method, seg, in, query, System.currentTimeMillis());
            case "venue-rotation": {
                Venue v = data.venues.get(Json.str(in, "venueId", ""));
                if (v == null) throw new HttpError(404, "競馬場がありません");
                List<String> rot = new ArrayList<>();
                for (Object o : Json.list(in, "rotation")) {
                    String id = String.valueOf(o);
                    if (!data.races.containsKey(id)) throw new IllegalArgumentException("存在しないレースID: " + id);
                    rot.add(id);
                }
                v.rotation = rot;
                data.saveVenue(v);
                scheduler.setCursor(v.id, 0);
                return Json.map("ok", true);
            }
            case "venue-from-template": {
                VenueTemplates.Template t = VenueTemplates.get(Json.str(in, "templateId", ""));
                if (t == null) throw new IllegalArgumentException("テンプレートがありません");
                String id = Json.str(in, "id", "");
                checkId(id);
                if (data.venues.containsKey(id)) throw new HttpError(409, "そのIDの競馬場は既にあります");
                Venue v = VenueTemplates.createVenue(t, id, Json.str(in, "name", t.name));
                v.rotation = DefaultRaces.defaultRotation(v, data.racesList());
                data.saveVenue(v);
                return Json.map("ok", true, "message", "競馬場データを作成しました。ワールドへの建設はゲーム内で /keiba venue generate " + id + " here を実行してください。", "item", v.toMap());
            }
            case "horses": {
                if (seg.length >= 2) {
                    if (method.equals("GET")) return players.horseDetail(seg[1]);
                    if (method.equals("PUT") || method.equals("POST")) return players.editHorse(seg[1], in);
                    if (method.equals("DELETE")) { players.deleteHorse(seg[1]); return Json.map("ok", true); }
                    throw new HttpError(405, "未対応の操作です");
                }
                String owner = queryParam(query, "owner");
                List<Object> out = new ArrayList<>();
                for (Horse h : owner == null ? data.allHorses() : data.horsesOf(owner)) {
                    out.add(Json.map("id", h.id, "name", h.name, "owner", h.ownerName, "ownerUuid", h.ownerUuid, "sex", h.sex.name(),
                            "wins", h.wins, "runs", h.runs, "g1Wins", h.g1Wins, "earnings", h.earnings, "retired", h.retired, "location", h.location.name(),
                            "temper", h.temper.label, "growth", h.growth.label, "hallOfFame", h.hallOfFameMs > 0));
                    if (out.size() >= 500) break;
                }
                return Json.map("items", out);
            }
            case "players": {
                if (seg.length == 1) return players.playerList();
                if (method.equals("GET")) return players.playerDetail(seg[1]);
                if (method.equals("PUT") || method.equals("POST")) return players.editPlayer(seg[1], in);
                throw new HttpError(405, "未対応の操作です");
            }
            case "tickets": {
                String pl = queryParam(query, "player");
                int lim = 200;
                try { String ls = queryParam(query, "limit"); if (ls != null) lim = Math.max(1, Math.min(1000, Integer.parseInt(ls))); } catch (NumberFormatException ignore) { }
                return players.ticketSummary(pl, lim);
            }
            case "rankings": {
                int lim = 20;
                try { String ls = queryParam(query, "limit"); if (ls != null) lim = Integer.parseInt(ls); } catch (NumberFormatException ignore) { }
                return players.rankings(lim);
            }
            case "hall-induct": return players.induct();
            case "accounts": {
                if (seg.length == 1) {
                    List<Object> out = new ArrayList<>();
                    for (String id : data.store.ids(Store.NS_ACCOUNTS)) {
                        Map<String, Object> m = data.store.getMap(Store.NS_ACCOUNTS, id);
                        if (m != null) out.add(Json.map("uuid", id, "name", Json.str(m, "name", ""), "createdMs", Json.l(m, "createdMs", 0), "changedMs", Json.l(m, "changedMs", 0)));
                    }
                    return Json.map("items", out);
                }
                if (method.equals("POST")) { // パスワードの再発行(アカウントが無ければ作成)。新しいパスワードはこの応答でだけ見られる
                    String uuid = seg[1];
                    String nm = Json.str(in, "name", "");
                    if (nm.isBlank()) nm = accounts.nameOf(uuid) != null ? accounts.nameOf(uuid) : Players.nameOf(data, uuid);
                    String pw = accounts.reset(uuid, nm, System.currentTimeMillis());
                    return Json.map("ok", true, "name", nm, "password", pw);
                }
                throw new HttpError(405, "未対応の操作です");
            }
            case "trade-settings":
                if (tradeApi.hub() == null) return TradeApi.settingsOn(data.store, method, seg, in);   // 取引機能が無効でも、設定は変えられる
                return tradeApi.admin(method, seg, in, query, System.currentTimeMillis());
            case "cpu-owners": case "farms": case "sale-venues": case "sales": case "market": case "seed-defaults": case "exchange": case "stocks": case "babel":
                return tradeApi.admin(method, seg, in, query, System.currentTimeMillis());
            case "black-items": case "black-feeds": case "black-passport": return BlackAdminApi.handle(data.store, tradeApi.hub() == null ? null : tradeApi.hub().black, method, seg, in);
            case "ops": return OpsApi.handle(data, tradeApi.hub(), method, seg, in, System.currentTimeMillis());
            case "job-fair": return JobsApi.adminFair(data, method, seg, in, System.currentTimeMillis());
            case "wild-points": return JobsApi.adminWild(data, method, seg, in, System.currentTimeMillis());
            case "bank": return BankApi.admin(data, method, seg, in, System.currentTimeMillis());
            case "gang": return GangApi.admin(data, method, seg, in, System.currentTimeMillis());
            case "userinfo": return UserInfoApi.handle(data, economy, tradeApi.hub(), method, seg, in, queryParam(query, "q"), System.currentTimeMillis());
            case "train-sites": return JobsApi.adminTrain(data, method, seg, in, System.currentTimeMillis());
            case "world-events": return WorldApi.admin(data, method, seg, in, System.currentTimeMillis());
            case "tipsters": return TipstersApi.admin(data, scheduler, method, seg, in, System.currentTimeMillis());
            case "backup": {   // バックアップの一覧・いますぐ保存・復元の予約・削除
                Backup bk = backup;
                if (bk == null) throw new HttpError(404, "バックアップは有効になっていません");
                long nowMs = System.currentTimeMillis();
                String act = seg.length > 1 ? seg[1] : "";
                if (method.equals("GET") && act.isEmpty()) return bk.status(nowMs);
                if (!method.equals("POST")) throw new HttpError(405, "未対応の操作です");
                switch (act) {
                    case "now": {
                        Backup.Info i = bk.snapshot("manual", nowMs);
                        if (i == null) throw new HttpError(500, "バックアップに失敗しました: " + bk.lastError());
                        return Json.map("ok", true, "item", i.toMap());
                    }
                    case "restore": {   // 次の起動で復元する予約。restart=true なら、そのまま停止して(自動で再起動する環境なら)すぐ戻す
                        String nm = Json.str(in, "name", "");
                        if (!bk.stageRestore(nm)) throw new HttpError(404, "そのバックアップはありません");
                        boolean rs = Json.b(in, "restart", false) && bk.restartRequest != null;
                        if (rs) bk.restartRequest.run();
                        return Json.map("ok", true, "staged", nm, "restarting", rs);
                    }
                    case "cancel": return Json.map("ok", bk.cancelRestore());
                    case "delete": {
                        if (!bk.delete(Json.str(in, "name", ""))) throw new HttpError(404, "そのバックアップはありません");
                        return Json.map("ok", true);
                    }
                    default: throw new HttpError(404, "未対応の操作です");
                }
            }
            case "docs":   // 管理ページ内のドキュメント(コマンド・画面・設定の使い方)
                if (!method.equals("GET")) throw new HttpError(405, "未対応の操作です");
                return AdminDocs.build(data);
            case "dummies": {   // ダミー馬(クラスごとの、出走馬が足りないときの穴埋め馬)
                String act = seg.length > 1 ? seg[1] : "";
                if (method.equals("GET")) {
                    String cq = queryParam(query, "cls");
                    if (!act.isEmpty() && !act.equals("list")) {   // dummies/<id>: 1頭の詳細
                        DummyHorse one = data.dummies.get(act);
                        if (one == null) throw new HttpError(404, "そのダミー馬はいません");
                        return one.toMap();
                    }
                    List<Object> items = new ArrayList<>();
                    List<DummyHorse> all = new ArrayList<>(data.dummies.values());
                    all.sort(Comparator.comparing((DummyHorse d) -> d.cls.ordinal()).thenComparing(d -> d.id));
                    for (DummyHorse d : all) if (cq == null || cq.isEmpty() || d.cls.name().equals(cq)) items.add(d.summary());
                    return Json.map("items", items, "classes", Dummies.stats(all), "enabled", Dummies.enabled());
                }
                if (!method.equals("POST")) throw new HttpError(405, "未対応の操作です");
                DummyHorse.Cls cls = DummyHorse.Cls.parse(Json.str(in, "cls", ""), null);
                switch (act) {
                    case "add": {   // 自動で作って足す
                        if (cls == null) throw new HttpError(400, "クラスを選んでください");
                        int n = Math.max(1, Math.min(500, Json.i(in, "count", 10)));
                        Set<String> used = new HashSet<>(); for (DummyHorse d : data.dummies.values()) used.add(d.name);
                        Rng rng = new Rng(System.nanoTime());
                        for (int i = 0; i < n; i++) data.saveDummy(Dummies.generate(cls, rng, data.skills, used, Dummies.nextId(data.dummies.values(), cls)));
                        return Json.map("ok", true, "added", n);
                    }
                    case "save": {   // 1頭を作る/直す
                        Map<String, Object> hm = Json.obj(in, "horse");
                        if (hm == null) throw new HttpError(400, "馬のデータがありません");
                        DummyHorse d = DummyHorse.fromMap(hm);
                        if (d.name == null || d.name.isBlank()) throw new HttpError(400, "名前を入れてください");
                        if (d.id == null || d.id.isBlank()) d.id = Dummies.nextId(data.dummies.values(), d.cls);
                        checkId(d.id);
                        for (int i = 0; i < 5; i++) d.stats.set(i, Math.max(1, Math.min(Stats.MAX, d.stats.get(i))));
                        data.saveDummy(d);
                        return Json.map("ok", true, "id", d.id);
                    }
                    case "delete": {   // 1頭 / クラスまるごと
                        if (Json.b(in, "all", false)) {
                            if (cls == null) throw new HttpError(400, "クラスを選んでください");
                            int n = 0;
                            for (DummyHorse d : new ArrayList<>(data.dummies.values())) if (d.cls == cls) { data.deleteDummy(d.id); n++; }
                            return Json.map("ok", true, "deleted", n);
                        }
                        String id = Json.str(in, "id", "");
                        if (!data.dummies.containsKey(id)) throw new HttpError(404, "そのダミー馬はいません");
                        data.deleteDummy(id);
                        return Json.map("ok", true, "deleted", 1);
                    }
                    case "reseed": {   // 事前データを入れ直す(replace=true なら全部消してから)
                        if (Json.b(in, "replace", false)) for (DummyHorse d : new ArrayList<>(data.dummies.values())) data.deleteDummy(d.id);
                        int n = Json.i(in, "perClass", TradeSettings.i("dummy.seedPerClass"));
                        return Json.map("ok", true, "added", data.seedDummies(Math.max(1, Math.min(1000, n))));
                    }
                    default: throw new HttpError(404, "未対応の操作です");
                }
            }
            case "race-coverage": {   // 出走できるレースの穴(年齢×勝ち数×性別ごとの出走可能レース数)
                int min = 3;
                List<RaceDef> rs = data.racesList();
                List<Object> rows = new ArrayList<>();
                for (RaceCoverage.Row r : RaceCoverage.analyze(rs, Training.CFG.yearMs)) rows.add(r.toMap());
                return Json.map("min", min, "rows", rows, "problems", RaceCoverage.problems(rs, Training.CFG.yearMs, min));
            }
            case "auto-races": {
                AutoRaces ar = autoRaces;
                long nowMs = System.currentTimeMillis();
                List<Object> openL = new ArrayList<>();
                if (ar != null) for (RaceInstance i : ar.openInstances()) {
                    RaceDef d = data.races.get(i.raceId);
                    openL.add(Json.map("id", i.id, "raceId", i.raceId, "name", d == null ? i.raceId : d.name, "closeMs", i.closeMs, "remainingMs", Math.max(0, i.closeMs - nowMs),
                            "players", i.playerEntryCount()));
                }
                return Json.map("running", ar != null, "open", openL, "results", new ArrayList<Object>(ar == null ? List.of() : ar.results(null, 50)), "now", nowMs);
            }
            case "life-sweep": {
                int n = Life.sweep(data, System.currentTimeMillis(), Training.CFG.yearMs, null);
                return Json.map("ok", true, "changed", n);
            }
            case "wallet": {
                String uuid = seg.length > 1 ? seg[1] : "";
                if (uuid.isEmpty()) throw new IllegalArgumentException("uuid が必要です");
                if (method.equals("POST") || method.equals("PUT")) {
                    if (in.containsKey("set")) {
                        long b = Json.l(in, "set", -1);
                        if (b < 0 || b > 1_000_000_000_000L) throw new IllegalArgumentException("金額が不正です");
                        economy.setBalance(uuid, b);
                    } else {
                        long amt = Json.l(in, "amount", 0);
                        if (amt <= 0 || amt > 1_000_000_000L) throw new IllegalArgumentException("金額が不正です");
                        economy.deposit(uuid, amt);
                    }
                }
                return Json.map("uuid", uuid, "balance", economy.balance(uuid));
            }
            default: throw new HttpError(404, "そのAPIはありません");
        }
    }

    /** 管理Webの「レース結果」: GET race-results(受付終了後のレース+選択肢) / race-results/search?… / race-results/detail/ID */
    private Object raceResults(String[] seg, String query) {
        if (seg.length == 1) return Json.map("closed", RaceResultsView.closed(data, scheduler), "options", RaceResultsView.options(data, data.kpi), "now", System.currentTimeMillis());
        if (seg[1].equals("search")) {
            int lim = 100;
            try { String ls = queryParam(query, "limit"); if (ls != null) lim = Integer.parseInt(ls); } catch (NumberFormatException ignore) { }
            return RaceResultsView.search(data.kpi, RaceResultsView.Filter.of(queryParam(query, "from"), queryParam(query, "to"), queryParam(query, "name"), queryParam(query, "grade"),
                    queryParam(query, "venue"), queryParam(query, "horse"), queryParam(query, "auto"), lim));
        }
        if (seg[1].equals("bets") && seg.length > 2) return BetHistory.ofRace(data, scheduler, seg[2], System.currentTimeMillis());
        if (seg[1].equals("detail") && seg.length > 2) {
            Map<String, Object> d = data.kpi.raceDetail(seg[2]);
            if (d == null) throw new HttpError(404, "そのレースの記録はありません(保存件数を超えて削除された可能性があります)");
            return d;
        }
        throw new HttpError(404, "見つかりません");
    }

    private static String queryParam(String q, String key) {
        if (q == null) return null;
        for (String p : q.split("&")) {
            int i = p.indexOf('=');
            if (i > 0 && p.substring(0, i).equals(key)) return java.net.URLDecoder.decode(p.substring(i + 1), StandardCharsets.UTF_8);
        }
        return null;
    }

    private Map<String, Object> validateExpr(String expr) {
        Expr.compile(expr); // 構文エラーは IllegalArgumentException → 400
        return Json.map("ok", true);
    }

    private static List<Object> names(Enum<?>[] vals) {
        List<Object> l = new ArrayList<>();
        for (Enum<?> e : vals) l.add(e.name());
        return l;
    }

    private static final Map<String, String> VAR_DESC = new LinkedHashMap<>();
    static {
        String[][] d = {
            {"phase", "フェーズ 0序盤/1中盤/2終盤/3ラストスパート"}, {"distance", "走った距離[m]"}, {"remain_distance", "残り距離[m]"},
            {"distance_rate", "進行率 0〜1"}, {"order", "現在の順位(1始まり)"}, {"order_rate", "順位の割合 0〜1(先頭が小さい)"},
            {"corner", "いるコーナー番号(0=直線)"}, {"is_last_straight", "最後の直線か"}, {"slope", "勾配[%]"}, {"hp_rate", "スタミナ残量 0〜1"},
            {"running_style", "脚質 NIGE/SENKO/SASHI/OIKOMI"}, {"surface", "TURF/DIRT"}, {"weather", "天候"}, {"ground", "馬場状態"},
            {"is_blocked", "前が詰まっているか"}, {"is_kakari", "かかり中か"}, {"field_size", "出走頭数"}, {"distance_type", "距離区分"},
            {"lane", "内ラチからの距離[m]"}, {"front_gap", "前の馬との差[m]"}, {"behind_gap", "後ろの馬との差[m]"}, {"is_spurt", "スパート中か"},
            {"course_distance", "レース距離[m]"}, {"speed_rank", "能力順位"}, {"time", "経過時間[s]"}, {"random_in_phase", "フェーズごとの乱数 0〜1"},
            {"is_straight", "直線か"}, {"up_slope", "上り坂か"}, {"down_slope", "下り坂か"}, {"is_overtaking", "追い抜き中か"}};
        for (String[] x : d) VAR_DESC.put(x[0], x[1]);
    }

    private Object meta() {
        List<Object> vars = new ArrayList<>();
        for (String v : Expr.VARS) vars.add(Json.map("name", v, "desc", VAR_DESC.getOrDefault(v, "")));
        List<Object> tpl = new ArrayList<>();
        for (VenueTemplates.Template t : VenueTemplates.all().values())
            tpl.add(Json.map("id", t.id, "name", t.name, "region", t.region, "type", t.type.name(), "note", t.note,
                    "turf", t.turf != null ? Math.round(t.turf.loopLength()) : 0, "dirt", t.dirt != null ? Math.round(t.dirt.loopLength()) : 0));
        List<Object> consts = new ArrayList<>();
        for (String s : new String[]{"NIGE", "SENKO", "SASHI", "OIKOMI", "TURF", "DIRT", "SUNNY", "CLOUDY", "RAIN", "SNOW", "GOOD", "YIELDING", "SOFT", "HEAVY"}) consts.add(s);
        List<Object> raceIds = new ArrayList<>(new TreeSet<>(data.races.keySet()));
        List<Object> skillIds = new ArrayList<>(new TreeSet<>(data.skills.ids()));
        return Json.map("grades", names(Enums.Grade.values()), "surfaces", names(Enums.Surface.values()), "ageRules", names(Enums.AgeRule.values()),
                "venueTypes", names(RaceDef.VenueType.values()), "sexRules", names(RaceDef.SexRule.values()), "styles", names(Enums.Style.values()),
                "aptGrades", names(Enums.Apt.values()), "sexes", names(Enums.Sex.values()), "weathers", names(Enums.Weather.values()), "grounds", names(Enums.Ground.values()),
                "rarities", names(Skill.Rarity.values()), "effectTypes", names(Skill.EffectType.values()), "targetKinds", names(Skill.TargetKind.values()),
                "titleKinds", names(Titles.TitleDef.Kind.values()), "tempers", names(Enums.Temper.values()), "growths", names(Enums.Growth.values()),
                "facilities", names(Farm.Facility.values()),
                "exprVars", vars, "exprConstants", consts, "templates", tpl, "raceIds", raceIds, "skillIds", skillIds);
    }

    private Object schedule() {
        List<Object> venues = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Venue v : data.venues.values()) {
            List<Object> act = new ArrayList<>();
            for (RaceInstance i : scheduler.activeOf(v.id)) {
                RaceDef d = data.races.get(i.raceId);
                act.add(Json.map("id", i.id, "raceId", i.raceId, "name", d == null ? i.raceId : d.name, "state", i.state.name(), "stateLabel", i.state.label,
                        "remainingMs", scheduler.remaining(i, now), "players", i.playerEntryCount(), "entries", i.entries.size()));
            }
            venues.add(Json.map("id", v.id, "name", v.name, "type", v.type.name(), "enabled", v.enabled, "rotation", new ArrayList<Object>(v.rotation),
                    "cursor", scheduler.cursorOf(v.id), "generated", v.origin != null && v.origin.length == 3 && !v.spots.isEmpty(), "active", act));
        }
        return Json.map("venues", venues, "now", now);
    }

    private static final String[][] TIMING_KEYS = {{"registration", "race.registrationSec"}, {"prep", "race.prepSec"}, {"transfer", "race.transferSec"}, {"stable", "race.stableSec"},
            {"paddock", "race.paddockSec"}, {"gate", "race.gateSec"}, {"result", "race.resultSec"}, {"back", "race.backSec"},
            {"betOpenDelay", "race.betOpenDelaySec"}, {"betCloseLead", "race.betCloseLeadSec"}, {"lookAhead", "race.lookAhead"}};

    /** 進行の時間。値は「取引の設定」(race.*)に保存され、再起動しても残る。 */
    private Object timing(String method, Map<String, Object> in) {
        Scheduler.Timing t = scheduler.timing;
        if (method.equals("PUT") || method.equals("POST")) {
            for (String[] kv : TIMING_KEYS) if (in.containsKey(kv[0])) {
                double v = Json.l(in, kv[0], 0);
                TradeSettings.Def d = TradeSettings.def(kv[1]);
                if (v < d.min || v > d.max) throw new IllegalArgumentException(d.label + " は" + (long) d.min + "〜" + (long) d.max + "で指定してください");
            }
            Map<String, Object> cur = timingView(t);
            for (String[] kv : TIMING_KEYS) {
                if (!in.containsKey(kv[0])) continue;
                long v = Json.l(in, kv[0], 0);
                if (!TradeSettings.isSet(kv[1]) && v == Json.l(cur, kv[0], -1)) continue;   // 変えていない項目は、設定ファイルの値のまま
                TradeSettings.set(kv[1], v);
            }
            if (tradeHub() != null) tradeHub().saveSettings();
            if (in.containsKey("registration")) t.registration = TradeSettings.l("race.registrationSec") * 1000L;
            if (in.containsKey("prep")) t.prep = TradeSettings.l("race.prepSec") * 1000L;
            if (in.containsKey("transfer")) t.transfer = TradeSettings.l("race.transferSec") * 1000L;
            if (in.containsKey("stable")) t.stable = TradeSettings.l("race.stableSec") * 1000L;
            if (in.containsKey("paddock")) t.paddock = TradeSettings.l("race.paddockSec") * 1000L;
            if (in.containsKey("gate")) t.gate = TradeSettings.l("race.gateSec") * 1000L;
            if (in.containsKey("result")) t.result = TradeSettings.l("race.resultSec") * 1000L;
            if (in.containsKey("back")) t.back = TradeSettings.l("race.backSec") * 1000L;
            if (in.containsKey("lookAhead")) scheduler.lookAhead = TradeSettings.i("race.lookAhead");
        }
        return timingView(t);
    }

    private Map<String, Object> timingView(Scheduler.Timing t) {
        return Json.map("registration", t.registration / 1000, "prep", t.prep / 1000, "transfer", t.transfer / 1000, "stable", t.stable / 1000,
                "paddock", t.paddock / 1000, "gate", t.gate / 1000, "result", t.result / 1000, "back", t.back / 1000,
                "betOpenDelay", TradeSettings.l("race.betOpenDelaySec"), "betCloseLead", TradeSettings.l("race.betCloseLeadSec"), "lookAhead", scheduler.lookAhead);
    }

    private static long sec(Map<String, Object> in, String k, long curMs) {
        if (!in.containsKey(k)) return curMs;
        long s = Json.l(in, k, curMs / 1000);
        if (s < 1 || s > 24 * 3600) throw new IllegalArgumentException(k + " は1〜86400秒で指定してください");
        return s * 1000;
    }

    /** レース定義の動作確認: COM馬だけで1回走らせて着順を返す。 */
    private Object preview(RaceDef def, long seed) {
        String err = def.validate();
        if (err != null) throw new IllegalArgumentException(err);
        Venue v = data.defaultVenueFor(def.venueType);
        if (v == null || !v.has(def.surface)) {
            v = null;
            for (Venue x : data.venues.values()) if (x.has(def.surface)) { v = x; break; }
        }
        CourseLayout course = v != null ? v.course(def.surface) : VenueTemplates.get("tokyo").turf;
        RaceSpec spec = new RaceSpec();
        spec.course = course; spec.distance = def.distance; spec.seed = seed;
        spec.ground = Enums.Ground.GOOD; spec.weather = Enums.Weather.SUNNY;
        Rng rng = new Rng(seed);
        Set<String> used = new HashSet<>();
        List<Entrant> field = new ArrayList<>();
        for (int i = 0; i < def.maxField; i++) {
            Entrant e = ComHorses.generate(def, def.surface, def.distance, rng, data.skills, used);
            e.number = i + 1; e.gate = RaceFactory.gateOf(e.number, def.maxField);
            field.add(e);
        }
        RaceResult r = RaceSimulator.run(spec, field, data.skills);
        List<Object> order = new ArrayList<>();
        for (int k = 0; k < r.order.length; k++) {
            Entrant e = field.get(r.order[k]);
            order.add(Json.map("rank", k + 1, "number", e.number, "name", e.name, "style", e.style.name(),
                    "time", r.finishTime[r.order[k]] * RaceResult.timeScale()));
        }
        return Json.map("ok", true, "order", order, "winnerTime", r.winnerTime() * RaceResult.timeScale(), "courseName", course.name);
    }
}
