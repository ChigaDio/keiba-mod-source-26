package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.SpecialItems.Item;
import com.keiba.core.SpecialItems.Kind;
import com.keiba.core.SpecialItems.Spec;

import java.util.*;

/**
 * 闇市の管理(管理者だけ)。
 * <ul>
 * <li>GET black-items: アイテム一覧(標準・追加・強いエサ)と、全体の倍率の設定</li>
 * <li>POST black-items: アイテムの変更(標準の数値の上書き・販売停止)か、新しいアイテムの追加(create=true)</li>
 * <li>POST black-items/preview: 保存せずに、効果の説明文と値段を試し見</li>
 * <li>POST black-items/scale: 全体の倍率(key=price|effect|duration|feedMarkup|feedShop)を、かける(mult)か、指定(value)</li>
 * <li>DELETE black-items/&lt;id&gt;: 追加アイテムの削除、標準アイテムは「標準に戻す」</li>
 * <li>GET/POST/DELETE black-feeds[/&lt;id&gt;]: エサの効果・価格・非売品の変更と、新しいエサの追加</li>
 * </ul>
 */
public final class BlackAdminApi {
    private BlackAdminApi() {}

    private static final Map<String, String> SCALES = new LinkedHashMap<>();
    static {
        SCALES.put("price", "black.priceScale"); SCALES.put("effect", "black.boostScale"); SCALES.put("duration", "black.durScale");
        SCALES.put("feedMarkup", "black.feedMarkup"); SCALES.put("feedShop", "ranch.feedPriceScale");
    }

    private static Map<String, Object> err(String m) { return Json.map("ok", false, "error", m, "message", m); }

    static Object handle(Store store, String method, String[] seg, Map<String, Object> in) { return handle(store, null, method, seg, in); }

    static Object handle(Store store, BlackMarket bm, String method, String[] seg, Map<String, Object> in) {
        boolean write = method.equals("POST") || method.equals("PUT");
        boolean del = method.equals("DELETE");
        if (seg[0].equals("black-items")) {
            if (seg.length == 1) {
                if (method.equals("GET")) return itemsView();
                if (write) return saveItem(store, in);
            }
            if (seg.length == 2 && write && seg[1].equals("preview")) return preview(in);
            if (seg.length == 2 && write && seg[1].equals("scale")) return scale(store, in);
            if (seg.length == 2 && del) return deleteItem(store, seg[1]);
        } else if (seg[0].equals("black-passport")) {
            if (seg.length == 1 && method.equals("GET")) return passportView(store);
            if (seg.length == 2 && write && seg[1].equals("setting")) return passportSetting(store, in);
            if (seg.length == 2 && write && seg[1].equals("grant")) return passportGrant(bm, in);
        } else if (seg[0].equals("black-feeds")) {
            if (seg.length == 1) {
                if (method.equals("GET")) return feedsView();
                if (write) return saveFeed(store, in);
            }
            if (seg.length == 2 && del) return deleteFeed(store, seg[1]);
        }
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }

    // ------------------------------------------------------------------ 全体の設定

