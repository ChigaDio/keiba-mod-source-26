package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.ArrayList;
import java.util.List;

/** 出走前の新聞: 印(◎○▲△☆)・展開予想・馬場傾向・馬ごとのコメントを自動生成する。 */
public final class Newspaper {
    private Newspaper() {}

    public static final class Entry {
        public int number, gate;
        public String name, jockey, mark, comment, sexAge;
        public double winProb, placeProb;
        public int popularity;
        public String styleLabel;
    }

    public static final class Paper {
        public String raceName, venueName, conditions;
        public String paceForecast;
        public String trackNote;
        public String headline;
        public double pace;
        public List<Entry> entries = new ArrayList<>();
        public int nigeCount, senkoCount, sashiCount, oikomiCount;

        public String render() {
            StringBuilder sb = new StringBuilder();
            sb.append("【").append(raceName).append("】").append(venueName).append(" ").append(conditions).append("\n");
            sb.append(headline).append("\n");
            sb.append("展開予想: ").append(paceForecast).append("\n").append("馬場: ").append(trackNote).append("\n");
            for (Entry e : entries) {
                sb.append(String.format("%2d番 %s %-8s %s %s  勝率%.0f%%  %s%n", e.number, e.mark, e.name, e.sexAge, e.jockey, e.winProb * 100, e.comment));
            }
            return sb.toString();
        }
    }

    public static Paper generate(String raceName, String venueName, RaceSpec spec, List<Entrant> field,
                                 Forecast fc, List<Horse> horses, long nowMs, long yearMs, Rng rng) {
        Paper p = new Paper();
        p.raceName = raceName; p.venueName = venueName;
        p.conditions = spec.surface().label + spec.distance + "m・" + spec.ground.label + "・" + spec.weather.label;
        int n = field.size();
        for (Entrant e : field) {
            switch (e.style) { case NIGE: p.nigeCount++; break; case SENKO: p.senkoCount++; break; case SASHI: p.sashiCount++; break; default: p.oikomiCount++; }
        }
        // 展開予想(レースの計算と同じペース指数を使う。実際の展開もこの指数で動く)
        int[] sc = {p.nigeCount, p.senkoCount, p.sashiCount, p.oikomiCount};
        double pace = RaceSimulator.paceIndex(sc, n);
        p.pace = pace;
        if (pace > 0.45) p.paceForecast = "逃げ・先行馬が多くハイペース必至(指数" + String.format("%+.1f", pace) + ")。前が苦しく、差し・追込に展開が向きそう";
        else if (pace < -0.45) p.paceForecast = "逃げ・先行馬が少なくスローペース濃厚(指数" + String.format("%+.1f", pace) + ")。前に行ける馬が有利で、差し・追込は届かないかも";
        else if (p.nigeCount == 1 && p.senkoCount >= 2) p.paceForecast = "単騎逃げの形でミドルペース。先行馬に流れが向く";
        else p.paceForecast = "平均的なペースが見込まれ、実力通りの決着になりそう";
        // 馬場
        p.trackNote = trackNote(spec);

        // 並べ替え: 予想順位
        Integer[] idx = new Integer[n];
        for (int i = 0; i < n; i++) idx[i] = i;
        java.util.Arrays.sort(idx, (a, b) -> Integer.compare(fc.popularityRank[a], fc.popularityRank[b]));
        String[] marks = {"◎", "○", "▲", "△", "△"};
        for (int r = 0; r < n; r++) {
            int i = idx[r];
            Entrant e = field.get(i);
            Entry en = new Entry();
            en.number = e.number; en.gate = e.gate; en.name = e.name; en.jockey = e.jockeyName == null || e.jockeyName.isEmpty() ? "-" : e.jockeyName;
            en.winProb = fc.winProb[i]; en.placeProb = fc.placeProb[i]; en.popularity = r + 1;
            en.styleLabel = e.style.label;
            en.mark = r < marks.length ? marks[r] : "";
            Horse h = horses != null && i < horses.size() ? horses.get(i) : null;
            en.sexAge = h == null ? "" : h.sex.label + h.raceAge(nowMs, yearMs);
            en.comment = comment(e, spec, fc, i, r, h, rng);
            p.entries.add(en);
        }
        // ☆: 人気薄で上がりが速い or 適性が高い馬
        for (int r = 5; r < n && r < 12; r++) {
            Entry en = p.entries.get(r);
            Entrant e = field.get(idx[r]);
            boolean fitDist = e.apt.distance(DistanceType.of(spec.distance)).ordinal() <= 1;
            boolean fitSurf = e.apt.surface(spec.surface()).ordinal() <= 1;
            if (fitDist && fitSurf && fc.placeProb[idx[r]] > 0.12) { en.mark = "☆"; break; }
        }
        // 見出し
        Entry top = p.entries.get(0);
        if (top.winProb >= 0.45) p.headline = top.name + "が断然の主役。死角は少ない";
        else if (top.winProb >= 0.28) p.headline = top.name + "が一歩リードも、波乱の余地あり";
        else if (n >= 2 && Math.abs(top.winProb - p.entries.get(1).winProb) < 0.05) p.headline = top.name + "と" + p.entries.get(1).name + "の争いか。混戦模様";
        else p.headline = "混戦。" + top.name + "を中心に展開次第で上位は入れ替わる";
        return p;
    }

