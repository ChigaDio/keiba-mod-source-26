package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.*;

/**
 * 馬を右クリックしたときに出す「馬カード」の中身。
 * 自分の馬 = 能力・適性・スキル・調子・評価(すべて見える)。
 * 他の人の馬・CPUの馬 = 見た目と成績と、自分の牧場レベルに応じた「見立てコメント」だけ(能力の数字は出さない)。
 */
public final class HorseCard {
    private HorseCard() {}

    public static String grade(int v) {
        if (v >= 1100) return "S"; if (v >= 900) return "A"; if (v >= 700) return "B"; if (v >= 550) return "C";
        if (v >= 400) return "D"; if (v >= 300) return "E"; if (v >= 200) return "F"; return "G";
    }

    /** その馬の「いまの立場」。 */
    public static String role(Horse h, long now) {
        if (h.deceased) return "故馬";
        if (h.retired) return h.sex == Sex.FILLY ? "繁殖牝馬" : "種牡馬";
        long yearMs = Training.CFG.yearMs;
        if (h.ageYears(now, yearMs) < 2.0) return "幼駒";
        return "競走馬";
    }

    /** 共通部分(誰が見ても同じ)。 */
    public static Map<String, Object> common(GameData data, Horse h, String viewerUuid, long now) {
        long yearMs = Training.CFG.yearMs;
        boolean mine = viewerUuid != null && !viewerUuid.isEmpty() && viewerUuid.equals(h.ownerUuid);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", h.id); m.put("name", h.name); m.put("nickname", h.nickname == null ? "" : h.nickname);
        m.put("sex", h.sex.label); m.put("age", Math.round(h.ageYears(now, yearMs) * 10) / 10.0);
        m.put("role", role(h, now)); m.put("mine", mine);
        m.put("owner", h.ownerName == null || h.ownerName.isEmpty() ? (mine ? "あなた" : "牧場の馬") : h.ownerName);
        m.put("coat", h.coat == null ? "" : h.coat.japaneseName());
        m.put("coatDesc", h.coat == null ? "" : h.coat.describe());
        m.put("bodyColor", h.coat == null ? 0x8B5A2B : h.coat.bodyColor());
        m.put("wins", h.wins); m.put("runs", h.runs); m.put("g1Wins", h.g1Wins); m.put("earnings", h.earnings);
        m.put("hallOfFame", h.hallOfFameMs > 0);
        m.put("sire", h.sireName == null ? "" : h.sireName); m.put("dam", h.damName == null ? "" : h.damName);
        m.put("lineage", h.lineage == null ? "" : h.lineage);
        m.put("titles", new ArrayList<Object>(h.titles == null ? List.<String>of() : h.titles));
        m.put("injured", h.isInjured(now));
        m.put("pregnant", h.pregnantUntilMs > 0);
        m.put("studAvailable", h.studAvailable);
        m.put("forSale", h.saleRef != null && !h.saleRef.isEmpty());
        return m;
    }

    /** 他の人の馬: 牧場レベルに応じた見立てだけ。 */
    public static Map<String, Object> foreign(GameData data, Horse h, String viewerUuid, long now) {
        Map<String, Object> m = common(data, h, viewerUuid, now);
        int level = Appraisal.levelOf(data, viewerUuid);
        m.put("level", level);
        m.put("comments", new ArrayList<Object>(Appraisal.comments(h, level, viewerUuid, now)));
        m.put("accuracy", (int) Math.round(Appraisal.accuracyOf(level) * 100));
        m.put("view", "foreign");
        return m;
    }

