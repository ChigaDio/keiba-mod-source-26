package com.keiba.core;

import com.keiba.core.RaceInstance.State;

import java.util.*;

/**
 * 開催スケジューラ。競馬場ごとにローテーション(レースIDの輪)を順番に開催する。
 * 実世界の曜日には依存せず、時計(ms)だけで進む。Minecraft 側は tick(now) を呼び、フックで演出する。
 * 1競馬場につき「走路を使う」レースは同時に1つ。次レースの出走登録は前のレースが走路を使っている間も受け付ける。
 */
public final class Scheduler {

    /** 各段階の長さ(ms)。管理画面から変更可能。 */
    public static final class Timing {
        public long registration = 8 * 60_000L, prep = 2 * 60_000L, transfer = 2 * 60_000L, stable = 60_000L,
                paddock = 10 * 60_000L, gate = 60_000L, result = 60_000L, back = 2 * 60_000L;
        /** レース段階の長さの余白(レース時間+これ) */
        public long racingPadding = 8_000L;
        /** 前レースが DONE になってから、次の受付が始まるまでの間隔(待機が必要な場合のみ) */
        public long intermission = 0L;

        public long of(State s, RaceInstance inst) {
            switch (s) {
                case REGISTRATION: return inst != null && inst.closeMs > 0 && !inst.slotId.isEmpty() ? Math.max(0, inst.closeMs - inst.stateStartMs) : registration; case PREP: return prep; case TRANSFER: return transfer;
                case STABLE: return stable; case PADDOCK: return paddock; case GATE: return gate;
                case RACING: {
                    double t = 0;
                    for (double x : inst.finishTimes) t = Math.max(t, x);
                    return (long) (t * 1000) + racingPadding;
                }
                case RESULT: return result; case RETURN: return back; default: return 0;
            }
        }
    }

    public interface Hooks {
        /** 状態が変わった。prepared は PREP 以降で non-null。 */
        void stateChanged(RaceInstance inst, RaceFactory.Prepared prepared, State from);
        void settled(RaceInstance inst, RaceFactory.Prepared prepared, Settlement.Report report);
        void notifyPlayer(String playerId, String message);
    }

    public static final Hooks NO_HOOKS = new Hooks() {
        public void stateChanged(RaceInstance i, RaceFactory.Prepared p, State f) {}
        public void settled(RaceInstance i, RaceFactory.Prepared p, Settlement.Report r) {}
        public void notifyPlayer(String id, String m) {}
    };

    public final GameData data;
    public final Economy economy;
    public final Timing timing = new Timing();
    public Hooks hooks = NO_HOOKS;
    public long yearMs = Training.CFG.yearMs;
    public int forecastSims = 200;
    public long publicMoneyPerType = 300_000;
    public long maxBetPerTicket = 1_000_000;
    /** プレイヤー馬が1頭もいなくても(COMだけで)開催するか */
    public boolean runWithoutPlayers = true;
    /** 競馬場ごとに、先まで出走登録を受け付けるレース数(受付中+予定)。1なら従来どおり直近の1レースだけ。 */
    public int lookAhead = 3;
    /** 1レースあたりの出走登録の上限(定員を超えた分は締切時に抽選で絞る。これは荒らし対策の天井)。 */
    public int entryHardCap = 120;
    /** 賞金や配当などの払い出し先。nullなら economy に入金 */
    public final Map<String, RaceInstance> instances = new LinkedHashMap<>();
    private final Map<String, RaceFactory.Prepared> prepared = new HashMap<>();
    private final Map<String, List<Betting.Ticket>> tickets = new HashMap<>();
    private final Map<String, Integer> cursors = new HashMap<>();
    private long counter = 0;
    /** 管理者が飛ばした受付(走路待ち・開催枠待ちを無視して進める) */
    private final Set<String> forced = new HashSet<>();
    private final Random idRng = new Random();
    /**
     * true なら、受付終了時の重い準備(結果シミュレーション+予想シミュレーション約200回)を
     * 別スレッドで行い、完了するまで受付中のまま待つ(メインスレッドを止めない)。
     * 結果は同期版と完全に同じ(シードが同じ)。既定は false(テスト・単体利用では従来どおり同期)。
     */
    public volatile boolean asyncPrepare = false;
    private final Map<String, java.util.concurrent.CompletableFuture<RaceFactory.Prepared>> pending = new HashMap<>();
    private volatile java.util.concurrent.ExecutorService prepExec;

