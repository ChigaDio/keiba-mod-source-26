package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.*;
import java.util.function.BiConsumer;

/**
 * 「結果だけ自動処理」レース。会場も演出もなく、通常の開催とは別のスケジュールで動く。
 * レース定義ごとに受付枠が常に1つ開いていて、開催間隔(autoIntervalMin)が経つと締め切って計算し、結果だけを知らせる。
 * 計算は通常レースと同じシミュレーター・同じ精算(賞金・成績・称号)。馬券は発売しない。
 * 出走馬が1頭もいない回は不成立(結果なし)で、次の受付枠に進む。
 */
public final class AutoRaces {
    public static final String VENUE_ID = "__auto";

    public final GameData data;
    public final Economy economy;
    /** 旧: いまは使いません(管理Webで年の長さを変えてもすぐ反映されるよう、Training.CFG.yearMs を直接使います)。 */
    public long yearMs = Training.CFG.yearMs;
    /** 結果が出たとき(オーナーごとの通知)。Minecraft 側のチャット通知用 */
    public BiConsumer<String, String> notifier = (uuid, msg) -> {};
    private final Map<String, RaceInstance> open = new LinkedHashMap<>(); // raceId -> 受付中の枠
    private final Venue virtualVenue;
    private long counter = 0;
    private final Random idRng = new Random();

    public AutoRaces(GameData data, Economy economy) {
        this.data = data; this.economy = economy;
        VenueTemplates.Template t = VenueTemplates.get("tokyo");
        if (t == null) t = VenueTemplates.all().values().iterator().next();
        this.virtualVenue = VenueTemplates.createVenue(t, VENUE_ID, "自動開催");
        this.virtualVenue.rainBias = 0.2;
    }

    // ------------------------------------------------------------------ 読み込み

    public synchronized void load(long nowMs) {
        open.clear();
        Map<String, Object> meta = data.store.getMap(Store.NS_META, "autoraces");
        if (meta != null) counter = Json.l(meta, "counter", 0);
        for (String id : data.store.ids(Store.NS_AUTO)) {
            RaceInstance inst = RaceInstance.fromMap(data.store.getMap(Store.NS_AUTO, id));
            RaceDef d = data.races.get(inst.raceId);
            if (d == null || !d.auto || open.containsKey(inst.raceId)) { data.store.delete(Store.NS_AUTO, id); continue; }
            open.put(inst.raceId, inst);
        }
    }

    private void saveMeta() { data.store.putMap(Store.NS_META, "autoraces", Json.map("counter", counter)); }
    private void save(RaceInstance inst) { data.store.putMap(Store.NS_AUTO, inst.id, inst.toMap()); }

    // ------------------------------------------------------------------ 照会

    public synchronized List<RaceInstance> openInstances() {
        List<RaceInstance> l = new ArrayList<>(open.values());
        l.sort(Comparator.comparingLong(i -> i.closeMs));
        return l;
    }

    public synchronized RaceInstance instance(String instId) {
        for (RaceInstance i : open.values()) if (i.id.equals(instId)) return i;
        return null;
    }

    public synchronized RaceInstance instanceOfRace(String raceId) { return open.get(raceId); }

    // ------------------------------------------------------------------ 登録

    /** 出走登録。成功なら null、失敗なら理由。 */
    public synchronized String register(String instId, String ownerUuid, String ownerName, Horse h, Style style, long nowMs) {
        RaceInstance inst = instance(instId);
        if (inst == null) return "その自動レースは受付していません";
        RaceDef def = data.races.get(inst.raceId);
        if (def == null) return "レース定義がありません";
        if (nowMs >= inst.closeMs) return "締め切りました。結果をお待ちください";
        if (!ownerUuid.equals(h.ownerUuid)) return "あなたの馬ではありません";
        if (!h.registeredRaceId.isEmpty()) return "すでに別のレースに登録済みです。同じ時間に走る別のレースには出せないので、先にそちらの登録を取り消してください";
        if (h.location != Location.FARM) return "牧場にいない馬は登録できません";
        String why = Eligibility.check(h, def, nowMs, Training.CFG.yearMs);
        if (why != null) return why;
        if (inst.playerEntryCount() >= def.maxField) return "定員に達しました";
        if (def.entryFee > 0 && !economy.withdraw(ownerUuid, def.entryFee)) return "登録料(" + Money.fmt(def.entryFee) + ")が足りません";
        RaceInstance.Entry e = new RaceInstance.Entry();
        e.horseId = h.id; e.ownerUuid = ownerUuid; e.ownerName = ownerName; e.style = style; e.feePaid = def.entryFee > 0;
        data.jobs.onRegister(e, h, ownerUuid, nowMs);
        inst.entries.add(e);
        h.registeredRaceId = inst.id;
        data.saveHorse(h);
        save(inst);
        data.kpi.log("race_enter", ownerUuid, ownerName, h.id, def.entryFee, def.name + " " + style.label + "(自動)", "game", nowMs);
        return null;
    }

