package com.keiba.core;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * 世界イベント(全員に見える、期間限定のイベント)。同時に開けるのは1つだけ。長さは 1時間〜1時間半(設定で変えられる)でランダム。
 * <ul>
 *   <li><b>地下の悪魔の侵略</b>: 地下のダミー馬が、地上の(自動レース以外の)レースに1〜3頭まで出走する。賞金に大きな倍率がかかる。
 *       侵略馬は馬券の対象外(複勝・ワイドなどの的中判定にも入らない)。出走登録が定員を超えるときは、CPU馬主の馬より先に出走する。</li>
 *   <li><b>賞金大感謝祭</b>: 地上のレースの賞金が上がる。</li>
 *   <li><b>種付け強化週間</b>: 配合の受胎率と配合の運(=仔の能力の伸び)が上がる。</li>
 *   <li><b>餌・アイテム大特価</b>: 餌屋・闇市の値段が下がる。</li>
 * </ul>
 * 管理者(管理画面・管理タブレット)は予約・即時開催・中止ができる。闇開催人(地下競馬のイベント)にお金を払えば、
 * プレイヤーも「侵略」を即時に開催できる(開催中は不可・1人につき現実の1日に1回)。数値はすべて {@link TradeSettings}(「世界イベント」)。
 */
public final class WorldEvents {
    public enum Kind {
        INVASION("地下の悪魔の侵略", "👹", "world.w.invasion", "#B3172B", "地下のダミー馬が、地上のレースに侵略してくる"),
        PRIZE_FEST("賞金大感謝祭", "💰", "world.w.prize", "#C9971C", "地上のレースの賞金が大幅アップ"),
        BREEDING_BOOM("種付け強化週間", "🧬", "world.w.breed", "#7B4FD0", "配合の受胎率と、仔の能力の伸びがアップ"),
        FEED_SALE("餌・アイテム大特価", "🏷️", "world.w.feed", "#1F8F5F", "餌屋・闇市の値段が割引");
        public final String label, icon, weightKey, color, summary;
        Kind(String l, String i, String w, String c, String s) { label = l; icon = i; weightKey = w; color = c; summary = s; }
        public static Kind parse(String s, Kind def) { try { return valueOf(s); } catch (Exception e) { return def; } }
    }

    public static final String META = "worldEvents";
    private static final ZoneId TOKYO = ZoneId.of("Asia/Tokyo");

    private final GameData data;
    public WorldEvents(GameData data) { this.data = data; }

    // ---- 状態
    private long seq, resSeq, lastAutoMs;
    private Map<String, Object> cur;                                  // いま開催中
    private final List<Map<String, Object>> reserved = new ArrayList<>();   // 予約
    private final List<Map<String, Object>> hist = new ArrayList<>();
    private final Map<String, Object> hosts = new LinkedHashMap<>();  // プレイヤーごとの「闇開催」の日付と回数
    private boolean loaded;

