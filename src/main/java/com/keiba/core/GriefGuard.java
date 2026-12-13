package com.keiba.core;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * 破壊・設置の荒らし対策(競馬場や牧場の「壊せない」保護とは別に、ワールド全体を見る)。
 *  - 短時間のブロック破壊/設置が多すぎる(範囲破壊の荒らし・チート)
 *  - TNT・溶岩バケツ・火打石の使いすぎ、初参加直後の使用(使い捨てアカウントでの放火・爆破)
 * 超えたら設定に従って 警告 / 取り消し / 取り消して一時ロック / キック。繰り返すとキック。
 * 判定は純粋なJava。ゲーム側(BlockEvent など)が check() を呼び、結果で取り消す。OPはゲーム側で対象外にする。
 * 注意: これは「止める」仕組みで、壊された後の巻き戻しはできない。巻き戻しが要るなら CoreProtect 系のMODを併用してください。
 */
public final class GriefGuard {
    public enum Kind { BREAK, PLACE, TNT, LAVA, FIRE }
    public enum Act { NONE, WARN, CANCEL, LOCK, KICK }

    public static final class Result {
        public final boolean cancel, kick; public final Act act; public final String tell;
        Result(Act a, String tell) { this.act = a; this.cancel = a == Act.CANCEL || a == Act.LOCK || a == Act.KICK; this.kick = a == Act.KICK; this.tell = tell; }
        static final Result OK = new Result(Act.NONE, "");
    }

    private static final class St {
        long winStart; int breaks, places; final ArrayDeque<Long> tnt = new ArrayDeque<>(), lava = new ArrayDeque<>(), fire = new ArrayDeque<>();
        int strikes; long strikeAt, lockUntil, lastTell; boolean struck;
    }

    private final Store store;
    private final Map<String, St> st = new ConcurrentHashMap<>();
    private final Map<String, Long> first = new ConcurrentHashMap<>();
    private final ArrayDeque<Object> log = new ArrayDeque<>();
    private volatile Consumer<String> logSink = s -> {};
    private long violations;

    public GriefGuard(Store store) {
        this.store = store;
        Map<String, Object> m = store.getMap(Store.NS_META, "griefseen");
        if (m != null) for (Map.Entry<String, Object> e : m.entrySet()) if (e.getValue() instanceof Number n) first.put(e.getKey(), n.longValue());
    }
    public void setLogSink(Consumer<String> s) { this.logSink = s == null ? x -> {} : s; }
    public static boolean enabled() { return TradeSettings.i("grief.enabled") == 1; }

    /** ログイン時に呼ぶ。初めて見たプレイヤーなら、その時刻を記録する(初参加直後の制限に使う)。 */
    public void noteJoin(String uuid, long now) {
        if (first.putIfAbsent(uuid, now) == null) {
            Map<String, Object> m = new LinkedHashMap<>();
            for (Map.Entry<String, Long> e : first.entrySet()) m.put(e.getKey(), e.getValue());
            store.putMap(Store.NS_META, "griefseen", m);
        }
    }

