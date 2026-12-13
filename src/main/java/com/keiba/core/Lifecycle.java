package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.List;

/** レース後の成績反映・引退・加齢などの更新。 */
public final class Lifecycle {
    private Lifecycle() {}

    /** 競走馬としては9歳まで(10歳になったら自動で引退) */
    public static int MAX_RACE_AGE = 9;
    /** 種牡馬・繁殖牝馬としては21歳まで(22歳になると種付けできない) */
    public static int MAX_BREED_AGE = 21;

    /** 管理画面で明示的に決めた値だけ反映する。 */
    public static void applySettings() {
        if (TradeSettings.isSet("horse.raceMaxAge")) MAX_RACE_AGE = TradeSettings.i("horse.raceMaxAge");
        if (TradeSettings.isSet("horse.breedMaxAge")) MAX_BREED_AGE = TradeSettings.i("horse.breedMaxAge");
    }

    /** 標準の寿命(年)。馬のidから決まる24.0〜30.0年。 */
    public static double defaultLifespan(String id) {
        int h = id == null ? 0 : id.hashCode();
        h ^= (h >>> 16); h *= 0x45d9f3b; h ^= (h >>> 16);
        return 24.0 + (Math.abs(h % 601)) / 100.0;
    }

    public enum LifeEvent { NONE, RETIRED_BY_AGE, DIED }

    /**
     * 年齢による引退・寿命を反映する。状態が変わったら変わった内容を返す(保存は呼び出し側)。
     * 引退した馬も時間で歳をとり、寿命を迎えると亡くなる(記録は残る)。
     */
    public static LifeEvent checkLife(Horse h, long nowMs, long yearMs) {
        if (h.deceased) return LifeEvent.NONE;
        double age = Ops.elapsed(h.birthMs, nowMs) / (double) yearMs;
        if (age >= h.lifespanYears()) {
            h.deceased = true;
            h.diedMs = Ops.after(h.birthMs, Math.round(h.lifespanYears() * yearMs));
            if (!h.retired) retire(h);
            h.studAvailable = false; h.registeredRaceId = ""; h.location = Enums.Location.FARM;
            h.pregnantUntilMs = 0; h.pregnantSireData = ""; h.pregnantSireId = ""; h.pregnantSireName = "";
            if (h.hallOfFameMs == 0 && Rankings.eligibleForHall(h)) h.hallOfFameMs = nowMs;
            return LifeEvent.DIED;
        }
        if (!h.retired && age >= MAX_RACE_AGE + 1) { retire(h); return LifeEvent.RETIRED_BY_AGE; }
        return LifeEvent.NONE;
    }

    public static final class RaceOutcome {
        public long prize;
        public int skillPoints;
        public boolean retiredNow;
        public String message = "";
    }

    /** レース結果を馬に反映する。rank=1始まり。fieldSize=頭数。 */
    public static RaceOutcome applyResult(Horse h, RaceDef r, int rank, int fieldSize, Rng rng) {
        RaceOutcome o = new RaceOutcome();
        h.runs++;
        HorseFx.afterRace(h, System.currentTimeMillis());   // 出走回数で切れる闇市の効果を1つ減らす
        if (rank == 1) { h.wins++; h.winStreak++; if (!h.wonRaces.contains(r.id)) h.wonRaces.add(r.id); if (r.officialGrade() == Grade.G1) h.g1Wins++; }
        else h.winStreak = 0;
        if (rank == 2) h.seconds++;
        if (rank == 3) h.thirds++;
        long prize = 0;
        if (rank >= 1 && rank <= 5) prize = Math.round(r.prize * r.prizeShare[rank - 1]);
        h.earnings += prize;
        o.prize = prize;
        // スキルポイント: 参加で少し、上位でボーナス
        int sp = TradeSettings.i("sp.perRace") + Math.max(0, (fieldSize - rank)) * TradeSettings.i("sp.perRankAhead");
        if (rank == 1) sp += r.winSkillPoints;
        else if (rank <= 3) sp += r.winSkillPoints / 3;
        o.skillPoints = sp;
        h.skillPoints += sp;
        // レース後の疲労とやる気。疲れたまま・連闘で走ると怪我をしやすい
        long nowMs = System.currentTimeMillis();
        int preFatigue = h.fatigue;
        boolean backToBack = h.lastRaceMs > 0 && nowMs - h.lastRaceMs < BACK_TO_BACK_MS;
        h.lastRaceMs = nowMs;
        h.fatigue = Math.min(100, h.fatigue + 35 + rng.nextInt(15));
        if (rank == 1 && h.mood < 2) h.mood++;
        else if (rank > fieldSize * 0.7 && h.mood > -2) h.mood--;
        // 重いレースの後は怪我の可能性
        double injury = (0.015 + (100 - h.health) * 0.0004 + Math.max(0, preFatigue - 40) * 0.0006 + (backToBack ? 0.03 : 0.0))
                * Math.max(0.3, 1.0 + h.frailty);
        if (rng.chance(Math.min(0.6, injury))) {
            { long nw = System.currentTimeMillis(); h.noteInjury(nw, nw + (20 + rng.nextInt(40)) * 60_000L); }
            h.health = Math.max(1, h.health - 12);
            o.message = "レース後に脚部不安が発覚した…";
        }
        // 産駒の実績を種牡馬へ(sire/damのIDを呼び出し側が引いて加算する)
        return o;
    }

