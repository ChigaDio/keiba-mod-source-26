package com.keiba.web;

import com.keiba.core.*;

import java.util.*;

/** 管理Webの「ユーザー情報」。1人ぶんの所持金・銀行・馬・ギャング・ジョブ・バベルなどをまとめて返し、検索とお気に入りを受け持つ。 */
final class UserInfoApi {
    private UserInfoApi() { }

    static final String FAV_KEY = "adminFavUsers";
    static final int FAV_MAX = 60;
    static final int SEARCH_MAX = 40;

    /** GET userinfo → お気に入り一覧 / GET userinfo/search?q= → 検索 / GET userinfo/&lt;uuid&gt; → 1人ぶん / POST userinfo/fav {uuid,on}。 */
    static Object handle(GameData data, Economy eco, TradeHub hub, String method, String[] seg, Map<String, Object> in, String q, long now) {
        if (seg.length == 1) return Json.map("favorites", cards(data, eco, hub, favorites(data), now), "total", (long) Players.allIds(data).size(), "now", now);
        String sub = seg[1];
        if (sub.equals("search")) return Json.map("items", cards(data, eco, hub, search(data, q == null ? "" : q), now), "q", q == null ? "" : q);
        if (sub.equals("fav")) {
            if (!method.equals("POST")) throw new WebAdmin.HttpError(405, "未対応の操作です");
            String u = Json.str(in, "uuid", "");
            if (!Players.allIds(data).contains(u)) throw new WebAdmin.HttpError(404, "そのユーザーはいません");
            List<String> f = favorites(data);
            boolean on = Json.b(in, "on", !f.contains(u));
            f.remove(u);
            if (on) { f.add(0, u); if (f.size() > FAV_MAX) throw new WebAdmin.HttpError(400, "お気に入りは" + FAV_MAX + "人までです"); }
            saveFavorites(data, f);
            return Json.map("ok", true, "fav", on, "count", (long) f.size());
        }
        if (!method.equals("GET")) throw new WebAdmin.HttpError(405, "未対応の操作です");
        return detail(data, eco, hub, sub, now);
    }

    static List<String> favorites(GameData data) {
        Map<String, Object> m = data.store.getMap(Store.NS_META, FAV_KEY);
        List<String> l = new ArrayList<>();
        if (m != null && m.get("list") instanceof List) for (Object o : (List<?>) m.get("list")) if (o != null && !l.contains(String.valueOf(o))) l.add(String.valueOf(o));
        return l;
    }

    private static void saveFavorites(GameData data, List<String> l) { data.store.putMap(Store.NS_META, FAV_KEY, Json.map("list", new ArrayList<Object>(l))); }

    /** 名前の一部(大文字小文字を区別しない)かUUIDの先頭で探す。空なら最近来た順。 */
    static List<String> search(GameData data, String q) {
        String k = q.trim().toLowerCase(Locale.ROOT);
        List<String[]> hit = new ArrayList<>();   // {sortKey(降順), uuid}
        for (String id : Players.allIds(data)) {
            String name = Players.nameOf(data, id);
            boolean ok = k.isEmpty() || name.toLowerCase(Locale.ROOT).contains(k) || id.toLowerCase(Locale.ROOT).startsWith(k) || id.toLowerCase(Locale.ROOT).replace("-", "").startsWith(k.replace("-", ""));
            if (!ok) continue;
            Map<String, Object> pm = data.store.getMap(Store.NS_PLAYERS, id);
            long seen = pm == null ? 0 : Json.l(pm, "lastSeen", 0);
            boolean exact = name.equalsIgnoreCase(q.trim());
            hit.add(new String[]{(exact ? "9" : "0") + String.format("%020d", seen), id});
        }
        hit.sort((a, b) -> b[0].compareTo(a[0]));
        List<String> out = new ArrayList<>();
        for (String[] h : hit) { out.add(h[1]); if (out.size() >= SEARCH_MAX) break; }
        return out;
    }

    private static boolean online(GameData data, String uuid) {
        try { return data.gang != null && data.gang.onlineList != null && data.gang.onlineList.get().contains(uuid); } catch (RuntimeException e) { return false; }
    }

    /** 一覧用の1行(所持金・預金・馬の数・組織・ジョブ・最後に来た時刻)。 */
    static List<Object> cards(GameData data, Economy eco, TradeHub hub, List<String> ids, long now) {
        List<Object> out = new ArrayList<>();
        Map<String, Integer> hc = data.horseCountByOwner();
        List<String> fav = favorites(data);
        for (String id : ids) {
            if (!Players.allIds(data).contains(id)) continue;
            Map<String, Object> pm = data.store.getMap(Store.NS_PLAYERS, id);
            Gang.Org o = data.gang == null ? null : data.gang.orgOf(id);
            Jobs.Profile p = data.jobs == null ? null : data.jobs.profile(id);
            out.add(Json.map("uuid", id, "name", Players.nameOf(data, id), "fav", fav.contains(id), "online", online(data, id),
                    "lastSeen", pm == null ? 0L : Json.l(pm, "lastSeen", 0), "wallet", eco.balance(id), "bank", data.bank == null ? 0L : data.bank.balance(id),
                    "horses", (long) hc.getOrDefault(id, 0), "gang", o == null ? "" : o.name, "job", p == null || p.job == null ? "" : p.job.label + " " + p.rank));
        }
        return out;
    }

