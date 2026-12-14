package com.keiba.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 開催される1回のレース(登録受付〜払戻まで)の状態。保存して再起動後も続きから進行できる。 */
public final class RaceInstance {

    public enum State {
        REGISTRATION("出走登録受付"), PREP("出走表確定・馬の移動準備"), TRANSFER("競馬場へ輸送"), STABLE("厩舎入り"),
        PADDOCK("パドック"), GATE("ゲート入り"), RACING("レース中"), RESULT("結果発表"), RETURN("牧場へ帰還"), DONE("終了");
        public final String label;
        State(String l) { label = l; }
    }

    public static final class Entry {
        public String horseId = "";
        public String ownerUuid = "";
        public String ownerName = "";
        public Enums.Style style = Enums.Style.SENKO;
        public int number, gate;
        public boolean com;
        /** 登録時の手数料を払ったか */
        public boolean feePaid;
        /** 主戦騎手(プレイヤー)のUUIDと、馬主から預かった騎乗料(レース後に騎手へ・取り消しなら馬主へ返す) */
        public String jockeyUuid = "";
        public long jockeyFee;
        /** このレースで着けた装備(馬鉄屋の装備のID。カンマ区切り)。レース後に耐久が減る */
        public String gear = "";

        public Map<String, Object> toMap() {
            return Json.map("horseId", horseId, "ownerUuid", ownerUuid, "ownerName", ownerName, "style", style.name(),
                    "number", number, "gate", gate, "com", com, "feePaid", feePaid, "jockeyUuid", jockeyUuid, "jockeyFee", jockeyFee, "gear", gear);
        }

        public static Entry fromMap(Map<String, Object> m) {
            Entry e = new Entry();
            e.horseId = Json.str(m, "horseId", ""); e.ownerUuid = Json.str(m, "ownerUuid", ""); e.ownerName = Json.str(m, "ownerName", "");
            e.style = Json.en(m, "style", Enums.Style.class, Enums.Style.SENKO);
            e.number = Json.i(m, "number", 0); e.gate = Json.i(m, "gate", 0); e.com = Json.b(m, "com", false);
            e.feePaid = Json.b(m, "feePaid", false);
            e.jockeyUuid = Json.str(m, "jockeyUuid", ""); e.jockeyFee = Json.l(m, "jockeyFee", 0); e.gear = Json.str(m, "gear", "");
            return e;
        }
    }

    public String id;
    public String raceId;
    public String venueId;
    public State state = State.REGISTRATION;
    public long stateStartMs;
    public long openMs;
    public long seed;
    /** このレースの荒れやすさ(最初に準備したときの設定を保存。0=未設定→今の設定)。再構築しても同じ結果にするため */
    public double chaos;
    public Enums.Weather weather = Enums.Weather.SUNNY;
    public Enums.Ground ground = Enums.Ground.GOOD;
    public List<Entry> entries = new ArrayList<>();
    /** 確定した出走馬スナップショット(COM含む)。PREP 以降に埋まる。再現計算の入力 */
    public List<Entrant> entrants = new ArrayList<>();
    /** 結果: 着順の馬番(1着から) */
    public int[] finishNumbers = new int[0];
    public double[] finishTimes = new double[0];
    public Map<String, Map<String, Long>> payouts;
    public boolean settled;
    /** 「結果だけ自動処理」レースの締切時刻(ms)。通常レースでは 0 */
    public long closeMs;
    /** 開催枠(競馬の日など)から開いたレースならその枠ID。closeMs=受付を締めて始める時刻 */
    public String slotId = "";
    /** 作られた順(同じ競馬場の受付キューの並び)。 */
    public long seq;
    /** 賞金に掛ける倍率(世界イベントの間。受付終了のときに決まる。通常は 1)。 */
    public double prizeMult = 1.0;
    /** 世界イベントの侵略で、このレースに出る侵略馬の頭数(受付終了のときに決まる)。 */
    public int invaders;
    /** 世界イベントの名前(賞金倍率などの理由。なければ空)。 */
    public String eventLabel = "";
    /** 定員を超えたとき、開催者(カスタムレース)が先に選んだ馬のID(優先して出走させる)。 */
    public List<String> picks = new ArrayList<>();

    public RaceInstance() {}

