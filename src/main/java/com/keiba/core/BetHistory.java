package com.keiba.core;

import java.util.*;

/**
 * 馬券の履歴の集計。レースごとの「買った総額・当たった券と外れた券の種類ごとの金額・払戻・収支」を、
 * プレイヤー側(マイページ・タブレット)と管理側(レース別にユーザーごと)で同じ計算で出す。
 * 馬券そのものはレースが終わっても保存されている(NS_TICKETS)ので、過去のレースも見られる。
 */
public final class BetHistory {
    private BetHistory() { }

    /** 1つの券種の集計。 */
    private static final class Acc {
        final String label; long count, amount, hitCount, hitAmount, missCount, missAmount, payout, pendingCount, pendingAmount;
        Acc(String label) { this.label = label; }
        void add(Betting.Ticket t) {
            count++; amount += t.amount;
            if (!t.settled) { pendingCount++; pendingAmount += t.amount; }
            else if (t.payout > 0) { hitCount++; hitAmount += t.amount; payout += t.payout; }
            else { missCount++; missAmount += t.amount; }
        }
        Map<String, Object> toMap() {
            return Json.map("type", label, "count", count, "amount", amount, "hitCount", hitCount, "hitAmount", hitAmount, "missCount", missCount, "missAmount", missAmount,
                    "pendingCount", pendingCount, "pendingAmount", pendingAmount, "payout", payout, "net", payout - hitAmount - missAmount);
        }
    }

    /** 券種ごと(券種の並びは決まった順)。 */
    static List<Object> byType(List<Betting.Ticket> ts) {
        Map<Enums.BetType, Acc> m = new EnumMap<>(Enums.BetType.class);
        for (Betting.Ticket t : ts) m.computeIfAbsent(t.type, k -> new Acc(k.label)).add(t);
        List<Object> out = new ArrayList<>();
        for (Acc a : m.values()) out.add(a.toMap());
        return out;
    }

    private static Map<String, Object> totals(List<Betting.Ticket> ts) {
        long amount = 0, pay = 0, hit = 0, miss = 0, pend = 0, hitAmt = 0, missAmt = 0, pendAmt = 0;
        for (Betting.Ticket t : ts) {
            amount += t.amount;
            if (!t.settled) { pend++; pendAmt += t.amount; } else if (t.payout > 0) { hit++; hitAmt += t.amount; pay += t.payout; } else { miss++; missAmt += t.amount; }
        }
        return Json.map("count", (long) ts.size(), "amount", amount, "payout", pay, "net", pay - hitAmt - missAmt, "hitCount", hit, "hitAmount", hitAmt, "missCount", miss, "missAmount", missAmt, "pendingCount", pend, "pendingAmount", pendAmt);
    }

    private static Map<String, Object> ticketRow(Betting.Ticket t) {
        return Json.map("type", t.type.label, "label", t.label(), "amount", t.amount, "settled", t.settled, "payout", t.payout, "created", t.createdMs);
    }

    private static List<Betting.Ticket> all(GameData data) {
        List<Betting.Ticket> l = new ArrayList<>();
        for (String id : data.store.ids(Store.NS_TICKETS)) {
            Map<String, Object> m = data.store.getMap(Store.NS_TICKETS, id);
            if (m != null) { try { l.add(Betting.Ticket.fromMap(m)); } catch (RuntimeException e) { /* 壊れた馬券は数えない */ } }
        }
        return l;
    }

    private static Map<String, Object> raceHead(GameData data, String instId) {
        Map<String, Object> im = data.store.getMap(Store.NS_INSTANCES, instId);
        RaceInstance inst = im == null ? null : RaceInstance.fromMap(im);
        RaceDef def = inst == null ? null : data.races.get(inst.raceId);
        Venue v = inst == null ? null : data.venues.get(inst.venueId);
        List<Object> fin = new ArrayList<>();
        if (inst != null && inst.settled) for (int i = 0; i < inst.finishNumbers.length && i < 3; i++) fin.add((long) inst.finishNumbers[i]);
        return Json.map("inst", instId, "race", def == null ? (inst == null ? instId : inst.raceId) : def.name, "grade", def == null ? "" : def.grade.label, "venue", v == null ? "" : v.name,
                "settled", inst != null && inst.settled, "finish", fin);
    }

