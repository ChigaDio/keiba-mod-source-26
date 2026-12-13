package com.keiba.core;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Webマイページのアカウント。ID は Minecraft のユーザー名。パスワードは最初にゲームへ入ったときにランダム生成して一度だけ見せ、
 * 保存するのは PBKDF2 のハッシュだけ。あとからWebやコマンドで変更・再発行できる。
 */
public final class Accounts {
    public static final int PBKDF2_ITER = 60_000;
    public static final int MIN_PASSWORD = 8, MAX_PASSWORD = 72;
    private static final String ALPHABET = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // 紛らわしい文字を除く
    private static final SecureRandom RNG = new SecureRandom();

    private final Store store;
    private final String ns;
    public long sessionTtlMs = 7L * 24 * 3600_000L;
    public int maxFails = 5;
    public long lockMs = 5 * 60_000L;

    private static final class Session { String uuid; long expires; }
    /** キーはトークンそのものではなく SHA-256(トークン)。メモリやファイルを見られてもログインに使えないようにする。 */
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private volatile boolean sessionsDirty;
    private static final String NS_SESS = "sessions";
    /** ログイン失敗の連続回数(キーは小文字のID)。再起動で消えてよい */
    private final Map<String, long[]> fails = new ConcurrentHashMap<>(); // [count, lockUntil]

    public Accounts(Store store) { this(store, Store.NS_ACCOUNTS); }
    /** ns を分けると、同じ仕組みで別のアカウント群(視聴者)を持てる。 */
    public Accounts(Store store, String ns) { this.store = store; this.ns = ns; loadSessions(); }

    /** 名前(小文字) → uuid の控え。ログインのたびに全アカウントを読み直さないため。最初に使うときに1回だけ作る。 */
    private Map<String, String> byName, nameOfUuid;

    private void ensureIndex() {
        if (byName != null) return;
        Map<String, String> a = new HashMap<>(), b = new HashMap<>();
        for (String id : store.ids(ns)) {
            Map<String, Object> m = store.getMap(ns, id);
            if (m == null) continue;
            String n = Json.str(m, "name", "");
            a.putIfAbsent(lower(n), id); b.put(id, n);
        }
        byName = a; nameOfUuid = b;
    }

    private void indexPut(String uuid, String name) {
        ensureIndex();
        String old = nameOfUuid.put(uuid, name);
        if (old != null && uuid.equals(byName.get(lower(old)))) byName.remove(lower(old));
        byName.put(lower(name), uuid);
    }

    /**
     * 本人がIDとパスワードを決めて作る(視聴者用)。成功なら null、失敗なら理由。
     * パスワードの条件は変更時と同じ。IDの重複は大文字小文字を区別しない。
     */
    public synchronized String create(String uuid, String name, String pw, long nowMs) {
        if (uuid == null || uuid.isEmpty() || name == null || name.isBlank()) return "IDを入力してください";
        if (store.getMap(ns, uuid) != null || uuidOfName(name) != null) return "そのIDはすでに使われています";
        String bad = validatePassword(pw);
        if (bad != null) return bad;
        write(uuid, name, pw, nowMs, nowMs);
        return null;
    }

    public synchronized int count() { return store.ids(ns).size(); }

    // ------------------------------------------------------------------ 作成・変更

