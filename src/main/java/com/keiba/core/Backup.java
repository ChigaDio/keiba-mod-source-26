package com.keiba.core;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.*;

/**
 * データ(と、あれば Minecraft のワールド)の世代バックアップ。ログローテーションと同じ考え方で、
 * 決めた間隔ごとにzipを作り、古いものから(日数・件数の上限を超えたぶん)消す。
 * <ul>
 * <li>強制保存: {@link #snapshot}。管理Webの「いますぐ保存」。</li>
 * <li>復元: 動いているデータの中身は差し替えられないので、{@link #stageRestore} で「次の起動で復元する」予約を書き、
 *     停止→起動の最初に {@link #applyPending} が展開する(Docker の起動スクリプト・Minecraft の読み込み時・BackupCli)。
 *     復元の直前に、いまの状態を「復元前」として自動保存するので、間違えても戻せる。</li>
 * <li>間隔・保存日数・件数・ワールドを含めるかは TradeSettings の backup.* (管理Webで変えられる)。</li>
 * </ul>
 */
public final class Backup {
    /** Minecraft 側が、zip化の前後にワールドの保存を止める/再開するために差し込む。 */
    public interface Hook { void beforeSnapshot(); void afterSnapshot(); }

    public static final class Info {
        public String name; public long sizeBytes; public long createdMs; public String reason = ""; public boolean world;
        public Map<String, Object> toMap() { return Json.map("name", name, "sizeBytes", sizeBytes, "createdMs", createdMs, "reason", reason, "world", world); }
    }

