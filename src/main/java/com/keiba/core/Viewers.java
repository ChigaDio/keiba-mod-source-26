package com.keiba.core;

import java.util.*;

/**
 * 視聴者アカウント。Minecraftに入らない人が、Web/アプリから自分でIDとパスワードを作って遊ぶ。
 * 初期残金と定期収入(ログインしていなくても溜まる)があり、馬券・一口馬主・応援ができる。
 * 通貨は内部の仮想ポイントのG。現実のお金とは一切つながらない(換金・課金の仕組みは無い)。
 * ウォレットIDは "viewer:<id小文字>"。
 */
public final class Viewers {
    public static final String PREFIX = "viewer:";
    public static final String NS = "viewers";
    public static boolean isViewer(String uuid) { return uuid != null && uuid.startsWith(PREFIX); }

    private final GameData data;
    private final Economy eco;
    private final Accounts accounts;       // 視聴者のアカウント(別の名前空間)
    private final Accounts players;        // プレイヤーのアカウント(IDの重複を避ける。null可)
    private final Deque<Long> registrations = new ArrayDeque<>();

    public Viewers(GameData data, Economy eco, Accounts players) {
        this.data = data; this.eco = eco; this.players = players; this.accounts = new Accounts(data.store, NS + "-acc");
    }

    public Accounts accounts() { return accounts; }

    public static final class Result {
        public String error, token, uuid, name;
        public long retryAfterMs;
        /** 検査待ちが多くて断った(パスワードの間違いではない)。 */
        public boolean busy;
    }

    private static String lower(String s) { return s.toLowerCase(Locale.ROOT); }
    public static String uuidFor(String name) { return PREFIX + lower(name.trim()); }

    public static String validateName(String name) {
        String n = name == null ? "" : name.trim();
        if (n.length() < 3 || n.length() > 16) return "IDは3〜16文字にしてください";
        if (!n.matches("[\\p{L}\\p{N}_\\-]+")) return "IDに使えるのは、文字・数字・「_」・「-」だけです";
        return null;
    }

    // ------------------------------------------------------------------ 登録・ログイン

    public Result register(String name, String pw, long now) {
        Result r = new Result();
        String bad = validateName(name);
        if (bad != null) { r.error = bad; return r; }
        String n = name.trim();
        synchronized (this) {
            while (!registrations.isEmpty() && now - registrations.peekFirst() > 3600_000L) registrations.pollFirst();
            if (registrations.size() >= TradeSettings.i("viewer.registerPerHour")) { r.error = "いま新規登録が混み合っています。しばらくしてからやり直してください"; r.retryAfterMs = 600_000L; return r; }
            if (accounts.count() >= TradeSettings.i("viewer.maxAccounts")) { r.error = "視聴者アカウントの上限に達しています"; return r; }
            if (players != null && players.uuidOfName(n) != null) { r.error = "そのIDはすでに使われています"; return r; }
            String uuid = uuidFor(n);
            String err = accounts.create(uuid, n, pw, now);
            if (err != null) { r.error = err; return r; }
            registrations.addLast(now);
            eco.setBalance(uuid, TradeSettings.l("viewer.startG"));
            data.store.putMap(NS, uuid, Json.map("created", now, "lastIncome", now, "caster", false, "cheerDay", -1L, "cheerUsed", 0));
            r.uuid = uuid; r.name = n; r.token = accounts.newSession(uuid, now);
            data.kpi.log("viewer_register", uuid, n, null, 0, "", "web", now);
        }
        return r;
    }

    public Result login(String name, String pw, long now) {
        Result r = new Result();
        Accounts.LoginResult lr = accounts.login(name == null ? "" : name.trim(), pw == null ? "" : pw, now);
        if (lr.error != null) { r.error = lr.error; r.retryAfterMs = lr.retryAfterMs; r.busy = lr.busy; return r; }
        r.token = lr.token; r.uuid = lr.uuid; r.name = accounts.nameOf(lr.uuid);
        return r;
    }

