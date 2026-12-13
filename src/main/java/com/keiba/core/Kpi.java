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

    public Kpi(Store store) { this.store = store; }

    // ------------------------------------------------------------------ 記録

    public static String dayOf(long ms) { return LocalDate.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).format(DAY); }

    /** 行動を記録する。amount は金額(G)や秒数など、無ければ 0。detail は短い説明。source は web / mc / sys。 */
    public void log(String type, String uuid, String name, String horseId, long amount, String detail, String source, long now) {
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
        if (u != null) {
            List<Object> users = (List<Object>) d.get("users");
            if (users.size() < 5000 && !users.contains(u)) users.add(u);
            Map<String, Object> ud = userDoc(u, (String) e.get("n"), now);
            boolean fresh = Json.l(ud, "sessions", 0) == 0 && Json.l(ud, "days", 0) == 0;
            if (fresh) d.put("newUsers", Json.l(d, "newUsers", 0) + 1);
            if (e.get("n") != null) ud.put("name", e.get("n"));
            ud.put("lastSeen", now);
            if (!day.equals(Json.str(ud, "lastDay", ""))) { ud.put("lastDay", day); ud.put("days", Json.l(ud, "days", 0) + 1); }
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
            log("race_finish", "", "", inst.id, totalBet, def.name + " 勝ち馬:" + winner + " " + n + "頭" + (auto ? "(自動)" : ""), "sys", closeMs);
        } catch (RuntimeException ex) { errors++; }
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
