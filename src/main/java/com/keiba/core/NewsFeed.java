package com.keiba.core;

import java.util.*;

/**
 * ニュース(競馬新聞の「出来事」欄・配信のティッカー用)。レースの結果、波乱、万馬券的中、一口馬主の募集、引退式などを
 * 新しい順に最大 keep.news 件だけ残す。NS_META の "news" に保存。
 */
public final class NewsFeed {
    public static int max() { return TradeSettings.i("keep.news"); }
    private final Store store;
    private List<Object> items;
    private long seq;

    public NewsFeed(Store store) { this.store = store; }

    private synchronized void load() {
        if (items != null) return;
        Map<String, Object> m = store.getMap(Store.NS_META, "news");
        items = m == null ? new ArrayList<>() : new ArrayList<>(Json.list(m, "items"));
        seq = m == null ? 0 : Json.l(m, "seq", 0);
    }

    /** kind: race / upset / payout / club / ceremony / event / info。link は画面の遷移先(任意)。 */
    public synchronized void add(String kind, String text, String link, long nowMs) {
        load();
        Map<String, Object> it = Json.map("id", ++seq, "ms", nowMs, "kind", kind, "text", text, "link", link == null ? "" : link);
        if (Underground.ctx()) it.put("ug", true);   // 地下競馬のニュース(裏パスポートが無い人には出さない)
        items.add(0, it);
        while (items.size() > max()) items.remove(items.size() - 1);
        store.putMap(Store.NS_META, "news", Json.map("seq", seq, "items", items));
    }

    public synchronized List<Object> list(int limit) {
        load();
        return new ArrayList<>(items.subList(0, Math.min(Math.max(0, limit), items.size())));
    }

    /** ugOk=false なら、地下競馬のニュースを除く(裏パスポートが無い人用)。 */
    @SuppressWarnings("unchecked")
    public synchronized List<Object> list(int limit, boolean ugOk) {
        load();
        List<Object> out = new ArrayList<>();
        for (Object o : items) {
            if (!ugOk && o instanceof Map && Json.b((Map<String, Object>) o, "ug", false)) continue;
            out.add(o);
            if (out.size() >= limit) break;
        }
        return out;
    }

    public synchronized long lastId() { load(); return seq; }
}
