package com.keiba.core;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * KPI・行動ログ。プレイヤーの行動(ログイン・訓練・馬券・種付け…)とレースの詳細を保存し、管理画面から見られるようにする。
 *
 * 保存方式(1イベント=1ファイルにならないように):
 *  - イベントは「セグメント」(最大 SEG_SIZE 件)にまとめて NS_KPI_EVENTS に保存。数秒おきにまとめて書き込む。
 *  - 日ごとの集計(種類別の回数・金額・アクティブユーザー)を NS_KPI_DAYS に保存。
 *  - ユーザーごとの累計(回数・金額・初回/最終・遊んだ日数)を NS_KPI_USERS に保存。
 *  - レースの詳細(出走表・着順・払戻・実況ログ)は NS_KPI_RACES、一覧用の索引は NS_META の "kpiRaceIndex"。
 *  - 古いイベントは retentionDays を過ぎたら削除。日次集計・ユーザー累計は残る。
 * 無効にする(enabled=false)と何も記録しない。記録の失敗はゲームの進行を止めない。
 */
public final class Kpi {
    // ---- 設定(コンフィグ/起動オプションで変更) ----
    public static volatile boolean enabled = true;
    /** イベント(行動ログ)の保存日数 */
    public static volatile int retentionDays = 30;
    /** 日ごとの集計の保存日数 */
    public static volatile int dayRetentionDays = 400;
    /** レース詳細の保存件数 */
    public static volatile int raceLogMax = 500;
    public static final int SEG_SIZE = 400;
    public static final long FLUSH_MS = 5_000;

    /** イベントの種類(表示名)。ここに無い種類も記録はできる。 */
    public static final Map<String, String> TYPES = new LinkedHashMap<>();
    static {
        String[][] t = {
            {"join", "サーバー参加"}, {"leave", "サーバー退出"}, {"login", "Webログイン"}, {"login_fail", "Webログイン失敗"}, {"broadcast", "全体通知(管理者)"}, {"logout", "Webログアウト"},
            {"web_view", "Web画面表示"}, {"ui_open", "ゲーム内画面を開く"}, {"npc", "NPCと話す"}, {"command", "コマンド実行"},
            {"train", "訓練"}, {"rest", "放牧"}, {"feed", "エサ"}, {"vet", "獣医"}, {"buy_feed", "エサ購入"}, {"upgrade", "施設強化"},
            {"rename", "改名"}, {"learn_skill", "スキル習得"}, {"retire", "引退"}, {"stud_set", "種牡馬の公開設定"}, {"breed", "種付け"},
            {"foal", "出産"}, {"exchange", "両替"}, {"horse_get", "馬を入手"}, {"horse_death", "馬の死亡"},
            {"race_enter", "出走登録"}, {"race_cancel", "登録取り消し"}, {"bet", "馬券購入"}, {"payout", "払戻(的中)"}, {"race_finish", "レース終了"},
            {"ranch_build", "牧場の建設"}, {"ranch_upgrade", "牧場のレベルアップ"}, {"ranch_move", "牧場の引っ越し"}, {"admin", "管理操作"}, {"sale_list", "セールに出品"}, {"sale_bid", "セール入札"}, {"sale_sold", "セール落札"}, {"market_list", "売買サイトに出品"}, {"market_sold", "売買サイトで成立"}, {"cpu_breed", "CPU馬主の種付け"}
        };
        for (String[] x : t) TYPES.put(x[0], x[1]);
        String[][] more = {
            {"viewer_income", "視聴者の定期収入"}, {"viewer_register", "視聴者の新規登録"}, {"quest", "クエスト達成"}, {"letter_claim", "ファンレターの受け取り"},
            {"invoice_send", "請求書を送る"}, {"invoice_paid", "請求書の支払い"}, {"world_event", "世界イベント開催"}, {"world_host", "闇開催人で侵略を開催"},
            {"ug_event", "地下のイベント"}, {"ug_bribe", "地下: 手を回す"}, {"ug_tip", "地下: 情報を買う"}, {"ug_fine", "地下: 罰金"},
            {"black_passport", "裏パスポート"}, {"black_rank", "闇市のランク"}, {"black_buy", "闇市で購入"}, {"black_use", "闇市のアイテム使用"}, {"black_sabotage", "妨害アイテム"},
            {"syn_open", "シンジケート募集"}, {"syn_buy", "シンジケート出資"}, {"syn_trade", "シンジケート売買"}, {"farm_nego", "牧場主との交渉"}, {"tip", "勝負師の予想を買う"},
            {"custom_create", "カスタムレース作成"}, {"debut", "競走馬デビュー"}, {"silks", "勝負服の変更"}, {"admin_setting", "管理: 設定変更"}, {"admin_skip", "管理: レース進行"},
            {"admin_open", "管理: 画面を開く"}, {"admin_money", "管理: お金の操作"},
            {"babel_right", "バベル: 住人の権利書"}, {"babel_room", "バベル: 部屋を借りる"}, {"babel_release", "バベル: 部屋を手放す"}, {"casino_chip_buy", "カジノ: チップを買う"}, {"casino_chip_sell", "カジノ: チップを戻す"},
            {"train_GATE", "訓練: ゲート反応"}, {"train_SPRINT", "訓練: 坂路ダッシュ"}, {"train_RHYTHM", "訓練: リズム騎乗"}, {"train_MASH", "訓練: 追い比べ"}, {"train_POSTS", "訓練: ポスト巡り"},
            {"train_MENU", "訓練: 調教メニュー判断"}, {"train_EYE", "訓練: 馬体チェック"}, {"train_BLEND", "訓練: 飼葉ブレンド"}, {"train_GROWTH", "訓練: 成長の見極め"}, {"train_CARE", "訓練: ケアの手順"},
            {"admin_sweep", "管理: 掃除"}, {"admin_heal", "管理: 馬の回復"},
            {"casino_big", "カジノ: 大当たり"}, {"casino_prize", "カジノ: 景品交換"}, {"casino_passport", "カジノ: パスポート"}
        };
        for (String[] x : more) TYPES.putIfAbsent(x[0], x[1]);
    }

