package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.*;

/**
 * 「出られるレースがない」を調べる。馬の典型(年齢×勝ち数×性別)ごとに、いまのレース一覧のうち出走資格を満たすレースを数える。
 * 0件=穴(その馬は何もできない)、少ない=薄い。管理画面の「出走できるレースの穴」で見られる。
 */
public final class RaceCoverage {
    private RaceCoverage() {}

    public static final class Row {
        public int age, wins; public Sex sex; public boolean senior;
        public List<String> races = new ArrayList<>();
        public int auto, manual;
        public Map<String, Object> toMap() {
            return Json.map("age", age, "wins", wins, "sex", sex == Sex.FILLY ? "牝" : "牡", "senior", senior,
                    "count", races.size(), "auto", auto, "manual", manual, "races", races);
        }
    }

    /** 典型の馬を作る。勝ち数>0なら新馬戦/未勝利戦を勝っている想定(自動処理レースの条件を満たす)。 */
    static Horse archetype(Collection<RaceDef> races, int age, int wins, Sex sex, boolean senior, long nowMs, long yearMs) {
        Horse h = new Horse();
        h.id = "cov"; h.sex = sex; h.senior = senior;
        h.birthMs = Ops.rewind(nowMs, Math.round((age + 0.5) * yearMs));
        h.wins = wins; h.runs = Math.max(wins, 1) + wins; h.earnings = wins * 3000L * Money.K;
        if (wins > 0) for (RaceDef r : races) if (r.grade == Grade.MAIDEN) h.wonRaces.add(r.id);
        return h;
    }

    public static List<Row> analyze(Collection<RaceDef> races, long yearMs) {
        long now = 1_000_000_000_000L;
        List<Row> out = new ArrayList<>();
        int[] winSteps = {0, 1, 2, 3, 4, 6, 10};
        for (int age = 2; age <= Lifecycle.MAX_RACE_AGE; age++) for (int w : winSteps) for (Sex sx : new Sex[]{Sex.COLT, Sex.FILLY}) {
            if (age == 2 && w > 3) continue;                     // 2歳でそこまで勝つのは非現実的
            Row r = new Row(); r.age = age; r.wins = w; r.sex = sx; r.senior = age >= 4 && w > 0;
            Horse h = archetype(races, age, w, sx, false, now, yearMs);
            for (RaceDef d : races) {
                if (d.venueType == RaceDef.VenueType.OVERSEAS) continue;
                if (!d.requiredTitles.isEmpty()) continue;
                // 未出走の馬は、新馬戦のみ(runs==0)。ここでは「デビュー後」の馬を見たいので runs>0 とする
                if (Eligibility.check(h, d, now, yearMs) == null) { r.races.add(d.id); if (d.auto) r.auto++; else r.manual++; }
            }
            out.add(r);
        }
        return out;
    }

    /** 穴(出られるレースが0)や薄い(1以下)ところだけを文章にして返す。 */
    public static List<String> problems(Collection<RaceDef> races, long yearMs, int minCount) {
        List<String> l = new ArrayList<>();
        for (Row r : analyze(races, yearMs)) {
            if (r.races.size() < minCount)
                l.add(r.age + "歳・" + r.wins + "勝・" + (r.sex == Sex.FILLY ? "牝" : "牡") + ": 出られるレース" + r.races.size() + "件");
        }
        return l;
    }
}
