package com.keiba.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 1ドキュメント=1ファイル(root/ns/id.json)。書き込みは一時ファイル経由で原子的に置換する。メモリにもキャッシュする。 */
public final class JsonFileStore implements Store {
    private final Path root;
    private final Map<String, Map<String, String>> cache = new ConcurrentHashMap<>();

    private final boolean async;
    /** 書き出し待ち(ns + 区切り + id → 中身。null は削除)。同じ書類への書き込みは最後の1回にまとまる。 */
    private final Map<String, String> pending = new java.util.LinkedHashMap<>();
    private final Object flushLock = new Object();
    private volatile boolean closed;
    private static final java.util.List<java.lang.ref.WeakReference<JsonFileStore>> LIVE = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static boolean hookSet;
    /** 並べ替え済みのid一覧の控え(書類が増減したときだけ作り直す)。 */
    private final Map<String, List<String>> sortedIds = new ConcurrentHashMap<>();

    public JsonFileStore(Path root) { this(root, false); }

    /**
     * async=true なら、書き込みはメモリに即反映してファイルへは約0.3秒ごとにまとめて書く(Webの応答がディスク待ちで止まらない)。
     * 止めるときと、バックアップの直前(Backup)には必ず書き出す。強制終了のときは、最後の0.3秒ぶんが失われうる。
     */
    public JsonFileStore(Path root, boolean async) {
        this.root = root; this.async = async;
        try { Files.createDirectories(root); } catch (IOException e) { throw new UncheckedIOException(e); }
        if (async) {
            LIVE.add(new java.lang.ref.WeakReference<>(this));
            synchronized (JsonFileStore.class) {
                if (!hookSet) { hookSet = true; Runtime.getRuntime().addShutdownHook(new Thread(JsonFileStore::flushAll, "keiba-store-flush")); }
            }
            Thread t = new Thread(() -> {
                while (!closed) {
                    try { Thread.sleep(300); } catch (InterruptedException e) { return; }
                    try { flush(); } catch (RuntimeException e) { /* 次の回にもう一度 */ }
                }
            }, "keiba-store-writer");
            t.setDaemon(true); t.start();
        }
    }

    /** 書き出し待ちを全部ファイルへ。 */
    public static void flushAll() { for (java.lang.ref.WeakReference<JsonFileStore> w : LIVE) { JsonFileStore st = w.get(); if (st != null) st.flush(); } }

    /** 書き出し待ちをいまファイルへ書く。 */
    public void flush() {
        if (!async) return;
        synchronized (flushLock) {
            Map<String, String> batch;
            synchronized (pending) { if (pending.isEmpty()) return; batch = new java.util.LinkedHashMap<>(pending); pending.clear(); }
            RuntimeException first = null;
            for (Map.Entry<String, String> e : batch.entrySet()) {
                int i = e.getKey().indexOf('\0');
                String ns = e.getKey().substring(0, i), id = e.getKey().substring(i + 1);
                try { if (e.getValue() == null) deleteNow(ns, id); else writeNow(ns, id, e.getValue()); }
                catch (RuntimeException ex) { synchronized (pending) { pending.putIfAbsent(e.getKey(), e.getValue()); } if (first == null) first = ex; }
            }
            if (first != null) throw first;
        }
    }

    /**
     * ファイル名にする。ASCIIの英数字と _ - . 以外(日本語など)は %XXXX にする。
     * (日本語のままだと、LANG が C のサーバー(systemd・Docker など)でファイル名を作れず、日本語のIDが保存できない)
     */
    private static String safe(String id) {
        StringBuilder sb = new StringBuilder();
        for (char c : id.toCharArray()) {
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.') sb.append(c);
            else sb.append('%').append(String.format("%04x", (int) c));
        }
        return sb.toString();
    }

