package com.keiba.web;

import com.keiba.core.*;

import java.util.*;

/** 管理画面のKPI(/api/kpi/...)。集計・ユーザー・行動ログ・レース詳細・CSV。 */
final class KpiApi {
    private final GameData data;
    private final Economy eco;

    private final KpiInsights insights;

    KpiApi(GameData data, Economy eco) { this.data = data; this.eco = eco; this.insights = new KpiInsights(data, eco); }

    private Kpi kpi() { return data.kpi; }

    Object handle(String method, String[] seg, Map<String, Object> in, String query) {
        long now = System.currentTimeMillis();
        String sub = seg.length > 1 ? seg[1] : "summary";
        boolean post = method.equals("POST") || method.equals("PUT");
        switch (sub) {
            case "summary": return summary(Math.max(1, Math.min(90, qi(query, "days", 14))), now);
            case "events": {
                List<Map<String, Object>> ev = kpi().events(q(query, "type"), q(query, "uuid"), ql(query, "before", 0), Math.max(1, Math.min(500, qi(query, "limit", 100))));
                return Json.map("items", new ArrayList<Object>(ev), "types", new LinkedHashMap<String, Object>(Kpi.TYPES));
            }
            case "users": {
                if (seg.length > 2) return userDetail(seg[2], now);
                return users(q(query, "sort"), Math.max(1, Math.min(2000, qi(query, "limit", 200))), now);
            }
            case "races": {
                if (seg.length > 2) {
                    Map<String, Object> d = kpi().raceDetail(seg[2]);
                    if (d == null) throw new WebAdmin.HttpError(404, "そのレースの記録はありません(保存件数を超えて削除された可能性があります)");
                    return d;
                }
                List<Object> idx = kpi().raceIndex();
                int lim = Math.max(1, Math.min(500, qi(query, "limit", 100)));
                return Json.map("items", new ArrayList<Object>(idx.subList(0, Math.min(lim, idx.size()))), "total", (long) idx.size());
            }
            case "ops": return insights.ops(Math.max(1, Math.min(60, qi(query, "days", 14))), now);
            case "retention": return insights.retention(now);
            case "economy": return insights.economy(Math.max(1, Math.min(90, qi(query, "days", 14))), now);
            case "raceStats": return insights.raceStats(Math.max(1, Math.min(90, qi(query, "days", 14))), now);
            case "export": return export(q(query, "kind"), Math.max(1, Math.min(400, qi(query, "days", 30))), now);
            case "settings": {
                if (post) {
                    if (in.containsKey("enabled")) Kpi.enabled = Json.b(in, "enabled", true);
                    if (in.containsKey("retentionDays")) Kpi.retentionDays = Math.max(1, Math.min(3650, Json.i(in, "retentionDays", 30)));
                    if (in.containsKey("raceLogMax")) Kpi.raceLogMax = Math.max(10, Math.min(5000, Json.i(in, "raceLogMax", 500)));
                    kpi().saveSettings();
                    kpi().sweep(now);
                }
                return settings();
            }
            case "flush": kpi().flush(now); return Json.map("ok", true);
            case "clear": {
                if (!post || !"DELETE".equals(Json.str(in, "confirm", ""))) throw new IllegalArgumentException("確認のため confirm に DELETE を指定してください");
                kpi().clearAll();
                return Json.map("ok", true);
            }
            default: throw new WebAdmin.HttpError(404, "そのKPIはありません");
        }
    }

    private Map<String, Object> settings() {
        return Json.map("enabled", Kpi.enabled, "retentionDays", (long) Kpi.retentionDays, "raceLogMax", (long) Kpi.raceLogMax, "dayRetentionDays", (long) Kpi.dayRetentionDays, "errors", (long) kpi().errorCount());
    }

    // ------------------------------------------------------------------ 集計

