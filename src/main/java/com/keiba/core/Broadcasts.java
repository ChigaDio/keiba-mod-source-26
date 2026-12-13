package com.keiba.core;

import java.util.*;

/**
 * 管理人からの全体通知(お知らせ)。管理Webで書くと、マイページ(バナー+お知らせ一覧)と、ゲーム中(チャット+タイトル)に届く。
 * 保存は Store(NS_META "broadcasts")。ゲーム側は「どこまで配ったか」を ID で覚えて、新しいものだけを配る。
 */
public final class Broadcasts {
    private static final String META = "broadcasts";
    public static final Map<String, String> KINDS = new LinkedHashMap<>();
    static { KINDS.put("info", "お知らせ"); KINDS.put("event", "イベント"); KINDS.put("warn", "注意"); KINDS.put("maint", "メンテナンス"); }
    public static final int MAX_TEXT = 300, KEEP = 100;

    private final Store store;
    private long seq;
    private final List<Map<String, Object>> items = new ArrayList<>();   // 新しい順

    public Broadcasts(Store store) {
        this.store = store;
        Map<String, Object> m = store.getMap(Store.NS_META, META);
        if (m != null) {
            seq = Json.l(m, "seq", 0);
            for (Object o : Json.list(m, "items")) items.add(Json.obj0(o));
        }
    }

    /** hours=表示する期間(0=ずっと)。game=ゲーム中にも配る。 */
    public synchronized long post(String kind, String title, String text, long hours, boolean game, String by, long now) {
        String t = text == null ? "" : text.replaceAll("[\\p{Cntrl}&&[^\\n]]", " ").trim();
        if (t.isEmpty()) throw new IllegalArgumentException("本文を入力してください");
        if (t.length() > MAX_TEXT) throw new IllegalArgumentException("本文は" + MAX_TEXT + "文字までです");
        String ti = title == null ? "" : title.replaceAll("[\\p{Cntrl}]", " ").trim();
        if (ti.length() > 40) throw new IllegalArgumentException("タイトルは40文字までです");
        if (!KINDS.containsKey(kind)) kind = "info";
        long id = ++seq;
        items.add(0, Json.map("id", id, "kind", kind, "title", ti, "text", t, "ms", now, "untilMs", hours <= 0 ? 0L : now + Math.min(hours, 24 * 365L) * 3_600_000L, "game", game, "by", by == null ? "" : by));
        while (items.size() > KEEP) items.remove(items.size() - 1);
        save();
        return id;
    }

    public synchronized boolean delete(long id) {
        boolean r = items.removeIf(m -> Json.l(m, "id", -1) == id);
        if (r) save();
        return r;
    }

    private static boolean live(Map<String, Object> m, long now) { long u = Json.l(m, "untilMs", 0); return u == 0 || u > now; }

    /** いま表示するもの(期限内)。新しい順。 */
    public synchronized List<Object> active(long now) {
        List<Object> l = new ArrayList<>();
        for (Map<String, Object> m : items) if (live(m, now)) l.add(m);
        return l;
    }
    /** 管理画面の履歴(期限切れも含む)。 */
    public synchronized List<Object> all() { return new ArrayList<>(items); }

    /** ゲーム中に配る分: after より新しいID・期限内・game=true。古い順。 */
    public synchronized List<Map<String, Object>> gameSince(long after, long now) {
        List<Map<String, Object>> l = new ArrayList<>();
        for (Map<String, Object> m : items) if (Json.l(m, "id", 0) > after && Json.b(m, "game", true) && live(m, now)) l.add(m);
        Collections.reverse(l);
        return l;
    }
    public synchronized long lastId() { return seq; }

    private void save() { store.putMap(Store.NS_META, META, Json.map("seq", seq, "items", new ArrayList<Object>(items))); }
}
