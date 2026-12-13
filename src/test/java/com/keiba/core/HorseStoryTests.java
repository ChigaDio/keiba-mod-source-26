package com.keiba.core;

import java.util.*;

/** 馬の物語(章立て): 型の整合・章の出し分け(怪我からの復活・ライバル・G1・ラストラン…)・同じ戦績なら同じ文・怪我の記録の保存。 */
public class HorseStoryTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static final long DAY = 86_400_000L;

    @SuppressWarnings("unchecked")
    static Map<String, Object> m(Object o) { return (Map<String, Object>) o; }
    static List<String> kinds(List<Object> ch) { List<String> k = new ArrayList<>(); for (Object o : ch) k.add((String) m(o).get("kind")); return k; }
    static Map<String, Object> find(List<Object> ch, String kind) { for (Object o : ch) if (kind.equals(m(o).get("kind"))) return m(o); return null; }
    static String text(Map<String, Object> c) { return c.get("title") + " " + String.join(" ", ((List<Object>) c.get("body")).stream().map(Object::toString).toArray(String[]::new)); }

    static Map<String, Object> race(String name, String grade, int rank, int pop, long ms) {
        return Json.map("instance", "i" + ms, "race", name, "grade", grade, "ms", ms, "venue", "東京競馬場", "surface", "芝", "distance", 2000, "rank", rank, "field", 16, "margin", 0.5, "pop", pop, "odds", 3.0 + pop, "prize", 1000);
    }

    public static void main(String[] args) {
        // ---------- 型
        List<String> all = HorseStory.allTemplates();
        System.out.println("  物語の型 " + all.size() + " 本");
        check(all.size() >= 150, "型が150本以上: " + all.size());
        Set<String> ok = new HashSet<>(Arrays.asList("name sire dam breeder coat sexWord lineage damsire sibCount runs wins g1 debutRace debutRank age0 debutVenue field debutPop firstWinRace firstWinN firstWinBefore firstWinAge streakN streakFrom streakTo slumpN slumpFrom slumpTo slumpEnd injBefore retRace retRank rivalName rivalTitle meets myWins otherWins estRace upsetRace upsetPop upsetOdds g1Race g1Pop g1Age g1Wins g1Before g1LastRace title1 title2 lastAge lastRace lastRank offspring offWins endAge streakNow".split(" ")));
        String bad = ""; boolean slotsOk = true, renders = true;
        for (String t : all) {
            for (String s : Tpl.slotsOf(t)) if (!ok.contains(s)) { slotsOk = false; bad = t + " / " + s; }
            try { Tpl.count(t); } catch (RuntimeException e) { renders = false; bad = t; }
            int depth = 0; for (char ch : t.toCharArray()) { if (ch == '[') depth++; if (ch == ']') depth--; if (depth > 1 || depth < 0) { renders = false; bad = t; } }
        }
        check(slotsOk, "差し込み名はすべて既知: " + bad);
        check(renders, "型の記号が正しい(入れ子なし): " + bad);
        long combos = 0; for (String t : all) combos += Tpl.count(t);
        check(combos > 800, "展開後の違う部品が800以上(章ごとに見出し×書き出し×ひとことを掛け合わせる): " + combos);

        // ---------- ふつうの馬300頭
        Rng r = new Rng(11);
        long now = 1_700_000_000_000L + 800L * DAY;
        int leftover = 0, jockey = 0, unsorted = 0, noBirth = 0, noEnd = 0; Set<String> kindsSeen = new TreeSet<>(); Set<String> texts = new HashSet<>();
        for (int i = 0; i < 300; i++) {
            Horse h = HorseProfileTests.horse(i, i % 3 == 0);
            if (i % 7 == 0) h.hallOfFameMs = now - 5 * DAY;
            if (i % 4 == 0) h.noteInjury(h.birthMs + 100 * DAY, h.birthMs + 101 * DAY);
            List<Object> res = HorseProfileTests.results(r, 3 + i % 30, h.birthMs + 30 * DAY);
            List<Object> rv = i % 2 == 0 ? List.of(Json.map("otherName", "好敵手号", "otherId", "z", "title", "宿命の二強", "meets", 3 + i % 3, "myWins", i % 4, "otherWins", 2, "estMs", now - 1000, "estRace", "有馬記念")) : List.of();
            List<Object> ch = HorseStory.chapters(h, res, rv, i % 5, i % 4, now);
            if (ch.isEmpty() || !"birth".equals(m(ch.get(0)).get("kind"))) noBirth++;
            long prev = Long.MIN_VALUE; int no = 0;
            for (Object o : ch) {
                Map<String, Object> c = m(o); kindsSeen.add((String) c.get("kind"));
                long ms = (Long) c.get("ms"); if (ms < prev) unsorted++; prev = ms;
                if ((Integer) c.get("no") != ++no) unsorted++;
                String t = text(c); texts.add(t);
                if (t.contains("{") || t.contains("}") || t.contains("<") || t.contains("[") || t.contains("|") || ((String) c.get("title")).isEmpty()) leftover++;
                if (t.contains("吉田") || t.contains("騎手") || t.contains("鞍上")) jockey++;
                for (Object b : (List<Object>) c.get("body")) if (!b.toString().endsWith("。")) noEnd++;
            }
        }
        check(noBirth == 0, "どの馬の物語も誕生の章から始まる: " + noBirth);
        check(leftover == 0, "差し込みや記号が残らない・見出しが空でない: " + leftover);
        check(jockey == 0, "騎手の名前・語が出ない");
        check(unsorted == 0, "章は時間順で、番号が連番: " + unsorted);
        check(noEnd == 0, "文は句点で終わる: " + noEnd);
        check(texts.size() > 1500, "章の文章は多様: " + texts.size());
        for (String k : new String[]{"birth", "debut", "first", "streak", "rival", "upset", "g1", "title", "last", "hof", "legacy", "now"}) check(kindsSeen.contains(k), "章の種類が出る: " + k + " " + kindsSeen);

        // ---------- 怪我からの復活
        Horse h = HorseProfileTests.horse(900, true);
        long t0 = h.birthMs + 100 * DAY;
        List<Object> res = new ArrayList<>();   // 新しい順
        res.add(race("復帰戦S", "G3", 1, 4, t0 + 50 * DAY));
        res.add(race("前走S", "COND", 4, 3, t0 + 10 * DAY));
        res.add(race("新馬戦", "COND", 2, 2, t0));
        h.injuryLog.clear(); h.noteInjury(t0 + 12 * DAY, t0 + 40 * DAY);
        List<Object> ch = HorseStory.chapters(h, res, List.of(), 0, 0, now);
        Map<String, Object> inj = find(ch, "injury");
        check(inj != null, "怪我の記録と復帰戦から、復活の章ができる: " + kinds(ch));
        if (inj != null) {
            String t = text(inj);
            check(t.contains("復帰戦S"), "復帰戦のレース名が入る: " + t);
            check(t.contains("前走S") || t.contains("怪我") || t.contains("脚"), "怪我の話が入る: " + t);
            check(((String) inj.get("title")).length() > 0, "見出しがある");
        }
        // 復帰戦が負けでも、再起の章になる
        List<Object> res2 = new ArrayList<>(res); res2.set(0, race("復帰戦S", "G3", 8, 4, t0 + 50 * DAY));
        Map<String, Object> inj2 = find(HorseStory.chapters(h, res2, List.of(), 0, 0, now), "injury");
        check(inj2 != null && text(inj2).contains("8着"), "復帰戦が8着なら『再起』の章(着順が入る)");
        // 怪我の記録がなければ、復活の章は出ない
        h.injuryLog.clear();
        check(find(HorseStory.chapters(h, res, List.of(), 0, 0, now), "injury") == null, "記録がなければ復活の章は出ない");
        // 同じ入力なら同じ文章
        h.noteInjury(t0 + 12 * DAY, t0 + 40 * DAY);
        check(HorseStory.chapters(h, res, List.of(), 0, 0, now).toString().equals(HorseStory.chapters(h, res, List.of(), 0, 0, now).toString()), "同じ戦績なら同じ物語");

        // ---------- ライバルとの三番勝負
        Map<String, Object> rv3 = Json.map("otherName", "ライバル号", "otherId", "z", "title", "東西の横綱", "meets", 3, "myWins", 2, "otherWins", 1, "estMs", t0 + 20 * DAY, "estRace", "皐月賞");
        Map<String, Object> rc = find(HorseStory.chapters(h, res, List.of(rv3), 0, 0, now), "rival");
        check(rc != null && (text(rc).contains("三番勝負") || text(rc).contains("三度の対決")), "3回の対決は『三番勝負』: " + (rc == null ? "なし" : text(rc)));
        check(rc != null && text(rc).contains("ライバル号") && text(rc).contains("2勝1敗"), "相手の名前と対戦成績が入る");
        Map<String, Object> rv5 = Json.map("otherName", "ライバル号", "otherId", "z", "title", "東西の横綱", "meets", 5, "myWins", 1, "otherWins", 4, "estMs", t0 + 20 * DAY, "estRace", "皐月賞");
        Map<String, Object> rc5 = find(HorseStory.chapters(h, res, List.of(rv5), 0, 0, now), "rival");
        check(rc5 != null && text(rc5).contains("1勝4敗"), "5回の対決は成績が入る");
        check(find(HorseStory.chapters(h, res, List.of(Json.map("otherName", "x", "otherId", "z", "title", "t", "meets", 1, "myWins", 1, "otherWins", 0, "estMs", 0, "estRace", "")), 0, 0, now), "rival") == null, "1回だけの対戦では章にならない");

        // ---------- 戦績が無い馬・現役・引退
        Horse foal = HorseProfileTests.horse(901, false); foal.runs = 0; foal.wins = 0;
        List<Object> c0 = HorseStory.chapters(foal, List.of(), List.of(), 0, 0, now);
        check(kinds(c0).equals(List.of("birth")), "未出走は誕生の章だけ: " + kinds(c0));
        Horse act = HorseProfileTests.horse(902, false);
        check(kinds(HorseStory.chapters(act, res, List.of(), 0, 0, now)).contains("now") && !kinds(HorseStory.chapters(act, res, List.of(), 0, 0, now)).contains("last"), "現役は『物語はつづく』で終わる");
        Horse ret = HorseProfileTests.horse(903, true);
        List<String> kr = kinds(HorseStory.chapters(ret, res, List.of(), 0, 0, now));
        check(kr.contains("last") && !kr.contains("now"), "引退馬は『ラストラン』がある: " + kr);
        ret.deceased = true; ret.diedMs = now;
        check(kinds(HorseStory.chapters(ret, res, List.of(), 0, 0, now)).contains("end"), "亡くなった馬は旅立ちの章がある");

        // ---------- 怪我の記録の保存
        Horse z = HorseProfileTests.horse(904, false);
        z.noteInjury(1000, 5000); z.noteInjury(7000, 9000);
        check(z.injuredUntilMs == 9000 && z.injuryLog.size() == 2, "noteInjury は療養の終わりと記録を更新する");
        z.shortenInjury(8000);
        check(z.injuredUntilMs == 8000 && z.injuryLog.get(1)[1] == 8000, "獣医で短くなると記録も合わせる");
        Horse back = Horse.fromMap(z.toMap());
        check(back.injuryLog.size() == 2 && back.injuryLog.get(0)[0] == 1000 && back.injuryLog.get(1)[1] == 8000, "怪我の記録は保存して読み戻せる");
        for (int i = 0; i < 20; i++) z.noteInjury(i * 10L, i * 10L + 5);
        check(z.injuryLog.size() == 12, "記録は最大12件");
        Map<String, Object> old = z.toMap(); old.remove("injuryLog");
        check(Horse.fromMap(old).injuryLog.isEmpty(), "古い保存データ(記録なし)も読める");

        System.out.println("HorseStoryTests: " + pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }
}
