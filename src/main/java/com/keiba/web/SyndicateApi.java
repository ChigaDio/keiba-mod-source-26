package com.keiba.web;

import com.keiba.core.*;

import java.util.*;

/** シンジケート(種牡馬の共同保有)のWeb操作。マイページと視聴者ページで共通。 */
final class SyndicateApi {
    private SyndicateApi() {}

    /** 一覧: 進行中のシンジケート・自分が馬主のもの・出資しているもの・(プレイヤーなら)組める種牡馬。 */
    static Map<String, Object> overview(GameData data, Economy eco, String uuid, boolean canOwn, long now) {
        Syndicates sy = data.syndicates;
        List<Object> open = new ArrayList<>(), mine = new ArrayList<>(), hold = new ArrayList<>();
        for (Syndicates.Syn o : sy.list(Syndicates.State.ACTIVE)) {
            if (uuid != null && o.ownerUuid.equals(uuid)) continue;
            if (uuid != null && o.holders.containsKey(uuid)) continue;
            if (open.size() < 60) open.add(sy.view(o, uuid, now));
        }
        if (uuid != null) for (Syndicates.Syn o : sy.holdingsOf(uuid)) (o.ownerUuid.equals(uuid) ? mine : hold).add(sy.view(o, uuid, now));
        List<Object> stallions = new ArrayList<>();
        if (canOwn && uuid != null) {
            for (Horse h : data.horsesOf(uuid)) {
                if (h.sex != Enums.Sex.COLT || !h.retired || h.deceased) continue;
                String why = sy.eligible(h, uuid);
                Map<String, Object> m = Json.map("id", h.id, "name", h.name, "ok", why == null, "why", why == null ? "" : why, "g1", h.offspringG1, "wins", h.offspringWins);
                if (why == null) m.put("suggest", sy.suggest(h, now));
                stallions.add(m);
            }
        }
        return Json.map("enabled", Syndicates.enabled(), "open", open, "mine", mine, "holdings", hold, "stallions", stallions, "balance", uuid == null ? 0L : eco.balance(uuid), "now", now,
                "limits", Json.map("maxShares", TradeSettings.i("syn.maxShares"), "minPrice", TradeSettings.l("syn.minPrice"), "keepPct", TradeSettings.get("syn.ownerKeepPct"),
                        "feeSharePct", TradeSettings.get("syn.feeSharePct"), "discountPct", TradeSettings.get("syn.memberDiscountPct"), "maxHoldPct", TradeSettings.get("syn.maxHoldPct"),
                        "tradeFeePct", TradeSettings.get("syn.tradeFeePct")));
    }

    /** 操作。viewer=true のときは、シンジケートを組む・解散する操作はできない(馬を持たないので)。 */
    static Map<String, Object> action(GameData data, Economy eco, String action, Map<String, Object> in, String uuid, String name, boolean canOwn, long now) {
        Syndicates sy = data.syndicates;
        String id = Json.str(in, "syn", "");
        Syndicates.Res r;
        switch (action) {
            case "open":
                if (!canOwn) throw new WebAdmin.HttpError(403, "シンジケートを組めるのは、牧場のオーナーだけです");
                r = sy.open(uuid, name, Json.str(in, "horse", ""), Json.i(in, "total", 0), Json.l(in, "price", 0), Json.i(in, "keep", 0), now); break;
            case "dissolve":
                if (!canOwn) throw new WebAdmin.HttpError(403, "操作できません");
                r = sy.dissolve(id, uuid, false, now); break;
            case "buy": r = sy.buy(eco, id, uuid, name, Json.i(in, "n", 1), now); if (r.ok) try { data.badges.onSyndicateBuy(uuid, Json.i(in, "n", 1), now); } catch (RuntimeException ignored) { } break;
            case "list": r = sy.listShares(id, uuid, name, Json.i(in, "n", 1), Json.l(in, "price", 0), now); break;
            case "unlist": r = sy.unlist(id, Json.str(in, "listing", ""), uuid, now); break;
            case "buyListing": r = sy.buyListing(eco, id, Json.str(in, "listing", ""), uuid, name, Json.i(in, "n", 1), now); break;
            default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
        }
        Syndicates.Syn o = sy.get(r.id.startsWith("s") ? r.id : id);
        return Json.map("ok", r.ok, r.ok ? "message" : "error", r.message, "balance", eco.balance(uuid), "id", r.id, "syn", o == null ? null : sy.view(o, uuid, now));
    }

    /** 地下イベントの画面用(GET)と、手を回す・情報屋から買う(POST)。 */
    static Map<String, Object> ugEvent(GameData data, Scheduler sch, Economy eco, String method, String[] seg, String uuid, long now) {
        if (uuid == null) return Json.map("ok", false);
        if (method.equals("POST") && seg.length >= 2) {
            UgEvents.Res r = seg[1].equals("bribe") ? data.ugEvents.bribe(eco, uuid, now) : seg[1].equals("tip") ? data.ugEvents.buyTip(eco, uuid, now) : null;
            if (r == null) throw new WebAdmin.HttpError(404, "そんな操作はありません");
            Map<String, Object> v = data.ugEvents.view(sch, uuid, now);
            Map<String, Object> o = Json.map("ok", r.ok, "message", r.message, "ug", v == null ? Json.map() : v);
            if (!r.ok) o.put("error", r.message);
            return o;
        }
        Map<String, Object> v = data.ugEvents.view(sch, uuid, now);
        return v == null ? Json.map("enabled", false) : v;
    }
}
