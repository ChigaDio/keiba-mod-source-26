package com.keiba.web;

import com.keiba.core.*;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * KPIの分析ビュー(管理画面の「営業」「定着」「経済」「レース分析」)。Kpi が日ごとに貯めた集計から作る。
 * 「日」は営業日(営業時間を使っているときは、開店から次の開店まで)。
 */
final class KpiInsights {
    private final GameData data;
    private final Economy eco;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    KpiInsights(GameData data, Economy eco) { this.data = data; this.eco = eco; }

    private Kpi kpi() { return data.kpi; }

    /** 行動数に数えない種類(画面を開いただけ・終了・ログイン失敗など)。 */
    private static final Set<String> NOISE = new HashSet<>(List.of("web_view", "leave", "race_finish", "login_fail", "ui_open", "npc", "command", "admin_open", "admin_setting", "admin_skip", "admin_money", "broadcast"));

    private static long sumCounts(Map<String, Object> counts, boolean noNoise) {
        long t = 0;
        for (Map.Entry<String, Object> e : counts.entrySet()) if (!noNoise || !NOISE.contains(e.getKey())) t += ((Number) e.getValue()).longValue();
        return t;
    }

    private static List<Long> longs(Object o, int n) {
        List<Long> out = new ArrayList<>();
        if (o instanceof List) for (Object x : (List<?>) o) out.add(x instanceof Number ? ((Number) x).longValue() : 0L);
        while (out.size() < n) out.add(0L);
        return out;
    }

    // ------------------------------------------------------------------ 営業(営業日ごと・時間帯)

    @SuppressWarnings("unchecked")
    Map<String, Object> ops(int days, long now) {
        List<Map<String, Object>> docs = kpi().dayDocs(days, now);
        List<Object> rows = new ArrayList<>();
        long[] heat = new long[24], onSum = new long[24], onN = new long[24];
        long totActive = 0, totPeak = 0, totPlayMs = 0, totRaces = 0, totBet = 0, totOff = 0, shown = 0;
        double peakAvg = 0;
        for (Map<String, Object> d : docs) {
            Map<String, Object> counts = Json.obj(d, "counts"), sums = Json.obj(d, "sums"), on = Json.obj(d, "on");
            long active = Json.list(d, "users").size(), n = Json.l(on, "n", 0);
            List<Long> h = longs(d.get("hours"), 24), os = longs(d.get("onh"), 24), oc = longs(d.get("onn"), 24);
            for (int i = 0; i < 24; i++) { heat[i] += h.get(i); onSum[i] += os.get(i); onN[i] += oc.get(i); }
            long playMs = Json.l(d, "playMs", 0), races = Json.l(counts, "race_finish", 0), off = Json.l(d, "off", 0);
            boolean live = active > 0 || sumCounts(counts, false) > 0;
            if (live) { shown++; totActive += active; totPeak += Json.l(on, "peak", 0); totPlayMs += playMs; totRaces += races; totBet += Json.l(sums, "bet", 0); totOff += off; }
            List<Object> hh = new ArrayList<>(); for (long v : h) hh.add(v);
            rows.add(Json.map("day", Json.str(d, "day", ""), "active", active, "newUsers", Json.l(d, "newUsers", 0), "joins", Json.l(counts, "join", 0),
                    "peak", Json.l(on, "peak", 0), "avgOnline", n == 0 ? 0.0 : Math.round(10.0 * Json.l(on, "sum", 0) / n) / 10.0, "peakAt", Json.l(on, "peakAt", 0),
                    "playMin", playMs / 60_000L, "playPerUser", active == 0 ? 0L : playMs / 60_000L / active, "actions", sumCounts(counts, true), "races", races,
                    "bet", Json.l(sums, "bet", 0), "payout", Json.l(sums, "payout", 0), "off", off, "hours", hh));
        }
        List<Object> hourRows = new ArrayList<>();
        for (int i = 0; i < 24; i++) hourRows.add(Json.map("hour", (long) i, "actions", heat[i], "avgOnline", onN[i] == 0 ? 0.0 : Math.round(100.0 * onSum[i] / onN[i]) / 100.0, "open", Ops.isOpen(hourStart(now, i))));
        Map<String, Object> avg = Json.map("sessions", shown, "active", shown == 0 ? 0.0 : Math.round(10.0 * totActive / shown) / 10.0, "peak", shown == 0 ? 0.0 : Math.round(10.0 * totPeak / shown) / 10.0,
                "playMinPerUser", totActive == 0 ? 0L : totPlayMs / 60_000L / totActive, "races", shown == 0 ? 0.0 : Math.round(10.0 * totRaces / shown) / 10.0,
                "bet", shown == 0 ? 0L : totBet / shown, "off", totOff);
        return Json.map("ops", Ops.status(now), "days", (long) days, "rows", rows, "hours", hourRows, "avg", avg);
    }

