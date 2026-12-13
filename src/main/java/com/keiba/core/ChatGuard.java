package com.keiba.core;

import java.text.Normalizer;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * チャットの荒らし対策。連投・コピペ・長文・同じ文字の連続・大文字だらけ・リンク・禁止ワード・使い捨てアカウントの即発言を止め、
 * 違反が重なると自動でミュート(回数が増えるほど長く)→キック。管理画面から、手動ミュート・ワードの追加削除ができる。
 * 判定は純粋なJava(ゲームに依存しない)。ゲーム側(ServerChatEvent)が check() を呼んで、allow=false なら発言を取り消す。
 */
public final class ChatGuard {
    private static final String M_MUTES = "chatmutes", M_WORDS = "chatwords";
    /** 初期の禁止ワード(最低限)。サーバーに合わせて管理画面で足してください。 */
    public static final List<String> DEFAULT_WORDS = List.of("discord.gg", "free nitro", "bit.ly", "t.me/", "line.me/ti", "出会い系", "副業で稼", "簡単に稼げ", "無料でプレゼント", "死ね", "殺すぞ", "kill yourself", "kys");

    public static final class Result {
        public final boolean allow, kick; public final String reason, tell;
        Result(boolean allow, boolean kick, String reason, String tell) { this.allow = allow; this.kick = kick; this.reason = reason; this.tell = tell; }
        static final Result OK = new Result(true, false, "", "");
    }

    private static final class St {
        long last; final ArrayDeque<Long> times = new ArrayDeque<>(); final Map<String, ArrayDeque<Long>> msgs = new HashMap<>();
        int strikes; long strikeAt; long joinMs;
    }
    private static final class Mute { String name, reason, by; long untilMs, atMs; boolean auto; }

    private final Store store;
    private final Map<String, St> st = new ConcurrentHashMap<>();
    private final Map<String, Mute> mutes = new LinkedHashMap<>();
    private final List<String> words = new ArrayList<>();
    private final ArrayDeque<Object> blockedLog = new ArrayDeque<>();
    private volatile Consumer<String> logSink = s -> {};
    private long blockedCount;

    public ChatGuard(Store store) { this.store = store; load(); }
    public void setLogSink(Consumer<String> s) { this.logSink = s == null ? x -> {} : s; }
    public static boolean enabled() { return TradeSettings.i("chat.enabled") == 1; }

    /** ログイン時に呼ぶ(初参加直後の発言制限の起点)。 */
    public void noteJoin(String uuid, long now) { st.computeIfAbsent(uuid, k -> new St()).joinMs = now; }

    private static final Pattern LINK = Pattern.compile("(?i)(https?\\s*:\\s*/\\s*/|www\\s*\\.|\\b[a-z0-9-]{2,}\\s*\\.\\s*(com|net|org|jp|gg|io|ly|me|xyz|ru|cn|tk|info|biz|cc|co|tv|app)\\b)");

