package com.keiba.web;

import com.keiba.core.*;

import java.util.*;

/**
 * 管理Webの「営業時間」: 状態・設定(開店・閉店・止める/キック・ラストコール)・営業時間の外にある予定の寄せなおし・
 * 営業時間外も入れる人・設定のプリセット。営業時間の設定は管理Webだけで変えます(設定ファイルにはありません)。
 */
final class OpsApi {
    private OpsApi() {}

    private static final String[] KEYS = {"ops.enabled", "ops.openHour", "ops.closeHour", "ops.zoneOffsetMin",
            "ops.freeze", "ops.kick", "ops.lastCallMin", "ops.warnMin", "world.auto.perDay", "world.host.dailyLimit"};

    private static String hm(int minute) { return String.format("%02d:%02d", minute / 60, minute % 60); }

    private static List<Object> warnings(GameData data, TradeHub hub) {
        List<Object> warn = new ArrayList<>();
        if (!Ops.active()) return warn;
        if (hub != null) for (SaleVenue v : hub.sales.venues()) for (int m : v.startMinutes)
            if (!Ops.minuteStartOk(m)) warn.add(Json.map("kind", "セール", "name", v.name, "time", hm(m), "id", v.id));
        for (EventSlot s : data.slots.values())
            if (s.enabled && !Ops.minuteStartOk(Math.floorMod(s.minuteOfDay - s.zone() + TradeSettings.i("ops.zoneOffsetMin"), 1440)) && s.dayMask != 0)
                warn.add(Json.map("kind", "開催枠", "name", s.name, "time", hm(s.minuteOfDay), "id", s.id));
            else if (s.enabled && s.dayMask == 0 && s.onceMs > System.currentTimeMillis() && !Ops.startOk(s.onceMs, 0))
                warn.add(Json.map("kind", "開催枠(単発)", "name", s.name, "time", CustomRaces.fmtDate(s.onceMs), "id", s.id));
        for (CustomRaces.Booking b : data.custom.open())
            if (b.startMs > System.currentTimeMillis() && !Ops.startOk(b.startMs, 0)) warn.add(Json.map("kind", "カスタム開催の予約", "name", b.hostName, "time", CustomRaces.fmtDate(b.startMs), "id", b.id));
        return warn;
    }

    private static Map<String, Object> view(GameData data, TradeHub hub, long now) {
        Map<String, Object> vals = new LinkedHashMap<>();
        for (String k : KEYS) vals.put(k, TradeSettings.get(k));
        List<Object> items = new ArrayList<>();
        for (String k : KEYS) { TradeSettings.Def d = TradeSettings.def(k); items.add(Json.map("key", k, "label", d.label, "note", d.note, "value", TradeSettings.get(k), "min", d.min, "max", d.max)); }
        return Json.map("status", Ops.status(now), "values", vals, "items", items, "warnings", warnings(data, hub), "allow", new ArrayList<Object>(Ops.allowList()),
                "presets", Presets.list(data.store), "yearHours", Training.CFG.yearMs / 3_600_000.0);
    }

    private static double num(Map<String, Object> m, String k, double d) { Object o = m.get(k); return o instanceof Number n ? n.doubleValue() : d; }

    /** seg: ["ops"] または ["ops", 操作] */
    static Object handle(GameData data, TradeHub hub, String method, String[] seg, Map<String, Object> in, long now) {
        boolean post = method.equals("POST") || method.equals("PUT");
        String op = seg.length > 1 ? seg[1] : "";
        if (!post) return view(data, hub, now);
        switch (op) {
            case "save": {
                Map<String, Double> vals = new LinkedHashMap<>();
                for (String k : KEYS) if (in.get(k) instanceof Number n) vals.put(k, n.doubleValue());
                Map<String, Object> r = OpsTune.apply(data, hub, vals, Json.b(in, "fit", true), now);
                data.kpi.log("admin", "", "管理者", null, 0, "営業時間を変更 " + Ops.windowText(), "web", now);
                Map<String, Object> o = view(data, hub, now); o.put("ok", true); o.put("result", r);
                return o;
            }
            case "fit": {
                if (!Ops.active()) throw new IllegalArgumentException("営業時間を使っていないので、寄せる必要はありません");
                int fixed = OpsTune.fitSchedules(data, hub);
                data.kpi.log("admin", "", "管理者", null, 0, "営業時間の中へ予定を寄せた(" + fixed + "件)", "web", now);
                Map<String, Object> o = view(data, hub, now); o.put("ok", true); o.put("fixed", (long) fixed);
                return o;
            }
            case "allow": {
                List<String> names = new ArrayList<>();
                for (Object x : Json.list(in, "names")) names.add(String.valueOf(x));
                Ops.saveAllow(data.store, names);
                Map<String, Object> o = view(data, hub, now); o.put("ok", true);
                return o;
            }
            case "preset-save": {
                String n = Presets.save(data.store, Json.str(in, "name", ""), Json.str(in, "note", ""), now);
                Map<String, Object> o = view(data, hub, now); o.put("ok", true); o.put("saved", n);
                return o;
            }
            case "preset-load": {
                String name = Json.str(in, "name", "");
                Map<String, Object> r = Presets.load(data, hub, name, now);
                Map<String, Object> o = view(data, hub, now); o.put("ok", true); o.put("result", r);
                data.kpi.log("admin", "", "管理者", null, 0, "設定プリセットを読み込み: " + name, "web", now);
                return o;
            }
            case "preset-delete": {
                if (!Presets.delete(data.store, Json.str(in, "name", ""))) throw new IllegalArgumentException("そのプリセットはありません");
                Map<String, Object> o = view(data, hub, now); o.put("ok", true);
                return o;
            }
            default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
        }
    }
}