    public synchronized String cancel(String instId, String ownerUuid, String horseId, long nowMs) {
        RaceInstance inst = instance(instId);
        if (inst == null) return "その自動レースは受付していません";
        if (nowMs >= inst.closeMs) return "締め切り後は取り消せません";
        RaceInstance.Entry e = inst.entryOf(horseId);
        if (e == null || !e.ownerUuid.equals(ownerUuid)) return "登録がありません";
        inst.entries.remove(e);
        RaceDef def = data.races.get(inst.raceId);
        if (e.feePaid && def != null) economy.deposit(ownerUuid, def.entryFee);
        data.jobs.refundRide(e);
        Horse h = data.horse(horseId);
        if (h != null) { h.registeredRaceId = ""; data.saveHorse(h); }
        save(inst);
        data.kpi.log("race_cancel", ownerUuid, e.ownerName, horseId, 0, "(自動)", "game", nowMs);
        return null;
    }

    /** 売買に出す前に、自動レースの出走登録を外せるか(締め切り前だけ)。doIt なら取り消す。外せなければ理由。 */
    public synchronized String releaseEntry(Horse h, long nowMs, boolean doIt) {
        if (!h.registeredRaceId.startsWith("auto-")) return null;
        RaceInstance inst = instance(h.registeredRaceId);
        if (inst == null || inst.entryOf(h.id) == null) {   // 古い印(もう登録されていない)
            if (doIt) { h.registeredRaceId = ""; data.saveHorse(h); }
            return null;
        }
        if (nowMs >= inst.closeMs) return "自動レースの締め切りが過ぎているため、レースが終わるまで売買できません";
        if (!doIt) return null;
        RaceDef d = data.races.get(inst.raceId);
        String err = cancel(inst.id, h.ownerUuid, h.id, nowMs);
        if (err == null) say(h.ownerUuid, "warn", "売買に出すため、「" + (d == null ? inst.raceId : d.name) + "」の出走登録を取り消しました(" + h.name + ")", nowMs);
        return err;
    }

    // ------------------------------------------------------------------ 進行

    /** 時計を進める。締め切りを過ぎた枠を計算して結果を出し、新しい枠を開く。 */
    public synchronized void tick(long nowMs) {
        for (RaceDef d : data.races.values()) {
            if (!d.auto) continue;
            RaceInstance cur = open.get(d.id);
            if (cur == null) { openNew(d, nowMs, true); continue; }
            if (nowMs >= cur.closeMs) {
                long closeAt = cur.closeMs;
                try { close(cur, d, nowMs); } finally {
                    open.remove(d.id);
                    data.store.delete(Store.NS_AUTO, cur.id);
                }
                // 次の枠は、遅れていなければ前の締切から連続して開く
                openNew(d, nowMs - closeAt < 5_000 ? closeAt : nowMs, false);
            }
        }
        // 定義が消された・自動でなくなった枠は取り消して返金
        for (Iterator<Map.Entry<String, RaceInstance>> it = open.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, RaceInstance> en = it.next();
            RaceDef d = data.races.get(en.getKey());
            if (d == null || !d.auto) { cancelAll(en.getValue(), d); data.store.delete(Store.NS_AUTO, en.getValue().id); it.remove(); }
        }
    }

    private void openNew(RaceDef d, long openMs, boolean stagger) {
        RaceInstance inst = new RaceInstance();
        inst.id = "auto-" + d.id + "-" + (++counter);
        inst.raceId = d.id; inst.venueId = VENUE_ID;
        inst.openMs = openMs; inst.stateStartMs = openMs;
        long interval = Math.max(60_000L, Math.round(d.autoIntervalMin * 60_000L));
        long len = interval;
        if (stagger) { // 起動直後は各レースの締切がバラけるように
            double f = ((d.id.hashCode() & 0x7fffffff) % 1000) / 1000.0;
            len = Math.round(interval * (0.35 + 0.65 * f));
        }
        inst.closeMs = openMs + len;
        inst.seed = new SplittableRandom(openMs ^ (counter * 0x9E3779B97F4A7C15L) ^ idRng.nextLong()).nextLong();
        inst.state = RaceInstance.State.REGISTRATION;
        open.put(d.id, inst);
        save(inst); saveMeta();
    }

