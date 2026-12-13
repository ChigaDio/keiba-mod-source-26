package com.keiba.core;

import java.util.*;

/**
 * 牧場の馬の1日の過ごし方(Minecraft に依存しない)。時刻は「牧場の時計」(0〜24時)。
 * 朝のごはん → 朝の運動(放牧地 / 調教コース) → 放牧場 → 昼は厩舎で休む → 午後は放牧地 → 夕方の放牧場 → 夕ごはん → 夜は厩舎。
 * 馬ごとに少しずらし、日替わりで放牧場と放牧地を入れ替える。怪我の馬は厩舎、疲れた馬は軽い放牧場だけ。
 */
public final class RanchSchedule {
    private RanchSchedule() {}

    public enum Activity {
        STABLE("厩舎で休んでいる"), FEED("厩舎でごはん"), PADDOCK("放牧場で遊んでいる"), PASTURE("放牧地で草を食べている"), TRAIN("調教コースを走っている");
        public final String label;
        Activity(String l) { label = l; }
    }

    public static final class Block {
        public final double from, to; public final Activity activity;
        Block(double f, double t, Activity a) { from = f; to = t; activity = a; }
    }

    private static int h(String id, int salt) { int x = (id == null ? 0 : id.hashCode()) * 31 + salt * 7919; x ^= x >>> 15; x *= 0x2c1b3c6d; x ^= x >>> 12; return x & 0x7fffffff; }

    /** 馬ごとの時刻のずれ(時間)。-0.4〜+0.4。 */
    private static double shift(String horseId) { return (h(horseId, 1) % 81 - 40) / 100.0; }

    /** 馬の1日の予定表(0時始まり)。day は日替わり用の通し日。 */
    public static List<Block> timeline(String horseId, int level, int day, boolean injured, boolean tired) {
        List<Block> l = new ArrayList<>();
        if (injured) { l.add(new Block(0, 24, Activity.STABLE)); return l; }
        double s = shift(horseId);
        boolean swap = ((h(horseId, 2) + day) & 1) == 1;
        Activity morning = (level >= 4 && h(horseId, 3) % 3 == 0 && !tired) ? Activity.TRAIN : (swap ? Activity.PADDOCK : Activity.PASTURE);
        Activity mid = swap ? Activity.PASTURE : Activity.PADDOCK;
        Activity afternoon = tired ? Activity.PADDOCK : (swap ? Activity.PADDOCK : Activity.PASTURE);
        Activity evening = (level >= 4 && h(horseId, 4) % 4 == 0 && !tired) ? Activity.TRAIN : Activity.PADDOCK;
        if (tired) { morning = Activity.PADDOCK; mid = Activity.PADDOCK; }
        double[] t = {0, 5.5 + s, 6.5 + s, 10 + s, 12 + s, 13.5 + s, 16.5 + s, 18 + s, 19 + s, 24};
        Activity[] a = {Activity.STABLE, Activity.FEED, morning, mid, Activity.STABLE, afternoon, evening, Activity.FEED, Activity.STABLE};
        for (int i = 0; i < a.length; i++) l.add(new Block(t[i], t[i + 1], a[i]));
        return l;
    }

    public static Activity activityAt(double hour, String horseId, int level, int day, boolean injured, boolean tired) {
        double hr = ((hour % 24) + 24) % 24;
        for (Block b : timeline(horseId, level, day, injured, tired)) if (hr >= b.from && hr < b.to) return b.activity;
        return Activity.STABLE;
    }

    public static String hourText(double hour) {
        int m = (int) Math.round(((hour % 24) + 24) % 24 * 60);
        return String.format("%d:%02d", (m / 60) % 24, m % 60);
    }

    /**
     * その活動の目的地(設計図のローカル座標 {x,y,z})。idx はその牧場で暮らす馬の通し番号、step は時間とともに変わる値(うろうろさせる)。
     * 馬房が足りない馬は、厩舎の活動のときは放牧地で過ごす。
     */
    public static int[] target(RanchBlueprint.Plan plan, Activity a, int idx, int step) {
        List<int[]> stalls = plan.spots("stall"), pad = plan.spots("paddock"), pas = plan.spots("pasture"), oval = plan.spots("oval");
        int areas = Math.max(1, plan.paddocks());
        switch (a) {
            case STABLE: case FEED:
                if (idx < stalls.size()) return stalls.get(idx);
                return pas.isEmpty() ? plan.spot1("yard") : pas.get((idx * 7 + step) % pas.size());
            case PADDOCK: {
                if (pad.isEmpty()) break;
                int per = Math.max(1, pad.size() / areas);
                int area = idx % areas;
                return pad.get(Math.min(pad.size() - 1, area * per + ((idx / areas + step) % per)));
            }
            case TRAIN:
                if (!oval.isEmpty()) return oval.get((idx * 3 + step) % oval.size());
                return target(plan, Activity.PADDOCK, idx, step);
            case PASTURE: default:
                if (pas.isEmpty()) break;
                return pas.get((idx * 5 + step * 3) % pas.size());
        }
        return plan.spot1("yard");
    }
}
