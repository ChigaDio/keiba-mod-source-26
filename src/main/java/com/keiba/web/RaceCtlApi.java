package com.keiba.web;

import com.keiba.core.*;

import java.util.*;

/**
 * 管理Webの「レース進行」: 管理タブレットでできる進行の操作(段階を飛ばす・次の段階へ・次のレースや開催枠を今すぐ開く・馬の回復・掃除)を、
 * Webからも行えるようにする。GET=いまの状態、POST skip / next / open / slot / sweep。
 */
final class RaceCtlApi {
    private RaceCtlApi() {}

    static Object handle(GameData data, Scheduler sch, String method, String[] seg, Map<String, Object> in, long now) {
        if (sch == null) throw new WebAdmin.HttpError(503, "進行の仕組みが動いていません");
        if (seg.length == 1) {
            if (!method.equals("GET")) throw new WebAdmin.HttpError(405, "未対応の操作です");
            return view(data, sch, now);
        }
        if (!method.equals("POST")) throw new WebAdmin.HttpError(405, "未対応の操作です");
        switch (seg[1]) {
            case "skip": {
                RaceInstance inst = sch.instance(Json.str(in, "instance", ""));
                RaceInstance.State to;
                try { to = RaceInstance.State.valueOf(Json.str(in, "to", "")); } catch (IllegalArgumentException e) { return fail("飛ばす先の段階が正しくありません"); }
                String why = sch.skipTo(inst, to, now);
                if (why != null) return fail(why);
                data.kpi.log("admin_skip", "web", "管理Web", null, 0, (inst == null ? "" : inst.id) + " → " + to.label, "web", now);
                return ok("「" + to.label + "」まで飛ばします(数秒で切り替わります)");
            }
            case "next": {
                RaceInstance inst = sch.instance(Json.str(in, "instance", ""));
                String why = sch.skipNext(inst, now);
                if (why != null) return fail(why);
                data.kpi.log("admin_skip", "web", "管理Web", null, 0, (inst == null ? "" : inst.id) + " → 次の段階", "web", now);
                return ok("次の段階へ進めます(数秒で切り替わります)");
            }
            case "open": {
                String[] r = sch.openRaceNow(Json.str(in, "venue", ""), Json.str(in, "race", ""), now);
                if (r[0] != null) return fail(r[0]);
                data.kpi.log("admin_open", "web", "管理Web", null, 0, r[1], "web", now);
                return ok("レースの出走登録を開きました(" + r[1] + ")。続けて「受付を締め切って先へ」などで進められます");
            }
            case "slot": {
                String[] r = sch.openSlotNow(Json.str(in, "slot", ""), Math.max(1, Json.i(in, "minutes", 10)), now);
                if (r[0] != null) return fail(r[0]);
                data.kpi.log("admin_open", "web", "管理Web", null, 0, r[1], "web", now);
                return ok("開催枠の出走登録を開きました(" + r[1] + ")");
            }
            case "sweep": {   // ゲーム内の世界(馬・厩務員・騎手・リード)の掃除は、ゲームのほうが次の1秒以内に行う
                data.store.putMap(Store.NS_META, "webreq", Json.map("sweep", now));
                data.kpi.log("admin_sweep", "web", "管理Web", null, 0, "掃除を依頼", "web", now);
                return ok("掃除を依頼しました(ゲームが動いていれば、数秒で行われます)");
            }
            case "heal": {   // 馬の疲労・健康・やる気・怪我を回復
                Horse h = data.horse(Json.str(in, "horse", ""));
                if (h == null || h.deceased) return fail("その馬は見つかりません");
                h.fatigue = 0; h.health = 100; if (h.mood < 1) h.mood = 1;
                if (h.isInjured(now)) h.shortenInjury(now);
                data.saveHorse(h);
                data.kpi.log("admin_heal", "web", "管理Web", h.id, 0, h.name, "web", now);
                return ok(h.name + " の疲労・怪我・健康を回復しました");
            }
            default: throw new WebAdmin.HttpError(404, "そのAPIはありません");
        }
    }

    private static Map<String, Object> ok(String msg) { return Json.map("ok", true, "message", msg); }
    private static Map<String, Object> fail(String msg) { return Json.map("ok", false, "error", msg, "message", msg); }

    private static Object view(GameData data, Scheduler sch, long now) {
        List<Object> races = new ArrayList<>(), venues = new ArrayList<>(), slots = new ArrayList<>();
        for (Venue v : data.venues.values()) {
            for (RaceInstance i : sch.activeOf(v.id)) {
                RaceDef rd = data.races.get(i.raceId);
                List<Object> to = new ArrayList<>();
                for (RaceInstance.State s : RaceInstance.State.values())
                    if (s.ordinal() > i.state.ordinal() && s.ordinal() >= RaceInstance.State.PREP.ordinal() && s.ordinal() <= RaceInstance.State.DONE.ordinal()
                            && !(s.ordinal() > RaceInstance.State.RACING.ordinal() && i.state.ordinal() < RaceInstance.State.GATE.ordinal()))
                        to.add(Json.map("key", s.name(), "label", s.label));
                races.add(Json.map("instance", i.id, "venue", v.name, "race", rd == null ? i.raceId : rd.name, "state", i.state.name(), "stateLabel", i.state.label,
                        "remainingMs", sch.remaining(i, now), "entries", (long) i.entries.size(), "to", to));
            }
            if (!v.enabled) continue;
            RaceDef nx = null; int n = v.rotation.size(), cur = sch.cursorOf(v.id);
            for (int k = 0; k < n && nx == null; k++) nx = data.races.get(v.rotation.get((cur + k) % n));
            venues.add(Json.map("id", v.id, "name", v.name, "next", nx == null ? "" : nx.name, "nextId", nx == null ? "" : nx.id));
        }
        for (EventSlot s : data.slots.values()) {
            if (!s.enabled) continue;
            RaceDef rd = data.races.get(s.raceId); Venue sv = data.venues.get(s.venueId);
            slots.add(Json.map("id", s.id, "name", s.name, "race", rd == null ? s.raceId : rd.name, "venue", sv == null ? s.venueId : sv.name, "nextMs", s.nextStart(now)));
        }
        return Json.map("races", races, "venues", venues, "slots", slots, "now", now);
    }
}
