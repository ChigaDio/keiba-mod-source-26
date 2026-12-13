package com.keiba.core;

import com.keiba.core.Enums.BetType;

import java.util.*;

/**
 * キャリーオーバー付きの大型レース(ジャックポット)。
 * <p>
 * 対象の券種(既定は三連単)に、<b>実際に馬券を買った人</b>の的中者が出なかったとき、積み立てが次回の同じレースに持ち越される。
 * 毎回、主催者の元手({@link RaceDef#jackpotSeed})と、対象の馬券の売上の一部({@code jp.takePct}%)が積み立てに足される。
 * 的中者が出たら、積み立て全体を、的中した馬券の金額に応じて山分けする(通常の払戻とは別に支払う)。
 * ファン投票(仮想売上)は分け前を受け取らない。積み立てはレースの定義ごとに NS meta の "jackpot:&lt;レースID&gt;" に保存する。
 */
public final class Jackpot {
    private final GameData data;
    public Jackpot(GameData data) { this.data = data; }

    private static String key(String raceId) { return "jackpot:" + raceId; }

    private Map<String, Object> load(String raceId) {
        Map<String, Object> m = data.store.getMap(Store.NS_META, key(raceId));
        return m == null ? new LinkedHashMap<>() : m;
    }

    /** いまの持ち越し額(元手を含まない)。 */
    public synchronized long fund(String raceId) { return Json.l(load(raceId), "fund", 0); }

    /** 次の開催で、当てた人が分け合う総額の見込み(持ち越し+元手)。 */
    public synchronized long pot(RaceDef d) { return d == null || !d.jackpot ? 0 : Math.min(cap(), fund(d.id) + d.jackpotSeed); }

    private static long cap() { return TradeSettings.l("jp.cap"); }

    /** 画面の一覧に付ける情報。大型レースでなければ空の Map。 */
    public Map<String, Object> infoOr(RaceDef d) { Map<String, Object> m = info(d); return m == null ? new LinkedHashMap<>() : m; }

