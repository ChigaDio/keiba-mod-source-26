package com.keiba.core;

import com.keiba.core.Jobs.Job;

import java.util.*;
import java.util.function.Consumer;

/**
 * ジョブフェス(ジョブごとのミニイベント)。ジョブごとに定期的に開き、期間中は
 *  ・そのジョブの経験値にボーナスがつき、ジョブごとの特別な効果(下表)が効く
 *  ・期間中のジョブの活動(経験値の元の量)が「ポイント」になり、終わると上位3人が表彰される(参加賞もある)
 * <ul>
 *   <li>馬探屋=野生馬の群れ: 探せる間隔が短くなり、捕まえやすく、良い馬が見つかりやすい</li>
 *   <li>馬鉄屋=名工フェア: 加工代・修理代が安く、装備が長持ち、依頼ボードの報酬に上乗せ</li>
 *   <li>調教師=調教強化週間: 調教の効きアップ</li>
 *   <li>騎手=騎手トライアル: 騎手の腕の効きアップ</li>
 *   <li>獣医=救急強化週間: 蘇生が速く、蘇生後の体力が多い</li>
 * </ul>
 * 時間はすべて営業時間だけで数える({@link Ops})。数値は {@link TradeSettings}(job.fair.*)。管理人は強制開催・中止ができる。
 */
public final class JobFair {
    public enum Kind {
        HERD(Job.SCOUT, "野生馬の群れ", "🐎", "herd", "#8A5A2B", "野生の馬の群れが近くに来ている! 探しやすく、捕まえやすく、良い馬も出やすい"),
        FORGE(Job.FARRIER, "名工フェア", "🔨", "forge", "#B5651D", "加工代・修理代が安く、装備が長持ち。依頼ボードの報酬にも上乗せ"),
        TRAIN(Job.TRAINER, "調教強化週間", "🏋", "train", "#2E7D5B", "調教の効きがアップ。預かった馬をぐんと伸ばそう"),
        TRIAL(Job.JOCKEY, "騎手トライアル", "🏇", "trial", "#B3172B", "騎手の腕の効きがアップ。勝ち鞍を重ねてポイントを稼ごう"),
        RESCUE(Job.VET, "救急強化週間", "🚑", "rescue", "#1E6FB5", "蘇生が速く、蘇生後の体力も多い。倒れた人を助けよう");
        public final Job job; public final String label, icon, key, color, summary;
        Kind(Job j, String l, String i, String k, String c, String s) { job = j; label = l; icon = i; key = k; color = c; summary = s; }
        public static Kind of(Job j) { for (Kind k : values()) if (k.job == j) return k; return null; }
        public static Kind parse(String s) { try { return valueOf(s.toUpperCase()); } catch (RuntimeException e) { return null; } }
    }

