package com.keiba.web;

import com.keiba.core.*;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Minecraft なしで「ゲームの中身+管理Webページ」だけを動かす簡易サーバー。
 * COM馬だけでレースを開催し続け、管理Webでレース・スキル・種牡馬などを編集して試せる。
 *
 * 使い方: java -cp keiba-core.jar com.keiba.web.StandaloneMain [データdir] [ポート] [トークン] [速さ(1=等倍,5=各段階を1/5の長さ)]
 * 例:     java -Dstdout.encoding=UTF-8 -cp keiba-core.jar com.keiba.web.StandaloneMain data 8765 secret 10
 */
public final class StandaloneMain {
    private StandaloneMain() {}

    public static void main(String[] a) throws Exception {
        Path dir = Paths.get(a.length > 0 ? a[0] : "keiba-standalone");
        int port = a.length > 1 ? Integer.parseInt(a[1]) : 8765;
        String token = a.length > 2 ? a[2] : "demo";
        double speed = a.length > 3 ? Double.parseDouble(a[3]) : 1.0;

        // クールタイム(分)。例: java -Dkeiba.trainCooldownMin=30 -Dkeiba.feedCooldownMin=30 -Dkeiba.restCooldownMin=30 -Dkeiba.trainScale=2 -jar ...
        Training.CFG.cooldownMs = Long.getLong("keiba.trainCooldownMin", 40L) * 60_000L;
        Training.CFG.feedCooldownMs = Long.getLong("keiba.feedCooldownMin", 60L) * 60_000L;
        Training.CFG.restCooldownMs = Long.getLong("keiba.restCooldownMin", 60L) * 60_000L;
        Training.baseYearMs = Training.CFG.yearMs;
        Training.CFG.scale = Double.parseDouble(System.getProperty("keiba.trainScale", "1.0"));
        // 予約されていたバックアップからの復元があれば、データを開く前に展開する
        Path backupDir = Paths.get(System.getProperty("keiba.backupDir", dir.toAbsolutePath().normalize() + "-backups"));
        try { if (Backup.applyPending(backupDir, System.currentTimeMillis())) System.out.println("バックアップから復元しました"); }
        catch (Exception e) { System.err.println("バックアップからの復元に失敗: " + e.getMessage()); }
        Store store = new JsonFileStore(dir, true);
        GameData data = new GameData(store);
        data.load();
        boolean anyVenue = false;
        for (Venue v0 : data.venues.values()) if (!Underground.isVenue(v0)) anyVenue = true;
        if (!anyVenue) {
            String[][] defs = {{"tokyo", "東京競馬場"}, {"ooi", "大井競馬場"}};
            for (String[] d : defs) {
                VenueTemplates.Template t = VenueTemplates.get(d[0]);
                if (t == null) continue;
                Venue v = VenueTemplates.createVenue(t, d[0], d[1]);
                v.rotation = DefaultRaces.defaultRotation(v, data.racesList());
                data.saveVenue(v);
            }
        }
        Underground.ensureVenue(data);   // 地下競馬場のデータ(裏パスポートが無い人には見えない)
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        sch.forecastSims = 100;
        sch.runWithoutPlayers = true;
        sch.asyncPrepare = true;
        sch.lookAhead = Integer.getInteger("keiba.lookAhead", 3);
        Scheduler.Timing t = sch.timing;
        t.registration = (long) (t.registration / speed); t.prep = (long) (t.prep / speed); t.transfer = (long) (t.transfer / speed);
        t.stable = (long) (t.stable / speed); t.paddock = (long) (t.paddock / speed); t.gate = (long) (t.gate / speed);
        t.result = (long) (t.result / speed); t.back = (long) (t.back / speed);
        sch.hooks = new Scheduler.Hooks() {
            public void stateChanged(RaceInstance i, RaceFactory.Prepared p, RaceInstance.State from) {
                System.out.println("[" + java.time.LocalTime.now().withNano(0) + "] " + i.venueId + " " + i.raceId + " → " + i.state.label);
            }
            public void settled(RaceInstance i, RaceFactory.Prepared p, Settlement.Report r) {
                StringBuilder sb = new StringBuilder("   結果: ");
                for (int k = 1; k <= Math.min(3, p.result.n); k++) {
                    Entrant e = p.field.get(p.result.horseAtRank(k));
                    sb.append(k).append("着 ").append(e.number).append(e.name).append("  ");
                }
                System.out.println(sb);
            }
            public void notifyPlayer(String id, String m) { }
        };
        sch.load(System.currentTimeMillis());
        demoPlayer(data, eco);
        AutoRaces autos = new AutoRaces(data, eco);
        autos.load(System.currentTimeMillis());

        TradeHub hub = new TradeHub(data, eco, sch, autos);
        hub.load(System.currentTimeMillis());
        hub.seedDefaults(System.currentTimeMillis());
        Ops.init(data.store, System.currentTimeMillis());
        WebAdmin web = new WebAdmin(data, sch, eco, token, port);
        web.setBindAddress(System.getProperty("keiba.bind", "127.0.0.1"));
        web.setAllowedOrigins(java.util.Arrays.asList(System.getProperty("keiba.origins", "").split(",")));
        web.setTrustProxy(Boolean.getBoolean("keiba.trustProxy"));
        web.setGuardLog(dir.resolve("logs").resolve("keiba-guard.log"));   // fail2ban が読む(docs/ALMALINUX.md)
        web.setAutoRaces(autos);
        web.setTradeHub(hub);
        String worldProp = System.getProperty("keiba.worldDir", "");
        Backup backup = new Backup(dir, backupDir, worldProp.isBlank() ? null : Paths.get(worldProp));
        // 「復元して再起動」: 予約を書いたあと終了する。起動スクリプト(run-standalone / Docker)が、復元を展開して立ち上げ直す
        backup.restartRequest = () -> { Thread th = new Thread(() -> { try { Thread.sleep(1500); } catch (InterruptedException ignore) { } System.exit(0); }); th.setDaemon(true); th.start(); };
        web.setBackup(backup);
        if (!web.start()) { System.err.println("管理Webを起動できませんでした(トークンが空?)"); System.exit(1); }
        System.out.println("管理Web: http://127.0.0.1:" + web.port() + "/?token=" + token);
        System.out.println("データ保存先: " + dir.toAbsolutePath() + "  (Ctrl+C で終了)");
        System.out.println("マイページ: http://127.0.0.1:" + web.port() + "/my/  (IDはMinecraftユーザー名。デモでは管理APIで発行: POST /api/accounts/<uuid>)");
        long lastLife = 0, handledClose = Ops.lastClose(System.currentTimeMillis());
        while (true) {
            long now = System.currentTimeMillis();
            if (Ops.frozen(now)) { sch.holdNew = true; Thread.sleep(1000); continue; }   // 営業時間の外は、処理を止める
            long lc = Ops.lastClose(now);
            if (lc > handledClose) { sch.shiftAfterClose(lc, Ops.nextOpen(lc) - lc); handledClose = lc; }
            sch.holdNew = Ops.lastCall(now);
            try { sch.tick(now); } catch (Throwable e) { e.printStackTrace(); }
            data.kpi.tick(now);
            backup.tick(now);
            try { hub.tick(now); } catch (Throwable e) { e.printStackTrace(); }
            try { synchronized (web.ranch()) { autos.tick(now); } } catch (Throwable e) { e.printStackTrace(); }
            // Minecraft が無いので、牧場の工事は注文を受けた直後に完了扱いにする(デモ用)
            try { for (RanchSite rsite : web.ranch().sites.pending()) web.ranch().sites.complete(rsite.ownerUuid, 64, now); } catch (Throwable e) { e.printStackTrace(); }
            if (now - lastLife > 10_000) { lastLife = now; try { synchronized (web.ranch()) { Life.sweep(data, now, Training.CFG.yearMs, null); web.ranch().deliverDue(now); } } catch (Throwable e) { e.printStackTrace(); } }
            Thread.sleep(500);
        }
    }

