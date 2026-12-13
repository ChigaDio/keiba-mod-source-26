package com.keiba.core;

import java.util.*;

/** 紹介文・ヒストリー: 型の数(1500種類以上)・差し込み残りなし・同じ戦績なら同じ文・現役の秘密は書かない・騎手の名前は出ない。 */
public class HorseProfileTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static final String[] RACES = {"桜花賞", "皐月賞", "天皇賞(秋)", "有馬記念", "新馬戦", "未勝利戦", "京王杯", "宝塚記念", "ジャパンC", "菊花賞"};
    static final String[] GR = {"G1", "G1", "G1", "G1", "COND", "COND", "G3", "G1", "G1", "G1"};

    static List<Object> results(Rng r, int n, long ms0) {
        List<Object> l = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int k = r.nextInt(RACES.length), rank = r.chance(0.35) ? 1 : 1 + r.nextInt(10);
            l.add(0, Json.map("instance", "i" + i, "race", RACES[k], "grade", GR[k], "ms", ms0 + i * 86_400_000L, "venue", r.chance(0.5) ? "東京競馬場" : "中山競馬場", "surface", r.chance(0.7) ? "芝" : "ダート",
                    "distance", 1200 + 200 * r.nextInt(8), "rank", rank, "field", 8 + r.nextInt(10), "margin", Math.round(r.nextDouble() * 20) / 10.0, "last3f", 33 + r.nextDouble() * 4,
                    "pop", 1 + r.nextInt(12), "odds", 1.5 + r.nextDouble() * 40, "jockey", "吉田", "style", new String[]{"逃げ", "先行", "差し", "追込"}[r.nextInt(4)], "prize", 1000));
        }
        return l;
    }

    static Horse horse(int i, boolean retired) {
        Horse h = new Horse();
        h.id = "h" + i; h.name = "テスト馬" + i; h.sex = i % 2 == 0 ? Enums.Sex.COLT : Enums.Sex.FILLY;
        h.sireName = "父馬" + i; h.damName = "母馬" + i; h.lineage = "テスト系"; h.breederName = "牧場" + i; h.ownerName = "オーナー" + i;
        h.ped[6] = "x|母父" + i; h.birthMs = 1_700_000_000_000L; h.runs = 12 + i % 20; h.wins = 3 + i % 6; h.seconds = 2 + i % 4; h.thirds = 1 + i % 3; h.g1Wins = i % 3;
        h.earnings = 12_345_000_000L + i; h.titles.add("芝の貴公子"); h.titles.add("ターフの雷神"); h.bloodNote = "ニックス成立";
        h.retired = retired; h.offspringWins = 5; h.offspringG1 = i % 2;
        h.stats = new Stats(900, 700, 600, 500, 400); h.temper = Enums.Temper.FIERCE; h.growth = Enums.Growth.LATE;
        return h;
    }

    public static void main(String[] args) {
        // ---------- 数
        long kinds = HorseProfile.kinds();
        System.out.println("  型 " + HorseProfile.templateCount() + " 本 / 展開後の違う文の部品 " + kinds);
        check(kinds >= 1500, "文の部品が1500種類以上: " + kinds);
        for (Map.Entry<String, Long> e : HorseProfile.kindsByGroup().entrySet()) check(e.getValue() >= 8, "分野ごとに十分な数: " + e.getKey() + "=" + e.getValue());
        boolean unknownVocab = false;
        try { HorseProfile.kinds(); } catch (RuntimeException ex) { unknownVocab = true; }
        check(!unknownVocab, "未定義の言い回しがない");
        Set<String> okSlots = new HashSet<>(Arrays.asList("name sex sire dam damsire lineage breeder coat runs wins seconds thirds g1 earn bloodNote title1 title2 age0 age1 sibCount offspring offWins offG1 debutRace debutRank bestRank favCount favWins streak style bestStyleWins favSurface favSurfaceWins favDist favVenue distRange bestRace bestVenue bestGrade last3f last3fRace margin marginRace upsetPop upsetOdds upsetRace comebackRace loseRace firstWinRace firstWinN rivalName rivalTitle rivalMeets myWins otherWins temper growth topStat subStat aptNote rank field pop odds".split(" ")));
        boolean slotsOk = true; String bad = "";
        for (String t : HorseProfile.allTemplates()) for (String sl : Tpl.slotsOf(t)) if (!okSlots.contains(sl)) { slotsOk = false; bad = t; }
        check(slotsOk, "型の差し込み名はすべて既知: " + bad);

        // ---------- 紹介文
        Rng r = new Rng(7);
        long now = 1_700_000_000_000L + 400L * 86_400_000L;
        int leftover = 0, jockey = 0, empty = 0, noEnd = 0; Set<String> sentences = new HashSet<>(); Set<String> texts = new HashSet<>();
        List<Object> rivals = List.of(Json.map("otherName", "好敵手号", "otherId", "z", "title", "宿命の二強", "meets", 4, "myWins", 2, "otherWins", 2, "estMs", now - 1000, "estRace", "有馬記念"));
        for (int i = 0; i < 300; i++) {
            Horse h = horse(i, i % 3 == 0);
            if (i % 7 == 0) { h.deceased = true; h.diedMs = now; h.hallOfFameMs = now - 5; }
            HorseProfile.Intro in = HorseProfile.intro(h, results(r, 3 + i % 30, h.birthMs + 86_400_000L * 30), i % 2 == 0 ? rivals : List.of(), i % 5, i % 4, now);
            String t = in.text();
            if (t.contains("{") || t.contains("}") || t.contains("<") || in.catchCopy.contains("{") || in.catchCopy.contains("<")) leftover++;
            if (t.contains("吉田") || t.contains("騎手") || t.contains("鞍上")) jockey++;
            if (in.sentences.size() < 4 || in.catchCopy.isEmpty()) empty++;
            if (!t.endsWith("。")) noEnd++;
            sentences.addAll(in.sentences); texts.add(t);
        }
        check(leftover == 0, "差し込みや記号が残らない: " + leftover);
        check(jockey == 0, "騎手の名前・語が出ない");
        check(empty == 0, "どの馬も4文以上と、ひとことがある: " + empty);
        check(noEnd == 0, "文は句点で終わる");
        check(sentences.size() > 600, "違う文がたくさん出る: " + sentences.size());
        check(texts.size() > 280, "紹介文は馬ごとに違う: " + texts.size());

        // 同じ戦績なら同じ文
        Horse h1 = horse(1, true); List<Object> rs = results(new Rng(3), 10, h1.birthMs + 86_400_000L * 30);
        check(HorseProfile.intro(h1, rs, List.of(), 0, 0, now).text().equals(HorseProfile.intro(h1, rs, List.of(), 0, 0, now).text()), "同じ戦績なら同じ紹介文");
        Horse h2 = horse(1, true); h2.runs++; h2.wins++;
        check(!HorseProfile.intro(h1, rs, List.of(), 0, 0, now).text().equals(HorseProfile.intro(h2, rs, List.of(), 0, 0, now).text()), "戦績が増えると文も変わる");

        // 現役の秘密は書かない・引退後は書く
        int leakA = 0, shownR = 0;
        for (int i = 0; i < 200; i++) {
            Horse ha = horse(i, false), hr = horse(i, true);
            String ta = HorseProfile.intro(ha, results(new Rng(i), 8, ha.birthMs + 100), List.of(), 0, 0, now).text();
            String tr = HorseProfile.intro(hr, results(new Rng(i), 8, ha.birthMs + 100), List.of(), 0, 0, now).text();
            if (ta.contains("激しい") || ta.contains("晩成") || ta.contains("スピード") || ta.contains("スタミナ")) leakA++;
            if (tr.contains("激しい") || tr.contains("晩成") || tr.contains("スピード")) shownR++;
        }
        check(leakA == 0, "現役の馬の気性・成長型・能力は書かない: " + leakA);
        check(shownR > 20, "引退した馬には書くことがある: " + shownR);

        // 未出走・戦績なしでも作れる
        Horse nb = new Horse(); nb.id = "nb"; nb.name = "新顔"; nb.birthMs = now - 1000;
        HorseProfile.Intro ni = HorseProfile.intro(nb, new ArrayList<>(), List.of(), 0, 0, now);
        check(ni.sentences.size() >= 2 && !ni.text().contains("{"), "戦績のない馬でも作れる: " + ni.text());

        // ---------- ヒストリー
        Horse hh = horse(5, true); hh.hallOfFameMs = now - 10;
        Map<String, Object> hist = HorseProfile.history(hh, results(new Rng(5), 12, hh.birthMs + 86_400_000L * 30), rivals, 2, 3, now);
        List<?> races = (List<?>) hist.get("races"), tl = (List<?>) hist.get("timeline");
        check(races.size() == 12 && !races.isEmpty(), "1走ごとの記録: " + races.size());
        boolean remarks = true, noJ = true; long last = 0; boolean sorted = true;
        for (Object o : races) { @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o; if (Json.str(m, "remark", "").isEmpty() || Json.str(m, "remark", "").contains("{")) remarks = false; if (m.containsKey("jockey")) noJ = false; }
        for (Object o : tl) { @SuppressWarnings("unchecked") long ms = Json.l((Map<String, Object>) o, "ms", 0); if (ms < last) sorted = false; last = ms; }
        check(remarks, "1走ごとのひとことが全部ある");
        check(noJ, "騎手の項目は出さない");
        check(sorted && tl.size() >= 4, "年表は時刻順: " + tl.size());
        check(((String) ((Map<?, ?>) tl.get(0)).get("kind")).equals("birth") && tl.stream().anyMatch(o -> "hof".equals(((Map<?, ?>) o).get("kind"))), "誕生から殿堂入りまで年表にある");
        check(hist.get("intro") != null && !((String) hist.get("intro")).isEmpty() && ((List<?>) hist.get("pedigree")).size() == 14, "紹介文と血統表");
        // ひとことが全部の結果の型で作れる
        int noRemark = 0;
        for (int i = 0; i < 400; i++) { @SuppressWarnings("unchecked") Map<String, Object> rr = (Map<String, Object>) results(new Rng(i), 1, 0).get(0); if (HorseProfile.remark(rr, i, i).isEmpty()) noRemark++; }
        check(noRemark == 0, "どの結果にもひとことがつく");

        System.out.println("HorseProfileTests: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
