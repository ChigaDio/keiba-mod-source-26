package com.keiba.core;

import com.keiba.core.Enums.*;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.*;

/**
 * カスタムレース(プレイヤーが日時・条件を決めて開く、予約制のレース)。
 * 1件ごとに「予約(Booking)」+「レース定義(RaceDef cu_N)」+「受付中のレース(RaceInstance、開催枠と同じ時刻指定)」を作る。
 * 開催するのはカスタム競馬場(東京と同じ大きさ・内側が湖)だけ。地下競馬の内容は使わない。
 * 賞金 = システム賞金(基準額×クラス倍率×割合) + 集まった登録料。1着〜5着に配る。主催者は主催料を払う。
 */
public final class CustomRaces {
    public static final String VENUE_ID = "custom";
    public static final String TEMPLATE = "custom";
    public static final String META = "customraces";
    public static final ZoneId ZONE = ZoneId.of("Asia/Tokyo");
    /** えらべる距離(m) */
    public static final int[] DISTANCES = {1000, 1200, 1400, 1600, 1800, 2000, 2200, 2400, 2500, 3000, 3200, 3600};
    /** クラスの並び(強い順) */
    public static final Grade[] CLASSES = {Grade.G1, Grade.G2, Grade.G3, Grade.OPEN, Grade.LOCAL, Grade.COND, Grade.MINOR_LOCAL, Grade.MAIDEN};
    private static final long KEEP_MS = 30L * 24 * 3600 * 1000;

    public enum Status { OPEN, CANCELLED, DONE }

    /** 予約ごとの記録。 */
    public static final class Booking {
        public String id, hostUuid = "", hostName = "", instId = "", raceId = "", cancelWhy = "";
        public long startMs, closeMs, createdMs, endedMs, hostFee;
        public Status status = Status.OPEN;

        public Map<String, Object> toMap() {
            return Json.map("id", id, "hostUuid", hostUuid, "hostName", hostName, "instId", instId, "raceId", raceId, "cancelWhy", cancelWhy,
                    "startMs", startMs, "closeMs", closeMs, "createdMs", createdMs, "endedMs", endedMs, "hostFee", hostFee, "status", status.name());
        }

        public static Booking fromMap(Map<String, Object> m) {
            Booking b = new Booking();
            b.id = Json.str(m, "id", ""); b.hostUuid = Json.str(m, "hostUuid", ""); b.hostName = Json.str(m, "hostName", "");
            b.instId = Json.str(m, "instId", ""); b.raceId = Json.str(m, "raceId", ""); b.cancelWhy = Json.str(m, "cancelWhy", "");
            b.startMs = Json.l(m, "startMs", 0); b.closeMs = Json.l(m, "closeMs", 0); b.createdMs = Json.l(m, "createdMs", 0);
            b.endedMs = Json.l(m, "endedMs", 0); b.hostFee = Json.l(m, "hostFee", 0);
            b.status = Json.en(m, "status", Status.class, Status.OPEN);
            return b;
        }
    }

    /** 作るレースの指定(画面から)。 */
    public static final class Spec {
        public String name = "";
        public Surface surface = Surface.TURF;
        public int distance = 1600;
        public Grade grade = Grade.OPEN;
        public AgeRule ageRule = AgeRule.THREE_UP;
        public RaceDef.SexRule sexRule = RaceDef.SexRule.ALL;
        public int minWins = 0, maxWins = -1;
        public long minEarnings = 0, maxEarnings = 0;
        public boolean cpuOk = true;
        public int field = 12;
        public long entryFee = 0;
        public long startMs;
    }

    private final GameData data;
    private List<Booking> list;
    private long seq;

    public CustomRaces(GameData data) { this.data = data; }

    // ------------------------------------------------------------------ 保存

    @SuppressWarnings("unchecked")
    private synchronized void load() {
        if (list != null) return;
        list = new ArrayList<>();
        Map<String, Object> m = data.store.getMap(Store.NS_META, META);
        if (m == null) return;
        seq = Json.l(m, "seq", 0);
        for (Object o : Json.list(m, "items")) list.add(Booking.fromMap((Map<String, Object>) o));
    }