    public static final class Cur {
        public String id = ""; public Kind kind; public long startMs, endMs; public boolean forced;
        public final Map<String, Long> pts = new LinkedHashMap<>();
        Map<String, Object> toMap() { return Json.map("id", id, "kind", kind.name(), "startMs", startMs, "endMs", endMs, "forced", forced, "pts", new LinkedHashMap<String, Object>(pts)); }
        @SuppressWarnings("unchecked")
        static Cur fromMap(Map<String, Object> m) {
            Cur c = new Cur(); c.id = Json.str(m, "id", ""); c.kind = Json.en(m, "kind", Kind.class, null); c.startMs = Json.l(m, "startMs", 0); c.endMs = Json.l(m, "endMs", 0); c.forced = Json.b(m, "forced", false);
            if (m.get("pts") instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) m.get("pts")).entrySet()) if (e.getValue() instanceof Number n) c.pts.put(e.getKey(), n.longValue());
            return c.kind == null ? null : c;
        }
    }

    private final GameData data;
    private Economy eco;
    private boolean loaded;
    private long seq;
    private final Map<Kind, Cur> cur = new EnumMap<>(Kind.class);
    private final Map<Kind, Long> lastEnd = new EnumMap<>(Kind.class);
    private final List<Map<String, Object>> hist = new ArrayList<>();
    /** 開始・終了のお知らせ(ゲーム内のチャットなどへ)。 */
    public volatile Consumer<String> announce = s -> { };

    public JobFair(GameData data) { this.data = data; }

    private Economy eco() { Economy e = eco; if (e == null) { e = new Economy(data.store); eco = e; } return e; }
    private void tell(String uuid, String text, long now) { if (uuid != null && !uuid.isEmpty()) data.log.add(uuid, "job", text, now); }
    private String name(String uuid) { return Players.nameOf(data, uuid); }

    @SuppressWarnings("unchecked")
    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        Map<String, Object> m = data.store.getMap(Store.NS_META, "jobfair");
        if (m == null) return;
        seq = Json.l(m, "seq", 0);
        for (Object o : Json.list(m, "cur")) if (o instanceof Map) { Cur c = Cur.fromMap((Map<String, Object>) o); if (c != null) cur.put(c.kind, c); }
        if (m.get("lastEnd") instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) m.get("lastEnd")).entrySet()) { Kind k = Kind.parse(e.getKey()); if (k != null && e.getValue() instanceof Number n) lastEnd.put(k, n.longValue()); }
        for (Object o : Json.list(m, "hist")) if (o instanceof Map) hist.add(new LinkedHashMap<>((Map<String, Object>) o));
    }

    private void save() {
        List<Object> cl = new ArrayList<>();
        for (Cur c : cur.values()) cl.add(c.toMap());
        Map<String, Object> le = new LinkedHashMap<>();
        for (Map.Entry<Kind, Long> e : lastEnd.entrySet()) le.put(e.getKey().name(), e.getValue());
        data.store.putMap(Store.NS_META, "jobfair", Json.map("seq", seq, "cur", cl, "lastEnd", le, "hist", new ArrayList<Object>(hist)));
    }

    public static boolean enabled() { return TradeSettings.i("job.fair.on") != 0 && Jobs.enabled(); }
    private static long everyMs() { return TradeSettings.l("job.fair.everyMin") * 60_000L; }
    private static long durMs() { return TradeSettings.l("job.fair.durMin") * 60_000L; }

    // ------------------------------------------------------------------ 開く・閉じる

    /** 営業時間ごとの定期処理(1分に1回ほど)。終わったフェスを締め、時間になったら開く。 */
    public synchronized void tick(long now) {
        load();
        boolean ch = false;
        for (Cur c : new ArrayList<>(cur.values())) if (now >= c.endMs) { finish(c, now, false); ch = true; }
        if (!enabled()) { if (ch) save(); return; }
        if (lastEnd.isEmpty()) {   // はじめて動いたとき: ジョブごとに少しずらして、最初の1回が始まる時刻を決める
            Kind[] ks = Kind.values();
            for (int i = 0; i < ks.length; i++) lastEnd.put(ks[i], Ops.rewind(now, Math.max(0, everyMs() - (i + 1) * everyMs() / (ks.length + 1))));
            ch = true;
        }
        for (Kind k : Kind.values()) {
            if (cur.containsKey(k)) continue;
            Long le = lastEnd.get(k);
            if (le == null) { lastEnd.put(k, now); ch = true; continue; }
            if (Ops.elapsed(le, now) >= everyMs() && (!Ops.active() || Ops.isOpen(now))) { begin(k, now, false); ch = true; }
        }
        if (ch) save();
    }

    private Cur begin(Kind k, long now, boolean forced) {
        Cur c = new Cur(); c.id = "f" + (++seq); c.kind = k; c.startMs = now; c.endMs = Ops.after(now, durMs()); c.forced = forced;
        cur.put(k, c);
        String msg = k.icon + " ジョブフェス「" + k.label + "」が始まりました! " + k.summary + "(約" + TradeSettings.l("job.fair.durMin") + "分)";
        for (String u : data.jobs.members(k.job)) tell(u, msg, now);
        try { announce.accept("§6[ジョブフェス] §f" + k.label + "が始まりました(" + k.job.label + "の人向け)"); } catch (RuntimeException ignored) { }
        return c;
    }

    /** 管理人: すぐ開く。すでに開いていれば何もしない。 */
    public synchronized Jobs.Res startNow(Kind k, long now) {
        load();
        if (k == null) return new Jobs.Res(false, "その種類はありません", "");
        if (cur.containsKey(k)) return new Jobs.Res(false, k.label + "は、もう開催中です", "");
        Cur c = begin(k, now, true);
        save();
        return new Jobs.Res(true, k.label + "を開きました", c.id);
    }

    /** 管理人: 途中で締める(ここまでのポイントで表彰する)。 */
    public synchronized Jobs.Res stopNow(Kind k, long now) {
        load();
        Cur c = k == null ? null : cur.get(k);
        if (c == null) return new Jobs.Res(false, "開催中ではありません", "");
        finish(c, now, true);
        save();
        return new Jobs.Res(true, k.label + "を締めました", c.id);
    }

    private void finish(Cur c, long now, boolean early) {
        cur.remove(c.kind);
        lastEnd.put(c.kind, now);
        List<Map.Entry<String, Long>> rank = ranking(c);
        long minPts = TradeSettings.l("job.fair.minPoints");
        long[] prize = {TradeSettings.l("job.fair.prize1"), TradeSettings.l("job.fair.prize2"), TradeSettings.l("job.fair.prize3")};
        long join = TradeSettings.l("job.fair.joinPrize");
        List<Object> res = new ArrayList<>();
        for (int i = 0; i < rank.size(); i++) {
            String u = rank.get(i).getKey(); long pts = rank.get(i).getValue();
            if (pts <= 0) continue;
            long pay = join, place = 0;
            if (i < 3 && pts >= minPts) { place = i + 1; pay += prize[i]; }
            if (pay > 0) eco().deposit(u, pay);
            res.add(Json.map("uuid", u, "name", name(u), "pts", pts, "place", place, "pay", pay));
            tell(u, c.kind.icon + " 「" + c.kind.label + "」が終わりました: " + pts + "ポイント" + (place > 0 ? "・" + place + "位!" : "") + "(賞金 " + Money.fmt(pay) + ")", now);
        }
        hist.add(0, Json.map("id", c.id, "kind", c.kind.name(), "label", c.kind.label, "startMs", c.startMs, "endMs", now, "results", res));
        while (hist.size() > 30) hist.remove(hist.size() - 1);
        String win = res.isEmpty() ? "参加者なし" : "1位 " + Json.str((Map<String, Object>) res.get(0), "name", "") + "さん(" + Json.l((Map<String, Object>) res.get(0), "pts", 0) + "ポイント)";
        try { announce.accept("§6[ジョブフェス] §f" + c.kind.label + "が終わりました。" + win); } catch (RuntimeException ignored) { }
    }

    private static List<Map.Entry<String, Long>> ranking(Cur c) {
        List<Map.Entry<String, Long>> l = new ArrayList<>(c.pts.entrySet());
        l.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        return l;
    }

    // ------------------------------------------------------------------ 照会・ポイント

    public synchronized Kind activeOf(Job j, long now) {
        load();
        Kind k = j == null ? null : Kind.of(j);
        Cur c = k == null ? null : cur.get(k);
        return c != null && now < c.endMs ? k : null;
    }
    public boolean active(Job j, long now) { return activeOf(j, now) != null; }

    /** 期間中なら、そのジョブの人にポイントを入れる。 */
    public synchronized void score(String uuid, Job j, long pts, long now) {
        if (pts <= 0 || uuid == null) return;
        Kind k = activeOf(j, now);
        if (k == null) return;
        Cur c = cur.get(k);
        c.pts.merge(uuid, pts, Long::sum);
        save();
    }

    /** 経験値のボーナス倍率(期間中は 1+設定%)。 */
    public double xpMul(Job j, long now) { return active(j, now) ? 1.0 + TradeSettings.get("job.fair.xpPct") / 100.0 : 1.0; }

    // ---- 効果(期間中だけ効く。効かないときは中立の値)
    private static double p(String key) { return TradeSettings.get("job.fair." + key) / 100.0; }
    public double scoutCdMul(long now) { return active(Job.SCOUT, now) ? Math.max(0.05, 1 - p("herd.cdPct")) : 1.0; }
    public double scoutCapAdd(long now) { return active(Job.SCOUT, now) ? p("herd.capPct") : 0; }
    public double scoutRankAdd(long now) { return active(Job.SCOUT, now) ? TradeSettings.get("job.fair.herd.rankX") : 0; }
    public double forgeCostMul(long now) { return active(Job.FARRIER, now) ? Math.max(0.05, 1 - p("forge.costPct")) : 1.0; }
    public double forgeDurMul(long now) { return active(Job.FARRIER, now) ? 1 + p("forge.durPct") : 1.0; }
    public double forgeBoardPct(long now) { return active(Job.FARRIER, now) ? p("forge.boardPct") : 0; }
    public double trainGainMul(long now) { return active(Job.TRAINER, now) ? 1 + p("train.gainPct") : 1.0; }
    public double trialFxMul(long now) { return active(Job.JOCKEY, now) ? 1 + p("trial.fxPct") : 1.0; }
    public double rescueSecMul(long now) { return active(Job.VET, now) ? Math.max(0.05, 1 - p("rescue.secPct")) : 1.0; }
    public double rescueHpAdd(long now) { return active(Job.VET, now) ? p("rescue.hpPct") : 0; }

    // ------------------------------------------------------------------ 画面用

    private Map<String, Object> curView(Cur c, String viewer, long now) {
        List<Object> top = new ArrayList<>();
        List<Map.Entry<String, Long>> r = ranking(c);
        for (int i = 0; i < Math.min(5, r.size()); i++) top.add(Json.map("rank", (long) (i + 1), "name", name(r.get(i).getKey()), "pts", r.get(i).getValue(), "me", r.get(i).getKey().equals(viewer)));
        int myRank = 0; for (int i = 0; i < r.size(); i++) if (r.get(i).getKey().equals(viewer)) myRank = i + 1;
        return Json.map("id", c.id, "kind", c.kind.name(), "label", c.kind.label, "icon", c.kind.icon, "color", c.kind.color, "job", c.kind.job.name(), "jobLabel", c.kind.job.label, "summary", c.kind.summary,
                "leftMin", Math.max(0, Ops.elapsed(now, c.endMs) / 60_000L), "endMs", c.endMs, "my", c.pts.getOrDefault(viewer, 0L), "myRank", (long) myRank, "players", (long) c.pts.size(), "top", top,
                "xpPct", TradeSettings.get("job.fair.xpPct"), "mine", data.jobs.profile(viewer) != null && data.jobs.profile(viewer).job == c.kind.job);
    }

    /** 自分向け: 開催中のフェス(自分のジョブのものを先頭に)・次の開始の目安・最近の結果。 */
    public synchronized Map<String, Object> viewOf(String viewer, long now) {
        load();
        List<Object> act = new ArrayList<>(), next = new ArrayList<>();
        List<Cur> cs = new ArrayList<>(cur.values());
        Jobs.Profile pr = data.jobs.profile(viewer);
        cs.sort(Comparator.comparingInt((Cur c) -> pr != null && pr.job == c.kind.job ? 0 : 1));
        for (Cur c : cs) if (now < c.endMs) act.add(curView(c, viewer, now));
        for (Kind k : Kind.values()) {
            if (cur.containsKey(k)) continue;
            Long le = lastEnd.get(k);
            long wait = le == null ? -1 : Math.max(0, (everyMs() - Ops.elapsed(le, now)) / 60_000L);
            next.add(Json.map("kind", k.name(), "label", k.label, "icon", k.icon, "job", k.job.name(), "jobLabel", k.job.label, "inMin", wait, "summary", k.summary));
        }
        List<Object> rec = new ArrayList<>();
        for (Map<String, Object> h : hist) { if (rec.size() >= 8) break; rec.add(h); }
        return Json.map("enabled", enabled(), "active", act, "next", next, "recent", rec, "durMin", TradeSettings.l("job.fair.durMin"), "everyMin", TradeSettings.l("job.fair.everyMin"));
    }
}