    /**
     * お金の流れの分類(おおよそ)。IN=ゲームの外から入るお金(賞金・報酬・両替など)、OUT=ゲームの外へ出るお金(エサ・施設・手数料など)、
     * MOVE=人と人のあいだで動くお金(売買・種付け料・請求書)、REF=金額ではない数や、重ねて数えてしまう参考値。
     * 馬券は「購入(OUT)」と「払戻(IN)」を別々に数えます(差が、馬券で動いたお金の純増減)。
     */
    public static final Map<String, String> MONEY_KIND = new LinkedHashMap<>();
    static {
        for (String k : new String[]{"payout", "quest", "exchange", "viewer_income", "babel_release", "casino_chip_sell"}) MONEY_KIND.put(k, "IN");
        for (String k : new String[]{"bet", "race_enter", "buy_feed", "upgrade", "ranch_upgrade", "ranch_move", "rename", "ug_bribe", "ug_tip", "ug_fine", "black_passport", "black_rank",
                "black_buy", "tip", "custom_create", "world_host", "babel_right", "babel_room", "casino_chip_buy"}) MONEY_KIND.put(k, "OUT");
        for (String k : new String[]{"sale_sold", "market_sold", "cpu_breed", "invoice_paid", "syn_open", "syn_buy", "syn_trade", "farm_nego", "sale_bid", "sale_list", "market_list", "breed", "stud_set"})
            MONEY_KIND.put(k, "MOVE");
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final Store store;
    private final List<Map<String, Object>> buf = new ArrayList<>();
    private final Map<String, Map<String, Object>> dirtyDays = new LinkedHashMap<>(); // 今日分のキャッシュ(書き込み済みも含む)
    private final Set<String> dirtyDayKeys = new LinkedHashSet<>();
    private final Map<String, Map<String, Object>> dirtyUsers = new LinkedHashMap<>();
    private final Map<String, Long> throttle = new HashMap<>();
    private long lastFlush = 0, lastSweep = 0;
    private String segKey = null; // 書き込み中のセグメント
    private List<Object> segEvents = new ArrayList<>();
    private int errors = 0;
    private long lastSample = 0;

    public Kpi(Store store) { this.store = store; }

    // ------------------------------------------------------------------ 記録

    public static String dayOf(long ms) { return Ops.active() ? Ops.dayDate(ms).format(DAY) : LocalDate.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).format(DAY); }   // 営業時間を使っているときは「営業日」