    private java.util.concurrent.ExecutorService prepExec() {
        java.util.concurrent.ExecutorService e = prepExec;
        if (e == null) {
            synchronized (this) {
                if (prepExec == null) prepExec = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                    Thread t = new Thread(r, "keiba-race-prep"); t.setDaemon(true); t.setPriority(Thread.NORM_PRIORITY - 1); return t; });
                e = prepExec;
            }
        }
        return e;
    }
    /** 準備中(受付終了済み)のレースか。 */
    public synchronized boolean isPreparing(String instId) { return pending.containsKey(instId); }
    /** 出走受付が開いている(まだ締め切って出走表を作っていない)レースか。 */
    /** レースが結果発表の段階に入ったとき(闇市の「話しかけた回数」のリセットなどに使う)。 */
    public java.util.function.Consumer<RaceInstance> onResultStage;

    public synchronized boolean registrationOpen(String instId) {
        RaceInstance i = instances.get(instId);
        return i != null && i.state == State.REGISTRATION && !pending.containsKey(instId);
    }

    /**
     * その馬が、出走表が確定した(受付を締め切った)レースに入っているか。
     * レースの結果は受付の締め切りのときに決まるので、確定したあとは能力・調子・疲れを変えても、そのレースには効かない。
     */
    public synchronized boolean horseLocked(String horseId) {
        for (RaceInstance i : entriesOfHorse(horseId)) if (i.state != State.REGISTRATION || pending.containsKey(i.id)) return true;
        return false;
    }

    /** その馬が登録している、受付中のレース。 */
    public synchronized List<RaceInstance> openEntriesOfHorse(String horseId) {
        List<RaceInstance> l = new ArrayList<>();
        for (RaceInstance i : entriesOfHorse(horseId)) if (i.state == State.REGISTRATION && !pending.containsKey(i.id)) l.add(i);
        return l;
    }

    /** コンピューター馬主(cpu:)には通知しない。 */
    private void tellPlayer(String id, String m) {
        if (Viewers.isViewer(id)) { Notices.add(data.store, id, "result", m, System.currentTimeMillis()); return; }   // 視聴者はWebのお知らせだけ
        if (!CpuOwner.isCpu(id)) hooks.notifyPlayer(id, m);
    }

    public Scheduler(GameData data, Economy economy) { this.data = data; this.economy = economy; }

    // ------------------------------------------------------------------ 読み込み

    @SuppressWarnings("unchecked")
    public synchronized void load(long nowMs) {
        instances.clear(); prepared.clear(); tickets.clear(); cursors.clear(); pending.clear();
        Map<String, Object> meta = data.store.getMap(Store.NS_META, "scheduler");
        if (meta != null) {
            counter = Json.l(meta, "counter", 0);
            Map<String, Object> cur = Json.obj(meta, "cursors");
            for (Map.Entry<String, Object> e : cur.entrySet()) cursors.put(e.getKey(), ((Number) e.getValue()).intValue());
        }
        for (String id : data.store.ids(Store.NS_TICKETS)) {
            Betting.Ticket t = Betting.Ticket.fromMap(data.store.getMap(Store.NS_TICKETS, id));
            tickets.computeIfAbsent(t.raceInstanceId, k -> new ArrayList<>()).add(t);
        }
        for (String id : data.store.ids(Store.NS_INSTANCES)) {
            RaceInstance inst = RaceInstance.fromMap(data.store.getMap(Store.NS_INSTANCES, id));
            if (inst.state == State.DONE) continue;
            instances.put(inst.id, inst);
            if (inst.state.ordinal() >= State.PREP.ordinal() && !inst.entrants.isEmpty()) rebuild(inst, nowMs);
        }
    }

    private void saveMeta() {
        Map<String, Object> cur = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : cursors.entrySet()) cur.put(e.getKey(), e.getValue());
        data.store.putMap(Store.NS_META, "scheduler", Json.map("counter", counter, "cursors", cur));
    }

    private void save(RaceInstance inst) { data.store.putMap(Store.NS_INSTANCES, inst.id, inst.toMap()); }

    /** 保存済みの出走表から結果・オッズ等を作り直す(再起動後・リプレイ用)。決定的。 */
    public synchronized RaceFactory.Prepared rebuild(RaceInstance inst, long nowMs) {
        RaceDef def = data.races.get(inst.raceId);
        Venue venue = data.venues.get(inst.venueId);
        if (def == null || venue == null) return null;
        Map<String, Horse> hm = horseMap(inst);
        List<Betting.Ticket> ts = tickets.computeIfAbsent(inst.id, k -> new ArrayList<>());
        RaceFactory.Prepared p = RaceFactory.prepare(inst, def, venue, data.skills, hm, ts, nowMs, yearMs, forecastSims, publicMoneyPerType);
        prepared.put(inst.id, p);
        return p;
    }

    /** 終了済みレースの再現(リプレイ用)。出走表と seed さえあれば同じ結果になる。 */
    public RaceFactory.Prepared replayOf(RaceInstance inst, long nowMs) {
        RaceDef def = data.races.get(inst.raceId);
        Venue venue = data.venues.get(inst.venueId);
        if (def == null || venue == null) return null;
        return RaceFactory.prepare(inst, def, venue, data.skills, horseMap(inst), null, nowMs, yearMs, 1, 1);
    }

    private Map<String, Horse> horseMap(RaceInstance inst) {
        Map<String, Horse> hm = new HashMap<>();
        for (RaceInstance.Entry e : inst.entries) {
            if (e.com) continue;
            Horse h = data.horse(e.horseId);
            if (h != null) hm.put(h.id, h);
        }
        // 産駒の実績を親馬へ反映できるよう、親もマップに入れる(出走馬としては扱われない)
        for (Horse h : new ArrayList<>(hm.values())) for (String pid : new String[]{h.sireId, h.damId}) {
            if (pid != null && !pid.isEmpty() && !hm.containsKey(pid)) { Horse ph = data.horse(pid); if (ph != null) hm.put(pid, ph); }
        }
        return hm;
    }

    // ------------------------------------------------------------------ 照会

    public synchronized RaceFactory.Prepared prepared(String instId) { return prepared.get(instId); }
    public synchronized RaceInstance instance(String id) { return instances.get(id); }
    public synchronized List<RaceInstance> activeOf(String venueId) {
        List<RaceInstance> l = new ArrayList<>();
        for (RaceInstance i : instances.values()) if (i.venueId.equals(venueId)) l.add(i);
        l.sort(Comparator.comparingLong(i -> i.openMs));
        return l;
    }
    public synchronized List<RaceInstance> all() { return new ArrayList<>(instances.values()); }
    public synchronized List<Betting.Ticket> ticketsOf(String instId) { return new ArrayList<>(tickets.getOrDefault(instId, List.of())); }

    /** この状態の残り時間(ms)。 */
    public long remaining(RaceInstance inst, long nowMs) {
        if (inst.state == State.REGISTRATION) return Math.max(0, estimate(inst, nowMs)[0] - nowMs);   // 順番待ちの受付も、見積もりの締切までを数える
        return Math.max(0, inst.stateStartMs + timing.of(inst.state, inst) - nowMs);
    }

    /** 受付キューでの順番(0=いま受付している先頭、1以上=順番待ち)。開催枠や受付中でないレースは -1。 */
    public synchronized int queuePos(RaceInstance inst) {
        if (inst.state != State.REGISTRATION || !inst.slotId.isEmpty()) return -1;
        int k = 0;
        for (RaceInstance i : instances.values()) {
            if (i == inst || !i.venueId.equals(inst.venueId) || i.state != State.REGISTRATION || !i.slotId.isEmpty()) continue;
            if (i.openMs < inst.openMs || (i.openMs == inst.openMs && i.seq < inst.seq)) k++;
        }
        return k;
    }

    public synchronized int cursorOf(String venueId) { return cursors.getOrDefault(venueId, 0); }
    public synchronized void setCursor(String venueId, int c) { cursors.put(venueId, c); saveMeta(); }

    // ------------------------------------------------------------------ 登録

    /** 出走登録。成功なら null、失敗なら理由。 */
    public synchronized String register(String instId, String ownerUuid, String ownerName, Horse h, Enums.Style style, long nowMs) {
        RaceInstance inst = instances.get(instId);
        if (inst == null) return "そのレースは存在しません";
        if (inst.state != State.REGISTRATION || pending.containsKey(instId)) return "出走登録は終了しました";
        RaceDef def = data.races.get(inst.raceId);
        if (def == null) return "レース定義がありません";
        if (!ownerUuid.equals(h.ownerUuid)) return "あなたの馬ではありません";
        EventSlot slot = slotOf(inst);
        if (slot != null && !slot.canEnter(ownerName)) return "この開催は招待制です(招待された人の馬だけ出走できます)";
        if (inst.entryOf(h.id) != null) return "すでにこのレースに登録済みです";
        if (h.registeredRaceId.startsWith("auto-")) return "自動開催のレースに登録済みです";
        // 先のレースへの登録は、いま別のレースに出ている馬でもできる(締切時に出走できる状態か確認し、だめなら取り消して返金)
        if (h.location != Enums.Location.FARM && livePhase(h.id) == null) return "牧場にいない馬は登録できません";
        String why = Eligibility.check(h, def, nowMs, yearMs);
        if (why != null) return why;
        if (inst.playerEntryCount() >= entryHardCap) return "このレースの登録が多すぎます";
        if (def.entryFee > 0 && !economy.withdraw(ownerUuid, def.entryFee)) return "登録料(" + Money.fmt(def.entryFee) + ")が足りません";
        RaceInstance.Entry e = new RaceInstance.Entry();
        e.horseId = h.id; e.ownerUuid = ownerUuid; e.ownerName = ownerName; e.style = style; e.feePaid = def.entryFee > 0;
        inst.entries.add(e);
        syncReg(h);
        data.saveHorse(h);
        save(inst);
        data.kpi.log("race_enter", ownerUuid, ownerName, h.id, def.entryFee, def.name + " " + style.label, "game", nowMs);
        return null;
    }

    /** その馬が、いま走路を使う段階(PREP〜RACING)で出ているレース。なければ null。 */
    public RaceInstance livePhase(String horseId) {
        for (RaceInstance i : instances.values())
            if (i.state.ordinal() >= State.PREP.ordinal() && i.state.ordinal() <= State.RETURN.ordinal() && i.entryOf(horseId) != null) return i;
        return null;
    }

    /** 馬の registeredRaceId を、まだ終わっていない登録のうち一番早いレースに合わせる(自動開催の登録は触らない)。 */
    private void syncReg(Horse h) {
        if (h.registeredRaceId.startsWith("auto-")) return;
        RaceInstance best = null;
        for (RaceInstance i : instances.values()) {
            if (i.state == State.DONE || i.state.ordinal() >= State.RESULT.ordinal() || i.entryOf(h.id) == null) continue;
            if (best == null || i.openMs < best.openMs || (i.openMs == best.openMs && i.seq < best.seq)) best = i;
        }
        h.registeredRaceId = best == null ? "" : best.id;
    }

    /** この馬が登録しているレース(未終了)の一覧。 */
    public synchronized List<RaceInstance> entriesOfHorse(String horseId) {
        List<RaceInstance> l = new ArrayList<>();
        for (RaceInstance i : instances.values()) if (i.state != State.DONE && i.state.ordinal() < State.RESULT.ordinal() && i.entryOf(horseId) != null) l.add(i);
        l.sort(Comparator.comparingLong((RaceInstance i) -> i.openMs).thenComparingLong(i -> i.seq));
        return l;
    }

    public synchronized String cancel(String instId, String ownerUuid, String horseId) {
        RaceInstance inst = instances.get(instId);
        if (inst == null) return "そのレースは存在しません";
        if (inst.state != State.REGISTRATION || pending.containsKey(instId)) return "登録の取り消しは受付中のみ可能です";
        RaceInstance.Entry e = inst.entryOf(horseId);
        if (e == null || !e.ownerUuid.equals(ownerUuid)) return "登録がありません";
        inst.entries.remove(e);
        RaceDef def = data.races.get(inst.raceId);
        if (e.feePaid && def != null) economy.deposit(ownerUuid, def.entryFee);
        Horse h = data.horse(horseId);
        if (h != null) { syncReg(h); data.saveHorse(h); }
        save(inst);
        data.kpi.log("race_cancel", ownerUuid, e.ownerName, horseId, 0, "", "game", System.currentTimeMillis());
        return null;
    }

    // ------------------------------------------------------------------ 馬券

    /** いま馬券を売っているか(発売開始の遅れ・締切の前倒しの設定も反映)。 */
    public boolean bettingOpen(RaceInstance inst, long nowMs) {
        if (!bettingPhase(inst.state) && inst.state != State.GATE) return false;
        long[] t = estimate(inst, nowMs);
        return nowMs >= t[5] && nowMs < t[1];
    }

    private static boolean bettingPhase(State s) { return s == State.PREP || s == State.TRANSFER || s == State.STABLE || s == State.PADDOCK; }

    public static boolean bettingOpen(State s) { return s == State.PREP || s == State.TRANSFER || s == State.STABLE || s == State.PADDOCK; }

    /** 馬券購入。成功なら null、失敗なら理由。 */
    public synchronized String buy(String instId, String playerId, String playerName, Enums.BetType type, int[] picks, long amount, long nowMs) {
        RaceInstance inst = instances.get(instId);
        RaceFactory.Prepared p = prepared.get(instId);
        if (inst == null || p == null || !bettingOpen(inst, nowMs)) return "このレースの馬券は発売していません";
        String err = Betting.validate(type, picks, p.field.size());
        if (err != null) return err;
        if (amount < Betting.unit() || amount % Betting.unit() != 0) return "購入金額は" + Money.fmt(Betting.unit()) + "単位です";
        if (amount > maxBetPerTicket) return "1枚あたりの上限は" + Money.fmt(maxBetPerTicket) + "です";
        if (Viewers.isViewer(playerId) && amount > TradeSettings.l("viewer.maxBet")) return "視聴者の1枚あたりの上限は" + Money.fmt(TradeSettings.l("viewer.maxBet")) + "です";
        if (!economy.withdraw(playerId, amount)) return "所持金が足りません";
        Betting.Ticket t = new Betting.Ticket();
        t.id = inst.id + "-" + (++counter) + "-" + Integer.toHexString(idRng.nextInt());
        t.playerId = playerId; t.playerName = playerName; t.raceInstanceId = inst.id; t.type = type;
        t.picks = picks.clone(); t.amount = amount; t.createdMs = nowMs;
        tickets.computeIfAbsent(inst.id, k -> new ArrayList<>()).add(t);
        p.pool.add(type, t.picks, amount);
        data.store.putMap(Store.NS_TICKETS, t.id, t.toMap());
        saveMeta();
        data.kpi.log("bet", playerId, playerName, inst.id, amount, t.label(), "game", nowMs);
        RaceDef bd = data.races.get(inst.raceId);
        data.records.onBuy(t, bd == null ? "" : bd.name);
        try { data.badges.onBet(t, bd != null && bd.grade == Enums.Grade.G1, nowMs); } catch (RuntimeException ex) { /* バッジの失敗で馬券を止めない */ }
        return null;
    }

    // ------------------------------------------------------------------ 進行

    /** 時計を進める。定期的(例: 1秒ごと)に呼ぶ。 */
    /** 管理画面で変えた進行の設定を取り込む(既定値のままの項目は、設定ファイルの値を残す)。 */
    public void applySettings() {
        Timing t = timing;
        if (TradeSettings.isSet("race.registrationSec")) t.registration = TradeSettings.l("race.registrationSec") * 1000L;
        if (TradeSettings.isSet("race.prepSec")) t.prep = TradeSettings.l("race.prepSec") * 1000L;
        if (TradeSettings.isSet("race.transferSec")) t.transfer = TradeSettings.l("race.transferSec") * 1000L;
        if (TradeSettings.isSet("race.stableSec")) t.stable = TradeSettings.l("race.stableSec") * 1000L;
        if (TradeSettings.isSet("race.paddockSec")) t.paddock = TradeSettings.l("race.paddockSec") * 1000L;
        if (TradeSettings.isSet("race.gateSec")) t.gate = TradeSettings.l("race.gateSec") * 1000L;
        if (TradeSettings.isSet("race.resultSec")) t.result = TradeSettings.l("race.resultSec") * 1000L;
        if (TradeSettings.isSet("race.backSec")) t.back = TradeSettings.l("race.backSec") * 1000L;
        if (TradeSettings.isSet("race.racingPaddingSec")) t.racingPadding = TradeSettings.l("race.racingPaddingSec") * 1000L;
        if (TradeSettings.isSet("race.intermissionSec")) t.intermission = TradeSettings.l("race.intermissionSec") * 1000L;
        if (TradeSettings.isSet("race.lookAhead")) lookAhead = TradeSettings.i("race.lookAhead");
        if (TradeSettings.isSet("race.entryHardCap")) entryHardCap = TradeSettings.i("race.entryHardCap");
        if (TradeSettings.isSet("bet.maxPerTicket")) maxBetPerTicket = TradeSettings.l("bet.maxPerTicket");
        Training.applySettings();
        Breeding.applySettings();
        Lifecycle.applySettings();
    }

    public synchronized void tick(long nowMs) {
        applySettings();
        openSlots(nowMs);
        for (Venue v : data.venues.values()) {
            if (!v.enabled || v.rotation.isEmpty()) continue;
            ensureUpcoming(v, nowMs);
        }
        List<RaceInstance> list = new ArrayList<>(instances.values());
        list.sort(Comparator.comparingLong(i -> i.openMs));
        for (RaceInstance inst : list) advance(inst, nowMs);
        // 完了したものを掃除
        instances.values().removeIf(i -> i.state == State.DONE);
    }

    /** 開催枠(競馬の日・ダービーなど)の出走登録を、開始の leadMin 分前に開く。 */
    private void openSlots(long nowMs) {
        for (EventSlot s : data.slots.values()) {
            if (!s.enabled) continue;
            long t = s.nextStart(nowMs);
            if (t < 0 || t - s.leadMin * 60_000L > nowMs || s.lastOpenedFor == t) continue;
            Venue v = data.venues.get(s.venueId);
            RaceDef def = data.races.get(s.raceId);
            if (v == null || !v.enabled || def == null) continue;
            s.lastOpenedFor = t;
            data.saveSlot(s);
            RaceInstance inst = new RaceInstance();
            inst.id = v.id + "-" + (++counter);
            inst.raceId = def.id; inst.venueId = v.id; inst.slotId = s.id; inst.closeMs = t;
            inst.openMs = nowMs; inst.stateStartMs = nowMs;
            inst.seed = new SplittableRandom(nowMs ^ (counter * 0x9E3779B97F4A7C15L) ^ idRng.nextLong()).nextLong();
            inst.state = State.REGISTRATION;
            instances.put(inst.id, inst);
            save(inst); saveMeta();
            data.news.add("event", "【" + s.name + "】の出走登録が始まりました(" + def.name + "・" + v.name + (s.invite.isEmpty() ? "" : "・招待制") + ")", "race:" + inst.id, nowMs);
            hooks.stateChanged(inst, null, State.REGISTRATION);
        }
    }

    /** 同じ競馬場で、開始が近い開催枠のレースがあるか(通常レースは受付を締めずに待つ)。 */
    private boolean slotImminent(RaceInstance self, long nowMs) {
        if (!self.slotId.isEmpty()) return false;
        for (RaceInstance i : instances.values())
            if (i != self && i.venueId.equals(self.venueId) && !i.slotId.isEmpty() && i.state == State.REGISTRATION && i.closeMs - nowMs < 15 * 60_000L) return true;
        return false;
    }

    public synchronized EventSlot slotOf(RaceInstance inst) { return inst == null || inst.slotId.isEmpty() ? null : data.slots.get(inst.slotId); }

    /** 競馬場に受付中のレースが無ければ、ローテーションの次を開く(受付中の枠は常に1つ。開催枠のレースは数えない)。 */
    private void ensureUpcoming(Venue v, long nowMs) {
        int n = v.rotation.size();
        for (int guard = 0; guard < 8; guard++) {
            int waiting = 0;
            for (RaceInstance i : instances.values()) if (i.venueId.equals(v.id) && i.state == State.REGISTRATION && i.slotId.isEmpty()) waiting++;
            if (waiting >= Math.max(1, lookAhead)) return;
            int cur = cursors.getOrDefault(v.id, 0);
            RaceDef def = null;
            for (int k = 0; k < n; k++) {
                int idx = (cur + k) % n;
                RaceDef d = data.races.get(v.rotation.get(idx));
                if (d != null) { def = d; cur = idx + 1; break; }
            }
            if (def == null) return;
            cursors.put(v.id, cur % n);
            RaceInstance inst = new RaceInstance();
            inst.id = v.id + "-" + (++counter);
            inst.seq = counter;
            inst.raceId = def.id; inst.venueId = v.id;
            inst.openMs = nowMs; inst.stateStartMs = nowMs;
            inst.seed = new SplittableRandom(nowMs ^ (counter * 0x9E3779B97F4A7C15L) ^ idRng.nextLong()).nextLong();
            inst.state = State.REGISTRATION;
            instances.put(inst.id, inst);
            save(inst); saveMeta();
            hooks.stateChanged(inst, null, State.REGISTRATION);
        }
    }

    /** 同じ競馬場の通常レースの受付キューで、先頭か(先頭だけが受付の時計を進める。後ろは順番待ち)。 */
    private boolean isHead(RaceInstance inst) {
        if (!inst.slotId.isEmpty()) return true;
        for (RaceInstance i : instances.values()) {
            if (i == inst || !i.venueId.equals(inst.venueId) || i.state != State.REGISTRATION || !i.slotId.isEmpty()) continue;
            if (i.openMs < inst.openMs || (i.openMs == inst.openMs && i.seq < inst.seq)) return false;
        }
        return true;
    }

    /** 先頭が受付を終えたら、次のレースの受付の時計が始まる。 */
    private void promoteHead(String venueId, long atMs) {
        RaceInstance best = null;
        for (RaceInstance i : instances.values()) {
            if (!i.venueId.equals(venueId) || i.state != State.REGISTRATION || !i.slotId.isEmpty()) continue;
            if (best == null || i.openMs < best.openMs || (i.openMs == best.openMs && i.seq < best.seq)) best = i;
        }
        if (best != null) { best.stateStartMs = atMs; save(best); }
    }

    // ------------------------------------------------------------------ 時刻の見積もり(画面表示用。だいたいの予想)

    /** レース(RACING段階)のおおよその長さ(ms)。距離から見積もる。 */
    public long estRaceMs(RaceDef def) {
        return (long) (def.distance / 16.0 * RaceResult.timeScale() * 1000) + timing.racingPadding;
    }

    private long occupancyMs(RaceDef def) {
        return timing.prep + timing.transfer + timing.stable + timing.paddock + timing.gate + estRaceMs(def) + timing.result;
    }

    /** 見積もり。[0]=出走登録の締切(=馬券の発売開始) [1]=馬券の締切 [2]=発走 [3]=ゴール(予想) [4]=結果発表の終わり [5]=馬券の発売開始(設定で準備の開始より遅らせられる)。実時間(ms)。 */
    public synchronized long[] estimate(RaceInstance inst, long nowMs) {
        RaceDef def = data.races.get(inst.raceId);
        long entryClose;
        if (inst.state == State.REGISTRATION) {
            if (!inst.slotId.isEmpty() && inst.closeMs > 0) entryClose = inst.closeMs;
            else {
                // 同じ競馬場の通常レースを、受付の順に並べて積み上げる
                List<RaceInstance> q = new ArrayList<>();
                for (RaceInstance i : instances.values()) if (i.venueId.equals(inst.venueId) && i.state == State.REGISTRATION && i.slotId.isEmpty()) q.add(i);
                q.sort(Comparator.comparingLong((RaceInstance i) -> i.openMs).thenComparingLong(i -> i.seq));
                long free = 0;
                for (RaceInstance i : instances.values()) {
                    if (!i.venueId.equals(inst.venueId) || i.state.ordinal() < State.PREP.ordinal() || i.state.ordinal() > State.RESULT.ordinal()) continue;
                    long[] t = estimate(i, nowMs);
                    free = Math.max(free, t[4]);
                }
                long close = 0;
                for (int k = 0; k < q.size(); k++) {
                    RaceInstance i = q.get(k);
                    if (k == 0) close = Math.max(i.stateStartMs + timing.registration, free);
                    else close = close + Math.max(timing.registration, occupancyMs(data.races.get(q.get(k - 1).raceId)));
                    if (i == inst) break;
                }
                entryClose = Math.max(close, nowMs);
            }
        } else if (inst.state == State.PREP) entryClose = inst.stateStartMs;
        else {
            long t = inst.stateStartMs;
            State s = inst.state;
            // PREP の開始時刻に戻して積み直す
            long back = 0;
            for (State x = State.PREP; x.ordinal() < s.ordinal(); x = next(x)) back += timing.of(x, inst);
            entryClose = t - back;
        }
        long start = entryClose + timing.prep + timing.transfer + timing.stable + timing.paddock + timing.gate;
        long betOpen = entryClose + Math.max(0, TradeSettings.l("race.betOpenDelaySec")) * 1000L;
        long lead = TradeSettings.l("race.betCloseLeadSec") * 1000L;
        long betClose = Math.max(betOpen, start - (lead > 0 ? lead : timing.gate));
        long racing = (inst.state.ordinal() >= State.PREP.ordinal() && inst.finishTimes.length > 0) ? timing.of(State.RACING, inst) : (def == null ? 120_000L : estRaceMs(def));
        long end = start + racing;
        return new long[]{entryClose, betClose, start, end, end + timing.result, betOpen};
    }

    private boolean trackBusy(RaceInstance self) {
        for (RaceInstance i : instances.values()) {
            if (i == self || !i.venueId.equals(self.venueId)) continue;
            if (i.state.ordinal() >= State.PREP.ordinal() && i.state.ordinal() <= State.RESULT.ordinal()) return true;
        }
        return false;
    }

    private void advance(RaceInstance inst, long nowMs) {
        int guard = 0;
        while (inst.state != State.DONE && guard++ < 12) {
            if (inst.state == State.REGISTRATION && !isHead(inst)) return;   // 順番待ち(先のレースの受付)
            long dur = timing.of(inst.state, inst);
            if (nowMs < inst.stateStartMs + dur) return;
            if (inst.state == State.REGISTRATION && !forced.contains(inst.id) && (trackBusy(inst) || slotImminent(inst, nowMs))) return; // 走路が空くまで(または開催枠が近いあいだ)受付継続
            long at = inst.stateStartMs + dur; // 理論上の切り替え時刻(遅れても連続して進める)
            if (inst.state == State.REGISTRATION && nowMs > at && !forced.contains(inst.id)) at = nowMs;   // 管理者の飛ばしでは、続きの段階も一緒に飛ばすので時刻をずらさない
            if (inst.state == State.REGISTRATION) forced.remove(inst.id);
            State before = inst.state;
            enter(inst, next(inst.state), at, nowMs);
            if (inst.state == before) return; // 準備中などで進めなかった
        }
    }

    private static State next(State s) { return State.values()[s.ordinal() + 1]; }

    /**
     * 管理用: いまの段階から、指定した段階まで一気に進める(受付・パドックなどの待ち時間を飛ばす)。
     * 戻り値は、できなかった理由。成功なら null。進める先は RACING(発走)まで。実際の切り替えは次の tick で連続して起きる。
     */
    public synchronized String skipTo(RaceInstance inst, State target, long nowMs) {
        if (inst == null) return "レースがありません";
        if (target.ordinal() > State.DONE.ordinal() || target.ordinal() < State.PREP.ordinal()) return "その段階へは飛ばせません";
        if (inst.state.ordinal() >= target.ordinal()) return "もう「" + inst.state.label + "」か、それ以降です";
        if (target.ordinal() > State.RACING.ordinal() && inst.state.ordinal() < State.GATE.ordinal()) return "レースが始まる前から、結果以降へは飛ばせません(先に発走へ飛ばしてください)";
        if (inst.state == State.REGISTRATION) {
            if (!isHead(inst)) {
                // 順番待ちの受付は、先頭に繰り上げる(管理者が指定したので)
                long min = Long.MAX_VALUE;
                for (RaceInstance i : instances.values()) if (i != inst && i.venueId.equals(inst.venueId) && i.state == State.REGISTRATION && i.slotId.isEmpty()) min = Math.min(min, i.openMs);
                if (min != Long.MAX_VALUE) { inst.openMs = min - 1; inst.seq = 0; }
            }
            if (trackBusy(inst)) return "前のレースがまだ走路を使っています(走路が空いてから)";
            forced.add(inst.id);
        }
        // 「目標の段階の開始」が、いまの1ms前になるように逆算する。受付が開催枠の締切で決まるものは、締切の方を前倒しする。
        long rest = 0;
        for (int k = inst.state.ordinal() + (inst.state == State.REGISTRATION ? 1 : 0); k < target.ordinal(); k++) rest += timing.of(State.values()[k], inst);
        if (inst.state == State.REGISTRATION && !inst.slotId.isEmpty()) {
            long x = nowMs - rest - 1;
            inst.closeMs = x;
            inst.stateStartMs = Math.min(inst.stateStartMs, x);
        } else {
            long sum = 0;
            for (int k = inst.state.ordinal(); k < target.ordinal(); k++) sum += timing.of(State.values()[k], inst);
            inst.stateStartMs = nowMs - sum - 1;
        }
        save(inst);
        return null;
    }

    /** 管理用: 次の段階へ1つ進める。できなかった理由、成功なら null。 */
    public synchronized String skipNext(RaceInstance inst, long nowMs) {
        if (inst == null) return "レースがありません";
        if (inst.state == State.DONE) return "もう終了しています";
        if (inst.state == State.REGISTRATION) return skipTo(inst, State.PREP, nowMs);
        return skipTo(inst, State.values()[inst.state.ordinal() + 1], nowMs);
    }

    /**
     * 管理用: 競馬場でレースを今すぐ開催する(受付を開く)。raceId が空なら、その競馬場のローテーションの次のレース。
     * 受付は先頭に入るので、受付を締め切って先へ進めるのは「飛ばす」で行う。戻り値は {理由か null, 開いたインスタンスID}。
     */
    public synchronized String[] openRaceNow(String venueId, String raceId, long nowMs) {
        Venue v = data.venues.get(venueId);
        if (v == null) return new String[] { "競馬場がありません", "" };
        if (!v.enabled) return new String[] { "この競馬場は休止中です", "" };
        RaceDef def = null;
        if (raceId != null && !raceId.isEmpty()) {
            def = data.races.get(raceId);
            if (def == null) return new String[] { "そのレースがありません", "" };
        } else {
            int n = v.rotation.size();
            int cur = cursors.getOrDefault(v.id, 0);
            for (int k = 0; k < n && def == null; k++) {
                int idx = (cur + k) % n;
                RaceDef d = data.races.get(v.rotation.get(idx));
                if (d != null) { def = d; cursors.put(v.id, (idx + 1) % n); }
            }
            if (def == null) return new String[] { "この競馬場にはレースの順番(ローテーション)がありません", "" };
        }
        long min = nowMs;
        for (RaceInstance i : instances.values()) if (i.venueId.equals(v.id) && i.state == State.REGISTRATION && i.slotId.isEmpty()) min = Math.min(min, i.openMs);
        RaceInstance inst = new RaceInstance();
        inst.id = v.id + "-" + (++counter);
        inst.seq = 0;
        inst.raceId = def.id; inst.venueId = v.id;
        inst.openMs = min - 1; inst.stateStartMs = nowMs;
        inst.seed = new SplittableRandom(nowMs ^ (counter * 0x9E3779B97F4A7C15L) ^ idRng.nextLong()).nextLong();
        inst.state = State.REGISTRATION;
        instances.put(inst.id, inst);
        save(inst); saveMeta();
        hooks.stateChanged(inst, null, State.REGISTRATION);
        return new String[] { null, inst.id };
    }

    /** 管理用: 開催枠(競馬の日など)の出走登録を、今すぐ開く。開催(締切)は rushMin 分後。戻り値は {理由か null, インスタンスID}。 */
    public synchronized String[] openSlotNow(String slotId, int closeInMin, long nowMs) {
        EventSlot s = data.slots.get(slotId);
        if (s == null) return new String[] { "その開催枠はありません", "" };
        Venue v = data.venues.get(s.venueId);
        RaceDef def = data.races.get(s.raceId);
        if (v == null || !v.enabled || def == null) return new String[] { "競馬場かレースが使えません", "" };
        for (RaceInstance i : instances.values())
            if (slotId.equals(i.slotId) && i.state == State.REGISTRATION) return new String[] { "この開催枠は、すでに受付中です(インスタンス " + i.id + ")", i.id };
        long t = nowMs + Math.max(1, closeInMin) * 60_000L;
        RaceInstance inst = new RaceInstance();
        inst.id = v.id + "-" + (++counter);
        inst.raceId = def.id; inst.venueId = v.id; inst.slotId = s.id; inst.closeMs = t;
        inst.openMs = nowMs; inst.stateStartMs = nowMs;
        inst.seed = new SplittableRandom(nowMs ^ (counter * 0x9E3779B97F4A7C15L) ^ idRng.nextLong()).nextLong();
        inst.state = State.REGISTRATION;
        instances.put(inst.id, inst);
        save(inst); saveMeta();
        data.news.add("event", "【" + s.name + "】の出走登録が始まりました(" + def.name + "・" + v.name + (s.invite.isEmpty() ? "" : "・招待制") + ")", "race:" + inst.id, nowMs);
        hooks.stateChanged(inst, null, State.REGISTRATION);
        return new String[] { null, inst.id };
    }

    private void enter(RaceInstance inst, State to, long atMs, long nowMs) {
        State from = inst.state;
        RaceDef def = data.races.get(inst.raceId);
        Venue venue = data.venues.get(inst.venueId);
        if (def == null || venue == null) { abort(inst, "レース定義または競馬場が見つかりません"); return; }
        if (to == State.PREP) {
            if (asyncPrepare) {
                if (!prepareAsync(inst, def, venue, nowMs)) return; // 準備中 or 中止
            } else if (!closeAndPrepare(inst, def, venue, nowMs)) return;
        }
        inst.state = to;
        inst.stateStartMs = atMs;
        if (from == State.REGISTRATION && inst.slotId.isEmpty()) promoteHead(inst.venueId, atMs);
        updateHorseLocations(inst, to);
        RaceFactory.Prepared p = prepared.get(inst.id);
        if (to == State.RESULT && p != null) settle(inst, p);
        if (to == State.DONE) {
            prepared.remove(inst.id);
            for (RaceInstance.Entry e : inst.entries) {
                if (e.com) continue;
                Horse h = data.horse(e.horseId);
                if (h != null) { syncReg(h, inst); data.saveHorse(h); }
            }
        }
        save(inst);
        if (to == State.RESULT && onResultStage != null) { try { onResultStage.accept(inst); } catch (RuntimeException ex) { /* 付属の処理の失敗でレースを止めない */ } }
        hooks.stateChanged(inst, p, from);
    }

    /** 受付終了の軽い部分(取消・返金・COM馬補充・馬番抽選)。中止したら false。 */
    private Map<String, Horse> closeEntriesPhase(RaceInstance inst, RaceDef def, Venue venue, long nowMs) {
        Map<String, Horse> hm = horseMap(inst);
        // 出走できなくなった馬(登録後に引退・怪我・疲労・別のレースに出走中など)は除外して返金
        for (Iterator<RaceInstance.Entry> it = inst.entries.iterator(); it.hasNext(); ) {
            RaceInstance.Entry e = it.next();
            if (e.com) continue;
            Horse h = hm.get(e.horseId);
            String why = null;
            if (h == null) why = "馬が見つかりません";
            else if (h.retired) why = "引退しました";
            else if (h.isInjured(nowMs)) why = "怪我をしました";
            else {
                RaceInstance other = null;
                for (RaceInstance i : instances.values()) if (i != inst && i.state.ordinal() >= State.PREP.ordinal() && i.state.ordinal() <= State.RACING.ordinal() && i.entryOf(e.horseId) != null) other = i;
                if (other != null) why = "別のレースに出走中です";
                else if (h.location != Enums.Location.FARM && livePhase(e.horseId) == null) why = "牧場にいません";
                else { String el = Eligibility.check(h, def, nowMs, yearMs); if (el != null) why = el; }
            }
            if (why != null) {
                it.remove();
                if (e.feePaid) economy.deposit(e.ownerUuid, def.entryFee);
                if (h != null) { syncReg(h, inst); data.saveHorse(h); }
                tellPlayer(e.ownerUuid, "出走取消: " + (h == null ? e.horseId : h.name) + "(" + why + ")" + (e.feePaid ? " 登録料は返金しました" : ""));
            }
        }
        drawLots(inst, def, hm);
        if (inst.playerEntryCount() == 0 && !runWithoutPlayers) { abort(inst, "出走馬なし"); return null; }
        RaceFactory.decideConditions(inst, def, venue);
        RaceFactory.closeEntries(inst, def, venue, hm, new ArrayList<>(data.cpuHorses.values()), data.dummies.values(), data.skills, nowMs, yearMs);
        data.applyLiveries(inst.entrants);
        try { RivalBonus.applyToField(data.rivals, inst.entrants, hm); } catch (RuntimeException ex) { System.err.println("[keiba] ライバルボーナスの適用に失敗: " + ex); }
        for (RaceInstance.Entry e : inst.entries) if (!e.com) {
            Horse h = hm.get(e.horseId);
            if (h != null) { Eligibility.onEntered(h, def); data.saveHorse(h); }
        }
        return hm;
    }

    /** 定員を超えた登録は抽選で絞る。ユーザーの馬が優先、足りなければCPUオーナーの馬から。決定的(レースのシードから)。 */
    private void drawLots(RaceInstance inst, RaceDef def, Map<String, Horse> hm) {
        List<RaceInstance.Entry> users = new ArrayList<>(), cpus = new ArrayList<>();
        for (RaceInstance.Entry e : inst.entries) if (!e.com) (CpuOwner.isCpu(e.ownerUuid) ? cpus : users).add(e);
        int cap = def.maxField;
        if (users.size() + cpus.size() <= cap) return;
        Rng rng = Rng.derive(inst.seed, 0x107E);
        Collections.shuffle(users, new Random(rng.nextLong()));
        Collections.shuffle(cpus, new Random(rng.nextLong()));
        List<RaceInstance.Entry> keep = new ArrayList<>();
        for (RaceInstance.Entry e : users) if (keep.size() < cap) keep.add(e);
        for (RaceInstance.Entry e : cpus) if (keep.size() < cap) keep.add(e);
        Set<RaceInstance.Entry> kept = Collections.newSetFromMap(new IdentityHashMap<>());
        kept.addAll(keep);
        for (Iterator<RaceInstance.Entry> it = inst.entries.iterator(); it.hasNext(); ) {
            RaceInstance.Entry e = it.next();
            if (e.com || kept.contains(e)) continue;
            it.remove();
            if (e.feePaid) economy.deposit(e.ownerUuid, def.entryFee);
            Horse h = hm.get(e.horseId);
            if (h != null) { syncReg(h, inst); data.saveHorse(h); }
            tellPlayer(e.ownerUuid, "抽選漏れ: " + (h == null ? e.horseId : h.name) + "は定員(" + cap + "頭)を超えたため「" + def.name + "」に出られませんでした" + (e.feePaid ? "(登録料は返金)" : ""));
        }
    }

    /** inst を数えずに registeredRaceId を合わせる(inst の登録がもう無効になったとき)。 */
    private void syncReg(Horse h, RaceInstance except) {
        if (h.registeredRaceId.startsWith("auto-")) return;
        RaceInstance best = null;
        for (RaceInstance i : instances.values()) {
            if (i == except || i.state == State.DONE || i.state.ordinal() >= State.RESULT.ordinal() || i.entryOf(h.id) == null) continue;
            if (best == null || i.openMs < best.openMs || (i.openMs == best.openMs && i.seq < best.seq)) best = i;
        }
        h.registeredRaceId = best == null ? "" : best.id;
    }

    private boolean closeAndPrepare(RaceInstance inst, RaceDef def, Venue venue, long nowMs) {
        Map<String, Horse> hm = closeEntriesPhase(inst, def, venue, nowMs);
        if (hm == null) return false;
        List<Betting.Ticket> ts = tickets.computeIfAbsent(inst.id, k -> new ArrayList<>());
        RaceFactory.Prepared p = RaceFactory.prepare(inst, def, venue, data.skills, hm, ts, nowMs, yearMs, forecastSims, publicMoneyPerType);
        prepared.put(inst.id, p);
        preview(p, hm);
        return true;
    }

    /**
     * 非同期版。初回は受付を締めて準備を別スレッドへ投げ、false(まだ PREP に入らない)。
     * 完了後の呼び出しで結果を取り込み true(PREP へ進む)。馬券は prepared ができる PREP 以降にしか売らないので、
     * 準備中に売上が増えて取りこぼすことはない。
     */
    private boolean prepareAsync(RaceInstance inst, RaceDef def, Venue venue, long nowMs) {
        java.util.concurrent.CompletableFuture<RaceFactory.Prepared> f = pending.get(inst.id);
        if (f == null) {
            Map<String, Horse> hm = closeEntriesPhase(inst, def, venue, nowMs);
            if (hm == null) return false;
            List<Betting.Ticket> ts = new ArrayList<>(tickets.getOrDefault(inst.id, List.of()));
            final int sims = forecastSims; final long pub = publicMoneyPerType, ym = yearMs;
            pending.put(inst.id, java.util.concurrent.CompletableFuture.supplyAsync(
                    () -> RaceFactory.prepare(inst, def, venue, data.skills, hm, ts, nowMs, ym, sims, pub), prepExec()));
            return false;
        }
        if (!f.isDone()) return false;
        pending.remove(inst.id);
        try {
            RaceFactory.Prepared p = f.get();
            prepared.put(inst.id, p);
            preview(p, horseMap(inst));
            return true;
        } catch (Exception ex) {
            Throwable c = ex.getCause() != null ? ex.getCause() : ex;
            abort(inst, "レース準備に失敗しました(" + c + ")");
            return false;
        }
    }

    /** 出走表ができた直後に、スポーツ紙の出走前の記事を書く(失敗してもレースは続ける)。 */
    private void preview(RaceFactory.Prepared p, Map<String, Horse> hm) {
        try {
            Articles.Article a = data.articles.preview(p, hm, data.rivals, System.currentTimeMillis());
            if (a != null) data.articles.add(a);
        } catch (RuntimeException ex) { System.err.println("[keiba] 出走前の記事の作成に失敗: " + ex); }
    }

    private boolean claimedElsewhere(RaceInstance self, String horseId) {
        for (RaceInstance i : instances.values())
            if (i != self && i.state.ordinal() >= State.PREP.ordinal() && i.state.ordinal() <= State.RACING.ordinal() && i.entryOf(horseId) != null) return true;
        return false;
    }

    private void updateHorseLocations(RaceInstance inst, State s) {
        Enums.Location loc;
        switch (s) {
            case TRANSFER: loc = Enums.Location.TRANSFER_OUT; break;
            case STABLE: loc = Enums.Location.VENUE_STABLE; break;
            case PADDOCK: loc = Enums.Location.PADDOCK; break;
            case GATE: loc = Enums.Location.GATE; break;
            case RACING: loc = Enums.Location.RACING; break;
            case RESULT: case RETURN: loc = Enums.Location.TRANSFER_BACK; break;
            case DONE: loc = Enums.Location.FARM; break;
            default: return;
        }
        for (RaceInstance.Entry e : inst.entries) {
            if (e.com) continue;
            Horse h = data.horse(e.horseId);
            if (h == null) continue;
            if (s == State.DONE && claimedElsewhere(inst, e.horseId)) continue;   // 先のレースの準備が始まっている馬は牧場に戻さない
            h.location = loc;
            data.saveHorse(h);
        }
    }

    private void settle(RaceInstance inst, RaceFactory.Prepared p) {
        if (inst.settled) return;
        Map<String, Horse> hm = horseMap(inst);
        List<Betting.Ticket> ts = tickets.computeIfAbsent(inst.id, k -> new ArrayList<>());
        Rng rng = Rng.derive(inst.seed, 0x5E771E);
        Settlement.Report rep = Settlement.settle(p, ts, hm, data.titles.values(), data.crowns.values(), data.races::get, rng);
        EventSlot slot = slotOf(inst);
        if (slot != null && slot.bonusPrize > 0 && p.result.order.length > 0) {   // スポンサー賞(優勝馬の馬主へ)
            Entrant win = p.field.get(p.result.order[0]);
            Horse wh = hm.get(win.id);
            if (wh != null && !wh.ownerUuid.isEmpty()) rep.payments.add(new Settlement.Payment(wh.ownerUuid, slot.bonusPrize, slot.name + " スポンサー賞" + (slot.sponsor.isEmpty() ? "" : "(" + slot.sponsor + ")"), wh.id));
        }
        long nowS = System.currentTimeMillis();
        for (Settlement.Payment pay : rep.payments) data.club.pay(economy, pay, nowS);
        Stocks stk = data.stocks;
        if (stk != null) for (Settlement.Payment pay : rep.payments) if (!pay.horseId.isEmpty()) { try { stk.dividend(pay.playerId, pay.amount, nowS); } catch (RuntimeException ex) { /* 配当の失敗でレースを止めない */ } }
        for (String hid : rep.changedHorses) { Horse h = hm.get(hid); if (h != null) { syncReg(h, inst); data.saveHorse(h); } }
        for (Betting.Ticket t : ts) data.store.putMap(Store.NS_TICKETS, t.id, t.toMap());
        for (Settlement.Payment pay : rep.payments) tellPlayer(pay.playerId, pay.reason + " +" + Money.fmt(pay.amount));
        for (String msg : rep.messages) { /* 全体向けメッセージは settled フックで */ }
        for (Settlement.Payment pay : rep.payments) data.kpi.log("payout", pay.playerId, "", inst.id, pay.amount, pay.reason, "game", System.currentTimeMillis());
        data.kpi.recordRace(p, rep, ts, false, System.currentTimeMillis());
        inst.settled = true;
        data.records.onSettled(p, hm, rep, ts, nowS, false);
        try { data.badges.onSettled(ts, p.def.grade == Enums.Grade.G1, nowS); } catch (RuntimeException ex) { /* 同上 */ }
        try { data.tipsters.onSettled(inst, p); } catch (RuntimeException ex) { /* 予想の判定の失敗でレースを止めない */ }
        hooks.settled(inst, p, rep);
    }

    private void abort(RaceInstance inst, String why) {
        RaceDef def = data.races.get(inst.raceId);
        for (RaceInstance.Entry e : inst.entries) {
            if (e.com) continue;
            if (e.feePaid && def != null) economy.deposit(e.ownerUuid, def.entryFee);
            Horse h = data.horse(e.horseId);
            if (h != null) { syncReg(h, inst); if (livePhase(e.horseId) == null) h.location = Enums.Location.FARM; data.saveHorse(h); }
            tellPlayer(e.ownerUuid, "レース中止: " + why);
        }
        for (Betting.Ticket t : tickets.getOrDefault(inst.id, List.of())) {
            if (!t.settled) { t.settled = true; economy.deposit(t.playerId, t.amount); data.store.putMap(Store.NS_TICKETS, t.id, t.toMap()); data.records.onRefund(t); }
        }
        inst.state = State.DONE;
        save(inst);
        hooks.stateChanged(inst, null, State.REGISTRATION);
    }
}
