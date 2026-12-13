package com.keiba.core;

import com.keiba.core.Enums.*;

/** 出走資格のチェック。古馬ルール・一生に一度・勝利数・称号などをまとめて判定する。 */
public final class Eligibility {
    private Eligibility() {}

    /** 出走できるなら null、できないなら理由。 */
    public static String check(Horse h, RaceDef r, long nowMs, long yearMs) {
        if (h.deceased) return "この馬は亡くなっています";
        if (!h.saleRef.isEmpty()) return h.saleRef.startsWith("club:") ? "一口馬主の募集中の馬はレースに出せません" : "売買(売買サイト・セリ)に出している馬はレースに出せません。先に出品を取り下げてください";
        if (h.retired) return "引退した馬は出走できません";
        if (h.isInjured(nowMs)) return "怪我の療養中です";
        if (h.pregnantUntilMs > 0) return "妊娠中です";
        long lock = TradeSettings.l("train.restRaceLockMin") * 60_000L;   // 放牧したばかりの馬は、少しのあいだ出走登録できない
        if (lock > 0 && h.lastRestMs > 0 && nowMs - h.lastRestMs < lock)
            return "放牧したばかりです(あと" + Math.max(1, (lock - (nowMs - h.lastRestMs) + 59_999L) / 60_000L) + "分は出走登録できません)";
        double age = h.ageYears(nowMs, yearMs);
        int ra = h.raceAge(nowMs, yearMs);
        if (age < 2.0) return "デビューは2歳からです";
        if (ra > Lifecycle.MAX_RACE_AGE) return "競走馬は" + Lifecycle.MAX_RACE_AGE + "歳までです";
        if (r.debutOnly && h.runs > 0) return "新馬戦はデビュー前(未出走)の馬だけが出走できます";
        if (h.fatigue >= 90) return "疲労が溜まっています";
        switch (r.ageRule) {
            case TWO_ONLY: if (ra != 2 || h.senior) return "2歳限定戦です"; break;
            case THREE_ONLY:
                if (ra != 3) return "3歳限定戦です(現在" + ra + "歳)";
                if (h.senior) return "古馬になった馬は3歳限定戦に出走できません";
                break;
            case THREE_UP: if (ra < 3) return "3歳以上のレースです"; break;
            case FOUR_UP:
                if (ra < 3) return "古馬(3歳以上)のレースです";
                break;
        }
        if (r.sexRule == RaceDef.SexRule.FILLY_ONLY && h.sex != Sex.FILLY) return "牝馬限定戦です";
        if (r.sexRule == RaceDef.SexRule.COLT_ONLY && h.sex == Sex.FILLY) return "牡馬・セン馬限定戦です(牝馬は出られません)";
        if (h.wins < r.minWins) return "出走には" + r.minWins + "勝以上が必要です";
        if (r.maxWins >= 0 && h.wins > r.maxWins) return r.maxWins + "勝以下の馬のみ出走できます";
        if (h.earnings < r.minEarnings) return "累計賞金" + Money.fmt(r.minEarnings) + "以上が必要です";
        if (r.maxEarnings > 0 && h.earnings > r.maxEarnings) return "累計賞金" + Money.fmt(r.maxEarnings) + "以下の馬のみ出走できます";
        for (String t : r.requiredTitles) if (!h.titles.contains(t)) return "称号「" + t + "」が必要です";
        if (!r.requiredWins.isEmpty()) {
            boolean ok = false;
            for (String w : r.requiredWins) if (h.wonRaces.contains(w)) ok = true;
            if (!ok) return r.requiredWinsNote.isEmpty() ? "指定レースの勝ち馬のみ出走できます" : r.requiredWinsNote;
        }
        if (r.onceInLifetime && h.raceHistory.contains(r.id)) return "このレースは馬生で一度しか出走できません";
        return null;
    }

    /** 出走が確定した時の副作用(古馬化・履歴)。 */
    public static void onEntered(Horse h, RaceDef r) {
        if (r.setsSenior || r.ageRule == AgeRule.FOUR_UP) h.senior = true;
        if (!h.raceHistory.contains(r.id) || !r.onceInLifetime) h.raceHistory.add(r.id);
    }
}
