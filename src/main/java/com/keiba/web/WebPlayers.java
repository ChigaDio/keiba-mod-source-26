package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.*;

import java.util.*;

/** 管理Webの「馬の閲覧・編集」「プレイヤー(所持金・牧場・馬券)」「ランキング・殿堂」API の実装。 */
final class WebPlayers {
    private final GameData data;
    private final Economy economy;

    WebPlayers(GameData data, Economy economy) { this.data = data; this.economy = economy; }

    // ------------------------------------------------------------------ 馬
    private static final Set<String> EDITABLE = new HashSet<>(Arrays.asList(
            "name", "nickname", "sex", "ownerUuid", "ownerName", "stats", "potential", "apt", "style", "temper", "growth", "skills", "hints",
            "skillPoints", "factors", "fatigue", "mood", "health", "retired", "studAvailable", "studFee", "wins", "runs", "seconds", "thirds",
            "g1Wins", "earnings", "titles", "frailty", "jockeyPref", "lineage", "offspringWins", "offspringG1", "lifespan", "deceased", "birthMs"));

    Map<String, Object> horseDetail(String id) {
        Horse h = data.horse(id);
        if (h == null) throw new WebAdmin.HttpError(404, "馬が見つかりません: " + id);
        Map<String, Object> m = h.toMap();
        m.remove("pregnantSireData");
        m.put("hallOfFame", h.hallOfFameMs > 0);
        m.put("temperLabel", h.temper.label); m.put("growthLabel", h.growth.label);
        List<Object> fl = new ArrayList<>();
        for (Horse.Factor f : h.factors) fl.add(Json.map("kind", f.kind, "index", f.index, "stars", f.stars, "skill", f.skillId, "label", f.label()));
        m.put("factorLabels", fl);
        List<Object> ped = new ArrayList<>();
        for (int i = 1; i < 32; i++) ped.add(Genetics.pedName(h.ped[i]));
        m.put("pedNames", ped);
        m.put("inbreedF", Genetics.inbreedingCoefficient(h.ped));
        return m;
    }

    Map<String, Object> editHorse(String id, Map<String, Object> in) {
        Horse h = data.horse(id);
        if (h == null) throw new WebAdmin.HttpError(404, "馬が見つかりません: " + id);
        Map<String, Object> m = h.toMap();
        for (Map.Entry<String, Object> e : in.entrySet()) if (EDITABLE.contains(e.getKey())) m.put(e.getKey(), e.getValue());
        checkEnum(m, "sex", Sex.values()); checkEnum(m, "style", Style.values());
        checkEnum(m, "temper", Temper.values()); checkEnum(m, "growth", Growth.values());
        if (Json.b(in, "clearInjury", false)) m.put("injuredUntil", 0L);
        Horse n = Horse.fromMap(m);
        n.id = h.id;
        if (n.name == null || n.name.isBlank() || n.name.length() > 24) throw new IllegalArgumentException("馬名は1〜24文字です");
        for (int i = 0; i < 5; i++) {
            n.stats.set(i, n.stats.get(i)); n.potential.set(i, n.potential.get(i)); // 1〜1200 に丸める
        }
        if (n.lifespan != 0 && (n.lifespan < 5 || n.lifespan > 60)) throw new IllegalArgumentException("寿命は5〜60歳です(0=標準)");
        if (n.deceased && n.diedMs == 0) n.diedMs = System.currentTimeMillis();
        if (!n.deceased) n.diedMs = 0;
        n.mood = Math.max(-2, Math.min(2, n.mood));
        n.fatigue = Math.max(0, Math.min(100, n.fatigue));
        n.health = Math.max(0, Math.min(100, n.health));
        n.frailty = Math.max(-0.5, Math.min(1.0, n.frailty));
        n.wins = Math.max(0, n.wins); n.runs = Math.max(n.wins, n.runs); n.earnings = Math.max(0, n.earnings);
        if (in.containsKey("hallOfFame")) n.hallOfFameMs = Json.b(in, "hallOfFame", false) ? (h.hallOfFameMs > 0 ? h.hallOfFameMs : System.currentTimeMillis()) : 0;
        data.saveHorse(n);
        return horseDetail(id);
    }

    private static void checkEnum(Map<String, Object> m, String key, Enum<?>[] vals) {
        Object v = m.get(key);
        for (Enum<?> e : vals) if (e.name().equals(String.valueOf(v))) return;
        throw new IllegalArgumentException(key + " が不正です: " + v);
    }

    void deleteHorse(String id) {
        Horse h = data.horse(id);
        if (h == null) throw new WebAdmin.HttpError(404, "馬が見つかりません: " + id);
        if (!h.registeredRaceId.isEmpty()) throw new WebAdmin.HttpError(409, "レースに登録中のため削除できません");
        data.store.delete(Store.NS_HORSES, id);
    }

    // ------------------------------------------------------------------ プレイヤー
    Map<String, Object> playerList() {
        List<Object> out = new ArrayList<>();
        Map<String, int[]> ticketCount = new HashMap<>();
        for (String tid : data.store.ids(Store.NS_TICKETS)) {
            Map<String, Object> tm = data.store.getMap(Store.NS_TICKETS, tid);   // 馬券を作り直さず、持ち主だけ見る
            if (tm != null) ticketCount.computeIfAbsent(Json.str(tm, "player", ""), k -> new int[1])[0]++;
        }
        Map<String, int[]> horseCount = new HashMap<>();
        for (Map.Entry<String, Integer> en : data.horseCountByOwner().entrySet()) horseCount.put(en.getKey(), new int[]{en.getValue()});
        for (String uuid : Players.allIds(data)) {
            Map<String, Object> pm = data.store.getMap(Store.NS_PLAYERS, uuid);
            out.add(Json.map("uuid", uuid, "name", Players.nameOf(data, uuid), "balance", economy.balance(uuid),
                    "horses", horseCount.getOrDefault(uuid, new int[1])[0], "tickets", ticketCount.getOrDefault(uuid, new int[1])[0],
                    "lastSeen", pm == null ? 0 : Json.l(pm, "lastSeen", 0)));
        }
        return Json.map("items", out);
    }