    /** 行動を記録する。amount は金額(G)や秒数など、無ければ 0。detail は短い説明。source は web / mc / sys。 */
    /** 行動を記録するたびに呼ばれる(バッジ・クエストの数え上げ用)。KPIの記録が止まっていても呼ぶ。 */
    public java.util.function.Consumer<Object[]> listener;

    public void log(String type, String uuid, String name, String horseId, long amount, String detail, String source, long now) {
        java.util.function.Consumer<Object[]> ls = listener;
        if (ls != null) { try { ls.accept(new Object[]{type, uuid, amount, now, detail}); } catch (RuntimeException ex) { /* 数え上げの失敗で本体を止めない */ } }
        if (!enabled) return;
        try {
            synchronized (this) {
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("t", now); e.put("ty", type);
                if (uuid != null && !uuid.isEmpty()) e.put("u", uuid);
                if (name != null && !name.isEmpty()) e.put("n", name);
                if (horseId != null && !horseId.isEmpty()) e.put("h", horseId);
                if (amount != 0) e.put("a", amount);
                if (detail != null && !detail.isEmpty()) e.put("d", detail.length() > 300 ? detail.substring(0, 300) : detail);
                e.put("s", source == null ? "sys" : source);
                buf.add(e);
                aggregate(e, now);
                if (buf.size() >= 100 || now - lastFlush >= FLUSH_MS) flush(now);
            }
        } catch (RuntimeException ex) { errors++; }
    }

    /** 同じ(key)の記録を interval ミリ秒に1回までにする(画面の自動更新などで増えすぎないように)。 */
    public void logThrottled(String key, long intervalMs, String type, String uuid, String name, String detail, String source, long now) {
        if (!enabled) return;
        synchronized (this) {
            Long last = throttle.get(key);
            if (last != null && now - last < intervalMs) return;
            if (throttle.size() > 5000) throttle.clear();
            throttle.put(key, now);
        }
        log(type, uuid, name, null, 0, detail, source, now);
    }

    public void log(String type, String uuid, String name, String detail, String source, long now) { log(type, uuid, name, null, 0, detail, source, now); }

    // ------------------------------------------------------------------ 集計

    private Map<String, Object> dayDoc(String day) {
        Map<String, Object> d = dirtyDays.get(day);
        if (d != null) return d;
        d = store.getMap(Store.NS_KPI_DAYS, day);
        if (d == null) d = Json.map("day", day, "counts", new LinkedHashMap<String, Object>(), "sums", new LinkedHashMap<String, Object>(), "users", new ArrayList<Object>(), "newUsers", 0L);
        dirtyDays.put(day, d);
        return d;
    }

    /** map[key] を、長さ n の数のリスト(無ければ0で作る)として返す。 */
    @SuppressWarnings("unchecked")
    static List<Object> longs(Map<String, Object> m, String key, int n) {
        Object o = m.get(key);
        List<Object> l = o instanceof List ? (List<Object>) o : new ArrayList<>();
        while (l.size() < n) l.add(0L);
        m.put(key, l);
        return l;
    }
    private static void addAt(List<Object> l, int i, long by) { l.set(i, ((Number) l.get(i)).longValue() + by); }

    /**
     * いまの同時接続数を記録する(30秒に1回まで)。ピーク・平均・時間帯ごとの平均を出すため。
     * players=ゲームに入っている人数、viewers=Webに来ている人数(分かれば。無ければ0)。
     */
    @SuppressWarnings("unchecked")
    public synchronized void sampleOnline(long now, int players, int viewers) {
        if (!enabled || now - lastSample < 30_000L) return;
        lastSample = now;
        try {
            String day = dayOf(now);
            Map<String, Object> d = dayDoc(day);
            dirtyDayKeys.add(day);
            Map<String, Object> on = (Map<String, Object>) d.get("on");
            if (on == null) { on = Json.map("n", 0L, "sum", 0L, "peak", 0L, "peakAt", 0L, "vsum", 0L, "vpeak", 0L); d.put("on", on); }
            on.put("n", Json.l(on, "n", 0) + 1); on.put("sum", Json.l(on, "sum", 0) + players); on.put("vsum", Json.l(on, "vsum", 0) + viewers);
            if (players > Json.l(on, "peak", 0)) { on.put("peak", (long) players); on.put("peakAt", now); }
            if (viewers > Json.l(on, "vpeak", 0)) on.put("vpeak", (long) viewers);
            int hr = Ops.hourLocal(now);
            addAt(longs(d, "onh", 24), hr, players); addAt(longs(d, "onn", 24), hr, 1);
        } catch (RuntimeException ex) { errors++; }
    }

