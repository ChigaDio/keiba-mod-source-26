package com.keiba.web;

import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.regex.*;

/**
 * 負荷計測用クライアント(テスト用)。視聴者N人とプレイヤーM人が、実際の画面と同じ間隔でHTTPを叩く。
 * 使い方: java -cp ... com.keiba.web.LoadClient <dir> <viewers> <players> <seconds> [login]
 *   dir: LoadServer のデータdir(ready.txt と players.txt を読む)
 *   login を付けると、最初に全員が一斉にログインする場面(PBKDF2)も測る。付けないときは、ログイン済み(トークン保存済み)で始める。
 * 視聴者の画面の分け方(10人に: ホーム6・レース画面3・株1)と更新間隔は、client/src/viewer.jsx と stocks.js から。
 */
public final class LoadClient {
    static final class Stat {
        final long[] v = new long[400_000]; int n; int err, timeout, rate;
        synchronized void add(long ns) { if (n < v.length) v[n++] = ns; }
    }
    static final ConcurrentHashMap<String, Stat> STATS = new ConcurrentHashMap<>();
    static HttpClient http;
    static String base;
    static final AtomicLong total = new AtomicLong();

    static String ip(int i) { return "10." + ((i >> 16) & 255) + "." + ((i >> 8) & 255) + "." + (i & 255); }