    /** 今日のうち、「時」が hour の時刻(開いている時間帯かの判定用)。 */
    private static long hourStart(long now, int hour) {
        long L = now + Ops.zoneMs();
        long dayStartLocal = Math.floorDiv(L, 86_400_000L) * 86_400_000L;
        return dayStartLocal + hour * 3_600_000L + 1_800_000L - Ops.zoneMs();
    }

    // ------------------------------------------------------------------ 定着(リテンション)

    @SuppressWarnings("unchecked")
    Map<String, Object> retention(long now) {
        List<Map<String, Object>> uds = kpi().userDocs(now);
        Map<String, List<Set<String>>> cohorts = new TreeMap<>();   // 初日 → ユーザーごとの来た日の集合
        long[] byDays = new long[5], bySess = new long[5];            // 活動日数・参加回数の分布
        long total = 0, sessions = 0, playMs = 0, churn = 0, onlyOnce = 0, active3 = 0;
        String today = Kpi.dayOf(now);
        for (Map<String, Object> u : uds) {
            total++;
            long days = Json.l(u, "days", 0), sess = Json.l(u, "sessions", 0);
            byDays[days <= 1 ? 0 : days == 2 ? 1 : days <= 4 ? 2 : days <= 9 ? 3 : 4]++;
            bySess[sess <= 1 ? 0 : sess == 2 ? 1 : sess <= 4 ? 2 : sess <= 9 ? 3 : 4]++;
            sessions += sess; playMs += Json.l(u, "playMs", 0);
            if (days <= 1) onlyOnce++;
            String last = Kpi.dayOf(Json.l(u, "lastSeen", 0));
            long gap = daysBetween(last, today);
            if (gap >= 3) churn++; else active3++;
            String first = Json.str(u, "firstDay", "");
            if (first.isEmpty()) first = Kpi.dayOf(Json.l(u, "firstSeen", now));
            Set<String> act = new HashSet<>();
            Object ao = u.get("actDays");
            if (ao instanceof List) for (Object x : (List<Object>) ao) act.add(String.valueOf(x));
            act.add(first);
            cohorts.computeIfAbsent(first, k -> new ArrayList<>()).add(act);
        }
        List<Object> rows = new ArrayList<>();
        int[] marks = {1, 2, 3, 7, 14};
        List<String> keys = new ArrayList<>(cohorts.keySet());
        Collections.reverse(keys);
        long[] okN = new long[marks.length], okAll = new long[marks.length];
        for (String first : keys) {
            if (rows.size() >= 21) break;
            List<Set<String>> us = cohorts.get(first);
            List<Object> pct = new ArrayList<>();
            for (int i = 0; i < marks.length; i++) {
                String target = plusDays(first, marks[i]);
                if (daysBetween(target, today) < 0) { pct.add(-1L); continue; }     // まだその日が来ていない
                long ok = 0; for (Set<String> a : us) if (a.contains(target)) ok++;
                pct.add(Math.round(100.0 * ok / us.size()));
                okN[i] += ok; okAll[i] += us.size();
            }
            rows.add(Json.map("day", first, "size", (long) us.size(), "pct", pct));
        }
        List<Object> overall = new ArrayList<>();
        for (int i = 0; i < marks.length; i++) overall.add(okAll[i] == 0 ? -1L : Math.round(100.0 * okN[i] / okAll[i]));
        // 固着度(DAU/WAU/MAU): 直近の日ごとの来た人
        List<Map<String, Object>> docs = kpi().dayDocs(30, now);
        Set<String> wau = new HashSet<>(), mau = new HashSet<>();
        double dauSum = 0; int dauN = 0;
        for (int i = 0; i < docs.size(); i++) {
            List<Object> us = Json.list(docs.get(i), "users");
            for (Object o : us) mau.add(String.valueOf(o));
            if (i >= docs.size() - 7) { for (Object o : us) wau.add(String.valueOf(o)); if (!us.isEmpty()) { dauSum += us.size(); dauN++; } }
        }
        double dau = dauN == 0 ? 0 : dauSum / dauN;
        List<Object> marksOut = new ArrayList<>(); for (int m : marks) marksOut.add((long) m);
        return Json.map("marks", marksOut, "cohorts", rows, "overall", overall, "users", total, "onlyOnce", onlyOnce, "churned3", churn, "recent3", active3,
                "dau", Math.round(dau * 10) / 10.0, "wau", (long) wau.size(), "mau", (long) mau.size(),
                "dauWau", wau.isEmpty() ? 0L : Math.round(100.0 * dau / wau.size()), "dauMau", mau.isEmpty() ? 0L : Math.round(100.0 * dau / mau.size()),
                "avgSessionMin", sessions == 0 ? 0L : playMs / 60_000L / sessions, "sessionsPerUser", total == 0 ? 0.0 : Math.round(10.0 * sessions / total) / 10.0,
                "byDays", longList(byDays), "bySessions", longList(bySess));
    }

