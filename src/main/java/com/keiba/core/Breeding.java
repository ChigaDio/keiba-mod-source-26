package com.keiba.core;

import com.keiba.core.Enums.*;

/** 種付け・妊娠・出産のルール。引退した馬だけが繁殖に使える。 */
public final class Breeding {
    private Breeding() {}

    public static final class Config {
        public long pregnancyMs = 2L * 3600_000L;
        /** 繁殖牝馬が再び種付けできるまでの休養 */
        public long mareRestMs = 1L * 3600_000L;
        public long studRestMs = 20L * 60_000L;
        public int maxMareOffspring = 8;
    }

    public static final Config CFG = new Config();

    /** 種牡馬と牝馬の「ライバルの血筋の強さ」を返す関数(GameData が自分の Rivals に結ぶ)。0=つながりなし。 */
    public static volatile java.util.function.BiFunction<Horse, Horse, Double> rivalHook = (a, b) -> 0.0;

    public static double rivalStrength(Horse stud, Horse mare) {
        try { Double d = rivalHook.apply(stud, mare); return d == null ? 0 : d; } catch (RuntimeException e) { return 0; }
    }

    /** 管理画面で明示的に決めた値だけ、設定(CFG)に反映する。 */
    public static void applySettings() {
        if (TradeSettings.isSet("breed.pregnancyHours")) CFG.pregnancyMs = Math.max(1000L, Math.round(TradeSettings.get("breed.pregnancyHours") * 3_600_000.0));
        if (TradeSettings.isSet("breed.mareRestHours")) CFG.mareRestMs = Math.round(TradeSettings.get("breed.mareRestHours") * 3_600_000.0);
        if (TradeSettings.isSet("breed.studRestMin")) CFG.studRestMs = TradeSettings.l("breed.studRestMin") * 60_000L;
        if (TradeSettings.isSet("breed.maxMareOffspring")) CFG.maxMareOffspring = TradeSettings.i("breed.maxMareOffspring");
    }

    public static final class Result {
        public boolean ok, conceived;
        /** 闇市の霊薬が効いた */
        public boolean boosted;
        /** 世界イベント(種付け強化週間)のボーナスが効いた。 */
        public boolean eventBoost;
        /** ライバルの血筋の強さ(0=なし)。受胎率と配合の運が上がった。 */
        public double rival;
        public String message = "";
        public long fee;
    }

    /** 種付けできるか。 */
    public static String validate(Horse mare, Horse stud, long nowMs, boolean studIsTemplate) {
        if (mare.deceased || stud.deceased) return "亡くなった馬では交配できません";
        if (!mare.saleRef.isEmpty() || !stud.saleRef.isEmpty()) return "売りに出し中の馬は種付けできません";
        if (mare.sex != Sex.FILLY) return "牝馬でなければ繁殖に使えません";
        if (mare.ageYears(nowMs, Training.CFG.yearMs) >= Lifecycle.MAX_BREED_AGE + 1) return "繁殖牝馬は" + Lifecycle.MAX_BREED_AGE + "歳までです";
        if (!studIsTemplate && stud.ageYears(nowMs, Training.CFG.yearMs) >= Lifecycle.MAX_BREED_AGE + 1) return "種牡馬は" + Lifecycle.MAX_BREED_AGE + "歳までです";
        if (!mare.retired) return "引退した牝馬のみ種付けできます";
        if (mare.pregnantUntilMs > 0) return "すでに妊娠中です";
        if (mare.lastBreedMs > 0 && nowMs - mare.lastBreedMs < CFG.mareRestMs) return "繁殖牝馬は休養中です";
        if (mare.studCount >= CFG.maxMareOffspring) return "この牝馬はもう繁殖から退く年齢です";
        if (stud.sex != Sex.COLT) return "種牡馬は牡馬でなければなりません(セン馬は不可)";
        if (!stud.retired) return "引退した牡馬のみ種牡馬になれます";
        if (!studIsTemplate) {
            if (!stud.studAvailable) return "この種牡馬は種付けを受け付けていません";
            if (nowMs - stud.lastBreedMs < CFG.studRestMs) return "この種牡馬は休養中です";
        }
        if (mare.id.equals(stud.id)) return "同じ馬同士では交配できません";
        if (stud.id.equals(mare.sireId) || mare.id.equals(stud.sireId) || stud.id.equals(mare.damId)) return "親子での交配はできません";
        Genetics.PairReport pr = Genetics.pairReport(stud, mare);
        if (pr.banned) return "血が近すぎて交配できません(近交係数 " + String.format("%.3f", pr.inbreedF) + " ≥ " + Genetics.inbreedBan() + ")";
        return null;
    }