    public Entry entryOf(String horseId) {
        for (Entry e : entries) if (e.horseId.equals(horseId)) return e;
        return null;
    }

    public int playerEntryCount() {
        int c = 0; for (Entry e : entries) if (!e.com) c++;
        return c;
    }

    public Map<String, Object> toMap() {
        List<Object> es = new ArrayList<>();
        for (Entry e : entries) es.add(e.toMap());
        List<Object> en = new ArrayList<>();
        for (Entrant e : entrants) en.add(e.toMap());
        List<Object> fn = new ArrayList<>();
        for (int x : finishNumbers) fn.add(x);
        List<Object> ft = new ArrayList<>();
        for (double x : finishTimes) ft.add(x);
        return Json.map("id", id, "raceId", raceId, "venueId", venueId, "state", state.name(), "stateStart", stateStartMs,
                "open", openMs, "seed", seed, "chaos", chaos, "weather", weather.name(), "ground", ground.name(), "entries", es, "entrants", en,
                "finishNumbers", fn, "finishTimes", ft, "payouts", payouts, "settled", settled, "closeMs", closeMs, "slotId", slotId, "seq", seq, "picks", new ArrayList<Object>(picks), "prizeMult", prizeMult, "invaders", invaders, "eventLabel", eventLabel);
    }

    @SuppressWarnings("unchecked")
    public static RaceInstance fromMap(Map<String, Object> m) {
        RaceInstance r = new RaceInstance();
        r.id = Json.str(m, "id", null); r.raceId = Json.str(m, "raceId", ""); r.venueId = Json.str(m, "venueId", "");
        r.state = Json.en(m, "state", State.class, State.REGISTRATION);
        r.stateStartMs = Json.l(m, "stateStart", 0); r.openMs = Json.l(m, "open", 0); r.seed = Json.l(m, "seed", 0); r.chaos = Json.d(m, "chaos", 0);
        r.weather = Json.en(m, "weather", Enums.Weather.class, Enums.Weather.SUNNY);
        r.ground = Json.en(m, "ground", Enums.Ground.class, Enums.Ground.GOOD);
        for (Object o : Json.list(m, "entries")) r.entries.add(Entry.fromMap((Map<String, Object>) o));
        for (Object o : Json.list(m, "entrants")) r.entrants.add(Entrant.fromMap((Map<String, Object>) o));
        List<Object> fn = Json.list(m, "finishNumbers");
        r.finishNumbers = new int[fn.size()];
        for (int i = 0; i < fn.size(); i++) r.finishNumbers[i] = ((Number) fn.get(i)).intValue();
        List<Object> ft = Json.list(m, "finishTimes");
        r.finishTimes = new double[ft.size()];
        for (int i = 0; i < ft.size(); i++) r.finishTimes[i] = ((Number) ft.get(i)).doubleValue();
        Object p = m.get("payouts");
        if (p instanceof Map) {
            r.payouts = new java.util.LinkedHashMap<>();
            for (Map.Entry<String, Object> e : ((Map<String, Object>) p).entrySet()) {
                Map<String, Long> inner = new java.util.LinkedHashMap<>();
                for (Map.Entry<String, Object> e2 : ((Map<String, Object>) e.getValue()).entrySet()) inner.put(e2.getKey(), ((Number) e2.getValue()).longValue());
                r.payouts.put(e.getKey(), inner);
            }
        }
        r.settled = Json.b(m, "settled", false);
        r.closeMs = Json.l(m, "closeMs", 0);
        r.slotId = Json.str(m, "slotId", "");
        r.seq = Json.l(m, "seq", 0);
        r.prizeMult = Json.d(m, "prizeMult", 1.0); if (r.prizeMult < 1.0) r.prizeMult = 1.0;
        r.invaders = (int) Json.l(m, "invaders", 0); r.eventLabel = Json.str(m, "eventLabel", "");
        for (Object o : Json.list(m, "picks")) r.picks.add(String.valueOf(o));
        return r;
    }

    /** 馬券の対象になる頭数(侵略馬を除く)。 */
    public int betFieldSize() {
        int n = 0;
        for (Entrant e : entrants) if (!e.invader) n++;
        return entrants.isEmpty() ? 0 : n;
    }
}