    public synchronized Result check(Kind kind, String uuid, String name, long now) {
        if (!enabled()) return Result.OK;
        St s = st.computeIfAbsent(uuid, k -> new St());
        if (s.lockUntil > now) {
            String t = now - s.lastTell > 3000 ? "いまは荒らし対策のため、ブロックの破壊・設置が制限されています(あと" + Math.max(1, (s.lockUntil - now + 59_999) / 60_000) + "分)" : "";
            if (!t.isEmpty()) s.lastTell = now;
            return new Result(Act.CANCEL, t);
        }
        long win = TradeSettings.l("grief.windowSec") * 1000L;
        if (now - s.winStart >= win || now < s.winStart) { s.winStart = now; s.breaks = 0; s.places = 0; s.struck = false; }
        String why = null;
        switch (kind) {
            case BREAK: s.breaks++; if (s.breaks > TradeSettings.i("grief.breakPerWindow")) why = "短時間に壊しすぎ"; break;
            case PLACE: s.places++; if (s.places > TradeSettings.i("grief.placePerWindow")) why = "短時間に置きすぎ"; break;
            case TNT: why = rate(s.tnt, now, TradeSettings.i("grief.tntPerMin"), "TNT", uuid); break;
            case LAVA: why = rate(s.lava, now, TradeSettings.i("grief.lavaPerMin"), "溶岩", uuid); break;
            case FIRE: why = rate(s.fire, now, TradeSettings.i("grief.firePerMin"), "放火", uuid); break;
        }
        if (why == null) return Result.OK;
        if (kind == Kind.BREAK || kind == Kind.PLACE) { if (s.struck) return new Result(act() == Act.WARN ? Act.NONE : Act.CANCEL, ""); s.struck = true; }
        // 違反を数える
        if (now - s.strikeAt > TradeSettings.l("grief.strikeResetMin") * 60_000L) s.strikes = 0;
        s.strikes++; s.strikeAt = now; violations++;
        Act a = act();
        int ks = TradeSettings.i("grief.strikesToKick");
        if (a != Act.WARN && a != Act.NONE && ks > 0 && s.strikes >= ks) a = Act.KICK;
        String detail = why + "(" + kind + ")";
        if (a == Act.LOCK) s.lockUntil = now + TradeSettings.l("grief.lockMin") * 60_000L;
        String tell = a == Act.KICK ? "荒らし対策のためキックされました(" + why + ")"
                : a == Act.LOCK ? "荒らし対策: " + why + "。" + TradeSettings.l("grief.lockMin") + "分間、破壊・設置を制限します"
                : "荒らし対策: " + why + "です" + (a == Act.CANCEL ? "(操作を取り消しました)" : "");
        synchronized (log) { log.addFirst(Json.map("ms", now, "name", name, "kind", kind.name(), "act", a.name(), "why", why, "strikes", s.strikes)); while (log.size() > 200) log.removeLast(); }
        logSink.accept(Guard.stamp(now) + " KEIBA-GUARD GRIEF player=" + name.replaceAll("\\s+", "_") + " kind=" + kind + " act=" + a + " why=" + why.replaceAll("\\s+", "_"));
        return new Result(a, tell);
    }

    private static Act act() { return Act.values()[Math.min(4, 1 + TradeSettings.i("grief.action"))]; }   // 0→WARN 1→CANCEL 2→LOCK 3→KICK

    /** 直近1分の回数。上限(0 は「使えない」)を超えたら理由を返す。初参加直後は使えない。 */
    private String rate(ArrayDeque<Long> q, long now, int perMin, String label, String uuid) {
        int nb = TradeSettings.i("grief.newbieMin");
        Long f = first.get(uuid);
        if (nb > 0 && f != null && now - f < nb * 60_000L) return "参加直後は" + label + "を使えません";
        while (!q.isEmpty() && now - q.peekFirst() > 60_000L) q.pollFirst();
        q.addLast(now);
        return q.size() > perMin ? label + "の使いすぎ" : null;
    }

    public synchronized void unlock(String uuid) { St s = st.get(uuid); if (s != null) { s.lockUntil = 0; s.strikes = 0; } }
    public synchronized boolean locked(String uuid, long now) { St s = st.get(uuid); return s != null && s.lockUntil > now; }

    public synchronized Map<String, Object> snapshot(long now) {
        List<Object> l; synchronized (log) { l = new ArrayList<>(log); }
        List<Object> locks = new ArrayList<>();
        for (Map.Entry<String, St> e : st.entrySet()) if (e.getValue().lockUntil > now) locks.add(Json.map("uuid", e.getKey(), "untilMs", e.getValue().lockUntil));
        return Json.map("enabled", enabled(), "events", l, "locks", locks, "violations", violations);
    }

    public synchronized void prune(long now) { st.values().removeIf(v -> v.lockUntil < now && now - v.winStart > 3_600_000L && now - v.strikeAt > 3_600_000L); }
}
