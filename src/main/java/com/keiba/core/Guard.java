package com.keiba.core;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Webの攻撃対策(アプリ側)。DoS・総当たり・大量登録を「安く」断るための関所。
 *  - IPごとのアクセス回数の上限(閲覧と操作を別々に)、上限超えを繰り返したら自動で一時BAN、桁違いの大量アクセスは即BAN
 *  - IPごとの同時リクエスト数の上限(Slowloris対策)
 *  - ログインの総当たり(マイページ・視聴者・管理トークン)のIP単位の失敗回数 → 一時BAN
 *  - 手動のBAN/許可リスト(IPv4はCIDR可。例 203.0.113.0/24)。BANは期限つき(0=ずっと)
 *  - BANしたら guard.log に1行書く(AlmaLinuxの fail2ban が読んで、ファイアウォールでも止められる)
 * 数値は TradeSettings の guard.* (管理画面の「荒らし対策」タブで変更)。
 * これだけでは「回線を埋め尽くす」大規模DDoSは防げない(アプリに届く前に回線がいっぱいになる)。docs/ALMALINUX.md の
 * ファイアウォール/リバースプロキシ/上流の防御と組み合わせて使う。
 */
public final class Guard {
    private static final String META = "guard";

    public static final class Verdict {
        public final boolean ok; public final int status; public final String reason; public final long retryAfterSec;
        Verdict(boolean ok, int status, String reason, long retry) { this.ok = ok; this.status = status; this.reason = reason; this.retryAfterSec = retry; }
        static final Verdict OK = new Verdict(true, 200, "", 0);
    }

    private static final class Win { long start; int gets, posts; boolean struck; }
    private static final class Ban { String key, reason; long untilMs, atMs; boolean auto; }

    private final Store store;
    private final Map<String, Win> wins = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> conns = new ConcurrentHashMap<>();
    private final Map<String, long[]> strikes = new ConcurrentHashMap<>();     // ip -> {回数, 最初のms}
    private final Map<String, long[]> loginFails = new ConcurrentHashMap<>();
    private final Map<String, long[]> tokenFails = new ConcurrentHashMap<>();
    private final List<Ban> bans = new ArrayList<>();      // 手動(永続)と自動(メモリ)。bans のロックで守る
    private final List<String> allow = new ArrayList<>();
    private final ArrayDeque<String[]> events = new ArrayDeque<>();
    private volatile Consumer<String> logSink = s -> {};
    private final java.util.concurrent.atomic.AtomicLong blocked = new java.util.concurrent.atomic.AtomicLong(), banned = new java.util.concurrent.atomic.AtomicLong();

    public Guard(Store store) { this.store = store; load(); }

    /** 書き出し先(guard.log)。BANしたときの1行だけが入る。 */
    public void setLogSink(Consumer<String> sink) { this.logSink = sink == null ? s -> {} : sink; }

    // ------------------------------------------------------------------ 判定

    public static boolean enabled() { return TradeSettings.i("guard.enabled") == 1; }

    /** リクエストを受けるか。post=操作(POST/PUT/DELETE)。 */
    public Verdict check(String ip, boolean post, long now) {
        if (!enabled() || ip == null || ip.isEmpty() || isLocal(ip) || isAllowed(ip)) return Verdict.OK;
        Ban b = banOf(ip, now);
        if (b != null) { blocked.incrementAndGet(); return new Verdict(false, 403, "このアドレスからのアクセスは制限されています", b.untilMs == 0 ? 3600 : Math.max(1, (b.untilMs - now) / 1000)); }
        long windowMs = TradeSettings.l("guard.windowSec") * 1000L;
        int getMax = TradeSettings.i("guard.getPerWindow"), postMax = TradeSettings.i("guard.postPerWindow");
        Win w = wins.computeIfAbsent(ip, k -> new Win());
        boolean over, flood;
        long retry;
        synchronized (w) {
            if (now - w.start >= windowMs || now < w.start) { w.start = now; w.gets = 0; w.posts = 0; w.struck = false; }
            if (post) w.posts++; else w.gets++;
            double ff = TradeSettings.get("guard.floodFactor");
            over = w.gets > getMax || w.posts > postMax;
            flood = w.gets > getMax * ff || w.posts > postMax * ff;
            retry = Math.max(1, (w.start + windowMs - now + 999) / 1000);
            if (over && !w.struck) { w.struck = true; if (addStrike(ip, now)) flood = true; }
        }
        if (flood) { ban(ip, TradeSettings.l("guard.banMin"), "flood", true, now); blocked.incrementAndGet(); return new Verdict(false, 403, "アクセスが多すぎるため制限しました", TradeSettings.l("guard.banMin") * 60); }
        if (over) { blocked.incrementAndGet(); return new Verdict(false, 429, "アクセスが多すぎます。少し待ってからやり直してください", retry); }
        if (wins.size() > TradeSettings.i("guard.maxTracked")) prune(now, true);
        return Verdict.OK;
    }