    private Map<String, Object> userDoc(String uuid, String name, long now) {
        Map<String, Object> u = dirtyUsers.get(uuid);
        if (u != null) return u;
        u = store.getMap(Store.NS_KPI_USERS, uuid);
        if (u == null) u = Json.map("uuid", uuid, "name", name == null ? "" : name, "firstSeen", now, "lastSeen", now, "days", 0L, "lastDay", "", "counts", new LinkedHashMap<String, Object>(), "sums", new LinkedHashMap<String, Object>(), "playMs", 0L, "sessions", 0L);
        dirtyUsers.put(uuid, u);
        return u;
    }

    @SuppressWarnings("unchecked")
    private static void inc(Map<String, Object> m, String key, String k, long by) {
        Map<String, Object> c = (Map<String, Object>) m.get(key);
        c.put(k, Json.l(c, k, 0) + by);
    }

    @SuppressWarnings("unchecked")
    private void aggregate(Map<String, Object> e, long now) {
        String ty = (String) e.get("ty"), u = (String) e.get("u");
        long amount = e.get("a") instanceof Number n ? n.longValue() : 0;
        String day = dayOf(now);
        Map<String, Object> d = dayDoc(day);
        dirtyDayKeys.add(day);
        inc(d, "counts", ty, 1);
        if (amount != 0 && !ty.equals("leave")) inc(d, "sums", ty, amount);
        if (!ty.equals("web_view") && !ty.equals("leave") && !ty.equals("race_finish") && !ty.equals("login_fail")) {
            addAt(longs(d, "hours", 24), Ops.hourLocal(now), 1);                       // 時間帯ごとの行動数
            if (!Ops.isOpen(now)) d.put("off", Json.l(d, "off", 0) + 1);                // 営業時間外の行動(Webなど)
        }
        if (ty.equals("leave") && amount > 0) d.put("playMs", Json.l(d, "playMs", 0) + amount);
        if (u != null) {
            List<Object> users = (List<Object>) d.get("users");
            if (users.size() < 5000 && !users.contains(u)) users.add(u);
            Map<String, Object> ud = userDoc(u, (String) e.get("n"), now);
            boolean fresh = Json.l(ud, "sessions", 0) == 0 && Json.l(ud, "days", 0) == 0;
            if (fresh) d.put("newUsers", Json.l(d, "newUsers", 0) + 1);
            if (e.get("n") != null) ud.put("name", e.get("n"));
            ud.put("lastSeen", now);
            if (!day.equals(Json.str(ud, "lastDay", ""))) {
                ud.put("lastDay", day); ud.put("days", Json.l(ud, "days", 0) + 1);
                Object ao = ud.get("actDays"); List<Object> ad = ao instanceof List ? (List<Object>) ao : new ArrayList<>();   // 定着率(リテンション)用: 来た日の一覧
                if (ad.size() < 200) ad.add(day);
                ud.put("actDays", ad);
                if (Json.str(ud, "firstDay", "").isEmpty()) ud.put("firstDay", day);
            }
            inc(ud, "counts", ty, 1);
            if (amount != 0 && !ty.equals("leave")) inc(ud, "sums", ty, amount);
            if (ty.equals("join")) ud.put("sessions", Json.l(ud, "sessions", 0) + 1);
            if (ty.equals("leave")) ud.put("playMs", Json.l(ud, "playMs", 0) + amount);
        }
    }

    // ------------------------------------------------------------------ 保存