    /** 規定年齢(競走は9歳まで)で自動引退。 */
    public static boolean autoRetire(Horse h, long nowMs, long yearMs) {
        return checkLife(h, nowMs, yearMs) == LifeEvent.RETIRED_BY_AGE;
    }

    /** 続けて走ったとみなす間隔 */
    public static long BACK_TO_BACK_MS = 20 * 60_000L;

    /**
     * 年齢による力の出方(レースでの能力にかける倍率)。成長型ごとのカーブ(GrowthModel.raceMul)。
     * 早熟は2〜3歳で全開でその後は急に落ち、晩成は3歳では力が足りず5〜6歳が最も強い。
     */
    public static double ageCurve(Growth g, double ageYears) { return GrowthModel.raceMul(g, Math.max(2.0, ageYears)); }

    /** 疲れが残ったままの出走による力の低下(疲労30までは影響なし)。 */
    public static double fatigueMul(int fatigue) { return 1.0 - 0.0016 * Math.max(0, fatigue - 30); }

    /** 輸送ストレスによる調子の変化(0, -1, -2)。気性が激しい馬・遠い競馬場ほど大きい。 */
    public static int transportCondition(Temper t, RaceDef.VenueType vt, Rng rng) {
        double far = vt == RaceDef.VenueType.OVERSEAS ? 2.0 : vt == RaceDef.VenueType.CENTRAL ? 1.0 : 0.7;
        double stress = far * t.transportMul;
        int d = 0;
        if (rng.chance(Math.min(0.9, 0.25 * stress))) d--;
        if (stress >= 1.5 && rng.chance(0.25 * (stress - 1.0))) d--;
        return d;
    }

    public static void retire(Horse h) {
        h.retired = true;
        if (h.hallOfFameMs == 0 && Rankings.eligibleForHall(h)) h.hallOfFameMs = System.currentTimeMillis();
        h.registeredRaceId = "";
        h.fatigue = 0;
        h.studAvailable = false;
    }

    /** 幼駒を、いますぐ競走馬(2歳)にできるか。できないなら理由を返す。 */
    public static String debutBlock(Horse h, long now, long yearMs) {
        if (h.deceased) return "この馬は亡くなっています";
        if (h.retired) return "引退した馬です";
        if (h.ageYears(now, yearMs) >= 2.0) return "すでに競走馬です";
        if (h.isPregnant(now)) return "妊娠中です";
        if (!h.saleRef.isEmpty()) return "売りに出し中(または一口の募集中)です。取り下げてから行ってください";
        return null;
    }

    /** 幼駒を強制的に競走馬(2歳)にする。成長は2歳の状態から続く。 */
    public static String debut(Horse h, long now, long yearMs) {
        String why = debutBlock(h, now, yearMs);
        if (why != null) return why;
        h.birthMs = Ops.rewind(now, Math.round(2.0 * yearMs));
        Training.mature(h, now);
        return null;
    }

    /** 牡馬の種牡馬登録。 */
    public static String registerStud(Horse h, long fee, boolean available) {
        if (h.sex != Sex.COLT) return "牡馬のみ種牡馬として登録できます";
        if (!h.retired) return "引退してから登録してください";
        h.studAvailable = available;
        h.studFee = Math.max(0, fee);
        return null;
    }

    /** 見た目のサイズ(幼駒は小さい)。0.55〜1.0 */
    public static double bodyScale(double ageYears) {
        return Math.min(1.0, 0.55 + 0.225 * ageYears);
    }

    /** 産駒の成績を親に加算(母・父)。 */
    public static void creditOffspring(Horse parent, int rank, boolean g1) {
        if (rank == 1) { parent.offspringWins++; if (g1) parent.offspringG1++; }
        if (parent.retired && parent.hallOfFameMs == 0 && Rankings.eligibleForHall(parent)) parent.hallOfFameMs = System.currentTimeMillis();
    }

    public static void evaluateTitles(Horse h, RaceDef r, int rank, Iterable<Titles.TitleDef> titles, Iterable<Titles.CrownDef> crowns,
                                      java.util.function.Function<String, RaceDef> lookup, List<Titles.Award> sink) {
        for (Titles.Award a : Titles.evaluate(h, r, rank, titles, crowns, lookup)) {
            h.titles.add(a.titleId);
            h.skillPoints += a.rewardSp;
            sink.add(a);
        }
    }
}