    /** そのプレイヤーの馬券を、レースごとに(新しい順)。 */
    public static Map<String, Object> ofPlayer(GameData data, String uuid, int limit) {
        List<Betting.Ticket> mine = new ArrayList<>();
        for (Betting.Ticket t : all(data)) if (uuid.equals(t.playerId)) mine.add(t);
        Map<String, List<Betting.Ticket>> byRace = new LinkedHashMap<>();
        mine.sort((a, b) -> Long.compare(b.createdMs, a.createdMs));
        for (Betting.Ticket t : mine) byRace.computeIfAbsent(t.raceInstanceId, k -> new ArrayList<>()).add(t);
        List<Object> races = new ArrayList<>();
        for (Map.Entry<String, List<Betting.Ticket>> e : byRace.entrySet()) {
            if (races.size() >= limit) break;
            List<Betting.Ticket> ts = e.getValue();
            Map<String, Object> r = new LinkedHashMap<>(raceHead(data, e.getKey()));
            r.put("ms", ts.get(0).createdMs);
            r.put("totals", totals(ts));
            r.put("byType", byType(ts));
            List<Object> rows = new ArrayList<>();
            for (Betting.Ticket t : ts) { if (rows.size() >= 40) break; rows.add(ticketRow(t)); }
            r.put("tickets", rows);
            races.add(r);
        }
        return Json.map("races", races, "raceCount", (long) byRace.size(), "totals", totals(mine), "byType", byType(mine));
    }

    /** そのレースの馬券を、ユーザーごとに。馬券の受付が終わるまでは見せない(管理者向け)。 */
    public static Map<String, Object> ofRace(GameData data, Scheduler sch, String instId, long now) {
        RaceInstance live = sch == null ? null : sch.instance(instId);
        if (live != null && sch.bettingOpen(live, now)) return Json.map("hidden", true, "message", "馬券の受付が終わると、ユーザーごとの賭けが見られます");
        List<Betting.Ticket> ts = new ArrayList<>();
        for (Betting.Ticket t : all(data)) if (instId.equals(t.raceInstanceId)) ts.add(t);
        Map<String, List<Betting.Ticket>> byUser = new LinkedHashMap<>();
        ts.sort((a, b) -> Long.compare(a.createdMs, b.createdMs));
        for (Betting.Ticket t : ts) byUser.computeIfAbsent(t.playerId, k -> new ArrayList<>()).add(t);
        List<Object> users = new ArrayList<>();
        for (Map.Entry<String, List<Betting.Ticket>> e : byUser.entrySet()) {
            List<Betting.Ticket> l = e.getValue();
            String nm = l.get(0).playerName;
            if (nm == null || nm.isEmpty()) nm = Players.nameOf(data, e.getKey());
            List<Object> rows = new ArrayList<>();
            for (Betting.Ticket t : l) rows.add(ticketRow(t));
            users.add(Json.map("uuid", e.getKey(), "name", nm, "gang", e.getKey().startsWith("gang:"), "totals", totals(l), "byType", byType(l), "tickets", rows));
        }
        users.sort((a, b) -> Long.compare(Json.l(Json.obj0(Json.obj0(b).get("totals")), "amount", 0), Json.l(Json.obj0(Json.obj0(a).get("totals")), "amount", 0)));
        Map<String, Object> out = new LinkedHashMap<>(raceHead(data, instId));
        out.put("hidden", false); out.put("users", users); out.put("totals", totals(ts)); out.put("byType", byType(ts));
        return out;
    }
}
