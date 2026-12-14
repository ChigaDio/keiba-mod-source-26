package com.keiba.core;

import com.keiba.core.Enums.Grade;

import java.util.*;

/**
 * ジョブ(職業)。プレイヤーは馬主のまま、ひとつのジョブに就ける(獣医・調教師・騎手・馬鉄屋・馬探屋)。
 * ランクは 1〜5。他人の依頼をこなすと経験値が入り、ランクが上がる(1日の上限あり)。
 * 調教師・騎手は能力値を持ち、特訓(お金と待ち時間)や能力アイテムで上げられる。上限はランクで決まる。
 * 調教師と馬主・騎手(主戦)と馬主の関係は「契約」で、相手の承認がないと成立しない(条件の変更も承認制)。
 * 数値はすべて管理画面の設定(TradeSettings の「ジョブ」)から変えられる。
 * ここは計算と保存だけで、ゲームの世界(体力・ダウン・アイテムの受け渡し)は mc 側が行う。
 */
public final class Jobs {
    public enum Job {
        VET("獣医", "倒れた人を助ける。馬の調子も見る", new String[]{}),
        TRAINER("調教師", "任された馬を鍛え、出走登録もできる", new String[]{"efficiency", "eye", "peak", "growth", "care"}),
        JOCKEY("騎手", "主戦として馬に乗る。名前がニュースに載る", new String[]{"pace", "calm", "position", "gate", "kick"}),
        FARRIER("馬鉄屋", "蹄鉄・馬具を作って直す", new String[]{}),
        SCOUT("馬探屋", "野生の馬を見つけて捕まえる", new String[]{});
        public final String label, desc;
        public final String[] stats;
        Job(String l, String d, String[] s) { label = l; desc = d; stats = s; }
        public static Job of(String s) { for (Job j : values()) if (j.name().equalsIgnoreCase(s)) return j; return null; }
    }

    public static final int MAX_RANK = 5;
    public static final String[] RANK_NAME = {"", "見習い", "一人前", "ベテラン", "名人", "伝説"};

    /** 能力値の名前(画面用)。 */
    public static final Map<String, String> STAT_LABEL = new LinkedHashMap<>();
    static {
        String[][] t = {{"efficiency", "調教効率"}, {"eye", "見立て"}, {"peak", "仕上げ"}, {"growth", "成長の見極め"}, {"care", "怪我の予防"},
                {"pace", "仕掛け"}, {"calm", "折り合い"}, {"position", "位置取り"}, {"gate", "ゲート"}, {"kick", "終いの伸び"}};
        for (String[] x : t) STAT_LABEL.put(x[0], x[1]);
    }

    // ------------------------------------------------------------------ 専用スキル

    public static final class SkillDef {
        public final String id, name, desc, req, eff; public final Job job; public final int minRank, cost;
        /** 効果(タグ → 値)。同じタグのスキルは足し合わされる。 */
        public final Map<String, Double> tags = new LinkedHashMap<>();
        SkillDef(String id, Job job, String name, String desc, int minRank, int cost, String req, String eff) {
            this.id = id; this.job = job; this.name = name; this.desc = desc; this.minRank = minRank; this.cost = cost; this.req = req; this.eff = eff;
            if (eff != null && !eff.isEmpty()) for (String kv : eff.split(";")) { String[] a = kv.split("="); tags.put(a[0], Double.parseDouble(a[1])); }
        }
    }

