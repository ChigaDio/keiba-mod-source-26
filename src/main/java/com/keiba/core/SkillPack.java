package com.keiba.core;

import com.keiba.core.Skill.Effect;
import com.keiba.core.Skill.EffectType;
import com.keiba.core.Skill.Rarity;
import com.keiba.core.Skill.TargetKind;

/**
 * 追加の標準スキル(SkillLibrary の基本36種に加える)。距離・馬場・天候・脚質・位置取り・回復・コーナー/坂・混戦・精神・終盤・固有。
 *
 * 作り方の約束(脚質バランスを崩さないため):
 *  - 効果の大きさは基本スキルと同じ範囲(通常: 速度+0.10〜0.25 / 加速+0.15〜0.30 / 回復1〜2%、レア: 速度+0.3〜0.4 / 回復4〜5%)。
 *  - 脚質専用スキルは4脚質に同じ数(6つずつ・通常4+レア2)。
 *  - 距離別も4区分に同じ数(3つずつ)。
 */
final class SkillPack {
    private SkillPack() {}

    private static final Rarity N = Rarity.NORMAL, R = Rarity.RARE, U = Rarity.UNIQUE;

    private static void d(SkillLibrary lib, String id, String name, Rarity r, int cost, String pre, String cond,
                          double ws, double we, String desc, Effect... effs) {
        Skill s = new Skill();
        s.id = id; s.name = name; s.rarity = r; s.cost = cost;
        s.precondition = pre; s.condition = cond;
        s.windowStart = ws; s.windowEnd = we; s.description = desc;
        for (Effect e : effs) s.effects.add(e);
        lib.register(s);
    }

    private static Effect speed(double v, double dur) { return new Effect(EffectType.TARGET_SPEED, v, dur); }
    private static Effect accel(double v, double dur) { return new Effect(EffectType.ACCEL, v, dur); }
    private static Effect heal(double v) { return new Effect(EffectType.HP_RECOVER, v, 0); }
    private static Effect lane(double v, double dur) { return new Effect(EffectType.LANE_SPEED, v, dur); }
    private static Effect buff(double v, double dur) { return new Effect(EffectType.STAT_BUFF, v, dur); }
    private static Effect slowAhead(double v, double dur, double range) { return new Effect(EffectType.SPEED_DEBUFF, v, dur).to(TargetKind.AHEAD_RANGE, range, 0); }
    private static Effect slowBehind(double v, double dur, double range) { return new Effect(EffectType.SPEED_DEBUFF, v, dur).to(TargetKind.BEHIND_RANGE, range, 0); }