    Map<String, Object> playerDetail(String uuid) {
        if (!Players.allIds(data).contains(uuid)) throw new WebAdmin.HttpError(404, "プレイヤーが見つかりません");
        Farm farm = Farm.load(data.store, uuid);
        Map<String, Object> fm = new LinkedHashMap<>();
        for (Farm.Facility f : Farm.Facility.values()) fm.put(f.name(), Json.map("label", f.label, "level", farm.level(f), "upgradeCost", farm.upgradeCost(f)));
        List<Object> horses = new ArrayList<>();
        for (Horse h : data.horsesOf(uuid))
            horses.add(Json.map("id", h.id, "name", h.name, "sex", h.sex.name(), "retired", h.retired, "wins", h.wins, "runs", h.runs, "earnings", h.earnings,
                    "g1Wins", h.g1Wins, "temper", h.temper.label, "growth", h.growth.label, "hallOfFame", h.hallOfFameMs > 0));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("uuid", uuid); out.put("name", Players.nameOf(data, uuid)); out.put("balance", economy.balance(uuid));
        out.put("farm", fm); out.put("horses", horses);
        out.putAll(ticketSummary(uuid, 200));
        return out;
    }

    /** 馬券の一覧(新しい順)と、賭け金・払戻の合計。 */
    Map<String, Object> ticketSummary(String playerUuid, int limit) { return ticketSummary(playerUuid, limit, false); }

    /** faces=true なら、各馬券に本物風の券面データ(face)を付ける(2次元コードは新しい30枚だけ)。 */
    Map<String, Object> ticketSummary(String playerUuid, int limit, boolean faces) {
        List<Betting.Ticket> ts = new ArrayList<>();
        for (String tid : data.store.ids(Store.NS_TICKETS)) {
            Betting.Ticket t = Betting.Ticket.fromMap(data.store.getMap(Store.NS_TICKETS, tid));
            if (playerUuid == null || playerUuid.equals(t.playerId)) ts.add(t);
        }
        ts.sort(Comparator.comparingLong((Betting.Ticket t) -> -t.createdMs).thenComparing(t -> t.id));
        long bet = 0, paid = 0; int hit = 0, settled = 0;
        List<Object> items = new ArrayList<>();
        for (Betting.Ticket t : ts) {
            bet += t.amount; if (t.settled) { settled++; paid += t.payout; if (t.payout > 0) hit++; }
            if (items.size() < limit) {
                RaceInstance inst = null;
                Map<String, Object> im = data.store.getMap(Store.NS_INSTANCES, t.raceInstanceId);
                if (im != null) inst = RaceInstance.fromMap(im);
                RaceDef def = inst == null ? null : data.races.get(inst.raceId);
                Map<String, Object> row = Json.map("id", t.id, "player", t.playerId, "playerName", t.playerName, "race", t.raceInstanceId,
                        "raceName", def == null ? "" : def.name, "type", t.type.name(), "label", t.label(), "amount", t.amount,
                        "settled", t.settled, "payout", t.payout, "created", t.createdMs);
                if (faces) row.put("face", TicketFace.build(t, inst, def, inst == null ? null : data.venues.get(inst.venueId), items.size() < 30));
                items.add(row);
            }
        }
        return Json.map("tickets", items, "totalBet", bet, "totalPayout", paid, "ticketCount", ts.size(), "settledCount", settled, "hitCount", hit);
    }

    Map<String, Object> editPlayer(String uuid, Map<String, Object> in) {
        if (in.containsKey("balance")) {
            long b = Json.l(in, "balance", 0);
            if (b < 0 || b > 1_000_000_000_000L) throw new IllegalArgumentException("所持金が不正です");
            economy.setBalance(uuid, b);
        }
        if (in.get("farm") instanceof Map) {
            @SuppressWarnings("unchecked") Map<String, Object> fm = (Map<String, Object>) in.get("farm");
            Farm farm = Farm.load(data.store, uuid);
            for (Farm.Facility f : Farm.Facility.values()) if (fm.containsKey(f.name())) {
                Object v = fm.get(f.name());
                int lv = v instanceof Map ? Json.i(Json.obj(fm, f.name()), "level", 1) : ((Number) v).intValue();
                if (lv < 1 || lv > Farm.MAX_LEVEL) throw new IllegalArgumentException(f.label + "のレベルは1〜" + Farm.MAX_LEVEL + "です");
                farm.setLevel(f, lv);
            }
            farm.save(data.store);
        }
        if (in.containsKey("name")) {
            String nm = Json.str(in, "name", "");
            if (!nm.isBlank() && nm.length() <= 32) Players.set(data.store, uuid, nm);
        }
        return playerDetail(uuid);
    }

    // ------------------------------------------------------------------ ランキング・殿堂
    Map<String, Object> rankings(int limit) {
        return Rankings.compute(data.allHorses(), Math.max(1, Math.min(200, limit)));
    }

    Map<String, Object> induct() {
        List<Horse> all = data.allHorses();
        int n = Rankings.inductAll(all, System.currentTimeMillis());
        for (Horse h : all) if (h.hallOfFameMs > 0) data.saveHorse(h);
        return Json.map("ok", true, "inducted", n);
    }
}