    private static String trackNote(RaceSpec spec) {
        StringBuilder sb = new StringBuilder();
        switch (spec.ground) {
            case GOOD: sb.append("良馬場。時計の速い決着になりそう"); break;
            case YIELDING: sb.append("稍重。力のいる馬場でパワー型に注目"); break;
            case SOFT: sb.append("重馬場。スタミナとパワーが問われる"); break;
            default: sb.append("不良馬場。展開・適性が大きく結果を左右する"); break;
        }
        if (spec.weather == Weather.RAIN) sb.append("。雨の影響で脚元に注意");
        if (spec.weather == Weather.SNOW) sb.append("。降雪でさらに時計がかかる");
        double first = spec.course.cornerNo(spec.course.startU(spec.distance));
        if (spec.course.startU(spec.distance) + 0 >= 0) {
            double dToCorner = spec.course.frontStraightLength() - spec.course.startU(spec.distance);
            if (spec.course.segment(spec.course.startU(spec.distance)) == 0 && dToCorner >= 0 && dToCorner < 250) sb.append("。スタート後すぐコーナーで内枠有利");
        }
        return sb.toString();
    }

    private static String comment(Entrant e, RaceSpec spec, Forecast fc, int i, int rank, Horse h, Rng rng) {
        List<String> parts = new ArrayList<>();
        Apt ad = e.apt.distance(DistanceType.of(spec.distance));
        Apt as = e.apt.surface(spec.surface());
        if (ad.ordinal() >= 4) parts.add("距離が合わない");
        else if (ad.ordinal() <= 1) parts.add("この距離は得意");
        if (as.ordinal() >= 4) parts.add(spec.surface().label + "は不得手");
        else if (as.ordinal() <= 1 && rng.chance(0.5)) parts.add(spec.surface().label + "は問題なし");
        switch (e.style) {
            case NIGE: parts.add(rng.chance(0.5) ? "ハナを主張する構え" : "マイペースで逃げたい"); break;
            case SENKO: parts.add("好位から運べる"); break;
            case SASHI: parts.add("中団でためて直線勝負"); break;
            default: parts.add("後方一気にかける"); break;
        }
        if (e.condition >= 1) parts.add("調子は上向き");
        else if (e.condition <= -1) parts.add("状態面に不安");
        Stats s = e.stats;
        int best = 0;
        for (int k = 1; k < 5; k++) if (s.get(k) > s.get(best)) best = k;
        if (s.get(best) >= 800) parts.add(Stats.NAMES[best] + "は一級品");
        if (!e.skills.isEmpty() && rng.chance(0.4)) parts.add("決め手のスキルを秘める");
        if (h != null && h.runs > 0) parts.add(h.runs + "戦" + h.wins + "勝");
        if (h != null && h.runs == 0) parts.add("デビュー戦");
        if (fc.popularityRank[i] >= 6 && fc.placeProb[i] > 0.2) parts.add("人気薄だが一発の魅力");
        if (e.player && rng.chance(0.3)) parts.add("オーナーの期待を背負う");
        // 2〜3個に絞る
        while (parts.size() > 3) parts.remove(rng.nextInt(parts.size()));
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < parts.size(); k++) { if (k > 0) sb.append("。"); sb.append(parts.get(k)); }
        return sb.toString();
    }
}