    public static String randomPassword(int len) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < len; i++) sb.append(ALPHABET.charAt(RNG.nextInt(ALPHABET.length())));
        return sb.toString();
    }

    public synchronized boolean exists(String uuid) { return store.getMap(ns, uuid) != null; }

    /**
     * ゲームにログインしたとき。アカウントが無ければ作ってパスワードを返す(これが唯一パスワードを見られる機会)。
     * すでにあれば、ユーザー名の変更だけ反映して null を返す。
     */
    public synchronized String provision(String uuid, String name, long nowMs) {
        if (uuid == null || uuid.isEmpty() || name == null || name.isBlank()) return null;
        Map<String, Object> cur = store.getMap(ns, uuid);
        if (cur != null) {
            if (!name.equals(Json.str(cur, "name", ""))) { cur.put("name", name); store.putMap(ns, uuid, cur); indexPut(uuid, name); }
            return null;
        }
        String pw = randomPassword(12);
        write(uuid, name, pw, nowMs, nowMs);
        return pw;
    }

    /** パスワードを再発行して返す(ゲーム内コマンド・管理者用)。アカウントが無ければ作る。ログイン中のセッションは破棄。 */
    public synchronized String reset(String uuid, String name, long nowMs) {
        Map<String, Object> cur = store.getMap(ns, uuid);
        String pw = randomPassword(12);
        long created = cur == null ? nowMs : Json.l(cur, "createdMs", nowMs);
        write(uuid, name != null && !name.isBlank() ? name : cur == null ? uuid : Json.str(cur, "name", uuid), pw, created, nowMs);
        logoutAll(uuid);
        fails.remove(lower(Json.str(store.getMap(ns, uuid), "name", "")));
        return pw;
    }

    /** 本人が変更。現在のパスワードが合っていて、新しいものが条件を満たすとき成功(null)。 */
    public synchronized String change(String uuid, String oldPw, String newPw, long nowMs) {
        Map<String, Object> cur = store.getMap(ns, uuid);
        if (cur == null) return "アカウントがありません";
        if (!verify(cur, oldPw)) return "現在のパスワードが違います";
        String bad = validatePassword(newPw);
        if (bad != null) return bad;
        write(uuid, Json.str(cur, "name", uuid), newPw, Json.l(cur, "createdMs", nowMs), nowMs);
        return null;
    }

    public static String validatePassword(String pw) {
        if (pw == null || pw.length() < MIN_PASSWORD) return "パスワードは" + MIN_PASSWORD + "文字以上にしてください";
        if (pw.length() > MAX_PASSWORD) return "パスワードは" + MAX_PASSWORD + "文字までです";
        for (int i = 0; i < pw.length(); i++) if (pw.charAt(i) < 32) return "使えない文字が含まれています";
        boolean letter = false, digit = false;
        for (int i = 0; i < pw.length(); i++) { char c = pw.charAt(i); if (Character.isLetter(c)) letter = true; if (Character.isDigit(c)) digit = true; }
        if (!letter || !digit) return "英字と数字を両方含めてください";
        return null;
    }

    private void write(String uuid, String name, String pw, long createdMs, long changedMs) {
        byte[] salt = new byte[16]; RNG.nextBytes(salt);
        store.putMap(ns, uuid, Json.map("uuid", uuid, "name", name, "salt", hex(salt), "iter", PBKDF2_ITER,
                "hash", hex(hash(pw, salt, PBKDF2_ITER)), "createdMs", createdMs, "changedMs", changedMs));
        indexPut(uuid, name);
    }

    /** パスワードの検査(PBKDF2)は重いので、同時に走らせる数を絞る。入りきらない分は待たせず断る(画面側が数秒後に入り直す)。 */
    public static final java.util.concurrent.Semaphore HASH_SLOTS = new java.util.concurrent.Semaphore(Math.max(2, Runtime.getRuntime().availableProcessors() / 2));

    private static byte[] hash(String pw, byte[] salt, int iter) {
        try {
            SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return f.generateSecret(new PBEKeySpec(pw.toCharArray(), salt, iter, 256)).getEncoded();
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    private static boolean verify(Map<String, Object> acc, String pw) {
        if (acc == null || pw == null) return false;
        byte[] salt = unhex(Json.str(acc, "salt", ""));
        byte[] want = unhex(Json.str(acc, "hash", ""));
        byte[] got = hash(pw, salt, (int) Json.l(acc, "iter", PBKDF2_ITER));
        return MessageDigest.isEqual(want, got);
    }

    // ------------------------------------------------------------------ ログイン・セッション

    private static String lower(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT); }

    public synchronized String uuidOfName(String name) {
        String key = lower(name);
        if (key.isEmpty()) return null;
        ensureIndex();
        return byName.get(key);
    }

    public synchronized String nameOf(String uuid) {
        if (uuid == null) return null;
        ensureIndex();
        return nameOfUuid.get(uuid);
    }

    public static final class LoginResult {
        public String token, uuid, error;
        public long retryAfterMs;
        /** true のとき、検査待ちが多すぎて断った(パスワードの間違いではない)。 */
        public boolean busy;
    }

    /** ID(Minecraftユーザー名)とパスワードで認証。成功ならセッショントークンを発行する。 */
    public LoginResult login(String name, String pw, long nowMs) {
        LoginResult r = new LoginResult();
        String key = lower(name);
        long[] f = fails.computeIfAbsent(key, k -> new long[2]);
        synchronized (f) {
            if (f[1] > nowMs) { r.error = "ログインに失敗しすぎました。しばらく待ってからやり直してください"; r.retryAfterMs = f[1] - nowMs; return r; }
            String uuid = uuidOfName(name);
            Map<String, Object> acc = uuid == null ? null : store.getMap(ns, uuid);
            boolean got;
            try { got = HASH_SLOTS.tryAcquire(400, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); got = false; }
            if (!got) { r.busy = true; r.error = "ただいま混み合っています。数秒後にもう一度お試しください"; r.retryAfterMs = 2000; return r; }
            boolean ok;
            try {
                // アカウントの有無で処理時間が変わらないようダミーの照合もする
                ok = acc != null ? verify(acc, pw) : dummyVerify(pw);
            } finally { HASH_SLOTS.release(); }
            if (!ok) {
                f[0]++;
                if (f[0] >= maxFails) { f[1] = nowMs + lockMs; f[0] = 0; }
                r.error = "IDまたはパスワードが違います";
                return r;
            }
            f[0] = 0; f[1] = 0;
            r.uuid = uuid; r.token = newSession(uuid, nowMs);
            return r;
        }
    }

    private static final byte[] DUMMY_SALT = new byte[16];
    private static boolean dummyVerify(String pw) { hash(pw == null ? "" : pw, DUMMY_SALT, PBKDF2_ITER); return false; }

    public String newSession(String uuid, long nowMs) {
        byte[] b = new byte[32]; RNG.nextBytes(b);
        String tok = hex(b);
        Session s = new Session(); s.uuid = uuid; s.expires = nowMs + sessionTtlMs;
        sessions.put(sha(tok), s);
        if (sessions.size() > 5000) sessions.values().removeIf(x -> x.expires < nowMs);
        markDirty();
        return tok;
    }

    /** トークンからプレイヤーUUID。無効・期限切れなら null。 */
    public String sessionUuid(String token, long nowMs) {
        if (token == null || token.length() != 64) return null;
        String key = sha(token);
        Session s = sessions.get(key);
        if (s == null) return null;
        if (s.expires < nowMs) { sessions.remove(key); markDirty(); return null; }
        return s.uuid;
    }

    public void logout(String token) { if (token != null && sessions.remove(sha(token)) != null) markDirty(); }

    public void logoutAll(String uuid) { if (sessions.values().removeIf(s -> s.uuid.equals(uuid))) markDirty(); }

    private static String sha(String tok) {
        try { return hex(MessageDigest.getInstance("SHA-256").digest(tok.getBytes(StandardCharsets.UTF_8))); }
        catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    // ---- ログインの保持(サーバーを再起動しても入り直しにならないように)。まとめて数秒に1回だけ書く

    private static final java.util.List<java.lang.ref.WeakReference<Accounts>> LIVE = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static java.util.concurrent.ScheduledExecutorService flusher;

    private void markDirty() {
        sessionsDirty = true;
        synchronized (Accounts.class) {
            if (flusher == null) {
                flusher = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "keiba-session-flush"); t.setDaemon(true); return t; });
                flusher.scheduleWithFixedDelay(() -> { for (java.lang.ref.WeakReference<Accounts> w : LIVE) { Accounts a = w.get(); if (a == null) LIVE.remove(w); else a.flushSessions(); } }, 3, 3, java.util.concurrent.TimeUnit.SECONDS);
                Runtime.getRuntime().addShutdownHook(new Thread(() -> { for (java.lang.ref.WeakReference<Accounts> w : LIVE) { Accounts a = w.get(); if (a != null) a.flushSessions(); } JsonFileStore.flushAll(); }));
            }
            boolean known = false;
            for (java.lang.ref.WeakReference<Accounts> w : LIVE) if (w.get() == this) { known = true; break; }
            if (!known) LIVE.add(new java.lang.ref.WeakReference<>(this));
        }
    }

    /** 全部のアカウント台帳のログイン一覧を、いま保存する(サーバーを止めるときに)。 */
    public static void flushAllSessions() { for (java.lang.ref.WeakReference<Accounts> w : LIVE) { Accounts a = w.get(); if (a != null) a.flushSessions(); } }

    /** 変更があったときだけ、いまのログイン一覧を保存する(期限切れは捨てる)。 */
    public void flushSessions() {
        if (!sessionsDirty) return;
        sessionsDirty = false;
        try {
            long now = System.currentTimeMillis();
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<String, Session> e : sessions.entrySet()) if (e.getValue().expires > now) out.put(e.getKey(), Json.map("u", e.getValue().uuid, "e", e.getValue().expires));
            store.putMap(NS_SESS, ns, out);
        } catch (RuntimeException e) { sessionsDirty = true; }
    }

    private void loadSessions() {
        try {
            Map<String, Object> m = store.getMap(NS_SESS, ns);
            if (m == null) return;
            long now = System.currentTimeMillis();
            for (Map.Entry<String, Object> e : m.entrySet()) {
                if (!(e.getValue() instanceof Map<?, ?> v)) continue;
                @SuppressWarnings("unchecked") Map<String, Object> vm = (Map<String, Object>) v;
                Session s = new Session(); s.uuid = Json.str(vm, "u", ""); s.expires = Json.l(vm, "e", 0);
                if (!s.uuid.isEmpty() && s.expires > now) sessions.put(e.getKey(), s);
            }
        } catch (RuntimeException e) { /* 読めなければ、みんな入り直すだけ */ }
    }

    // ------------------------------------------------------------------ util
    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    static byte[] unhex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
}
