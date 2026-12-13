package com.keiba.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 異名(称号)・三冠・栄光の判定。 */
public final class Titles {
    private Titles() {}

    /** 異名の定義。kind で判定方法が変わる。 */
    public static final class TitleDef {
        public enum Kind { WINS, RACE_WIN, GRADE_WINS, EARNINGS, STREAK_WINS, ALL_RACES_WIN, MANUAL }
        public String id, name, description = "";
        public Kind kind = Kind.WINS;
        /** 閾値(勝利数・賞金など) */
        public long threshold = 1;
        /** RACE_WIN / ALL_RACES_WIN / GRADE_WINS で使う対象レース・グレード */
        public List<String> targets = new ArrayList<>();
        public long rewardG = 0;
        public int rewardSkillPoints = 0;
        /** 表示色 */
        public int color = 0xFFD54A;

        public Map<String, Object> toMap() {
            return Json.map("id", id, "name", name, "description", description, "kind", kind.name(), "threshold", threshold,
                    "targets", new ArrayList<Object>(targets), "rewardG", rewardG, "rewardSkillPoints", rewardSkillPoints, "color", color);
        }

        public static TitleDef fromMap(Map<String, Object> m) {
            TitleDef t = new TitleDef();
            t.id = Json.str(m, "id", null); t.name = Json.str(m, "name", t.id); t.description = Json.str(m, "description", "");
            t.kind = Json.en(m, "kind", Kind.class, Kind.WINS); t.threshold = Json.l(m, "threshold", 1);
            for (Object o : Json.list(m, "targets")) t.targets.add(o.toString());
            t.rewardG = Json.l(m, "rewardG", 0); t.rewardSkillPoints = Json.i(m, "rewardSkillPoints", 0);
            t.color = Json.i(m, "color", 0xFFD54A);
            return t;
        }
    }

    /** 三冠など「指定レースを全て勝つ」栄光。 */
    public static final class CrownDef {
        public String id, name, description = "";
        public List<String> raceIds = new ArrayList<>();
        /** 達成者に付く称号の名前(未指定なら name) */
        public String titleName = "";
        public long rewardG = 0;
        public int rewardSkillPoints = 0;
        /** 達成者の仔の素質を少し上げる(殿堂入り扱い) */
        public boolean hallOfFame = true;

        public Map<String, Object> toMap() {
            return Json.map("id", id, "name", name, "description", description, "raceIds", new ArrayList<Object>(raceIds),
                    "titleName", titleName, "rewardG", rewardG, "rewardSkillPoints", rewardSkillPoints, "hallOfFame", hallOfFame);
        }

        public static CrownDef fromMap(Map<String, Object> m) {
            CrownDef c = new CrownDef();
            c.id = Json.str(m, "id", null); c.name = Json.str(m, "name", c.id); c.description = Json.str(m, "description", "");
            for (Object o : Json.list(m, "raceIds")) c.raceIds.add(o.toString());
            c.titleName = Json.str(m, "titleName", ""); c.rewardG = Json.l(m, "rewardG", 0);
            c.rewardSkillPoints = Json.i(m, "rewardSkillPoints", 0); c.hallOfFame = Json.b(m, "hallOfFame", true);
            return c;
        }
    }

    public static final class Award {
        public final String titleId, text;
        public final long rewardG;
        public final int rewardSp;
        public Award(String titleId, String text, long g, int sp) { this.titleId = titleId; this.text = text; rewardG = g; rewardSp = sp; }
    }

    /**
     * レース終了後に呼ぶ。勝利したレースを記録した後で、新しく達成した称号/栄光を返す。
     * 呼び出し側が Horse.titles への追加と賞金支払いを行う。
     */
    public static List<Award> evaluate(Horse h, RaceDef justRaced, int rank, Iterable<TitleDef> titles, Iterable<CrownDef> crowns,
                                       java.util.function.Function<String, RaceDef> raceLookup) {
        List<Award> out = new ArrayList<>();
        // レースの栄光
        if (justRaced != null && rank == 1 && !justRaced.gloryTitle.isEmpty() && !h.titles.contains(justRaced.gloryTitle)) {
            out.add(new Award(justRaced.gloryTitle, "栄光「" + justRaced.gloryTitle + "」を獲得!", 0, 0));
        }
        for (TitleDef t : titles) {
            if (h.titles.contains(t.id)) continue;
            if (satisfied(h, t, raceLookup)) out.add(new Award(t.id, "異名「" + t.name + "」を獲得!", t.rewardG, t.rewardSkillPoints));
        }
        for (CrownDef c : crowns) {
            String tid = "crown:" + c.id;
            if (h.titles.contains(tid) || c.raceIds.isEmpty()) continue;
            boolean all = true;
            for (String r : c.raceIds) if (!h.wonRaces.contains(r)) { all = false; break; }
            if (all) out.add(new Award(tid, (c.titleName.isEmpty() ? c.name : c.titleName) + "を達成!", c.rewardG, c.rewardSkillPoints));
        }
        return out;
    }

    static boolean satisfied(Horse h, TitleDef t, java.util.function.Function<String, RaceDef> lookup) {
        switch (t.kind) {
            case WINS: return h.wins >= t.threshold;
            case EARNINGS: return h.earnings >= t.threshold;
            case RACE_WIN:
                for (String r : t.targets) if (h.wonRaces.contains(r)) return true;
                return false;
            case ALL_RACES_WIN:
                if (t.targets.isEmpty()) return false;
                for (String r : t.targets) if (!h.wonRaces.contains(r)) return false;
                return true;
            case GRADE_WINS: {
                int c = 0;
                for (String rid : h.wonRaces) {
                    RaceDef d = lookup.apply(rid);
                    if (d != null && t.targets.contains(d.officialGrade().name())) c++;
                }
                return c >= t.threshold;
            }
            case STREAK_WINS: return streak(h) >= t.threshold;
            default: return false;
        }
    }

    /** 直近の連勝数(raceHistoryの末尾から、勝利記録と突き合わせられないので wonRaces の末尾を使わず別カウンタが必要)。 */
    static int streak(Horse h) { return h.winStreak; }
}
