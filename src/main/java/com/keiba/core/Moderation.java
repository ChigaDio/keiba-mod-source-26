package com.keiba.core;

import java.util.*;

/**
 * 管理画面からの「キック・BAN・解除」の依頼キュー。管理Webはゲームのプレイヤー一覧に触れないので、ここに積み、
 * ゲーム側(サーバーのtick)が1秒おきに取り出して実行する。ゲームが無い環境(単体起動)では実行されないので、
 * 実行された数は processed で分かる。
 */
public final class Moderation {
    public static final class Action {
        public final long id; public final String type, name, reason; public final long ms;
        Action(long id, String type, String name, String reason, long ms) { this.id = id; this.type = type; this.name = name; this.reason = reason; this.ms = ms; }
    }
    public static final Set<String> TYPES = Set.of("kick", "ban", "pardon");

    private final ArrayDeque<Action> q = new ArrayDeque<>();
    private long seq, processed;
    private final ArrayDeque<Object> history = new ArrayDeque<>();

    public synchronized long push(String type, String name, String reason, long now) {
        if (!TYPES.contains(type)) throw new IllegalArgumentException("対応していない操作です: " + type);
        String n = name == null ? "" : name.trim();
        if (!n.matches("[A-Za-z0-9_]{1,16}")) throw new IllegalArgumentException("プレイヤー名(Minecraftのユーザー名)で指定してください");
        String r = reason == null ? "" : reason.replaceAll("[\\p{Cntrl}]", " ").trim();
        if (r.length() > 100) r = r.substring(0, 100);
        if (q.size() >= 200) throw new IllegalStateException("依頼がたまっています");
        q.addLast(new Action(++seq, type, n, r, now));
        return seq;
    }
    /** ゲーム側が呼ぶ。たまっている依頼を全部返して空にする。 */
    public synchronized List<Action> drain(long now) {
        List<Action> l = new ArrayList<>(q); q.clear();
        for (Action a : l) { processed++; history.addFirst(Json.map("ms", now, "type", a.type, "name", a.name, "reason", a.reason)); }
        while (history.size() > 50) history.removeLast();
        return l;
    }
    public synchronized Map<String, Object> snapshot() { return Json.map("pending", q.size(), "processed", processed, "history", new ArrayList<>(history)); }
}
