package com.keiba.core;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * スポーツ紙風の記事。出走前の予想記事、レース結果の記事、ライバル成立・再戦の記事を、ArticleTemplates の文章から組み立てる。
 * 同じレースと同じシードなら同じ記事になる(再現できる)。記事は keep.paper 件だけ残す(NS "articles" に1件ずつ保存)。
 * 馬の能力値は一切書かない(勝率・人気・脚質・過去の成績だけ)。
 */
public final class Articles {
    public static final String NS = "articles";
    private static final Pattern SLOT = Pattern.compile("\\{(\\w+)\\}");

    public static final class Article {
        public long id, ms;
        public String kind = "", tag = "", headline = "", lead = "", race = "", venue = "", inst = "";
        /** 地下競馬の記事(裏パスポートが無い人には出さない)。 */
        public boolean ug;
        public List<String> body = new ArrayList<>();
        public List<String> horses = new ArrayList<>();
        /** horses と同じ順の馬の名前(画面の表示用)。 */
        public List<String> horseNames = new ArrayList<>();

        public Map<String, Object> toMap() {
            Map<String, Object> m = toMap0();
            if (ug) m.put("ug", true);
            return m;
        }

        private Map<String, Object> toMap0() {
            return Json.map("id", id, "ms", ms, "kind", kind, "tag", tag, "headline", headline, "lead", lead, "body", new ArrayList<Object>(body),
                    "race", race, "venue", venue, "inst", inst, "horses", new ArrayList<Object>(horses), "horseNames", new ArrayList<Object>(horseNames), "link", inst.isEmpty() ? "" : "race:" + inst);
        }

        static Article fromMap(Map<String, Object> m) {
            Article a = new Article();
            a.id = Json.l(m, "id", 0); a.ms = Json.l(m, "ms", 0); a.kind = Json.str(m, "kind", ""); a.tag = Json.str(m, "tag", "");
            a.headline = Json.str(m, "headline", ""); a.lead = Json.str(m, "lead", ""); a.race = Json.str(m, "race", ""); a.venue = Json.str(m, "venue", ""); a.inst = Json.str(m, "inst", ""); a.ug = Json.b(m, "ug", false);
            for (Object o : Json.list(m, "body")) a.body.add(String.valueOf(o));
            for (Object o : Json.list(m, "horses")) a.horses.add(String.valueOf(o));
            for (Object o : Json.list(m, "horseNames")) a.horseNames.add(String.valueOf(o));
            return a;
        }

        public String plainText() { return headline + "\n" + lead + "\n" + String.join("\n", body); }
    }

    // ------------------------------------------------------------------ 保存

    private final Store store;
    private final LinkedList<Article> items = new LinkedList<>();   // 新しい順
    private long seq;
    private boolean loaded;