    private static Map<String, Object> scalesView() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : SCALES.entrySet()) {
            TradeSettings.Def d = TradeSettings.def(e.getValue());
            m.put(e.getKey(), Json.map("key", e.getValue(), "label", d.label, "note", d.note, "value", TradeSettings.get(e.getValue()), "def", d.def, "min", d.min, "max", d.max));
        }
        return m;
    }

    private static Object scale(Store store, Map<String, Object> in) {
        String key = SCALES.get(Json.str(in, "key", ""));
        if (key == null) return err("そんな倍率はありません");
        double cur = TradeSettings.get(key);
        double v = in.containsKey("value") ? Json.d(in, "value", cur) : cur * Json.d(in, "mult", 1);
        if (Double.isNaN(v) || v < 0) return err("倍率が正しくありません");
        v = Math.round(v * 10000) / 10000.0;
        TradeSettings.set(key, v);
        TradeSettings.save(store);
        Map<String, Object> out = itemsView();
        out.put("message", TradeSettings.def(key).label + "を ×" + SpecialItems.pct(TradeSettings.get(key)) + " にしました");
        return out;
    }

    // ------------------------------------------------------------------ 裏パスポート(値段・付与)

    /** 管理画面から変えられる、パスポートまわりの設定(キーは TradeSettings)。 */
    static final String[] PASSPORT_KEYS = { "black.passportPrice", "black.reissuePrice", "black.talkNeeded", "black.rank2Cost", "black.rank3Cost", "black.rank4Cost", "black.rank5Cost" };

    private static Map<String, Object> passportView(Store store) {
        List<Object> st = new ArrayList<>();
        for (String k : PASSPORT_KEYS) {
            TradeSettings.Def d = TradeSettings.def(k);
            st.add(Json.map("key", k, "label", d.label, "note", d.note, "value", TradeSettings.get(k), "def", d.def, "min", d.min, "max", d.max, "money", k.endsWith("Price") || k.endsWith("Cost")));
        }
        return Json.map("settings", st, "maxRank", SpecialItems.MAX_RANK);
    }

    private static Object passportSetting(Store store, Map<String, Object> in) {
        String key = Json.str(in, "key", "");
        if (!Arrays.asList(PASSPORT_KEYS).contains(key)) return err("そんな設定はありません");
        TradeSettings.Def d = TradeSettings.def(key);
        double v = Json.d(in, "value", Double.NaN);
        if (Double.isNaN(v) || v < d.min || v > d.max) return err("値が範囲外です(" + (long) d.min + "〜" + (long) d.max + ")");
        v = Math.round(v);
        TradeSettings.set(key, v);
        TradeSettings.save(store);
        Map<String, Object> out = passportView(store);
        out.put("ok", true);
        out.put("message", d.label + "を " + (key.endsWith("Price") || key.endsWith("Cost") ? Money.fmt((long) v) : (long) v) + " にしました");
        return out;
    }

    private static Object passportGrant(BlackMarket bm, Map<String, Object> in) {
        if (bm == null) return err("闇市はまだ使えません(取引機能が無効です)");
        String uuid = Json.str(in, "uuid", "");
        if (uuid.isEmpty()) return err("プレイヤーを選んでください");
        Ranch.Res r = bm.adminGrant(uuid, Json.i(in, "rank", 1), System.currentTimeMillis(), "admin-web");
        return Json.map("ok", r.ok, "message", r.message, "error", r.ok ? "" : r.message);
    }

    // ------------------------------------------------------------------ アイテム

    private static Map<String, Object> row(Item it, Spec s) {
        return Json.map("item", it.toMap(), "spec", s == null ? null : s.toMap(), "changed", BlackConfig.hasMod(it.id), "custom", BlackConfig.isCustom(it.id),
                "feed", it.kind == Kind.FEED, "baseDefault", s == null ? null : defaultPrice(s.id));
    }

    private static Long defaultPrice(String id) {
        for (Spec d : SpecialItems.defaults()) if (d.id.equals(id)) return d.price;
        return null;
    }

    private static Map<String, Object> itemsView() {
        List<Object> rows = new ArrayList<>();
        Map<String, Spec> byId = new LinkedHashMap<>();
        for (Spec s : SpecialItems.specs(true)) byId.put(s.id, s);
        for (Item it : SpecialItems.catalog()) rows.add(row(it, byId.get(it.id)));
        // 設定で止めている妨害アイテム
        if (!SpecialItems.sabotageEnabled()) for (Spec s : byId.values()) if (s.kind == Kind.SABOTAGE) rows.add(row(SpecialItems.build(s), s));
        rows.sort(Comparator.comparingInt((Object o) -> Json.i(Json.obj0(((Map<String, Object>) o).get("item")), "rank", 1)).thenComparing(o -> Json.str(Json.obj0(((Map<String, Object>) o).get("item")), "id", "")));
        List<Object> kinds = new ArrayList<>();
        for (Kind k : Kind.values()) if (k != Kind.PASSPORT && k != Kind.FEED) kinds.add(Json.map("kind", k.name(), "label", k.label));
        List<Object> coats = new ArrayList<>();
        for (String c : SpecialItems.COATS) coats.add(Json.map("id", c, "label", SpecialItems.coatName(c)));
        List<Object> stats = new ArrayList<>(); stats.add(Json.map("id", -1, "label", "全能力"));
        for (int i = 0; i < Stats.NAMES.length && i < 5; i++) stats.add(Json.map("id", i, "label", Stats.NAMES[i]));
        return Json.map("items", rows, "scales", scalesView(), "kinds", kinds, "coats", coats, "stats", stats, "maxRank", SpecialItems.MAX_RANK, "money", Money.K,
                "sabotage", SpecialItems.sabotageEnabled());
    }

    /** 標準アイテムの設計との差分(同じ値の項目は省く)。 */
    private static Map<String, Object> diff(Spec def, Spec now) {
        Map<String, Object> a = def.toMap(), b = now.toMap(), d = new LinkedHashMap<>();
        for (String k : b.keySet()) {
            if (k.equals("id") || k.equals("kind")) continue;
            if (!String.valueOf(a.get(k)).equals(String.valueOf(b.get(k)))) d.put(k, b.get(k));
        }
        return d;
    }

    private static Spec defaultSpec(String id) {
        for (Spec d : SpecialItems.defaults()) if (d.id.equals(id)) return d;
        return null;
    }

    private static Object saveItem(Store store, Map<String, Object> in) {
        String id = Json.str(in, "id", "").trim();
        try {
            if (Json.b(in, "create", false)) {
                if (BlackConfig.isCustom(id)) return err("そのIDのアイテムは、もうあります");
                Spec s = SpecialItems.fromRequest(in);
                BlackConfig.putCustom(s.id, s.toMap());
                BlackConfig.save(store);
                Map<String, Object> out = itemsView(); out.put("ok", true); out.put("message", "「" + s.name + "」を追加しました"); return out;
            }
            if (id.startsWith("feed:")) {   // 強いエサのアイテム: ランク・名前・販売停止だけ。効果と価格は「エサ」の欄
                Map<String, Object> mod = BlackConfig.itemMod(id); if (mod == null) mod = new LinkedHashMap<>();
                if (in.containsKey("rank")) mod.put("rank", Math.max(1, Math.min(SpecialItems.MAX_RANK, Json.i(in, "rank", 1))));
                if (in.containsKey("name")) { String n = Json.str(in, "name", "").trim(); if (!n.isEmpty()) mod.put("name", n.length() > 40 ? n.substring(0, 40) : n); }
                if (in.containsKey("hidden")) mod.put("hidden", Json.b(in, "hidden", false));
                BlackConfig.putItemMod(id, mod); BlackConfig.save(store);
                Map<String, Object> out = itemsView(); out.put("ok", true); out.put("message", "保存しました"); return out;
            }
            if (BlackConfig.isCustom(id)) {
                Map<String, Object> cur = new LinkedHashMap<>();
                for (Map<String, Object> m : BlackConfig.customItems()) if (id.equals(Json.str(m, "id", ""))) cur = m;
                Map<String, Object> merged = new LinkedHashMap<>(cur);
                for (Map.Entry<String, Object> e : in.entrySet()) if (!e.getKey().equals("id") && !e.getKey().equals("kind") && !e.getKey().equals("create")) merged.put(e.getKey(), e.getValue());
                Spec s = SpecialItems.fromRequest(merged);
                BlackConfig.putCustom(id, s.toMap()); BlackConfig.save(store);
                Map<String, Object> out = itemsView(); out.put("ok", true); out.put("message", "保存しました"); return out;
            }
            Spec def = defaultSpec(id);
            if (def == null) return err("そのアイテムはありません");
            Spec now = defaultSpec(id);
            SpecialItems.patch(now, in);
            SpecialItems.validate(now);
            BlackConfig.putItemMod(id, diff(def, now)); BlackConfig.save(store);
            Map<String, Object> out = itemsView(); out.put("ok", true); out.put("message", "保存しました"); return out;
        } catch (IllegalArgumentException e) { return err(e.getMessage()); }
    }

    /** 保存せずに、いまの入力での説明文・値段を返す。 */
    private static Object preview(Map<String, Object> in) {
        String id = Json.str(in, "id", "").trim();
        try {
            Spec s;
            if (Json.b(in, "create", false)) {
                Map<String, Object> m = new LinkedHashMap<>(in);
                if (Json.str(m, "id", "").isEmpty()) m.put("id", "preview_item");
                if (Json.str(m, "name", "").isEmpty()) m.put("name", "(名前)");
                s = SpecialItems.fromRequest(m);
            } else {
                s = null;
                for (Spec c : SpecialItems.specs(true)) if (c.id.equals(id)) s = c;
                if (s == null) return err("そのアイテムはありません");
                SpecialItems.patch(s, in);
                SpecialItems.validate(s);
            }
            Item it = SpecialItems.build(s);
            return Json.map("ok", true, "item", it.toMap());
        } catch (IllegalArgumentException e) { return err(e.getMessage()); }
    }

    private static Object deleteItem(Store store, String id) {
        if (BlackConfig.isCustom(id)) { BlackConfig.removeCustom(id); BlackConfig.save(store); Map<String, Object> o = itemsView(); o.put("ok", true); o.put("message", "削除しました(持っている人のアイテムは使えなくなります。やめるだけなら「販売停止」が安全です)"); return o; }
        if (BlackConfig.hasMod(id)) { BlackConfig.resetItem(id); BlackConfig.save(store); Map<String, Object> o = itemsView(); o.put("ok", true); o.put("message", "標準に戻しました"); return o; }
        return err("戻す変更も、削除できるアイテムもありません(標準のアイテムは削除できません。やめるときは「販売停止」にしてください)");
    }

    // ------------------------------------------------------------------ エサ

    private static Map<String, Object> feedsView() {
        Map<String, Object> scales = new LinkedHashMap<>();
        for (String k : new String[]{"ranch.feedPriceScale", "feed.premiumMul", "black.feedMarkup"}) {
            TradeSettings.Def d = TradeSettings.def(k);
            scales.put(k, Json.map("key", k, "label", d.label, "note", d.note, "value", TradeSettings.get(k), "def", d.def, "min", d.min, "max", d.max));
        }
        List<Object> stats = new ArrayList<>(); stats.add(Json.map("id", -1, "label", "なし"));
        for (int i = 0; i < Stats.NAMES.length && i < 5; i++) stats.add(Json.map("id", i, "label", Stats.NAMES[i]));
        stats.add(Json.map("id", 5, "label", "全般"));
        return Json.map("items", BlackConfig.describeFeeds(), "scales", scales, "stats", stats);
    }

    private static final java.util.regex.Pattern FEED_ID = java.util.regex.Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private static Object saveFeed(Store store, Map<String, Object> in) {
        String id = Json.str(in, "id", "").trim().toLowerCase(Locale.ROOT);
        boolean create = Json.b(in, "create", false);
        if (create) {
            if (!FEED_ID.matcher(id).matches()) return err("エサのIDは、マイクラのアイテム名(例: minecraft:cookie)で入れてください");
            if (Training.FEEDS.containsKey(id)) return err("そのエサは、もうあります");
            if (Json.str(in, "label", "").trim().isEmpty()) return err("エサの名前を入れてください");
        } else if (!Training.FEEDS.containsKey(id)) return err("そのエサはありません");
        Map<String, Object> mod = BlackConfig.feedMod(id); if (mod == null) mod = new LinkedHashMap<>();
        Training.Feed def = BlackConfig.defaultFeed(id);
        String[] ints = {"fatigue", "health", "mood", "fullness", "buffKind", "buffMin"};
        for (String k : ints) if (in.containsKey(k)) mod.put(k, Json.l(in, k, 0));
        if (in.containsKey("buffMul")) mod.put("buffMul", Json.d(in, "buffMul", 1));
        if (in.containsKey("label")) { String n = Json.str(in, "label", "").trim(); if (!n.isEmpty()) mod.put("label", n.length() > 30 ? n.substring(0, 30) : n); }
        if (in.containsKey("price")) mod.put("price", Math.max(0, Json.l(in, "price", 0)));
        if (in.containsKey("premium")) { int p = Json.i(in, "premium", -1); mod.put("premium", p > 0 ? 1 : p == 0 ? 0 : -1); }
        if (create) mod.putIfAbsent("price", 30L * Money.K);
        if (def != null) mod.entrySet().removeIf(e -> sameAsDefault(id, def, e.getKey(), e.getValue()));
        BlackConfig.putFeed(id, mod);
        BlackConfig.save(store);
        Map<String, Object> out = feedsView(); out.put("ok", true); out.put("message", create ? "エサを追加しました" : "保存しました");
        return out;
    }

    private static boolean sameAsDefault(String id, Training.Feed d, String k, Object v) {
        switch (k) {
            case "label": return d.label.equals(v);
            case "fatigue": return num(v) == d.fatigue;
            case "health": return num(v) == d.health;
            case "mood": return num(v) == d.mood;
            case "fullness": return num(v) == d.fullness;
            case "buffKind": return num(v) == d.buffKind;
            case "buffMul": return Math.abs(num(v) - d.buffMul) < 1e-9;
            case "buffMin": return num(v) == d.buffMs / 60_000L;
            case "price": { Long p = BlackConfig.defaultFeedPrice(id); return p != null && num(v) == p; }
            case "premium": return num(v) < 0;
            default: return false;
        }
    }
    private static double num(Object v) { return v instanceof Number n ? n.doubleValue() : Double.NaN; }

    private static Object deleteFeed(Store store, String id) {
        if (BlackConfig.isCustomFeed(id)) { BlackConfig.resetFeed(id); BlackConfig.save(store); Map<String, Object> o = feedsView(); o.put("ok", true); o.put("message", "エサを削除しました"); return o; }
        if (BlackConfig.feedMod(id) != null) { BlackConfig.resetFeed(id); BlackConfig.save(store); Map<String, Object> o = feedsView(); o.put("ok", true); o.put("message", "標準に戻しました"); return o; }
        return err("標準のエサは削除できません(変えたところが無いので、戻すものもありません)");
    }
}