    /** トークンから視聴者UUID(無効なら null)。定期収入もここで受け取る。 */
    public String session(String token, long now) {
        String uuid = accounts.sessionUuid(token, now);
        if (uuid != null) accrue(uuid, now);
        return uuid;
    }

    public void logout(String token) { accounts.logout(token); }
    public String nameOf(String uuid) { return accounts.nameOf(uuid); }
    public String changePassword(String uuid, String oldPw, String newPw, long now) { return accounts.change(uuid, oldPw, newPw, now); }

    // ------------------------------------------------------------------ 定期収入

    /** 溜まっている定期収入を受け取る(最大 viewer.incomeCap 回ぶん)。受け取った額。 */
    /** 次に確かめる時刻(視聴者ごと)。毎回の通信でファイルを読み直さないため。設定が変わっても最大1分で反映される。 */
    private final java.util.concurrent.ConcurrentHashMap<String, Long> accrueDue = new java.util.concurrent.ConcurrentHashMap<>();

    public long accrue(String uuid, long now) {
        Long due = accrueDue.get(uuid);
        if (due != null && now < due) return 0;
        return accrueNow(uuid, now);
    }

    private synchronized long accrueNow(String uuid, long now) {
        Map<String, Object> d = data.store.getMap(NS, uuid);
        if (d == null) return 0;
        long interval = TradeSettings.l("viewer.incomeMin") * 60_000L, last = Json.l(d, "lastIncome", now);
        long periods = interval <= 0 ? 0 : (now - last) / interval;
        long give = 0;
        if (periods > 0) {
            long cap = TradeSettings.l("viewer.incomeCap");
            long use = Math.min(periods, cap);
            give = use * TradeSettings.l("viewer.incomeG");
            long ceiling = TradeSettings.l("viewer.incomeCeiling");
            if (ceiling > 0 && eco.balance(uuid) >= ceiling) give = 0;
            d.put("lastIncome", periods > cap ? now : last + periods * interval);
        }
        long relief = TradeSettings.l("viewer.relief");
        if (relief > 0 && give > 0 && eco.balance(uuid) + give < relief) give = relief - eco.balance(uuid);   // 足りない分は補う
        if (give > 0) { eco.deposit(uuid, give); data.store.putMap(NS, uuid, d); try { data.kpi.log("viewer_income", uuid, "", null, give, "", "sys", now); } catch (RuntimeException ignored) { /* 記録の失敗で止めない */ } }
        long nextAt = Json.l(d, "lastIncome", now) + interval;
        accrueDue.put(uuid, interval <= 0 ? now + 60_000L : periods > 0 && give == 0 ? now + 10_000L : Math.min(Math.max(nextAt, now + 1000L), now + 60_000L));
        return give;
    }

    public synchronized long nextIncomeMs(String uuid, long now) {
        Map<String, Object> d = data.store.getMap(NS, uuid);
        if (d == null) return 0;
        return Json.l(d, "lastIncome", now) + TradeSettings.l("viewer.incomeMin") * 60_000L;
    }

    // ------------------------------------------------------------------ 応援(演出だけ。馬の強さには影響しない)

    private long dayIndex(long now) { return Ops.active() && TradeSettings.l("viewer.dayHours") == 24 ? Ops.dayIndex(now) : now / (TradeSettings.l("viewer.dayHours") * 3600_000L); }   // 営業時間を使っているときの「1日」は営業日

    public synchronized int cheersLeft(String uuid, long now) {
        Map<String, Object> d = data.store.getMap(NS, uuid);
        if (d == null) return 0;
        int limit = TradeSettings.i("viewer.cheerPerDay");
        return Json.l(d, "cheerDay", -1) == dayIndex(now) ? Math.max(0, limit - Json.i(d, "cheerUsed", 0)) : limit;
    }