    /** 1人ぶんの全部。各ブロックは「無い」ときも空のまま入れる(画面側で分岐を減らすため)。 */
    static Map<String, Object> detail(GameData data, Economy eco, TradeHub hub, String uuid, long now) {
        if (!Players.allIds(data).contains(uuid)) throw new WebAdmin.HttpError(404, "ユーザーが見つかりません");
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Object> pm = data.store.getMap(Store.NS_PLAYERS, uuid);
        out.put("uuid", uuid); out.put("name", Players.nameOf(data, uuid)); out.put("fav", favorites(data).contains(uuid)); out.put("online", online(data, uuid));
        out.put("lastSeen", pm == null ? 0L : Json.l(pm, "lastSeen", 0)); out.put("now", now);
        out.put("wallet", eco.balance(uuid));
        out.put("account", data.store.getMap(Store.NS_ACCOUNTS, uuid) != null);

        // 銀行
        if (data.bank != null) {
            Map<String, Object> b = data.bank.view(uuid, now);
            out.put("bank", Json.map("on", b.get("on"), "balance", b.get("balance"), "rankName", ((Map<?, ?>) b.get("rank")).get("name"), "rank", ((Map<?, ?>) b.get("rank")).get("rank"),
                    "score", b.get("score"), "loan", b.get("loan"), "owed", b.get("owed"), "overdue", b.get("overdue"), "dueMin", b.get("dueMin"), "loanLimit", b.get("loanLimit"),
                    "interestTotal", ((Map<?, ?>) b.get("rank")).get("interestTotal")));
        }

        // 馬
        List<Object> horses = new ArrayList<>();
        long earn = 0; int wins = 0, runs = 0, g1 = 0, active = 0, retired = 0;
        for (Horse h : data.horsesOf(uuid)) {
            earn += h.earnings; wins += h.wins; runs += h.runs; g1 += h.g1Wins; if (h.retired) retired++; else active++;
            if (horses.size() < 80) horses.add(Json.map("id", h.id, "name", h.name, "sex", h.sex.name(), "retired", h.retired, "wins", h.wins, "runs", h.runs, "g1Wins", h.g1Wins,
                    "earnings", h.earnings, "temper", h.temper.label, "growth", h.growth.label, "hallOfFame", h.hallOfFameMs > 0, "location", h.location.name()));
        }
        out.put("horses", Json.map("items", horses, "count", (long) (active + retired), "active", (long) active, "retired", (long) retired, "wins", (long) wins, "runs", (long) runs, "g1Wins", (long) g1, "earnings", earn));

        // 馬券
        out.put("tickets", slim(new WebPlayers(data, eco).ticketSummary(uuid, 8)));

        // 牧場
        Farm farm = Farm.load(data.store, uuid);
        List<Object> fl = new ArrayList<>();
        for (Farm.Facility f : Farm.Facility.values()) fl.add(Json.map("label", f.label, "level", (long) farm.level(f)));
        out.put("farm", fl);

        // ギャング
        Gang.Org o = data.gang == null ? null : data.gang.orgOf(uuid);
        if (o == null) out.put("gang", Json.map("in", false));
        else {
            Gang.Role me = data.gang.roleOf(uuid);
            List<Object> npcs = new ArrayList<>();
            for (Gang.Npc n : o.npcs) npcs.add(Json.map("name", n.name, "lv", (long) n.lv, "task", n.task.label, "rank", (long) n.rank));
            out.put("gang", Json.map("in", true, "id", o.id, "name", o.name, "role", me == null ? "" : me.label, "rank", (long) o.rank(), "rep", o.rep, "treasury", o.treasury,
                    "members", (long) o.members.size(), "npcCount", (long) o.npcs.size(), "npcs", npcs));
        }

        // ジョブ
        Jobs.Profile p = data.jobs == null ? null : data.jobs.profile(uuid);
        if (p == null || p.job == null) out.put("job", Json.map("has", false, "past", p == null ? 0L : (long) p.past.size()));
        else {
            Map<String, Object> pv = data.jobs.publicView(p);
            pv.put("has", true); pv.put("xp", p.xp); pv.put("points", (long) p.points); pv.put("skills", new ArrayList<Object>(p.skills));
            out.put("job", pv);
        }
        out.put("down", data.downs != null && data.downs.isDown(uuid));

        // バベル
        if (hub != null && hub.babel != null) {
            Babel.P bp = hub.babel.player(uuid);
            List<Object> rooms = new ArrayList<>();
            for (Babel.RoomDoc r : hub.babel.roomsOf(uuid)) rooms.add(Json.map("number", (long) r.number, "since", r.since, "paid", r.paid));
            out.put("babel", Json.map("right", bp.right, "passport", bp.passport, "chips", bp.chips, "plays", bp.plays, "totalBet", bp.totalBet, "totalWon", bp.totalWon, "bigWins", bp.bigWins,
                    "boughtChips", bp.boughtChips, "soldChips", bp.soldChips, "rooms", rooms));
        } else out.put("babel", Json.map("none", true));

        // 行動の累計(KPI)
        Map<String, Object> ku = data.kpi == null ? null : data.kpi.userDoc(uuid, now);
        out.put("kpi", ku == null ? Json.map("none", true) : ku);
        return out;
    }

    private static Map<String, Object> slim(Map<String, Object> t) {
        Map<String, Object> m = new LinkedHashMap<>(t);
        return m;
    }
}