    public Articles(Store store) { this.store = store; }

    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        Map<String, Object> meta = store.getMap(Store.NS_META, "articlesSeq");
        seq = meta == null ? 0 : Json.l(meta, "seq", 0);
        List<Article> l = new ArrayList<>();
        for (String id : store.ids(NS)) { Map<String, Object> m = store.getMap(NS, id); if (m != null) l.add(Article.fromMap(m)); }
        l.sort((a, b) -> Long.compare(b.id, a.id));
        items.addAll(l);
        for (Article a : l) seq = Math.max(seq, a.id);
    }

    public synchronized long add(Article a) {
        load();
        if (Underground.ctx()) a.ug = true;
        a.id = ++seq;
        items.addFirst(a);
        store.putMap(NS, String.valueOf(a.id), a.toMap());
        store.putMap(Store.NS_META, "articlesSeq", Json.map("seq", seq));
        int keep = TradeSettings.i("paper.keep");
        while (items.size() > keep) { Article old = items.removeLast(); store.delete(NS, String.valueOf(old.id)); }
        return a.id;
    }

    /** kind が空なら全種類。horseId が空でなければその馬が載っている記事だけ。 */
    public synchronized List<Object> list(int limit, String kind, String horseId, long beforeId) { return list(limit, kind, horseId, beforeId, true); }

    /** ugOk=false なら、地下競馬の記事を除く。 */
    public synchronized List<Object> list(int limit, String kind, String horseId, long beforeId, boolean ugOk) {
        load();
        List<Object> out = new ArrayList<>();
        for (Article a : items) {
            if (!ugOk && a.ug) continue;
            if (beforeId > 0 && a.id >= beforeId) continue;
            if (kind != null && !kind.isEmpty() && !a.kind.equals(kind)) continue;
            if (horseId != null && !horseId.isEmpty() && !a.horses.contains(horseId)) continue;
            out.add(a.toMap());
            if (out.size() >= limit) break;
        }
        return out;
    }

    public synchronized Map<String, Object> get(long id) {
        load();
        for (Article a : items) if (a.id == id) return a.toMap();
        return null;
    }

    public synchronized int count() { load(); return items.size(); }
    public synchronized long lastId() { load(); return seq; }

    // ------------------------------------------------------------------ 文章の組み立て

    static String fill(String t, Map<String, String> s) {
        Matcher m = SLOT.matcher(t);
        StringBuffer sb = new StringBuffer();
        while (m.find()) { String v = s.get(m.group(1)); m.appendReplacement(sb, Matcher.quoteReplacement(v == null ? m.group(0) : v)); }
        m.appendTail(sb);
        return sb.toString();
    }

    /** テンプレートが使う差し込みが、すべて値を持っているか。 */
    static boolean usable(String t, Map<String, String> s) {
        Matcher m = SLOT.matcher(t);
        while (m.find()) { String v = s.get(m.group(1)); if (v == null || v.isEmpty()) return false; }
        return true;
    }

    /** pool から、まだ使っていなくて、値がそろうものを1つ選んで埋める。無ければ null。 */
    static String pick(String[] pool, Rng rng, Map<String, String> s, Set<String> used) {
        for (int tries = 0; tries < 30; tries++) {
            String t = pool[rng.nextInt(pool.length)];
            if (used.contains(t) || !usable(t, s)) continue;
            used.add(t);
            return fill(t, s);
        }
        for (String t : pool) if (!used.contains(t) && usable(t, s)) { used.add(t); return fill(t, s); }
        return null;
    }

    private static void add(List<String> out, String s) { if (s != null && !s.isEmpty()) out.add(s); }

    static String gapLabel(double sec) { return String.format("%.2f秒", Math.max(0.05, sec)); }

    static String paceLabel(double pace) { return pace > 0.45 ? "ハイペース" : pace < -0.45 ? "スローペース" : "平均ペース"; }

    private static Map<String, String> common(RaceDef def, String venue, RaceInstance inst, int n, double pace) {
        Map<String, String> s = new HashMap<>();
        s.put("race", def.name); s.put("venue", venue == null || venue.isEmpty() ? "競馬場" : venue); s.put("grade", def.grade.label);
        s.put("cond", def.surface.label + def.distance + "m・" + inst.ground.label + "・" + inst.weather.label);
        s.put("dist", def.distance + "m"); s.put("surf", def.surface.label); s.put("n", String.valueOf(n)); s.put("ground", inst.ground.label + "馬場");
        s.put("paceL", paceLabel(pace));
        return s;
    }


    // ------------------------------------------------------------------ 出走前の記事

    /** 出走表ができたときの予想記事。horses=記録のある馬(ライバルの探索に使う)。rivals は無くてもよい。 */
    public Article preview(RaceFactory.Prepared p, Map<String, Horse> horses, Rivals rivals, long now) {
        if (p == null || p.paper == null || p.paper.entries.isEmpty()) return null;
        if (p.def.grade.rank > TradeSettings.i("paper.previewMinRank")) return null;
        Newspaper.Paper pp = p.paper;
        int n = p.field.size();
        Rng rng = Rng.derive(p.inst.seed, 0xA5701);
        Map<String, String> s = common(p.def, p.venue == null ? "" : p.venue.name, p.inst, n, pp.pace);
        Newspaper.Entry fav = pp.entries.get(0), sec = n > 1 ? pp.entries.get(1) : null, third = n > 2 ? pp.entries.get(2) : null;
        s.put("fav", fav.name); s.put("favP", String.valueOf(Math.round(fav.winProb * 100)));
        if (sec != null) { s.put("sec", sec.name); s.put("secP", String.valueOf(Math.round(sec.winProb * 100))); }
        if (third != null) s.put("third", third.name);
        Newspaper.Entry dark = null;
        for (Newspaper.Entry e : pp.entries) if ("☆".equals(e.mark)) { dark = e; break; }
        if (dark == null) for (int i = 4; i < pp.entries.size(); i++) if (dark == null || pp.entries.get(i).placeProb > dark.placeProb) dark = pp.entries.get(i);
        if (dark != null) { s.put("dark", dark.name); }
        s.put("nige", String.valueOf(pp.nigeCount));
        List<String> ids = new ArrayList<>();
        // ライバルが同じレースに出ていれば、見出しもその対決に寄せる
        Map<String, Object> rv = null;
        if (rivals != null && horses != null) {
            List<String> pid = new ArrayList<>();
            for (Entrant e : p.field) if (horses.containsKey(e.id)) pid.add(e.id);
            int best = -1;
            for (int x = 0; x < pid.size(); x++) for (int y = x + 1; y < pid.size(); y++) {
                Map<String, Object> m = rivals.between(pid.get(x), pid.get(y));
                if (m != null && Json.b(m, "est", false) && Json.i(m, "meets", 0) > best) { best = Json.i(m, "meets", 0); rv = m; }
            }
        }
        if (rv != null) {
            s.put("ra", Json.str(rv, "an", "")); s.put("rb", Json.str(rv, "bn", "")); s.put("rt", Json.str(rv, "title", ""));
            s.put("meets", String.valueOf(Json.i(rv, "meets", 0) + 1)); s.put("wa", String.valueOf(Json.i(rv, "aw", 0))); s.put("wb", String.valueOf(Json.i(rv, "bw", 0)));
            ids.add(Json.str(rv, "a", "")); ids.add(Json.str(rv, "b", ""));
        }
        Article a = new Article();
        a.kind = "preview"; a.ms = now; a.race = p.def.name; a.venue = s.get("venue"); a.inst = p.inst.id;
        Set<String> used = new HashSet<>();
        String[] head;
        if (rv != null && rng.chance(0.7)) { head = ArticleTemplates.PRE_HEAD_RIVAL; a.tag = "rival"; }
        else if (fav.winProb >= 0.28 && (sec == null || fav.winProb - sec.winProb >= 0.08)) { head = ArticleTemplates.PRE_HEAD_FAV; a.tag = "favorite"; }
        else if (sec != null && fav.winProb >= 0.2 && Math.abs(fav.winProb - sec.winProb) < 0.06) { head = ArticleTemplates.PRE_HEAD_TWO; a.tag = "duel"; }
        else { head = ArticleTemplates.PRE_HEAD_OPEN; a.tag = "open"; }
        a.headline = orDefault(pick(head, rng, s, used), pp.headline);
        a.lead = orDefault(pick(ArticleTemplates.PRE_LEAD, rng, s, used), "【" + p.def.name + "】の出走馬が決まりました。");
        add(a.body, pick(ArticleTemplates.PRE_COND, rng, s, used));
        add(a.body, pick(ArticleTemplates.PRE_COND, rng, s, used));
        add(a.body, pick(ArticleTemplates.PRE_FAV, rng, s, used));
        if (rv != null) add(a.body, pick(ArticleTemplates.PRE_RIVAL, rng, s, used));
        try {
            List<String[]> lp = RivalBonus.linkedPairs(rivals, p.field, horses);
            if (!lp.isEmpty()) {
                String[] x = lp.get(0);
                a.body.add("【ライバル効果】" + x[0] + "と" + x[1] + "は" + (x[2].equals("direct") ? "ライバル同士" : "血筋でライバルとつながる2頭") + "。同じレースに出るため、2頭とも能力がわずかに上がっています"
                        + (lp.size() > 1 ? "(ほか" + (lp.size() - 1) + "組)" : "") + "。");
            }
        } catch (RuntimeException ignored) { }
        if (dark != null) add(a.body, pick(ArticleTemplates.PRE_DARK, rng, s, used));
        // 印のついた馬ごとのひとこと(新聞の本紙のコメントと同じもの)
        StringBuilder marks = new StringBuilder();
        for (int i = 0; i < Math.min(5, pp.entries.size()); i++) {
            Newspaper.Entry e = pp.entries.get(i);
            if (e.mark.isEmpty() || e.comment == null || e.comment.isEmpty()) continue;
            if (marks.length() > 0) marks.append("\n");
            marks.append(e.mark).append(e.number).append("番 ").append(e.name).append(":").append(e.comment).append("。");
        }
        if (marks.length() > 0) a.body.add(marks.toString());
        add(a.body, pick(ArticleTemplates.PRE_CLOSE, rng, s, used));
        for (Newspaper.Entry e : pp.entries) if (e.mark.equals("◎") || e.mark.equals("○")) for (Entrant en : p.field) if (en.number == e.number && horses != null && horses.containsKey(en.id)) ids.add(en.id);
        a.horses = dedupe(ids);
        a.horseNames = namesOf(a.horses, p.field);
        return a;
    }

    /** 出走表の馬名から、馬IDに対応する名前を並べる。 */
    static List<String> namesOf(List<String> ids, List<Entrant> field) {
        List<String> out = new ArrayList<>();
        for (String id : ids) { String nm = ""; if (field != null) for (Entrant e : field) if (e.id.equals(id)) nm = e.name; out.add(nm); }
        return out;
    }

    private static String orDefault(String v, String d) { return v == null ? d : v; }

    private static List<String> dedupe(List<String> l) {
        List<String> out = new ArrayList<>();
        for (String x : l) if (x != null && !x.isEmpty() && !out.contains(x)) out.add(x);
        return out;
    }

    // ------------------------------------------------------------------ 結果の記事

    /**
     * レース確定時の結果記事。streak=勝ち馬の連勝数(今回を含む)、events=このレースでのライバルの出来事。
     * auto=自動処理レース(paper.autoMinRank より下のグレードは書かない)。
     */
    public Article result(RaceFactory.Prepared p, Map<String, Horse> horses, boolean auto, int streak, List<Rivals.Event> events, long now) {
        if (p == null || p.result == null || p.result.order == null || p.result.order.length == 0) return null;
        if (auto && (TradeSettings.i("paper.autoMinRank") <= 0 || p.def.grade.rank > TradeSettings.i("paper.autoMinRank"))) return null;
        int n = p.field.size();
        RaceResult r = p.result;
        double[] odds = p.pool == null ? new double[n] : p.pool.winOdds();
        Map<Integer, Newspaper.Entry> paper = new HashMap<>();
        if (p.paper != null) for (Newspaper.Entry e : p.paper.entries) paper.put(e.number, e);
        Entrant w = p.field.get(r.order[0]);
        Horse wh = horses == null ? null : horses.get(w.id);
        Newspaper.Entry wpe = paper.get(w.number);
        int winPop = wpe == null ? 0 : wpe.popularity;
        double winOdds = w.number - 1 < odds.length ? odds[w.number - 1] : 0;
        Map<String, String> s = common(p.def, p.venue == null ? "" : p.venue.name, p.inst, n, r.pace);
        s.put("win", w.name);
        boolean hasOwn = w.ownerName != null && !w.ownerName.isEmpty(), hasJk = w.jfx != null && w.jockeyName != null && !w.jockeyName.isEmpty();   // 名前が載るのは、プレイヤーの騎手(ジョブ)が乗ったときだけ
        s.put("winX", w.name + (!hasOwn && !hasJk ? "" : "(" + (hasOwn ? w.ownerName : "") + (hasOwn && hasJk ? "・" : "") + (hasJk ? "鞍上" + w.jockeyName : "") + ")"));
        if (winPop > 0) s.put("winPop", String.valueOf(winPop));
        s.put("odds", winOdds > 0 ? String.valueOf(Math.round(winOdds * 10) / 10.0) : "");
        s.put("style", w.style.label);
        double t0 = p.inst.finishTimes.length > 0 ? p.inst.finishTimes[0] : 0;
        if (t0 > 0) s.put("time", VisionBoard.clock(t0));
        double l3 = r.last3f != null && r.last3f.length > r.order[0] ? r.last3f[r.order[0]] : Double.NaN;
        if (!Double.isNaN(l3) && l3 > 0) s.put("last3", String.format("%.1f秒", l3 * RaceResult.timeScale()));
        Entrant sec = n > 1 ? p.field.get(r.order[1]) : null, thr = n > 2 ? p.field.get(r.order[2]) : null;
        double gapSec = n > 1 && r.margin != null ? r.margin[r.order[1]] : 9;
        if (sec != null) { s.put("second", sec.name); s.put("gap", gapLabel(gapSec)); }
        if (thr != null) s.put("third", thr.name);
        s.put("runs", wh == null ? "" : String.valueOf(wh.runs)); s.put("wins", wh == null ? "" : String.valueOf(wh.wins));
        if (streak >= 2) s.put("streak", String.valueOf(streak));
        String favName = ""; int favRank = 0;
        for (Entrant e : p.field) { Newspaper.Entry pe = paper.get(e.number); if (pe != null && pe.popularity == 1) { favName = e.name; for (int k = 0; k < n; k++) if (p.field.get(r.order[k]) == e) favRank = k + 1; } }
        if (!favName.isEmpty()) { s.put("favN", favName); s.put("favRank", String.valueOf(favRank)); }

        Rng rng = Rng.derive(p.inst.seed, 0xA5702);
        boolean g1 = p.def.officialGrade() == Enums.Grade.G1;
        boolean upset = winOdds >= TradeSettings.get("news.upsetOdds") && !auto;
        boolean debut = wh != null && wh.runs == 1;
        boolean streakNews = streak >= Math.max(2, TradeSettings.i("news.streakMin")) && wh != null;
        boolean photo = n > 1 && gapSec < 0.03;
        boolean dom = n > 1 && gapSec >= 1.2;
        boolean flop = !auto && n >= 8 && favRank >= 5 && !favName.isEmpty();
        String tag; String[] head;
        if (g1) { tag = "g1"; head = ArticleTemplates.RES_HEAD_G1; }
        else if (upset) { tag = "upset"; head = ArticleTemplates.RES_HEAD_UPSET; }
        else if (streakNews) { tag = "streak"; head = ArticleTemplates.RES_HEAD_STREAK; }
        else if (debut) { tag = "debut"; head = ArticleTemplates.RES_HEAD_DEBUT; }
        else if (photo) { tag = "photo"; head = ArticleTemplates.RES_HEAD_PHOTO; }
        else if (dom) { tag = "dominant"; head = ArticleTemplates.RES_HEAD_DOM; }
        else if (flop) { tag = "flop"; head = ArticleTemplates.RES_HEAD_FLOP; }
        else { tag = "favorite"; head = ArticleTemplates.RES_HEAD_FAV; }
        Rivals.Event ev = null;
        if (events != null) for (Rivals.Event e : events) { if (ev == null || (e.isNew() && !ev.isNew())) ev = e; }
        Map<String, String> rs = rivalSlots(ev);
        if (ev != null) {
            s.putAll(rs);
            // ライバルの一方が勝った場合は、その2頭の対決を見出しにする(G1・波乱のときは元の見出しを優先)
            if (tag.equals("favorite") && ev.isNew() && rng.chance(0.6)) { head = ArticleTemplates.RIV_HEAD_NEW; tag = "rival"; }
            else if (tag.equals("favorite") && !ev.isNew() && !rs.get("winner").isEmpty() && rng.chance(0.5)) { head = ArticleTemplates.RIV_HEAD_REMATCH; tag = "rival"; }
        }
        Article a = new Article();
        a.kind = "result"; a.tag = tag; a.ms = now; a.race = p.def.name; a.venue = s.get("venue"); a.inst = p.inst.id;
        Set<String> used = new HashSet<>();
        a.headline = orDefault(pick(head, rng, s, used), "【" + p.def.name + "】" + w.name + "が優勝");
        a.lead = orDefault(pick(ArticleTemplates.RES_LEAD, rng, s, used), "【" + p.def.name + "】は" + w.name + "が優勝しました。");
        add(a.body, pick(ArticleTemplates.RES_RACE, rng, s, used));
        add(a.body, pick(ArticleTemplates.RES_WIN, rng, s, used));
        if (flop) add(a.body, pick(ArticleTemplates.RES_FLOP, rng, s, used));
        add(a.body, pick(ArticleTemplates.RES_SECOND, rng, s, used));
        if (rng.chance(0.6)) add(a.body, pick(ArticleTemplates.RES_TIME, rng, s, used));
        if (ev != null) add(a.body, pick(ev.isNew() ? ArticleTemplates.RIV_BODY : ArticleTemplates.RIV_REMATCH_BODY, rng, s, used));
        add(a.body, pick(ArticleTemplates.RES_NEXT, rng, s, used));
        // 着順の一覧(1〜5着)
        StringBuilder sb = new StringBuilder("【着順】");
        for (int k = 0; k < Math.min(5, n); k++) {
            Entrant e = p.field.get(r.order[k]);
            sb.append(k == 0 ? "" : " ").append(k + 1).append("着 ").append(e.number).append("番").append(e.name);
        }
        a.body.add(sb.toString());
        List<String> ids = new ArrayList<>();
        for (int k = 0; k < Math.min(3, n); k++) { String id = p.field.get(r.order[k]).id; if (horses != null && horses.containsKey(id)) ids.add(id); }
        if (ev != null) { ids.add(Json.str(ev.rival, "a", "")); ids.add(Json.str(ev.rival, "b", "")); }
        a.horses = dedupe(ids);
        a.horseNames = namesOf(a.horses, p.field);
        return a;
    }

    static Map<String, String> rivalSlots(Rivals.Event ev) {
        Map<String, String> s = new HashMap<>();
        if (ev == null) return s;
        Map<String, Object> m = ev.rival;
        String ha = Json.str(m, "an", ""), hb = Json.str(m, "bn", "");
        s.put("ha", ha); s.put("hb", hb); s.put("ra", ha); s.put("rb", hb); s.put("rt", Json.str(m, "title", ""));
        s.put("meets", String.valueOf(Json.i(m, "meets", 0)));
        s.put("wa", String.valueOf(Json.i(m, "aw", 0))); s.put("wb", String.valueOf(Json.i(m, "bw", 0)));
        String win = ev.winnerId.isEmpty() ? "" : ev.winnerId.equals(Json.str(m, "a", "")) ? ha : hb;
        String lose = ev.winnerId.isEmpty() ? "" : ev.winnerId.equals(Json.str(m, "a", "")) ? hb : ha;
        s.put("winner", win); s.put("loser", lose);
        return s;
    }

    // ------------------------------------------------------------------ ライバルの記事

    /** ライバル成立(NEW)の記事。再戦(REMATCH)は、段階が上がったときだけ。 */
    public Article rival(Rivals.Event ev, String raceName, String venue, String instId, long now) {
        if (ev == null) return null;
        Map<String, String> s = rivalSlots(ev);
        s.put("race", raceName == null || raceName.isEmpty() ? "レース" : raceName);
        s.put("venue", venue == null || venue.isEmpty() ? "競馬場" : venue);
        s.put("surf", Json.str(ev.rival, "surface", "芝")); s.put("dist", Json.i(ev.rival, "distance", 0) > 0 ? Json.i(ev.rival, "distance", 0) + "m" : "");
        Rng rng = Rng.derive(Json.str(ev.rival, "key", "").hashCode() * 131L + Json.i(ev.rival, "meets", 0), 0xA5703);
        Set<String> used = new HashSet<>();
        Article a = new Article();
        a.kind = "rival"; a.tag = ev.isNew() ? "new" : "rematch"; a.ms = now; a.race = s.get("race"); a.venue = s.get("venue"); a.inst = instId == null ? "" : instId;
        if (ev.isNew()) {
            a.headline = orDefault(pick(ArticleTemplates.RIV_HEAD_NEW, rng, s, used), s.get("ha") + "と" + s.get("hb") + "がライバルに");
            a.lead = orDefault(pick(ArticleTemplates.RIV_LEAD, rng, s, used), s.get("ha") + "と" + s.get("hb") + "がライバルになりました。");
            for (int i = 0; i < 3; i++) add(a.body, pick(ArticleTemplates.RIV_BODY, rng, s, used));
            add(a.body, pick(ArticleTemplates.RIV_FUTURE, rng, s, used));
        } else {
            a.headline = orDefault(pick(ArticleTemplates.RIV_HEAD_REMATCH, rng, s, used), s.get("ha") + "と" + s.get("hb") + "の再戦");
            a.lead = orDefault(pick(ArticleTemplates.RIV_REMATCH_BODY, rng, s, used), "");
            for (int i = 0; i < 2; i++) add(a.body, pick(ArticleTemplates.RIV_REMATCH_BODY, rng, s, used));
            add(a.body, pick(ArticleTemplates.RIV_FUTURE, rng, s, used));
        }
        a.body.add("【関係】" + s.get("ha") + " × " + s.get("hb") + " ＝ 「" + s.get("rt") + "」(通算" + s.get("meets") + "度の対戦、" + s.get("wa") + "勝" + s.get("wb") + "敗)");
        a.horses = dedupe(Arrays.asList(Json.str(ev.rival, "a", ""), Json.str(ev.rival, "b", "")));
        for (String id : a.horses) a.horseNames.add(id.equals(Json.str(ev.rival, "a", "")) ? Json.str(ev.rival, "an", "") : Json.str(ev.rival, "bn", ""));
        return a;
    }

    // ------------------------------------------------------------------ 数え上げ(テスト用)

    /** すべてのテンプレートを、全差し込みを入れた形で埋め、未解決の {…} が残るものを返す(空なら正常)。 */
    static List<String> unresolved() {
        Map<String, String> s = new HashMap<>();
        for (String k : new String[]{"race", "venue", "grade", "cond", "dist", "surf", "n", "ground", "paceL", "fav", "favP", "sec", "secP", "third", "dark", "nige", "ra", "rb", "rt",
                "win", "winX", "winPop", "odds", "gap", "time", "last3", "second", "favN", "favRank", "style", "runs", "wins", "streak", "ha", "hb", "meets", "wa", "wb", "winner", "loser"}) s.put(k, "X");
        List<String> bad = new ArrayList<>();
        for (String[] pool : ArticleTemplates.all()) for (String t : pool) if (SLOT.matcher(fill(t, s)).find()) bad.add(t);
        return bad;
    }
}