    public synchronized String cheer(String uuid, String horseId, long now) {
        Map<String, Object> d = data.store.getMap(NS, uuid);
        if (d == null) return "ログインしてください";
        if (cheersLeft(uuid, now) <= 0) return "今日の応援はここまでです";
        long day = dayIndex(now);
        d.put("cheerUsed", (Json.l(d, "cheerDay", -1) == day ? Json.i(d, "cheerUsed", 0) : 0) + 1); d.put("cheerDay", day);
        data.store.putMap(NS, uuid, d);
        Map<String, Object> c = data.store.getMap(NS + "-cheer", horseId);
        data.store.putMap(NS + "-cheer", horseId, Json.map("n", (c == null ? 0 : Json.i(c, "n", 0)) + 1));
        return null;
    }

    public synchronized int cheerCount(String horseId) {
        Map<String, Object> c = data.store.getMap(NS + "-cheer", horseId);
        return c == null ? 0 : Json.i(c, "n", 0);
    }

    // ------------------------------------------------------------------ 実況席(管理者が許可した視聴者だけが書ける)

    public synchronized boolean isCaster(String uuid) {
        Map<String, Object> d = data.store.getMap(NS, uuid);
        return d != null && Json.b(d, "caster", false);
    }

    public synchronized boolean setCaster(String uuid, boolean on) {
        Map<String, Object> d = data.store.getMap(NS, uuid);
        if (d == null) return false;
        d.put("caster", on); data.store.putMap(NS, uuid, d);
        return true;
    }

    private final Deque<Map<String, Object>> cast = new ArrayDeque<>();
    private long castSeq;

    public synchronized String cast(String uuid, String instanceId, String text, long now) {
        if (!isCaster(uuid)) return "実況席に座る許可がありません";
        String t = text == null ? "" : text.trim();
        if (t.isEmpty() || t.length() > 80) return "実況は1〜80文字にしてください";
        cast.addFirst(Json.map("id", ++castSeq, "ms", now, "name", nameOf(uuid), "instance", instanceId == null ? "" : instanceId, "text", t));
        while (cast.size() > 60) cast.pollLast();
        return null;
    }

    public synchronized List<Object> castFeed(String instanceId, long afterId, int limit) {
        List<Object> out = new ArrayList<>();
        for (Map<String, Object> m : cast) {
            if (Json.l(m, "id", 0) <= afterId) continue;
            if (!instanceId.isEmpty() && !instanceId.equals(Json.str(m, "instance", "")) && !Json.str(m, "instance", "").isEmpty()) continue;
            out.add(m);
            if (out.size() >= limit) break;
        }
        return out;
    }

    // ------------------------------------------------------------------ 管理

    public synchronized List<Object> list(int limit) {
        List<Object> out = new ArrayList<>();
        List<String> ids = new ArrayList<>(data.store.ids(NS));
        for (String id : ids) {
            Map<String, Object> d = data.store.getMap(NS, id);
            if (d == null) continue;
            out.add(Json.map("uuid", id, "name", accounts.nameOf(id), "balance", eco.balance(id), "created", Json.l(d, "created", 0), "caster", Json.b(d, "caster", false)));
        }
        out.sort(Comparator.comparingLong((Object o) -> -Json.l((Map<String, Object>) o, "created", 0)));
        return new ArrayList<>(out.subList(0, Math.min(limit, out.size())));
    }

    public synchronized int count() { return data.store.ids(NS).size(); }

    public synchronized boolean delete(String uuid) {
        if (data.store.getMap(NS, uuid) == null) return false;
        accounts.logoutAll(uuid);
        data.store.delete(NS, uuid);
        data.store.delete(NS + "-acc", uuid);
        return true;
    }

    public synchronized String resetPassword(String uuid, long now) {
        if (data.store.getMap(NS, uuid) == null) return null;
        return accounts.reset(uuid, accounts.nameOf(uuid), now);
    }
}