    @SuppressWarnings("unchecked")
    private Map<String, Object> summary(int days, long now) {
        List<Map<String, Object>> docs = kpi().dayDocs(days, now);
        List<Object> series = new ArrayList<>();
        Map<String, Long> totals = new LinkedHashMap<>(), sumTotals = new LinkedHashMap<>();
        Set<String> prev = Collections.emptySet();
        Set<String> allActive = new LinkedHashSet<>();
        for (Map<String, Object> d : docs) {
            Set<String> users = new LinkedHashSet<>(); for (Object o : Json.list(d, "users")) users.add(String.valueOf(o));
            long returning = 0; for (String u : users) if (prev.contains(u)) returning++;
            Map<String, Object> counts = Json.obj(d, "counts"), sums = Json.obj(d, "sums");
            for (Map.Entry<String, Object> e : counts.entrySet()) totals.merge(e.getKey(), ((Number) e.getValue()).longValue(), Long::sum);
            for (Map.Entry<String, Object> e : sums.entrySet()) sumTotals.merge(e.getKey(), ((Number) e.getValue()).longValue(), Long::sum);
            series.add(Json.map("day", Json.str(d, "day", ""), "active", (long) users.size(), "newUsers", Json.l(d, "newUsers", 0), "returning", returning, "prevActive", (long) prev.size(), "counts", counts, "sums", sums));
            allActive.addAll(users);
            prev = users;
        }
        Map<String, Object> today = docs.get(docs.size() - 1);
        // ファネル(全期間の累計ユーザー)
        List<Map<String, Object>> uds = kpi().userDocs(now);
        long[] fun = new long[7];
        for (Map<String, Object> u : uds) {
            Map<String, Object> c = Json.obj(u, "counts");
            fun[0]++;
            if (Json.l(c, "train", 0) + Json.l(c, "feed", 0) + Json.l(c, "rest", 0) > 0) fun[1]++;
            if (Json.l(c, "race_enter", 0) > 0) fun[2]++;
            if (Json.l(c, "bet", 0) > 0) fun[3]++;
            if (Json.l(c, "payout", 0) > 0) fun[4]++;
            if (Json.l(c, "breed", 0) > 0) fun[5]++;
            if (Json.l(c, "login", 0) > 0) fun[6]++;
        }
        // ゲームの現状
        long alive = 0, dead = 0, racing = 0, retired = 0, pregnant = 0, studs = 0;
        for (Horse h : data.allHorses()) {
            if (h.deceased) { dead++; continue; }
            alive++;
            if (h.retired) retired++; else racing++;
            if (h.pregnantUntilMs > 0) pregnant++;
            if (h.studAvailable) studs++;
        }
        long money = 0, wallets = 0;
        for (String id : data.store.ids(Store.NS_WALLETS)) { money += eco.balance(id); wallets++; }
        long accounts = data.store.ids(Store.NS_ACCOUNTS).size();
        long recent = 0; for (Map<String, Object> u : uds) if (now - Json.l(u, "lastSeen", 0) < 3600_000L) recent++;
        Map<String, Object> live = Json.map("horsesAlive", alive, "horsesDead", dead, "racing", racing, "retired", retired, "pregnant", pregnant, "studsPublic", studs,
                "moneyTotal", money, "wallets", wallets, "ops", Ops.status(now), "accounts", accounts, "trackedUsers", (long) uds.size(), "activeLastHour", recent);
        return Json.map("now", now, "days", (long) days, "settings", settings(), "types", new LinkedHashMap<String, Object>(Kpi.TYPES), "series", series, "totals", new LinkedHashMap<String, Object>(totals),
                "sumTotals", new LinkedHashMap<String, Object>(sumTotals), "periodActive", (long) allActive.size(),
                "today", Json.map("counts", Json.obj(today, "counts"), "sums", Json.obj(today, "sums"), "active", (long) Json.list(today, "users").size(), "newUsers", Json.l(today, "newUsers", 0)),
                "funnel", Json.map("users", fun[0], "trained", fun[1], "entered", fun[2], "bet", fun[3], "won", fun[4], "bred", fun[5], "web", fun[6]), "live", live);
    }

    // ------------------------------------------------------------------ ユーザー

