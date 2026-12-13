package com.keiba.core;

import com.keiba.core.Skill.Effect;
import com.keiba.core.Skill.EffectType;
import com.keiba.core.Skill.Rarity;
import com.keiba.core.Skill.TargetKind;

import java.util.LinkedHashMap;
import java.util.Map;

/** スキルの登録簿。標準スキル(オリジナル)を内蔵し、管理画面のJSONで追加・上書きできる。 */
public final class SkillLibrary {
    private final Map<String, Skill> skills = new LinkedHashMap<>();

    public static SkillLibrary withDefaults() {
        SkillLibrary lib = new SkillLibrary();
        lib.registerDefaults();
        return lib;
    }

    public void register(Skill s) {
        s.validate();
        skills.put(s.id, s);
    }

    public Skill get(String id) { return skills.get(id); }
    public Iterable<Skill> all() { return skills.values(); }
    public int size() { return skills.size(); }
    public java.util.Set<String> ids() { return new java.util.LinkedHashSet<>(skills.keySet()); }
    public void remove(String id) { skills.remove(id); }

    // ---- 定義用の短縮ヘルパー ----
    private Skill def(String id, String name, Rarity r, int cost, String pre, String cond,
                      double ws, double we, double cd, String desc, Effect... effs) {
        Skill s = new Skill();
        s.id = id; s.name = name; s.rarity = r; s.cost = cost;
        s.precondition = pre; s.condition = cond;
        s.windowStart = ws; s.windowEnd = we; s.cooldownSec = cd; s.description = desc;
        for (Effect e : effs) s.effects.add(e);
        register(s);
        return s;
    }

    private static Effect speed(double v, double dur) { return new Effect(EffectType.TARGET_SPEED, v, dur); }
    private static Effect accel(double v, double dur) { return new Effect(EffectType.ACCEL, v, dur); }
    private static Effect heal(double v) { return new Effect(EffectType.HP_RECOVER, v, 0); }
    private static Effect lane(double v, double dur) { return new Effect(EffectType.LANE_SPEED, v, dur); }

