package com.keiba.core;

import java.util.*;

/**
 * 画面の左下に出る、消えていくログ(ファンレターが届いた・請求書が届いた、など。今後の通知もここへ)。
 * 人ごとに最近のログだけを覚える(再起動で消えてよい)。ゲーム内は mc が1秒ごとに新しい分を送り、マイページは取りに来る。
 */
public final class GameLog {
    public static final class Entry {
        public final long id, ms;
        public final String kind, text;
        Entry(long id, long ms, String kind, String text) { this.id = id; this.ms = ms; this.kind = kind; this.text = text; }
        public Map<String, Object> toMap() { return Json.map("id", id, "ms", ms, "kind", kind, "text", text); }
    }

    private final Map<String, Deque<Entry>> logs = new HashMap<>();
    private long seq;

    public static final int KEEP = 30;
    public static final long MAX_AGE_MS = 10 * 60_000L;

    /** kind: letter / invoice / info / warn など(色分け用)。 */
    public synchronized void add(String uuid, String kind, String text, long now) {
        if (uuid == null || uuid.isEmpty() || text == null || text.isEmpty()) return;
        Deque<Entry> q = logs.computeIfAbsent(uuid, k -> new ArrayDeque<>());
        q.addLast(new Entry(++seq, now, kind == null ? "info" : kind, text.length() > 120 ? text.substring(0, 120) + "…" : text));
        while (q.size() > KEEP) q.removeFirst();
    }

    /** afterId より新しい(古すぎない)ログ。 */
    public synchronized List<Entry> since(String uuid, long afterId, long now) {
        List<Entry> out = new ArrayList<>();
        Deque<Entry> q = logs.get(uuid);
        if (q == null) return out;
        for (Entry e : q) if (e.id > afterId && now - e.ms <= MAX_AGE_MS) out.add(e);
        return out;
    }

    public synchronized long lastId() { return seq; }

    public synchronized List<Object> sinceMaps(String uuid, long afterId, long now) {
        List<Object> l = new ArrayList<>();
        for (Entry e : since(uuid, afterId, now)) l.add(e.toMap());
        return l;
    }
}