    private static List<Object> longList(long[] a) { List<Object> l = new ArrayList<>(); for (long v : a) l.add(v); return l; }

    private static long daysBetween(String a, String b) {
        try { return LocalDate.parse(b, DAY).toEpochDay() - LocalDate.parse(a, DAY).toEpochDay(); } catch (RuntimeException e) { return 0; }
    }
    private static String plusDays(String a, int n) { return LocalDate.parse(a, DAY).plusDays(n).format(DAY); }

    // ------------------------------------------------------------------ 経済

    Map<String, Object> economy(int days, long now) {
        List<Map<String, Object>> docs = kpi().dayDocs(days, now);
        Map<String, long[]> by = new LinkedHashMap<>();   // 種類 → {回数, 金額}
        List<Object> series = new ArrayList<>();
        long in = 0, out = 0, move = 0, active = 0;
        for (Map<String, Object> d : docs) {
            long dIn = 0, dOut = 0;
            Map<String, Object> counts = Json.obj(d, "counts"), sums = Json.obj(d, "sums");
            for (Map.Entry<String, Object> e : counts.entrySet()) by.computeIfAbsent(e.getKey(), k -> new long[2])[0] += ((Number) e.getValue()).longValue();
            for (Map.Entry<String, Object> e : sums.entrySet()) {
                long v = ((Number) e.getValue()).longValue();
                by.computeIfAbsent(e.getKey(), k -> new long[2])[1] += v;
                String kind = Kpi.MONEY_KIND.get(e.getKey());
                if ("IN".equals(kind)) dIn += v; else if ("OUT".equals(kind)) dOut += v; else if ("MOVE".equals(kind)) move += v;
            }
            in += dIn; out += dOut; active += Json.list(d, "users").size();
            series.add(Json.map("day", Json.str(d, "day", ""), "in", dIn, "out", dOut, "net", dIn - dOut, "active", (long) Json.list(d, "users").size()));
        }
        List<Object> rows = new ArrayList<>();
        for (Map.Entry<String, long[]> e : by.entrySet()) {
            String kind = Kpi.MONEY_KIND.get(e.getKey());
            if (kind == null && e.getValue()[1] == 0) continue;
            rows.add(Json.map("type", e.getKey(), "label", Kpi.TYPES.getOrDefault(e.getKey(), e.getKey()), "kind", kind == null ? "REF" : kind, "count", e.getValue()[0], "sum", e.getValue()[1]));
        }
        rows.sort((a, b) -> Long.compare(Math.abs(Json.l(Json.obj0(b), "sum", 0)), Math.abs(Json.l(Json.obj0(a), "sum", 0))));
        return Json.map("days", (long) days, "in", in, "out", out, "net", in - out, "move", move, "series", series,
                "perActiveDay", active == 0 ? 0L : (in - out) / active, "rows", rows, "wealth", wealth());
    }

    /** 財布の分布(プレイヤー・視聴者・CPU馬主)。 */
    Map<String, Object> wealth() {
        List<Long> pl = new ArrayList<>(), vw = new ArrayList<>(), cpu = new ArrayList<>();
        for (String id : data.store.ids(Store.NS_WALLETS)) {
            long b = eco.balance(id);
            if (CpuOwner.isCpu(id)) cpu.add(b); else if (Viewers.isViewer(id)) vw.add(b); else pl.add(b);
        }
        return Json.map("players", dist(pl), "viewers", dist(vw), "cpu", dist(cpu), "total", sum(pl) + sum(vw) + sum(cpu));
    }

    private static long sum(List<Long> l) { long t = 0; for (long v : l) t += v; return t; }

    private static Map<String, Object> dist(List<Long> l) {
        Collections.sort(l);
        int n = l.size();
        if (n == 0) return Json.map("n", 0L, "total", 0L, "median", 0L, "p90", 0L, "p99", 0L, "max", 0L, "mean", 0L, "top10Share", 0L, "gini", 0.0, "bottom25", 0L);
        long total = sum(l);
        long top = 0; int k = Math.max(1, (int) Math.ceil(n * 0.1)); for (int i = n - k; i < n; i++) top += l.get(i);
        double g = 0; long cum = 0;                 // ジニ係数
        for (int i = 0; i < n; i++) { cum += l.get(i); g += cum; }
        double gini = total <= 0 ? 0 : (n + 1 - 2.0 * g / total) / n;
        long b25 = 0; int q = Math.max(1, n / 4); for (int i = 0; i < q; i++) b25 += l.get(i);
        return Json.map("n", (long) n, "total", total, "median", l.get(n / 2), "p90", l.get(Math.min(n - 1, (int) (n * 0.9))), "p99", l.get(Math.min(n - 1, (int) (n * 0.99))), "max", l.get(n - 1),
                "mean", total / n, "top10Share", total <= 0 ? 0L : Math.round(100.0 * top / total), "gini", Math.round(gini * 100) / 100.0, "bottom25", b25 / q);
    }

