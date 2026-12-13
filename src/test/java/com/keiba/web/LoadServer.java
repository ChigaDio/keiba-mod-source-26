package com.keiba.web;

import com.keiba.core.*;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;

/**
 * 負荷計測用サーバー(テスト用・本番には入らない)。StandaloneMain と同じ構成で、プレイヤー・牧場・視聴者を用意して待つ。
 * 使い方: java -cp ... com.keiba.web.LoadServer <players> <farms> <viewers> <speed> <seconds> <dir> [port]
 * 起動したら dir/ready.txt に 「ポート」 を書く。クライアントは LoadClient。
 * 10秒ごとに、このプロセスのCPU使用率(コア数換算)・ヒープ・GC・ゲームループ1周の長さを出す。
 */
public final class LoadServer {
    public static void main(String[] a) throws Exception {
        int players = Integer.parseInt(a[0]), farms = Integer.parseInt(a[1]), viewers = Integer.parseInt(a[2]);
        double speed = Double.parseDouble(a[3]);
        int seconds = Integer.parseInt(a[4]);
        Path dir = Paths.get(a[5]);
        int port = a.length > 6 ? Integer.parseInt(a[6]) : 18765;
        TradeSettings.reset();
        Store store = new JsonFileStore(dir, true);
        GameData data = new GameData(store);
        data.load();
        for (String[] d : new String[][]{{"tokyo", "東京競馬場"}, {"ooi", "大井競馬場"}}) {
            VenueTemplates.Template t = VenueTemplates.get(d[0]);
            Venue v = VenueTemplates.createVenue(t, d[0], d[1]);
            v.rotation = DefaultRaces.defaultRotation(v.type, data.racesList());
            data.saveVenue(v);
        }
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        sch.forecastSims = 100; sch.runWithoutPlayers = true; sch.asyncPrepare = true; sch.lookAhead = 3;
        Scheduler.Timing t = sch.timing;
        t.registration = (long) (t.registration / speed); t.prep = (long) (t.prep / speed); t.transfer = (long) (t.transfer / speed);
        t.stable = (long) (t.stable / speed); t.paddock = (long) (t.paddock / speed); t.gate = (long) (t.gate / speed);
        t.result = (long) (t.result / speed); t.back = (long) (t.back / speed);
        long T0 = System.currentTimeMillis();
        sch.load(T0);
        AutoRaces autos = new AutoRaces(data, eco); autos.load(T0);
        TradeHub hub = new TradeHub(data, eco, sch, autos); hub.load(T0); hub.seedDefaults(T0);
        // 株は実際に管理者が足す想定で 24 銘柄に
        String[] sec = {"競馬", "牧場", "技術", "飼料", "娯楽", "工業"};
        for (int i = 0; i < 18; i++) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", "ベンチ銘柄" + i); m.put("code", "B" + String.format("%03d", i)); m.put("sector", sec[i % sec.length]);
            m.put("min", 1000L + i * 100); m.put("max", 90000L + i * 1000); m.put("price", 10000L + i * 500); m.put("intervalMin", (long) (i % 3 == 0 ? 5 : i % 3 == 1 ? 30 : 60));
            m.put("kind", "BOTH"); m.put("moveAbs", 100L); m.put("movePct", 3.0); hub.stocks.save(m, T0);
        }
        WebAdmin web = new WebAdmin(data, sch, eco, "demo", port);
        web.setBindAddress("127.0.0.1");
        web.setTrustProxy(true);   // 視聴者ごとに別のIPで来る想定(X-Forwarded-For)
        web.setAutoRaces(autos); web.setTradeHub(hub);
        web.setLogger(s -> { });
        TradeSettings.set("viewer.registerPerHour", 100000);
        TradeSettings.set("viewer.maxAccounts", 100000);