    /** 上限超えを1回数える。回数がたまったら true(=BANしてほしい)。 */
    private boolean addStrike(String ip, long now) {
        long[] s = strikes.computeIfAbsent(ip, k -> new long[]{0, now});
        synchronized (s) {
            if (now - s[1] > TradeSettings.l("guard.strikeWindowMin") * 60_000L) { s[0] = 0; s[1] = now; }
            s[0]++;
            return s[0] >= TradeSettings.i("guard.strikeLimit");
        }
    }

    /** 同時に処理中のリクエストを数える。false なら断る(終わったら必ず release)。 */
    public boolean acquire(String ip) {
        if (!enabled() || ip == null || isLocal(ip)) return true;
        AtomicInteger c = conns.computeIfAbsent(ip, k -> new AtomicInteger());
        if (c.incrementAndGet() > TradeSettings.i("guard.connPerIp") && !isAllowed(ip)) { c.decrementAndGet(); blocked.incrementAndGet(); return false; }
        return true;
    }
    public void release(String ip) {
        if (!enabled() || ip == null || isLocal(ip)) return;
        AtomicInteger c = conns.get(ip);
        if (c != null && c.decrementAndGet() <= 0) conns.remove(ip, c);
    }

    // ------------------------------------------------------------------ ログイン失敗

    /** マイページ・視聴者ページのログイン失敗。上限を超えたら一時BAN。 */
    public void loginFailed(String ip, long now) { fail(loginFails, ip, now, TradeSettings.i("guard.loginFailPerIp"), TradeSettings.l("guard.loginLockMin"), "login-bruteforce"); }
    public void loginOk(String ip) { if (ip != null) loginFails.remove(ip); }
    /** 管理トークンの間違い。 */
    public void tokenFailed(String ip, long now) { fail(tokenFails, ip, now, TradeSettings.i("guard.adminTokenFailPerIp"), TradeSettings.l("guard.adminLockMin"), "admin-token-bruteforce"); }
    public void tokenOk(String ip) { if (ip != null) tokenFails.remove(ip); }

    private void fail(Map<String, long[]> m, String ip, long now, int limit, long banMin, String why) {
        if (!enabled() || ip == null || isLocal(ip) || isAllowed(ip)) return;
        long[] f = m.computeIfAbsent(ip, k -> new long[]{0, now});
        boolean trip;
        synchronized (f) {
            if (now - f[1] > TradeSettings.l("guard.strikeWindowMin") * 60_000L) { f[0] = 0; f[1] = now; }
            f[0]++;
            trip = f[0] >= limit;
            if (trip) f[0] = 0;
        }
        if (trip) ban(ip, banMin, why, true, now);
    }

    // ------------------------------------------------------------------ BAN・許可

    /** minutes=0 は期限なし(手動のみ)。自動BANは必ず期限つき。 */
    public void ban(String key, long minutes, String reason, boolean auto, long now) {
        final String k = key.trim();
        synchronized (bans) {
            bans.removeIf(b -> b.key.equals(k));
            Ban b = new Ban(); b.key = k; b.reason = reason == null ? "" : reason; b.auto = auto; b.atMs = now; b.untilMs = minutes <= 0 ? 0 : now + minutes * 60_000L;
            bans.add(b);
            if (!auto) save();
        }
        banned.incrementAndGet();
        event(now, k, "BAN " + reason + (minutes > 0 ? " " + minutes + "分" : " 永続"));
        logSink.accept(stamp(now) + (k.contains("/") ? " KEIBA-GUARD RANGE ip=" : " KEIBA-GUARD BAN ip=") + k + " min=" + minutes + " reason=" + reason.replaceAll("\\s+", "_"));
    }
    public boolean unban(String key) {
        boolean r;
        synchronized (bans) { r = bans.removeIf(b -> b.key.equals(key.trim())); if (r) save(); }
        loginFails.remove(key); tokenFails.remove(key); strikes.remove(key); wins.remove(key);
        return r;
    }

    public void allow(String key) { synchronized (bans) { String k = key.trim(); if (!allow.contains(k)) allow.add(k); save(); } }
    public boolean disallow(String key) { synchronized (bans) { boolean r = allow.remove(key.trim()); if (r) save(); return r; } }

    private Ban banOf(String ip, long now) {
        synchronized (bans) {
            for (Iterator<Ban> it = bans.iterator(); it.hasNext(); ) {
                Ban b = it.next();
                if (b.untilMs != 0 && b.untilMs <= now) { it.remove(); continue; }
                if (matches(b.key, ip)) return b;
            }
        }
        return null;
    }
    public boolean isBanned(String ip, long now) { return banOf(ip, now) != null; }

    public boolean isAllowed(String ip) {
        synchronized (bans) { for (String a : allow) if (matches(a, ip)) return true; }
        return false;
    }

    static boolean isLocal(String ip) { return ip.equals("127.0.0.1") || ip.equals("0:0:0:0:0:0:0:1") || ip.equals("::1"); }

