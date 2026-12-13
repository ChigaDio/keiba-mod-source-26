package com.keiba.core;

/** 共通の列挙型をまとめたもの。 */
public final class Enums {
    private Enums() {}

    /** 脚質。 */
    public enum Style {
        NIGE("逃げ"), SENKO("先行"), SASHI("差し"), OIKOMI("追込");
        public final String label;
        Style(String l) { label = l; }
    }

    /** 気性。かかりやすさ・訓練の効率と疲れ方・輸送ストレスに効く。 */
    public enum Temper {
        FIERCE("激しい", 1.55, 1.10, 1.20, 1.5), NORMAL("普通", 1.0, 1.0, 1.0, 1.0), CALM("穏やか", 0.55, 0.95, 0.85, 0.5);
        public final String label;
        /** かかり率の倍率 / 訓練効果の倍率 / 訓練の疲労の倍率 / 輸送ストレスの倍率 */
        public final double kakariMul, trainMul, fatigueMul, transportMul;
        Temper(String l, double k, double t, double f, double tr) { label = l; kakariMul = k; trainMul = t; fatigueMul = f; transportMul = tr; }
    }

    /** 成長型(5段階)。能力の伸び方・ピークの時期・衰え方・レースでの力の出方が変わる。詳しくは GrowthModel。保存は名前(EARLY/NORMAL/LATE は旧版と同じ)。 */
    public enum Growth {
        EARLY("早熟"), SEMI_EARLY("早め"), NORMAL("普通"), SEMI_LATE("遅め"), LATE("晩成");
        public final String label;
        Growth(String l) { label = l; }
    }

    public enum Surface {
        TURF("芝"), DIRT("ダート");
        public final String label;
        Surface(String l) { label = l; }
    }

    public enum Weather {
        SUNNY("晴"), CLOUDY("曇"), RAIN("雨"), SNOW("雪");
        public final String label;
        Weather(String l) { label = l; }
    }

    /** 馬場状態。 */
    public enum Ground {
        GOOD("良"), YIELDING("稍重"), SOFT("重"), HEAVY("不良");
        public final String label;
        Ground(String l) { label = l; }
    }

    /** 距離区分。 */
    public enum DistanceType {
        SPRINT("短距離"), MILE("マイル"), MIDDLE("中距離"), LONG("長距離");
        public final String label;
        DistanceType(String l) { label = l; }

        public static DistanceType of(int meters) {
            if (meters <= 1400) return SPRINT;
            if (meters <= 1800) return MILE;
            if (meters <= 2400) return MIDDLE;
            return LONG;
        }
    }

    /** 適性ランク S〜G。表は「ウマ娘」の適性補正に近い値。 */
    public enum Apt {
        S, A, B, C, D, E, F, G;

        private static final double[] SURFACE = {1.05, 1.00, 0.90, 0.80, 0.70, 0.50, 0.30, 0.10};
        private static final double[] DIST_SPEED = {1.05, 1.00, 0.90, 0.80, 0.60, 0.40, 0.20, 0.10};
        private static final double[] DIST_ACCEL = {1.00, 1.00, 1.00, 1.00, 1.00, 0.60, 0.50, 0.40};
        private static final double[] STYLE_WIT = {1.10, 1.00, 0.85, 0.75, 0.60, 0.40, 0.20, 0.10};

        public static Apt fromIndex(int i) {
            return values()[Math.max(0, Math.min(7, i))];
        }

        public static Apt parse(String s, Apt def) {
            if (s == null) return def;
            try { return valueOf(s.trim().toUpperCase()); } catch (IllegalArgumentException e) { return def; }
        }

        /** 馬場適性: 速度・パワーに掛かる補正。 */
        public double surfaceMul() { return SURFACE[ordinal()]; }
        /** 距離適性: 目標速度の「スピード由来分」に掛かる補正。 */
        public double distSpeedMul() { return DIST_SPEED[ordinal()]; }
        /** 距離適性: 加速度に掛かる補正。 */
        public double distAccelMul() { return DIST_ACCEL[ordinal()]; }
        /** 脚質適性: 賢さに掛かる補正。 */
        public double styleWitMul() { return STYLE_WIT[ordinal()]; }
    }

    /** 性別。 */
    public enum Sex {
        COLT("牡"), FILLY("牝"), GELDING("セン");
        public final String label;
        Sex(String l) { label = l; }
    }

    /** 馬齢制限。 */
    public enum AgeRule {
        TWO_ONLY("2歳"), THREE_ONLY("3歳"), THREE_UP("3歳以上"), FOUR_UP("4歳以上(古馬)"), ANY("2歳以上(年齢不問)");
        public final String label;
        AgeRule(String l) { label = l; }
    }

    /** 重賞グレード。 */
    public enum Grade {
        G1(1, "G1"), G2(2, "G2"), G3(3, "G3"), OPEN(4, "オープン"), LOCAL(5, "ローカル"), MINOR_LOCAL(6, "マイナーローカル"),
        COND(7, "条件戦"), MAIDEN(8, "新馬・未勝利");
        public final int rank;
        public final String label;
        Grade(int r, String l) { rank = r; label = l; }
    }

    /** 馬の成長段階。 */
    public enum LifeStage {
        PREGNANT, FOAL, YEARLING, RACING, RETIRED
    }

    /** 馬券の券種。 */
    public enum BetType {
        WIN("単勝", 1), PLACE("複勝", 1), QUINELLA("馬連", 2), EXACTA("馬単", 2),
        WIDE("ワイド", 2), TRIO("三連複", 3), TRIFECTA("三連単", 3);
        public final String label;
        public final int count;
        BetType(String l, int c) { label = l; count = c; }
    }

    /** 馬の居場所。 */
    public enum Location {
        FARM, TRANSFER_OUT, VENUE_STABLE, PADDOCK, GATE, RACING, TRANSFER_BACK,
        /** セール会場に預けられている(出品中の受け渡し〜セール終了まで) */
        SALE
    }
}