    private Map<String, Object> userRow(Map<String, Object> u) {
        Map<String, Object> c = Json.obj(u, "counts"), s = Json.obj(u, "sums");
        String uuid = Json.str(u, "uuid", "");
        long horses = 0; for (Horse h : data.horsesOf(uuid)) if (!h.deceased) horses++;
        return Json.map("uuid", uuid, "name", Json.str(u, "name", ""), "firstSeen", Json.l(u, "firstSeen", 0), "lastSeen", Json.l(u, "lastSeen", 0), "days", Json.l(u, "days", 0),
                "sessions", Json.l(u, "sessions", 0), "playMs", Json.l(u, "playMs", 0), "actions", total(c, "train", "rest", "feed", "vet", "breed", "race_enter", "bet", "upgrade", "buy_feed", "learn_skill"),
                "train", Json.l(c, "train", 0), "feed", Json.l(c, "feed", 0), "bets", Json.l(c, "bet", 0), "betAmount", Json.l(s, "bet", 0), "payout", Json.l(s, "payout", 0),
                "entries", Json.l(c, "race_enter", 0), "breeds", Json.l(c, "breed", 0), "webLogins", Json.l(c, "login", 0), "spend", Json.l(s, "buy_feed", 0) + Json.l(s, "upgrade", 0) + Json.l(s, "ranch_upgrade", 0) + Json.l(s, "ranch_move", 0) + Json.l(s, "vet", 0) + Json.l(s, "breed", 0) + Json.l(s, "rename", 0),
                "balance", eco.balance(uuid), "horses", horses);
    }

    private static long total(Map<String, Object> c, String... keys) { long t = 0; for (String k : keys) t += Json.l(c, k, 0); return t; }