    public synchronized void flush(long now) {
        lastFlush = now;
        try {
            if (!buf.isEmpty()) {
                for (Map<String, Object> e : buf) {
                    if (segKey == null || segEvents.size() >= SEG_SIZE) startSegment(Json.l(e, "t", now));
                    segEvents.add(e);
                }
                buf.clear();
                store.putMap(Store.NS_KPI_EVENTS, segKey, Json.map("events", segEvents));
            }
            for (String dk : dirtyDayKeys) { Map<String, Object> dd = dirtyDays.get(dk); if (dd != null) store.putMap(Store.NS_KPI_DAYS, dk, dd); }
            dirtyDayKeys.clear();
            for (Map.Entry<String, Map<String, Object>> en : dirtyUsers.entrySet()) store.putMap(Store.NS_KPI_USERS, en.getKey(), en.getValue());
            dirtyUsers.clear();
            String today = dayOf(now);
            dirtyDays.keySet().removeIf(k -> !k.equals(today)); // 今日の分だけメモリに残す
            if (now - lastSweep > 6 * 3600_000L) sweep(now);
        } catch (RuntimeException ex) { errors++; }
    }

    private void startSegment(long t) {
        String day = dayOf(t);
        // 同じ日の最後のセグメントが埋まっていなければ続きから書く(再起動後)
        String last = null;
        for (String id : store.ids(Store.NS_KPI_EVENTS)) if (id.startsWith("ev-" + day + "-") && (last == null || id.compareTo(last) > 0)) last = id;
        if (last != null && segKey == null) {
            Map<String, Object> m = store.getMap(Store.NS_KPI_EVENTS, last);
            List<Object> ev = m == null ? new ArrayList<>() : new ArrayList<>(Json.list(m, "events"));
            if (ev.size() < SEG_SIZE) { segKey = last; segEvents = ev; return; }
        }
        int seq = 1;
        if (last != null) seq = Integer.parseInt(last.substring(last.lastIndexOf('-') + 1)) + 1;
        segKey = String.format("ev-%s-%04d", day, seq);
        segEvents = new ArrayList<>();
    }

    /** サーバーの定期処理から呼ぶ(数秒に1回まとめて書き込む)。 */
    public void tick(long now) { if (enabled && now - lastFlush >= FLUSH_MS) flush(now); }

    /** 古いデータの削除。 */
    public synchronized void sweep(long now) {
        lastSweep = now;
        try {
            String evCut = dayOf(now - retentionDays * 86_400_000L), dayCut = dayOf(now - dayRetentionDays * 86_400_000L);
            for (String id : store.ids(Store.NS_KPI_EVENTS)) if (id.startsWith("ev-") && id.substring(3, 11).compareTo(evCut) < 0 && !id.equals(segKey)) store.delete(Store.NS_KPI_EVENTS, id);
            for (String id : store.ids(Store.NS_KPI_DAYS)) if (id.compareTo(dayCut) < 0) store.delete(Store.NS_KPI_DAYS, id);
            // レース詳細
            Map<String, Object> idx = store.getMap(Store.NS_META, "kpiRaceIndex");
            if (idx != null) {
                List<Object> l = new ArrayList<>(Json.list(idx, "items"));
                if (l.size() > raceLogMax) {
                    for (Object o : l.subList(raceLogMax, l.size())) store.delete(Store.NS_KPI_RACES, Json.str(Json.obj0(o), "id", ""));
                    store.putMap(Store.NS_META, "kpiRaceIndex", Json.map("items", new ArrayList<>(l.subList(0, raceLogMax))));
                }
            }
        } catch (RuntimeException ex) { errors++; }
    }

    // ------------------------------------------------------------------ レース詳細

    /** レース1回分の詳細を保存する。summary は一覧用の短い情報(id, name, grade, ms, auto, field, winner, bet, payout)。 */
    public synchronized void saveRace(String id, Map<String, Object> summary, Map<String, Object> detail) {
        if (!enabled) return;
        try {
            Map<String, Object> d = new LinkedHashMap<>(detail);
            d.put("id", id); d.put("summary", summary);
            store.putMap(Store.NS_KPI_RACES, id, d);
            Map<String, Object> idx = store.getMap(Store.NS_META, "kpiRaceIndex");
            List<Object> l = idx == null ? new ArrayList<>() : new ArrayList<>(Json.list(idx, "items"));
            l.removeIf(o -> Json.str(Json.obj0(o), "id", "").equals(id));
            Map<String, Object> s = new LinkedHashMap<>(summary); s.put("id", id);
            l.add(0, s);
            while (l.size() > raceLogMax) { Object old = l.remove(l.size() - 1); store.delete(Store.NS_KPI_RACES, Json.str(Json.obj0(old), "id", "")); }
            store.putMap(Store.NS_META, "kpiRaceIndex", Json.map("items", l));
        } catch (RuntimeException ex) { errors++; }
    }