    private void cancelAll(RaceInstance inst, RaceDef d) {
        for (RaceInstance.Entry e : inst.entries) {
            if (e.com) continue;
            if (e.feePaid && d != null) economy.deposit(e.ownerUuid, d.entryFee);
            data.jobs.refundRide(e);
            Horse h = data.horse(e.horseId);
            if (h != null) { h.registeredRaceId = ""; data.saveHorse(h); }
            say(e.ownerUuid, "warn", "自動レースが中止されたため、出走登録を取り消しました", System.currentTimeMillis());
        }
    }

    private void say(String uuid, String kind, String text, long nowMs) {
        if (CpuOwner.isCpu(uuid)) return;
        Notices.add(data.store, uuid, kind, text, nowMs);
        try { notifier.accept(uuid, text); } catch (RuntimeException ignored) { }
    }

    /** 締め切り: 計算して精算し、結果を保存・通知する。 */
    private void close(RaceInstance inst, RaceDef def, long nowMs) {
        Map<String, Horse> hm = new HashMap<>();
        for (Iterator<RaceInstance.Entry> it = inst.entries.iterator(); it.hasNext(); ) {
            RaceInstance.Entry e = it.next();
            Horse h = data.horse(e.horseId);
            String why = h == null ? "馬が見つかりません" : h.deceased ? "亡くなりました" : h.retired ? "引退しました" : h.isInjured(nowMs) ? "怪我をしました" : null;
            if (why != null) {
                it.remove();
                if (e.feePaid) economy.deposit(e.ownerUuid, def.entryFee);
                data.jobs.refundRide(e);
                if (h != null) { h.registeredRaceId = ""; data.saveHorse(h); }
                say(e.ownerUuid, "warn", "出走取消: " + (h == null ? e.horseId : h.name) + "(" + why + ")" + " — " + def.name, nowMs);
            } else hm.put(h.id, h);
        }
        if (inst.entries.isEmpty()) return; // 不成立
        RaceFactory.decideConditions(inst, def, virtualVenue);
        RaceFactory.closeEntries(inst, def, virtualVenue, hm, new ArrayList<>(data.cpuHorses.values()), data.dummies.values(), data.skills, nowMs, Training.CFG.yearMs);
        data.applyLiveries(inst.entrants);
        try { data.jobs.applyJockeys(inst); data.craft.apply(inst, def); } catch (RuntimeException ex) { System.err.println("[keiba] 騎手・装備の反映に失敗: " + ex); }
        for (RaceInstance.Entry e : inst.entries) if (!e.com) {
            Horse h = hm.get(e.horseId);
            if (h != null) Eligibility.onEntered(h, def);
        }
        RaceFactory.Prepared p = RaceFactory.prepare(inst, def, virtualVenue, data.skills, hm, null, nowMs, Training.CFG.yearMs, 1, 1);
        // 両親の産駒実績も更新できるよう、親馬をマップに足す
        Map<String, Horse> all = new HashMap<>(hm);
        for (Horse h : hm.values()) for (String pid : new String[]{h.sireId, h.damId}) {
            if (pid != null && !pid.isEmpty() && !all.containsKey(pid)) { Horse ph = data.horse(pid); if (ph != null) all.put(pid, ph); }
        }
        Rng rng = Rng.derive(inst.seed, 0x5E771E);
        Settlement.Report rep = Settlement.settle(p, new ArrayList<>(), all, data.titles.values(), data.crowns.values(), data.races::get, rng);
        data.jobs.splitInPlace(rep.payments, nowMs);
        { List<String> ord = new ArrayList<>(); if (p.result != null) for (int oi : p.result.order) ord.add(p.field.get(oi).id); data.jobs.settleRides(inst, ord, nowMs); }
        try { data.craft.wear(inst, nowMs); } catch (RuntimeException ex) { System.err.println("[keiba] 装備のすり減りの計算に失敗: " + ex); }
        for (Settlement.Payment pay : rep.payments) data.club.pay(economy, pay, nowMs);
        for (String hid : rep.changedHorses) { Horse h = all.get(hid); if (h != null) data.saveHorse(h); }
        // 結果レコード
        List<Object> order = new ArrayList<>();
        int n = p.field.size();
        Map<String, Long> prizeByOwner = new LinkedHashMap<>();
        for (int k = 0; k < n; k++) {
            Entrant e = p.field.get(p.result.order[k]);
            Horse h = hm.get(e.id);
            long prize = RaceFactory.prizeFor(def, k + 1);
            order.add(Json.map("rank", k + 1, "number", e.number, "gate", e.gate, "name", e.name, "owner", e.player ? e.ownerName : "CPU",
                    "horseId", e.player && h != null ? h.id : "", "player", e.player, "style", e.style.label, "time", p.inst.finishTimes[k],
                    "prize", e.player ? prize : 0, "jockey", e.jockeyName));
            if (h != null) {
                String line = "【" + def.name + "】" + h.name + " " + (k + 1) + "着/" + n + "頭" + (prize > 0 ? "  賞金 +" + Money.fmt(prize) : "");
                say(h.ownerUuid, k == 0 ? "result" : "info", line, nowMs);
                if (k == 0) for (Titles.Award a : rep.awardsByHorse.getOrDefault(h.id, List.of())) say(h.ownerUuid, "result", "称号獲得: " + a.text, nowMs);
            }
        }
        for (String msg : rep.messages) { /* 怪我などは馬ごとに個別通知 */ }
        for (Map.Entry<String, List<Titles.Award>> aw : rep.awardsByHorse.entrySet()) { /* 称号は上で通知済み */ }
        for (String hid : rep.changedHorses) {
            Horse h = hm.get(hid);
            if (h != null && h.isInjured(nowMs)) say(h.ownerUuid, "warn", h.name + "はレース後に脚部不安が出て療養中です(獣医で回復が早まります)", nowMs);
        }
        Map<String, Object> rec = Json.map("id", inst.id, "raceId", def.id, "name", def.name, "grade", def.grade.name(), "gradeLabel", def.grade.label,
                "surface", def.surface.name(), "distance", def.distance, "weather", inst.weather.name(), "ground", inst.ground.name(),
                "closeMs", nowMs, "field", n, "order", order, "headline", p.paper.headline, "pace", p.result.paceLabel());
        data.store.putMap(Store.NS_AUTO_RESULTS, inst.id, rec);
        pruneResults();
        data.kpi.recordRace(p, rep, null, true, nowMs);
        data.records.onSettled(p, all, rep, null, nowMs, true);
    }