    private synchronized void save() {
        List<Object> items = new ArrayList<>();
        for (Booking b : list) items.add(b.toMap());
        data.store.putMap(Store.NS_META, META, Json.map("seq", seq, "items", items));
    }

    public synchronized List<Booking> all() { load(); return new ArrayList<>(list); }

    public synchronized Booking get(String id) {
        load();
        for (Booking b : list) if (b.id.equals(id)) return b;
        return null;
    }

    /** 開催前の予約(受付中)。開催が近い順。 */
    public synchronized List<Booking> open() {
        load();
        List<Booking> l = new ArrayList<>();
        for (Booking b : list) if (b.status == Status.OPEN) l.add(b);
        l.sort(Comparator.comparingLong((Booking b) -> b.startMs));
        return l;
    }

    public synchronized Booking byRace(String raceId) {
        load();
        for (Booking b : list) if (b.raceId.equals(raceId)) return b;
        return null;
    }

    // ------------------------------------------------------------------ 競馬場

    public static boolean isVenue(Venue v) { return v != null && (VENUE_ID.equals(v.id) || v.type == RaceDef.VenueType.CUSTOM); }

    /** カスタム競馬場のデータ(ローテーションなし)がなければ作る。作ったら true。 */
    public static boolean ensureVenue(GameData d) {
        if (d.venues.containsKey(VENUE_ID)) return false;
        VenueTemplates.Template t = VenueTemplates.get(TEMPLATE);
        if (t == null) return false;
        Venue v = VenueTemplates.createVenue(t, VENUE_ID, "カスタム競馬場");
        d.saveVenue(v);
        return true;
    }

    // ------------------------------------------------------------------ 賞金のレベルデザイン

    public static double classMult(Grade g) { return TradeSettings.get("cr.mult." + g.name()); }

    /** システムが出す賞金(クラス別)。 */
    public static long systemPrize(Grade g) {
        double v = TradeSettings.get("cr.prizeBase") * classMult(g) * TradeSettings.get("cr.systemPct") / 100.0;
        return Math.max(0, Math.round(v / Money.PRICE_UNIT) * Money.PRICE_UNIT);
    }

    /** クラス別の主催料の割合(システム賞金に対する%)。高いクラスほど高く、既定ではどのクラスも「1着の賞金」以上にしてある。 */
    public static double hostPct(Grade g) {
        return TradeSettings.get("cr.hostPct." + g.name()) * TradeSettings.get("cr.hostFeePct") / 100.0;
    }

    /** 主催料(予約するとき、クラスに応じて開催者が払う)。 */
    public static long hostFee(Grade g) {
        return Math.max(0, Math.round(systemPrize(g) * hostPct(g) / 100.0 / Money.PRICE_UNIT) * Money.PRICE_UNIT);
    }

    /** 1〜5着の賞金の配分(合計が1になるよう整える)。1着がいちばん多く、順位が下がるほど減る。 */
    public static double[] shares() {
        double[] s = new double[5];
        double sum = 0;
        for (int i = 0; i < 5; i++) { s[i] = Math.max(0, TradeSettings.get("cr.share" + (i + 1))); sum += s[i]; }
        if (sum <= 0) return new double[] { 0.60, 0.20, 0.10, 0.06, 0.04 };
        for (int i = 0; i < 5; i++) s[i] /= sum;
        return s;
    }

    /** 登録料のうち賞金に足される額(集まった合計から)。 */
    public static long feeShare(long collected) { return Math.max(0, Math.round(collected * TradeSettings.get("cr.entrySharePct") / 100.0)); }

    /** いまの総賞金(システム賞金 + いま集まっている登録料)。 */
    public static long prizeNow(RaceDef def, RaceInstance inst) {
        long collected = 0;
        if (inst != null) for (RaceInstance.Entry e : inst.entries) if (!e.com && e.feePaid) collected += def.entryFee;
        return systemPrize(def.grade) + feeShare(collected);
    }

    /** 受付を締めたあと、賞金を確定する(集まった登録料を足す)。 */
    public void finalizePrize(RaceInstance inst, RaceDef def) {
        def.prize = prizeNow(def, inst);
        data.saveRace(def);
    }

    // ------------------------------------------------------------------ 予約を作る

