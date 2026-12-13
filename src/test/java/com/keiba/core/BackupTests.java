package com.keiba.core;

import java.nio.file.*;
import java.util.*;

/** 世代バックアップ(作成・ローテーション・復元の予約と展開・復元前の自動保存・安全性)の検証。 */
public class BackupTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static String read(Path p) throws Exception { return Files.readString(p); }

    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        Path root = Files.createTempDirectory("keiba-bk");
        Path data = root.resolve("data"), world = root.resolve("world"), bkd = root.resolve("backups");
        Files.createDirectories(data.resolve("horses")); Files.createDirectories(world.resolve("region"));
        Files.writeString(data.resolve("horses/h1.json"), "{\"v\":1}");
        Files.writeString(data.resolve("horses/h1.json.tmp"), "partial");
        Files.writeString(world.resolve("level.dat"), "LEVEL-A");
        Files.writeString(world.resolve("region/r.0.0.mca"), "REGION-A");
        Files.writeString(world.resolve("session.lock"), "lock");

        Backup b = new Backup(data, bkd, world);
        long t0 = 1_800_000_000_000L;
        final int[] hooks = new int[2];
        b.hook = new Backup.Hook() { public void beforeSnapshot() { hooks[0]++; } public void afterSnapshot() { hooks[1]++; } };
        Backup.Info i1 = b.snapshot("manual", t0);
        check(i1 != null && i1.name.endsWith("-manual.zip") && i1.world && i1.sizeBytes > 0, "いますぐ保存できる(ワールド入り)");
        check(hooks[0] == 1 && hooks[1] == 1, "保存の前後にMinecraft側のフックが呼ばれる");
        check(b.list().size() == 1 && b.list().get(0).reason.equals("manual"), "一覧に出る(理由つき)");
        // tmp・session.lock・バックアップ自身は入らない
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(bkd.resolve(i1.name).toFile())) {
            check(z.getEntry("data/horses/h1.json") != null && z.getEntry("world/region/r.0.0.mca") != null && z.getEntry("manifest.json") != null, "データ・ワールド・マニフェストが入る");
            check(z.getEntry("data/horses/h1.json.tmp") == null && z.getEntry("world/session.lock") == null, "書き込み途中の一時ファイルとsession.lockは入らない");
        }
        // 同じ秒でも上書きされない
        Backup.Info i1b = b.snapshot("manual", t0);
        check(i1b != null && !i1b.name.equals(i1.name) && b.list().size() == 2, "同じ秒に2回保存しても別名になる");

        // バックアップ先がデータの中にあっても自分自身を取り込まない
        Path inner = data.resolve("in-backups");
        Backup bi = new Backup(data, inner, null);
        Backup.Info ii = bi.snapshot("auto", t0 + 1000);
        Backup.Info ii2 = bi.snapshot("auto", t0 + 2000);
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(inner.resolve(ii2.name).toFile())) {
            boolean self = false; for (Enumeration<? extends java.util.zip.ZipEntry> en = z.entries(); en.hasMoreElements(); ) if (en.nextElement().getName().contains("in-backups")) self = true;
            check(!self && ii.world == false, "データフォルダの中に置いたバックアップは取り込まない・ワールドなしでも作れる");
        }
        Files.walk(inner).sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());

        // ワールドを含めない設定
        TradeSettings.set("backup.includeWorld", 0);
        Backup.Info nw = b.snapshot("manual", t0 + 5000);
        check(nw != null && !nw.world, "backup.includeWorld=0 ならワールドを含めない");
        TradeSettings.set("backup.includeWorld", 1);

        // ローテーション
        TradeSettings.set("backup.maxDays", 1); TradeSettings.set("backup.maxCount", 100);
        for (int k = 0; k < 4; k++) { Backup.Info x = b.snapshot("auto", t0 + k * 3_600_000L + 10_000); check(x != null, "保存" + k); }
        long future = t0 + 3L * 86_400_000L;   // 3日後
        int removed = b.prune(future);
        check(removed >= 1 && b.list().size() >= 1, "日数を過ぎた古いバックアップが消える (" + removed + "件)");
        check(b.list().size() == 1, "新しい1件だけは必ず残る (残り " + b.list().size() + ")");
        TradeSettings.set("backup.maxDays", 365); TradeSettings.set("backup.maxCount", 3);
        for (int k = 0; k < 6; k++) b.snapshot("auto", future + k * 1000L + 1000);
        check(b.list().size() == 3, "件数の上限(3件)を超えたぶんは古いものから消える (" + b.list().size() + ")");
        check(b.list().get(0).createdMs >= b.list().get(2).createdMs, "新しい順に並ぶ");
        TradeSettings.set("backup.maxCount", 500);

        // 自動保存のタイミング
        Path d2 = root.resolve("d2"); Files.createDirectories(d2); Files.writeString(d2.resolve("x.json"), "1");
        Backup auto = new Backup(d2, root.resolve("b2"), null);
        TradeSettings.set("backup.intervalMin", 10);
        auto.tick(t0);
        for (int k = 0; k < 50 && (auto.busy() || auto.list().isEmpty()); k++) Thread.sleep(100);
        check(auto.list().size() == 1, "初回のtickですぐ自動保存される");
        auto.tick(t0 + 5 * 60_000L); Thread.sleep(300);
        check(auto.list().size() == 1, "間隔(10分)が来るまでは保存しない");
        auto.tick(t0 + 11 * 60_000L);
        for (int k = 0; k < 50 && (auto.busy() || auto.list().size() < 2); k++) Thread.sleep(100);
        check(auto.list().size() == 2, "間隔が来たら自動保存される");
        TradeSettings.set("backup.enabled", 0);
        int before = auto.list().size();
        auto.tick(t0 + 60 * 60_000L); Thread.sleep(300);
        check(auto.list().size() == before, "backup.enabled=0 なら自動保存しない");
        check(auto.snapshot("manual", t0 + 61 * 60_000L) != null, "自動を止めても強制保存はできる");
        TradeSettings.set("backup.enabled", 1);

        // ---- 復元
        Backup.Info keep = b.snapshot("manual", future + 100_000);   // この時点: h1 v1 / LEVEL-A
        Files.writeString(data.resolve("horses/h1.json"), "{\"v\":2}");
        Files.writeString(data.resolve("horses/new.json"), "{\"new\":1}");
        Files.writeString(world.resolve("level.dat"), "LEVEL-B");
        Files.delete(world.resolve("region/r.0.0.mca"));
        check(!b.stageRestore("nothing.zip") && !b.stageRestore("../x.zip") && !b.stageRestore("a/b.zip"), "存在しない名前・不正な名前は予約できない");
        check(b.stageRestore(keep.name) && Backup.pending(bkd) != null, "復元を予約できる");
        check(b.status(future).get("pending").equals(keep.name), "状態に予約中のバックアップが出る");
        check(read(data.resolve("horses/h1.json")).contains("2"), "予約しただけではデータは変わらない");
        check(b.cancelRestore() && Backup.pending(bkd) == null, "予約を取り消せる");
        b.stageRestore(keep.name);
        boolean did = Backup.applyPending(bkd, future + 200_000);
        check(did && Backup.pending(bkd) == null, "起動時に予約が展開され、予約は消える");
        check(read(data.resolve("horses/h1.json")).contains("1") && !Files.exists(data.resolve("horses/new.json")), "データが保存時点に戻る(後から増えたファイルは消える)");
        check(read(world.resolve("level.dat")).equals("LEVEL-A") && Files.exists(world.resolve("region/r.0.0.mca")), "ワールドも保存時点に戻る");
        boolean hasPre = b.list().stream().anyMatch(x -> x.reason.equals("prerestore"));
        check(hasPre, "復元の直前に「prerestore」として今の状態が自動保存される");
        Backup.Info pre = b.list().stream().filter(x -> x.reason.equals("prerestore")).findFirst().get();
        b.stageRestore(pre.name); Backup.applyPending(bkd, future + 300_000);
        check(read(data.resolve("horses/h1.json")).contains("2") && read(world.resolve("level.dat")).equals("LEVEL-B"), "復元前の状態にも戻せる(やり直しができる)");
        check(Files.isDirectory(bkd) && b.list().size() >= 2, "復元してもバックアップ自体は消えない");
        check(!Backup.applyPending(bkd, future + 400_000), "予約が無ければ何もしない");

        // 壊れたバックアップでは、データを触らずに止まる
        Backup.Info bad = b.snapshot("manual", future + 500_000);
        byte[] bytes = Files.readAllBytes(bkd.resolve(bad.name));
        Files.write(bkd.resolve(bad.name), Arrays.copyOf(bytes, bytes.length / 2));
        Files.writeString(data.resolve("horses/h1.json"), "{\"v\":3}");
        b.stageRestore(bad.name);
        boolean threw = false; try { Backup.applyPending(bkd, future + 600_000); } catch (Exception e) { threw = true; }
        check(threw && read(data.resolve("horses/h1.json")).contains("3"), "壊れたバックアップを選ぶとエラーで止まり、今のデータは無事");
        b.cancelRestore();

        // zip slip
        Path evil = bkd.resolve("evil.zip");
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(evil))) {
            z.putNextEntry(new java.util.zip.ZipEntry("data/../../escaped.txt")); z.write("x".getBytes()); z.closeEntry();
        }
        b.stageRestore("evil.zip");
        threw = false; try { Backup.applyPending(bkd, future + 700_000); } catch (Exception e) { threw = true; }
        check(threw && read(data.resolve("horses/h1.json")).contains("3") && !Files.exists(root.resolve("escaped.txt")) && !Files.exists(data.getParent().resolve("escaped.txt")), "zipの中の不正なパス(../)は展開しない");
        b.cancelRestore();
        check(b.delete("evil.zip") && !b.delete("../evil.zip") && !b.delete("evil.txt"), "削除: 名前は検証される");

        // 設定が管理画面の一覧に出る
        boolean reg = false; for (Object o : TradeSettings.describe()) if (((Map<?, ?>) o).get("key").equals("backup.intervalMin")) reg = true;
        check(reg && "バックアップ".equals(TradeSettings.def("backup.maxDays").group), "backup.* が「バックアップ」グループとして管理画面の設定に出る");
        TradeSettings.reset();
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