    // ------------------------------------------------------------------ レース記録の組み立て

    /** 終わったレースを記録する(出走表・着順・払戻・馬券・実況ログ)。tickets は null 可(結果だけのレース)。 */
    public void recordRace(RaceFactory.Prepared p, Settlement.Report rep, List<Betting.Ticket> tickets, boolean auto, long closeMs) {
        if (!enabled) return;
        try {
            RaceInstance inst = p.inst; RaceDef def = p.def;
            int n = p.field.size();
            List<Object> order = new ArrayList<>(), field = new ArrayList<>();
            for (int k = 0; k < n; k++) {
                Entrant e = p.field.get(p.result.order[k]);
                order.add(Json.map("rank", k + 1, "number", e.number, "gate", e.gate, "name", e.name, "owner", e.player ? e.ownerName : "CPU", "player", e.player,
                        "style", e.style.label, "time", inst.finishTimes.length > k ? inst.finishTimes[k] : 0.0, "jockey", e.jockeyName,
                        "prize", e.player ? RaceFactory.prizeFor(def, k + 1) : 0L));
            }
            for (Entrant e : p.field) field.add(Json.map("number", e.number, "gate", e.gate, "name", e.name, "owner", e.player ? e.ownerName : "CPU", "player", e.player, "style", e.style.label));
            long totalBet = 0, totalPay = 0; int count = 0;
            Set<String> bettors = new LinkedHashSet<>();
            Map<String, Object> byType = new LinkedHashMap<>();
            if (tickets != null) for (Betting.Ticket t : tickets) {
                count++; totalBet += t.amount; totalPay += t.payout; bettors.add(t.playerName.isEmpty() ? t.playerId : t.playerName);
                Map<String, Object> bt = Json.obj0(byType.get(t.type.name()));
                if (bt.isEmpty()) { bt = Json.map("label", t.type.label, "count", 0L, "bet", 0L, "payout", 0L); byType.put(t.type.name(), bt); }
                bt.put("count", Json.l(bt, "count", 0) + 1); bt.put("bet", Json.l(bt, "bet", 0) + t.amount); bt.put("payout", Json.l(bt, "payout", 0) + t.payout);
            }
            List<Object> log = new ArrayList<>();
            if (p.commentary != null) for (Announcer.Line l : p.commentary) { if (log.size() >= 120) break; log.add(Json.map("t", Math.round(l.time * 10) / 10.0, "text", l.text, "em", l.emphasis)); }
            List<Object> events = new ArrayList<>();
            for (RaceResult.Event ev : p.result.events) { if (events.size() >= 120) break; events.add(Json.map("t", Math.round(ev.time * 10) / 10.0, "kind", ev.kind, "text", ev.text, "horse", ev.horse >= 0 && ev.horse < n ? p.field.get(ev.horse).name : "")); }
            Map<String, Object> payouts = new LinkedHashMap<>();
            if (rep != null && rep.payouts != null) for (Map.Entry<String, Map<String, Long>> en : rep.payouts.entrySet()) payouts.put(en.getKey(), new LinkedHashMap<String, Object>(en.getValue()));
            String winner = order.isEmpty() ? "" : Json.str(Json.obj0(order.get(0)), "name", "");
            Map<String, Object> summary = Json.map("name", def.name, "raceId", def.id, "grade", def.grade.name(), "gradeLabel", def.grade.label, "venue", p.venue == null ? "" : p.venue.name,
                    "auto", auto, "ms", closeMs, "field", n, "winner", winner, "tickets", (long) count, "bet", totalBet, "payout", totalPay, "bettors", (long) bettors.size());
            Map<String, Object> detail = Json.map("raceId", def.id, "name", def.name, "grade", def.grade.name(), "gradeLabel", def.grade.label,
                    "surface", def.surface.name(), "distance", def.distance, "weather", inst.weather.name(), "ground", inst.ground.name(), "venue", p.venue == null ? "" : p.venue.name,
                    "auto", auto, "closeMs", closeMs, "seed", inst.seed, "pace", p.result.paceLabel(), "headline", p.paper == null ? "" : p.paper.headline,
                    "field", field, "order", order, "payouts", payouts, "betting", Json.map("tickets", (long) count, "bet", totalBet, "payout", totalPay, "bettors", new ArrayList<Object>(bettors), "byType", byType),
                    "commentary", log, "events", events);
            saveRace(inst.id, summary, detail);
            try { aggregateRace(p, def, totalBet, totalPay, byType, closeMs); } catch (RuntimeException ex) { errors++; }
            log("race_finish", "", "", inst.id, totalBet, def.name + " 勝ち馬:" + winner + " " + n + "頭" + (auto ? "(自動)" : ""), "sys", closeMs);
        } catch (RuntimeException ex) { errors++; }
    }

