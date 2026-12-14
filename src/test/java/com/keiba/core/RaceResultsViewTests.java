package com.keiba.core;

import com.keiba.core.RaceInstance.State;
import java.util.*;

/** 管理用「レース結果」: 受付締切後の結果と過去記録の検索。 */
public class RaceResultsViewTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("keiba-rr");
        Store store = new JsonFileStore(dir); GameData data = new GameData(store); data.load();
        VenueTemplates.Template t = VenueTemplates.get("tokyo"); Venue v = VenueTemplates.createVenue(t, "tokyo", "東京競馬場");
        v.rotation = DefaultRaces.defaultRotation(v.type, data.racesList()); data.saveVenue(v);
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.forecastSims = 150; sch.runWithoutPlayers = true;
        long T0 = System.currentTimeMillis(); sch.load(T0);
        long now = T0; RaceInstance target = null;
        for (int i = 0; i < 4000 && target == null; i++) {
            now += 1000; sch.tick(now);
            for (RaceInstance inst : sch.all()) if (inst.state.ordinal() >= State.PREP.ordinal() && inst.state != State.DONE && sch.prepared(inst.id) != null) target = inst;
        }
        check(target != null, "受付を締め切ったレースができる");
        List<Object> closed = RaceResultsView.closed(data, sch);
        check(!closed.isEmpty(), "締切後のレースが一覧に出る");
        Map<String, Object> c0 = Json.obj0(closed.get(0));
        check(!Json.list(c0, "order").isEmpty() && !Json.b(c0, "preparing", true), "着順が見られる(まだ走っていなくても)");
        check(Json.str(Json.obj0(Json.list(c0, "order").get(0)), "name", "").equals(Json.str(c0, "winner", "x")), "勝ち馬が1着と同じ");

        // 過去の記録(KPI)を3件
        long d1 = now, d0 = now - 3 * 86_400_000L;
        data.kpi.saveRace("r1", Json.map("name", "春のテスト賞", "grade", "G1", "gradeLabel", "G1", "venue", "東京競馬場", "auto", false, "ms", d1, "field", 12L, "winner", "アルファ", "bet", 100L, "payout", 50L), Json.map("name", "春のテスト賞", "order", new ArrayList<Object>()));
        data.kpi.saveRace("r2", Json.map("name", "夏の特別", "grade", "OPEN", "gradeLabel", "オープン", "venue", "大井競馬場", "auto", true, "ms", d0, "field", 8L, "winner", "ベータ", "bet", 0L, "payout", 0L), Json.map("name", "夏の特別"));
        data.kpi.saveRace("r3", Json.map("name", "春のテスト賞", "grade", "G1", "gradeLabel", "G1", "venue", "大井競馬場", "auto", true, "ms", d0, "field", 10L, "winner", "ガンマ", "bet", 0L, "payout", 0L), Json.map("name", "春のテスト賞"));
        boolean kpiOn = data.kpi.raceIndex().size() == 3;
        check(kpiOn, "KPIにレース記録が3件");
        if (kpiOn) {
            RaceResultsView.Filter f = RaceResultsView.Filter.of("", "", "", "", "", "", "", 100);
            check(Json.l(RaceResultsView.search(data.kpi, f), "total", 0) == 3, "条件なしは3件");
            check(Json.l(RaceResultsView.search(data.kpi, RaceResultsView.Filter.of("", "", "春", "", "", "", "", 100)), "total", 0) == 2, "レース名の一部で2件");
            check(Json.l(RaceResultsView.search(data.kpi, RaceResultsView.Filter.of("", "", "", "OPEN", "", "", "", 100)), "total", 0) == 1, "クラスで1件");
            check(Json.l(RaceResultsView.search(data.kpi, RaceResultsView.Filter.of("", "", "", "", "大井", "", "", 100)), "total", 0) == 2, "競馬場で2件");
            check(Json.l(RaceResultsView.search(data.kpi, RaceResultsView.Filter.of("", "", "", "", "", "", "1", 100)), "total", 0) == 2, "自動のみ2件");
            check(Json.l(RaceResultsView.search(data.kpi, RaceResultsView.Filter.of("", "", "", "", "", "ガンマ", "", 100)), "total", 0) == 1, "勝ち馬名で1件");
            String day1 = Kpi.dayOf(d1), day0 = Kpi.dayOf(d0);
            check(Json.l(RaceResultsView.search(data.kpi, RaceResultsView.Filter.of(day1, day1, "", "", "", "", "", 100)), "total", 0) == 1, "日付(その日だけ)で1件: " + day1);
            check(Json.l(RaceResultsView.search(data.kpi, RaceResultsView.Filter.of(day0, day1, "", "", "", "", "", 100)), "total", 0) == 3, "日付の範囲で3件");
            String dash = day0.substring(0, 4) + "-" + day0.substring(4, 6) + "-" + day0.substring(6);
            check(Json.l(RaceResultsView.search(data.kpi, RaceResultsView.Filter.of(dash, dash, "", "", "", "", "", 100)), "total", 0) == 2, "yyyy-MM-dd でも絞り込める");
            check(Json.l(RaceResultsView.search(data.kpi, RaceResultsView.Filter.of("", "", "春", "G1", "大井", "", "1", 100)), "total", 0) == 1, "条件を重ねて1件");
            check(Json.list(RaceResultsView.search(data.kpi, RaceResultsView.Filter.of("", "", "", "", "", "", "", 1)), "items").size() == 1, "limit が効く");
            // 選択肢
            Map<String, Object> op = RaceResultsView.options(data, data.kpi);
            check(Json.list(op, "names").contains("夏の特別") && Json.list(op, "venues").contains("大井競馬場"), "選択肢に記録のレース名・競馬場が入る");
            check(Json.list(op, "grades").size() == Enums.Grade.values().length, "クラスの選択肢");
            // タブレット
            Map<String, Object> vm = RaceResultsView.tabletView(data, sch, "G1~~~~0~r1", now);
            check(Json.l(vm, "rrTotal", 0) == 2 && Json.list(vm, "rrItems").size() == 2, "タブレット: クラスで2件");
            check(vm.get("rrDetail") != null && Json.str(Json.obj0(vm.get("rrDetail")), "name", "").equals("春のテスト賞"), "タブレット: 選んだレースの詳細");
            check(Json.list(vm, "rrDays").size() == 7 && !Json.list(vm, "rrClosed").isEmpty(), "タブレット: 日付の候補と締切後のレース");
            Map<String, Object> vm2 = RaceResultsView.tabletView(data, sch, "", now);
            check(Json.l(vm2, "rrTotal", 0) == 3 && Json.l(vm2, "rrPages", 0) == 1, "タブレット: 条件なし");
            Map<String, Object> vm3 = RaceResultsView.tabletView(data, sch, "~~~~99~", now);
            check(Json.l(Json.obj0(vm3.get("rrFilter")), "p", -1) == 0, "ページは範囲内に収める");
        }
        System.out.println("RaceResultsViewTests: pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
