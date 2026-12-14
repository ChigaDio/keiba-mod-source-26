package com.keiba.core;

import java.util.*;

/**
 * 管理用の「レース結果」。管理Web・管理タブレットで同じものを使う。
 * ・受付を締め切ったあとのレース(着順は準備の時点でもう決まっている。まだ走っていなくても管理者は見られる)
 * ・終わったレースの記録(KPIのレース記録。保存件数は KPI の「レース記録を残す件数」)
 * を、日付・レース名・クラス・競馬場・勝ち馬・自動/通常 で絞り込める。
 */
public final class RaceResultsView {
    private RaceResultsView() {}

    /** 絞り込みの条件。空の項目は絞り込まない。from/to は yyyy-MM-dd(営業日)。 */
    public static final class Filter {
        public String from = "", to = "", name = "", grade = "", venue = "", horse = "";
        /** "1"=自動(結果だけ)のみ / "0"=通常のみ / ""=両方 */
        public String auto = "";
        public int limit = 100;

        public static Filter of(String from, String to, String name, String grade, String venue, String horse, String auto, int limit) {
            Filter f = new Filter();
            f.from = nz(from); f.to = nz(to); f.name = nz(name); f.grade = nz(grade); f.venue = nz(venue); f.horse = nz(horse); f.auto = nz(auto);
            f.limit = Math.max(1, Math.min(500, limit <= 0 ? 100 : limit));
            return f;
        }
    }

    private static String nz(String s) { return s == null ? "" : s.trim(); }

    /** 条件に合う記録(新しい順)。total=条件に合った件数、items=limit 件まで。 */
    public static Map<String, Object> search(Kpi kpi, Filter f) {
        List<Object> idx = kpi.raceIndex();
        List<Object> out = new ArrayList<>();
        long total = 0;
        String nm = f.name.toLowerCase(), vn = f.venue.toLowerCase(), hn = f.horse.toLowerCase();
        for (Object o : idx) {
            Map<String, Object> r = Json.obj0(o);
            String rn = Json.str(r, "name", ""), rv = Json.str(r, "venue", ""), gr = Json.str(r, "grade", "");
            boolean au = Json.b(r, "auto", false);
            long ms = Json.l(r, "ms", 0);
            String day = Kpi.dayOf(ms);
            if (!f.from.isEmpty() && day.compareTo(f.from.replace("-", "")) < 0) continue;
            if (!f.to.isEmpty() && day.compareTo(f.to.replace("-", "")) > 0) continue;
            if (!nm.isEmpty() && !rn.toLowerCase().contains(nm)) continue;
            if (!f.grade.isEmpty() && !gr.equals(f.grade)) continue;
            if (!vn.isEmpty() && !rv.toLowerCase().contains(vn)) continue;
            if (!hn.isEmpty() && !Json.str(r, "winner", "").toLowerCase().contains(hn)) continue;
            if (f.auto.equals("1") && !au) continue;
            if (f.auto.equals("0") && au) continue;
            total++;
            if (out.size() < f.limit) { Map<String, Object> c = new LinkedHashMap<>(r); c.put("day", day); out.add(c); }
        }
        return Json.map("total", total, "items", out, "stored", (long) idx.size(), "max", (long) Kpi.raceLogMax);
    }

    /** 絞り込みの選択肢(レース名・クラス・競馬場。記録にあるものと、いま設定されているもの)。 */
    public static Map<String, Object> options(GameData data, Kpi kpi) {
        TreeSet<String> names = new TreeSet<>(), venues = new TreeSet<>();
        for (RaceDef d : data.races.values()) names.add(d.name);
        for (Venue v : data.venues.values()) venues.add(v.name);
        for (Object o : kpi.raceIndex()) {
            Map<String, Object> r = Json.obj0(o);
            String n = Json.str(r, "name", ""), v = Json.str(r, "venue", "");
            if (!n.isEmpty()) names.add(n);
            if (!v.isEmpty()) venues.add(v);
        }
        List<Object> grades = new ArrayList<>();
        for (Enums.Grade g : Enums.Grade.values()) grades.add(Json.map("key", g.name(), "label", g.label));
        return Json.map("names", new ArrayList<Object>(names), "venues", new ArrayList<Object>(venues), "grades", grades);
    }

    public static final int PAGE = 8;