    // ------------------------------------------------------------------ レース分析

    @SuppressWarnings("unchecked")
    Map<String, Object> raceStats(int days, long now) {
        List<Map<String, Object>> docs = kpi().dayDocs(days, now);
        Map<String, long[]> byGrade = new TreeMap<>();
        Map<String, long[]> byType = new LinkedHashMap<>();
        List<Object> series = new ArrayList<>();
        int nf = Kpi.RC_FIELDS.length;
        for (Map<String, Object> d : docs) {
            long races = 0, fav = 0, bet = 0, pay = 0, rough = 0;
            Map<String, Object> rc = Json.obj(d, "rc");
            for (Map.Entry<String, Object> e : rc.entrySet()) {
                List<Long> l = longs(e.getValue(), nf);
                long[] g = byGrade.computeIfAbsent(e.getKey(), k -> new long[nf]);
                for (int i = 0; i < nf; i++) g[i] += l.get(i);
                races += l.get(0); fav += l.get(1); rough += l.get(2); bet += l.get(3); pay += l.get(4);
            }
            Map<String, Object> bt = Json.obj(d, "bt");
            for (Map.Entry<String, Object> e : bt.entrySet()) {
                List<Long> l = longs(e.getValue(), 3);
                long[] t = byType.computeIfAbsent(e.getKey(), k -> new long[3]);
                for (int i = 0; i < 3; i++) t[i] += l.get(i);
            }
            series.add(Json.map("day", Json.str(d, "day", ""), "races", races, "favPct", races == 0 ? 0L : Math.round(100.0 * fav / races), "roughPct", races == 0 ? 0L : Math.round(100.0 * rough / races),
                    "bet", bet, "payout", pay, "backPct", bet == 0 ? 0L : Math.round(100.0 * pay / bet)));
        }
        List<Object> grades = new ArrayList<>();
        long[] all = new long[nf];
        for (Map.Entry<String, long[]> e : byGrade.entrySet()) {
            long[] g = e.getValue();
            for (int i = 0; i < nf; i++) all[i] += g[i];
            grades.add(gradeRow(e.getKey(), gradeLabel(e.getKey()), g));
        }
        List<Object> types = new ArrayList<>();
        long totBet = 0; for (long[] t : byType.values()) totBet += t[1];
        for (Map.Entry<String, long[]> e : byType.entrySet()) {
            long[] t = e.getValue();
            String label = e.getKey(); try { label = Enums.BetType.valueOf(e.getKey()).label; } catch (RuntimeException ignored) { }
            types.add(Json.map("type", e.getKey(), "label", label, "count", t[0], "bet", t[1], "payout", t[2], "sharePct", totBet == 0 ? 0L : Math.round(100.0 * t[1] / totBet), "backPct", t[1] == 0 ? 0L : Math.round(100.0 * t[2] / t[1])));
        }
        return Json.map("days", (long) days, "grades", grades, "total", gradeRow("ALL", "すべて", all), "types", types, "series", series);
    }

    private static String gradeLabel(String name) { try { return Enums.Grade.valueOf(name).label; } catch (RuntimeException e) { return name; } }

    private static Map<String, Object> gradeRow(String grade, String label, long[] g) {
        long n = g[0], bettable = g[12];
        return Json.map("grade", grade, "label", label, "races", n, "field", n == 0 ? 0.0 : Math.round(10.0 * g[5] / n) / 10.0,
                "favPct", bettable == 0 ? 0L : Math.round(100.0 * g[1] / bettable), "roughPct", n == 0 ? 0L : Math.round(100.0 * g[2] / n),
                "winOdds", n == 0 ? 0.0 : Math.round(10.0 * g[10] / 10.0 / n) / 10.0, "favOdds", bettable == 0 ? 0.0 : Math.round(10.0 * g[11] / 10.0 / bettable) / 10.0,
                "bet", n == 0 ? 0L : g[3] / n, "backPct", g[3] == 0 ? 0L : Math.round(100.0 * g[4] / g[3]),
                "userHorses", n == 0 ? 0.0 : Math.round(10.0 * g[6] / n) / 10.0, "userWinPct", g[6] == 0 ? 0L : Math.round(100.0 * g[7] / g[6]),
                "invRaces", g[8], "invWins", g[9]);
    }
}
