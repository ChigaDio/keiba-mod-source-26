package com.keiba.core;

import java.util.*;

/** プレイヤーの名簿(UUID→名前・最終ログイン)。ゲームに入ったときに記録し、管理画面の一覧に使う。 */
public final class Players {
    private Players() {}

    private static final java.util.concurrent.ConcurrentHashMap<String, Long> LAST_TOUCH = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long TOUCH_INTERVAL_MS = 5 * 60_000L;

    /** 名簿に記録する。画面を開くたびに呼ばれるので、同じプレイヤーは5分に1回だけ書く。 */
    public static void touch(Store s, String uuid, String name) {
        if (uuid == null || uuid.isEmpty()) return;
        long now = System.currentTimeMillis();
        String key = System.identityHashCode(s) + ":" + uuid + ":" + name;
        Long last = LAST_TOUCH.get(key);
        if (last != null && now - last < TOUCH_INTERVAL_MS) return;
        LAST_TOUCH.put(key, now);
        s.putMap(Store.NS_PLAYERS, uuid, Json.map("uuid", uuid, "name", name == null ? "" : name, "lastSeen", System.currentTimeMillis()));
    }

    /** 間引きなしで名簿に書く(管理画面での名前変更用)。 */
    public static void set(Store s, String uuid, String name) {
        s.putMap(Store.NS_PLAYERS, uuid, Json.map("uuid", uuid, "name", name == null ? "" : name, "lastSeen", System.currentTimeMillis()));
    }

    /** 名簿・財布・牧場・馬の持ち主・馬券のいずれかに現れるすべてのプレイヤーUUID。 */
    public static Set<String> allIds(GameData data) {
        Set<String> ids = new TreeSet<>();
        ids.addAll(data.store.ids(Store.NS_PLAYERS));
        ids.addAll(data.store.ids(Store.NS_WALLETS));
        ids.addAll(data.store.ids(Store.NS_FARMS));
        for (String o : data.horseCountByOwner().keySet()) if (!o.isEmpty()) ids.add(o);
        return ids;
    }

    /** 表示名。名簿 → 馬の所有者名 → UUID の順に探す。 */
    public static String nameOf(GameData data, String uuid) {
        Map<String, Object> m = data.store.getMap(Store.NS_PLAYERS, uuid);
        if (m != null && !Json.str(m, "name", "").isEmpty()) return Json.str(m, "name", "");
        Map<String, Object> f = data.store.getMap(Store.NS_FARMS, uuid);
        if (f != null && !Json.str(f, "ownerName", "").isEmpty()) return Json.str(f, "ownerName", "");
        String hn = data.ownerNameOf(uuid);
        return hn != null ? hn : uuid;
    }
}