    private void registerDefaults() {
        final Rarity N = Rarity.NORMAL, R = Rarity.RARE, U = Rarity.UNIQUE;

        // ---- スタート ----
        def("gate_sense", "ゲート巧者", N, 90, "", "phase==0", 0, 0.01, 0,
                "出遅れにくくなる。", new Effect(EffectType.START_DELAY, 0.6, 0));
        def("gate_master", "ゲートの達人", R, 180, "", "phase==0", 0, 0.01, 0,
                "出遅れをほぼ消す。", new Effect(EffectType.START_DELAY, 0.15, 0));
        def("dash_start", "ロケットスタート", N, 120, "", "phase==0", 0, 0.01, 0,
                "スタート直後に加速する。", accel(0.5, 2.0));

        // ---- 位置取り(序盤) ----
        def("lead_will", "先頭への意志", N, 110, "running_style==NIGE", "phase==0 && order>=2", 0, 0.12, 0,
                "逃げ馬が序盤に先頭を奪いに行く。", speed(0.25, 2.5));
        def("front_hold", "好位キープ", N, 100, "running_style==SENKO", "phase==0 && order_rate>=40", 0, 0.12, 0,
                "先行馬が序盤に好位へ。", speed(0.2, 2.0));
        def("mid_stalk", "中団追走", N, 100, "running_style==SASHI", "phase<=1 && order_rate<=50 && distance_rate>=0.1", 0.1, 0.5, 0,
                "差し馬が中団でじっと我慢する。", heal(0.015));
        def("rear_wait", "後方待機", N, 100, "running_style==OIKOMI", "phase<=1 && order_rate>=80", 0.1, 0.5, 0,
                "追込馬が後方でスタミナを温存する。", heal(0.02));

        // ---- 回復 ----
        def("breather", "息入れ", N, 130, "", "phase==1 && hp_rate<=85", 0.17, 0.65, 0,
                "中盤にHPを回復。", heal(0.015));
        def("breather_plus", "名手の息入れ", R, 240, "", "phase==1 && hp_rate<=80", 0.17, 0.65, 0,
                "中盤に多めにHPを回復。", heal(0.045));
        def("cooldown_corner", "コーナー回復", N, 140, "", "corner>=3 && phase==1 && hp_rate<=88", 0.2, 0.65, 0,
                "3〜4コーナーでHPを回復。", heal(0.016));
        def("second_wind", "底力", R, 260, "", "phase>=2 && hp_rate<=45", 0.67, 0.95, 0,
                "終盤でHPが減った時、踏ん張る。", heal(0.05), speed(0.1, 3.0));
        def("last_stand", "ゴール前の粘り", N, 130, "", "phase>=3 && hp_rate<=15", 0.83, 0.98, 0,
                "最後の最後にもうひと伸び。", speed(0.2, 3.0));

        // ---- 加速 ----
        def("kick", "末脚", N, 120, "", "phase>=2 && is_last_straight && order_rate>=40", 0.67, 0.95, 0,
                "最終直線で加速する。", accel(0.2, 3.0));
        def("kick_plus", "爆発的な末脚", R, 240, "", "phase>=2 && is_last_straight && order_rate>=50", 0.67, 0.95, 0,
                "最終直線で大きく加速する。", accel(0.4, 3.5), speed(0.15, 3.0));
        def("corner_acc", "コーナー加速", N, 120, "", "corner>=3 && order_rate>=30", 0.55, 0.85, 0,
                "3〜4コーナーで加速する。", accel(0.15, 3.0));
        def("slope_climber", "坂巧者", N, 110, "", "up_slope==1 && phase>=2", 0.67, 0.95, 0,
                "上り坂で失速しにくい。", accel(0.3, 2.0));

        // ---- 速度 ----
        def("straight_speed", "直線巧者", N, 110, "", "is_straight==1 && phase>=2", 0.67, 0.95, 0,
                "直線で速度が上がる。", speed(0.15, 3.0));
        def("corner_speed", "コーナー巧者", N, 110, "", "corner>=1 && phase>=1", 0.2, 0.85, 0,
                "コーナーで速度が上がる。", speed(0.15, 3.0));
        def("long_kick", "ロングスパート", R, 230, "", "phase==2 && order_rate<=60", 0.67, 0.83, 0,
                "早めに仕掛ける。", speed(0.35, 4.0));
        def("final_rush", "ゴールへの猛進", R, 250, "", "phase>=3 && order_rate<=50", 0.83, 0.98, 0,
                "ラストスパートで速度を上げる。", speed(0.35, 3.0));
        def("fast_runner", "快速", N, 100, "", "phase==1", 0.17, 0.6, 0,
                "中盤に速度が上がる。", speed(0.12, 4.0));

        // ---- 進路 ----
        def("inside_slip", "内突き", N, 110, "", "phase>=2 && lane<=2 && is_blocked", 0.6, 0.95, 0,
                "混戦の内側を縫って伸びる。", lane(0.1, 3.0), speed(0.1, 2.5));
        def("outside_run", "外差し", N, 110, "", "phase>=2 && lane>=3 && order_rate>=40", 0.65, 0.95, 0,
                "外から一気に差す。", lane(0.1, 3.0), accel(0.15, 3.0));
        def("slip_through", "すり抜け", R, 200, "", "phase>=2 && is_blocked", 0.6, 0.95, 0,
                "前が壁になった時に進路を開く。", lane(0.2, 3.0), speed(0.2, 2.0));

        // ---- 冷静・精神 ----
        def("calm_mind", "冷静沈着", N, 120, "", "is_kakari", 0.0, 0.7, 0,
                "かかり状態から立て直す。", new Effect(EffectType.CALM, 1, 0));
        def("steady", "安定した折り合い", N, 100, "", "phase<=1 && !is_kakari", 0.0, 0.5, 0,
                "ゆったり走れてHPを温存。", heal(0.01));
        def("focus", "集中力", N, 120, "", "phase>=2", 0.67, 0.9, 0,
                "終盤、全能力が少し上がる。", new Effect(EffectType.STAT_BUFF, 0.03, 4.0));

        // ---- デバフ(対他馬) ----
        def("pressure", "威圧", N, 160, "", "phase>=1 && order_rate<=40", 0.2, 0.9, 0,
                "前にいる馬を威圧して速度を落とす。", speed(0.1, 3.0),
                new Effect(EffectType.SPEED_DEBUFF, 0.12, 4.0).to(TargetKind.AHEAD_RANGE, 20, 0));
        def("dazzle", "幻惑の走り", N, 160, "", "phase>=1 && order_rate>=30", 0.2, 0.9, 0,
                "前の馬を幻惑して加速を鈍らせる。",
                new Effect(EffectType.ACCEL_DEBUFF, 0.2, 4.0).to(TargetKind.NEAREST_AHEAD, 0, 2));
        def("heat_haze", "かげろう", R, 260, "", "phase>=2 && is_last_straight", 0.67, 0.95, 0,
                "最終直線で後続を惑わす。", speed(0.1, 3.0),
                new Effect(EffectType.SPEED_DEBUFF, 0.18, 3.0).to(TargetKind.BEHIND_RANGE, 15, 0));
        def("tail_pressure", "後方圧迫", N, 150, "running_style==NIGE", "phase>=1 && order==1", 0.17, 0.8, 0,
                "逃げ馬が後続のペースを乱す。",
                new Effect(EffectType.SPEED_DEBUFF, 0.08, 4.0).to(TargetKind.BEHIND_RANGE, 25, 0));

        // ---- 固有(確率判定なし。馬に1つ) ----
        def("u_flash", "固有: 閃光", U, 0, "", "phase>=2 && is_last_straight && order_rate<=70", 0.7, 0.95, 0,
                "最終直線で閃光のように伸びる。", speed(0.45, 4.0), accel(0.3, 4.0));
        def("u_phantom", "固有: 幻影", U, 0, "running_style==NIGE", "phase>=1 && order==1", 0.2, 0.8, 0,
                "逃げ切りを狙う独走力。", speed(0.3, 5.0), heal(0.04));
        def("u_tempest", "固有: 嵐の追い込み", U, 0, "running_style==OIKOMI", "phase>=2 && order_rate>=60", 0.67, 0.95, 0,
                "後方から嵐のように突き抜ける。", speed(0.5, 4.0), accel(0.25, 4.0));
        def("u_guardian", "固有: 王者の風格", U, 0, "running_style<=1", "phase>=2 && order_rate<=30", 0.7, 0.95, 0,
                "前で受けた馬が粘り込む。", speed(0.35, 4.0), heal(0.03),
                new Effect(EffectType.SPEED_DEBUFF, 0.1, 4.0).to(TargetKind.BEHIND_RANGE, 15, 0));
        def("u_steady_one", "固有: 不動の中団", U, 0, "running_style==SASHI", "phase>=2 && order_rate>=30", 0.7, 0.95, 0,
                "中団から確実に脚を使う。", speed(0.4, 4.0), accel(0.2, 4.0));

        // ---- 追加の標準スキル(距離・馬場・天候・脚質・位置取り・回復・コーナー・精神・固有など) ----
        SkillPack.register(this);
    }
}