    /** IPアドレス(またはIPv4のCIDR)として正しい形か。管理画面の入力チェック用。 */
    public static boolean validKey(String k) {
        if (k == null) return false;
        k = k.trim();
        if (k.matches("(\\d{1,3})(\\.\\d{1,3}){3}(/\\d{1,2})?")) {
            String[] p = k.split("[./]");
            for (int i = 0; i < 4; i++) if (Integer.parseInt(p[i]) > 255) return false;
            return p.length < 5 || Integer.parseInt(p[4]) <= 32;
        }
        return k.matches("[0-9a-fA-F:]{2,45}") && k.contains(":");
    }

    /** key は IP か IPv4 CIDR。IPv6 は完全一致のみ。 */
    static boolean matches(String key, String ip) {
        if (key.equals(ip)) return true;
        int slash = key.indexOf('/');
        if (slash < 0 || key.indexOf(':') >= 0) return false;
        long net = v4(key.substring(0, slash)), addr = v4(ip);
        if (net < 0 || addr < 0) return false;
        int bits = Integer.parseInt(key.substring(slash + 1));
        long mask = bits == 0 ? 0 : (0xFFFFFFFFL << (32 - bits)) & 0xFFFFFFFFL;
        return (net & mask) == (addr & mask);
    }
    private static long v4(String s) {
        String[] p = s.split("\\.");
        if (p.length != 4) return -1;
        long r = 0;
        try { for (String x : p) { int v = Integer.parseInt(x); if (v < 0 || v > 255) return -1; r = r << 8 | v; } } catch (NumberFormatException e) { return -1; }
        return r;
    }

    // ------------------------------------------------------------------ 保守・表示

    /** 古い記録を捨てる(1分おきなどに呼ぶ)。force=メモリ攻撃への対策で、古いものを積極的に捨てる。 */
    public void prune(long now, boolean force) {
        long win = TradeSettings.l("guard.windowSec") * 1000L;
        wins.entrySet().removeIf(e -> now - e.getValue().start > (force ? win : win * 6));
        long keep = TradeSettings.l("guard.strikeWindowMin") * 60_000L;
        strikes.entrySet().removeIf(e -> now - e.getValue()[1] > keep);
        loginFails.entrySet().removeIf(e -> now - e.getValue()[1] > keep);
        tokenFails.entrySet().removeIf(e -> now - e.getValue()[1] > keep);
        synchronized (bans) { bans.removeIf(b -> b.untilMs != 0 && b.untilMs <= now); }
        int max = TradeSettings.i("guard.maxTracked");
        if (wins.size() > max) wins.clear();
        if (strikes.size() > max) strikes.clear();
        if (loginFails.size() > max) loginFails.clear();
        if (tokenFails.size() > max) tokenFails.clear();
    }

    public int tracked() { return wins.size(); }

    private void event(long now, String ip, String what) {
        synchronized (events) { events.addFirst(new String[]{String.valueOf(now), ip, what}); while (events.size() > 200) events.removeLast(); }
    }

    public Map<String, Object> snapshot(long now) {
        List<Object> bl = new ArrayList<>();
        synchronized (bans) {
            for (Ban b : bans) if (b.untilMs == 0 || b.untilMs > now)
                bl.add(Json.map("key", b.key, "reason", b.reason, "auto", b.auto, "atMs", b.atMs, "untilMs", b.untilMs));
        }
        List<Object> al; synchronized (bans) { al = new ArrayList<>(allow); }
        List<Object> ev = new ArrayList<>();
        synchronized (events) { for (String[] e : events) ev.add(Json.map("ms", Long.parseLong(e[0]), "ip", e[1], "what", e[2])); }
        return Json.map("enabled", enabled(), "bans", bl, "allow", al, "events", ev, "blocked", blocked.get(), "banned", banned.get(), "tracked", wins.size());
    }

    private static final DateTimeFormatter TS = DateTimeFormatter.ISO_OFFSET_DATE_TIME;
    static String stamp(long now) { return OffsetDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), java.time.ZoneId.systemDefault()).withNano(0).format(TS); }

    private void load() {
        Map<String, Object> m = store.getMap(Store.NS_META, META);
        if (m == null) return;
        for (Object o : Json.list(m, "bans")) {
            Map<String, Object> b = Json.obj0(o);
            Ban x = new Ban(); x.key = Json.str(b, "key", ""); x.reason = Json.str(b, "reason", ""); x.untilMs = Json.l(b, "untilMs", 0); x.atMs = Json.l(b, "atMs", 0);
            if (!x.key.isEmpty()) bans.add(x);
        }
        for (Object o : Json.list(m, "allow")) allow.add(String.valueOf(o));
    }

    /** bans のロックの中で呼ぶ。手動BANと許可リストだけ保存する(自動BANは再起動で消える)。 */
    private void save() {
        List<Object> bl = new ArrayList<>();
        for (Ban b : bans) if (!b.auto) bl.add(Json.map("key", b.key, "reason", b.reason, "atMs", b.atMs, "untilMs", b.untilMs));
        store.putMap(Store.NS_META, META, Json.map("bans", bl, "allow", new ArrayList<>(allow)));
    }
}