    @SuppressWarnings("unchecked")
    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        Map<String, Object> m = data.store.getMap(Store.NS_META, META);
        if (m == null) return;
        seq = Json.l(m, "seq", 0); resSeq = Json.l(m, "resSeq", 0); lastAutoMs = Json.l(m, "lastAuto", 0);
        if (m.get("cur") instanceof Map && !((Map<String, Object>) m.get("cur")).isEmpty()) cur = new LinkedHashMap<>((Map<String, Object>) m.get("cur"));
        for (Object o : Json.list(m, "reserved")) if (o instanceof Map) reserved.add(new LinkedHashMap<>((Map<String, Object>) o));
        for (Object o : Json.list(m, "hist")) if (o instanceof Map) hist.add(new LinkedHashMap<>((Map<String, Object>) o));
        if (m.get("hosts") instanceof Map) hosts.putAll((Map<String, Object>) m.get("hosts"));
    }

    private void save() {
        data.store.putMap(Store.NS_META, META, Json.map("seq", seq, "resSeq", resSeq, "lastAuto", lastAutoMs, "cur", cur == null ? Json.map() : cur,
                "reserved", new ArrayList<Object>(reserved), "hist", new ArrayList<Object>(hist), "hosts", hosts));
    }

    public static boolean enabled() { return TradeSettings.i("world.enabled") != 0; }

    /** 開催の通し番号(ゲーム内の演出が、新しく始まったかどうかを見分けるのに使う)。開催中でなければ 0。 */
    public synchronized long currentSeq(long now) { load(); return activeNow(now) ? seq : 0; }

    private boolean activeNow(long now) { return cur != null && now < Json.l(cur, "end", 0); }

    /** いま開催中のイベントの種類(なければ null)。 */
    public synchronized Kind activeKind(long now) {
        load();
        return activeNow(now) ? Json.en(cur, "kind", Kind.class, Kind.INVASION) : null;
    }

    // ---------------------------------------------------------------- 開催・終了・予約

    /** 長さ(分): 設定の最短〜最長の間でランダム。 */
    public static int randomDurMin(Random rng) {
        int lo = TradeSettings.i("world.durMin.min"), hi = Math.max(lo, TradeSettings.i("world.durMin.max"));
        return lo + (hi > lo ? rng.nextInt(hi - lo + 1) : 0);
    }

    public static final class Res {
        public final boolean ok; public final String message;
        Res(boolean ok, String m) { this.ok = ok; this.message = m == null ? "" : m; }
        static Res ok(String m) { return new Res(true, m); }
        static Res fail(String m) { return new Res(false, m); }
    }

    /** 結果の入れ物を作る(API用)。 */
    public static Res res(boolean ok, String m) { return new Res(ok, m); }

    private void newsPlain(String text, long now) {
        boolean wasUg = Underground.ctx();
        Underground.ctx(false);
        try { data.news.add("event", text, "", now); }
        finally { Underground.ctx(wasUg); }
    }

    /**
     * いますぐ開催する。durMin<=0 なら、設定の範囲でランダム。開催中は開けない。
     * @param mode "admin" / "player" / "auto" / "reserved"
     */
    public synchronized Res start(Kind k, String byUuid, String byName, String mode, int durMin, long now) {
        load();
        if (activeNow(now)) return Res.fail("いま「" + Json.str(cur, "label", "") + "」を開催中です。終わってからにしてください");
        if (cur != null) finish(now);
        Random rng = new Random(now * 131 + seq * 7 + k.ordinal());
        int dur = durMin > 0 ? durMin : randomDurMin(rng);
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("seq", ++seq); e.put("kind", k.name()); e.put("label", k.label); e.put("icon", k.icon);
        e.put("start", now); e.put("end", Ops.after(now, dur * 60_000L)); e.put("durMin", dur);   // 営業時間を使っているときは、閉店のあいだは進まない
        e.put("by", byUuid == null ? "" : byUuid); e.put("byName", byName == null ? "" : byName); e.put("mode", mode == null ? "admin" : mode);
        e.put("invaded", 0L);
        cur = e;
        newsPlain(WorldNews.start(k, seq * 977 + now / 60_000L), now);
        try { data.kpi.log("world_event", byUuid == null ? "" : byUuid, byName == null ? "" : byName, null, 0, k.name() + " " + dur + "分 " + mode, "sys", now); } catch (RuntimeException ignored) { }
        save();
        return Res.ok(k.icon + " " + k.label + "を開催しました(" + dur + "分間)");
    }

    private void finish(long now) {
        Map<String, Object> e = cur;
        cur = null;
        if (e == null) return;
        Kind k = Json.en(e, "kind", Kind.class, Kind.INVASION);
        long end = Math.min(now, Json.l(e, "end", now));
        hist.add(0, Json.map("seq", Json.l(e, "seq", 0), "kind", k.name(), "label", k.label, "icon", k.icon, "start", Json.l(e, "start", 0), "end", end,
                "mode", Json.str(e, "mode", ""), "byName", Json.str(e, "byName", ""), "invaded", Json.l(e, "invaded", 0)));
        while (hist.size() > 30) hist.remove(hist.size() - 1);
        newsPlain(WorldNews.end(k, Json.l(e, "seq", 0) * 31 + now / 60_000L), now);
        save();
    }

    /** 開催中のイベントを、いますぐ終わらせる。 */
    public synchronized boolean stop(long now) {
        load();
        if (cur == null) return false;
        finish(now);
        return true;
    }

    /** 予約する(atMs=開始時刻、durMin<=0 ならランダム)。 */
    public synchronized Res reserve(Kind k, long atMs, int durMin, String byName, long now) {
        load();
        if (atMs <= now) return Res.fail("開始時刻は、いまより後にしてください");
        if (reserved.size() >= 50) return Res.fail("予約は50件までです");
        Map<String, Object> r = Json.map("id", "r" + (++resSeq), "kind", k.name(), "label", k.label, "icon", k.icon, "at", atMs, "durMin", Math.max(0, durMin), "byName", byName == null ? "" : byName, "warned", false);
        reserved.add(r);
        reserved.sort(Comparator.comparingLong(x -> Json.l(x, "at", 0)));
        save();
        return Res.ok(k.icon + " " + k.label + "を予約しました");
    }

    public synchronized boolean cancel(String id) {
        load();
        boolean ok = reserved.removeIf(r -> Json.str(r, "id", "").equals(id));
        if (ok) save();
        return ok;
    }

    private static String whenText(long atMs, long now) {
        long min = Math.max(1, (atMs - now + 59_999) / 60_000);
        return min >= 60 ? "約" + (min / 60) + "時間" + (min % 60 == 0 ? "" : (min % 60) + "分") + "後" : "約" + min + "分後";
    }

    /** 毎秒呼ぶ。終わらせる・予約を始める・(設定されていれば)自動で開く。 */
    public synchronized void tick(long now) {
        load();
        if (cur != null && now >= Json.l(cur, "end", 0)) finish(now);
        if (!enabled()) return;
        // 予約の予告(開始の約10分前に、1回だけニュース)
        boolean dirty = false;
        for (Map<String, Object> r : reserved) {
            long at = Json.l(r, "at", 0);
            if (!Json.b(r, "warned", false) && at - now <= 10 * 60_000L && at > now) {
                r.put("warned", true); dirty = true;
                Kind k = Json.en(r, "kind", Kind.class, Kind.INVASION);
                newsPlain(WorldNews.warn(k, whenText(at, now), at / 1000), now);
            }
        }
        if (cur == null && !reserved.isEmpty() && now >= Json.l(reserved.get(0), "at", 0)) {
            Map<String, Object> r = reserved.remove(0);
            Res res = start(Kind.parse(Json.str(r, "kind", ""), Kind.INVASION), "", Json.str(r, "byName", ""), "reserved", (int) Json.l(r, "durMin", 0), now);
            if (!res.ok) reserved.add(0, r);
            save();
            return;
        }
        if (dirty) save();
        // 自動で開く(1日あたりの回数の目安)
        if (cur != null) return;
        if (lastAutoMs == 0 || now < lastAutoMs) { lastAutoMs = now; save(); return; }
        long dt = Math.min(now - lastAutoMs, 60_000L);
        lastAutoMs = now;
        double perDay = TradeSettings.get("world.auto.perDay");
        if (perDay <= 0) return;
        if (!reserved.isEmpty() && Json.l(reserved.get(0), "at", 0) - now < 2 * 3_600_000L) return;   // 予約が近いときは自動で開かない
        double lam = perDay * dt / (double) (Ops.active() ? Ops.windowMs() : 86_400_000L);   // 営業時間を使っているときは「営業1回あたり」
        Random rng = new Random(now * 17 + seq);
        if (rng.nextDouble() >= 1 - Math.exp(-lam)) return;
        Kind k = pick(rng);
        if (k != null) start(k, "", "", "auto", 0, now);
    }

    private Kind pick(Random rng) {
        double sum = 0;
        for (Kind k : Kind.values()) sum += Math.max(0, TradeSettings.get(k.weightKey));
        if (sum <= 0) return null;
        double r = rng.nextDouble() * sum;
        for (Kind k : Kind.values()) { r -= Math.max(0, TradeSettings.get(k.weightKey)); if (r < 0) return k; }
        return Kind.PRIZE_FEST;
    }

    // ---------------------------------------------------------------- 闇開催人(プレイヤーが払って侵略を開く)

    public static long hostFee(String uuid) {
        double v = Viewers.isViewer(uuid) ? TradeSettings.get("ug.event.viewerPct") / 100.0 : 1.0;
        return Math.round(TradeSettings.get("world.host.fee") * v);
    }

    private static String dayKey(long now) { return Ops.active() ? Ops.dayKey(now) : LocalDate.ofInstant(Instant.ofEpochMilli(now), TOKYO).toString(); }

    /** この人が、きょう(現実の日付・日本時間)に闇開催を頼んだ回数。 */
    @SuppressWarnings("unchecked")
    private int hostedToday(String uuid, long now) {
        Object o = hosts.get(uuid);
        if (!(o instanceof Map)) return 0;
        Map<String, Object> m = (Map<String, Object>) o;
        return Json.str(m, "day", "").equals(dayKey(now)) ? (int) Json.l(m, "n", 0) : 0;
    }

    /** 闇開催人にお金を払って、「地下の悪魔の侵略」を、いますぐ開く。 */
    public synchronized Res host(Economy eco, String uuid, String name, long now) {
        load();
        if (!enabled()) return Res.fail("世界イベントはいま開催できません");
        if (!Underground.canSee(data.store, uuid)) return Res.fail("この世界のことは、よく分かりません");
        if (data.ugEvents.activeKind(now) != UgEvents.Kind.ORGANIZER) return Res.fail("いま、闇開催人はいません");
        if (activeNow(now)) return Res.fail("いま「" + Json.str(cur, "label", "") + "」を開催中です。終わるまでは開けません");
        int limit = Math.max(1, TradeSettings.i("world.host.dailyLimit"));
        if (hostedToday(uuid, now) >= limit) return Res.fail("きょうはもう開催しました(1日" + limit + "回まで。" + (Ops.active() ? "次の開店でもどります" : "日本時間の0時にもどります") + ")");
        long fee = hostFee(uuid);
        if (!eco.withdraw(uuid, fee)) return Res.fail("所持金が足りません(" + Money.fmt(fee) + ")");
        Res r = start(Kind.INVASION, uuid, name, "player", 0, now);
        if (!r.ok) { eco.deposit(uuid, fee); return r; }
        hosts.put(uuid, Json.map("day", dayKey(now), "n", hostedToday(uuid, now) + 1L));
        try { data.kpi.log("world_host", uuid, name == null ? "" : name, null, fee, "invasion", "sys", now); } catch (RuntimeException ignored) { }
        save();
        return Res.ok("闇開催人に " + Money.fmt(fee) + " を払った。「地下の悪魔の侵略」が始まる!");
    }

    /** この人が、いま闇開催を頼めるか(理由つき)。 */
    public synchronized Map<String, Object> hostState(String uuid, long now) {
        load();
        String why = "";
        boolean organizer = data.ugEvents.activeKind(now) == UgEvents.Kind.ORGANIZER;
        int limit = Math.max(1, TradeSettings.i("world.host.dailyLimit"));
        if (!enabled()) why = "世界イベントは、いま開催できません";
        else if (!Underground.canSee(data.store, uuid)) why = "この世界のことは、よく分かりません";
        else if (!organizer) why = "闇開催人が来ているときだけ頼めます";
        else if (activeNow(now)) why = "開催中のイベントが終わるまで、頼めません";
        else if (hostedToday(uuid, now) >= limit) why = "きょうはもう頼みました(1日" + limit + "回まで)";
        return Json.map("can", why.isEmpty(), "why", why, "fee", hostFee(uuid), "feeText", Money.fmt(hostFee(uuid)), "limit", limit, "usedToday", hostedToday(uuid, now));
    }

    // ---------------------------------------------------------------- 効果

    private boolean eligibleRace(RaceInstance inst, RaceDef def) {
        if (def == null || inst == null) return false;
        if (def.auto || inst.id.startsWith("auto-")) return false;
        if (Underground.isRace(def) || Underground.isInstance(data, inst)) return false;
        return true;
    }

    /** そのレースの賞金に掛ける倍率(掛からなければ 1)。受付終了のときに決めて、レースに記録する。 */
    public synchronized double prizeMult(RaceInstance inst, RaceDef def, long now) {
        load();
        Kind k = activeKind(now);
        if (k == null || def == null || Underground.isRace(def)) return 1.0;
        if (k == Kind.INVASION) return eligibleRace(inst, def) ? Math.max(1.0, TradeSettings.get("world.inv.prizeMult")) : 1.0;
        if (k == Kind.PRIZE_FEST) return Math.max(1.0, TradeSettings.get("world.fest.prizeMult"));
        return 1.0;
    }

    /** このレースに侵略してくる頭数(0〜3)。侵略中でなければ 0。 */
    public synchronized int invaderSlots(RaceInstance inst, RaceDef def, long now, Rng rng) {
        load();
        if (activeKind(now) != Kind.INVASION || !eligibleRace(inst, def)) return 0;
        if (rng.nextDouble() * 100 >= TradeSettings.get("world.inv.chance")) return 0;
        int max = Math.max(1, Math.min(3, TradeSettings.i("world.inv.max")));
        int min = Math.max(1, Math.min(max, TradeSettings.i("world.inv.min")));
        int k = min + (max > min ? rng.nextInt(max - min + 1) : 0);
        return Math.max(0, Math.min(k, Math.min(3, def.maxField / 2)));
    }

    /** 侵略馬を作る(地下のダミー馬から。能力はレースのクラスに合わせず、地下の純粋な能力)。 */
    public synchronized List<Entrant> buildInvaders(RaceInstance inst, RaceDef def, int k, Rng rng, Set<String> usedNames) {
        List<Entrant> out = new ArrayList<>();
        if (k <= 0) return out;
        List<DummyHorse> cand = new ArrayList<>();
        for (DummyHorse d : data.dummies.values()) if (d.cls == DummyHorse.Cls.UNDERGROUND && !usedNames.contains(d.name)) cand.add(d);
        cand.sort(Comparator.comparing(d -> d.id));
        // 強さは、そのレースのクラスに合わせない。地下のダミー馬の「純粋な能力」のまま(伝説級)。world.inv.power は、全体を上下させたいとき用(標準1.0)
        double strength = Math.max(0.1, TradeSettings.get("world.inv.power"));
        int jockeyLevel = Math.max(1, Underground.races().isEmpty() ? DummyHorse.Cls.UNDERGROUND.baseLevel : Underground.races().get(0).comLevelEffective());
        while (out.size() < k && !cand.isEmpty()) {
            DummyHorse d = cand.remove(rng.nextInt(cand.size()));
            Entrant e = d.toEntrant(strength, rng, jockeyLevel);
            e.invader = true; e.ownerName = "地下";
            usedNames.add(d.name);
            out.add(e);
        }
        if (!out.isEmpty() && cur != null) { cur.put("invaded", Json.l(cur, "invaded", 0) + out.size()); save(); }
        return out;
    }

    /** 配合のボーナス: {受胎率の上乗せ(0〜1), 配合の運の上乗せ(0〜1)}。 */
    public synchronized double[] breedBonus(long now) {
        load();
        if (activeKind(now) != Kind.BREEDING_BOOM) return new double[] {0, 0};
        return new double[] { TradeSettings.get("world.breed.conc") / 100.0, TradeSettings.get("world.breed.luck") / 100.0 };
    }

    /** 餌・アイテムの値引き(%)。 */
    public synchronized double discountPct(long now) {
        load();
        return activeKind(now) == Kind.FEED_SALE ? Math.max(0, Math.min(90, TradeSettings.get("world.feed.discount"))) : 0;
    }

    // ---------------------------------------------------------------- 表示

    private List<Object> effectLines(Kind k) {
        List<Object> l = new ArrayList<>();
        switch (k) {
            case INVASION:
                l.add("地上の自動レース以外のレースに、地下のダミー馬が" + Math.max(1, Math.min(3, TradeSettings.i("world.inv.min"))) + "〜" + Math.max(1, Math.min(3, TradeSettings.i("world.inv.max"))) + "頭、出走します");
                l.add("賞金が ×" + fmtNum(TradeSettings.get("world.inv.prizeMult")) + "(自動レースを除く地上のレース)");
                l.add("侵略馬の馬券は買えません(複勝・ワイドなどにも入りません)");
                l.add("出走登録が定員を超えたら、侵略馬はCPU馬主の馬より先に出走します");
                break;
            case PRIZE_FEST:
                l.add("地上のレースの賞金が ×" + fmtNum(TradeSettings.get("world.fest.prizeMult")));
                break;
            case BREEDING_BOOM:
                l.add("受胎率 +" + fmtNum(TradeSettings.get("world.breed.conc")) + "%");
                l.add("配合の運 +" + fmtNum(TradeSettings.get("world.breed.luck")) + "%(仔の能力が伸びやすい)");
                break;
            case FEED_SALE:
                l.add("餌屋・闇市の品が " + fmtNum(TradeSettings.get("world.feed.discount")) + "% 引き");
                break;
        }
        return l;
    }

    private static String fmtNum(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.format(java.util.Locale.ROOT, "%.1f", v); }

    /** 画面用(だれにでも見える)。 */
    public synchronized Map<String, Object> view(long now) {
        load();
        Map<String, Object> out = Json.map("enabled", enabled());
        if (activeNow(now)) {
            Kind k = Json.en(cur, "kind", Kind.class, Kind.INVASION);
            out.put("active", Json.map("seq", Json.l(cur, "seq", 0), "kind", k.name(), "label", k.label, "icon", k.icon, "color", k.color, "summary", k.summary,
                    "start", Json.l(cur, "start", 0), "end", Json.l(cur, "end", 0), "remainingMs", Math.max(0, Json.l(cur, "end", 0) - now), "durMin", Json.l(cur, "durMin", 0),
                    "mode", Json.str(cur, "mode", ""), "byName", Json.str(cur, "byName", ""), "lines", effectLines(k), "invaded", Json.l(cur, "invaded", 0)));
        }
        if (!reserved.isEmpty()) {
            Map<String, Object> r = reserved.get(0);
            Kind k = Json.en(r, "kind", Kind.class, Kind.INVASION);
            out.put("next", Json.map("kind", k.name(), "label", k.label, "icon", k.icon, "color", k.color, "at", Json.l(r, "at", 0), "inMs", Math.max(0, Json.l(r, "at", 0) - now)));
        }
        return out;
    }

    /** 管理用(予約の一覧・履歴・種類の一覧つき)。 */
    public synchronized Map<String, Object> adminView(long now) {
        Map<String, Object> out = view(now);
        List<Object> kinds = new ArrayList<>();
        for (Kind k : Kind.values()) kinds.add(Json.map("kind", k.name(), "label", k.label, "icon", k.icon, "color", k.color, "summary", k.summary, "lines", effectLines(k)));
        out.put("kinds", kinds);
        List<Object> rs = new ArrayList<>();
        for (Map<String, Object> r : reserved) rs.add(new LinkedHashMap<>(r));
        out.put("reserved", rs);
        List<Object> hs = new ArrayList<>();
        for (int i = 0; i < Math.min(15, hist.size()); i++) hs.add(hist.get(i));
        out.put("history", hs);
        out.put("durMin", TradeSettings.i("world.durMin.min")); out.put("durMax", TradeSettings.i("world.durMin.max"));
        out.put("newsVariants", WorldNews.startVariantsTotal());
        out.put("now", now);
        return out;
    }
}