    private Map<String, Object> users(String sort, int limit, long now) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> u : kpi().userDocs(now)) rows.add(userRow(u));
        Comparator<Map<String, Object>> cmp;
        switch (sort == null ? "" : sort) {
            case "actions": cmp = Comparator.comparingLong(r -> -Json.l(r, "actions", 0)); break;
            case "bet": cmp = Comparator.comparingLong(r -> -Json.l(r, "betAmount", 0)); break;
            case "balance": cmp = Comparator.comparingLong(r -> -Json.l(r, "balance", 0)); break;
            case "playtime": cmp = Comparator.comparingLong(r -> -Json.l(r, "playMs", 0)); break;
            case "first": cmp = Comparator.comparingLong(r -> -Json.l(r, "firstSeen", 0)); break;
            default: cmp = Comparator.comparingLong(r -> -Json.l(r, "lastSeen", 0));
        }
        rows.sort(cmp);
        return Json.map("items", new ArrayList<Object>(rows.subList(0, Math.min(limit, rows.size()))), "total", (long) rows.size());
    }

    private Map<String, Object> userDetail(String uuid, long now) {
        Map<String, Object> u = kpi().userDoc(uuid, now);
        if (u == null) throw new WebAdmin.HttpError(404, "このユーザーの記録はありません");
        List<Object> horses = new ArrayList<>();
        for (Horse h : data.horsesOf(uuid)) horses.add(Json.map("id", h.id, "name", h.name, "sex", h.sex.label, "wins", h.wins, "runs", h.runs, "earnings", h.earnings, "retired", h.retired, "deceased", h.deceased));
        return Json.map("user", userRow(u), "counts", Json.obj(u, "counts"), "sums", Json.obj(u, "sums"), "horses", horses,
                "events", new ArrayList<Object>(kpi().events("", uuid, 0, 150)), "types", new LinkedHashMap<String, Object>(Kpi.TYPES));
    }

    // ------------------------------------------------------------------ CSV

    private Object export(String kind, int days, long now) {
        StringBuilder sb = new StringBuilder("﻿"); // Excelで文字化けしないようBOM付き
        String file;
        switch (kind == null ? "" : kind) {
            case "events": {
                file = "keiba-events.csv";
                row(sb, "日時", "種類", "種類名", "ユーザー", "UUID", "馬/レース", "数量・金額", "内容", "発信元");
                for (Map<String, Object> e : kpi().events("", "", 0, 5000)) {
                    String ty = Json.str(e, "ty", "");
                    row(sb, new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(Json.l(e, "t", 0))), ty, Kpi.TYPES.getOrDefault(ty, ty), Json.str(e, "n", ""), Json.str(e, "u", ""),
                            Json.str(e, "h", ""), Json.l(e, "a", 0), Json.str(e, "d", ""), Json.str(e, "s", ""));
                }
                break;
            }
            case "users": {
                file = "keiba-users.csv";
                row(sb, "ユーザー", "UUID", "初回", "最終", "活動日数", "参加回数", "プレイ時間(分)", "訓練", "エサ", "馬券枚数", "馬券購入G", "払戻G", "出走", "種付け", "所持金", "所持馬");
                for (Map<String, Object> u : kpi().userDocs(now)) {
                    Map<String, Object> r = userRow(u);
                    row(sb, r.get("name"), r.get("uuid"), new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(Json.l(r, "firstSeen", 0))), new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(Json.l(r, "lastSeen", 0))),
                            r.get("days"), r.get("sessions"), Json.l(r, "playMs", 0) / 60000, r.get("train"), r.get("feed"), r.get("bets"), r.get("betAmount"), r.get("payout"), r.get("entries"), r.get("breeds"), r.get("balance"), r.get("horses"));
                }
                break;
            }
            case "days": {
                file = "keiba-days.csv";
                List<String> keys = new ArrayList<>(Kpi.TYPES.keySet());
                List<Object> head = new ArrayList<>(List.of("日", "アクティブ", "新規"));
                for (String k : keys) head.add(Kpi.TYPES.get(k) + "(回)");
                head.add("馬券購入G"); head.add("払戻G");
                row(sb, head.toArray());
                for (Map<String, Object> d : kpi().dayDocs(days, now)) {
                    List<Object> r = new ArrayList<>(List.of(Json.str(d, "day", ""), (long) Json.list(d, "users").size(), Json.l(d, "newUsers", 0)));
                    for (String k : keys) r.add(Json.l(Json.obj(d, "counts"), k, 0));
                    r.add(Json.l(Json.obj(d, "sums"), "bet", 0)); r.add(Json.l(Json.obj(d, "sums"), "payout", 0));
                    row(sb, r.toArray());
                }
                break;
            }
            case "races": {
                file = "keiba-races.csv";
                row(sb, "終了", "レース", "グレード", "競馬場", "自動", "頭数", "勝ち馬", "馬券枚数", "購入G", "払戻G", "購入者数", "ID");
                for (Object o : kpi().raceIndex()) {
                    Map<String, Object> r = Json.obj0(o);
                    row(sb, new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(Json.l(r, "ms", 0))), r.get("name"), r.get("gradeLabel"), r.get("venue"), Json.b(r, "auto", false) ? "自動" : "通常",
                            r.get("field"), r.get("winner"), r.get("tickets"), r.get("bet"), r.get("payout"), r.get("bettors"), r.get("id"));
                }
                break;
            }
            default: throw new IllegalArgumentException("kind は events / users / days / races のどれかです");
        }
        return new WebAdmin.Raw("text/csv", sb.toString(), file);
    }

    private static void row(StringBuilder sb, Object... cells) {
        for (int i = 0; i < cells.length; i++) { if (i > 0) sb.append(','); sb.append(Kpi.csvCell(cells[i])); }
        sb.append("\r\n");
    }

    // ------------------------------------------------------------------ query

    private static String q(String query, String key) {
        if (query == null) return "";
        for (String p : query.split("&")) {
            int i = p.indexOf('=');
            if (i > 0 && p.substring(0, i).equals(key)) return java.net.URLDecoder.decode(p.substring(i + 1), java.nio.charset.StandardCharsets.UTF_8);
        }
        return "";
    }
    private static int qi(String query, String key, int def) { try { return Integer.parseInt(q(query, key)); } catch (NumberFormatException e) { return def; } }
    private static long ql(String query, String key, long def) { try { return Long.parseLong(q(query, key)); } catch (NumberFormatException e) { return def; } }
}