    private static final List<SkillDef> SKILLS = new ArrayList<>();
    private static void sk(String id, Job job, String name, String desc, int minRank, int cost, String req, String eff) { SKILLS.add(new SkillDef(id, job, name, desc, minRank, cost, req, eff)); }
    static {
        // ジョブごとに20のスキル。効果は eff のタグ(騎手 jf0〜4=仕掛け・折り合い・位置取り・ゲート・終いの伸び / jfall / fee / xp / train / tdaily ほか)で、
        // 前提(req)のスキルを覚えてからでないと覚えられない。ポイントは全部は使い切れないので、育て方を選ぶ。
        sk("j_calm", Job.JOCKEY, "なだめ上手", "かかりやすい馬を落ち着かせる(折り合い +15)", 1, 1, "", "jf1=0.15");
        sk("j_gate", Job.JOCKEY, "好スタート", "ゲートの出が良くなる(ゲート +15)", 2, 1, "", "jf3=0.15");
        sk("j_inside", Job.JOCKEY, "内ラチ沿いの達人", "内を回って位置を上げる(位置取り +15)", 3, 2, "", "jf2=0.15");
        sk("j_spurt", Job.JOCKEY, "勝負どころの読み", "仕掛けのタイミングが良くなる(仕掛け +15)", 4, 2, "", "jf0=0.15");
        sk("j_final", Job.JOCKEY, "ゴール前の執念", "最後の直線で、もうひと伸び(終いの伸び +15)", 5, 3, "", "jf4=0.15");
        sk("j_m_calm", Job.JOCKEY, "人馬一体", "折り合いがさらに良くなる(折り合い +8)", 4, 2, "j_calm", "jf1=0.08");
        sk("j_m_gate", Job.JOCKEY, "ゲートの魔術師", "ゲートの出がさらに良くなる(ゲート +8)", 4, 2, "j_gate", "jf3=0.08");
        sk("j_m_pos", Job.JOCKEY, "ポジショニングの鬼", "位置取りがさらに良くなる(位置取り +8)", 5, 2, "j_inside", "jf2=0.08");
        sk("j_m_pace", Job.JOCKEY, "仕掛けの天才", "仕掛けがさらに冴える(仕掛け +8)", 5, 2, "j_spurt", "jf0=0.08");
        sk("j_m_kick", Job.JOCKEY, "魔法の末脚", "終いの伸びがさらに鋭くなる(終いの伸び +8)", 5, 3, "j_final", "jf4=0.08");
        sk("j_nerves", Job.JOCKEY, "勝負強さ", "どの腕もすこし底上げされる(全部 +4)", 3, 2, "", "jfall=0.04");
        sk("j_ace", Job.JOCKEY, "エースの風格", "どの腕もさらに底上げされる(全部 +6)", 5, 3, "j_nerves", "jfall=0.06");
        sk("j_fee1", Job.JOCKEY, "名騎手の看板", "騎乗料が10%増える", 2, 1, "", "fee=0.10");
        sk("j_fee2", Job.JOCKEY, "売れっ子", "騎乗料がさらに15%増える", 4, 2, "j_fee1", "fee=0.15");
        sk("j_fee3", Job.JOCKEY, "レジェンド騎手", "騎乗料がさらに25%増える", 5, 3, "j_fee2", "fee=0.25");
        sk("j_study", Job.JOCKEY, "レース研究", "経験値が10%増える", 2, 1, "", "xp=0.10");
        sk("j_veteran", Job.JOCKEY, "大舞台の経験", "経験値がさらに15%増える", 4, 2, "j_study", "xp=0.15");
        sk("j_gym", Job.JOCKEY, "調教場の常連", "ジョブ訓練場の成果(訓練ポイント)が15%増える", 1, 1, "", "train=0.15");
        sk("j_gym2", Job.JOCKEY, "調教場の主", "訓練ポイントがさらに25%増える", 3, 2, "j_gym", "train=0.25");
        sk("j_daily", Job.JOCKEY, "朝練の習慣", "訓練場で、1日の回数が2回増える", 3, 2, "", "tdaily=2");
        sk("t_basic", Job.TRAINER, "基礎づくり", "調教の腕前が少し上がる(腕前 +0.4)", 1, 1, "", "tskill=0.4");
        sk("t_eye", Job.TRAINER, "馬を見る目", "会心の訓練が出やすくなる(+4%)", 2, 1, "", "crit=0.04");
        sk("t_care", Job.TRAINER, "ケアの名人", "疲労がたまりにくく(-8%)、怪我をしにくくなる(-10%)", 3, 2, "", "fat=-0.08;inj=-0.10");
        sk("t_peak", Job.TRAINER, "仕上げの魔術", "訓練で馬が覚えるスキルポイントが10%増える", 4, 2, "", "sp=0.10");
        sk("t_late", Job.TRAINER, "晩成の導き手", "晩成型・遅め型の馬の伸びが15%上がる", 5, 3, "", "late=0.15");
        sk("t_gain1", Job.TRAINER, "調教の基礎理論", "調教の効きが4%上がる", 1, 1, "", "gain=0.04");
        sk("t_gain2", Job.TRAINER, "科学的トレーニング", "調教の効きがさらに6%上がる", 3, 2, "t_gain1", "gain=0.06");
        sk("t_gain3", Job.TRAINER, "名伯楽の勘", "調教の効きがさらに8%上がる", 5, 3, "t_gain2", "gain=0.08");
        sk("t_rest", Job.TRAINER, "放牧の名人", "放牧(休養)での疲労の回復が+6", 2, 1, "", "rest=6");
        sk("t_fat2", Job.TRAINER, "疲れ知らずの厩舎", "疲労がさらにたまりにくくなる(-8%)", 4, 2, "t_care", "fat=-0.08");
        sk("t_inj2", Job.TRAINER, "予防医学", "怪我がさらに起きにくくなる(-15%)", 4, 2, "t_care", "inj=-0.15");
        sk("t_crit2", Job.TRAINER, "会心の目利き", "会心の訓練がさらに出やすくなる(+5%)", 4, 2, "t_eye", "crit=0.05");
        sk("t_early", Job.TRAINER, "早熟馬の育て方", "早熟型・早め型の馬の伸びが10%上がる", 2, 1, "", "early=0.10");
        sk("t_sp2", Job.TRAINER, "スキル指導", "スキルポイントがさらに12%増える", 4, 2, "t_peak", "sp=0.12");
        sk("t_xp1", Job.TRAINER, "教え上手", "経験値が10%増える", 2, 1, "", "xp=0.10");
        sk("t_xp2", Job.TRAINER, "名調教師の評判", "経験値がさらに15%増える", 4, 2, "t_xp1", "xp=0.15");
        sk("t_gym", Job.TRAINER, "調教場の常連", "ジョブ訓練場の成果(訓練ポイント)が15%増える", 1, 1, "", "train=0.15");
        sk("t_gym2", Job.TRAINER, "調教場の主", "訓練ポイントがさらに25%増える", 3, 2, "t_gym", "train=0.25");
        sk("t_daily", Job.TRAINER, "朝練の習慣", "訓練場で、1日の回数が2回増える", 3, 2, "", "tdaily=2");
        sk("t_master", Job.TRAINER, "名調教師の風格", "調教の効きが4%上がり、疲労も5%減る", 5, 3, "t_gain2", "gain=0.04;fat=-0.05");
        sk("v_fast", Job.VET, "迅速な処置", "蘇生にかかる時間が25%短くなる", 2, 1, "", "");
        sk("v_hp", Job.VET, "丁寧な手当て", "蘇生したときの体力が10ポイント多く戻る", 3, 2, "", "");
        sk("v_fee1", Job.VET, "往診料の相場", "医療費が8%増える", 2, 1, "", "fee=0.08");
        sk("v_horse", Job.VET, "名医の評判", "医療費がさらに15%増える", 4, 2, "v_fee1", "fee=0.15");
        sk("v_sec1", Job.VET, "手際の良さ", "蘇生にかかる時間が8%短くなる", 1, 1, "", "sec=-0.08");
        sk("v_sec2", Job.VET, "熟練の手つき", "蘇生にかかる時間がさらに10%短くなる", 3, 2, "v_sec1", "sec=-0.10");
        sk("v_sec3", Job.VET, "神の手", "蘇生にかかる時間がさらに12%短くなる", 5, 3, "v_sec2", "sec=-0.12");
        sk("v_hp1", Job.VET, "滋養の薬", "蘇生後の体力が6ポイント多く戻る", 2, 1, "", "hp=0.06");
        sk("v_hp2", Job.VET, "秘伝の薬", "蘇生後の体力がさらに8ポイント多く戻る", 4, 2, "v_hp1", "hp=0.08");
        sk("v_regen1", Job.VET, "回復促進", "蘇生した人に、しばらく自然回復がつく(6秒)", 2, 1, "", "regen=6");
        sk("v_regen2", Job.VET, "再生の祈り", "自然回復がさらに長く続く(+10秒)", 4, 2, "v_regen1", "regen=10");
        sk("v_abs1", Job.VET, "保護処置", "蘇生した人に、しばらく衝撃をやわらげる保護がつく(20秒)", 3, 1, "", "absorb=20");
        sk("v_abs2", Job.VET, "強化処置", "保護がさらに長く続く(+40秒)", 5, 2, "v_abs1", "absorb=40");
        sk("v_res", Job.VET, "守りの手当て", "蘇生した人が、しばらく傷を受けにくくなる(20秒)", 4, 2, "", "res=20");
        sk("v_stab1", Job.VET, "応急の止血", "診察を始めると、倒れた人の残り時間が10秒延びる", 1, 1, "", "stab=10");
        sk("v_stab2", Job.VET, "完全止血", "止血でさらに20秒延びる", 4, 2, "v_stab1", "stab=20");
        sk("v_range", Job.VET, "広い守備範囲", "患者から離れていても診察できる(+1.5ブロック)", 2, 1, "", "range=1.5");
        sk("v_xp1", Job.VET, "経験豊富", "経験値が10%増える", 2, 1, "", "xp=0.10");
        sk("v_xp2", Job.VET, "名医の誉れ", "経験値がさらに15%増える", 5, 2, "v_xp1", "xp=0.15");
        sk("v_charity", Job.VET, "ボランティア診療", "医療費はいただかない代わりに、経験値が1.5倍になる", 3, 1, "", "charity=1");
        sk("f_save", Job.FARRIER, "材料の節約", "作る・直すときの材料と修理代が減る", 2, 1, "", "");
        sk("f_tough", Job.FARRIER, "丈夫な仕立て", "作った装備の耐久が20%高くなる", 4, 2, "", "");
        sk("f_dur1", Job.FARRIER, "硬い鉄を選ぶ", "装備の耐久が10%増える", 1, 1, "", "dur=0.10");
        sk("f_dur2", Job.FARRIER, "焼き入れの技", "装備の耐久がさらに15%増える", 3, 2, "f_dur1", "dur=0.15");
        sk("f_dur3", Job.FARRIER, "名刀の鍛え", "装備の耐久がさらに20%増える", 5, 3, "f_dur2", "dur=0.20");
        sk("f_eff1", Job.FARRIER, "ていねいな仕上げ", "装備の効果が8%上がる", 2, 1, "", "eff=0.08");
        sk("f_eff2", Job.FARRIER, "調整の名人", "装備の効果がさらに10%上がる", 4, 2, "f_eff1", "eff=0.10");
        sk("f_eff3", Job.FARRIER, "神業の削り", "装備の効果がさらに15%上がる", 5, 3, "f_eff2", "eff=0.15");
        sk("f_wear1", Job.FARRIER, "しなやかな打ち方", "装備がすり減りにくい(-10%)", 2, 1, "", "wear=-0.10");
        sk("f_wear2", Job.FARRIER, "傷みにくい鋼", "装備がさらにすり減りにくい(-15%)", 4, 2, "f_wear1", "wear=-0.15");
        sk("f_cost1", Job.FARRIER, "仕入れ上手", "装備を作る加工代が8%安くなる", 1, 1, "", "cost=-0.08");
        sk("f_cost2", Job.FARRIER, "問屋の常連", "加工代がさらに12%安くなる", 3, 2, "f_cost1", "cost=-0.12");
        sk("f_rep1", Job.FARRIER, "修理の手際", "修理代が10%安くなる", 2, 1, "", "rep=-0.10");
        sk("f_rep2", Job.FARRIER, "直しの達人", "修理代がさらに15%安くなる", 4, 2, "f_rep1", "rep=-0.15");
        sk("f_dbl1", Job.FARRIER, "手が早い", "作るとき、8%の確率でもう1つできる", 3, 2, "", "dbl=0.08");
        sk("f_dbl2", Job.FARRIER, "名工の連作", "もう1つできる確率がさらに15%増える", 5, 3, "f_dbl1", "dbl=0.15");
        sk("f_xp1", Job.FARRIER, "職人の勘", "経験値が10%増える", 2, 1, "", "xp=0.10");
        sk("f_xp2", Job.FARRIER, "名工の誉れ", "経験値がさらに15%増える", 4, 2, "f_xp1", "xp=0.15");
        sk("f_held", Job.FARRIER, "広い工房", "持てる装備が10個増える", 2, 1, "", "held=10");
        sk("f_art", Job.FARRIER, "細工の技", "お守り・飾りの装備(幸運のお守り・魔除けの鈴)が作れる", 3, 2, "", "art=1");
        sk("s_eye", Job.SCOUT, "遠目が利く", "望遠鏡で、さらに16ブロック遠くまで見える", 2, 1, "", "scope=16");
        sk("s_lasso", Job.SCOUT, "投げ縄の名手", "捕まえる成功率が12ポイント上がる", 3, 2, "", "cap=0.12");
        sk("s_scope1", Job.SCOUT, "遠眼鏡の扱い", "望遠鏡で、さらに8ブロック遠くまで見える", 1, 1, "", "scope=8");
        sk("s_scope2", Job.SCOUT, "鷹の目", "望遠鏡で、さらに12ブロック遠くまで見える", 3, 2, "s_eye", "scope=12");
        sk("s_scope3", Job.SCOUT, "千里眼", "望遠鏡で、さらに16ブロック遠くまで見える", 5, 3, "s_scope2", "scope=16");
        sk("s_lens1", Job.SCOUT, "観察眼", "望遠鏡で分かる見立てが、1段階くわしくなる", 2, 2, "", "lens=1");
        sk("s_lens2", Job.SCOUT, "見抜く目", "望遠鏡で分かる見立てが、さらに1段階くわしくなる", 4, 3, "s_lens1", "lens=1");
        sk("s_cap1", Job.SCOUT, "縄の手入れ", "捕まえる成功率が4ポイント上がる", 1, 1, "", "cap=0.04");
        sk("s_cap2", Job.SCOUT, "しなやかな輪", "成功率がさらに6ポイント上がる", 3, 2, "s_lasso", "cap=0.06");
        sk("s_cap3", Job.SCOUT, "馬をなだめる声", "成功率がさらに8ポイント上がる", 5, 3, "s_cap2", "cap=0.08");
        sk("s_try1", Job.SCOUT, "粘り強さ", "同じ馬に挑戦できる回数が1回増える", 3, 2, "", "tries=1");
        sk("s_try2", Job.SCOUT, "最後のひと投げ", "挑戦できる回数がさらに1回増える", 5, 3, "s_try1", "tries=1");
        sk("s_cost1", Job.SCOUT, "道具の節約", "捕まえる道具代が15%安くなる", 2, 1, "", "cost=-0.15");
        sk("s_cost2", Job.SCOUT, "自作の縄", "道具代がさらに25%安くなる", 4, 2, "s_cost1", "cost=-0.25");
        sk("s_xp1", Job.SCOUT, "野の経験", "経験値が10%増える", 2, 1, "", "xp=0.10");
        sk("s_xp2", Job.SCOUT, "名探し屋の誉れ", "経験値がさらに15%増える", 4, 2, "s_xp1", "xp=0.15");
        sk("s_herd1", Job.SCOUT, "広い放牧地", "持てる馬の数が3頭増える", 2, 1, "", "herd=3");
        sk("s_herd2", Job.SCOUT, "大牧場の主", "持てる馬の数がさらに5頭増える", 4, 2, "s_herd1", "herd=5");
        sk("s_sneak", Job.SCOUT, "忍び足", "捕まえるとき、2ブロック離れていても投げられる", 2, 1, "", "range=2");
        sk("s_rank", Job.SCOUT, "品定め", "望遠鏡で、馬のランク(並・良・優・秀・極)が分かる", 3, 2, "", "sense=1");
    }

    public static List<SkillDef> skillsOf(Job j) { List<SkillDef> l = new ArrayList<>(); for (SkillDef s : SKILLS) if (s.job == j) l.add(s); return l; }
    public static SkillDef skill(String id) { for (SkillDef s : SKILLS) if (s.id.equals(id)) return s; return null; }

    /** 覚えているスキルの、このタグの合計(なければ0)。 */
    public static double skillSum(Profile p, String tag) {
        if (p == null || p.skills.isEmpty()) return 0;
        double sum = 0;
        for (String id : p.skills) { SkillDef d = skill(id); if (d != null) { Double v = d.tags.get(tag); if (v != null) sum += v; } }
        return sum;
    }
    /** その人が就いているジョブのスキルの、このタグの合計(別のジョブのスキルは数えない)。 */
    public synchronized double sk(String uuid, String tag) {
        Profile p = profile(uuid);
        if (p == null || p.job == null) return 0;
        double sum = 0;
        for (String id : p.skills) { SkillDef d = skill(id); if (d != null && d.job == p.job) { Double v = d.tags.get(tag); if (v != null) sum += v; } }
        return sum;
    }

    // ------------------------------------------------------------------ 能力アイテム(マイクラのアイテムを消費)

    public static final class ItemDef {
        public final String mc, stat; public final Job job; public final int gain, minRank;
        ItemDef(String mc, Job job, String stat, int gain, int minRank) { this.mc = mc; this.job = job; this.stat = stat; this.gain = gain; this.minRank = minRank; }
    }
    private static final List<ItemDef> ITEMS = new ArrayList<>();
    static {
        ITEMS.add(new ItemDef("minecraft:sugar", Job.JOCKEY, "gate", 1, 1));
        ITEMS.add(new ItemDef("minecraft:honey_bottle", Job.JOCKEY, "calm", 1, 1));
        ITEMS.add(new ItemDef("minecraft:feather", Job.JOCKEY, "position", 1, 2));
        ITEMS.add(new ItemDef("minecraft:clock", Job.JOCKEY, "pace", 1, 2));
        ITEMS.add(new ItemDef("minecraft:rabbit_foot", Job.JOCKEY, "kick", 1, 3));
        ITEMS.add(new ItemDef("minecraft:golden_carrot", Job.TRAINER, "efficiency", 1, 1));
        ITEMS.add(new ItemDef("minecraft:book", Job.TRAINER, "eye", 1, 1));
        ITEMS.add(new ItemDef("minecraft:wheat", Job.TRAINER, "growth", 1, 2));
        ITEMS.add(new ItemDef("minecraft:paper", Job.TRAINER, "care", 1, 2));
        ITEMS.add(new ItemDef("minecraft:compass", Job.TRAINER, "peak", 1, 3));
    }
    public static List<ItemDef> itemsOf(Job j) { List<ItemDef> l = new ArrayList<>(); for (ItemDef i : ITEMS) if (i.job == j) l.add(i); return l; }
    public static ItemDef itemFor(String mc) { for (ItemDef i : ITEMS) if (i.mc.equals(mc)) return i; return null; }

