package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** レース定義(管理画面で作る)。出走条件・賞金・栄光などを持つ。 */
public final class RaceDef {
    public enum VenueType { CENTRAL, LOCAL, OVERSEAS, UNDERGROUND, CUSTOM }
    public enum SexRule { ALL, FILLY_ONLY, COLT_ONLY }

    public String id;
    public String name;
    public Grade grade = Grade.COND;
    public VenueType venueType = VenueType.LOCAL;
    /** 開催する競馬場ID。空ならローテーションが割り当てた競馬場 */
    public String venueId = "";
    public Surface surface = Surface.TURF;
    public int distance = 1600;
    public AgeRule ageRule = AgeRule.THREE_UP;
    public SexRule sexRule = SexRule.ALL;
    /** 出走に必要な勝利数の範囲(-1=制限なし) */
    public int minWins = 0, maxWins = -1;
    /** 出走に必要な累計賞金(G)。0なら制限なし */
    public long minEarnings = 0;
    /** 出走に必要な称号ID(すべて必要) */
    public List<String> requiredTitles = new ArrayList<>();
    /** 出走に必要な勝利レースID(いずれか) */
    public List<String> requiredWins = new ArrayList<>();
    /** 馬生で1度しか出走できない */
    public boolean onceInLifetime = false;
    /** 出走するとこの馬は古馬扱いになる */
    public boolean setsSenior = false;
    public long prize = 3_000_000;
    /** 賞金の配分(1着〜5着の割合) */
    public double[] prizeShare = {0.60, 0.20, 0.10, 0.06, 0.04};
    public long entryFee = 0;
    public int minField = 8, maxField = 16;
    /** 勝利時に得る称号ID(栄光) */
    public String gloryTitle = "";
    /** 勝利時のスキルポイントボーナス */
    public int winSkillPoints = 40;
    /** 重賞は外国人騎手・ベテラン騎手が乗るなどの演出用タグ */
    public String description = "";
    /** 天候の傾向(晴れ寄り=0.0〜雨寄り=1.0)。-1なら既定 */
    public double rainBias = -1;
    /** COM馬の強さ(能力平均の目安)。0なら自動(グレードから) */
    public int comLevel = 0;
    /** 「結果だけ自動処理」レース。会場・演出なしで、別スケジュールで動き、時間が来たら計算して結果だけ知らせる */
    public boolean auto = false;
    /** 自動処理レースの開催間隔(分)。受付開始からこの時間後に締め切って結果を出す */
    public double autoIntervalMin = 30;
    /** デビュー前(未出走)の馬だけが出走できる(新馬戦) */
    public boolean debutOnly = false;
    /** requiredWins を満たさないとき表示する説明(空なら既定の文) */
    public String requiredWinsNote = "";
    /** 出走に必要な累計賞金の上限(G)。0なら制限なし(カスタムレース用) */
    public long maxEarnings = 0;
    /** CPUオーナーの馬・CPU馬も出られるか(カスタムレースで選べる)。既定は出られる */
    public boolean cpuOk = true;
    /** キャリーオーバー付きの大型レース(ジャックポット)。featured の券種に的中者(実際に買った人)が出なければ、積み立てが次回に持ち越される */
    public boolean jackpot = false;
    /** ジャックポットの毎回の元手(G)。持ち越しに毎回これが足される */
    public long jackpotSeed = 0;
    /** ジャックポットの対象の券種 */
    public BetType jackpotType = BetType.TRIFECTA;
    /** カスタムレースの予約ID。空なら公式のレース。空でないものは G1 などの実績・称号・ライバル枠には数えない */
    public String customId = "";

    /** 実績(G1勝ち数・称号・ニュースの重賞扱い・ライバルの場面)に使うグレード。カスタムレースは、どのクラスでもオープン扱い。 */
    public Grade officialGrade() { return customId == null || customId.isEmpty() ? grade : (grade.rank < Grade.OPEN.rank ? Grade.OPEN : grade); }

    public int comLevelEffective() {
        if (comLevel > 0) return comLevel;
        switch (grade) {
            case G1: return 900; case G2: return 800; case G3: return 720; case OPEN: return 620;
            case LOCAL: return 540; case MINOR_LOCAL: return 430;
            case COND: return 480; default: return 330;
        }
    }