    /** 発言を調べる。ここで状態(連投の記録・違反回数)も更新する。 */
    public synchronized Result check(String uuid, String name, String msg, long now) {
        if (!enabled()) return Result.OK;
        String text = msg == null ? "" : msg;
        Mute mu = mutes.get(uuid);
        if (mu != null) {
            if (mu.untilMs != 0 && mu.untilMs <= now) { mutes.remove(uuid); saveMutes(); }
            else {
                // 自動ミュート中に言い続ける人は、違反として数える(たまったらキック)
                if (mu.auto) {
                    St ms = st.computeIfAbsent(uuid, k -> new St());
                    ms.strikes++; ms.strikeAt = now;
                    int ks0 = TradeSettings.i("chat.kickStrikes");
                    if (ks0 > 0 && ms.strikes >= ks0) { ms.strikes = 0; mutes.remove(uuid); saveMutes(); return block(name, text, "ミュート中に発言を続けた", "チャットの違反が多いためキックされました", now, true); }
                }
                return block(name, text, "ミュート中", "あなたはミュートされています" + (mu.untilMs == 0 ? "" : "(あと" + Math.max(1, (mu.untilMs - now + 59_999) / 60_000) + "分)") + (mu.reason.isEmpty() ? "" : ": " + mu.reason), now, false);
            }
        }
        St s = st.computeIfAbsent(uuid, k -> new St());
        int newbie = TradeSettings.i("chat.newbieSec");
        if (newbie > 0 && s.joinMs > 0 && now - s.joinMs < newbie * 1000L) return block(name, text, "参加直後", "参加してから" + newbie + "秒は発言できません", now, false);

        String why = null;
        String norm = norm(text);
        if (text.length() > TradeSettings.i("chat.maxLen")) why = "長すぎる発言";
        else if (now - s.last < TradeSettings.i("chat.minIntervalMs")) why = "連投が速すぎる";
        if (why == null) {
            long bw = TradeSettings.l("chat.burstWindowSec") * 1000L;
            while (!s.times.isEmpty() && now - s.times.peekFirst() > bw) s.times.pollFirst();
            if (s.times.size() >= TradeSettings.i("chat.burstCount")) why = "短時間に発言しすぎ";
        }
        if (why == null) {
            long dw = TradeSettings.l("chat.dupWindowSec") * 1000L;
            ArrayDeque<Long> d = s.msgs.computeIfAbsent(norm, k -> new ArrayDeque<>());
            while (!d.isEmpty() && now - d.peekFirst() > dw) d.pollFirst();
            if (d.size() >= TradeSettings.i("chat.dupMax")) why = "同じ発言の連投";
            if (s.msgs.size() > 40) s.msgs.keySet().removeIf(k -> s.msgs.get(k).isEmpty());
        }
        if (why == null && repeatRun(text) > TradeSettings.i("chat.maxRepeatChars")) why = "同じ文字の連続";
        if (why == null && caps(text) > TradeSettings.i("chat.capsPct")) why = "大文字だらけ";
        if (why == null && TradeSettings.i("chat.blockLinks") == 1 && LINK.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC)).find()) why = "リンクの投稿";
        if (why == null && TradeSettings.i("chat.wordFilter") == 1) {
            for (String w : words) if (!w.isEmpty() && norm.contains(norm(w))) { why = "禁止ワード"; break; }
        }
        if (why == null) {
            s.last = now; s.times.addLast(now); s.msgs.computeIfAbsent(norm, k -> new ArrayDeque<>()).addLast(now);
            return Result.OK;
        }
        // 違反: 回数を数えて、ミュート→キック
        if (now - s.strikeAt > TradeSettings.l("chat.strikeResetMin") * 60_000L) s.strikes = 0;
        s.strikes++; s.strikeAt = now;
        boolean soft = why.equals("連投が速すぎる");           // 速すぎる連投は、取り消すだけ(うっかりでミュートしない)
        int ks = TradeSettings.i("chat.kickStrikes");
        if (!soft && ks > 0 && s.strikes >= ks) { s.strikes = 0; return block(name, text, why, "チャットの違反が多いためキックされました", now, true); }
        if (!soft && s.strikes >= 3) {
            long min = Math.min(TradeSettings.l("chat.muteMaxMin"), TradeSettings.l("chat.muteMin") << Math.min(20, s.strikes - 3));
            muteInner(uuid, name, min, why, "自動", true, now);
            return block(name, text, why, "チャットの違反が続いたため" + min + "分ミュートします(" + why + ")", now, false);
        }
        return block(name, text, why, "その発言は送れません(" + why + ")" + (!soft && s.strikes == 2 ? "。次は一時ミュートになります" : ""), now, false);
    }

    private Result block(String name, String text, String why, String tell, long now, boolean kick) {
        blockedCount++;
        synchronized (blockedLog) { blockedLog.addFirst(Json.map("ms", now, "name", name, "text", text.length() > 80 ? text.substring(0, 80) + "…" : text, "why", why)); while (blockedLog.size() > 100) blockedLog.removeLast(); }
        logSink.accept(Guard.stamp(now) + " KEIBA-GUARD CHAT player=" + name.replaceAll("\\s+", "_") + " why=" + why.replaceAll("\\s+", "_") + (kick ? " kick=1" : ""));
        return new Result(false, kick, why, tell);
    }

    // ------------------------------------------------------------------ 文字の正規化・判定

    /** 全角→半角、小文字、記号と空白を消す。「ｄｉｓｃｏｒｄ．ｇｇ」「d i s c o r d . g g」を同じにする。 */
    static String norm(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n.length(); i++) { char c = n.charAt(i); if (Character.isLetterOrDigit(c) || c == '/') b.append(c); }
        return b.toString();
    }
    static int repeatRun(String s) {
        int best = 0, run = 0; char prev = 0;
        for (int i = 0; i < s.length(); i++) { char c = s.charAt(i); if (c == prev) run++; else { run = 1; prev = c; } best = Math.max(best, run); }
        return best;
    }
    static int caps(String s) {
        int letters = 0, up = 0;
        for (int i = 0; i < s.length(); i++) { char c = s.charAt(i); if (c < 128 && Character.isLetter(c)) { letters++; if (Character.isUpperCase(c)) up++; } }
        return letters < 10 ? 0 : up * 100 / letters;
    }

    // ------------------------------------------------------------------ ミュート・禁止ワード(管理画面から)

    public synchronized void mute(String uuid, String name, long minutes, String reason, String by, long now) { muteInner(uuid, name, minutes, reason, by, false, now); }
    private void muteInner(String uuid, String name, long minutes, String reason, String by, boolean auto, long now) {
        Mute m = new Mute(); m.name = name; m.reason = reason == null ? "" : reason; m.by = by; m.auto = auto; m.atMs = now; m.untilMs = minutes <= 0 ? 0 : now + minutes * 60_000L;
        mutes.put(uuid, m); saveMutes();
        logSink.accept(Guard.stamp(now) + " KEIBA-GUARD MUTE player=" + name.replaceAll("\\s+", "_") + " min=" + minutes + " reason=" + m.reason.replaceAll("\\s+", "_"));
    }
    public synchronized boolean unmute(String uuid) { st.computeIfPresent(uuid, (k, v) -> { v.strikes = 0; return v; }); boolean r = mutes.remove(uuid) != null; if (r) saveMutes(); return r; }
    public synchronized boolean isMuted(String uuid, long now) { Mute m = mutes.get(uuid); return m != null && (m.untilMs == 0 || m.untilMs > now); }

    public synchronized List<String> words() { return new ArrayList<>(words); }
    public synchronized void setWords(Collection<String> w) {
        words.clear();
        for (String x : w) { String t = x == null ? "" : x.trim(); if (!t.isEmpty() && t.length() <= 60 && !words.contains(t) && words.size() < 1000) words.add(t); }
        store.putMap(Store.NS_META, M_WORDS, Json.map("list", new ArrayList<Object>(words)));
    }

    public synchronized Map<String, Object> snapshot(long now) {
        List<Object> ml = new ArrayList<>();
        for (Map.Entry<String, Mute> e : mutes.entrySet()) {
            Mute m = e.getValue();
            if (m.untilMs != 0 && m.untilMs <= now) continue;
            ml.add(Json.map("uuid", e.getKey(), "name", m.name, "reason", m.reason, "by", m.by, "auto", m.auto, "atMs", m.atMs, "untilMs", m.untilMs));
        }
        List<Object> bl; synchronized (blockedLog) { bl = new ArrayList<>(blockedLog); }
        return Json.map("enabled", enabled(), "mutes", ml, "words", new ArrayList<Object>(words), "blocked", bl, "blockedCount", blockedCount);
    }

    public synchronized void prune(long now) { mutes.values().removeIf(m -> m.untilMs != 0 && m.untilMs <= now); st.values().removeIf(v -> now - v.last > 3_600_000L && now - v.strikeAt > 3_600_000L && now - v.joinMs > 3_600_000L); }

    private void load() {
        Map<String, Object> w = store.getMap(Store.NS_META, M_WORDS);
        if (w == null) words.addAll(DEFAULT_WORDS); else for (Object o : Json.list(w, "list")) words.add(String.valueOf(o));
        Map<String, Object> m = store.getMap(Store.NS_META, M_MUTES);
        if (m != null) for (Map.Entry<String, Object> e : m.entrySet()) {
            Map<String, Object> o = Json.obj0(e.getValue());
            Mute x = new Mute(); x.name = Json.str(o, "name", ""); x.reason = Json.str(o, "reason", ""); x.by = Json.str(o, "by", ""); x.auto = Json.b(o, "auto", false); x.atMs = Json.l(o, "atMs", 0); x.untilMs = Json.l(o, "untilMs", 0);
            mutes.put(e.getKey(), x);
        }
    }
    private void saveMutes() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Map.Entry<String, Mute> e : mutes.entrySet()) { Mute x = e.getValue(); m.put(e.getKey(), Json.map("name", x.name, "reason", x.reason, "by", x.by, "auto", x.auto, "atMs", x.atMs, "untilMs", x.untilMs)); }
        store.putMap(Store.NS_META, M_MUTES, m);
    }
}