    /**
     * 種付けを実行する。受胎すれば妊娠状態にし、出産時刻と出産用シードを決める。
     * 料金の徴収・支払いは呼び出し側。fee は種付け料。
     */
    /** 世界イベント(種付け強化週間)の上乗せ {受胎率, 配合の運}。GameData が入れる。 */
    public static volatile java.util.function.LongFunction<double[]> eventHook;

    public static Result breed(Horse mare, Horse stud, boolean studIsTemplate, long fee, long nowMs, long seed) {
        return breed(mare, stud, studIsTemplate, fee, nowMs, seed, TradeSettings.get("gen.luckBase"));
    }

    /** luck=配合の運(0〜1)。Genetics.luck(施設レベル, 配合の能力) で求める。 */
    public static Result breed(Horse mare, Horse stud, boolean studIsTemplate, long fee, long nowMs, long seed, double luck) {
        Result r = new Result();
        String why = validate(mare, stud, nowMs, studIsTemplate);
        if (why != null) { r.message = why; return r; }
        r.ok = true;
        r.fee = fee;
        Rng rng = new Rng(seed);
        Genetics.PairReport pr = Genetics.pairReport(stud, mare);
        double rate = Genetics.conceptionRate(stud, mare, pr.inbreedF, pr.conceptionBonus);
        r.rival = rivalStrength(stud, mare);
        if (r.rival > 0) { rate = Math.min(0.95, rate + RivalBonus.conceptionBonus(r.rival)); luck = Math.min(1, luck + RivalBonus.luckBonus(r.rival)); }
        // 闇市の「種付けの霊薬」。親(牝馬・種牡馬)のどちらかに掛かっていれば、受胎率と配合の運が上がる(使った回数ぶん減る)
        java.util.function.LongFunction<double[]> eh = eventHook;
        double[] ev = eh == null ? null : eh.apply(nowMs);
        if (ev != null && (ev[0] > 0 || ev[1] > 0)) { rate = Math.min(0.97, rate + ev[0]); luck = Math.min(1, luck + ev[1]); r.eventBoost = true; }
        double[] bm = HorseFx.breedBonus(mare, nowMs), bs = HorseFx.breedBonus(stud, nowMs);
        double bConc = bm[0] + bs[0], bLuck = bm[1] + bs[1];
        if (bConc > 0 || bLuck > 0) { rate = Math.min(0.97, rate + bConc); luck = Math.min(1, luck + bLuck); r.boosted = true; HorseFx.useBreed(mare, nowMs); HorseFx.useBreed(stud, nowMs); }
        mare.lastBreedMs = nowMs;
        stud.lastBreedMs = nowMs;
        stud.studCount++;
        if (rng.chance(rate)) {
            r.conceived = true;
            mare.pregnantUntilMs = nowMs + CFG.pregnancyMs;
            mare.pregnantSireId = stud.id;
            mare.pregnantSireName = stud.name;
            mare.pregnancySeed = rng.nextLong();
            mare.pregnancyLuck = Math.max(0, Math.min(1, luck));
            mare.pregnantSireData = stud.toJson();
            mare.studCount++;
            r.message = "受胎しました!出産予定は約" + (CFG.pregnancyMs / 3600_000L) + "時間後です。" + (r.rival > 0 ? "(ライバルの血筋ボーナスが効きました)" : "") + (r.eventBoost ? "(種付け強化週間のボーナスが効きました)" : "");
        } else {
            r.message = "今回は受胎しませんでした…(受胎率" + Math.round(rate * 100) + "%)";
        }
        return r;
    }

    /** 出産予定を過ぎていれば仔を作って返す(母は妊娠状態を解除)。まだなら null。 */
    public static Horse deliverIfDue(Horse mare, long nowMs, SkillLibrary lib, String foalId) {
        if (mare.pregnantUntilMs <= 0 || nowMs < mare.pregnantUntilMs) return null;
        Horse sire = Horse.fromJson(mare.pregnantSireData);
        // 生まれたときにすでに半年ぶん育っている(foal.ageAtBirth)。デビュー(2歳)までの待ち時間が短くなる。
        long born = Ops.rewind(mare.pregnantUntilMs, Math.round(TradeSettings.get("foal.ageAtBirth") * Training.CFG.yearMs));
        Horse foal = Genetics.breed(sire, mare, mare.pregnancySeed, born, foalId, lib, mare.pregnancyLuck);
        foal.ownerUuid = mare.ownerUuid; foal.ownerName = mare.ownerName;
        foal.breederUuid = mare.ownerUuid; foal.breederName = mare.ownerName;
        mare.pregnantUntilMs = 0; mare.pregnancyLuck = 0; mare.pregnantSireData = ""; mare.pregnantSireId = ""; mare.pregnantSireName = "";
        return foal;
    }
}
