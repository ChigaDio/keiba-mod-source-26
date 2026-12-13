package com.keiba.core;

import java.util.*;

/**
 * 地下競馬のイベント。地下のレースが予定されているとき、ときどき次のどれかが起きる(警察以外も)。
 * <ul>
 *   <li><b>警察の手入れ</b>: 手入れの間、地下の馬券と出走登録が止まる。ゲーム内の会場にいた人は罰金(ランクが高い人と、手を回した人は見逃される)</li>
 *   <li><b>特捜の査察</b>: 対象のレースの、馬券の払戻の一部を特捜が押収する(手を回すと免除)</li>
 *   <li><b>ギャングの抗争</b>: 対象のレースの賞金の一部を、ギャングが持っていく(手を回すと免除)</li>
 *   <li><b>情報屋</b>: お金を払うと、対象のレースの有力馬を教えてくれる</li>
 *   <li><b>謎の大富豪</b>: 対象のレースの優勝馬の馬主に、祝儀が出る</li>
 *   <li><b>闇商人</b>: 闇市の品が、イベントの間だけ割り引かれる</li>
 *   <li><b>闇開催人</b>: お金を払うと、「地下の悪魔の侵略」({@link WorldEvents})をいますぐ開催できる</li>
 * </ul>
 * 起きる時刻・種類・費用・割合はすべて {@link TradeSettings}(「地下競馬のイベント」)で変えられる。見えるのは地下競馬を見られる人だけ。
 * ゲーム内の演出(タイトル表示・音・NPC)は mc 側が {@link #currentSeq()} の変化を見て行う。
 */
public final class UgEvents {
    public enum Kind {
        RAID("警察の手入れ", "🚔", "ug.event.w.raid", "POLICE", "警官隊が踏み込んだ! 手入れが終わるまで、地下の馬券と出走登録は止まります。"),
        SEIZE("特捜の査察", "🕶️", "ug.event.w.seize", "INSPECTOR", "特捜が踏み込み、帳簿を押さえています。対象のレースの払戻の一部が、押収されます。"),
        GANG("ギャングの抗争", "🔫", "ug.event.w.gang", "GANGSTER", "ギャングが縄張りを主張しています。対象のレースの賞金の一部が、持っていかれます。"),
        INFORMANT("情報屋の来訪", "🕵️", "ug.event.w.informant", "INFORMANT", "情報屋が現れました。お金を払えば、対象のレースの有力馬を耳打ちしてくれます。"),
        TYCOON("謎の大富豪", "🎩", "ug.event.w.tycoon", "TYCOON", "謎の大富豪が観戦に来ています。対象のレースの優勝馬の馬主に、祝儀を出すそうです。"),
        BROKER("闇商人の来訪", "🧳", "ug.event.w.broker", "BROKER", "闇商人が店を広げています。闇市の品が、いまだけ割り引かれます。"),
        ORGANIZER("闇開催人の来訪", "🎪", "ug.event.w.organizer", "ORGANIZER", "闇開催人が来ています。お金を払えば、地下の悪魔たちを地上に放つ「侵略」を、いますぐ開催できます。");
        public final String label, icon, weightKey, npc, headline;
        Kind(String l, String i, String w, String n, String h) { label = l; icon = i; weightKey = w; npc = n; headline = h; }
    }

    public static final String META = "ugEvents";
    private final GameData data;
    public UgEvents(GameData data) { this.data = data; }

    // ---- 状態(NS meta "ugEvents")
    private long seq, lastRollMs, lastEndMs;
    private Map<String, Object> cur;                       // いま起きているイベント
    private final List<Map<String, Object>> fx = new ArrayList<>();   // レースの確定のときに効く(押収・抗争・祝儀)
    private final List<Map<String, Object>> hist = new ArrayList<>();
    private boolean loaded;