    // ------------------------------------------------------------------ 設定から決まる数値(レベルデザイン)

    public static boolean enabled() { return TradeSettings.i("job.enabled") != 0; }

    /** ランク r(2〜5)に上がるのに必要な累計経験値。 */
    public static long xpFor(int rank) {
        if (rank <= 1) return 0;
        return TradeSettings.l("job.xp.rank" + Math.min(MAX_RANK, rank));
    }
    public static int rankOf(long xp) { int r = 1; for (int k = 2; k <= MAX_RANK; k++) if (xp >= xpFor(k)) r = k; return r; }

    /** 能力値の上限(ランクで決まる)。 */
    public static int statCap(int rank) {
        int cap = TradeSettings.i("job.stat.capBase") + TradeSettings.i("job.stat.capStep") * (Math.max(1, Math.min(MAX_RANK, rank)) - 1);
        return Math.min(100, cap);
    }

    /** 特訓1回の料金(能力値が高いほど高くなる)。 */
    public static long specialCost(int statNow) {
        return Math.round(TradeSettings.get("job.sp.cost") * (1.0 + statNow / 20.0));
    }

    /** 蘇生1回の医療費(獣医のランクが高いほど高い)。 */
    public static long vetFee(int rank) { return Math.round(TradeSettings.get("job.vet.fee") * (1.0 + 0.25 * (Math.max(1, rank) - 1))); }
    /** 蘇生したときに戻る体力の割合(0〜1)。 */
    public static double reviveHpFrac(int rank, boolean skilled) { return Math.min(1.0, (TradeSettings.get("job.vet.hpPct") + 8.0 * (rank - 1) + (skilled ? 10 : 0)) / 100.0); }
    /** 蘇生にかかる秒数(長押し)。 */
    /** 診療所・救急強化週間の効きを入れた、蘇生にかかる秒数。 */
    public double reviveSecondsOf(String vet, boolean fast, long now) {
        Profile p = profile(vet);
        double s = reviveSeconds(p == null ? 1 : p.rank, fast) * Math.max(0.2, 1.0 + sk(vet, "sec"));
        if (data.fac != null) s *= JobFacility.vetSecMul(data.fac.level(vet, Job.VET));
        if (data.fair != null) s *= data.fair.rescueSecMul(now);
        return Math.max(1.0, s);
    }
    public static double reviveSeconds(int rank, boolean fast) { return Math.max(1.5, (TradeSettings.get("job.vet.seconds") - 0.6 * (rank - 1)) * (fast ? 0.75 : 1.0)); }

    /** 騎手の総合力(0〜100)。能力5つの平均。 */
    public static double rating(Profile p) {
        if (p == null || p.stats.isEmpty()) return 0;
        double s = 0; int n = 0;
        for (int v : p.stats.values()) { s += v; n++; }
        return n == 0 ? 0 : s / n;
    }

    /** 騎手の腕が走りに足せる最大の割合(0〜0.1)。レースのシミュレーションが使う。 */
    public static double jockeyMax() { return TradeSettings.get("job.jockey.maxPct") / 100.0; }

    /** 騎手の効果: レースの走りへの補正(割合。標準は総合力100で +job.jockey.maxPct %)。馬自身の能力より小さく収める。 */
    public static double jockeyBoost(Profile p) { return rating(p) / 100.0 * TradeSettings.get("job.jockey.maxPct") / 100.0; }
    /** 調教師の効果: 調教の効きの補正(割合)。 */
    public static double trainerBoost(Profile p) { return rating(p) / 100.0 * TradeSettings.get("job.trainer.maxPct") / 100.0; }

    // ------------------------------------------------------------------ 装備(馬鉄屋): 耐久つき。ランクが高いほど減りにくく、効果が高く、直しも安い

    public enum GearKind {
        SHOE_TURF("芝の蹄鉄", "芝で力を出しやすくなる", "shoe", 1), SHOE_DIRT("ダートの蹄鉄", "ダートで力を出しやすくなる", "shoe", 1), SHOE_WET("重馬場の蹄鉄", "重い馬場で踏ん張れる", "shoe", 1),
        BIT("ハミ", "折り合いがつきやすくなる", "bit", 1), SADDLE("鞍", "騎手の動きを助け、終いに伸びる", "saddle", 1),
        // ---- 第10版で増えた15種
        LIGHT_SHOE("軽量蹄鉄", "良い馬場でぐんと速くなる(重い馬場では効かない)", "shoe", 3), HEAVY_SHOE("重厚蹄鉄", "重い馬場で、力とスタミナが出る(良い馬場では効かない)", "shoe", 3),
        SNAFFLE("スナッフルハミ", "折り合いがとてもつきやすく、スタミナも残る", "bit", 2), RACING_SADDLE("競走鞍", "軽くて、終いの伸びとスピードを助ける", "saddle", 3),
        BLINKERS("ブリンカー", "前だけを見て集中する。賢さとスピードが上がる", "face", 2), HOOD("メンコ", "物音を気にしなくなり、折り合いがつく", "face", 1), SHADOW_ROLL("シャドーロール", "影におびえず、のびのび走れる", "face", 2),
        BANDAGE("バンテージ", "脚を守って、スタミナと柔軟さが出る", "leg", 1), PROTECTOR("プロテクター", "脚元をがっちり守り、パワーが出る", "leg", 2), COOLING_BOOTS("冷却ブーツ", "脚を冷やして、疲れにくくする", "leg", 3),
        BLANKET("馬着", "体を冷やさず、スタミナを保つ", "body", 1), GIRTH("腹帯", "鞍がずれず、力を逃がさない", "body", 2), NUMBER_CLOTH("ゼッケン", "気持ちが引き締まり、賢さが上がる", "body", 1),
        CHARM_LUCK("幸運のお守り", "すべての能力が、ほんの少し上がる(細工の技が必要)", "charm", 4), BELL("魔除けの鈴", "賢さと柔軟さが上がる(細工の技が必要)", "charm", 4);
        public final String label, desc, slot; public final int minRank;
        GearKind(String l, String d, String s, int r) { label = l; desc = d; slot = s; minRank = r; }
        /** お守り・飾りは「細工の技」のスキルがないと作れない。 */
        public boolean art() { return slot.equals("charm"); }
    }
    /** 装備の最大耐久(走れる回数)。作った馬鉄屋のランクが高いほど長持ち。 */
    public static int gearMaxDurability(int smithRank, boolean tough) {
        double base = TradeSettings.get("job.gear.durBase") * (1.0 + 0.45 * (smithRank - 1));
        return (int) Math.round(base * (tough ? 1.2 : 1.0));
    }
    /** 1レース走るごとの耐久の減り(ランクが高いほど減りにくい。1未満は確率で減る)。 */
    public static double gearWearPerRace(int smithRank) { return Math.max(0.35, 1.0 - 0.13 * (smithRank - 1)); }
    /** 装備1つの効果(割合)。ランクが高いほど高い。 */
    public static double gearEffect(int smithRank) { return TradeSettings.get("job.gear.effectPct") * (1.0 + 0.35 * (smithRank - 1)) / 100.0; }
    /** 着けた装備の効果の合計の上限(割合)。 */
    public static double gearEffectCap() { return TradeSettings.get("job.gear.capPct") / 100.0; }
    /** 修理の料金(減った耐久の分。直す馬鉄屋のランクが高いほど安い)。 */
    public static long gearRepairCost(int smithRank, int missing) {
        return Math.round(TradeSettings.get("job.gear.repairCost") * missing * (1.0 - 0.08 * (smithRank - 1)));
    }
    /** 装備を作る料金。 */
    public static long gearCraftCost(int smithRank) { return Math.round(TradeSettings.get("job.gear.craftCost") * (1.0 - 0.06 * (smithRank - 1))); }

    // ------------------------------------------------------------------ 馬探屋: 野生の馬の見立て(ランクがそのまま見立ての精度)

    /** 馬探屋のランクに応じた見立ての段階(Appraisal の牧場レベルと同じ 1〜5)。 */
    public static int scoutLevel(int rank) { return Math.max(1, Math.min(5, rank)); }

    // ------------------------------------------------------------------ プロフィール

    public static final class Profile {
        public String uuid = "";
        public Job job;
        public int rank = 1;
        public long xp;
        public int points;
        public final Map<String, Integer> stats = new LinkedHashMap<>();
        public final Set<String> skills = new LinkedHashSet<>();
        /** 騎手: 1レースの騎乗料(G)。調教師: 契約に出す率の希望(%)。 */
        public long rideFee;
        /** 信用点(依頼ボードの完了ごとに増える) */
        public long rep;
        public int shareWish = 12;
        public boolean accepting = true;
        public long joinedMs, lastSpecialMs, dayKey, dayXp, itemDay, itemCount;
        /** ジョブチェンジの回数(その日の分)と、数えた日 */
        public long changeDay, changeCount;
        public long totalWork;
        /** ジョブ訓練場: 能力ごとの訓練ポイントのあまり・その日の回数と日・合計回数・直近の時刻・種目ごとの最高成績(0=D〜4=S) */
        public final Map<String, Double> trainExp = new LinkedHashMap<>();
        public long trainDay, trainCount, trainTotal, lastTrainMs;
        public final Map<String, Long> trainBest = new LinkedHashMap<>();
        /** 戦績: 騎手=騎乗数・勝ち・3着内、調教師=預かった馬の出走数・勝ち(ジョブごとに別々に数える) */
        public long rides, rideWins, rideTop3, trainRuns, trainWins;
        /** 辞めたジョブの記録(ジョブ名 → rank/xp/points/stats/skills)。同じジョブに戻るとそのまま復活する。 */
        public final Map<String, Map<String, Object>> past = new LinkedHashMap<>();