    /** 日ごとの「レース分析」用の集計(グレード別・馬券の種類別)。rc[grade] = RC_FIELDS の順の数。 */
    public static final String[] RC_FIELDS = {"races", "favWon", "rough", "bet", "payout", "field", "userHorses", "userWins", "invRaces", "invWins", "winOdds10", "favOdds10", "bettable"};

    @SuppressWarnings("unchecked")
    private synchronized void aggregateRace(RaceFactory.Prepared p, RaceDef def, long bet, long pay, Map<String, Object> byType, long now) {
        String day = dayOf(now);
        Map<String, Object> d = dayDoc(day);
        dirtyDayKeys.add(day);
        Map<String, Object> rc = (Map<String, Object>) d.get("rc");
        if (rc == null) { rc = new LinkedHashMap<>(); d.put("rc", rc); }
        List<Object> g = (List<Object>) rc.get(def.grade.name());
        if (g == null) { g = new ArrayList<>(); rc.put(def.grade.name(), g); }
        longs(rc, def.grade.name(), RC_FIELDS.length);
        g = (List<Object>) rc.get(def.grade.name());
        double[] odds = p.pool == null ? new double[0] : p.pool.winOdds();
        int fav = -1; double fo = Double.MAX_VALUE;
        for (int i = 0; i < odds.length; i++) if (odds[i] > 0 && odds[i] < fo) { fo = odds[i]; fav = i; }
        int win = p.result.order[0];
        Entrant we = win < p.field.size() ? p.field.get(win) : null;
        boolean invWin = we != null && we.invader;
        double wo = win < odds.length ? odds[win] : 0;
        int users = 0, inv = 0;
        for (Entrant e : p.field) { if (e.invader) inv++; else if (e.player) users++; }
        addAt(g, 0, 1); addAt(g, 1, fav >= 0 && win == fav ? 1 : 0); addAt(g, 2, wo >= 10 ? 1 : 0); addAt(g, 3, bet); addAt(g, 4, pay);
        addAt(g, 5, p.field.size()); addAt(g, 6, users); addAt(g, 7, we != null && !invWin && we.player ? 1 : 0); addAt(g, 8, inv > 0 ? 1 : 0); addAt(g, 9, invWin ? 1 : 0);
        addAt(g, 10, wo > 0 && wo < 1e6 ? Math.round(wo * 10) : 0); addAt(g, 11, fav >= 0 ? Math.round(fo * 10) : 0); addAt(g, 12, fav >= 0 ? 1 : 0);
        Map<String, Object> bt = (Map<String, Object>) d.get("bt");
        if (bt == null) { bt = new LinkedHashMap<>(); d.put("bt", bt); }
        for (Map.Entry<String, Object> en : byType.entrySet()) {
            Map<String, Object> src = Json.obj0(en.getValue());
            List<Object> t = (List<Object>) bt.get(en.getKey());
            if (t == null) { t = new ArrayList<>(List.of(0L, 0L, 0L)); bt.put(en.getKey(), t); }
            addAt(t, 0, Json.l(src, "count", 0)); addAt(t, 1, Json.l(src, "bet", 0)); addAt(t, 2, Json.l(src, "payout", 0));
        }
    }

    // ------------------------------------------------------------------ 読み出し(管理画面)