    public static String fmtDate(long ms) {
        ZonedDateTime z = Instant.ofEpochMilli(ms).atZone(ZONE);
        return String.format("%d/%d(%s) %02d:%02d", z.getMonthValue(), z.getDayOfMonth(), z.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.JAPANESE), z.getHour(), z.getMinute());
    }

    public static String cleanName(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (char c : s.trim().toCharArray()) if (c >= 0x20 && c != '<' && c != '>' && c != '"' && c != '\\' && c != 0x7f) b.append(c);
        return b.toString().trim();
    }

    /** 指定のおかしい点(なければ null)。 */
    public static String validate(Spec s, long now) { return validate(s, now, 0); }

    /** preMs = 出走登録などの準備にかかる時間(開催のこれだけ前から、同じ営業の中で動き始める必要がある)。 */
    public static String validate(Spec s, long now, long preMs) {
        if (TradeSettings.i("cr.enabled") != 1) return "いま、カスタムレースの新しい予約は受け付けていません";
        String n = cleanName(s.name);
        if (n.isEmpty()) return "レース名を入れてください";
        if (n.length() > 20) return "レース名は20文字までです";
        boolean okD = false;
        for (int d : DISTANCES) if (d == s.distance) okD = true;
        if (!okD) return "その距離は選べません";
        if (s.field < TradeSettings.i("cr.fieldMin") || s.field > TradeSettings.i("cr.fieldMax")) return "出走頭数は" + TradeSettings.i("cr.fieldMin") + "〜" + TradeSettings.i("cr.fieldMax") + "頭にしてください";
        if (s.entryFee < 0 || s.entryFee > TradeSettings.l("cr.entryFeeMax")) return "出走登録料は0〜" + Money.fmt(TradeSettings.l("cr.entryFeeMax")) + "にしてください";
        if (s.minWins < 0 || (s.maxWins >= 0 && s.maxWins < s.minWins)) return "勝利数の範囲がおかしいです";
        if (s.minEarnings < 0 || s.maxEarnings < 0 || (s.maxEarnings > 0 && s.maxEarnings < s.minEarnings)) return "生涯獲得賞金の範囲がおかしいです";
        long lead = TradeSettings.l("cr.minLeadMin") * 60_000L;
        if (s.startMs < now + lead) return "開催は、いまから" + TradeSettings.l("cr.minLeadMin") + "分以上あとの時刻にしてください(出走登録の受付時間のため)";
        if (!Ops.startOk(s.startMs, preMs)) return "開催は、" + Ops.startRuleText() + "にしてください(別の日でもかまいません)。出走登録の受付も営業の中でおこないます";
        if (s.startMs > now + TradeSettings.l("cr.maxLeadDays") * 86_400_000L) return TradeSettings.l("cr.maxLeadDays") + "日より先の日時は予約できません";
        return null;
    }

    /** 発走前の準備(preRaceMs)のほかに、出走登録を受け付ける最低限の時間。 */
    static final long REG_OPEN_MS = 5 * 60_000L;

    private static RaceDef toDef(String id, Spec s, String venueId) {
        RaceDef d = new RaceDef();
        d.id = id; d.customId = id; d.name = cleanName(s.name);
        d.grade = s.grade; d.venueType = RaceDef.VenueType.CUSTOM; d.venueId = venueId;
        d.surface = s.surface; d.distance = s.distance;
        d.ageRule = s.ageRule; d.sexRule = s.sexRule;
        d.minWins = s.minWins; d.maxWins = s.maxWins; d.minEarnings = s.minEarnings; d.maxEarnings = s.maxEarnings;
        d.cpuOk = s.cpuOk;
        d.minField = s.field; d.maxField = s.field;   // 頭数は、決めた数に固定(足りないぶんはダミー馬)
        d.entryFee = s.entryFee;
        d.prize = systemPrize(s.grade);
        d.prizeShare = shares();
        d.setsSenior = false;
        d.winSkillPoints = 20;
        d.description = "カスタムレース";
        return d;
    }

    /** 開催時間の重なり(カスタム競馬場は同時に1レースだけ)。重なっていれば、そのレース名。 */
    private String venueClash(Scheduler sch, RaceDef def, long startMs) {
        long gap = Math.max(0, TradeSettings.l("cr.gapMin")) * 60_000L;
        long a0 = startMs - sch.preRaceMs() - gap, a1 = startMs + sch.estRaceMs(def) + sch.timing.result + sch.timing.back + gap;
        for (Booking b : open()) {
            RaceDef d = data.races.get(b.raceId);
            if (d == null) continue;
            long b0 = b.startMs - sch.preRaceMs() - gap, b1 = b.startMs + sch.estRaceMs(d) + sch.timing.result + sch.timing.back + gap;
            if (a0 < b1 && b0 < a1) return d.name + "(" + fmtDate(b.startMs) + ")";
        }
        return null;
    }

    /** 予約を作る。戻り値は {エラーか空文字, 予約ID}。 */
    public synchronized String[] create(Scheduler sch, String hostUuid, String hostName, Spec s, long now) {
        load();
        String err = validate(s, now, sch.preRaceMs() + REG_OPEN_MS);
        if (err != null) return new String[]{err, ""};
        ensureVenue(data);
        Venue v = data.venues.get(VENUE_ID);
        if (v == null || !v.enabled) return new String[]{"カスタム競馬場が使えません", ""};
        if (TradeSettings.i("cr.requireBuilt") == 1 && v.origin == null) return new String[]{"カスタム競馬場が、まだワールドに建てられていません(管理者が建設してから予約できます)", ""};
        int mine = 0;
        for (Booking b : list) if (b.status == Status.OPEN && b.hostUuid.equals(hostUuid)) mine++;
        if (mine >= TradeSettings.i("cr.maxActivePerHost")) return new String[]{"同時に予約できるレースは" + TradeSettings.i("cr.maxActivePerHost") + "つまでです(終わるか、取り消してから)", ""};
        String id = "cu_" + (++seq);
        RaceDef def = toDef(id, s, VENUE_ID);
        String bad = def.validate();
        if (bad != null) { seq--; return new String[]{bad, ""}; }
        String clash = venueClash(sch, def, s.startMs);
        if (clash != null) { seq--; return new String[]{"その時間は、カスタム競馬場で「" + clash + "」が開かれます。前後に時間をあけてください", ""}; }
        long fee = hostFee(s.grade);
        if (fee > 0 && !sch.economy.withdraw(hostUuid, fee)) { seq--; return new String[]{"主催料(" + Money.fmt(fee) + ")が足りません", ""}; }
        data.saveRace(def);
        RaceInstance inst = sch.createSlotInstance(def, v, "custom:" + id, s.startMs, now);
        Booking b = new Booking();
        b.id = id; b.hostUuid = hostUuid; b.hostName = hostName; b.instId = inst.id; b.raceId = def.id;
        b.startMs = s.startMs; b.closeMs = inst.closeMs; b.createdMs = now; b.hostFee = fee;
        list.add(b);
        save();
        if (TradeSettings.i("cr.news") == 1) data.news.add("event", scheduledNews(b, def, v), "race:" + inst.id, now);
        data.kpi.log("custom_create", hostUuid, hostName, id, fee, def.name, "game", now);
        return new String[]{"", id};
    }

    // ------------------------------------------------------------------ ニュース

    private static Map<String, String> vars(Booking b, RaceDef def, Venue v) {
        Map<String, String> m = new HashMap<>();
        m.put("host", b.hostName.isEmpty() ? "だれか" : b.hostName);
        m.put("race", def.name);
        m.put("date", fmtDate(b.startMs));
        m.put("venue", v == null ? "カスタム競馬場" : v.name);
        m.put("class", def.grade.label);
        m.put("dist", def.surface.label + def.distance + "m");
        m.put("fee", def.entryFee > 0 ? Money.fmt(def.entryFee) : "無料");
        m.put("n", String.valueOf(def.maxField));
        return m;
    }

    public String scheduledNews(Booking b, RaceDef def, Venue v) {
        return CustomRaceWords.pick(CustomRaceWords.SCHEDULED, hash(b.id + "s" + b.createdMs), vars(b, def, v));
    }

    public String cancelledNews(Booking b, RaceDef def, Venue v) {
        return CustomRaceWords.pick(CustomRaceWords.CANCELLED, hash(b.id + "c" + b.endedMs), vars(b, def, v));
    }

    private static long hash(String s) { long h = 1125899906842597L; for (char c : s.toCharArray()) h = 31 * h + c; return h; }

    // ------------------------------------------------------------------ 取り消し・中止

    private long refund(Scheduler sch, Booking b) {
        long back = Math.round(b.hostFee * TradeSettings.get("cr.cancelRefundPct") / 100.0);
        if (back > 0) sch.economy.deposit(b.hostUuid, back);
        return back;
    }

    /** 主催者が、受付中のレースを取り消す。成功は null。 */
    public synchronized String cancelByHost(Scheduler sch, String bookingId, String hostUuid, long now) {
        Booking b = get(bookingId);
        if (b == null) return "そのレースの予約がありません";
        if (!b.hostUuid.equals(hostUuid)) return "あなたが開くレースではありません";
        return cancelInternal(sch, b, "主催者が取り消しました", now);
    }

    /** 管理者が取り消す(主催料は戻さない扱いにはせず、同じ割合で返す)。 */
    public synchronized String cancelByAdmin(Scheduler sch, String bookingId, long now) {
        Booking b = get(bookingId);
        if (b == null) return "そのレースの予約がありません";
        return cancelInternal(sch, b, "管理者が取り消しました", now);
    }

    private String cancelInternal(Scheduler sch, Booking b, String why, long now) {
        if (b.status != Status.OPEN) return "このレースは、もう終わっています";
        String r = sch.cancelInstance(b.instId, why);   // 登録料の返金は Scheduler 側。ここでは onAbort が呼ばれて予約も閉じる
        if (r != null) return r;
        return null;
    }

    /** Scheduler.abort から。予約を閉じて、主催料の一部を返し、ニュースを出す。戻り値は {主催者UUID, 知らせる文}。 */
    public synchronized String[] onAbort(Economy economy, Scheduler sch, RaceInstance inst, RaceDef def, String why, long now) {
        load();
        Booking b = byRace(def.id);
        if (b == null || b.status != Status.OPEN) return null;
        b.status = Status.CANCELLED; b.endedMs = now; b.cancelWhy = why;
        long back = refund(sch, b);
        save();
        Venue v = data.venues.get(VENUE_ID);
        if (TradeSettings.i("cr.news") == 1) data.news.add("event", cancelledNews(b, def, v), "", now);
        return new String[]{b.hostUuid, "「" + def.name + "」は中止になりました(" + why + ")。主催料" + (back > 0 ? "のうち" + Money.fmt(back) + "を返しました" : "は戻りません")};
    }

    /** 毎tick: 終わったレースの予約を閉じ、古いものを片づける。 */
    public synchronized void sync(Collection<RaceInstance> live, long now) {
        load();
        boolean ch = false;
        Set<String> alive = new HashSet<>();
        for (RaceInstance i : live) if (i.state != RaceInstance.State.DONE) alive.add(i.id);
        for (Iterator<Booking> it = list.iterator(); it.hasNext(); ) {
            Booking b = it.next();
            if (b.status == Status.OPEN && !alive.contains(b.instId)) { b.status = Status.DONE; b.endedMs = now; ch = true; }
            else if (b.status != Status.OPEN && b.endedMs > 0 && now - b.endedMs > KEEP_MS) {
                data.deleteRace(b.raceId);
                it.remove(); ch = true;
            }
        }
        if (ch) save();
    }

    // ------------------------------------------------------------------ 開催者の手動選抜(定員超過のとき)

    /** 開催者が、定員を超えたときに出す馬を先に決める。ids は登録済みの馬のID(定員まで)。成功は null。 */
    public synchronized String setPicks(Scheduler sch, String bookingId, String hostUuid, List<String> ids) {
        Booking b = get(bookingId);
        if (b == null) return "そのレースの予約がありません";
        if (!b.hostUuid.equals(hostUuid)) return "あなたが開くレースではありません";
        RaceInstance inst = sch.instance(b.instId);
        RaceDef def = data.races.get(b.raceId);
        if (inst == null || def == null || inst.state != RaceInstance.State.REGISTRATION) return "出走登録の受付が終わったので、選べません";
        if (ids.size() > def.maxField) return "選べるのは" + def.maxField + "頭までです";
        List<String> ok = new ArrayList<>();
        for (String id : ids) {
            RaceInstance.Entry e = inst.entryOf(id);
            if (e == null || e.com) return "登録されていない馬は選べません";
            if (!ok.contains(id)) ok.add(id);
        }
        inst.picks = ok;
        sch.saveInstance(inst);
        return null;
    }

    // ------------------------------------------------------------------ 画面向けの情報

    public static String sexLabel(RaceDef.SexRule r) {
        switch (r) { case FILLY_ONLY: return "牝馬のみ"; case COLT_ONLY: return "牡馬・セン馬のみ"; default: return "性別不問"; }
    }

    /** 出走条件を、人が読める文にする。 */
    public static List<String> conditionLines(RaceDef d) {
        List<String> l = new ArrayList<>();
        l.add("年齢: " + d.ageRule.label);
        l.add("性別: " + sexLabel(d.sexRule));
        if (d.minWins > 0 || d.maxWins >= 0) l.add("勝利数: " + (d.minWins > 0 ? d.minWins + "勝以上" : "") + (d.minWins > 0 && d.maxWins >= 0 ? "・" : "") + (d.maxWins >= 0 ? d.maxWins + "勝以下" : ""));
        if (d.minEarnings > 0 || d.maxEarnings > 0)
            l.add("生涯獲得賞金: " + (d.minEarnings > 0 ? Money.fmt(d.minEarnings) + "以上" : "") + (d.minEarnings > 0 && d.maxEarnings > 0 ? "・" : "") + (d.maxEarnings > 0 ? Money.fmt(d.maxEarnings) + "以下" : ""));
        l.add(d.cpuOk ? "CPUの馬: 出走可" : "CPUの馬: 出走不可");
        l.add("1人1頭まで");
        return l;
    }

    /** 予約1件の表示用の情報。viewerUuid は見ている人(自分の登録や主催かどうかを入れる)。 */
    public Map<String, Object> view(Scheduler sch, Booking b, String viewerUuid, long now) {
        RaceDef d = data.races.get(b.raceId);
        RaceInstance inst = sch.instance(b.instId);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", b.id); m.put("instId", b.instId); m.put("status", b.status.name());
        m.put("host", b.hostName); m.put("mine", b.hostUuid.equals(viewerUuid));
        m.put("startMs", b.startMs); m.put("closeMs", b.closeMs); m.put("startText", fmtDate(b.startMs)); m.put("closeText", fmtDate(b.closeMs));
        m.put("registrationOpen", b.status == Status.OPEN && inst != null && inst.state == RaceInstance.State.REGISTRATION && now < b.closeMs);
        if (d != null) {
            m.put("name", d.name); m.put("grade", d.grade.name()); m.put("gradeLabel", d.grade.label);
            m.put("surface", d.surface.name()); m.put("surfaceLabel", d.surface.label); m.put("distance", d.distance);
            m.put("field", d.maxField); m.put("entryFee", d.entryFee);
            m.put("prize", inst != null && inst.state == RaceInstance.State.REGISTRATION ? prizeNow(d, inst) : d.prize);
            m.put("prizeShare", d.prizeShare);
            m.put("conditions", conditionLines(d));
            m.put("cpuOk", d.cpuOk);
        }
        int users = 0; String myHorse = "";
        if (inst != null) for (RaceInstance.Entry e : inst.entries) if (!e.com) { users++; if (e.ownerUuid.equals(viewerUuid)) myHorse = e.horseId; }
        m.put("entrants", users); m.put("myHorseId", myHorse);
        m.put("over", d != null && users > d.maxField);
        return m;
    }

    /** 受付中の予約の一覧(表示用)。 */
    public List<Object> upcoming(Scheduler sch, String viewerUuid, long now) {
        List<Object> l = new ArrayList<>();
        for (Booking b : open()) l.add(view(sch, b, viewerUuid, now));
        return l;
    }

    /** 開催者向け: 登録されている馬の一覧(選抜用)。 */
    public List<Object> entrantsView(Scheduler sch, Booking b) {
        List<Object> l = new ArrayList<>();
        RaceInstance inst = sch.instance(b.instId);
        if (inst == null) return l;
        for (RaceInstance.Entry e : inst.entries) {
            if (e.com) continue;
            Horse h = data.horse(e.horseId);
            l.add(Json.map("horseId", e.horseId, "horseName", h == null ? e.horseId : h.name, "owner", e.ownerName, "cpu", CpuOwner.isCpu(e.ownerUuid), "picked", inst.picks.contains(e.horseId)));
        }
        return l;
    }

    /** 作成画面の選択肢と、クラスごとの賞金・主催料のめやす。 */
    public static Map<String, Object> options() {
        List<Object> classes = new ArrayList<>();
        double[] sh = shares();
        List<Object> shareL = new ArrayList<>();
        for (double x : sh) shareL.add(x);
        for (Grade g : CLASSES) {
            List<Object> places = new ArrayList<>();   // 登録料が集まる前の、システム賞金だけでの1〜5着の賞金
            for (double x : sh) places.add(Math.round(systemPrize(g) * x));
            classes.add(Json.map("id", g.name(), "label", g.label, "systemPrize", systemPrize(g), "hostFee", hostFee(g), "hostPct", Math.round(hostPct(g) * 10) / 10.0, "places", places));
        }
        List<Object> dist = new ArrayList<>();
        for (int d : DISTANCES) dist.add(d);
        List<Object> ages = new ArrayList<>();
        for (AgeRule a : AgeRule.values()) ages.add(Json.map("id", a.name(), "label", a.label));
        List<Object> sexes = new ArrayList<>();
        for (RaceDef.SexRule r : RaceDef.SexRule.values()) sexes.add(Json.map("id", r.name(), "label", sexLabel(r)));
        return Json.map("enabled", TradeSettings.i("cr.enabled") == 1, "classes", classes, "shares", shareL, "distances", dist, "ages", ages, "sexes", sexes,
                "surfaces", Arrays.asList(Json.map("id", "TURF", "label", "芝"), Json.map("id", "DIRT", "label", "ダート")),
                "fieldMin", TradeSettings.i("cr.fieldMin"), "fieldMax", TradeSettings.i("cr.fieldMax"),
                "entryFeeMax", TradeSettings.l("cr.entryFeeMax"), "minLeadMin", TradeSettings.l("cr.minLeadMin"), "maxLeadDays", TradeSettings.l("cr.maxLeadDays"),
                "maxActive", TradeSettings.i("cr.maxActivePerHost"), "feeSharePct", TradeSettings.l("cr.entrySharePct"), "cancelRefundPct", TradeSettings.l("cr.cancelRefundPct"),
                "opsActive", Ops.active(), "opsRule", Ops.startRuleText(), "opsZoneMin", TradeSettings.l("ops.zoneOffsetMin"),
                "opsOpenMin", TradeSettings.l("ops.openHour") * 60, "opsWinMin", Ops.windowMs() / 60_000L, "opsHoldMin", TradeSettings.i("ops.freeze") == 1 ? TradeSettings.l("ops.lastCallMin") : 0L);
    }

    /** 画面の入力(Map)から Spec を作る。おかしな値は validate で弾く。 */
    public static Spec specFrom(Map<String, Object> m) {
        Spec s = new Spec();
        s.name = Json.str(m, "name", "");
        s.surface = Json.en(m, "surface", Surface.class, Surface.TURF);
        s.distance = Json.i(m, "distance", 1600);
        s.grade = Json.en(m, "grade", Grade.class, Grade.OPEN);
        s.ageRule = Json.en(m, "ageRule", AgeRule.class, AgeRule.THREE_UP);
        s.sexRule = Json.en(m, "sexRule", RaceDef.SexRule.class, RaceDef.SexRule.ALL);
        s.minWins = Json.i(m, "minWins", 0); s.maxWins = Json.i(m, "maxWins", -1);
        s.minEarnings = Json.l(m, "minEarnings", 0); s.maxEarnings = Json.l(m, "maxEarnings", 0);
        s.cpuOk = Json.b(m, "cpuOk", true);
        s.field = Json.i(m, "field", 12);
        s.entryFee = Json.l(m, "entryFee", 0);
        s.startMs = Json.l(m, "startMs", 0);
        return s;
    }
}
