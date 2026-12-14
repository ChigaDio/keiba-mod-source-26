package com.keiba.web;

import com.keiba.core.*;

import java.util.*;

/** 管理Webの「バベルの塔」: GET=状態、POST place/build/remove/release/reset/assign/chips/grant/prizes/prizes-default。 */
final class BabelApi {
    private BabelApi() {}

    private static Map<String, Object> res(Babel.Res r) { Map<String, Object> m = new LinkedHashMap<>(r.data); m.put("ok", r.ok); m.put("message", r.msg); if (!r.ok) m.put("error", r.msg); return m; }

    static Object admin(TradeHub h, String method, String[] seg, Map<String, Object> in, long now) {
        Babel b = h.babel;
        if (seg.length == 1) {
            if (!method.equals("GET")) throw new WebAdmin.HttpError(405, "未対応の操作です");
            return b.adminView();
        }
        if (!method.equals("POST")) throw new WebAdmin.HttpError(405, "未対応の操作です");
        switch (seg[1]) {
            case "place": {
                Babel.Res r = b.place(Json.str(in, "dim", "minecraft:overworld"), Json.i(in, "x", 0), Json.i(in, "y", 64), Json.i(in, "z", 0));
                if (r.ok && Json.b(in, "build", false)) { Babel.Res q = b.requestBuild(); if (!q.ok) return res(q); }
                return res(r);
            }
            case "build": return res(b.requestBuild());
            case "remove": return res(b.remove());
            case "release": return res(b.adminRelease(Json.i(in, "number", 0), now));
            case "reset": return res(b.adminResetRoom(Json.i(in, "number", 0)));
            case "assign": {
                String name = Json.str(in, "name", "");
                String uuid = h.uuidByName(name);
                if (uuid == null || uuid.isEmpty()) return Json.map("ok", false, "error", "そのプレイヤーが見つかりません: " + name, "message", "そのプレイヤーが見つかりません: " + name);
                return res(b.adminAssign(Json.i(in, "number", 0), uuid, name, now));
            }
            case "chips": {
                String name = Json.str(in, "name", "");
                String uuid = h.uuidByName(name);
                if (uuid == null || uuid.isEmpty()) return Json.map("ok", false, "error", "そのプレイヤーが見つかりません: " + name, "message", "そのプレイヤーが見つかりません: " + name);
                long total = b.adminChips(uuid, Json.l(in, "delta", 0));
                return Json.map("ok", true, "message", name + " のチップ: " + total + "枚", "chips", total);
            }
            case "grant": {
                String name = Json.str(in, "name", "");
                String uuid = h.uuidByName(name);
                if (uuid == null || uuid.isEmpty()) return Json.map("ok", false, "error", "そのプレイヤーが見つかりません: " + name, "message", "そのプレイヤーが見つかりません: " + name);
                Boolean right = in.containsKey("right") ? Json.b(in, "right", false) : null, passport = in.containsKey("passport") ? Json.b(in, "passport", false) : null;
                return res(b.adminGrant(uuid, name, right, passport, now));
            }
            case "prizes": {
                List<Babel.Prize> l = new ArrayList<>();
                for (Object o : Json.list(in, "prizes")) l.add(Babel.Prize.fromMap(Json.obj0(o)));
                return res(b.savePrizes(l));
            }
            case "slot": return res(b.setSlotSetting(Json.str(in, "key", ""), Json.i(in, "setting", 0)));
            case "slot-all": return res(b.setSlotSettingAll(Json.i(in, "floor", 0), Json.i(in, "setting", 0)));
            case "slot-ovr": return res(b.setSlotOvr(Json.str(in, "key", ""), Json.str(in, "ovr", ""), Json.d(in, "value", 0)));
            case "slot-ovr-all": return res(b.setSlotOvrAll(Json.i(in, "floor", 0), Json.str(in, "ovr", ""), Json.d(in, "value", 0)));
            case "prizes-default": return res(b.resetPrizes());
            default: throw new WebAdmin.HttpError(404, "そのAPIはありません");
        }
    }
}