    /** 新しい順にイベントを返す。type/uuid が空なら絞り込まない。before(ms)より前だけ。 */
    public synchronized List<Map<String, Object>> events(String type, String uuid, long before, int limit) {
        flush(System.currentTimeMillis());
        List<String> ids = new ArrayList<>();
        for (String id : store.ids(Store.NS_KPI_EVENTS)) if (id.startsWith("ev-")) ids.add(id);
        ids.sort(Comparator.reverseOrder());
        List<Map<String, Object>> out = new ArrayList<>();
        int scanned = 0;
        for (String id : ids) {
            if (out.size() >= limit || scanned++ > 400) break;
            Map<String, Object> m = store.getMap(Store.NS_KPI_EVENTS, id);
            if (m == null) continue;
            List<Object> ev = Json.list(m, "events");
            for (int i = ev.size() - 1; i >= 0 && out.size() < limit; i--) {
                Map<String, Object> e = Json.obj0(ev.get(i));
                if (before > 0 && Json.l(e, "t", 0) >= before) continue;
                if (type != null && !type.isEmpty() && !type.equals(Json.str(e, "ty", ""))) continue;
                if (uuid != null && !uuid.isEmpty() && !uuid.equals(Json.str(e, "u", ""))) continue;
                out.add(e);
            }
        }
        return out;
    }

    /** 直近 days 日の日次集計(古い順)。 */
    public synchronized List<Map<String, Object>> dayDocs(int days, long now) {
        flush(now);
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = days - 1; i >= 0; i--) {
            String day = dayOf(now - i * 86_400_000L);
            Map<String, Object> d = store.getMap(Store.NS_KPI_DAYS, day);
            out.add(d != null ? d : Json.map("day", day, "counts", new LinkedHashMap<String, Object>(), "sums", new LinkedHashMap<String, Object>(), "users", new ArrayList<Object>(), "newUsers", 0L));
        }
        return out;
    }

    public synchronized List<Map<String, Object>> userDocs(long now) {
        flush(now);
        List<Map<String, Object>> out = new ArrayList<>();
        for (String id : store.ids(Store.NS_KPI_USERS)) { Map<String, Object> m = store.getMap(Store.NS_KPI_USERS, id); if (m != null) out.add(m); }
        return out;
    }

    public synchronized Map<String, Object> userDoc(String uuid, long now) { flush(now); return store.getMap(Store.NS_KPI_USERS, uuid); }

    public synchronized List<Object> raceIndex() {
        Map<String, Object> idx = store.getMap(Store.NS_META, "kpiRaceIndex");
        return idx == null ? new ArrayList<>() : new ArrayList<>(Json.list(idx, "items"));
    }

    public synchronized Map<String, Object> raceDetail(String id) { return store.getMap(Store.NS_KPI_RACES, id); }

    public int errorCount() { return errors; }

    /** 管理画面で変えた設定を保存/読み込み(コンフィグより優先)。 */
    public synchronized void saveSettings() {
        store.putMap(Store.NS_META, "kpiSettings", Json.map("enabled", enabled, "retentionDays", (long) retentionDays, "raceLogMax", (long) raceLogMax));
    }
    public synchronized void loadSettings() {
        Map<String, Object> m = store.getMap(Store.NS_META, "kpiSettings");
        if (m == null) return;
        enabled = Json.b(m, "enabled", enabled); retentionDays = Json.i(m, "retentionDays", retentionDays); raceLogMax = Json.i(m, "raceLogMax", raceLogMax);
    }

    /** 全データ削除(管理者の操作)。 */
    public synchronized void clearAll() {
        buf.clear(); dirtyDays.clear(); dirtyDayKeys.clear(); dirtyUsers.clear(); segKey = null; segEvents = new ArrayList<>();
        for (String ns : new String[]{Store.NS_KPI_EVENTS, Store.NS_KPI_DAYS, Store.NS_KPI_USERS, Store.NS_KPI_RACES}) for (String id : store.ids(ns)) store.delete(ns, id);
        store.delete(Store.NS_META, "kpiRaceIndex");
    }

    // ------------------------------------------------------------------ CSV

    public static String csvCell(Object o) {
        String s = o == null ? "" : String.valueOf(o);
        if (o instanceof String && !s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0) s = "'" + s; // 表計算ソフトでの式実行を防ぐ
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) s = "\"" + s.replace("\"", "\"\"") + "\"";
        return s;
    }
}