    /**
     * 管理タブレットの「レース結果」タブの画面データ。target = クラス~競馬場~レース名~日付~ページ~選んだレースID(空の項目は絞り込まない)。
     * 日付は yyyyMMdd(営業日)。
     */
    public static Map<String, Object> tabletView(GameData data, Scheduler sch, String target, long now) {
        String[] p = (target == null ? "" : target).split("~", -1);
        String g = at(p, 0), v = at(p, 1), n = at(p, 2), d = at(p, 3), sel = at(p, 5);
        int page = 0;
        try { page = Math.max(0, Integer.parseInt(at(p, 4))); } catch (NumberFormatException ignore) { }
        Filter f = Filter.of(d, d, n, g, v, "", "", 500);
        Map<String, Object> found = search(data.kpi, f);
        List<Object> all = Json.list(found, "items");
        int total = all.size();
        int maxPage = Math.max(0, (total - 1) / PAGE);
        page = Math.min(page, maxPage);
        List<Object> items = new ArrayList<>(all.subList(Math.min(total, page * PAGE), Math.min(total, page * PAGE + PAGE)));
        Map<String, Object> opt = options(data, data.kpi);
        List<Object> days = new ArrayList<>();
        String[] lab = {"今日", "昨日", "2日前", "3日前", "4日前", "5日前", "6日前"};
        for (int k = 0; k < lab.length; k++) days.add(Json.map("key", Kpi.dayOf(now - k * 86_400_000L), "label", lab[k]));
        List<Object> closed = closed(data, sch);
        if (closed.size() > 6) closed = new ArrayList<>(closed.subList(0, 6));
        for (Object o : closed) { Map<String, Object> c = Json.obj0(o); List<Object> ord = Json.list(c, "order"); if (ord.size() > 5) c.put("order", new ArrayList<>(ord.subList(0, 5))); }
        Map<String, Object> vm = new LinkedHashMap<>();
        vm.put("rrClosed", closed);
        vm.put("rrNames", opt.get("names"));
        vm.put("rrVenues", opt.get("venues"));
        vm.put("rrGrades", opt.get("grades"));
        vm.put("rrDays", days);
        vm.put("rrFilter", Json.map("g", g, "v", v, "n", n, "d", d, "p", (long) page, "sel", sel));
        vm.put("rrItems", items);
        vm.put("rrTotal", (long) total);
        vm.put("rrPages", (long) (maxPage + 1));
        vm.put("rrStored", found.get("stored"));
        if (!sel.isEmpty()) {
            Map<String, Object> det = data.kpi.raceDetail(sel);
            if (det != null) {
                List<Object> ord = new ArrayList<>(Json.list(det, "order"));
                if (ord.size() > 18) ord = new ArrayList<>(ord.subList(0, 18));
                Map<String, Object> b = Json.obj0(det.get("betting"));
                vm.put("rrDetail", Json.map("name", Json.str(det, "name", ""), "gradeLabel", Json.str(det, "gradeLabel", ""), "venue", Json.str(det, "venue", ""),
                        "distance", Json.l(det, "distance", 0), "surface", Json.str(det, "surface", ""), "weather", Json.str(det, "weather", ""), "ground", Json.str(det, "ground", ""),
                        "auto", Json.b(det, "auto", false), "order", ord, "tickets", Json.l(b, "tickets", 0), "bet", Json.l(b, "bet", 0), "payout", Json.l(b, "payout", 0)));
                vm.put("rrBets", compactBets(BetHistory.ofRace(data, sch, sel, now)));
            }
        }
        return vm;
    }

    /** タブレット用に、ユーザーごとの賭けを短くまとめる(多すぎると画面に入らないので上位だけ)。 */
    static Map<String, Object> compactBets(Map<String, Object> full) {
        if (Json.b(full, "hidden", false)) return Json.map("hidden", true, "message", Json.str(full, "message", ""));
        List<Object> rows = new ArrayList<>();
        for (Object o : Json.list(full, "users")) {
            if (rows.size() >= 12) break;
            Map<String, Object> u = Json.obj0(o), t = Json.obj0(u.get("totals"));
            StringBuilder ty = new StringBuilder();
            for (Object bo : Json.list(u, "byType")) {
                Map<String, Object> b = Json.obj0(bo);
                if (ty.length() > 0) ty.append(" ");
                ty.append(Json.str(b, "type", "")).append(Money.fmt(Json.l(b, "amount", 0)));
            }
            rows.add(Json.map("name", Json.str(u, "name", ""), "gang", Json.b(u, "gang", false), "count", Json.l(t, "count", 0), "amount", Json.l(t, "amount", 0),
                    "payout", Json.l(t, "payout", 0), "net", Json.l(t, "net", 0), "types", ty.toString()));
        }
        return Json.map("hidden", false, "users", rows, "userCount", (long) Json.list(full, "users").size(), "totals", full.get("totals"));
    }

    private static String at(String[] p, int i) { return i < p.length ? p[i].trim() : ""; }

    /**
     * 受付を締め切ったあと、まだ終わっていないレース(新しい順)。着順は準備の時点で決まっているので、走る前でも見られる。
     * 準備がまだ終わっていないレースは order が空(preparing=true)。
     */
    public static List<Object> closed(GameData data, Scheduler sch) {
        List<RaceInstance> l = new ArrayList<>();
        for (RaceInstance i : sch.all())
            if (i.state.ordinal() > RaceInstance.State.REGISTRATION.ordinal() && i.state != RaceInstance.State.DONE) l.add(i);
        l.sort((a, b) -> Long.compare(b.seq, a.seq));
        List<Object> out = new ArrayList<>();
        for (RaceInstance i : l) {
            RaceDef rd = data.races.get(i.raceId);
            Venue v = data.venues.get(i.venueId);
            RaceFactory.Prepared p = sch.prepared(i.id);
            List<Object> order = new ArrayList<>();
            if (p != null && p.result != null && p.field != null)
                for (int k = 0; k < p.result.order.length && k < p.field.size(); k++) {
                    Entrant e = p.field.get(p.result.order[k]);
                    order.add(Json.map("rank", (long) (k + 1), "number", (long) e.number, "gate", (long) e.gate, "name", e.name, "owner", e.player ? e.ownerName : "CPU",
                            "player", e.player, "style", e.style.label, "jockey", e.jockeyName));
                }
            out.add(Json.map("instance", i.id, "race", rd == null ? i.raceId : rd.name, "grade", rd == null ? "" : rd.grade.name(), "gradeLabel", rd == null ? "" : rd.grade.label,
                    "venue", v == null ? "" : v.name, "state", i.state.name(), "stateLabel", i.state.label, "preparing", p == null, "order", order,
                    "winner", order.isEmpty() ? "" : Json.str(Json.obj0(order.get(0)), "name", ""), "field", (long) (p == null ? i.entries.size() : p.field.size())));
        }
        return out;
    }
}