    /** 画面に出す情報(大型レースでなければ null)。 */
    public synchronized Map<String, Object> info(RaceDef d) {
        if (d == null || !d.jackpot) return null;
        Map<String, Object> m = load(d.id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("on", true);
        out.put("type", d.jackpotType.name());
        out.put("typeLabel", d.jackpotType.label);
        out.put("fund", Json.l(m, "fund", 0));
        out.put("seed", d.jackpotSeed);
        out.put("pot", pot(d));
        out.put("carried", Json.i(m, "carried", 0));
        out.put("runs", Json.i(m, "runs", 0));
        out.put("hits", Json.i(m, "hits", 0));
        out.put("lastHitMs", Json.l(m, "lastHitMs", 0));
        out.put("lastHitAmount", Json.l(m, "lastHitAmount", 0));
        out.put("lastHitNames", Json.list(m, "lastHitNames"));
        out.put("biggest", Json.l(m, "biggest", 0));
        out.put("potText", Money.fmt(pot(d)));
        out.put("fundText", Money.fmt(Json.l(m, "fund", 0)));
        out.put("prizeText", Money.fmt(d.prize));
        out.put("seedText", Money.fmt(d.jackpotSeed));
        out.put("biggestText", Money.fmt(Json.l(m, "biggest", 0)));
        out.put("lastHitText", Money.fmt(Json.l(m, "lastHitAmount", 0)));
        return out;
    }

    /**
     * レースの確定。対象の馬券の的中者に積み立てを分配する支払いを返す。的中者なしなら持ち越す。同じレース(instanceId)を二重に精算しない。
     * msgs には、全体向けの知らせ(ニュース)の文を足す。
     */
    public synchronized List<Settlement.Payment> settle(RaceInstance inst, RaceDef def, List<Betting.Ticket> tickets, int[] finishNumbers, int fieldSize, List<String> msgs, long now) {
        List<Settlement.Payment> out = new ArrayList<>();
        if (def == null || !def.jackpot || inst == null) return out;
        Map<String, Object> m = load(def.id);
        if (inst.id.equals(Json.str(m, "lastInst", ""))) return out;
        long stake = 0;
        Set<String> winKeys = Betting.winningKeys(def.jackpotType, Betting.onlyBettable(finishNumbers, fieldSize), fieldSize);
        List<Betting.Ticket> winners = new ArrayList<>();
        Set<String> buyers = new HashSet<>();
        for (Betting.Ticket t : tickets) {
            if (t.type != def.jackpotType || t.amount <= 0) continue;
            stake += t.amount; buyers.add(t.playerId);
            if (winKeys.contains(Betting.key(t.type, t.picks))) winners.add(t);
        }
        long fund = Json.l(m, "fund", 0);
        long add = def.jackpotSeed + Math.round(stake * TradeSettings.get("jp.takePct") / 100.0);
        long pot = Math.min(cap(), fund + add);
        m.put("runs", Json.i(m, "runs", 0) + 1);
        m.put("lastInst", inst.id);
        boolean enough = buyers.size() >= TradeSettings.i("jp.minStake");
        if (!winners.isEmpty() && enough && pot > 0) {
            long sum = 0; for (Betting.Ticket t : winners) sum += t.amount;
            long paid = 0; Map<String, Long> by = new LinkedHashMap<>();
            for (int k = 0; k < winners.size(); k++) {
                Betting.Ticket t = winners.get(k);
                long share = k == winners.size() - 1 ? pot - paid : Math.round((double) pot * t.amount / sum);
                share = Math.max(0, Math.min(share, pot - paid));
                paid += share;
                by.merge(t.playerId, share, Long::sum);
                if (share > 0) out.add(new Settlement.Payment(t.playerId, share, "ジャックポット的中 " + def.name + " " + t.label()));
            }
            List<Object> names = new ArrayList<>();
            for (String id : by.keySet()) { String nm = winners.stream().filter(t -> t.playerId.equals(id)).map(t -> t.playerName).findFirst().orElse(""); names.add(nm.isEmpty() ? "匿名" : nm); }
            for (Map.Entry<String, Long> e : by.entrySet()) { try { data.badges.onJackpot(e.getKey(), e.getValue(), now); } catch (RuntimeException ex) { /* バッジの失敗で精算を止めない */ } }
            m.put("fund", 0L); m.put("hits", Json.i(m, "hits", 0) + 1);
            m.put("lastHitMs", now); m.put("lastHitAmount", pot); m.put("lastHitNames", names);
            if (pot > Json.l(m, "biggest", 0)) m.put("biggest", pot);
            m.put("carried", 0);
            msgs.add("🎰 " + def.name + " のジャックポット " + Money.fmt(pot) + " を、" + by.size() + "人が的中して分け合いました!");
        } else {
            long next = Math.min(cap(), Math.round(pot * TradeSettings.get("jp.carryPct") / 100.0));
            m.put("fund", next);
            m.put("carried", Json.i(m, "carried", 0) + 1);
            msgs.add("🎰 " + def.name + " は" + def.jackpotType.label + "の的中者なし。ジャックポットは " + Money.fmt(next) + " に積み上がり、次回へ持ち越しです!");
        }
        data.store.putMap(Store.NS_META, key(def.id), m);
        try { data.news.add("jackpot", msgs.get(msgs.size() - 1), "", now); } catch (RuntimeException ex) { /* 知らせの失敗で精算を止めない */ }
        return out;
    }

    // ------------------------------------------------------------------ 初期のレース

    public static final String RACE_ID = "golden_jackpot";
    private static final String META = "jackpotSeeded";

    /** 東京競馬場の既定のレース。 */
    public static RaceDef defaultRace() {
        RaceDef d = new RaceDef();
        d.id = RACE_ID; d.name = "黄金の大祭典"; d.grade = Enums.Grade.G1; d.venueType = RaceDef.VenueType.CENTRAL; d.venueId = "tokyo";
        d.surface = Enums.Surface.TURF; d.distance = 2400; d.ageRule = Enums.AgeRule.THREE_UP;
        d.prize = Money.racePrize(Enums.Grade.G1, 300_000);
        d.entryFee = 0; d.minField = 12; d.maxField = 18; d.minWins = 2;
        d.gloryTitle = "黄金の覇者"; d.winSkillPoints = 80;
        d.description = "東京競馬場の特別な大一番。三連単にキャリーオーバーつき。的中者が出るまで積み立てが持ち越され、当たれば桁違いの配当になる。";
        d.jackpot = true; d.jackpotType = BetType.TRIFECTA; d.jackpotSeed = 3_000_000_000L;
        return d;
    }

    /** 東京競馬場(IDかテンプレートが tokyo)のローテーションに、1度だけ足す。既存のワールドにも使う。 */
    public static int applyOnce(GameData d) {
        if (d.store.getMap(Store.NS_META, META) != null) return -1;
        int n = 0;
        if (!d.races.containsKey(RACE_ID)) { d.saveRace(defaultRace()); n++; }
        for (Venue v : d.venues.values()) {
            if (!isTokyo(v) || v.rotation.isEmpty() || v.rotation.contains(RACE_ID)) continue;
            v.rotation.add(Math.max(0, v.rotation.size() / 2), RACE_ID);
            d.saveVenue(v);
        }
        d.store.putMap(Store.NS_META, META, Json.map("done", true));
        return n;
    }

    public static boolean isTokyo(Venue v) { return v != null && ("tokyo".equals(v.id) || "tokyo".equals(v.templateId)); }
}
