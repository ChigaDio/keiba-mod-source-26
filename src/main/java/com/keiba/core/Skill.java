package com.keiba.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * スキル定義。条件式(Expr) + 効果リスト + 発動確率(賢さ依存) + クールダウン。
 * すべてデータ駆動(JSON)で、管理画面から追加・編集できる。
 */
public final class Skill {

    public enum Rarity { NORMAL, RARE, UNIQUE }

    public enum EffectType {
        /** 目標速度 + value [m/s] */ TARGET_SPEED,
        /** 現在速度 + value [m/s](瞬間) */ CURRENT_SPEED,
        /** 加速度 + value [m/s^2] */ ACCEL,
        /** HP を最大HPの value 割(0.05=5%)回復 */ HP_RECOVER,
        /** 進路変更速度 + value [m/s] */ LANE_SPEED,
        /** 出遅れ時間を value 倍(スタート時のみ) */ START_DELAY,
        /** かかり解除 */ CALM,
        /** 対象の目標速度 - value [m/s] */ SPEED_DEBUFF,
        /** 対象の加速度 - value [m/s^2] */ ACCEL_DEBUFF,
        /** 全能力(5能力) + value 割(0.03=3%)。レース中のみ */ STAT_BUFF
    }

    public enum TargetKind {
        SELF, AHEAD_RANGE, BEHIND_RANGE, NEAREST_AHEAD, ALL_OTHERS
    }

    public static final class Effect {
        public EffectType type = EffectType.TARGET_SPEED;
        public double value;
        /** 持続秒数(基準)。実際は コース距離/1000 倍される。0 なら瞬間効果。 */
        public double durationSec;
        public TargetKind target = TargetKind.SELF;
        /** AHEAD_RANGE / BEHIND_RANGE の範囲[m] */
        public double range;
        /** NEAREST_AHEAD の頭数 */
        public int count;

        public Effect() {}

        public Effect(EffectType t, double v, double dur) {
            type = t; value = v; durationSec = dur;
        }

        public Effect to(TargetKind k, double range, int count) {
            this.target = k; this.range = range; this.count = count;
            return this;
        }

        public Map<String, Object> toMap() {
            return Json.map("type", type.name(), "value", value, "duration", durationSec,
                    "target", target.name(), "range", range, "count", count);
        }

        public static Effect fromMap(Map<String, Object> m) {
            Effect e = new Effect();
            e.type = Json.en(m, "type", EffectType.class, EffectType.TARGET_SPEED);
            e.value = Json.d(m, "value", 0);
            e.durationSec = Json.d(m, "duration", 0);
            e.target = Json.en(m, "target", TargetKind.class, TargetKind.SELF);
            e.range = Json.d(m, "range", 0);
            e.count = Json.i(m, "count", 0);
            return e;
        }
    }

    public String id;
    public String name;
    public String description = "";
    public Rarity rarity = Rarity.NORMAL;
    /** 習得に必要なスキルポイント */
    public int cost = 100;
    /** 事前条件(レース開始時に一度だけ評価。脚質などで有効/無効を決める) */
    public String precondition = "";
    /** 発動条件(区間内で毎フレーム評価) */
    public String condition = "";
    /** 発動判定区間(コース全体に対する割合) */
    public double windowStart = 0.0;
    public double windowEnd = 1.0;
    public double cooldownSec = 0;
    public List<Effect> effects = new ArrayList<>();

    private transient Expr preExpr, condExpr;

    public Expr pre() {
        if (preExpr == null) preExpr = Expr.compile(precondition);
        return preExpr;
    }

    public Expr cond() {
        if (condExpr == null) condExpr = Expr.compile(condition);
        return condExpr;
    }

    public boolean isUnique() { return rarity == Rarity.UNIQUE; }

    /** 属性(効果の種類)ごとのアイコン名。web/icons.css・タブレットの PixelIcons と同じ名前。最初の効果で決まる。 */
    public String iconKind() {
        if (effects.isEmpty()) return "sk_stat";
        for (Effect e : effects) if (e.type == EffectType.SPEED_DEBUFF || e.type == EffectType.ACCEL_DEBUFF) return "sk_debuff";
        switch (effects.get(0).type) {
            case TARGET_SPEED: return "sk_speed";
            case CURRENT_SPEED: case ACCEL: return "sk_accel";
            case HP_RECOVER: return "sk_recover";
            case LANE_SPEED: return "sk_lane";
            case START_DELAY: return "sk_start";
            case CALM: return "sk_calm";
            case STAT_BUFF: return "sk_stat";
            default: return "sk_speed";
        }
    }

    /** 賢さによる発動確率(0〜1)。固有スキルは 1。 */
    public double activationRate(double wit) {
        if (rarity == Rarity.UNIQUE) return 1.0;
        double w = Math.max(wit, 1);
        return Math.max(100.0 - 9000.0 / w, 20.0) / 100.0;
    }

    /** 式に構文エラーがないか検証。エラーなら例外。 */
    public void validate() {
        if (id == null || id.isEmpty()) throw new IllegalArgumentException("skill id が空");
        pre();
        cond();
        if (effects.isEmpty()) throw new IllegalArgumentException("効果がありません: " + id);
    }

    public Map<String, Object> toMap() {
        List<Object> es = new ArrayList<>();
        for (Effect e : effects) es.add(e.toMap());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("name", name);
        m.put("description", description);
        m.put("rarity", rarity.name());
        m.put("cost", cost);
        m.put("precondition", precondition);
        m.put("condition", condition);
        m.put("windowStart", windowStart);
        m.put("windowEnd", windowEnd);
        m.put("cooldown", cooldownSec);
        m.put("effects", es);
        return m;
    }

    public static Skill fromMap(Map<String, Object> m) {
        Skill s = new Skill();
        s.id = Json.str(m, "id", null);
        s.name = Json.str(m, "name", s.id);
        s.description = Json.str(m, "description", "");
        s.rarity = Json.en(m, "rarity", Rarity.class, Rarity.NORMAL);
        s.cost = Json.i(m, "cost", 100);
        s.precondition = Json.str(m, "precondition", "");
        s.condition = Json.str(m, "condition", "");
        s.windowStart = Json.d(m, "windowStart", 0);
        s.windowEnd = Json.d(m, "windowEnd", 1);
        s.cooldownSec = Json.d(m, "cooldown", 0);
        for (Object o : Json.list(m, "effects")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> em = (Map<String, Object>) o;
            s.effects.add(Effect.fromMap(em));
        }
        return s;
    }
}