    public static final String PENDING = "restore-pending.json";
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault());

    public final Path dataDir, backupDir;
    /** ワールドのフォルダ。無ければ null(スタンドアロン)。 */
    public final Path worldDir;
    public volatile Hook hook;
    /** 「復元して再起動」で呼ぶ。無ければ予約だけ書く。 */
    public volatile Runnable restartRequest;

    private final AtomicBoolean running = new AtomicBoolean();
    private volatile long lastAutoMs;
    private volatile String lastError = "";
    private volatile long lastOkMs;

    public Backup(Path dataDir, Path backupDir, Path worldDir) {
        this.dataDir = dataDir.toAbsolutePath().normalize();
        this.backupDir = backupDir.toAbsolutePath().normalize();
        this.worldDir = worldDir == null ? null : worldDir.toAbsolutePath().normalize();
        try { Files.createDirectories(this.backupDir); } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    // ------------------------------------------------------------ 設定

    public static boolean enabled() { return TradeSettings.i("backup.enabled") != 0; }
    public static long intervalMs() { return TradeSettings.l("backup.intervalMin") * 60_000L; }
    public static long maxAgeMs() { return TradeSettings.l("backup.maxDays") * 86_400_000L; }
    public static int maxCount() { return TradeSettings.i("backup.maxCount"); }
    public static boolean includeWorld() { return TradeSettings.i("backup.includeWorld") != 0; }

    // ------------------------------------------------------------ 作る

    private static String cleanReason(String r) {
        StringBuilder sb = new StringBuilder();
        for (char c : (r == null ? "" : r).toCharArray()) if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) sb.append(c);
        return sb.length() == 0 ? "manual" : sb.toString();
    }

    /** いま保存する(同時に2つは作らない)。reason は auto / manual / prerestore など英数字。作れなければ null(lastError を見る)。 */
    public Info snapshot(String reason, long now) {
        if (!running.compareAndSet(false, true)) { lastError = "別のバックアップを作っている最中です"; return null; }
        Hook h = hook;
        boolean hooked = false;
        try {
            JsonFileStore.flushAll();      // 書き出し待ちのデータを先にファイルへ
            if (h != null) { try { h.beforeSnapshot(); hooked = true; } catch (Throwable t) { lastError = "ワールドの保存に失敗: " + t; } }
            boolean withWorld = worldDir != null && includeWorld() && Files.isDirectory(worldDir);
            String rs = cleanReason(reason);
            String base = FMT.format(Instant.ofEpochMilli(now)) + "-" + rs;
            Path tmp = backupDir.resolve(base + ".zip.tmp"), dst = backupDir.resolve(base + ".zip");
            int n = 1;
            while (Files.exists(dst)) { dst = backupDir.resolve(base + "-" + (++n) + ".zip"); }
            try (ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)))) {
                z.setLevel(6);
                put(z, "manifest.json", Json.write(Json.map("createdMs", now, "reason", rs, "world", withWorld,
                        "dataDir", dataDir.toString(), "worldDir", worldDir == null ? "" : worldDir.toString())).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                addTree(z, dataDir, "data/");
                if (withWorld) addTree(z, worldDir, "world/");
            }
            Files.move(tmp, dst, StandardCopyOption.REPLACE_EXISTING);
            lastError = ""; lastOkMs = now;
            Info i = describe(dst);
            prune(now);
            return i;
        } catch (Throwable e) {
            lastError = e.toString();
            try { Files.deleteIfExists(backupDir.resolve(FMT.format(Instant.ofEpochMilli(now)) + "-" + cleanReason(reason) + ".zip.tmp")); } catch (IOException ignore) { }
            return null;
        } finally {
            if (hooked) { try { h.afterSnapshot(); } catch (Throwable ignore) { } }
            running.set(false);
        }
    }

    private static void put(ZipOutputStream z, String name, byte[] b) throws IOException {
        ZipEntry e = new ZipEntry(name); z.putNextEntry(e); z.write(b); z.closeEntry();
    }

    private void addTree(ZipOutputStream z, Path root, String prefix) throws IOException {
        if (!Files.isDirectory(root)) return;
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) {
                Path n = d.toAbsolutePath().normalize();
                if (n.equals(backupDir) || n.startsWith(backupDir)) return FileVisitResult.SKIP_SUBTREE;   // バックアップ自身は入れない
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                String fn = f.getFileName().toString();
                if (fn.endsWith(".tmp") || fn.equals("session.lock")) return FileVisitResult.CONTINUE;
                String rel = root.relativize(f).toString().replace(File.separatorChar, '/');
                ZipEntry e = new ZipEntry(prefix + rel);
                e.setTime(a.lastModifiedTime().toMillis());
                z.putNextEntry(e);
                try (InputStream in = Files.newInputStream(f)) { in.transferTo(z); }
                catch (IOException ex) { /* 書き込み中・消えたファイルは飛ばす */ }
                z.closeEntry();
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFileFailed(Path f, IOException ex) { return FileVisitResult.CONTINUE; }
        });
    }

    // ------------------------------------------------------------ 一覧・削除・ローテーション

    private Info describe(Path p) {
        Info i = new Info();
        i.name = p.getFileName().toString();
        try { i.sizeBytes = Files.size(p); i.createdMs = Files.getLastModifiedTime(p).toMillis(); } catch (IOException ignore) { }
        try (ZipFile zf = new ZipFile(p.toFile())) {
            ZipEntry m = zf.getEntry("manifest.json");
            if (m != null) {
                Map<String, Object> mf = Json.parseObject(new String(zf.getInputStream(m).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
                i.createdMs = Json.l(mf, "createdMs", i.createdMs);
                i.reason = Json.str(mf, "reason", "");
                i.world = Json.b(mf, "world", false);
            }
        } catch (Exception ignore) { }
        return i;
    }

    /** 新しい順。 */
    public List<Info> list() {
        List<Info> out = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(backupDir, "*.zip")) {
            for (Path p : ds) out.add(describe(p));
        } catch (IOException ignore) { }
        out.sort((a, b) -> Long.compare(b.createdMs, a.createdMs));
        return out;
    }

    public static boolean validName(String n) { return n != null && n.matches("[A-Za-z0-9._-]{1,120}\\.zip") && !n.contains(".."); }

    public boolean delete(String name) {
        if (!validName(name)) return false;
        try { return Files.deleteIfExists(backupDir.resolve(name)); } catch (IOException e) { return false; }
    }

    /** 日数・件数の上限を超えた古いものを消す(いちばん新しい1件は必ず残す)。消した件数を返す。 */
    public synchronized int prune(long now) {
        List<Info> l = list();   // 新しい順
        int removed = 0;
        long maxAge = maxAgeMs(); int maxN = maxCount();
        for (int k = 1; k < l.size(); k++) {
            Info i = l.get(k);
            boolean old = now - i.createdMs > maxAge;
            boolean over = k >= maxN;
            if (old || over) { if (delete(i.name)) removed++; }
        }
        return removed;
    }

    // ------------------------------------------------------------ 自動

    /** 呼び出し側のループから定期的に呼ぶ。間隔が来ていれば別スレッドで保存するので、ゲームを止めない。 */
    public void tick(long now) {
        if (!enabled()) return;
        if (lastAutoMs == 0) {   // 起動直後は、最新のバックアップからの経過で判断する
            List<Info> l = list();
            lastAutoMs = l.isEmpty() ? 0 : l.get(0).createdMs;
            if (lastAutoMs == 0) lastAutoMs = now - intervalMs();   // 1つも無ければすぐ保存
        }
        if (now - lastAutoMs < intervalMs() || running.get()) return;
        lastAutoMs = now;
        Thread t = new Thread(() -> snapshot("auto", System.currentTimeMillis()), "keiba-backup");
        t.setDaemon(true); t.start();
    }

    public boolean busy() { return running.get(); }

    public Map<String, Object> status(long now) {
        List<Object> items = new ArrayList<>();
        long total = 0;
        for (Info i : list()) { items.add(i.toMap()); total += i.sizeBytes; }
        long next = enabled() ? Math.max(now, (lastAutoMs == 0 ? now : lastAutoMs) + intervalMs()) : 0;
        Map<String, Object> pend = pending(backupDir);
        return Json.map("enabled", enabled(), "intervalMin", TradeSettings.l("backup.intervalMin"), "maxDays", TradeSettings.l("backup.maxDays"),
                "maxCount", maxCount(), "includeWorld", includeWorld(), "hasWorld", worldDir != null,
                "dataDir", dataDir.toString(), "worldDir", worldDir == null ? "" : worldDir.toString(), "backupDir", backupDir.toString(),
                "busy", running.get(), "lastError", lastError, "lastOkMs", lastOkMs, "nextMs", next, "totalBytes", total,
                "pending", pend == null ? "" : Json.str(pend, "name", ""), "canRestart", restartRequest != null, "items", items, "now", now);
    }

    // ------------------------------------------------------------ 復元

    /** 「次の起動で、このバックアップに戻す」予約を書く。存在しない名前なら false。 */
    public boolean stageRestore(String name) {
        if (!validName(name) || !Files.isRegularFile(backupDir.resolve(name))) return false;
        try {
            Files.writeString(backupDir.resolve(PENDING), Json.write(Json.map("name", name,
                    "dataDir", dataDir.toString(), "worldDir", worldDir == null ? "" : worldDir.toString(), "stagedMs", System.currentTimeMillis())));
            return true;
        } catch (IOException e) { return false; }
    }

    public boolean cancelRestore() {
        try { return Files.deleteIfExists(backupDir.resolve(PENDING)); } catch (IOException e) { return false; }
    }

    public static Map<String, Object> pending(Path backupDir) {
        Path p = backupDir.resolve(PENDING);
        if (!Files.isRegularFile(p)) return null;
        try { return Json.parseObject(Files.readString(p)); } catch (Exception e) { return null; }
    }

    /**
     * 予約があれば、ゲームを起動する「前」に展開して戻す。戻す直前のいまの状態は「prerestore」として保存する。
     * 予約が無ければ何もせず false。失敗したら例外(データは触らない)。
     */
    public static boolean applyPending(Path backupDir, long now) throws IOException {
        backupDir = backupDir.toAbsolutePath().normalize();
        Map<String, Object> p = pending(backupDir);
        if (p == null) return false;
        String name = Json.str(p, "name", "");
        Path zip = backupDir.resolve(name);
        if (!validName(name) || !Files.isRegularFile(zip)) { Files.deleteIfExists(backupDir.resolve(PENDING)); throw new IOException("復元するバックアップが見つかりません: " + name); }
        Path data = Paths.get(Json.str(p, "dataDir", "")), world = Json.str(p, "worldDir", "").isEmpty() ? null : Paths.get(Json.str(p, "worldDir", ""));
        // まず壊れていないか確かめる(途中で失敗してデータを失わないように)
        boolean hasWorld = false, hasData = false;
        try (ZipFile zf = new ZipFile(zip.toFile())) {
            for (Enumeration<? extends ZipEntry> en = zf.entries(); en.hasMoreElements(); ) {
                ZipEntry e = en.nextElement();
                if (e.getName().startsWith("world/")) hasWorld = true;
                if (e.getName().startsWith("data/")) hasData = true;
                if (Arrays.asList(e.getName().split("/")).contains("..") || e.getName().startsWith("/") || e.getName().contains("\\")) throw new IOException("不正なパスが含まれています: " + e.getName());
                if (!e.isDirectory()) { try (InputStream in = zf.getInputStream(e)) { in.transferTo(OutputStream.nullOutputStream()); } }
            }
        }
        // 戻す前の状態を保存(間違えて戻しても、これで元に戻せる)
        Backup cur = new Backup(data, backupDir, world);
        if (cur.snapshot("prerestore", now) == null) throw new IOException("復元前の保存に失敗したので中止しました: " + cur.lastError);
        if (hasData) { clearDir(data, backupDir); extract(zip, "data/", data); }
        if (hasWorld && world != null) { clearDir(world, backupDir); extract(zip, "world/", world); }
        Files.deleteIfExists(backupDir.resolve(PENDING));
        return true;
    }

    private static void clearDir(Path dir, Path keep) throws IOException {
        if (!Files.isDirectory(dir)) { Files.createDirectories(dir); return; }
        Path k = keep.toAbsolutePath().normalize();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path c : ds) {
                Path n = c.toAbsolutePath().normalize();
                if (n.equals(k) || k.startsWith(n)) { if (n.equals(k)) continue; /* バックアップを含む親は中身だけ消す */ clearDir(n, k); continue; }
                deleteTree(c);
            }
        }
    }

    private static void deleteTree(Path p) throws IOException {
        if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(p, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException { Files.delete(f); return FileVisitResult.CONTINUE; }
            @Override public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException { Files.delete(d); return FileVisitResult.CONTINUE; }
        });
    }

    private static void extract(Path zip, String prefix, Path to) throws IOException {
        Path base = to.toAbsolutePath().normalize();
        Files.createDirectories(base);
        try (ZipFile zf = new ZipFile(zip.toFile())) {
            for (Enumeration<? extends ZipEntry> en = zf.entries(); en.hasMoreElements(); ) {
                ZipEntry e = en.nextElement();
                if (!e.getName().startsWith(prefix)) continue;
                String rel = e.getName().substring(prefix.length());
                if (rel.isEmpty()) continue;
                Path out = base.resolve(rel).normalize();
                if (!out.startsWith(base)) throw new IOException("不正なパスが含まれています: " + e.getName());   // zip slip 対策
                if (e.isDirectory()) { Files.createDirectories(out); continue; }
                Files.createDirectories(out.getParent());
                try (InputStream in = zf.getInputStream(e)) { Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING); }
                try { Files.setLastModifiedTime(out, java.nio.file.attribute.FileTime.fromMillis(e.getTime())); } catch (IOException ignore) { }
            }
        }
    }

    public String lastError() { return lastError; }
}