    @SuppressWarnings("unchecked")
    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        Map<String, Object> m = data.store.getMap(Store.NS_META, META);
        if (m == null) return;
        seq = Json.l(m, "seq", 0); lastRollMs = Json.l(m, "lastRoll", 0); lastEndMs = Json.l(m, "lastEnd", 0);
        if (m.get("cur") instanceof Map) cur = new LinkedHashMap<>((Map<String, Object>) m.get("cur"));
        for (Object o : Json.list(m, "fx")) if (o instanceof Map) fx.add(new LinkedHashMap<>((Map<String, Object>) o));
        for (Object o : Json.list(m, "hist")) if (o instanceof Map) hist.add(new LinkedHashMap<>((Map<String, Object>) o));
    }

    private void save() {
        data.store.putMap(Store.NS_META, META, Json.map("seq", seq, "lastRoll", lastRollMs, "lastEnd", lastEndMs, "cur", cur == null ? Json.map() : cur,
                "fx", new ArrayList<Object>(fx), "hist", new ArrayList<Object>(hist)));
    }

    public static boolean enabled() { return TradeSettings.i("ug.event.enabled") != 0 && Underground.on(); }

    /** 起きたイベントの通し番号(ゲーム内の演出が、新しく起きたかどうかを見分けるのに使う)。 */
    public synchronized long currentSeq() { load(); return cur == null ? 0 : seq; }

    @SuppressWarnings("unchecked")
    private static Set<String> set(Map<String, Object> e, String k) {
        Object o = e.get(k);
        Set<String> s = new LinkedHashSet<>();
        if (o instanceof List) for (Object x : (List<Object>) o) s.add(String.valueOf(x));
        return s;
    }
    private static void put(Map<String, Object> e, String k, Set<String> s) { e.put(k, new ArrayList<Object>(s)); }

    private boolean activeNow(long now) { return cur != null && now < Json.l(cur, "end", 0); }

    /** いま起きているイベントの種類(なければ null)。 */
    public synchronized Kind activeKind(long now) {
        load();
        return activeNow(now) ? Json.en(cur, "kind", Kind.class, Kind.RAID) : null;
    }

    public synchronized Map<String, Object> currentRaw(long now) { load(); return activeNow(now) ? new LinkedHashMap<>(cur) : null; }

    // ------------------------------------------------------------------ 起こす

    private RaceInstance target(Scheduler sch) {
        RaceInstance best = null;
        for (RaceInstance i : sch.all()) {
            if (!Underground.isInstance(data, i)) continue;
            if (i.state == RaceInstance.State.DONE || i.state.ordinal() >= RaceInstance.State.GATE.ordinal()) continue;
            if (best == null || i.closeMs < best.closeMs) best = i;
        }
        return best;
    }

    /** 毎秒呼ぶ。終わらせる/新しく起こす。 */
    public synchronized void tick(Scheduler sch, long now) {
        load();
        if (cur != null && now >= Json.l(cur, "end", 0)) finish(now);
        // 古い効果の掃除
        if (!fx.isEmpty()) fx.removeIf(e -> now - Json.l(e, "start", 0) > 6 * 3_600_000L);
        if (!enabled() || sch == null || cur != null) return;
        if (now - lastEndMs < TradeSettings.l("ug.event.cooldownMin") * 60_000L) return;
        if (lastRollMs == 0 || now < lastRollMs) { lastRollMs = now; return; }
        long dt = Math.min(now - lastRollMs, 60_000L);
        lastRollMs = now;
        RaceInstance t = target(sch);
        if (t == null) return;
        double lam = TradeSettings.get("ug.event.perHour") * dt / 3_600_000.0;
        Random rng = new Random(now * 31 + seq);
        if (rng.nextDouble() >= 1 - Math.exp(-lam)) return;
        Kind k = pick(rng);
        if (k != null) start(k, t, now);
    }

    private Kind pick(Random rng) {
        double sum = 0;
        for (Kind k : Kind.values()) sum += Math.max(0, TradeSettings.get(k.weightKey));
        if (sum <= 0) return null;
        double r = rng.nextDouble() * sum;
        for (Kind k : Kind.values()) { r -= Math.max(0, TradeSettings.get(k.weightKey)); if (r < 0) return k; }
        return Kind.BROKER;
    }

    /** イベントを起こす(管理画面・テストからも)。すでに起きている最中なら何もしない。 */
    public synchronized Map<String, Object> start(Kind k, RaceInstance target, long now) {
        load();
        if (activeNow(now)) return null;
        RaceDef d = target == null ? null : data.races.get(target.raceId);
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("seq", ++seq); e.put("kind", k.name()); e.put("start", now); e.put("end", now + TradeSettings.l("ug.event.durMin") * 60_000L);
        e.put("inst", target == null ? "" : target.id); e.put("race", d == null ? "" : d.name); e.put("venue", target == null ? Underground.VENUE_ID : target.venueId);
        cur = e;
        if (k == Kind.SEIZE || k == Kind.GANG || k == Kind.TYCOON) fx.add(e);   // レース確定のときに効く(同じ Map を共有)
        String line = k.icon + " " + k.label + (d == null ? "" : "(" + d.name + ")") + ": " + k.headline;
        Underground.ctx(true);
        try { data.news.add("ug", line, "", now); } finally { Underground.ctx(false); }
        try { data.kpi.log("ug_event", "", "", target == null ? null : target.id, 0, k.name(), "sys", now); } catch (RuntimeException ignored) { }
        save();
        return e;
    }

    private void finish(long now) {
        Map<String, Object> e = cur;
        cur = null; lastEndMs = now;
        Kind k = Json.en(e, "kind", Kind.class, Kind.RAID);
        Map<String, Object> h = Json.map("seq", Json.l(e, "seq", 0), "kind", k.name(), "label", k.label, "icon", k.icon, "start", Json.l(e, "start", 0), "end", now, "race", Json.str(e, "race", ""),
                "bribed", set(e, "bribed").size(), "buyers", Json.obj(e, "buyers").size(), "caught", set(e, "caught").size(), "taxed", Json.l(e, "taxed", 0), "cut", Json.l(e, "cut", 0), "bonus", Json.l(e, "bonus", 0));
        hist.add(0, h);
        while (hist.size() > 30) hist.remove(hist.size() - 1);
        save();
    }

    /** 管理画面から、いま起きているイベントを終わらせる。 */
    public synchronized boolean endNow(long now) { load(); if (cur == null) return false; finish(now); return true; }

    // ------------------------------------------------------------------ 効果

    private boolean isRaid(long now) { return activeNow(now) && Json.str(cur, "kind", "").equals(Kind.RAID.name()); }

    /** 地下の馬券・出走登録を止めるか(理由を返す。止めないなら null)。手を回した人は通る。 */
    public synchronized String blockedReason(RaceInstance inst, String uuid, long now) {
        load();
        if (!isRaid(now) || inst == null || !Underground.isInstance(data, inst)) return null;
        if (set(cur, "bribed").contains(uuid)) return null;
        return "警察の手入れ中です(あと" + Math.max(1, (Json.l(cur, "end", 0) - now + 59_999) / 60_000) + "分)。手を回した人だけ、地下の馬券・登録ができます";
    }

    private long costFor(String uuid, double base) {
        double v = Viewers.isViewer(uuid) ? TradeSettings.get("ug.event.viewerPct") / 100.0 : 1.0;
        return Math.round(base * v);
    }
    public long bribeCost(String uuid) { return costFor(uuid, TradeSettings.get("ug.bribe")); }
    public long tipCost(String uuid) { return costFor(uuid, TradeSettings.get("ug.informantFee")); }

    public static final class Res {
        public final boolean ok; public final String message;
        Res(boolean ok, String m) { this.ok = ok; this.message = m == null ? "" : m; }
        static Res ok(String m) { return new Res(true, m); }
        static Res fail(String m) { return new Res(false, m); }
    }

    /** 手を回す(警察は賄賂・特捜は袖の下・ギャングは筋を通す)。手入れ・査察・抗争のときだけ。 */
    public synchronized Res bribe(Economy eco, String uuid, long now) {
        load();
        Kind k = activeKind(now);
        if (k == null || (k != Kind.RAID && k != Kind.SEIZE && k != Kind.GANG)) return Res.fail("いま、手を回す相手はいません");
        if (!Underground.canSee(data.store, uuid)) return Res.fail("この世界のことは、よく分かりません");
        Set<String> b = set(cur, "bribed");
        if (b.contains(uuid)) return Res.fail("もう手を回してあります");
        long cost = bribeCost(uuid);
        if (!eco.withdraw(uuid, cost)) return Res.fail("所持金が足りません(" + Money.fmt(cost) + ")");
        b.add(uuid); put(cur, "bribed", b);
        data.kpi.log("ug_bribe", uuid, "", null, cost, k.name(), "sys", now);
        save();
        return Res.ok(k == Kind.RAID ? "警察に賄賂を渡した。今回は見逃してもらえる(" + Money.fmt(cost) + ")" : k == Kind.SEIZE ? "特捜に袖の下を渡した。押収は見送られる(" + Money.fmt(cost) + ")" : "ギャングに筋を通した。今回は手を出されない(" + Money.fmt(cost) + ")");
    }

    /** 情報屋から買う。情報はレースの出走表ができてから見られる。 */
    public synchronized Res buyTip(Economy eco, String uuid, long now) {
        load();
        if (activeKind(now) != Kind.INFORMANT) return Res.fail("いま、情報屋はいません");
        if (!Underground.canSee(data.store, uuid)) return Res.fail("この世界のことは、よく分かりません");
        Map<String, Object> buyers = Json.obj(cur, "buyers");
        if (buyers.containsKey(uuid)) return Res.fail("もう買ってあります");
        long cost = tipCost(uuid);
        if (!eco.withdraw(uuid, cost)) return Res.fail("所持金が足りません(" + Money.fmt(cost) + ")");
        buyers.put(uuid, now); cur.put("buyers", buyers);
        data.kpi.log("ug_tip", uuid, "", null, cost, "informant", "sys", now);
        save();
        return Res.ok("情報屋に金を渡した(" + Money.fmt(cost) + ")。「出走表が決まったら、ここに書いておく」");
    }

    /** 情報屋の耳打ち(買った人だけ)。出走表が決まるまでは空。有力馬の上位2頭。 */
    public synchronized String tipFor(Scheduler sch, String uuid, long now) {
        load();
        Map<String, Object> e = activeNow(now) && Json.str(cur, "kind", "").equals(Kind.INFORMANT.name()) ? cur : null;
        if (e == null) for (Map<String, Object> h : fx) { /* 情報屋の効果は fx に入れない */ }
        if (e == null || !Json.obj(e, "buyers").containsKey(uuid)) return "";
        RaceFactory.Prepared p = sch == null ? null : sch.prepared(Json.str(e, "inst", ""));
        if (p == null || p.forecast == null || p.field == null || p.field.isEmpty()) return "";
        Integer[] idx = new Integer[p.field.size()];
        for (int i = 0; i < idx.length; i++) idx[i] = i;
        final Forecast f = p.forecast;
        Arrays.sort(idx, Comparator.comparingInt(i -> f.popularityRank[i]));
        StringBuilder sb = new StringBuilder("「");
        for (int k = 0; k < Math.min(2, idx.length); k++) {
            Entrant en = p.field.get(idx[k]);
            sb.append(k == 0 ? "◎" : "○").append(en.number).append("番 ").append(en.name).append(k == 0 ? "(勝率" + Math.round(f.winProb[idx[k]] * 100) + "%) " : " ");
        }
        return sb.append("が、今回の有力だ」").toString();
    }

    /** 闇市の値引き(%)。闇商人が来ている間だけ。 */
    public synchronized double brokerDiscountPct(long now) {
        load();
        return activeKind(now) == Kind.BROKER ? TradeSettings.get("ug.brokerPct") : 0;
    }

    /** ゲーム内で会場にいた人を捕まえる(罰金を取る)。罰金の金額を返す(見逃したら 0)。MC側から、手入れの最初に1人ずつ呼ぶ。 */
    public synchronized long catchPresent(Economy eco, String uuid, long now) {
        load();
        if (!isRaid(now)) return 0;
        Set<String> caught = set(cur, "caught");
        if (caught.contains(uuid) || set(cur, "bribed").contains(uuid)) return 0;
        if (Underground.rank(data.store, uuid) >= TradeSettings.i("ug.raidSafeRank")) return 0;
        long fine = Math.min(costFor(uuid, TradeSettings.get("ug.raidFine")), eco.balance(uuid));
        caught.add(uuid); put(cur, "caught", caught);
        if (fine > 0 && eco.withdraw(uuid, fine)) data.kpi.log("ug_fine", uuid, "", null, fine, "raid", "sys", now);
        else fine = 0;
        save();
        return fine;
    }

    /**
     * レースの確定のとき。特捜の査察・ギャングの抗争・大富豪の祝儀を、支払いに反映する。payments は書き換える。
     * ownerOf: 優勝馬の馬主のUUID(いなければ空)。
     */
    public synchronized void onSettle(RaceInstance inst, List<Settlement.Payment> payments, List<String> msgs, String winnerOwner, String winnerHorseId, long now) {
        load();
        if (inst == null || fx.isEmpty()) return;
        for (Iterator<Map<String, Object>> it = fx.iterator(); it.hasNext(); ) {
            Map<String, Object> e = it.next();
            if (!Json.str(e, "inst", "").equals(inst.id)) continue;
            Kind k = Json.en(e, "kind", Kind.class, Kind.SEIZE);
            Set<String> bribed = set(e, "bribed");
            if (k == Kind.SEIZE || k == Kind.GANG) {
                double pct = TradeSettings.get(k == Kind.SEIZE ? "ug.seizePct" : "ug.gangPct") / 100.0;
                long total = 0;
                List<Settlement.Payment> out = new ArrayList<>();
                for (Settlement.Payment p : payments) {
                    boolean hit = k == Kind.SEIZE ? (p.horseId.isEmpty() && p.reason.startsWith("的中払戻")) : !p.horseId.isEmpty() && p.reason.contains("賞金");
                    if (!hit || bribed.contains(p.playerId) || p.amount <= 0) { out.add(p); continue; }
                    long cut = Math.round(p.amount * pct);
                    total += cut;
                    out.add(new Settlement.Payment(p.playerId, p.amount - cut, p.reason + (k == Kind.SEIZE ? "(特捜が" + Money.fmt(cut) + "を押収)" : "(ギャングが" + Money.fmt(cut) + "を持っていった)"), p.horseId));
                }
                payments.clear(); payments.addAll(out);
                if (k == Kind.SEIZE) e.put("taxed", Json.l(e, "taxed", 0) + total); else e.put("cut", Json.l(e, "cut", 0) + total);
                if (total > 0) msgs.add((k == Kind.SEIZE ? "🕶️ 特捜が" : "🔫 ギャングが") + Money.fmt(total) + "を持っていきました");
            } else if (k == Kind.TYCOON && winnerOwner != null && !winnerOwner.isEmpty() && !CpuOwner.isCpu(winnerOwner)) {
                long bonus = TradeSettings.l("ug.tycoonBonus");
                if (bonus > 0) {
                    payments.add(new Settlement.Payment(winnerOwner, bonus, "謎の大富豪の祝儀(賞金)", winnerHorseId == null ? "" : winnerHorseId));
                    e.put("bonus", Json.l(e, "bonus", 0) + bonus);
                    msgs.add("🎩 謎の大富豪が、優勝馬の馬主に祝儀 " + Money.fmt(bonus) + " を出しました");
                }
            }
            it.remove();
            // 履歴にも残す(まだ進行中なら終了時に出る)
        }
        save();
    }

    // ------------------------------------------------------------------ 表示

    /** 画面用。裏パスポートが無い人には、何も見せない(null)。 */
    public synchronized Map<String, Object> view(Scheduler sch, String uuid, long now) {
        load();
        if (!Underground.canSee(data.store, uuid)) return null;
        List<Object> hs = new ArrayList<>();
        for (int i = 0; i < Math.min(8, hist.size()); i++) hs.add(hist.get(i));
        Map<String, Object> out = Json.map("enabled", enabled(), "history", hs, "bribeCost", bribeCost(uuid), "bribeText", Money.fmt(bribeCost(uuid)), "tipCost", tipCost(uuid), "tipText", Money.fmt(tipCost(uuid)));
        if (activeNow(now)) {
            Kind k = Json.en(cur, "kind", Kind.class, Kind.RAID);
            boolean bribed = set(cur, "bribed").contains(uuid), bought = Json.obj(cur, "buyers").containsKey(uuid);
            Map<String, Object> a = Json.map("seq", Json.l(cur, "seq", 0), "kind", k.name(), "label", k.label, "icon", k.icon, "headline", k.headline, "race", Json.str(cur, "race", ""), "inst", Json.str(cur, "inst", ""),
                    "remainingMs", Math.max(0, Json.l(cur, "end", 0) - now), "bribed", bribed, "canBribe", (k == Kind.RAID || k == Kind.SEIZE || k == Kind.GANG) && !bribed,
                    "canBuyTip", k == Kind.INFORMANT && !bought, "tipBought", bought, "tip", bought ? tipFor(sch, uuid, now) : "",
                    "discountPct", k == Kind.BROKER ? TradeSettings.get("ug.brokerPct") : 0.0, "seizePct", k == Kind.SEIZE ? TradeSettings.get("ug.seizePct") : 0.0, "gangPct", k == Kind.GANG ? TradeSettings.get("ug.gangPct") : 0.0,
                    "bribeText", Money.fmt(bribeCost(uuid)), "tipText", Money.fmt(tipCost(uuid)), "bonusText", k == Kind.TYCOON ? Money.fmt(TradeSettings.l("ug.tycoonBonus")) : "", "npc", k.npc);
            if (k == Kind.ORGANIZER) a.put("host", data.world.hostState(uuid, now));
            out.put("active", a);
        }
        return out;
    }
}