    /** 以前の版の名前(日本語などをそのままファイル名にしていた)。読み込みと掃除のためだけに使う。 */
    private static String legacy(String id) {
        StringBuilder sb = new StringBuilder();
        for (char c : id.toCharArray()) {
            if (Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.') sb.append(c);
            else sb.append('%').append(String.format("%04x", (int) c));
        }
        return sb.toString();
    }

    private static void removeLegacy(Path dir, String id) {
        String lg = legacy(id);
        if (lg.equals(safe(id))) return;
        try { Files.deleteIfExists(dir.resolve(lg + ".json")); } catch (IOException | java.nio.file.InvalidPathException ignore) { }
    }

    private static boolean isLegacyName(String name) {
        for (int i = 0; i < name.length(); i++) if (name.charAt(i) > 127) return true;
        return false;
    }

    private static String unsafe(String f) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < f.length(); i++) {
            char c = f.charAt(i);
            if (c == '%' && i + 5 <= f.length()) {
                try { sb.append((char) Integer.parseInt(f.substring(i + 1, i + 5), 16)); i += 4; continue; } catch (NumberFormatException ignore) { }
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private Map<String, String> nsCache(String ns) {
        return cache.computeIfAbsent(ns, k -> {
            Map<String, String> m = new ConcurrentHashMap<>();
            Path dir = root.resolve(safe(ns));
            if (Files.isDirectory(dir)) {
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.json")) {
                    for (Path p : ds) {
                        String name = p.getFileName().toString();
                        String id = unsafe(name.substring(0, name.length() - 5));
                        String body = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                        if (isLegacyName(name)) m.putIfAbsent(id, body); else m.put(id, body);     // 新旧の両方があれば新しいほう
                    }
                } catch (IOException e) { throw new UncheckedIOException(e); }
            }
            return m;
        });
    }

    private void writeNow(String ns, String id, String json) {
        Path dir = root.resolve(safe(ns));
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve(safe(id) + ".json.tmp");
            Path dst = dir.resolve(safe(id) + ".json");
            Files.write(tmp, json.getBytes(StandardCharsets.UTF_8));
            try { Files.move(tmp, dst, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp, dst, StandardCopyOption.REPLACE_EXISTING); }
            removeLegacy(dir, id);
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private void deleteNow(String ns, String id) {
        try { Files.deleteIfExists(root.resolve(safe(ns)).resolve(safe(id) + ".json")); } catch (IOException e) { throw new UncheckedIOException(e); }
        removeLegacy(root.resolve(safe(ns)), id);
    }

    @Override
    public void put(String ns, String id, String json) {
        Map<String, String> c = nsCache(ns);
        if (json.equals(c.get(id))) return;                       // 変わっていなければ何もしない
        boolean isNew;
        if (async) {
            synchronized (pending) { isNew = c.put(id, json) == null; pending.put(ns + '\0' + id, json); }
        } else {
            synchronized (this) { writeNow(ns, id, json); isNew = c.put(id, json) == null; }
        }
        if (isNew) synchronized (sortedIds) { sortedIds.remove(ns); }
    }

    @Override
    public String get(String ns, String id) { return nsCache(ns).get(id); }

    @Override
    public boolean delete(String ns, String id) {
        Map<String, String> c = nsCache(ns);
        boolean had;
        if (async) {
            synchronized (pending) { had = c.remove(id) != null; pending.put(ns + '\0' + id, null); }
        } else {
            synchronized (this) { had = c.remove(id) != null; deleteNow(ns, id); }
        }
        if (had) synchronized (sortedIds) { sortedIds.remove(ns); }
        return had;
    }

    @Override
    public List<String> ids(String ns) {
        synchronized (sortedIds) {
            List<String> l = sortedIds.get(ns);
            if (l == null) {
                l = new ArrayList<>(nsCache(ns).keySet());
                java.util.Collections.sort(l);
                sortedIds.put(ns, l);
            }
            return new ArrayList<>(l);
        }
    }

    @Override
    public void close() { flush(); closed = true; }
}