    static String call(String label, String method, String path, String body, Map<String, String> hdr) {
        Stat st = STATS.computeIfAbsent(label, k -> new Stat());
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(15));
        for (Map.Entry<String, String> e : hdr.entrySet()) b.header(e.getKey(), e.getValue());
        if (body != null) b.header("Content-Type", "application/json");
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        long t0 = System.nanoTime();
        try {
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            long d = System.nanoTime() - t0;
            total.incrementAndGet();
            synchronized (st) { if (r.statusCode() == 429) st.rate++; else if (r.statusCode() >= 400 && !(r.statusCode() == 409 || r.statusCode() == 404)) st.err++; }
            st.add(d);
            return r.body();
        } catch (java.net.http.HttpTimeoutException e) { synchronized (st) { st.timeout++; } return null; }
        catch (Exception e) { synchronized (st) { st.err++; } return null; }
    }

    static final Pattern INST = Pattern.compile("\"instance\":\"([^\"]+)\"");
    static final Pattern STK = Pattern.compile("\"id\":\"(s[^\"]+)\"");
    static volatile String instId = "", stockId = "";

    static void sleepTo(long dueNs) throws InterruptedException { long w = dueNs - System.nanoTime(); if (w > 0) Thread.sleep(w / 1_000_000L, (int) (w % 1_000_000L)); }

    /** 1人ぶんの画面。周期(ms)ごとにリクエストを出す。 */
    static final class Job { final String label, method, path; final long every; long next; final boolean viaRace; Job(String l, String m, String p, long e, long first) { label = l; method = m; path = p; every = e; next = first; viaRace = false; } }

    public static void main(String[] a) throws Exception {
        Path dir = Paths.get(a[0]);
        int viewers = Integer.parseInt(a[1]), players = Integer.parseInt(a[2]), seconds = Integer.parseInt(a[3]);
        boolean loginStorm = a.length > 4 && a[4].equals("login");
        int port = Integer.parseInt(Files.readString(dir.resolve("ready.txt")).trim());
        base = "http://127.0.0.1:" + port;
        List<String[]> pl = new ArrayList<>();
        for (String l : Files.readAllLines(dir.resolve("players.txt"))) if (!l.isBlank()) pl.add(l.split("\t"));
        http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(10)).executor(Executors.newVirtualThreadPerTaskExecutor()).build();
        ExecutorService ex = Executors.newVirtualThreadPerTaskExecutor();
        String[] vtok = new String[viewers];
        // ---- ログイン
        long L0 = System.nanoTime();
        CountDownLatch lg = new CountDownLatch(viewers + Math.min(players, pl.size()));
        String[] ptok = new String[players];
        for (int i = 0; i < viewers; i++) { final int k = i; ex.submit(() -> {
            try { if (loginStorm) Thread.sleep(ThreadLocalRandom.current().nextInt(20_000));
                  else Thread.sleep(k * 25L);   // ログイン済み扱いでも、最初のトークン取得は分けて行う(測定からは外す)
                  Map<String, String> h = Map.of("X-Requested-With", "keiba", "X-Forwarded-For", ip(k + 1));
                  for (int tries = 0; tries < 40 && vtok[k] == null; tries++) {   // 画面側と同じく、断られたら数秒後に入り直す
                      String r = call(loginStorm ? "POST v/login(PBKDF2)" : "warm:login", "POST", "/v/api/login", "{\"name\":\"viewer" + k + "\",\"password\":\"bench-pass-123\"}", h);
                      if (r != null) { Matcher m = Pattern.compile("\"token\":\"([^\"]+)\"").matcher(r); if (m.find()) vtok[k] = m.group(1); }
                      if (vtok[k] == null) Thread.sleep(2000 + ThreadLocalRandom.current().nextInt(1500));
                  }
            } catch (InterruptedException e) { } finally { lg.countDown(); } }); }
        for (int i = 0; i < Math.min(players, pl.size()); i++) { final int k = i; ex.submit(() -> {
            try { Map<String, String> h = Map.of("X-Requested-With", "keiba", "X-Forwarded-For", ip(100000 + k));
                  call("POST my/login", "POST", "/my/api/login", "{\"name\":\"" + pl.get(k)[0] + "\",\"password\":\"" + pl.get(k)[1] + "\"}", h);
                  // 返ってきたトークン(Set-Cookie)を使うのが正式だが、ここでは X-Session を使うため、ログイン応答の token を読む
                  String r = call("warm:my", "POST", "/my/api/login", "{\"name\":\"" + pl.get(k)[0] + "\",\"password\":\"" + pl.get(k)[1] + "\"}", h);
                  if (r != null) { Matcher m = Pattern.compile("\"token\":\"([^\"]+)\"").matcher(r); if (m.find()) ptok[k] = m.group(1); }
            } finally { lg.countDown(); } }); }
        lg.await();
        System.out.printf("ログイン完了 %.1fs (viewers ok=%d players ok=%d)%n", (System.nanoTime() - L0) / 1e9, Arrays.stream(vtok).filter(Objects::nonNull).count(), Arrays.stream(ptok).filter(Objects::nonNull).count());
        STATS.remove("warm:login"); STATS.remove("warm:my");
        if (!loginStorm) { STATS.remove("POST my/login"); }
        // ---- 目印(レースのインスタンス・株のid)
        Map<String, String> h0 = Map.of("X-Requested-With", "keiba", "X-Forwarded-For", ip(7));
        // ---- 本番
        long end = System.nanoTime() + seconds * 1_000_000_000L;
        AtomicInteger running = new AtomicInteger();
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < viewers; i++) {
            final int k = i; if (vtok[k] == null) continue;
            fs.add(ex.submit(() -> {
                Map<String, String> h = new HashMap<>(); h.put("X-Requested-With", "keiba"); h.put("X-Session", vtok[k]); h.put("X-Forwarded-For", ip(k + 1));
                int kind = k % 10 < 6 ? 0 : k % 10 < 9 ? 1 : 2;   // 0=ホーム 1=レース画面 2=株
                ThreadLocalRandom rnd = ThreadLocalRandom.current();
                long t0 = System.nanoTime(); long ms = 1_000_000L;
                List<long[]> due = new ArrayList<>(); List<String[]> spec = new ArrayList<>();
                // {label, path, every(ms)}
                if (kind == 0) { add(spec, due, "board", "GET v/board", "/v/api/board", 3000, rnd); add(spec, due, "news", "GET v/news", "/v/api/news?limit=12", 8000, rnd); add(spec, due, "slots", "GET v/slots", "/v/api/slots", 20000, rnd); add(spec, due, "ann", "GET v/announce", "/v/api/announce", 30000, rnd); add(spec, due, "me", "GET v/me", "/v/api/me", 20000, rnd); }
                if (kind == 1) { add(spec, due, "race", "GET v/race/<id>(ログイン)", "RACE", 4000, rnd); add(spec, due, "cast", "GET v/cast", "CAST", 3000, rnd); add(spec, due, "board", "GET v/board", "/v/api/board", 3000, rnd); add(spec, due, "me", "GET v/me", "/v/api/me", 20000, rnd); }
                if (kind == 2) { add(spec, due, "stk", "GET v/stocks", "/v/api/stocks", 6000, rnd); add(spec, due, "stkd", "GET v/stocks/<id>", "STOCK", 6000, rnd); add(spec, due, "stkm", "GET v/stocks/me", "/v/api/stocks/me", 6000, rnd); add(spec, due, "me", "GET v/me", "/v/api/me", 20000, rnd); }
                long lastBet = 0; int betSeq = 0;
                try {
                    while (System.nanoTime() < end) {
                        int bi = 0; long best = Long.MAX_VALUE; for (int j = 0; j < due.size(); j++) if (due.get(j)[0] < best) { best = due.get(j)[0]; bi = j; }
                        sleepTo(best); if (System.nanoTime() >= end) break;
                        String[] sp = spec.get(bi); String path = sp[2];
                        if (path.equals("RACE")) { if (instId.isEmpty()) path = null; else path = "/v/api/race/" + instId; }
                        else if (path.equals("CAST")) { path = instId.isEmpty() ? null : "/v/api/cast?instance=" + instId + "&after=0"; }
                        else if (path.equals("STOCK")) { path = stockId.isEmpty() ? null : "/v/api/stocks/" + stockId; }
                        if (path != null) {
                            String r = call(sp[1], "GET", path, null, h);
                            if (sp[0].equals("board") && r != null && k == 0) { Matcher m = INST.matcher(r); if (m.find()) instId = m.group(1); }
                            if (sp[0].equals("stk") && r != null && k % 10 == 9 && stockId.isEmpty()) { Matcher m = Pattern.compile("\"id\":\"([^\"]+)\"").matcher(r); if (m.find()) stockId = m.group(1); }
                        }
                        due.get(bi)[0] += Long.parseLong(sp[3]) * ms;
                        // レース画面の人は、ときどき馬券を買う(1分に1回くらい)
                        if (kind == 1 && !instId.isEmpty() && System.nanoTime() - lastBet > 60_000L * ms * 1000 / 1000 && rnd.nextInt(15) == 0) {
                            lastBet = System.nanoTime();
                            call("POST v/bet", "POST", "/v/api/bet", "{\"instance\":\"" + instId + "\",\"type\":\"WIN\",\"picks\":[" + (1 + rnd.nextInt(8)) + "],\"amount\":100}", h);
                        }
                        // 株の人は、ときどき売買する
                        if (kind == 2 && !stockId.isEmpty() && rnd.nextInt(8) == 0) call("POST v/stocks/<id>/buy", "POST", "/v/api/stocks/" + stockId + "/buy", "{\"qty\":" + (1 + rnd.nextInt(5)) + "}", h);
                    }
                } catch (InterruptedException e) { }
            }));
        }
        // 馬の履歴ページをときどき見る人(視聴者の5%が、1分に1回ほど) / 紙面・ランキングを見る人
        for (int i = 0; i < Math.max(1, viewers / 20); i++) {
            final int k = i * 20; if (k >= viewers || vtok[k] == null) continue;
            fs.add(ex.submit(() -> {
                Map<String, String> h = new HashMap<>(); h.put("X-Requested-With", "keiba"); h.put("X-Session", vtok[k]); h.put("X-Forwarded-For", ip(k + 1));
                ThreadLocalRandom rnd = ThreadLocalRandom.current();
                String[] paths = {"/v/api/history?sort=g1", "/v/api/history?q=" + java.net.URLEncoder.encode("P1", java.nio.charset.StandardCharsets.UTF_8), "/v/api/paper?limit=30", "/v/api/ranks?type=owner&period=day", "/v/api/ranking/pred", "/v/api/results?limit=30", "/v/api/hof", "/v/api/clubs?state=open", "/v/api/rivals"};
                try {
                    Thread.sleep(rnd.nextInt(30_000));
                    while (System.nanoTime() < end) {
                        String p = paths[rnd.nextInt(paths.length)];
                        call("GET " + p.replaceAll("\\?.*", ""), "GET", p, null, h);
                        if (p.startsWith("/v/api/history") && rnd.nextBoolean()) call("GET v/history/<id>", "GET", "/v/api/history/h-p" + rnd.nextInt(30) + "_" + 0, null, h);
                        Thread.sleep(20_000 + rnd.nextInt(20_000));
                    }
                } catch (InterruptedException e) { }
            }));
        }
        // プレイヤー: マイページ(5〜10秒おき)
        for (int i = 0; i < players; i++) {
            final int k = i; if (ptok[k] == null) continue;
            fs.add(ex.submit(() -> {
                Map<String, String> h = new HashMap<>(); h.put("X-Requested-With", "keiba"); h.put("X-Session", ptok[k]); h.put("X-Forwarded-For", ip(100000 + k));
                ThreadLocalRandom rnd = ThreadLocalRandom.current();
                String[][] sp = {{"me", "/my/api/me", "5000"}, {"horses", "/my/api/horses", "10000"}, {"schedule", "/my/api/schedule", "10000"}, {"betting", "BET", "4000"}, {"market", "/my/api/market", "15000"}, {"notices", "/my/api/notices", "15000"}, {"results", "/my/api/results?scope=all", "20000"}, {"stocks", "/my/api/stocks", "6000"}, {"tickets", "/my/api/tickets", "20000"}};
                long[] due = new long[sp.length]; long now0 = System.nanoTime();
                for (int j = 0; j < sp.length; j++) due[j] = now0 + (long) (rnd.nextDouble() * Long.parseLong(sp[j][2]) * 1_000_000L);
                try {
                    while (System.nanoTime() < end) {
                        int bi = 0; long best = Long.MAX_VALUE; for (int j = 0; j < due.length; j++) if (due[j] < best) { best = due[j]; bi = j; }
                        sleepTo(best); if (System.nanoTime() >= end) break;
                        String path = sp[bi][1];
                        if (path.equals("BET")) path = instId.isEmpty() ? null : "/my/api/betting/" + instId;
                        if (path != null) call("GET my/" + sp[bi][0], "GET", path, null, h);
                        due[bi] += Long.parseLong(sp[bi][2]) * 1_000_000L;
                    }
                } catch (InterruptedException e) { }
            }));
        }
        long W0 = System.nanoTime();
        for (Future<?> f : fs) { try { f.get(seconds + 90L, TimeUnit.SECONDS); } catch (Exception e) { } }
        double wall = (System.nanoTime() - W0) / 1e9;
        System.out.printf("%n=== 結果: 視聴者%d人 + プレイヤー%d人, %.0f秒, 合計 %d リクエスト (%.0f req/s)%n", viewers, players, wall, total.get(), total.get() / wall);
        System.out.printf("%-34s %7s %6s %7s %7s %7s %8s %5s %4s %4s%n", "endpoint", "count", "req/s", "p50ms", "p95ms", "p99ms", "max ms", "err", "429", "t/o");
        List<Map.Entry<String, Stat>> es = new ArrayList<>(STATS.entrySet());
        es.sort((x, y) -> Long.compare(pct(y.getValue(), 0.95), pct(x.getValue(), 0.95)));
        for (Map.Entry<String, Stat> e : es) {
            Stat s = e.getValue(); if (s.n == 0 && s.err + s.timeout == 0) continue;
            System.out.printf("%-34s %7d %6.1f %7.1f %7.1f %7.1f %8.1f %5d %4d %4d%n", e.getKey(), s.n, s.n / wall, pct(s, .5) / 1e6, pct(s, .95) / 1e6, pct(s, .99) / 1e6, pct(s, 1.0) / 1e6, s.err, s.rate, s.timeout);
        }
        System.exit(0);
    }

    static void add(List<String[]> spec, List<long[]> due, String key, String label, String path, long everyMs, ThreadLocalRandom rnd) {
        spec.add(new String[]{key, label, path, String.valueOf(everyMs)});
        due.add(new long[]{System.nanoTime() + (long) (rnd.nextDouble() * everyMs * 1_000_000L)});
    }

    static long pct(Stat s, double p) {
        synchronized (s) {
            if (s.n == 0) return 0; long[] x = Arrays.copyOf(s.v, s.n); Arrays.sort(x);
            return x[Math.min(s.n - 1, (int) Math.ceil(p * s.n) - 1 < 0 ? 0 : (int) Math.ceil(p * s.n) - 1)];
        }
    }
}
