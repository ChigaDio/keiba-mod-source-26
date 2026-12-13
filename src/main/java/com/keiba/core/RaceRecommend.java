package com.keiba.core;

import java.util.*;

/**
 * 「この馬に合うレース」のおすすめ。出走登録を受付中のレースのうち、その馬が出られるもの(年齢・怪我・放牧直後・時間帯の重なりなどを満たすもの)を、
 * 馬場(芝/ダート)と距離の適性が高い順に並べる。Minecraft に依存しない(マイページ・タブレット・馬の右クリックの画面が同じものを使う)。
 */
public final class RaceRecommend {
    private RaceRecommend() {
    }

    public static final class Rec {
        public RaceInstance inst;
        public RaceDef def;
        public boolean auto;
        public double score;
        public String note = "";
    }

    private static int aptScore(Enums.Apt a) {
        return 8 - a.ordinal(); // S=8 … G=1
    }

    /**
     * @param autos 自動開催(新馬戦・未勝利など)の受付中のレース。無ければ空
     * @return おすすめ順(良い順)。最大 limit 件
     */
    public static List<Rec> pick(GameData data, Scheduler sch, Collection<RaceInstance> autos, Horse h, String ownerUuid, long now, int limit) {
        List<Rec> out = new ArrayList<>();
        if (h == null || h.deceased || h.retired || h.location != Enums.Location.FARM || !h.saleRef.isEmpty())
            return out;
        long yearMs = Training.CFG.yearMs;
        boolean ugOk = Underground.canSee(data.store, ownerUuid);
        for (RaceInstance inst : sch.all()) {
            if (inst.state != RaceInstance.State.REGISTRATION)
                continue;
            RaceDef d = data.races.get(inst.raceId);
            if (d == null || inst.entryOf(h.id) != null)
                continue;
            if (Underground.isRace(d) && (!ugOk || Underground.entryBlock(data.store, ownerUuid) != null))
                continue;
            if (h.registeredRaceId.startsWith("auto-"))
                continue;
            if (Eligibility.check(h, d, now, yearMs) != null)
                continue;
            if (!d.customId.isEmpty()) {
                boolean mineIn = false;
                for (RaceInstance.Entry en : inst.entries)
                    if (!en.com && ownerUuid.equals(en.ownerUuid))
                        mineIn = true;
                if (mineIn || (!d.cpuOk && CpuOwner.isCpu(ownerUuid)))
                    continue;
            }
            if (sch.timeConflict(h.id, inst, now) != null)
                continue;
            out.add(rec(inst, d, false, h));
        }
        if (autos != null && h.registeredRaceId.isEmpty())
            for (RaceInstance inst : autos) {
                RaceDef d = data.races.get(inst.raceId);
                if (d == null || now >= inst.closeMs || inst.entryOf(h.id) != null)
                    continue;
                if (inst.playerEntryCount() >= d.maxField || Eligibility.check(h, d, now, yearMs) != null)
                    continue;
                out.add(rec(inst, d, true, h));
            }
        out.sort((a, b) -> Double.compare(b.score, a.score));
        return out.size() > limit ? new ArrayList<>(out.subList(0, Math.max(0, limit))) : out;
    }

    private static Rec rec(RaceInstance inst, RaceDef d, boolean auto, Horse h) {
        Rec r = new Rec();
        r.inst = inst;
        r.def = d;
        r.auto = auto;
        Enums.Apt sa = h.apt.surface(d.surface), da = h.apt.distance(Enums.DistanceType.of(d.distance));
        double s = aptScore(sa) * 2.0 + aptScore(da) * 2.0;
        if (d.debutOnly && h.runs == 0)
            s += 3; // 新馬戦はデビュー前の馬にぴったり
        s += Math.log10(Math.max(1, d.prize)) * 0.3; // 賞金が高いほうを少し優先
        r.score = s;
        r.note = d.surface.label + "適性" + sa.name() + " / 距離適性" + da.name();
        return r;
    }

    /** 画面・API 用の1件ぶん。 */
    public static Map<String, Object> toMap(Rec r, long now) {
        long remaining = r.auto ? Math.max(0, r.inst.closeMs - now) : 0;
        return Json.map("instance", r.inst.id, "race", r.def.name, "grade", r.def.grade.name(), "gradeLabel", r.def.grade.label, "surface", r.def.surface.label,
                "distance", r.def.distance, "prize", r.def.prize, "fee", r.def.entryFee, "auto", r.auto, "note", r.note,
                "score", Math.round(r.score * 10) / 10.0, "remainingMs", remaining);
    }
}
