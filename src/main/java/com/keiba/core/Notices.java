package com.keiba.core;

import java.util.*;

/** プレイヤーごとの「お知らせ」(レース結果・故障・訃報など)。Webのマイページで読める。直近40件だけ残す。 */
public final class Notices {
    private Notices() {}

    public static int max() { return TradeSettings.i("keep.notices"); }

    /** kind: result / info / warn / death */
    public static synchronized void add(Store s, String uuid, String kind, String text, long nowMs) {
        if (uuid == null || uuid.isEmpty()) return;
        List<Object> list = new ArrayList<>(Json.list(load(s, uuid), "items"));
        list.add(0, Json.map("ms", nowMs, "kind", kind, "text", text));
        while (list.size() > max()) list.remove(list.size() - 1);
        s.putMap(Store.NS_NOTICES, uuid, Json.map("items", list));
    }

    public static synchronized List<Object> list(Store s, String uuid, int limit) {
        List<Object> l = Json.list(load(s, uuid), "items");
        return new ArrayList<>(l.subList(0, Math.min(limit, l.size())));
    }

    private static Map<String, Object> load(Store s, String uuid) {
        Map<String, Object> m = s.getMap(Store.NS_NOTICES, uuid);
        return m == null ? new LinkedHashMap<>() : m;
    }
}
