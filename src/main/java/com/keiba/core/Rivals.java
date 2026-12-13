package com.keiba.core;

import java.util.*;

/**
 * ライバルシステム。同じレースで「実力が近く」「着順も近い」対戦が重なった2頭を、自動でライバルにする。
 * プレイヤーの馬・コンピューター馬主の馬のどれでも組み合わせられる(馬の記録を持たない COM馬・ダミー馬は対象外)。
 *
 * 数える対戦(1レースに2頭が出たとき):
 *   ・出走頭数が rival.minField 以上
 *   ・2頭の能力の合計の差が、大きいほうの rival.powerPct % 以内(実力が近い)
 *   ・着順の差が rival.rankGap 以内(着順が近い)
 *   ・2頭とも着順が上位 rival.topPct % の内(最下位争いは数えない)
 * 成立: 数えた回数が rival.minMeets(既定3)に達したとき。2頭とも3着以内に入る接戦が rival.fastMeets(既定2)回でも成立。
 *       ただし1頭のライバルは最大 rival.maxPerHorse(既定4)まで(特別な関係にするため)。
 * 成立すると、その関係を表す「関係異名」(例: 「G1の紙一重のデッドヒート」)を、言葉の組み合わせから作る(7000通り以上)。
 */
public final class Rivals {
    public static final String NS = "rivals";

    private final Store store;
    private final Map<String, Map<String, Object>> pairs = new LinkedHashMap<>();
    private final Map<String, Set<String>> byHorse = new HashMap<>();
    private boolean loaded;

    public Rivals(Store store) { this.store = store; }

    /** 1レースで起きた出来事。NEW=ライバル成立、REMATCH=成立済みの2頭の再戦。 */
    public static final class Event {
        public final String type;
        public final Map<String, Object> rival;
        public final String winnerId;      // 2頭のうち先着した馬
        public final int rankA, rankB;     // a, b それぞれの着順
        Event(String type, Map<String, Object> rival, String winnerId, int ra, int rb) { this.type = type; this.rival = rival; this.winnerId = winnerId; rankA = ra; rankB = rb; }
        public boolean isNew() { return type.equals("NEW"); }
    }

