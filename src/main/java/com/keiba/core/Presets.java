package com.keiba.core;

import java.util.*;

/**
 * 設定のプリセット(取引の設定の全項目を、名前をつけていくつか保存して、あとで読み込める)。
 * 保存するのは「変えた項目」(TradeSettings の上書き値)。読み込むと、いまの設定をこの内容に置き換える(ほかの項目は標準値)。
 * 読み込む前のいまの設定は、自動で「(直前の設定)」として残す。
 */
public final class Presets {
    private Presets() {}

    static final String META_ID = "settingpresets";
    public static final String BACKUP_NAME = "(直前の設定)";
    public static final int MAX = 30;

    @SuppressWarnings("unchecked")
    private static Map<String, Object> doc(Store s) {
        Map<String, Object> m = s.getMap(Store.NS_META, META_ID);
        if (m == null) m = new LinkedHashMap<>();
        if (!(m.get("items") instanceof Map)) m.put("items", new LinkedHashMap<String, Object>());
        return m;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> items(Map<String, Object> d) { return (Map<String, Object>) d.get("items"); }

    /** 一覧(新しい順)。 */
    public static List<Object> list(Store s) {
        Map<String, Object> it = items(doc(s));
        List<Map<String, Object>> l = new ArrayList<>();
        for (Map.Entry<String, Object> e : it.entrySet()) {
            Map<String, Object> p = (Map<String, Object>) e.getValue();
            l.add(Json.map("name", e.getKey(), "note", Json.str(p, "note", ""), "savedMs", Json.l(p, "savedMs", 0), "count", (long) Json.obj(p, "values").size()));
        }
        l.sort((a, b) -> Long.compare(Json.l(b, "savedMs", 0), Json.l(a, "savedMs", 0)));
        return new ArrayList<>(l);
    }

    private static String clean(String name) {
        String n = name == null ? "" : name.replaceAll("[\\p{Cntrl}]", "").trim();
        if (n.length() > 40) n = n.substring(0, 40);
        return n;
    }

    /** いまの設定を、その名前で保存する(同じ名前なら上書き)。 */
    public static String save(Store s, String name, String note, long now) {
        String n = clean(name);
        if (n.isEmpty()) throw new IllegalArgumentException("プリセットの名前を入れてください");
        Map<String, Object> d = doc(s), it = items(d);
        if (!it.containsKey(n) && it.size() >= MAX) throw new IllegalArgumentException("プリセットは " + MAX + " 個までです。いらないものを消してください");
        Map<String, Object> vals = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : TradeSettings.toMap().entrySet()) if (TradeSettings.isSet(e.getKey())) vals.put(e.getKey(), e.getValue());
        it.put(n, Json.map("note", note == null ? "" : note.trim(), "savedMs", now, "values", vals));
        s.putMap(Store.NS_META, META_ID, d);
        return n;
    }

    /** 読み込む。戻り値=設定の項目数。 */
    @SuppressWarnings("unchecked")
    public static Map<String, Double> values(Store s, String name) {
        Map<String, Object> p = (Map<String, Object>) items(doc(s)).get(name);
        if (p == null) throw new IllegalArgumentException("そのプリセットはありません");
        Map<String, Double> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : Json.obj(p, "values").entrySet())
            if (e.getValue() instanceof Number num && TradeSettings.def(e.getKey()) != null) out.put(e.getKey(), num.doubleValue());
        return out;
    }

    public static boolean delete(Store s, String name) {
        Map<String, Object> d = doc(s);
        boolean ok = items(d).remove(name) != null;
        if (ok) s.putMap(Store.NS_META, META_ID, d);
        return ok;
    }

    /**
     * プリセットを読み込む。いまの設定を「(直前の設定)」に残してから、全項目をプリセットの内容に置き換える。
     * 馬の年齢は保つ。戻り値は { changed, agesKept }。
     */
    public static Map<String, Object> load(GameData data, TradeHub hub, String name, long now) {
        Map<String, Double> vals = values(data.store, name);
        if (!BACKUP_NAME.equals(name)) save(data.store, BACKUP_NAME, "プリセット「" + name + "」を読み込む直前の設定", now);
        Map<String, Object> r = OpsTune.replaceAll(data, hub, vals, now);
        r.put("count", (long) vals.size());
        return r;
    }
}