    private static int KEEP_RESULTS() { return TradeSettings.i("keep.raceResults"); }

    private void pruneResults() {
        List<String> ids = new ArrayList<>(data.store.ids(Store.NS_AUTO_RESULTS));
        if (ids.size() <= KEEP_RESULTS()) return;
        List<Map<String, Object>> all = new ArrayList<>();
        for (String id : ids) { Map<String, Object> m = data.store.getMap(Store.NS_AUTO_RESULTS, id); if (m != null) all.add(m); }
        all.sort(Comparator.comparingLong((Map<String, Object> m) -> Json.l(m, "closeMs", 0)));
        for (int i = 0; i < all.size() - KEEP_RESULTS(); i++) data.store.delete(Store.NS_AUTO_RESULTS, Json.str(all.get(i), "id", ""));
    }

    /** 新しい順の結果。ownerUuid が空でなければ、そのプレイヤーの馬が出走した回だけ。 */
    public List<Map<String, Object>> results(String ownerUuid, int limit) {
        List<Map<String, Object>> all = new ArrayList<>();
        for (String id : data.store.ids(Store.NS_AUTO_RESULTS)) {
            Map<String, Object> m = data.store.getMap(Store.NS_AUTO_RESULTS, id);
            if (m == null) continue;
            if (ownerUuid != null && !ownerUuid.isEmpty()) {
                boolean mine = false;
                for (Object o : Json.list(m, "order")) {
                    @SuppressWarnings("unchecked") Map<String, Object> r = (Map<String, Object>) o;
                    String hid = Json.str(r, "horseId", "");
                    if (!hid.isEmpty()) { Horse h = data.horse(hid); if (h != null && ownerUuid.equals(h.ownerUuid)) { mine = true; break; } }
                }
                if (!mine) continue;
            }
            all.add(m);
        }
        all.sort((a, b) -> Long.compare(Json.l(b, "closeMs", 0), Json.l(a, "closeMs", 0)));
        return all.subList(0, Math.min(limit, all.size()));
    }
}