    /** 自分の馬: 能力・適性・調子・評価。 */
    public static Map<String, Object> own(GameData data, Horse h, long now) {
        long yearMs = Training.CFG.yearMs;
        Training.tick(h, now, Math.max(h.lastTrainMs, h.lastFeedMs));
        Map<String, Object> m = common(data, h, h.ownerUuid, now);
        m.put("view", "own");
        List<Object> stats = new ArrayList<>();
        int best = 0, room = 0;
        for (int i = 0; i < 5; i++) {
            int v = h.stats.get(i), p = h.potential.get(i);
            stats.add(Json.map("name", Stats.NAMES[i], "value", v, "potential", p, "grade", grade(v), "potGrade", grade(p)));
            if (v > h.stats.get(best)) best = i;
            room += Math.max(0, p - v);
        }
        m.put("stats", stats);
        Aptitudes a = h.apt;
        m.put("apt", Json.map("turf", a.turf.name(), "dirt", a.dirt.name(), "sprint", a.sprint.name(), "mile", a.mile.name(), "middle", a.middle.name(),
                "long", a.longD.name(), "nige", a.nige.name(), "senko", a.senko.name(), "sashi", a.sashi.name(), "oikomi", a.oikomi.name()));
        List<Object> sk = new ArrayList<>();
        for (String id : h.skills) {
            Skill s = data.skills.get(id);
            if (s != null) sk.add(Json.map("id", id, "name", s.name, "desc", s.description, "rarity", s.rarity.name(), "icon", s.iconKind()));
        }
        m.put("skills", sk);
        m.put("mood", h.mood); m.put("fatigue", h.fatigue); m.put("health", h.health); m.put("fullness", h.fullness);
        m.put("temper", h.temper.label); m.put("growth", h.growth.label);
        m.put("lifespan", Math.round(h.lifespanYears() * 10) / 10.0);
        m.put("buff", h.buffKind >= 0 && now < h.buffUntilMs ? (h.buffKind == 5 ? "全般" : Stats.NAMES[h.buffKind]) + " ×" + Math.round(h.buffMul * 100) / 100.0 : "");
        m.put("fx", BlackMarket.fxView(h, now));
        // ---- 評価 ----
        int total = h.stats.total();
        int avg = total / 5;
        Map<String, Object> ev = new LinkedHashMap<>();
        ev.put("grade", grade(avg)); ev.put("avg", avg); ev.put("total", total);
        ev.put("best", Stats.NAMES[best]);
        ev.put("room", room);
        ev.put("roomLabel", room >= 600 ? "まだまだ伸びそう" : room >= 250 ? "もう少し伸びしろがある" : room > 0 ? "完成に近い" : "ほぼ完成している");
        ev.put("fair", Valuation.horseFair(data, h, now));
        Style st = h.apt.bestStyle();
        Surface sf = h.apt.turf.ordinal() <= h.apt.dirt.ordinal() ? Surface.TURF : Surface.DIRT;
        DistanceType bd = DistanceType.MILE; int bo = 9;
        for (DistanceType d : DistanceType.values()) if (h.apt.distance(d).ordinal() < bo) { bo = h.apt.distance(d).ordinal(); bd = d; }
        ev.put("style", st.label); ev.put("surface", sf.label); ev.put("distance", bd.label);
        ev.put("summary", summary(h, grade(avg), Stats.NAMES[best], st, sf, bd, room));
        m.put("eval", ev);
        return m;
    }

    private static String summary(Horse h, String gr, String best, Style st, Surface sf, DistanceType bd, int room) {
        return "総合" + gr + "。" + best + "が持ち味で、" + sf.label + "の" + bd.label + "を" + st.label + "で走るのが合っています。"
                + (room >= 600 ? "まだ伸びしろが大きいので、じっくり育てましょう。" : room >= 250 ? "調教でまだ伸ばせます。" : "能力はほぼ出そろっています。");
    }

    public static Map<String, Object> build(GameData data, Horse h, String viewerUuid, long now) {
        boolean mine = viewerUuid != null && !viewerUuid.isEmpty() && viewerUuid.equals(h.ownerUuid);
        return mine ? own(data, h, now) : foreign(data, h, viewerUuid, now);
    }
}