    /** Minecraft なしで マイページを試せるよう、デモ用プレイヤー「Steve」を一度だけ作る(馬3頭・3000G)。パスワードは起動ログに一度だけ出す。 */
    private static void demoPlayer(GameData data, Economy eco) {
        final String uuid = "demo-steve";
        Accounts acc = new Accounts(data.store);
        if (acc.exists(uuid)) { System.out.println("マイページ: ID Steve(パスワードは初回起動時に表示済み。忘れたら管理Webのプレイヤー画面で再発行)"); return; }
        long now = System.currentTimeMillis(), y = Training.CFG.yearMs;
        String pw = acc.provision(uuid, "Steve", now);
        Players.set(data.store, uuid, "Steve");
        eco.deposit(uuid, 3000L * Money.K);
        double[] ages = {2.3, 3.2, 4.1};
        String[] names = {"ホシノヒカリ", "アカツキ", "ミドリノカゼ"};
        for (int i = 0; i < 3; i++) {
            Horse h = StarterHorses.foal(1000 + i, i == 1 ? Enums.Sex.FILLY : Enums.Sex.COLT, now - Math.round(ages[i] * y), "h-demo" + i, data.skills);
            h.name = names[i]; h.ownerUuid = uuid; h.ownerName = "Steve";
            data.saveHorse(h);
        }
        System.out.println("★ マイページのデモ用アカウントを作りました  ID: Steve  パスワード: " + pw + "  (この表示は一度だけ)");
    }
}