    // ------------------------------------------------------------------ 保存

    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        for (String id : store.ids(NS)) {
            Map<String, Object> m = store.getMap(NS, id);
            if (m != null) index(m);
        }
    }

    private void index(Map<String, Object> m) {
        String key = Json.str(m, "key", "");
        pairs.put(key, m);
        byHorse.computeIfAbsent(Json.str(m, "a", ""), k -> new LinkedHashSet<>()).add(key);
        byHorse.computeIfAbsent(Json.str(m, "b", ""), k -> new LinkedHashSet<>()).add(key);
    }

    private void save(Map<String, Object> m) { store.putMap(NS, Json.str(m, "key", ""), m); }

    private void drop(String key) {
        Map<String, Object> m = pairs.remove(key);
        if (m == null) return;
        for (String h : new String[]{Json.str(m, "a", ""), Json.str(m, "b", "")}) { Set<String> s = byHorse.get(h); if (s != null) s.remove(key); }
        store.delete(NS, key);
    }

    static String keyOf(String x, String y) { return x.compareTo(y) <= 0 ? x + "__" + y : y + "__" + x; }

    // ------------------------------------------------------------------ レースの取り込み

    /** レース確定時。horses に入っている(記録のある)馬だけを対象にする。新しい出来事の一覧を返す。 */
    public synchronized List<Event> onRace(RaceFactory.Prepared p, Map<String, Horse> horses, long now) {
        load();
        List<Event> out = new ArrayList<>();
        if (p == null || p.result == null || p.field == null) return out;
        int n = p.field.size();
        if (n < TradeSettings.i("rival.minField") || p.result.rank == null) return out;
        double powerPct = TradeSettings.get("rival.powerPct") / 100.0;
        int gap = TradeSettings.i("rival.rankGap");
        int topRank = (int) Math.ceil(n * TradeSettings.get("rival.topPct") / 100.0);
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < n; i++) if (horses.containsKey(p.field.get(i).id)) idx.add(i);
        for (int x = 0; x < idx.size(); x++) for (int y = x + 1; y < idx.size(); y++) {
            int i = idx.get(x), j = idx.get(y);
            Entrant ea = p.field.get(i), eb = p.field.get(j);
            if (ea.id.equals(eb.id)) continue;
            int ri = p.result.rank[i], rj = p.result.rank[j];
            if (Math.abs(ri - rj) > gap || Math.max(ri, rj) > topRank) continue;
            int sa = ea.stats.total(), sb = eb.stats.total();
            if (Math.abs(sa - sb) > powerPct * Math.max(sa, sb)) continue;
            Event ev = record(p, horses.get(ea.id), horses.get(eb.id), ea, eb, ri, rj,
                    p.result.margin == null ? 0 : Math.abs(p.result.margin[i] - p.result.margin[j]), now);
            if (ev != null) out.add(ev);
        }
        evict();
        return out;
    }

    private Event record(RaceFactory.Prepared p, Horse h1, Horse h2, Entrant e1, Entrant e2, int r1, int r2, double marginGap, long now) {
        String key = keyOf(h1.id, h2.id);
        boolean swap = h1.id.compareTo(h2.id) > 0;
        Horse ha = swap ? h2 : h1, hb = swap ? h1 : h2;
        int ra = swap ? r2 : r1, rb = swap ? r1 : r2;
        Map<String, Object> m = pairs.get(key);
        boolean fresh = m == null;
        if (fresh) {
            m = Json.map("key", key, "a", ha.id, "b", hb.id, "meets", 0, "aw", 0, "bw", 0, "top3", 0, "photo", 0, "est", false, "title", "", "kind", "", "firstMs", now);
            index(m);
        }
        m.put("an", ha.name); m.put("bn", hb.name); m.put("ao", ha.ownerName); m.put("bo", hb.ownerName);
        m.put("aCpu", CpuOwner.isCpu(ha.ownerUuid)); m.put("bCpu", CpuOwner.isCpu(hb.ownerUuid));
        m.put("sameOwner", !ha.ownerUuid.isEmpty() && ha.ownerUuid.equals(hb.ownerUuid));
        m.put("lastMs", now); m.put("lastRace", p.def.name); m.put("lastInst", p.inst.id);
        m.put("meets", Json.i(m, "meets", 0) + 1);
        if (ra < rb) m.put("aw", Json.i(m, "aw", 0) + 1); else if (rb < ra) m.put("bw", Json.i(m, "bw", 0) + 1);
        if (ra <= TradeSettings.i("rival.fastRank") && rb <= TradeSettings.i("rival.fastRank")) m.put("top3", Json.i(m, "top3", 0) + 1);
        if (Math.abs(ra - rb) == 1 && marginGap <= TradeSettings.get("rival.photoMargin")) m.put("photo", Json.i(m, "photo", 0) + 1);
        int meets = Json.i(m, "meets", 0);
        boolean est = Json.b(m, "est", false);
        Event ev;
        if (est) {
            m.put("level", levelOf(meets));
            ev = new Event("REMATCH", m, ra < rb ? ha.id : rb < ra ? hb.id : "", ra, rb);
        } else if ((meets >= TradeSettings.i("rival.minMeets") || (Json.i(m, "top3", 0) >= TradeSettings.i("rival.fastMeets")))
                && rivalCount(ha.id) < TradeSettings.i("rival.maxPerHorse") && rivalCount(hb.id) < TradeSettings.i("rival.maxPerHorse")) {
            m.put("est", true); m.put("estMs", now); m.put("level", levelOf(meets));
            m.put("estRace", p.def.name);
            m.put("surface", p.def.surface.label); m.put("distance", p.def.distance); m.put("grade", p.def.grade.name());
            Ctx c = new Ctx();
            c.grade = p.def.officialGrade(); c.surface = p.def.surface; c.dist = Enums.DistanceType.of(p.def.distance); c.weather = p.inst.weather;
            c.sameOwner = Json.b(m, "sameOwner", false); c.bothCpu = Json.b(m, "aCpu", false) && Json.b(m, "bCpu", false);
            c.aw = Json.i(m, "aw", 0); c.bw = Json.i(m, "bw", 0); c.top3 = Json.i(m, "top3", 0); c.photo = Json.i(m, "photo", 0); c.meets = meets;
            RivalTitles.In in = new RivalTitles.In();
            in.nameA = ha.name; in.nameB = hb.name; in.coatA = ha.coat.japaneseName(); in.coatB = hb.coat.japaneseName();
            in.styleA = (swap ? e2 : e1).style.label; in.styleB = (swap ? e1 : e2).style.label;
            in.sexA = ha.sex; in.sexB = hb.sex; in.venue = p.venue == null ? "" : p.venue.name;
            in.ownerA = ha.ownerName; in.ownerB = hb.ownerName; in.sameOwner = c.sameOwner; in.bothCpu = c.bothCpu;
            in.grade = p.def.officialGrade(); in.surface = p.def.surface; in.dist = c.dist; in.weather = p.inst.weather;
            in.leader = c.aw > c.bw ? ha.name : c.bw > c.aw ? hb.name : ""; in.trailer = c.aw > c.bw ? hb.name : c.bw > c.aw ? ha.name : "";
            c.in = in;
            Title t = makeTitle(c, Rng.derive(key.hashCode() * 31L + now, 0x1177A1));
            m.put("title", t.text); m.put("kind", t.kind.name());
            ev = new Event("NEW", m, ra < rb ? ha.id : rb < ra ? hb.id : "", ra, rb);
        } else ev = null;
        save(m);
        return ev;
    }

    /** 成立済みのライバルの数(馬ごと)。 */
    private int rivalCount(String horseId) {
        int c = 0;
        for (String k : byHorse.getOrDefault(horseId, Set.of())) { Map<String, Object> m = pairs.get(k); if (m != null && Json.b(m, "est", false)) c++; }
        return c;
    }

    static int levelOf(int meets) { return meets >= TradeSettings.i("rival.level3Meets") ? 3 : meets >= TradeSettings.i("rival.level2Meets") ? 2 : 1; }

    private void evict() {
        int keep = TradeSettings.i("rival.keep");
        if (pairs.size() <= keep) return;
        List<Map<String, Object>> cand = new ArrayList<>(pairs.values());
        cand.sort(Comparator.comparing((Map<String, Object> m) -> Json.b(m, "est", false)).thenComparingLong(m -> Json.l(m, "lastMs", 0)));
        for (Map<String, Object> m : cand) { if (pairs.size() <= keep) break; drop(Json.str(m, "key", "")); }
    }

    // ------------------------------------------------------------------ 照会

    /** 馬のライバル(成立済み)。新しい順。 */
    public synchronized List<Object> ofHorse(String horseId, int limit) {
        load();
        List<Map<String, Object>> l = new ArrayList<>();
        for (String k : byHorse.getOrDefault(horseId, Set.of())) { Map<String, Object> m = pairs.get(k); if (m != null && Json.b(m, "est", false)) l.add(m); }
        l.sort((x, y) -> Long.compare(Json.l(y, "lastMs", 0), Json.l(x, "lastMs", 0)));
        List<Object> out = new ArrayList<>();
        for (Map<String, Object> m : l) { if (out.size() >= limit) break; out.add(view(m, horseId)); }
        return out;
    }

    /** 成立済みのライバル一覧(新しい成立順)。 */
    public synchronized List<Object> list(int limit, boolean establishedOnly) {
        load();
        List<Map<String, Object>> l = new ArrayList<>();
        for (Map<String, Object> m : pairs.values()) if (!establishedOnly || Json.b(m, "est", false)) l.add(m);
        l.sort((x, y) -> Long.compare(Json.l(y, "lastMs", 0), Json.l(x, "lastMs", 0)));
        List<Object> out = new ArrayList<>();
        for (Map<String, Object> m : l) { if (out.size() >= limit) break; out.add(view(m, null)); }
        return out;
    }

    /** 成立済みのライバルの相手(相手のID→段階1〜3)。いなければ空。 */
    public synchronized Map<String, Integer> partners(String horseId) {
        load();
        Set<String> ks = byHorse.get(horseId);
        if (ks == null || ks.isEmpty()) return Map.of();
        Map<String, Integer> out = new HashMap<>();
        for (String k : ks) {
            Map<String, Object> m = pairs.get(k);
            if (m == null || !Json.b(m, "est", false)) continue;
            String a = Json.str(m, "a", ""), b = Json.str(m, "b", "");
            out.put(a.equals(horseId) ? b : a, Math.max(1, Json.i(m, "level", 1)));
        }
        return out;
    }

    public synchronized Map<String, Object> between(String x, String y) { load(); return pairs.get(keyOf(x, y)); }
    public synchronized boolean areRivals(String x, String y) { Map<String, Object> m = between(x, y); return m != null && Json.b(m, "est", false); }
    public synchronized int count(boolean establishedOnly) {
        load();
        if (!establishedOnly) return pairs.size();
        int c = 0; for (Map<String, Object> m : pairs.values()) if (Json.b(m, "est", false)) c++;
        return c;
    }

    /** 画面用。me を渡すと「相手」を自分から見た形にする。 */
    public static Map<String, Object> view(Map<String, Object> m, String me) {
        boolean meIsA = me != null && me.equals(Json.str(m, "a", ""));
        Map<String, Object> v = Json.map("key", Json.str(m, "key", ""), "title", Json.str(m, "title", ""), "kind", Json.str(m, "kind", ""),
                "meets", Json.i(m, "meets", 0), "level", Json.i(m, "level", 1), "est", Json.b(m, "est", false), "estMs", Json.l(m, "estMs", 0), "lastMs", Json.l(m, "lastMs", 0),
                "estRace", Json.str(m, "estRace", ""), "lastRace", Json.str(m, "lastRace", ""), "top3", Json.i(m, "top3", 0));
        v.put("aId", Json.str(m, "a", "")); v.put("aName", Json.str(m, "an", "")); v.put("aOwner", Json.str(m, "ao", "")); v.put("aWins", Json.i(m, "aw", 0));
        v.put("bId", Json.str(m, "b", "")); v.put("bName", Json.str(m, "bn", "")); v.put("bOwner", Json.str(m, "bo", "")); v.put("bWins", Json.i(m, "bw", 0));
        if (me != null) {
            v.put("otherId", meIsA ? Json.str(m, "b", "") : Json.str(m, "a", ""));
            v.put("otherName", meIsA ? Json.str(m, "bn", "") : Json.str(m, "an", ""));
            v.put("otherOwner", meIsA ? Json.str(m, "bo", "") : Json.str(m, "ao", ""));
            v.put("myWins", meIsA ? Json.i(m, "aw", 0) : Json.i(m, "bw", 0));
            v.put("otherWins", meIsA ? Json.i(m, "bw", 0) : Json.i(m, "aw", 0));
        }
        return v;
    }

    // ------------------------------------------------------------------ 関係異名の生成

    public enum Kind { PHOTO, SEESAW, CHASE, TOP, PEER }

    public static final class Ctx {
        public Enums.Grade grade = Enums.Grade.COND;
        public Enums.Surface surface = Enums.Surface.TURF;
        public Enums.DistanceType dist = Enums.DistanceType.MILE;
        public Enums.Weather weather = Enums.Weather.SUNNY;
        public boolean sameOwner, bothCpu;
        public int aw, bw, top3, photo, meets;
        /** 短い形式の材料(馬名・毛色・開催地など)。無ければ長い形式だけ。 */
        public RivalTitles.In in;
    }

    public static final class Title {
        public final String text; public final Kind kind;
        Title(String t, Kind k) { text = t; kind = k; }
    }

    /** 場面を表す言葉(先頭)。空文字=付けない。 */
    static final String[] SCOPE_ANY = {"", "", ""};
    static final String[] SCOPE_G1 = {"G1の", "大一番の", "頂上決戦の"};
    static final String[] SCOPE_GRADED = {"重賞の", "重賞戦線の", "一流どころの"};
    static final String[] SCOPE_TURF = {"芝の", "芝路線の"};
    static final String[] SCOPE_DIRT = {"ダートの", "砂の"};
    static final String[] SCOPE_SPRINT = {"短距離の", "スプリント戦の"};
    static final String[] SCOPE_MILE = {"マイルの", "マイル路線の"};
    static final String[] SCOPE_MIDDLE = {"中距離の", "二千メートル前後の"};
    static final String[] SCOPE_LONG = {"長距離の", "スタミナ勝負の"};
    static final String[] SCOPE_RAIN = {"雨の", "荒れ馬場の"};
    static final String[] SCOPE_SAME = {"同門の", "同じ勝負服の"};
    static final String[] SCOPE_CPU = {"馬主同士の", "名門牧場同士の"};

    static final String[][] ADJ = {
        // PHOTO: 接戦
        {"ハナ差の", "紙一重の", "首の上げ下げの", "写真判定の", "1センチを争う", "一歩も譲らない", "どちらが勝ってもおかしくない", "息もつかせぬ", "火花を散らす", "ゴール前で並ぶ"},
        // SEESAW: 勝ち負けが五分
        {"勝ち負けを分け合う", "五分五分の", "互角の", "シーソーゲームの", "星を分け合う", "一勝一敗を繰り返す", "勝ったり負けたりの", "決着のつかない", "鏡合わせの", "実力伯仲の"},
        // CHASE: 一方が追う
        {"背中を追う", "影を踏み続ける", "リベンジを誓う", "追う者と追われる者の", "越えられない壁を前にした", "王者に挑む", "打倒を誓う", "いつか逆転を狙う", "追いすがる", "食らいつく"},
        // TOP: 上位を独占
        {"頂点を争う", "双璧をなす", "二強の", "王座を賭けた", "覇権を争う", "世代の頂点を競う", "トップを競う", "天下分け目の", "看板を背負う", "表彰台を分け合う"},
        // PEER: 標準
        {"宿命の", "永遠の", "運命の", "終わらない", "因縁の", "生涯の", "切磋琢磨する", "互いを高め合う", "出会うたびに燃える", "ターフで磨き合う"}
    };

    static final String[][] NOUN = {
        {"ライバル", "好敵手", "宿敵", "名勝負", "一騎打ち", "マッチレース", "デッドヒート", "両雄", "対決", "勝負"},
        {"ライバル", "好敵手", "宿敵", "両雄", "ライバル関係", "名勝負コンビ", "良きライバル", "対決", "二頭", "好カード"},
        {"挑戦者", "ライバル", "好敵手", "宿敵", "リベンジマッチ", "下剋上の相手", "永遠の2番手", "ライバル関係", "刺客", "挑戦"},
        {"ツートップ", "二強", "両雄", "双璧", "ライバル", "好敵手", "宿敵", "頂上決戦", "二大巨頭", "王者争い"},
        {"ライバル", "好敵手", "宿敵", "ライバル関係", "名勝負の相手", "両雄", "よきライバル", "対決", "好カード", "2頭"}
    };

    static String[][] scopesFor(Ctx c) {
        List<String[]> l = new ArrayList<>();
        l.add(SCOPE_ANY);
        if (c.grade == Enums.Grade.G1) l.add(SCOPE_G1);
        else if (c.grade.rank <= Enums.Grade.G3.rank) l.add(SCOPE_GRADED);
        l.add(c.surface == Enums.Surface.TURF ? SCOPE_TURF : SCOPE_DIRT);
        switch (c.dist) { case SPRINT: l.add(SCOPE_SPRINT); break; case MILE: l.add(SCOPE_MILE); break; case MIDDLE: l.add(SCOPE_MIDDLE); break; default: l.add(SCOPE_LONG); }
        if (c.weather == Enums.Weather.RAIN || c.weather == Enums.Weather.SNOW) l.add(SCOPE_RAIN);
        if (c.sameOwner) l.add(SCOPE_SAME);
        if (c.bothCpu) l.add(SCOPE_CPU);
        return l.toArray(new String[0][]);
    }

    /** 場面と対戦の中身から、関係の種類を選ぶ(複数に当てはまれば乱数で1つ)。 */
    static Kind kindFor(Ctx c, Rng rng) {
        List<Kind> k = new ArrayList<>();
        if (c.photo >= 1) k.add(Kind.PHOTO);
        if (c.top3 >= 2) k.add(Kind.TOP);
        if (Math.abs(c.aw - c.bw) >= 2) k.add(Kind.CHASE);
        if (Math.abs(c.aw - c.bw) <= 1 && c.meets >= 3) k.add(Kind.SEESAW);
        if (k.isEmpty()) k.add(Kind.PEER);
        else if (rng.chance(0.2)) k.add(Kind.PEER);
        return k.get(rng.nextInt(k.size()));
    }

    public static Title makeTitle(Ctx c, Rng rng) {
        Kind kind = kindFor(c, rng);
        if (c.in != null && !rng.chance(TradeSettings.get("rival.titleLongPct") / 100.0)) return new Title(RivalTitles.make(c.in, kind, rng), kind);
        String[][] sc = scopesFor(c);
        String scope = "";
        if (rng.chance(TradeSettings.get("rival.titleScopePct") / 100.0)) {
            String[] pool = sc[1 + rng.nextInt(sc.length - 1)];     // 場面あり(先頭の「なし」を除く。sc は常に3つ以上)
            scope = pool[rng.nextInt(pool.length)];
        }
        String adj = ADJ[kind.ordinal()][rng.nextInt(ADJ[kind.ordinal()].length)];
        String noun = NOUN[kind.ordinal()][rng.nextInt(NOUN[kind.ordinal()].length)];
        return new Title(scope + adj + noun, kind);
    }

    /** 作りうる関係異名のすべて(種類 × 場面 × 形容 × 名詞)。数え上げ用。 */
    public static Set<String> allTitles() {
        List<String> scopes = new ArrayList<>();
        scopes.add("");
        for (String[] a : new String[][]{SCOPE_G1, SCOPE_GRADED, SCOPE_TURF, SCOPE_DIRT, SCOPE_SPRINT, SCOPE_MILE, SCOPE_MIDDLE, SCOPE_LONG, SCOPE_RAIN, SCOPE_SAME, SCOPE_CPU}) scopes.addAll(Arrays.asList(a));
        Set<String> out = new LinkedHashSet<>();
        for (int k = 0; k < ADJ.length; k++) for (String s : scopes) for (String a : ADJ[k]) for (String n : NOUN[k]) out.add(s + a + n);
        return out;
    }
}
