package com.keiba.core;

import java.util.*;

/**
 * 事務所(チーム)。配信者グループや仲間内の「厩舎」で、メンバーの馬の賞金・勝利を合算して今月と通算で競う(事務所対抗戦)。
 * 1人1つまで。リーダーが作り、メンバーは参加・脱退できる。
 */
public final class Teams {
    public static final String NS = "teams";
    private final GameData data;
    private final Map<String, Map<String, Object>> teams = new LinkedHashMap<>();
    private final Map<String, String> ofMember = new HashMap<>();
    private boolean loaded;
    private long seq;

    Teams(GameData data) { this.data = data; }

    public static final class Res {
        public final boolean ok; public final String message, id;
        Res(boolean ok, String m, String id) { this.ok = ok; this.message = m; this.id = id == null ? "" : id; }
    }

    @SuppressWarnings("unchecked")
    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        for (String id : data.store.ids(NS)) {
            Map<String, Object> m = data.store.getMap(NS, id);
            if (m == null) continue;
            teams.put(id, m);
            try { seq = Math.max(seq, Long.parseLong(id.substring(1))); } catch (RuntimeException ignored) { }
            for (String u : ((Map<String, Object>) m.getOrDefault("members", Map.of())).keySet()) ofMember.put(u, id);
        }
    }

    private void save(Map<String, Object> t) { data.store.putMap(NS, Json.str(t, "id", ""), t); }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> members(Map<String, Object> t) { return (Map<String, Object>) t.computeIfAbsent("members", k -> new LinkedHashMap<String, Object>()); }

    public synchronized String teamIdOf(String uuid) { load(); return ofMember.get(uuid); }

    public synchronized Res create(String leaderUuid, String leaderName, String name, String color, long now) {
        load();
        String n = name == null ? "" : name.trim();
        if (n.length() < 2 || n.length() > 14) return new Res(false, "事務所の名前は2〜14文字にしてください", "");
        if (ofMember.containsKey(leaderUuid)) return new Res(false, "すでに事務所に入っています(先に抜けてください)", "");
        for (Map<String, Object> t : teams.values()) if (Json.str(t, "name", "").equalsIgnoreCase(n)) return new Res(false, "同じ名前の事務所があります", "");
        Map<String, Object> t = Json.map("id", "t" + (++seq), "name", n, "leader", leaderUuid, "color", color == null || !color.matches("#[0-9a-fA-F]{6}") ? "#3b6ea5" : color,
                "created", now, "members", new LinkedHashMap<String, Object>(), "months", new LinkedHashMap<String, Object>(), "all", stat());
        members(t).put(leaderUuid, leaderName);
        teams.put(Json.str(t, "id", ""), t); ofMember.put(leaderUuid, Json.str(t, "id", ""));
        save(t);
        data.news.add("info", "新しい事務所「" + n + "」が発足しました(代表 " + leaderName + ")", "team:" + Json.str(t, "id", ""), now);
        return new Res(true, "事務所「" + n + "」を作りました", Json.str(t, "id", ""));
    }

    public synchronized Res join(String teamId, String uuid, String name) {
        load();
        Map<String, Object> t = teams.get(teamId);
        if (t == null) return new Res(false, "事務所が見つかりません", "");
        if (ofMember.containsKey(uuid)) return new Res(false, "すでに事務所に入っています", "");
        if (members(t).size() >= 30) return new Res(false, "この事務所は満員です(30人まで)", "");
        members(t).put(uuid, name); ofMember.put(uuid, teamId); save(t);
        return new Res(true, "「" + Json.str(t, "name", "") + "」に入りました", teamId);
    }

    public synchronized Res leave(String uuid) {
        load();
        String id = ofMember.get(uuid);
        if (id == null) return new Res(false, "事務所に入っていません", "");
        Map<String, Object> t = teams.get(id);
        members(t).remove(uuid); ofMember.remove(uuid);
        if (uuid.equals(Json.str(t, "leader", ""))) {
            if (members(t).isEmpty()) { teams.remove(id); data.store.delete(NS, id); return new Res(true, "事務所を解散しました", ""); }
            t.put("leader", members(t).keySet().iterator().next());   // 次のメンバーが代表を継ぐ
        }
        save(t);
        return new Res(true, "事務所を抜けました", "");
    }

    public synchronized Res kick(String leaderUuid, String targetUuid, boolean admin) {
        load();
        String id = ofMember.get(targetUuid);
        if (id == null) return new Res(false, "そのメンバーはいません", "");
        Map<String, Object> t = teams.get(id);
        if (!admin && !leaderUuid.equals(Json.str(t, "leader", ""))) return new Res(false, "代表だけが外せます", "");
        if (targetUuid.equals(Json.str(t, "leader", ""))) return new Res(false, "代表は外せません", "");
        members(t).remove(targetUuid); ofMember.remove(targetUuid); save(t);
        return new Res(true, "メンバーを外しました", id);
    }

    public synchronized Res delete(String teamId) {
        load();
        Map<String, Object> t = teams.remove(teamId);
        if (t == null) return new Res(false, "事務所が見つかりません", "");
        for (String u : members(t).keySet()) ofMember.remove(u);
        data.store.delete(NS, teamId);
        return new Res(true, "削除しました", "");
    }

    private static Map<String, Object> stat() { return Json.map("runs", 0, "wins", 0, "g1", 0, "prize", 0L); }

    @SuppressWarnings("unchecked")
    synchronized void credit(String ownerUuid, boolean win, boolean g1, long prize, long now) {
        load();
        String id = ofMember.get(ownerUuid);
        if (id == null) return;
        Map<String, Object> t = teams.get(id);
        String mk = Records.monthKey(now);
        Map<String, Object> months = (Map<String, Object>) t.computeIfAbsent("months", k -> new LinkedHashMap<String, Object>());
        for (Map<String, Object> s : new Map[]{(Map<String, Object>) t.computeIfAbsent("all", k -> stat()), (Map<String, Object>) months.computeIfAbsent(mk, k -> stat())}) {
            s.put("runs", Json.i(s, "runs", 0) + 1); s.put("wins", Json.i(s, "wins", 0) + (win ? 1 : 0)); s.put("g1", Json.i(s, "g1", 0) + (g1 ? 1 : 0)); s.put("prize", Json.l(s, "prize", 0) + prize);
        }
        while (months.size() > 12) months.remove(months.keySet().iterator().next());
        save(t);
    }

    /** 事務所ランキング。period = month | all。 */
    @SuppressWarnings("unchecked")
    public synchronized List<Object> ranking(String period, long now) {
        load();
        String mk = Records.monthKey(now);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> t : teams.values()) {
            Map<String, Object> s = period.equals("all") ? (Map<String, Object>) t.get("all") : (Map<String, Object>) ((Map<String, Object>) t.getOrDefault("months", Map.of())).get(mk);
            if (s == null) s = stat();
            rows.add(Json.map("id", Json.str(t, "id", ""), "name", Json.str(t, "name", ""), "color", Json.str(t, "color", ""), "members", members(t).size(),
                    "runs", Json.i(s, "runs", 0), "wins", Json.i(s, "wins", 0), "g1", Json.i(s, "g1", 0), "prize", Json.l(s, "prize", 0)));
        }
        rows.sort(Comparator.comparingLong((Map<String, Object> r) -> -Json.l(r, "prize", 0)).thenComparingInt(r -> -Json.i(r, "wins", 0)).thenComparing(r -> Json.str(r, "name", "")));
        List<Object> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) { Map<String, Object> r = new LinkedHashMap<>(rows.get(i)); r.put("rank", i + 1); out.add(r); }
        return out;
    }

    @SuppressWarnings("unchecked")
    public synchronized Map<String, Object> view(String teamId) {
        load();
        Map<String, Object> t = teams.get(teamId);
        if (t == null) return null;
        List<Object> ms = new ArrayList<>();
        for (Map.Entry<String, Object> e : members(t).entrySet()) ms.add(Json.map("name", String.valueOf(e.getValue()), "leader", e.getKey().equals(Json.str(t, "leader", ""))));
        return Json.map("id", teamId, "name", Json.str(t, "name", ""), "color", Json.str(t, "color", ""), "members", ms, "all", t.get("all"), "created", Json.l(t, "created", 0));
    }

    public synchronized List<Object> all() { load(); List<Object> l = new ArrayList<>(); for (String id : teams.keySet()) l.add(view(id)); return l; }
    public synchronized boolean isLeader(String uuid) { load(); String id = ofMember.get(uuid); return id != null && uuid.equals(Json.str(teams.get(id), "leader", "")); }
    @SuppressWarnings("unchecked")
    public synchronized List<String> memberUuids(String teamId) { load(); Map<String, Object> t = teams.get(teamId); return t == null ? List.of() : new ArrayList<>(members(t).keySet()); }
}