        long y = Training.CFG.yearMs; Random r = new Random(1);
        StringBuilder who = new StringBuilder();
        for (int i = 0; i < players; i++) {
            String uuid = "p" + i; Players.set(store, uuid, "P" + i); eco.deposit(uuid, 100L * Money.K * 1000);
            String pw = web.accounts().provision(uuid, "P" + i, T0);
            who.append("P").append(i).append('\t').append(pw).append('\n');
            for (int k = 0; k < 5; k++) {
                Horse h = StarterHorses.foal(i * 10 + k, k % 2 == 0 ? Enums.Sex.COLT : Enums.Sex.FILLY, T0 - Math.round((1.5 + r.nextDouble() * 4) * y), "hp" + i + "_" + k, data.skills);
                h.name = "P" + i + "H" + k; h.ownerUuid = uuid; h.ownerName = "P" + i; data.saveHorse(h);
            }
        }
        for (int i = 0; i < farms; i++) {
            CpuOwner o = new CpuOwner(); o.name = "F" + i + "牧場"; o.crown = "F" + i; o.eye = o.judge = o.breed = o.trade = o.wealth = 60; o.ranchLevel = 3; o.farm = new FarmProfile();
            hub.cpus.save(o, true, T0);
        }
        for (int i = 0; i < viewers; i++) {
            Viewers.Result res = web.viewers().register("viewer" + i, "bench-pass-123", T0 + i);
            if (res.error != null) throw new IllegalStateException(res.error);
        }
        Files.writeString(dir.resolve("players.txt"), who.toString());
        if (!web.start()) throw new IllegalStateException("start failed");
        System.out.println("players=" + players + " farms=" + farms + " viewers=" + viewers + " horses=" + data.allHorses().size() + " stocks=" + hub.stocks.list().size());
        Files.writeString(dir.resolve("ready.txt"), String.valueOf(web.port()));

        com.sun.management.OperatingSystemMXBean os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        long lastCpu = os.getProcessCpuTime(), lastWall = System.nanoTime(), lastGc = gcMs();
        long[] loop = new long[4096]; int ln = 0; long[] part = new long[4];
        long start = System.currentTimeMillis(), lastLife = 0, lastRep = start;
        while (seconds <= 0 || System.currentTimeMillis() - start < seconds * 1000L) {
            long now = System.currentTimeMillis();
            long s0 = System.nanoTime(), s;
            s = System.nanoTime(); try { sch.tick(now); } catch (Throwable e) { e.printStackTrace(); } part[0] = Math.max(part[0], System.nanoTime() - s);
            data.kpi.tick(now);
            s = System.nanoTime(); try { hub.tick(now); } catch (Throwable e) { e.printStackTrace(); } part[1] = Math.max(part[1], System.nanoTime() - s);
            s = System.nanoTime(); try { synchronized (web.ranch()) { autos.tick(now); } } catch (Throwable e) { e.printStackTrace(); } part[2] = Math.max(part[2], System.nanoTime() - s);
            if (now - lastLife > 10_000) { lastLife = now; s = System.nanoTime(); try { synchronized (web.ranch()) { Life.sweep(data, now, Training.CFG.yearMs, null); web.ranch().deliverDue(now); } } catch (Throwable e) { e.printStackTrace(); } part[3] = Math.max(part[3], System.nanoTime() - s); }
            long took = System.nanoTime() - s0;
            if (ln < loop.length) loop[ln++] = took;
            if (now - lastRep >= 10_000) {
                long c = os.getProcessCpuTime(), w = System.nanoTime(), g = gcMs();
                long[] x = Arrays.copyOf(loop, ln); Arrays.sort(x);
                Runtime rt = Runtime.getRuntime();
                System.out.printf("[%3ds] cpu=%.2f cores heap=%dMB gc=%dms/10s loop(n=%d) avg=%.1fms p99=%.1fms max=%.1fms  max(sch=%.0f hub=%.0f auto=%.0f life=%.0f)ms%n",
                        (now - start) / 1000, (c - lastCpu) / (double) (w - lastWall), (rt.totalMemory() - rt.freeMemory()) >> 20, g - lastGc, ln,
                        ln == 0 ? 0 : Arrays.stream(x).average().orElse(0) / 1e6, ln == 0 ? 0 : x[(int) (ln * 0.99) >= ln ? ln - 1 : (int) (ln * 0.99)] / 1e6, ln == 0 ? 0 : x[ln - 1] / 1e6,
                        part[0] / 1e6, part[1] / 1e6, part[2] / 1e6, part[3] / 1e6);
                lastCpu = c; lastWall = w; lastGc = g; ln = 0; Arrays.fill(part, 0); lastRep = now;
            }
            Thread.sleep(500);
        }
        System.out.println("SERVER-DONE");
        System.exit(0);
    }

    private static long gcMs() { long s = 0; for (GarbageCollectorMXBean b : ManagementFactory.getGarbageCollectorMXBeans()) s += Math.max(0, b.getCollectionTime()); return s; }
}