        void remember() {
            if (job == null) return;
            Map<String, Object> st = new LinkedHashMap<>(); for (Map.Entry<String, Integer> e : stats.entrySet()) st.put(e.getKey(), (long) e.getValue());
            past.put(job.name(), Json.map("rank", (long) rank, "xp", xp, "points", (long) points, "stats", st, "skills", new ArrayList<Object>(skills), "rideFee", rideFee, "shareWish", (long) shareWish));
        }
        @SuppressWarnings("unchecked")
        boolean restore(Job j) {
            Map<String, Object> m = past.get(j.name());
            if (m == null) return false;
            rank = Math.max(1, Math.min(MAX_RANK, Json.i(m, "rank", 1))); xp = Json.l(m, "xp", 0); points = Json.i(m, "points", 0);
            stats.clear(); Object so = m.get("stats"); if (so instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) so).entrySet()) stats.put(e.getKey(), ((Number) e.getValue()).intValue());
            for (String k : j.stats) stats.putIfAbsent(k, TradeSettings.i("job.stat.start"));
            skills.clear(); for (Object o : Json.list(m, "skills")) skills.add(String.valueOf(o));
            rideFee = Json.l(m, "rideFee", 0); shareWish = Json.i(m, "shareWish", 12);
            past.remove(j.name());
            return true;
        }
        List<Object> rememberedView() {
            List<Object> l = new ArrayList<>();
            for (Map.Entry<String, Map<String, Object>> e : past.entrySet()) { Job j = Job.of(e.getKey()); if (j != null) l.add(Json.map("id", j.name(), "label", j.label, "rank", Json.l(e.getValue(), "rank", 1))); }
            return l;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> st = new LinkedHashMap<>(); for (Map.Entry<String, Integer> e : stats.entrySet()) st.put(e.getKey(), (long) e.getValue());
            return Json.map("uuid", uuid, "job", job == null ? "" : job.name(), "rank", (long) rank, "xp", xp, "points", (long) points, "stats", st,
                    "skills", new ArrayList<Object>(skills), "rideFee", rideFee, "shareWish", (long) shareWish, "accepting", accepting, "joinedMs", joinedMs,
                    "lastSpecialMs", lastSpecialMs, "dayKey", dayKey, "dayXp", dayXp, "itemDay", itemDay, "itemCount", itemCount, "changeDay", changeDay, "changeCount", changeCount, "totalWork", totalWork, "trainDay", trainDay, "trainCount", trainCount, "trainTotal", trainTotal, "lastTrainMs", lastTrainMs, "trainExp", new LinkedHashMap<String, Object>(trainExp), "trainBest", new LinkedHashMap<String, Object>(trainBest), "rep", rep, "rides", rides, "rideWins", rideWins, "rideTop3", rideTop3, "trainRuns", trainRuns, "trainWins", trainWins, "past", new LinkedHashMap<String, Object>(past));
        }
        @SuppressWarnings("unchecked")
        static Profile fromMap(Map<String, Object> m) {
            Profile p = new Profile();
            p.uuid = Json.str(m, "uuid", ""); p.job = Job.of(Json.str(m, "job", "")); p.rank = Math.max(1, Math.min(MAX_RANK, Json.i(m, "rank", 1)));
            p.xp = Json.l(m, "xp", 0); p.points = Json.i(m, "points", 0);
            Object so = m.get("stats"); if (so instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) so).entrySet()) p.stats.put(e.getKey(), ((Number) e.getValue()).intValue());
            for (Object o : Json.list(m, "skills")) p.skills.add(String.valueOf(o));
            p.rideFee = Json.l(m, "rideFee", 0); p.shareWish = Json.i(m, "shareWish", 12); p.accepting = Json.b(m, "accepting", true);
            p.rep = Json.l(m, "rep", 0); p.joinedMs = Json.l(m, "joinedMs", 0); p.lastSpecialMs = Json.l(m, "lastSpecialMs", 0); p.dayKey = Json.l(m, "dayKey", 0); p.dayXp = Json.l(m, "dayXp", 0);
            p.itemDay = Json.l(m, "itemDay", 0); p.itemCount = Json.l(m, "itemCount", 0); p.changeDay = Json.l(m, "changeDay", 0); p.changeCount = Json.l(m, "changeCount", 0); p.totalWork = Json.l(m, "totalWork", 0);
            p.trainDay = Json.l(m, "trainDay", 0); p.trainCount = Json.l(m, "trainCount", 0); p.trainTotal = Json.l(m, "trainTotal", 0); p.lastTrainMs = Json.l(m, "lastTrainMs", 0);
            Object te = m.get("trainExp"); if (te instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) te).entrySet()) if (e.getValue() instanceof Number n) p.trainExp.put(e.getKey(), n.doubleValue());
            Object tb = m.get("trainBest"); if (tb instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) tb).entrySet()) if (e.getValue() instanceof Number n) p.trainBest.put(e.getKey(), n.longValue());
            p.rides = Json.l(m, "rides", 0); p.rideWins = Json.l(m, "rideWins", 0); p.rideTop3 = Json.l(m, "rideTop3", 0); p.trainRuns = Json.l(m, "trainRuns", 0); p.trainWins = Json.l(m, "trainWins", 0);
            Object po = m.get("past"); if (po instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) po).entrySet()) if (e.getValue() instanceof Map) p.past.put(e.getKey(), (Map<String, Object>) e.getValue());
            return p;
        }
    }

    // ------------------------------------------------------------------ 契約

    public enum CType { TRAINER, JOCKEY }
    public enum CState { PENDING, ACTIVE, ENDED }

    public static final class Contract {
        public String id = "", owner = "", pro = "", horseId = "", proposedBy = "", endReason = "", pendingBy = "";
        public CType type = CType.TRAINER;
        public CState state = CState.PENDING;
        /** 調教師: 賞金の分け前(1/100 %。1200 = 12.00%)。騎手: 1レースの騎乗料(G)。 */
        public long value;
        /** 条件の変更の申し込み(相手の承認待ち)。0なら無し。 */
        public long pendingValue;
        /** 調教師が、馬主の承認なしに出走登録してよい格(Grade 名)。 */
        public final Set<String> autoGrades = new LinkedHashSet<>();
        public long createdMs, endedMs, activeMs;

        public String counterpartOf(String actor) { return actor.equals(owner) ? pro : owner; }
        public Map<String, Object> toMap() {
            return Json.map("id", id, "owner", owner, "pro", pro, "horseId", horseId, "proposedBy", proposedBy, "type", type.name(), "state", state.name(), "value", value,
                    "pendingValue", pendingValue, "pendingBy", pendingBy, "autoGrades", new ArrayList<Object>(autoGrades), "createdMs", createdMs, "endedMs", endedMs,
                    "activeMs", activeMs, "endReason", endReason);
        }
        static Contract fromMap(Map<String, Object> m) {
            Contract c = new Contract();
            c.id = Json.str(m, "id", ""); c.owner = Json.str(m, "owner", ""); c.pro = Json.str(m, "pro", ""); c.horseId = Json.str(m, "horseId", ""); c.proposedBy = Json.str(m, "proposedBy", "");
            c.type = Json.en(m, "type", CType.class, CType.TRAINER); c.state = Json.en(m, "state", CState.class, CState.PENDING);
            c.value = Json.l(m, "value", 0); c.pendingValue = Json.l(m, "pendingValue", 0); c.pendingBy = Json.str(m, "pendingBy", "");
            for (Object o : Json.list(m, "autoGrades")) c.autoGrades.add(String.valueOf(o));
            c.createdMs = Json.l(m, "createdMs", 0); c.endedMs = Json.l(m, "endedMs", 0); c.activeMs = Json.l(m, "activeMs", 0); c.endReason = Json.str(m, "endReason", "");
            return c;
        }
    }

    /** 調教師が出走登録を申し込んだとき、馬主の承認を待つもの。 */
    public static final class EntryReq {
        public String id = "", contractId = "", instId = "", raceName = "", style = "SENKO", state = "PENDING";
        public long createdMs;
        public Map<String, Object> toMap() { return Json.map("id", id, "contractId", contractId, "instId", instId, "raceName", raceName, "style", style, "state", state, "createdMs", createdMs); }
        static EntryReq fromMap(Map<String, Object> m) {
            EntryReq r = new EntryReq();
            r.id = Json.str(m, "id", ""); r.contractId = Json.str(m, "contractId", ""); r.instId = Json.str(m, "instId", ""); r.raceName = Json.str(m, "raceName", "");
            r.style = Json.str(m, "style", "SENKO"); r.state = Json.str(m, "state", "PENDING"); r.createdMs = Json.l(m, "createdMs", 0);
            return r;
        }
    }

    /** 結果。ok=false のとき msg が理由。 */
    public static final class Res {
        public final boolean ok; public final String msg; public final String id; public final long n;
        public Res(boolean ok, String msg, String id, long n) { this.ok = ok; this.msg = msg; this.id = id; this.n = n; }
        Res(boolean ok, String msg, String id) { this(ok, msg, id, 0); }
        static Res ok(String msg) { return new Res(true, msg, ""); }
        static Res ok(String msg, String id) { return new Res(true, msg, id); }
        static Res no(String msg) { return new Res(false, msg, ""); }
    }

    // ------------------------------------------------------------------ 保存

    private final GameData data;
    private Economy eco;
    private Economy eco() { Economy e = eco; if (e == null) { e = new Economy(data.store); eco = e; } return e; }
    private boolean loaded;
    private long seq;
    private final Map<String, Profile> profiles = new LinkedHashMap<>();
    private final Map<String, Contract> contracts = new LinkedHashMap<>();
    private final Map<String, EntryReq> reqs = new LinkedHashMap<>();

    public Jobs(GameData data) { this.data = data; }

    @SuppressWarnings("unchecked")
    public synchronized void load() {
        if (loaded) return;
        loaded = true;
        Map<String, Object> m = data.store.getMap(Store.NS_META, "jobs");
        if (m == null) return;
        seq = Json.l(m, "seq", 0);
        for (Object o : Json.list(m, "profiles")) if (o instanceof Map) { Profile p = Profile.fromMap((Map<String, Object>) o); if (!p.uuid.isEmpty()) profiles.put(p.uuid, p); }
        for (Object o : Json.list(m, "contracts")) if (o instanceof Map) { Contract c = Contract.fromMap((Map<String, Object>) o); if (!c.id.isEmpty()) contracts.put(c.id, c); }
        for (Object o : Json.list(m, "reqs")) if (o instanceof Map) { EntryReq r = EntryReq.fromMap((Map<String, Object>) o); if (!r.id.isEmpty()) reqs.put(r.id, r); }
    }

    /** 画面や他のクラスが Profile を直接書き換えたあとの保存。 */
    public synchronized void touch() { save(); }

    private void save() {
        // 終わった古い契約・申し込みは捨てる
        if (contracts.size() > 1500) contracts.values().removeIf(c -> c.state == CState.ENDED && contracts.size() > 1200);
        if (reqs.size() > 600) reqs.values().removeIf(r -> !r.state.equals("PENDING") && reqs.size() > 400);
        List<Object> ps = new ArrayList<>(), cs = new ArrayList<>(), rs = new ArrayList<>();
        for (Profile p : profiles.values()) ps.add(p.toMap());
        for (Contract c : contracts.values()) cs.add(c.toMap());
        for (EntryReq r : reqs.values()) rs.add(r.toMap());
        data.store.putMap(Store.NS_META, "jobs", Json.map("seq", seq, "profiles", ps, "contracts", cs, "reqs", rs));
    }

    private String nextId(String pre) { return pre + (++seq); }
    /** ジョブの「1日」の番号。日本時間で、設定(job.dayResetHour・標準5時)に切り替わる。 */
    static long dayKey(long now) { return Math.floorDiv(now + 9L * 3600_000L - TradeSettings.l("job.dayResetHour") * 3600_000L, 86_400_000L); }
    private String name(String uuid) { return Players.nameOf(data, uuid); }
    private void tell(String uuid, String text, long now) { if (uuid != null && !uuid.isEmpty()) data.log.add(uuid, "job", text, now); }

    // ------------------------------------------------------------------ 就く・辞める

    public synchronized Profile profile(String uuid) { load(); return profiles.get(uuid); }

    /** いまそのジョブに就いている人のUUID。 */
    public synchronized List<String> members(Job j) {
        load();
        List<String> l = new ArrayList<>();
        for (Map.Entry<String, Profile> e : profiles.entrySet()) if (e.getValue().job == j) l.add(e.getKey());
        return l;
    }
    public synchronized Job jobOf(String uuid) { Profile p = profile(uuid); return p == null ? null : p.job; }
    public synchronized int rankOf(String uuid) { Profile p = profile(uuid); return p == null || p.job == null ? 0 : p.rank; }
    public synchronized boolean is(String uuid, Job j) { Profile p = profile(uuid); return p != null && p.job == j; }

    public synchronized Res join(String uuid, Job job, long now) {
        load();
        if (!enabled()) return Res.no("ジョブは、いまお休み中です");
        if (job == null) return Res.no("そのジョブはありません");
        Profile p = profiles.get(uuid);
        if (p != null && p.job == job) return Res.no("すでに" + job.label + "です");
        if (p != null && p.job != null) return Res.no("いまは" + p.job.label + "です。先に辞めてください");
        long fee = TradeSettings.l("job.joinFee");
        if (p == null) { p = new Profile(); p.uuid = uuid; profiles.put(uuid, p); }
        long dk = dayKey(now);
        if (p.changeDay != dk) { p.changeDay = dk; p.changeCount = 0; }
        long cmax = TradeSettings.l("job.changeDayMax");
        if (p.changeCount >= cmax) return Res.no("きょうのジョブチェンジは、あと0回です(1日 " + cmax + " 回まで。「1日」は朝" + TradeSettings.l("job.dayResetHour") + "時に切り替わります)");
        if (fee > 0 && !eco().withdraw(uuid, fee)) return Res.no("登録料(" + Money.fmt(fee) + ")が足りません");
        p.changeCount++;
        p.job = job; p.joinedMs = now;
        if (!p.restore(job)) { p.rank = 1; p.xp = 0; p.points = TradeSettings.i("job.points.start"); p.stats.clear(); p.skills.clear(); for (String st : job.stats) p.stats.put(st, TradeSettings.i("job.stat.start")); }
        if (job == Job.TRAINER || job == Job.JOCKEY) p.accepting = true;
        save();
        return Res.ok(job.label + "になりました(きょうのジョブチェンジは、あと" + Math.max(0, cmax - p.changeCount) + "回)");
    }

    public synchronized Res leave(String uuid, long now) {
        load();
        Profile p = profiles.get(uuid);
        if (p == null || p.job == null) return Res.no("ジョブに就いていません");
        Job j = p.job;
        int ended = 0;
        for (Contract c : new ArrayList<>(contracts.values()))
            if (c.state != CState.ENDED && c.pro.equals(uuid)) { endInternal(c, "ジョブを辞めたため", now); ended++; }
        p.remember();
        p.job = null; p.accepting = false;
        save();
        return Res.ok(j.label + "を辞めました" + (ended > 0 ? "(契約 " + ended + "件が終わりました)" : "") + "。ランクと能力は記録され、同じジョブに戻るとそのまま使えます");
    }

    // ------------------------------------------------------------------ 経験値・ランク

    /** 経験値を入れる(1日の上限あり)。ランクが上がればログに出す。戻り値は実際に入った量。 */
    public synchronized long addXp(String uuid, long amount, long now) {
        Profile p = profile(uuid);
        if (p == null || p.job == null || amount <= 0) return 0;
        JobFair fair = data.fair;
        if (fair != null) { fair.score(uuid, p.job, amount, now); amount = Math.round(amount * fair.xpMul(p.job, now)); }   // ジョブフェス中: ポイントになり、経験値にボーナス
        amount = Math.round(amount * (1.0 + Math.max(-0.5, skillSum(p, "xp"))));   // 「経験値が増える」スキル
        long dk = dayKey(now);
        if (p.dayKey != dk) { p.dayKey = dk; p.dayXp = 0; }
        long cap = TradeSettings.l("job.xp.dayCap");
        long add = Math.max(0, Math.min(amount, cap - p.dayXp));
        if (add <= 0) return 0;
        p.dayXp += add; p.xp += add; p.totalWork++;
        int nr = rankOf(p.xp);
        while (p.rank < nr) {
            p.rank++; p.points += TradeSettings.i("job.points.perRank");
            tell(uuid, "★ " + p.job.label + "が「" + RANK_NAME[p.rank] + "」(ランク" + p.rank + ")に上がりました!", now);
        }
        save();
        return add;
    }

    // ------------------------------------------------------------------ 特訓・アイテム・スキル(騎手・調教師)

    public synchronized Res specialTrain(String uuid, String stat, Rng rng, long now) {
        load();
        Profile p = profiles.get(uuid);
        if (p == null || p.job == null || p.job.stats.length == 0) return Res.no("このジョブには、能力値の特訓がありません");
        if (!p.stats.containsKey(stat)) return Res.no("その能力はありません");
        long cd = TradeSettings.l("job.sp.cooldownMin") * 60_000L;
        if (p.lastSpecialMs > 0 && now - p.lastSpecialMs < cd) return Res.no("特訓はあと" + Math.max(1, (cd - (now - p.lastSpecialMs) + 59_999) / 60_000) + "分あとに");
        int now0 = p.stats.get(stat), cap = statCap(p.rank);
        if (now0 >= cap) return Res.no("いまのランクでは、これ以上伸びません(上限 " + cap + ")。ランクを上げましょう");
        long cost = specialCost(now0);
        if (cost > 0 && !eco().withdraw(uuid, cost)) return Res.no("特訓の費用(" + Money.fmt(cost) + ")が足りません");
        int gain = 1 + (rng.chance(0.4) ? 1 : 0) + (rng.chance(0.1) ? 1 : 0);
        int nv = Math.min(cap, now0 + gain);
        p.stats.put(stat, nv); p.lastSpecialMs = now;
        save();
        return Res.ok(STAT_LABEL.getOrDefault(stat, stat) + " +" + (nv - now0) + "(" + now0 + " → " + nv + ")");
    }

    /** 能力アイテムの効果だけ(アイテムを消費するのは mc 側)。1日の回数に上限がある。 */
    public synchronized Res useItem(String uuid, String mcItem, int count, long now) {
        load();
        Profile p = profiles.get(uuid);
        ItemDef it = itemFor(mcItem);
        if (p == null || p.job == null || it == null || it.job != p.job) return Res.no("このアイテムは、いまのジョブでは使えません");
        if (p.rank < it.minRank) return Res.no("ランク" + it.minRank + "から使えます");
        long dk = dayKey(now);
        if (p.itemDay != dk) { p.itemDay = dk; p.itemCount = 0; }
        long left = TradeSettings.l("job.item.dayMax") - p.itemCount;
        if (left <= 0) return Res.no("きょうは、これ以上は効きません(1日 " + TradeSettings.l("job.item.dayMax") + "個まで)");
        int use = (int) Math.min(count, left), cap = statCap(p.rank), now0 = p.stats.getOrDefault(it.stat, 0), nv = now0;
        int used = 0;
        for (int i = 0; i < use && nv < cap; i++) { nv = Math.min(cap, nv + it.gain); used++; }
        if (used == 0) return Res.no("いまのランクでは、これ以上伸びません(上限 " + cap + ")");
        p.stats.put(it.stat, nv); p.itemCount += used;
        save();
        return Res.ok(STAT_LABEL.getOrDefault(it.stat, it.stat) + " +" + (nv - now0) + "(" + used + "個使いました)", String.valueOf(used));
    }

    public synchronized Res learnSkill(String uuid, String skillId) {
        load();
        Profile p = profiles.get(uuid);
        SkillDef s = skill(skillId);
        if (p == null || p.job == null || s == null || s.job != p.job) return Res.no("そのスキルは、いまのジョブでは覚えられません");
        if (p.skills.contains(skillId)) return Res.no("もう覚えています");
        if (p.rank < s.minRank) return Res.no("ランク" + s.minRank + "から覚えられます");
        if (!s.req.isEmpty() && !p.skills.contains(s.req)) { SkillDef rq = skill(s.req); return Res.no("先に「" + (rq == null ? s.req : rq.name) + "」を覚えてください"); }
        if (p.points < s.cost) return Res.no("ポイントが足りません(必要 " + s.cost + " / 持っている " + p.points + ")");
        p.points -= s.cost; p.skills.add(skillId);
        save();
        return Res.ok("「" + s.name + "」を覚えました");
    }

    /** スキルを全部忘れて、ポイントを戻す(料金がかかる)。 */
    public synchronized Res resetSkills(String uuid) {
        load();
        Profile p = profiles.get(uuid);
        if (p == null || p.job == null) return Res.no("ジョブに就いていません");
        if (p.skills.isEmpty()) return Res.no("覚えているスキルがありません");
        long fee = TradeSettings.l("job.skill.resetFee");
        if (fee > 0 && !eco().withdraw(uuid, fee)) return Res.no("料金(" + Money.fmt(fee) + ")が足りません");
        int back = 0;
        for (String id : p.skills) { SkillDef d = skill(id); if (d != null) back += d.cost; }
        p.skills.clear(); p.points += back;
        save();
        return Res.ok("スキルを忘れました(ポイント +" + back + "。料金 " + Money.fmt(fee) + ")");
    }

    public synchronized boolean has(String uuid, String skillId) { Profile p = profile(uuid); return p != null && p.skills.contains(skillId); }

    // ------------------------------------------------------------------ 設定(受付・騎乗料)

    public synchronized Res setAccepting(String uuid, boolean on) {
        Profile p = profile(uuid);
        if (p == null || (p.job != Job.TRAINER && p.job != Job.JOCKEY)) return Res.no("調教師か騎手だけの設定です");
        p.accepting = on; save();
        return Res.ok(on ? "依頼を受け付けます" : "依頼の受付をやめました");
    }

    public synchronized Res setRideFee(String uuid, long fee) {
        Profile p = profile(uuid);
        if (p == null || p.job != Job.JOCKEY) return Res.no("騎手だけの設定です");
        long max = TradeSettings.l("job.jockey.feeMax");
        if (fee < 0 || fee > max) return Res.no("騎乗料は0〜" + Money.fmt(max) + "のあいだで決めてください");
        p.rideFee = fee; save();
        return Res.ok("騎乗料を " + Money.fmt(fee) + " にしました(新しい契約から。いまの契約を変えるときは、馬主の承認が要ります)");
    }

    public synchronized Res setShareWish(String uuid, int pct) {
        Profile p = profile(uuid);
        if (p == null || p.job != Job.TRAINER) return Res.no("調教師だけの設定です");
        int lo = TradeSettings.i("job.share.min"), hi = TradeSettings.i("job.share.max");
        if (pct < lo || pct > hi) return Res.no("賞金の分け前は " + lo + "〜" + hi + "% のあいだです");
        p.shareWish = pct; save();
        return Res.ok("希望する分け前を " + pct + "% にしました");
    }

    // ------------------------------------------------------------------ 契約

    public synchronized Contract contract(String id) { load(); return contracts.get(id); }

    public synchronized List<Contract> contractsOf(String uuid) {
        load();
        List<Contract> l = new ArrayList<>();
        for (Contract c : contracts.values()) if (c.owner.equals(uuid) || c.pro.equals(uuid)) l.add(c);
        l.sort(Comparator.comparingLong((Contract c) -> -c.createdMs));
        return l;
    }

    /** その馬の、いま生きている(申し込み中か成立)契約。 */
    public synchronized Contract liveContract(String horseId, CType type) {
        load();
        for (Contract c : contracts.values()) if (c.state != CState.ENDED && c.type == type && c.horseId.equals(horseId)) return c;
        return null;
    }
    public synchronized Contract activeContract(String horseId, CType type) { Contract c = liveContract(horseId, type); return c != null && c.state == CState.ACTIVE ? c : null; }

    /** 調教師が、ある馬主から預かっている頭数(申し込み中も数える)。 */
    public synchronized int heldFrom(String pro, String owner) {
        int n = 0;
        for (Contract c : contracts.values()) if (c.state != CState.ENDED && c.type == CType.TRAINER && c.pro.equals(pro) && c.owner.equals(owner)) n++;
        return n;
    }
    public synchronized int heldTotal(String pro) {
        int n = 0;
        for (Contract c : contracts.values()) if (c.state != CState.ENDED && c.type == CType.TRAINER && c.pro.equals(pro)) n++;
        return n;
    }
    /** 調教師が預かれる合計の頭数(ランクで増える)。 */
    public static int trainerCap(int rank) { return TradeSettings.i("job.trainer.capBase") + TradeSettings.i("job.trainer.capStep") * (Math.max(1, rank) - 1); }
    /** 調教コース(施設)ぶんを足した、その調教師の預かれる頭数。 */
    public int trainerCapOf(String pro, int rank) { return trainerCap(rank) + (data.fac == null ? 0 : JobFacility.trainerCapAdd(data.fac.level(pro, Job.TRAINER))); }

    /**
     * 契約を申し込む。proposer は馬主(owner)か相手(pro)。相手が承認すると成立する。
     * value: 調教師=賞金の分け前(% の100倍。10〜15% なら 1000〜1500)、騎手=騎乗料(G)。0 以下なら、相手(pro)の希望を使う。
     */
    public synchronized Res propose(CType type, String owner, String pro, String horseId, long value, String proposer, Set<String> autoGrades, long now) {
        load();
        if (!enabled()) return Res.no("ジョブは、いまお休み中です");
        if (!proposer.equals(owner) && !proposer.equals(pro)) return Res.no("あなたの契約ではありません");
        if (owner.equals(pro)) return Res.no("自分とは契約できません");
        Profile pp = profiles.get(pro);
        Job need = type == CType.TRAINER ? Job.TRAINER : Job.JOCKEY;
        if (pp == null || pp.job != need) return Res.no("相手は" + need.label + "ではありません");
        if (!pp.accepting) return Res.no("いま依頼を受け付けていません");
        Horse h = data.horse(horseId);
        if (h == null || !owner.equals(h.ownerUuid)) return Res.no("馬主の馬ではありません");
        if (h.deceased || h.retired && type == CType.JOCKEY) return Res.no("その馬は契約できません");
        if (liveContract(horseId, type) != null) return Res.no("その馬には、すでに" + (type == CType.TRAINER ? "調教師" : "主戦騎手") + "の契約(か申し込み)があります");
        long v = value;
        if (type == CType.TRAINER) {
            if (v <= 0) v = pp.shareWish * 100L;
            long lo = TradeSettings.l("job.share.min") * 100L, hi = TradeSettings.l("job.share.max") * 100L;
            if (v < lo || v > hi) return Res.no("賞金の分け前は " + lo / 100 + "〜" + hi / 100 + "% のあいだです");
            if (heldFrom(pro, owner) >= TradeSettings.i("job.trainer.perOwner")) return Res.no("この調教師が同じ馬主から預かれるのは " + TradeSettings.i("job.trainer.perOwner") + "頭までです");
            if (heldTotal(pro) >= trainerCapOf(pro, pp.rank)) return Res.no("この調教師は、いま預かれる頭数がいっぱいです(" + trainerCapOf(pro, pp.rank) + "頭)");
        } else {
            if (v <= 0) v = pp.rideFee;
            if (v < 0 || v > TradeSettings.l("job.jockey.feeMax")) return Res.no("騎乗料が範囲の外です");
        }
        Contract c = new Contract();
        c.id = nextId("c"); c.type = type; c.owner = owner; c.pro = pro; c.horseId = horseId; c.value = v; c.proposedBy = proposer; c.createdMs = now;
        if (type == CType.TRAINER && autoGrades != null) for (String g : autoGrades) { try { Grade.valueOf(g); c.autoGrades.add(g); } catch (IllegalArgumentException ignore) { } }
        contracts.put(c.id, c);
        String other = c.counterpartOf(proposer);
        tell(other, "📝 " + name(proposer) + " さんから、" + (type == CType.TRAINER ? "調教" : "主戦騎手") + "の契約の申し込み(" + h.name + ")が届きました", now);
        save();
        return Res.ok("契約を申し込みました。相手の承認を待ちます", c.id);
    }

    public synchronized Res accept(String id, String actor, long now) {
        Contract c = contract(id);
        if (c == null || c.state == CState.ENDED) return Res.no("その契約はありません");
        if (c.state == CState.PENDING) {
            if (c.proposedBy.equals(actor) || !(actor.equals(c.owner) || actor.equals(c.pro))) return Res.no("承認できるのは、申し込まれた側です");
            Profile pp = profiles.get(c.pro);
            if (pp == null || pp.job == null || !((c.type == CType.TRAINER) == (pp.job == Job.TRAINER))) return Res.no("相手がそのジョブではなくなりました");
            Horse h = data.horse(c.horseId);
            if (h == null || !c.owner.equals(h.ownerUuid)) { endInternal(c, "馬が手放されたため", now); save(); return Res.no("その馬は、もう馬主のものではありません"); }
            c.state = CState.ACTIVE; c.activeMs = now;
            tell(c.proposedBy, "✅ " + name(actor) + " さんが契約(" + h.name + ")を承認しました", now);
            save();
            return Res.ok("契約が成立しました");
        }
        // 条件の変更
        if (c.pendingValue <= 0 || c.pendingBy.equals(actor) || !(actor.equals(c.owner) || actor.equals(c.pro))) return Res.no("承認する変更がありません");
        c.value = c.pendingValue; c.pendingValue = 0; c.pendingBy = "";
        tell(c.counterpartOf(actor), "✅ 契約の条件の変更が承認されました", now);
        save();
        return Res.ok("条件を変えました");
    }

    /** 申し込み・変更の申し込みを断る(PENDING の契約は終わり、変更は取り下げ)。 */
    public synchronized Res decline(String id, String actor, long now) {
        Contract c = contract(id);
        if (c == null || c.state == CState.ENDED) return Res.no("その契約はありません");
        if (!(actor.equals(c.owner) || actor.equals(c.pro))) return Res.no("あなたの契約ではありません");
        if (c.state == CState.PENDING) { endInternal(c, c.proposedBy.equals(actor) ? "取り下げ" : "断られました", now); save(); return Res.ok("申し込みを終えました"); }
        if (c.pendingValue > 0) { c.pendingValue = 0; c.pendingBy = ""; tell(c.counterpartOf(actor), "条件の変更は、見送られました", now); save(); return Res.ok("変更を見送りました"); }
        return Res.no("見送るものがありません");
    }

    /** 成立している契約の条件を変えたい(相手の承認が要る)。 */
    public synchronized Res proposeChange(String id, String actor, long newValue, long now) {
        Contract c = contract(id);
        if (c == null || c.state != CState.ACTIVE) return Res.no("成立している契約だけ変えられます");
        if (!(actor.equals(c.owner) || actor.equals(c.pro))) return Res.no("あなたの契約ではありません");
        if (c.type == CType.TRAINER) {
            long lo = TradeSettings.l("job.share.min") * 100L, hi = TradeSettings.l("job.share.max") * 100L;
            if (newValue < lo || newValue > hi) return Res.no("賞金の分け前は " + lo / 100 + "〜" + hi / 100 + "% のあいだです");
        } else if (newValue < 0 || newValue > TradeSettings.l("job.jockey.feeMax")) return Res.no("騎乗料が範囲の外です");
        if (newValue == c.value) return Res.no("いまと同じです");
        c.pendingValue = newValue; c.pendingBy = actor;
        tell(c.counterpartOf(actor), "📝 契約(" + horseName(c.horseId) + ")の条件の変更の申し込みが届きました", now);
        save();
        return Res.ok("変更を申し込みました。相手の承認を待ちます");
    }

    public synchronized Res setAutoGrades(String id, String actor, Set<String> grades) {
        Contract c = contract(id);
        if (c == null || c.state == CState.ENDED || c.type != CType.TRAINER) return Res.no("調教師の契約だけの設定です");
        if (!actor.equals(c.owner)) return Res.no("馬主だけが決められます");
        c.autoGrades.clear();
        for (String g : grades) { try { Grade.valueOf(g); c.autoGrades.add(g); } catch (IllegalArgumentException ignore) { } }
        save();
        return Res.ok("自動で承認する格を変えました");
    }

    public synchronized Res end(String id, String actor, long now) {
        Contract c = contract(id);
        if (c == null || c.state == CState.ENDED) return Res.no("その契約はありません");
        if (!(actor.equals(c.owner) || actor.equals(c.pro))) return Res.no("あなたの契約ではありません");
        endInternal(c, name(actor) + " さんが解除", now);
        tell(c.counterpartOf(actor), "契約(" + horseName(c.horseId) + ")が解除されました", now);
        save();
        return Res.ok("契約を解除しました。登録済みのレースには、そのまま出ます");
    }

    private String horseName(String id) { Horse h = data.horse(id); return h == null ? id : h.name; }

    private void endInternal(Contract c, String reason, long now) {
        c.state = CState.ENDED; c.endedMs = now; c.endReason = reason; c.pendingValue = 0; c.pendingBy = "";
        for (EntryReq r : reqs.values()) if (r.contractId.equals(c.id) && r.state.equals("PENDING")) r.state = "VOID";
    }

    /** 一定時間ごとに呼ぶ: 古い申し込みの期限切れ、馬が手放された・死んだ契約の終了。 */
    public synchronized void tick(long now) {
        load();
        boolean ch = false;
        long expire = TradeSettings.l("job.contract.pendingHours") * 3600_000L;
        for (Contract c : contracts.values()) {
            if (c.state == CState.ENDED) continue;
            Horse h = data.horse(c.horseId);
            if (h == null || !c.owner.equals(h.ownerUuid) || h.deceased) { endInternal(c, "馬が手放された・亡くなったため", now); ch = true; continue; }
            if (c.state == CState.PENDING && now - c.createdMs > expire) { endInternal(c, "期限切れ", now); tell(c.proposedBy, "⌛ 契約の申し込み(" + h.name + ")の期限が切れました", now); ch = true; }
            Profile pp = profiles.get(c.pro);
            if (pp == null || pp.job == null) { endInternal(c, "相手がジョブを辞めたため", now); ch = true; }
        }
        for (EntryReq r : reqs.values()) if (r.state.equals("PENDING") && now - r.createdMs > 6 * 3600_000L) { r.state = "EXPIRED"; ch = true; }
        if (ch) save();
    }

    // ------------------------------------------------------------------ 調教師の出走登録

    public enum Decision { AUTO, ASK, DENIED }

    public static final class EntryDecision {
        public final Decision decision; public final String reason;
        EntryDecision(Decision d, String r) { decision = d; reason = r; }
    }

    /**
     * 調教師が、預かった馬をレースに出したい。決める: ① 馬主・調教師の両方が、地下レースなら裏パスポートを持っているか
     * ② 契約で自動承認する格のレースなら、すぐ出す ③ それ以外は、馬主の承認を待つ。
     */
    public synchronized EntryDecision decideEntry(Contract c, RaceDef def) {
        if (c == null || c.state != CState.ACTIVE || c.type != CType.TRAINER) return new EntryDecision(Decision.DENIED, "調教師の契約が成立していません");
        if (def == null) return new EntryDecision(Decision.DENIED, "そのレースはありません");
        if (Underground.isRace(def) && !(Underground.canSee(data.store, c.owner) && Underground.canSee(data.store, c.pro)))
            return new EntryDecision(Decision.DENIED, "地下のレースは、馬主と調教師の両方が裏パスポートを持っていないと出せません");
        if (c.autoGrades.contains(def.officialGrade().name())) return new EntryDecision(Decision.AUTO, "");
        return new EntryDecision(Decision.ASK, "");
    }

    public synchronized EntryReq askEntry(Contract c, String instId, String raceName, String style, long now) {
        EntryReq r = new EntryReq();
        r.id = nextId("e"); r.contractId = c.id; r.instId = instId; r.raceName = raceName; r.style = style; r.createdMs = now;
        reqs.put(r.id, r);
        tell(c.owner, "🐎 調教師の " + name(c.pro) + " さんが、" + horseName(c.horseId) + " を「" + raceName + "」に出したいそうです(承認待ち)", now);
        save();
        return r;
    }

    public synchronized EntryReq req(String id) { load(); return reqs.get(id); }
    public synchronized void resolveReq(String id, String state) { EntryReq r = reqs.get(id); if (r != null) { r.state = state; save(); } }
    public synchronized List<EntryReq> pendingReqsFor(String owner) {
        load();
        List<EntryReq> l = new ArrayList<>();
        for (EntryReq r : reqs.values()) { Contract c = contracts.get(r.contractId); if (r.state.equals("PENDING") && c != null && c.owner.equals(owner)) l.add(r); }
        return l;
    }

    // ------------------------------------------------------------------ 賞金の分け前・騎乗料(レースの精算・登録から呼ばれる)

    /**
     * 賞金の支払いを、調教師の分け前を引いたものに作り直す。馬の賞金(horseId が入っているもの)だけが対象。
     * 分け前の分は調教師への支払いになる。経験値も入る。ログ用の理由に「調教師の分け前」を付ける。
     */
    public synchronized List<Settlement.Payment> splitPayments(List<Settlement.Payment> pays, long now) {
        load();
        List<Settlement.Payment> out = new ArrayList<>();
        for (Settlement.Payment pay : pays) {
            Contract c = pay.horseId.isEmpty() || pay.amount <= 0 ? null : activeContract(pay.horseId, CType.TRAINER);
            if (c == null || !c.owner.equals(pay.playerId) || !pay.reason.contains("着賞金")) { out.add(pay); continue; }
            long cut = Math.max(0, Math.min(pay.amount, Math.round(pay.amount * c.value / 10000.0)));
            out.add(new Settlement.Payment(pay.playerId, pay.amount - cut, pay.reason + "(調教師の分け前 " + c.value / 100.0 + "% を引いた額)", pay.horseId));
            if (cut > 0) out.add(new Settlement.Payment(c.pro, cut, "調教師の分け前 " + horseName(pay.horseId) + " " + pay.reason, ""));
            addXp(c.pro, TradeSettings.l("job.xp.trainerWin"), now);
        }
        return out;
    }

    /** 出走登録のとき: その馬に主戦の騎手がいれば、騎乗料を馬主から預かる(足りなければ契約は自動で解除)。騎手のUUIDと預かった額を返す。 */
    public synchronized String[] chargeRide(Horse h, String ownerUuid, long now) {
        Contract c = activeContract(h.id, CType.JOCKEY);
        if (c == null || !c.owner.equals(ownerUuid)) return null;
        if (c.value > 0 && !eco().withdraw(ownerUuid, c.value)) {
            endInternal(c, "騎乗料が払えず自動で解除", now);
            tell(ownerUuid, "主戦騎手の契約(" + h.name + ")は、騎乗料が足りず自動で解除されました", now);
            tell(c.pro, "騎乗料が払われず、" + h.name + " の主戦の契約が自動で解除されました", now);
            save();
            return null;
        }
        return new String[]{c.pro, String.valueOf(c.value)};
    }

    /** レース後: 騎手に騎乗料を払い、経験値を入れる。 */
    public synchronized void payRide(String jockey, long fee, boolean placed, long now) {
        if (jockey == null || jockey.isEmpty()) return;
        if (fee > 0) eco().deposit(jockey, fee);
        long bonus = fee > 0 ? Math.round(fee * Math.max(0, sk(jockey, "fee"))) : 0;   // 名騎手スキル: 騎乗料の上乗せ(協会から)
        if (bonus > 0) { eco().deposit(jockey, bonus); fee += bonus; }
        addXp(jockey, TradeSettings.l("job.xp.ride") + (placed ? TradeSettings.l("job.xp.rideWin") : 0), now);
        tell(jockey, "🏇 騎乗しました" + (fee > 0 ? "(騎乗料 " + Money.fmt(fee) + ")" : ""), now);
    }

    /** 出走登録のとき: 主戦騎手がいれば騎乗料を預かり、エントリーに記録する。 */
    public void onRegister(RaceInstance.Entry e, Horse h, String ownerUuid, long now) {
        if (!enabled()) return;
        try {
            String[] r = chargeRide(h, ownerUuid, now);
            if (r != null) { e.jockeyUuid = r[0]; e.jockeyFee = Long.parseLong(r[1]); }
        } catch (RuntimeException ex) { System.err.println("[keiba] 騎乗料の預かりに失敗: " + ex); }
    }

    /** 登録の取り消し・抽選漏れ・レースの中止: 預かった騎乗料を馬主へ返す(何度呼んでも1回だけ)。 */
    public synchronized void refundRide(RaceInstance.Entry e) {
        if (e == null || e.jockeyUuid.isEmpty()) return;
        if (e.jockeyFee > 0 && !e.ownerUuid.isEmpty()) eco().deposit(e.ownerUuid, e.jockeyFee);
        e.jockeyUuid = ""; e.jockeyFee = 0;
    }

    /**
     * 出走表が決まったとき: 主戦騎手(プレイヤー)がいる馬に、騎手の名前と腕(Entrant.jfx)を入れる。
     * 腕はジョブの能力値(仕掛け・折り合い・位置取り・ゲート・終いの伸び)で、専用スキルで少し上がる。
     * 出走表そのものを書き換えるので、結果の再現(決定的)は保たれる。騎手がいない馬の走りは従来のまま。
     */
    public synchronized void applyJockeys(RaceInstance inst) {
        load();
        if (!enabled() || inst == null || inst.entrants == null) return;
        for (RaceInstance.Entry en : inst.entries) {
            if (en.jockeyUuid == null || en.jockeyUuid.isEmpty()) continue;
            Profile p = profiles.get(en.jockeyUuid);
            if (p == null || p.job != Job.JOCKEY) continue;
            Entrant e = null;
            for (Entrant x : inst.entrants) if (x.id != null && x.id.equals(en.horseId)) e = x;
            if (e == null) continue;
            double[] f = new double[5];
            for (int i = 0; i < 5; i++) f[i] = Math.max(0, Math.min(1.0, p.stats.getOrDefault(Job.JOCKEY.stats[i], 0) / 100.0));
            // スキル: jf0〜4 = 仕掛け・折り合い・位置取り・ゲート・終いの伸び、jfall = 全部
            double all = skillSum(p, "jfall");
            for (int i = 0; i < 5; i++) f[i] = Math.min(1.0, f[i] + skillSum(p, "jf" + i) + all);
            double fx = (data.fac == null ? 1.0 : JobFacility.jockeyFxMul(data.fac.level(en.jockeyUuid, Job.JOCKEY))) * (data.fair == null ? 1.0 : data.fair.trialFxMul(System.currentTimeMillis()));
            if (fx != 1.0) for (int i = 0; i < 5; i++) f[i] = Math.min(1.0, f[i] * fx);   // 騎乗練習場・騎手トライアルの効き
            e.jfx = f;
            e.jockeyName = name(en.jockeyUuid);
            e.jockey = Math.max(0.05, Math.min(1.0, 0.25 + 0.75 * rating(p) / 100.0));
        }
    }

    /** 調教師として、この馬を任されているか(成立している契約)。なければ null。 */
    public synchronized Contract trainerOf(String pro, String horseId) {
        Contract c = activeContract(horseId, CType.TRAINER);
        return c != null && c.pro.equals(pro) ? c : null;
    }

    /** 調教師が調教・給餌したときの腕(Training.Trainer)。腕前1〜5は、ランクと「調教効率」から決まる。 */
    public synchronized Training.Trainer trainerFor(String pro) { return trainerFor(pro, 0L); }

    /** now があれば、ジョブフェス(調教強化週間)の効きも入る。 */
    public synchronized Training.Trainer trainerFor(String pro, long now) {
        Profile p = profiles.get(pro);
        Training.Trainer t = new Training.Trainer();
        t.name = name(pro);
        int eff = p == null ? 0 : p.stats.getOrDefault("efficiency", 0);
        int rank = p == null ? 1 : p.rank;
        t.skill = Math.max(1, Math.min(5, (int) Math.round(1 + 0.5 * (rank - 1) + 2.0 * eff / 100.0 + skillSum(p, "tskill"))));
        t.mul *= 1.0 + skillSum(p, "gain");
        t.fatigueMul = Math.max(0.3, 1.0 + skillSum(p, "fat")); t.injuryMul = Math.max(0.2, 1.0 + skillSum(p, "inj"));
        t.critAdd = skillSum(p, "crit"); t.spMul = 1.0 + skillSum(p, "sp"); t.lateMul = 1.0 + skillSum(p, "late"); t.earlyMul = 1.0 + skillSum(p, "early"); t.restAdd = (int) Math.round(skillSum(p, "rest"));
        if (data.fac != null) t.mul *= JobFacility.trainerGainMul(data.fac.level(pro, Job.TRAINER));
        if (data.fair != null && now > 0) t.mul *= data.fair.trainGainMul(now);
        return t;
    }

    /** 調教師の作業の経験値(1日の上限あり)。 */
    public void trainerActed(String pro, long now) { addXp(pro, TradeSettings.l("job.xp.trainerAct"), now); }

    /** 精算のとき: 賞金の分け前を引いた支払いに作り直す(rep.payments を置き換える)。 */
    public void splitInPlace(List<Settlement.Payment> pays, long now) {
        if (pays == null || pays.isEmpty()) return;
        try {
            List<Settlement.Payment> out = splitPayments(new ArrayList<>(pays), now);
            pays.clear(); pays.addAll(out);
        } catch (RuntimeException ex) { System.err.println("[keiba] 調教師の分け前の計算に失敗: " + ex); }
    }

    /** 精算のとき: 騎手に騎乗料を払う。order は着順どおりの馬ID。3着以内は追加の経験値。 */
    public void settleRides(RaceInstance inst, List<String> order, long now) {
        if (inst == null) return;
        for (RaceInstance.Entry e : inst.entries) {
            try { recordResult(e, order == null ? -1 : order.indexOf(e.horseId), now); } catch (RuntimeException ex) { System.err.println("[keiba] ジョブの戦績の記録に失敗: " + ex); }
            if (e.jockeyUuid.isEmpty()) continue;
            try {
                int pos = order == null ? -1 : order.indexOf(e.horseId);
                payRide(e.jockeyUuid, e.jockeyFee, pos >= 0 && pos < 3, now);
            } catch (RuntimeException ex) { System.err.println("[keiba] 騎乗料の支払いに失敗: " + ex); }
            e.jockeyUuid = ""; e.jockeyFee = 0;
        }
    }

    /** 戦績: 騎乗した騎手と、その馬を預かっている調教師に、出走・勝ち・3着内を数える。 */
    private synchronized void recordResult(RaceInstance.Entry e, int pos, long now) {
        load();
        boolean ch = false;
        if (!e.jockeyUuid.isEmpty()) {
            Profile p = profiles.get(e.jockeyUuid);
            if (p != null && p.job == Job.JOCKEY) { p.rides++; if (pos == 0) p.rideWins++; if (pos >= 0 && pos < 3) p.rideTop3++; ch = true; }
        }
        Contract t = liveContract(e.horseId, CType.TRAINER);
        if (t != null && t.state == CState.ACTIVE) {
            Profile p = profiles.get(t.pro);
            if (p != null && p.job == Job.TRAINER) { p.trainRuns++; if (pos == 0) p.trainWins++; ch = true; }
        }
        if (ch) save();
    }

    /** リーディング: 騎手=勝ち数の多い順(同じなら騎乗数が少ない順)、調教師=預かった馬の勝ち数順。上位 n 人。 */
    public synchronized List<Map<String, Object>> leaders(Job job, int n) {
        load();
        List<Profile> l = new ArrayList<>();
        for (Profile p : profiles.values()) if (p.job == job && (job == Job.JOCKEY ? p.rides : p.trainRuns) > 0) l.add(p);
        l.sort((a, b) -> {
            long wa = job == Job.JOCKEY ? a.rideWins : a.trainWins, wb = job == Job.JOCKEY ? b.rideWins : b.trainWins;
            if (wa != wb) return Long.compare(wb, wa);
            long ra = job == Job.JOCKEY ? a.rides : a.trainRuns, rb = job == Job.JOCKEY ? b.rides : b.trainRuns;
            return Long.compare(ra, rb);
        });
        List<Map<String, Object>> out = new ArrayList<>();
        for (Profile p : l) {
            if (out.size() >= n) break;
            long runs = job == Job.JOCKEY ? p.rides : p.trainRuns, wins = job == Job.JOCKEY ? p.rideWins : p.trainWins;
            out.add(Json.map("rank", (long) (out.size() + 1), "uuid", p.uuid, "name", name(p.uuid), "jobRank", (long) p.rank, "runs", runs, "wins", wins,
                    "top3", job == Job.JOCKEY ? p.rideTop3 : 0L, "winRate", runs == 0 ? 0.0 : Math.round(wins * 1000.0 / runs) / 10.0));
        }
        return out;
    }

    // ------------------------------------------------------------------ 一覧(画面用)

    public synchronized List<Map<String, Object>> directory(Job job) {
        load();
        List<Map<String, Object>> l = new ArrayList<>();
        for (Profile p : profiles.values()) {
            if (p.job != job) continue;
            Map<String, Object> m = publicView(p);
            l.add(m);
        }
        l.sort(Comparator.comparingInt((Map<String, Object> m) -> -Json.i(m, "rank", 0)).thenComparing(m -> Json.str(m, "name", "")));
        return l;
    }

    public synchronized Map<String, Object> publicView(Profile p) {
        Map<String, Object> st = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : p.stats.entrySet()) st.put(e.getKey(), (long) e.getValue());
        return Json.map("uuid", p.uuid, "name", name(p.uuid), "job", p.job == null ? "" : p.job.name(), "label", p.job == null ? "" : p.job.label, "rank", (long) p.rank,
                "rankName", RANK_NAME[p.rank], "stats", st, "rating", Math.round(rating(p) * 10) / 10.0, "rideFee", p.rideFee, "shareWish", (long) p.shareWish, "accepting", p.accepting,
                "held", (long) heldTotal(p.uuid), "cap", (long) trainerCapOf(p.uuid, p.rank), "totalWork", p.totalWork,
                "rides", p.rides, "rideWins", p.rideWins, "rideTop3", p.rideTop3, "trainRuns", p.trainRuns, "trainWins", p.trainWins, "rep", p.rep);
    }

    public synchronized Map<String, Object> myView(String uuid, long now) {
        load();
        Profile p = profiles.get(uuid);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", enabled());
        List<Object> jobs = new ArrayList<>();
        for (Job j : Job.values()) jobs.add(Json.map("id", j.name(), "label", j.label, "desc", j.desc, "count", (long) directory(j).size()));
        m.put("jobs", jobs);
        m.put("joinFee", TradeSettings.l("job.joinFee"));
        // メインは馬主(ずっと)、サブがジョブ。ジョブチェンジは1日の回数に限りがある
        long cmax = TradeSettings.l("job.changeDayMax"), cused = p != null && p.changeDay == dayKey(now) ? p.changeCount : 0;
        m.put("main", "馬主"); m.put("changeMax", cmax); m.put("changeLeft", Math.max(0, cmax - cused)); m.put("resetHour", TradeSettings.l("job.dayResetHour"));
        if (p == null || p.job == null) { m.put("job", ""); m.put("remembered", p == null ? new ArrayList<Object>() : p.rememberedView()); return m; }
        Map<String, Object> me = new LinkedHashMap<>(publicView(p));
        me.put("xp", p.xp); me.put("nextXp", p.rank >= MAX_RANK ? 0 : xpFor(p.rank + 1)); me.put("prevXp", xpFor(p.rank)); me.put("points", (long) p.points);
        me.put("cap", (long) statCap(p.rank)); me.put("trainerCap", (long) trainerCapOf(p.uuid, p.rank));
        List<Object> sl = new ArrayList<>();
        for (String s : p.job.stats) sl.add(Json.map("id", s, "label", STAT_LABEL.getOrDefault(s, s), "value", (long) p.stats.getOrDefault(s, 0), "cost", specialCost(p.stats.getOrDefault(s, 0))));
        me.put("statList", sl);
        List<Object> ks = new ArrayList<>();
        for (SkillDef s : skillsOf(p.job)) {
            SkillDef rq = s.req.isEmpty() ? null : skill(s.req);
            ks.add(Json.map("id", s.id, "name", s.name, "desc", s.desc, "minRank", (long) s.minRank, "cost", (long) s.cost, "have", p.skills.contains(s.id),
                    "req", s.req, "reqName", rq == null ? "" : rq.name, "locked", !s.req.isEmpty() && !p.skills.contains(s.req)));
        }
        me.put("skillResetFee", TradeSettings.l("job.skill.resetFee"));
        me.put("skillList", ks);
        List<Object> il = new ArrayList<>();
        for (ItemDef i : itemsOf(p.job)) il.add(Json.map("mc", i.mc, "name", ItemNames.ja(i.mc), "stat", STAT_LABEL.getOrDefault(i.stat, i.stat), "gain", (long) i.gain, "minRank", (long) i.minRank));
        me.put("itemList", il);
        long cd = TradeSettings.l("job.sp.cooldownMin") * 60_000L;
        me.put("specialWaitMin", p.lastSpecialMs > 0 && now - p.lastSpecialMs < cd ? (cd - (now - p.lastSpecialMs) + 59_999) / 60_000 : 0L);
        me.put("itemLeft", Math.max(0, TradeSettings.l("job.item.dayMax") - (p.itemDay == dayKey(now) ? p.itemCount : 0)));
        me.put("shareMin", TradeSettings.l("job.share.min")); me.put("shareMax", TradeSettings.l("job.share.max")); me.put("feeMax", TradeSettings.l("job.jockey.feeMax"));
        if (p.job == Job.VET) me.put("vetFee", vetFee(p.rank));
        m.put("job", p.job.name()); m.put("me", me);
        return m;
    }

    public synchronized Map<String, Object> contractView(Contract c, String viewer) {
        Horse h = data.horse(c.horseId);
        return Json.map("id", c.id, "type", c.type.name(), "typeLabel", c.type == CType.TRAINER ? "調教" : "主戦騎手", "state", c.state.name(), "owner", c.owner, "ownerName", name(c.owner),
                "pro", c.pro, "proName", name(c.pro), "horseId", c.horseId, "horse", h == null ? c.horseId : h.name, "value", c.value,
                "valueText", c.type == CType.TRAINER ? (c.value / 100.0) + "%" : Money.fmt(c.value) + "/レース", "pendingValue", c.pendingValue,
                "pendingText", c.pendingValue <= 0 ? "" : c.type == CType.TRAINER ? (c.pendingValue / 100.0) + "%" : Money.fmt(c.pendingValue) + "/レース", "pendingBy", c.pendingBy,
                "proposedBy", c.proposedBy, "mine", viewer.equals(c.owner) ? "owner" : "pro",
                "canAccept", (c.state == CState.PENDING && !c.proposedBy.equals(viewer)) || (c.state == CState.ACTIVE && c.pendingValue > 0 && !c.pendingBy.equals(viewer)),
                "autoGrades", new ArrayList<Object>(c.autoGrades), "endReason", c.endReason, "createdMs", c.createdMs);
    }
}