    static void register(SkillLibrary lib) {
        // ================================================================ スタート・序盤
        d(lib, "early_foot", "先行力", N, 110, "", "phase==0 && order_rate>=50", 0, 0.12, "序盤、出足よく前へ。", accel(0.25, 2.0));
        d(lib, "gate_dash_pro", "ロケットスタートの達人", R, 220, "", "phase==0", 0, 0.01, "スタート直後に大きく加速する。", accel(0.7, 2.5));
        d(lib, "cool_gate", "ゲートで落ち着く", N, 100, "", "phase==0", 0, 0.01, "ゲートで気負わず、出遅れにくい。", new Effect(EffectType.START_DELAY, 0.7, 0), heal(0.005));
        d(lib, "first_corner_pos", "1角の位置取り", N, 110, "", "corner==1 && phase<=1 && order_rate>=40", 0.05, 0.3, "最初のコーナーで良い位置を取る。", speed(0.15, 2.0));

        // ================================================================ 距離別(4区分×3)
        d(lib, "sprint_ace", "短距離の鬼", N, 110, "", "distance_type==SPRINT && phase>=1", 0.17, 0.9, "短距離戦で速度が上がる。", speed(0.15, 3.0));
        d(lib, "sprint_burst", "電撃の脚", N, 120, "", "distance_type==SPRINT && phase>=2", 0.67, 0.95, "短距離戦の終盤に加速。", accel(0.25, 2.5));
        d(lib, "sprint_king", "スプリントの王", R, 240, "", "distance_type==SPRINT && phase>=2 && order_rate<=60", 0.67, 0.95, "短距離戦の終盤に爆発的に伸びる。", speed(0.35, 3.0), accel(0.2, 3.0));
        d(lib, "mile_master", "マイルの覇者", N, 110, "", "distance_type==MILE && phase>=1", 0.17, 0.9, "マイル戦で速度が上がる。", speed(0.15, 3.0));
        d(lib, "mile_balance", "マイルの駆け引き", N, 120, "", "distance_type==MILE && phase==1", 0.17, 0.65, "マイル戦の中盤、息を入れて仕掛けに備える。", heal(0.015), accel(0.1, 2.0));
        d(lib, "mile_king", "マイルの王", R, 240, "", "distance_type==MILE && phase>=2 && is_last_straight", 0.67, 0.95, "マイル戦の最終直線で鋭く伸びる。", speed(0.35, 3.0), accel(0.2, 3.0));
        d(lib, "middle_master", "中距離の名手", N, 110, "", "distance_type==MIDDLE && phase>=1", 0.17, 0.9, "中距離戦で速度が上がる。", speed(0.15, 3.0));
        d(lib, "middle_flow", "流れに乗る", N, 120, "", "distance_type==MIDDLE && phase==1 && !is_kakari", 0.17, 0.65, "中距離戦の中盤、ペースに乗ってスタミナを温存。", heal(0.015), speed(0.08, 3.0));
        d(lib, "middle_king", "中距離の王", R, 240, "", "distance_type==MIDDLE && phase>=2 && order_rate<=60", 0.67, 0.95, "中距離戦の終盤、力強く伸びる。", speed(0.35, 3.5), accel(0.2, 3.0));
        d(lib, "long_master", "長距離の名手", N, 110, "", "distance_type==LONG && phase>=1", 0.17, 0.9, "長距離戦で速度が上がる。", speed(0.15, 3.0));
        d(lib, "long_stamina", "無尽蔵のスタミナ", N, 130, "", "distance_type==LONG && phase==1 && hp_rate<=90", 0.17, 0.65, "長距離戦の中盤、HPを多めに回復。", heal(0.025));
        d(lib, "long_king", "ステイヤーの王", R, 250, "", "distance_type==LONG && phase>=2", 0.67, 0.95, "長距離戦の終盤、粘り強く伸び続ける。", speed(0.3, 4.5), heal(0.04));

        // ================================================================ 馬場・天候
        d(lib, "turf_lover", "芝巧者", N, 100, "", "surface==TURF && phase>=1", 0.17, 0.9, "芝で速度が上がる。", speed(0.12, 3.0));
        d(lib, "dirt_lover", "ダート巧者", N, 100, "", "surface==DIRT && phase>=1", 0.17, 0.9, "ダートで速度が上がる。", speed(0.12, 3.0));
        d(lib, "turf_kick", "芝の瞬発力", R, 220, "", "surface==TURF && phase>=2 && is_last_straight", 0.67, 0.95, "芝の最終直線で鋭く加速。", accel(0.4, 3.0), speed(0.15, 3.0));
        d(lib, "dirt_power", "ダートのパワー", R, 220, "", "surface==DIRT && phase>=2 && is_last_straight", 0.67, 0.95, "ダートの最終直線で力強く加速。", accel(0.4, 3.0), speed(0.15, 3.0));
        d(lib, "rain_master", "雨の名手", N, 110, "", "weather==RAIN && phase>=1", 0.17, 0.9, "雨の中で速度が上がる。", speed(0.15, 3.0));
        d(lib, "snow_runner", "雪の走者", N, 110, "", "weather==SNOW && phase>=1", 0.17, 0.9, "雪の中でもひるまず走る。", speed(0.15, 3.0));
        d(lib, "sunny_runner", "晴れ男", N, 100, "", "weather==SUNNY && phase>=1", 0.17, 0.9, "晴れた日に気分よく走る。", speed(0.1, 3.0), heal(0.005));
        d(lib, "cloud_calm", "曇り空の集中", N, 100, "", "weather==CLOUDY && phase>=2", 0.67, 0.95, "曇りの日の終盤に集中する。", buff(0.03, 4.0));
        d(lib, "wet_ground", "道悪巧者", N, 120, "", "ground>=1 && phase>=1", 0.17, 0.9, "渋った馬場でも速度が落ちにくい。", speed(0.15, 3.0));
        d(lib, "heavy_fighter", "不良馬場の鬼", R, 240, "", "ground>=2 && phase>=2", 0.6, 0.95, "重い馬場の終盤に粘り強く伸びる。", speed(0.3, 4.0), heal(0.04));
        d(lib, "firm_ground", "良馬場の切れ", N, 110, "", "ground==GOOD && phase>=2 && is_last_straight", 0.67, 0.95, "良馬場の最終直線で切れ味を発揮。", accel(0.2, 3.0));

        // ================================================================ 脚質別(各6つ: 通常4+レア2)
        d(lib, "nige_lead", "逃げの極意", N, 120, "running_style==NIGE", "phase==1 && order==1", 0.17, 0.65, "逃げ馬が先頭を守って中盤を運ぶ。", speed(0.12, 3.0), heal(0.01));
        d(lib, "nige_pace", "ペースメーカー", N, 120, "running_style==NIGE", "phase>=1 && order==1", 0.17, 0.8, "自分のペースで後続を引き離す。", speed(0.18, 3.0));
        d(lib, "nige_corner", "逃げのコーナーワーク", N, 110, "running_style==NIGE", "corner>=1 && order<=2", 0.2, 0.85, "逃げ馬がコーナーで加速して差を保つ。", accel(0.2, 3.0));
        d(lib, "nige_last", "逃げ切りへの執念", N, 130, "running_style==NIGE", "phase>=3 && order<=3", 0.83, 0.98, "逃げ馬が最後に粘り込む。", speed(0.2, 3.0), heal(0.01));
        d(lib, "nige_solo", "独走", R, 240, "running_style==NIGE", "phase>=1 && order==1 && behind_gap>=8", 0.2, 0.85, "後続に差をつけたまま、さらに突き放す。", speed(0.35, 3.5), heal(0.03));
        d(lib, "nige_escape", "大逃げ", R, 250, "running_style==NIGE", "phase==1 && order==1", 0.17, 0.6, "中盤に大きく飛ばして後続を置き去りにする。", speed(0.4, 3.0), slowBehind(0.08, 3.0, 20));

        d(lib, "senko_stalk", "好位で運ぶ", N, 120, "running_style==SENKO", "phase==1 && order_rate>=20 && order_rate<=50", 0.17, 0.65, "先行馬が好位で脚をためる。", heal(0.015), speed(0.08, 3.0));
        d(lib, "senko_kick", "先行の押し切り", N, 120, "running_style==SENKO", "phase>=2 && is_last_straight && order_rate<=45", 0.67, 0.95, "先行馬が最終直線で押し切る。", accel(0.2, 3.0), speed(0.1, 3.0));
        d(lib, "senko_inner", "ロスのない運び", N, 110, "running_style==SENKO", "corner>=2 && lane<=1", 0.3, 0.85, "先行馬が内を回って距離を節約する。", speed(0.15, 3.0));
        d(lib, "senko_press", "プレッシャー", N, 140, "running_style==SENKO", "phase>=1 && order_rate<=30", 0.2, 0.9, "先行馬が前の馬に圧をかける。", slowAhead(0.1, 3.0, 15), speed(0.08, 3.0));
        d(lib, "senko_burst", "先行の抜け出し", R, 240, "running_style==SENKO", "phase>=2 && is_last_straight && order_rate<=35", 0.7, 0.95, "先行馬が先頭に立って一気に抜け出す。", speed(0.35, 3.5), accel(0.2, 3.0));
        d(lib, "senko_grit", "勝負根性", R, 250, "running_style==SENKO", "phase>=3 && hp_rate<=25 && order_rate<=40", 0.83, 0.98, "先行馬がゴール前で粘り腰を見せる。", speed(0.3, 3.0), heal(0.04));

        d(lib, "sashi_wait", "じっくり待機", N, 120, "running_style==SASHI", "phase==1 && order_rate>=40", 0.17, 0.65, "差し馬が中団で脚をためる。", heal(0.02));
        d(lib, "sashi_kick", "差しの切れ", N, 120, "running_style==SASHI", "phase>=2 && is_last_straight && order_rate>=30", 0.67, 0.95, "差し馬が最終直線で切れる脚を使う。", accel(0.25, 3.0));
        d(lib, "sashi_outside", "大外ぶん回し", N, 110, "running_style==SASHI", "phase>=2 && lane>=3", 0.65, 0.95, "差し馬が外から勢いよく伸びる。", lane(0.1, 3.0), speed(0.12, 3.0));
        d(lib, "sashi_corner", "コーナーで進出", N, 120, "running_style==SASHI", "corner>=3 && order_rate>=30", 0.5, 0.85, "差し馬がコーナーで順位を上げる。", accel(0.15, 3.0), speed(0.1, 3.0));
        d(lib, "sashi_flash", "差しの鬼脚", R, 250, "running_style==SASHI", "phase>=2 && is_last_straight && order_rate>=40", 0.67, 0.95, "差し馬が中団から鬼のような脚で差す。", speed(0.4, 3.5), accel(0.2, 3.0));
        d(lib, "sashi_pierce", "馬群を割る", R, 220, "running_style==SASHI", "phase>=2 && is_blocked", 0.6, 0.95, "差し馬が馬群を割って突き抜ける。", lane(0.2, 3.0), speed(0.3, 3.0));

        d(lib, "oikomi_wait", "最後方で我慢", N, 120, "running_style==OIKOMI", "phase<=1 && order_rate>=70", 0.1, 0.6, "追込馬が最後方で力をためる。", heal(0.02));
        d(lib, "oikomi_kick", "追込の末脚", N, 120, "running_style==OIKOMI", "phase>=2 && is_last_straight && order_rate>=50", 0.67, 0.95, "追込馬が最終直線で追い込む。", accel(0.3, 3.0));
        d(lib, "oikomi_long", "早めのまくり", N, 130, "running_style==OIKOMI", "phase==2 && order_rate>=60", 0.6, 0.82, "追込馬が3〜4コーナーでまくり上げる。", speed(0.2, 4.0));
        d(lib, "oikomi_outside", "大外一気", N, 110, "running_style==OIKOMI", "phase>=2 && lane>=3 && order_rate>=50", 0.67, 0.95, "追込馬が大外から一気に伸びる。", lane(0.1, 3.0), accel(0.2, 3.0));
        d(lib, "oikomi_sweep", "全頭ごぼう抜き", R, 260, "running_style==OIKOMI", "phase>=2 && is_last_straight && order_rate>=60", 0.7, 0.95, "追込馬が後方から全頭をごぼう抜きにする。", speed(0.45, 3.5), accel(0.25, 3.0));
        d(lib, "oikomi_final", "ゴール前の大追い込み", R, 250, "running_style==OIKOMI", "phase>=3 && order_rate>=40", 0.83, 0.98, "追込馬がゴール前で猛烈に追い込む。", speed(0.4, 3.0));

        // 基本スキルは逃げ専用が2つ・他が1つずつなので、他の3脚質に1つずつ足して8つずつにそろえる
        d(lib, "senko_move", "先行の早仕掛け", N, 120, "running_style==SENKO", "phase==2 && order_rate<=40", 0.6, 0.85, "先行馬が3〜4コーナーで動いて前を捉えにいく。", speed(0.15, 3.0));
        d(lib, "sashi_move", "差しの早仕掛け", N, 120, "running_style==SASHI", "phase==2 && order_rate>=40", 0.6, 0.85, "差し馬が3〜4コーナーで動いて前に迫る。", speed(0.15, 3.0));
        d(lib, "oikomi_move", "追込の早仕掛け", N, 120, "running_style==OIKOMI", "phase==2 && order_rate>=60", 0.6, 0.85, "追込馬が3〜4コーナーで動いて前に迫る。", accel(0.2, 3.0));

        // ================================================================ 位置取り・展開(脚質を問わない)
        d(lib, "chase_front", "前を追う", N, 110, "", "phase>=1 && front_gap<=10 && order_rate>=30", 0.2, 0.9, "前の馬が近いとき、追いかけて速度を上げる。", speed(0.12, 3.0));
        d(lib, "overtake_ace", "追い抜きの名手", N, 120, "", "is_overtaking==1 && phase>=1", 0.2, 0.95, "前の馬を抜く瞬間に加速。", accel(0.25, 2.0));
        d(lib, "defender", "先頭死守", N, 130, "", "phase>=3 && order==1", 0.83, 0.98, "先頭でゴールに向かうとき、粘り込む。", speed(0.2, 3.0), heal(0.01));
        d(lib, "back_marker", "後方一気", N, 120, "", "phase>=2 && order_rate>=80", 0.67, 0.95, "後方の馬が終盤にまとめて動く。", accel(0.25, 3.0));
        d(lib, "mid_runner", "中団の安定", N, 100, "", "phase==1 && order_rate>=40 && order_rate<=70", 0.17, 0.65, "中団で安定して脚を使わず運ぶ。", heal(0.015));
        d(lib, "shadow_step", "影のように", N, 150, "", "phase>=2 && behind_gap<=5", 0.6, 0.95, "背後に迫る馬の速度を鈍らせる。", slowBehind(0.1, 3.0, 12));
        d(lib, "mind_game", "駆け引き上手", N, 150, "", "phase>=1 && order_rate<=50", 0.2, 0.9, "前の馬の加速を鈍らせる。", new Effect(EffectType.ACCEL_DEBUFF, 0.2, 4.0).to(TargetKind.NEAREST_AHEAD, 0, 2));
        d(lib, "chill_gaze", "凍てつく視線", R, 260, "", "phase>=2 && order_rate<=40", 0.67, 0.95, "周囲の馬の速度を鈍らせる。", speed(0.1, 3.0), new Effect(EffectType.SPEED_DEBUFF, 0.15, 3.0).to(TargetKind.ALL_OTHERS, 0, 0));
        d(lib, "pace_disturb", "ペース攪乱", N, 150, "", "phase==1 && order_rate<=35", 0.17, 0.65, "後続を惑わしてペースを乱す。", slowBehind(0.08, 4.0, 20));
        d(lib, "wall_breaker", "壁を破る", N, 130, "", "phase>=2 && is_blocked", 0.6, 0.95, "前が詰まったときに強引に進路を作る。", lane(0.15, 3.0), accel(0.15, 2.0));

        // ================================================================ 回復・スタミナ
        d(lib, "stamina_save", "省エネ走法", N, 110, "", "phase==1 && order_rate>=30", 0.17, 0.65, "中盤、無駄なく走ってHPを温存。", heal(0.012));
        d(lib, "straight_recover", "直線で一息", N, 130, "", "phase==1 && is_straight==1 && hp_rate<=85", 0.17, 0.65, "向こう正面でHPを回復する。", heal(0.016));
        d(lib, "iron_lung", "鉄の肺", R, 250, "", "phase==2 && hp_rate<=60", 0.6, 0.85, "勝負どころでHPを大きく回復。", heal(0.05));
        d(lib, "endurance", "不屈の持久力", N, 140, "", "phase>=2 && hp_rate<=35", 0.67, 0.95, "終盤のHPが少ないとき、踏ん張る。", heal(0.03));
        d(lib, "recover_down", "下りで息を入れる", N, 120, "", "down_slope==1 && hp_rate<=90", 0.1, 0.8, "下り坂でHPを回復する。", heal(0.018));
        d(lib, "heart_of_steel", "鋼の心臓", R, 260, "", "phase>=2 && hp_rate<=30", 0.67, 0.95, "苦しい場面でもう一度力を出す。", heal(0.05), speed(0.12, 3.0));

        // ================================================================ コーナー・坂・進路
        d(lib, "downhill_run", "下りの加速", N, 110, "", "down_slope==1 && phase>=1", 0.1, 0.9, "下り坂で加速する。", accel(0.25, 2.5));
        d(lib, "uphill_power", "上りのパワー", N, 110, "", "up_slope==1 && phase>=1", 0.1, 0.95, "上り坂でも速度が落ちにくい。", speed(0.12, 3.0));
        d(lib, "slope_master", "坂の王者", R, 230, "", "up_slope==1 && phase>=2", 0.67, 0.97, "ゴール前の坂で大きく伸びる。", speed(0.3, 3.0), accel(0.25, 2.5));
        d(lib, "inner_corner", "内ラチ沿い", N, 110, "", "corner>=1 && lane<=1", 0.2, 0.9, "内を回ってロスなく走る。", speed(0.12, 3.0));
        d(lib, "corner_master", "コーナーの魔術師", R, 230, "", "corner>=3 && phase>=2", 0.55, 0.85, "3〜4コーナーで一気に位置を上げる。", speed(0.3, 3.0), lane(0.1, 3.0));
        d(lib, "line_change", "進路取りの巧さ", N, 110, "", "phase>=2 && is_blocked", 0.6, 0.95, "前が壁になったとき、すばやく進路を変える。", lane(0.2, 3.0));
        d(lib, "straight_kick", "直線一気", N, 120, "", "is_last_straight && phase>=2 && order_rate>=30", 0.67, 0.95, "最終直線で一気に伸びる。", speed(0.15, 3.0), accel(0.1, 3.0));

        // ================================================================ 精神・状況
        d(lib, "kakari_control", "折り合い上手", N, 120, "", "is_kakari", 0.0, 0.8, "かかっても自分で立て直す。", new Effect(EffectType.CALM, 1, 0), heal(0.01));
        d(lib, "nerves_of_steel", "動じない心", N, 110, "", "phase==0", 0, 0.12, "序盤から落ち着いて運べる。", heal(0.008), speed(0.05, 3.0));
        d(lib, "big_game", "大舞台に強い", N, 130, "", "field_size>=14 && phase>=2", 0.67, 0.95, "多頭数のレースの終盤に力を出す。", buff(0.03, 4.0), speed(0.08, 3.0));
        d(lib, "small_field", "少頭数巧者", N, 110, "", "field_size<=10 && phase>=2", 0.67, 0.95, "少頭数のレースの終盤に脚を伸ばす。", speed(0.12, 3.0));
        d(lib, "crowd_fighter", "揉まれ強い", N, 120, "", "field_size>=12 && is_blocked", 0.2, 0.95, "混戦でもひるまず進路を探す。", lane(0.12, 3.0), speed(0.08, 3.0));
        d(lib, "fighter_spirit", "闘争心", N, 130, "", "phase>=2 && front_gap<=3 && order_rate>=20", 0.67, 0.95, "前の馬を射程に捉えると闘志が燃える。", buff(0.03, 3.0), accel(0.15, 3.0));
        d(lib, "late_bloomer", "終盤の目覚め", N, 120, "", "phase>=3", 0.83, 0.98, "ゴール前で眠っていた力を出す。", speed(0.12, 3.0));
        d(lib, "photo_finish", "写真判定の鬼", R, 250, "", "phase>=3 && order_rate<=30 && front_gap<=3", 0.88, 0.99, "ゴール前の競り合いで一歩抜ける。", speed(0.35, 2.5));
        d(lib, "goal_dash", "ゴールへの脱兎", N, 130, "", "phase>=3 && order_rate<=60", 0.88, 0.99, "ゴールを目指して最後に伸びる。", speed(0.18, 2.5));
        d(lib, "stable_runner", "堅実な走り", N, 100, "", "phase>=1 && hp_rate>=50", 0.2, 0.9, "安定した走りで速度を保つ。", speed(0.08, 4.0));

        // ================================================================ 固有スキル(確率判定なし・馬に1つ。重賞の強豪が持つ)
        d(lib, "u_comet", "固有: 彗星", U, 0, "", "phase>=2 && is_last_straight && order_rate>=40", 0.7, 0.95, "後方から彗星のように駆け抜ける。", speed(0.45, 4.0), accel(0.3, 4.0));
        d(lib, "u_emperor", "固有: 絶対王者", U, 0, "", "phase>=2 && order_rate<=20", 0.7, 0.95, "先頭集団から堂々と抜け出す。", speed(0.4, 4.0), heal(0.04), slowBehind(0.1, 4.0, 15));
        d(lib, "u_ironwall", "固有: 鉄壁の逃げ", U, 0, "running_style==NIGE", "phase>=2 && order==1", 0.67, 0.95, "逃げ馬が誰にも抜かせない。", speed(0.4, 5.0), heal(0.04));
        d(lib, "u_dragon", "固有: 昇り龍", U, 0, "running_style==SENKO", "phase>=2 && order_rate<=40", 0.67, 0.95, "先行馬が龍のように駆け上がる。", speed(0.4, 4.0), accel(0.25, 4.0));
        d(lib, "u_moonlight", "固有: 月光", U, 0, "running_style==SASHI", "phase>=2 && is_last_straight && order_rate>=30", 0.7, 0.95, "差し馬が月光のように静かに差し切る。", speed(0.42, 4.0), accel(0.25, 4.0));
        d(lib, "u_thunder", "固有: 雷鳴", U, 0, "running_style==OIKOMI", "phase>=2 && is_last_straight && order_rate>=50", 0.7, 0.95, "追込馬が雷鳴のように追い込む。", speed(0.5, 4.0), accel(0.3, 4.0));
        d(lib, "u_longrider", "固有: 天駆ける長距離", U, 0, "distance_type>=2", "phase>=2", 0.67, 0.95, "中長距離で天を駆けるように伸びる。", speed(0.4, 5.0), heal(0.05));
        d(lib, "u_sprinter", "固有: 疾風迅雷", U, 0, "distance_type<=1", "phase>=1", 0.2, 0.95, "短距離〜マイルで疾風のように駆ける。", speed(0.4, 4.0), accel(0.3, 4.0));
        d(lib, "u_rainmaker", "固有: 雨の女王", U, 0, "", "weather>=2 && phase>=2", 0.67, 0.95, "雨・雪の日に本領を発揮する。", speed(0.45, 4.0), accel(0.25, 4.0));
        d(lib, "u_underdog", "固有: 下剋上", U, 0, "", "phase>=2 && order_rate>=60", 0.7, 0.95, "人気薄の馬が一気に上位へ。", speed(0.45, 4.0), buff(0.04, 4.0));
    }
}