    public Map<String, Object> toMap() {
        List<Object> ps = new ArrayList<>();
        for (double d : prizeShare) ps.add(d);
        return Json.map("id", id, "name", name, "grade", grade.name(), "venueType", venueType.name(), "venueId", venueId,
                "surface", surface.name(), "distance", distance, "ageRule", ageRule.name(), "sexRule", sexRule.name(),
                "minWins", minWins, "maxWins", maxWins, "minEarnings", minEarnings,
                "requiredTitles", new ArrayList<Object>(requiredTitles), "requiredWins", new ArrayList<Object>(requiredWins),
                "onceInLifetime", onceInLifetime, "setsSenior", setsSenior, "prize", prize, "prizeShare", ps, "entryFee", entryFee,
                "minField", minField, "maxField", maxField, "gloryTitle", gloryTitle, "winSkillPoints", winSkillPoints,
                "description", description, "rainBias", rainBias, "comLevel", comLevel,
                "auto", auto, "autoIntervalMin", autoIntervalMin, "debutOnly", debutOnly, "requiredWinsNote", requiredWinsNote,
                "maxEarnings", maxEarnings, "cpuOk", cpuOk, "customId", customId,
                "jackpot", jackpot, "jackpotSeed", jackpotSeed, "jackpotType", jackpotType.name());
    }

    public static RaceDef fromMap(Map<String, Object> m) {
        RaceDef r = new RaceDef();
        r.id = Json.str(m, "id", null);
        r.name = Json.str(m, "name", r.id);
        r.grade = Json.en(m, "grade", Grade.class, Grade.COND);
        r.venueType = Json.en(m, "venueType", VenueType.class, VenueType.LOCAL);
        r.venueId = Json.str(m, "venueId", "");
        r.surface = Json.en(m, "surface", Surface.class, Surface.TURF);
        r.distance = Json.i(m, "distance", 1600);
        r.ageRule = Json.en(m, "ageRule", AgeRule.class, AgeRule.THREE_UP);
        r.sexRule = Json.en(m, "sexRule", SexRule.class, SexRule.ALL);
        r.minWins = Json.i(m, "minWins", 0); r.maxWins = Json.i(m, "maxWins", -1);
        r.minEarnings = Json.l(m, "minEarnings", 0);
        for (Object o : Json.list(m, "requiredTitles")) r.requiredTitles.add(o.toString());
        for (Object o : Json.list(m, "requiredWins")) r.requiredWins.add(o.toString());
        r.onceInLifetime = Json.b(m, "onceInLifetime", false);
        r.setsSenior = Json.b(m, "setsSenior", r.ageRule == AgeRule.FOUR_UP);
        r.prize = Json.l(m, "prize", 3_000_000);
        List<Object> ps = Json.list(m, "prizeShare");
        if (ps.size() >= 5) for (int i = 0; i < 5; i++) r.prizeShare[i] = ((Number) ps.get(i)).doubleValue();
        r.entryFee = Json.l(m, "entryFee", 0);
        r.minField = Json.i(m, "minField", 8); r.maxField = Json.i(m, "maxField", 16);
        r.gloryTitle = Json.str(m, "gloryTitle", "");
        r.winSkillPoints = Json.i(m, "winSkillPoints", 40);
        r.description = Json.str(m, "description", "");
        r.rainBias = Json.d(m, "rainBias", -1);
        r.comLevel = Json.i(m, "comLevel", 0);
        r.auto = Json.b(m, "auto", false); r.autoIntervalMin = Json.d(m, "autoIntervalMin", 30); r.debutOnly = Json.b(m, "debutOnly", false);
        r.requiredWinsNote = Json.str(m, "requiredWinsNote", "");
        r.maxEarnings = Json.l(m, "maxEarnings", 0); r.cpuOk = Json.b(m, "cpuOk", true); r.customId = Json.str(m, "customId", "");
        r.jackpot = Json.b(m, "jackpot", false); r.jackpotSeed = Json.l(m, "jackpotSeed", 0); r.jackpotType = Json.en(m, "jackpotType", BetType.class, BetType.TRIFECTA);
        return r;
    }

    /** 設定のおかしい点を返す(なければ null)。 */
    public String validate() {
        if (id == null || id.isEmpty()) return "idが空です";
        if (distance < 800 || distance > 4500) return "距離は800〜4500mにしてください";
        if (minField < 2 || maxField < minField || maxField > 18) return "出走頭数は2〜18頭の範囲にしてください";
        if (auto && (autoIntervalMin < 1 || autoIntervalMin > 24 * 60)) return "自動処理レースの開催間隔は1〜1440分にしてください";
        if (jackpotSeed < 0) return "ジャックポットの元手は0以上にしてください";
        double sum = 0; for (double d : prizeShare) sum += d;
        if (sum <= 0.0 || sum > 1.001) return "賞金配分の合計は100%以下にしてください";
        return null;
    }
}
