package com.keiba.web;

import com.keiba.core.*;

import java.util.*;

/** ギャング(組織)のWeb: マイページ(組織・手下・訓練・襲撃・取り立て・賭け)と管理(組織の一覧・解散・設定)。 */
final class GangApi {
    private GangApi() {}

    private static String findPlayer(GameData data, String name) {
        if (name == null || name.trim().isEmpty()) return "";
        for (String id : Players.allIds(data)) if (name.trim().equalsIgnoreCase(Players.nameOf(data, id))) return id;
        return "";
    }

    private static Map<String, Object> view(GameData data, String uuid, long now) {
        Map<String, Object> m = data.gang.view(uuid, now);
        m.put("skills", Gang.skillList());
        m.put("abil", new ArrayList<Object>(Arrays.asList((Object[]) Gang.ABIL)));
        Gang.Org o = data.gang.orgOf(uuid);
        List<Object> tg = new ArrayList<>();
        if (o != null) for (String u : data.gang.onlineList.get()) if (!u.equals(uuid) && !o.members.containsKey(u)) tg.add(Json.map("uuid", u, "name", Players.nameOf(data, u)));
        m.put("targets", tg);
        m.put("debtors", (long) (o == null ? 0 : data.gang.debtors().size()));
        return m;
    }

    private static Map<String, Object> res(GameData data, String uuid, Jobs.Res r, long now) {
        Map<String, Object> o = view(data, uuid, now);
        o.put("ok", r.ok); o.put("message", r.msg);
        if (!r.ok) o.put("error", r.msg);
        return o;
    }

    /** マイページ: GET=画面、POST gang/<操作>。 */
    @SuppressWarnings("unchecked")
    static Object player(GameData data, String method, String[] seg, Map<String, Object> in, String uuid, long now) {
        if (!method.equals("POST") || seg.length < 2) return view(data, uuid, now);
        String me = Players.nameOf(data, uuid);
        Gang g = data.gang;
        Jobs.Res r;
        switch (seg[1]) {
            case "create": r = g.create(uuid, me, Json.str(in, "name", ""), Json.i(in, "color", 0), now); break;
            case "invite": {
                String t = findPlayer(data, Json.str(in, "name", ""));
                r = t.isEmpty() ? new Jobs.Res(false, "その名前のプレイヤーが見つかりません", "", 0) : g.invite(uuid, t, now);
                break;
            }
            case "accept": r = g.accept(uuid, me, Json.str(in, "id", ""), now); break;
            case "decline": r = g.decline(uuid, Json.str(in, "id", "")); break;
            case "leave": r = g.leave(uuid, now); break;
            case "kick": r = g.kick(uuid, Json.str(in, "uuid", ""), now); break;
            case "promote": {
                Gang.Role role = "CAPTAIN".equals(Json.str(in, "role", "")) ? Gang.Role.CAPTAIN : Gang.Role.MEMBER;
                r = g.promote(uuid, Json.str(in, "uuid", ""), role, now);
                break;
            }
            case "transfer": r = g.transfer(uuid, Json.str(in, "uuid", ""), now); break;
            case "rename": r = g.rename(uuid, Json.str(in, "name", ""), now); break;
            case "dissolve": r = g.dissolve(uuid, now); break;
            case "donate": r = g.donate(uuid, Json.l(in, "amount", 0), now); break;
            case "withdraw": r = g.withdrawTreasury(uuid, Json.l(in, "amount", 0), now); break;
            case "hire": r = g.hire(uuid, Json.i(in, "idx", -1), now); break;
            case "fire": r = g.fire(uuid, Json.str(in, "npc", ""), now); break;
            case "assign": {
                Gang.Task t;
                try { t = Gang.Task.valueOf(Json.str(in, "task", "IDLE")); } catch (IllegalArgumentException e) { t = Gang.Task.IDLE; }
                r = g.assign(uuid, Json.str(in, "npc", ""), t, now);
                break;
            }
            case "betchat": r = g.setBetChat(uuid, Json.b(in, "on", false), now); break;
            case "rank": r = g.setRank(uuid, Json.str(in, "npc", ""), Json.i(in, "rank", 1), now); break;
            case "train": r = g.train(uuid, Json.str(in, "npc", ""), Json.str(in, "what", ""), now); break;
            case "collect": r = g.collect(uuid, Json.str(in, "npc", ""), now); break;
            case "raid": {
                List<String> ids = new ArrayList<>();
                for (Object x : Json.list(in, "npcs")) ids.add(String.valueOf(x));
                String t = Json.str(in, "target", "");
                r = g.raid(uuid, t, Players.nameOf(data, t), ids, now);
                break;
            }
            default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
        }
        return res(data, uuid, r, now);
    }

    private static List<Object> settings() {
        List<Object> l = new ArrayList<>();
        for (TradeSettings.Def d : TradeSettings.defs()) {
            if (!d.key.startsWith("gang.")) continue;
            l.add(Json.map("key", d.key, "label", d.label, "note", d.note, "min", d.min, "max", d.max, "def", d.def, "value", TradeSettings.get(d.key)));
        }
        return l;
    }

    /** 管理: GET=組織の一覧と設定、POST dissolve(id)。 */
    static Object admin(GameData data, String method, String[] seg, Map<String, Object> in, long now) {
        if (method.equals("POST") && seg.length >= 2) {
            if (!seg[1].equals("dissolve")) throw new WebAdmin.HttpError(404, "そんな操作はありません");
            Jobs.Res r = data.gang.adminDissolve(Json.str(in, "id", ""), now);
            Map<String, Object> o = data.gang.adminView();
            o.put("settings", settings()); o.put("ok", r.ok); o.put("message", r.msg);
            return o;
        }
        if (seg.length >= 3 && seg[1].equals("org")) {
            Map<String, Object> d = data.gang.adminOrg(seg[2], now);
            if (d == null) throw new WebAdmin.HttpError(404, "その組織はありません");
            return d;
        }
        Map<String, Object> o = data.gang.adminView();
        o.put("settings", settings());
        return o;
    }
}
