package com.keiba.core;

/**
 * 地下ダミー馬の「マイクラ既存の敵モデル」の見た目。モデルはマイクラ本物(クリーパー・アイアンゴーレム・エンダードラゴン・
 * クモ・ラヴェジャー・ホグリン・ファントム)を使い、色(色味・模様)を変えて別の個体にする。文字列は "mob:creeper#3"。
 * 馬の見た目({@link DummyLook})とは別。名前・異名は {@link Underground} の表で、見た目ごとに1頭ずつ専用。
 */
public final class VanillaLook {
    private VanillaLook() {}

    public enum Base {
        CREEPER("クリーパー", 0.95f, "textures/entity/creeper/creeper.png", "creeper"),
        IRON_GOLEM("アイアンゴーレム", 0.70f, "textures/entity/iron_golem/iron_golem.png", "golem"),
        ENDER_DRAGON("エンダードラゴン", 0.26f, "textures/entity/enderdragon/dragon.png", "dragon"),
        SPIDER("クモ", 1.15f, "textures/entity/spider/spider.png", "wraith"),
        RAVAGER("ラヴェジャー", 0.80f, "textures/entity/illager/ravager.png", "bicorn"),
        HOGLIN("ホグリン", 1.00f, "textures/entity/hoglin/hoglin.png", "overlord"),
        PHANTOM("ファントム", 1.30f, "textures/entity/phantom.png", "wraith");

        public final String label;
        /** 馬のサイズに合わせた体の倍率 */
        public final float scale;
        /** マイクラ本物のテクスチャ(namespace=minecraft) */
        public final String texture;
        /** モデルやテクスチャが読めなかったときに使う、馬の見た目({@link DummyLook})のID */
        public final String fallbackHorse;

        Base(String label, float scale, String texture, String fallbackHorse) {
            this.label = label; this.scale = scale; this.texture = texture; this.fallbackHorse = fallbackHorse;
        }
    }

    public enum Pattern { NONE, CRACKS, FROST, SPOTS, STRIPES, MOSS }

    /** 色の変え方: 元の絵の陰影を残したまま tint の色に染め(amount)、明るさ(bright)を掛け、模様を重ねる。 */
    public static final class Spec {
        public final int tint;
        public final float amount, bright;
        public final Pattern pattern;
        public final int patColor;

        Spec(int tint, float amount, float bright, Pattern pattern, int patColor) {
            this.tint = tint; this.amount = amount; this.bright = bright; this.pattern = pattern; this.patColor = patColor;
        }
    }

    private static Spec s(int tint, float amt, float br, Pattern p, int pc) { return new Spec(tint, amt, br, p, pc); }

    private static final Spec[][] SPECS = new Spec[Base.values().length][];

    static {
        SPECS[Base.CREEPER.ordinal()] = new Spec[] {
            s(0xD8342C, .90f, 1.0f, Pattern.NONE, 0), s(0x3A2220, .80f, 1.0f, Pattern.CRACKS, 0xFF8A1A), s(0x7FC8F0, .90f, 1.05f, Pattern.FROST, 0xFFFFFF),
            s(0xF2C230, .90f, 1.1f, Pattern.NONE, 0), s(0x2A1F4A, .85f, .9f, Pattern.SPOTS, 0xB26BFF), s(0xB9C2B0, .80f, 1.1f, Pattern.STRIPES, 0x6B7A60),
            s(0xF08BC0, .90f, 1.05f, Pattern.SPOTS, 0xFFFFFF) };
        SPECS[Base.IRON_GOLEM.ordinal()] = new Spec[] {
            s(0xC9743A, .85f, 1.0f, Pattern.MOSS, 0x4FB89A), s(0x8A4A2A, .80f, .95f, Pattern.SPOTS, 0x5A2E1A), s(0xF2C230, .90f, 1.1f, Pattern.NONE, 0),
            s(0x2B2D33, .85f, .9f, Pattern.STRIPES, 0x555A66), s(0x7A2020, .60f, 1.0f, Pattern.CRACKS, 0xFF4020), s(0x4A7ACB, .80f, 1.0f, Pattern.FROST, 0xCFE8FF),
            s(0x6A8F5A, .60f, 1.0f, Pattern.MOSS, 0x3F7F3A) };
        SPECS[Base.ENDER_DRAGON.ordinal()] = new Spec[] {
            s(0x6A2CB8, .45f, 1.0f, Pattern.NONE, 0), s(0xB02020, .70f, 1.0f, Pattern.CRACKS, 0xFF6A20), s(0x1FA860, .70f, 1.0f, Pattern.NONE, 0),
            s(0xE0B030, .75f, 1.1f, Pattern.SPOTS, 0xFFF0A0), s(0x8FD0F0, .75f, 1.1f, Pattern.FROST, 0xFFFFFF), s(0x101018, .70f, .9f, Pattern.SPOTS, 0x7A8CFF),
            s(0xFF8A1A, .75f, 1.05f, Pattern.CRACKS, 0xFFE070), s(0xEDEDF2, .80f, 1.2f, Pattern.STRIPES, 0xB8C0D0) };
        SPECS[Base.SPIDER.ordinal()] = new Spec[] {
            s(0xB02020, .70f, 1.0f, Pattern.SPOTS, 0x300808), s(0x4FBF3A, .70f, 1.0f, Pattern.SPOTS, 0xB8FF60), s(0x7FC8F0, .80f, 1.1f, Pattern.FROST, 0xFFFFFF),
            s(0xE0B030, .75f, 1.05f, Pattern.STRIPES, 0x6A4A10), s(0xEDEDF2, .85f, 1.2f, Pattern.NONE, 0), s(0x3A2220, .80f, 1.0f, Pattern.CRACKS, 0xFF8A1A),
            s(0x6A3AA8, .75f, 1.0f, Pattern.SPOTS, 0xE0A0FF) };
        SPECS[Base.RAVAGER.ordinal()] = new Spec[] {
            s(0x5A6A82, .70f, 1.0f, Pattern.STRIPES, 0x2A3448), s(0x3A2220, .80f, 1.0f, Pattern.CRACKS, 0xFF8A1A), s(0xE3E0CE, .85f, 1.15f, Pattern.STRIPES, 0x8E8A74),
            s(0xE0B030, .75f, 1.1f, Pattern.NONE, 0), s(0x14141C, .80f, .9f, Pattern.SPOTS, 0x8A5AFF), s(0x4A7A3A, .70f, 1.0f, Pattern.MOSS, 0x2A5A22),
            s(0x8FD0F0, .75f, 1.1f, Pattern.FROST, 0xFFFFFF) };
        SPECS[Base.HOGLIN.ordinal()] = new Spec[] {
            s(0xA02424, .70f, 1.0f, Pattern.NONE, 0), s(0xE0B030, .75f, 1.1f, Pattern.STRIPES, 0x8A6A10), s(0x1C1A20, .80f, .9f, Pattern.SPOTS, 0xB02020),
            s(0xE3E0CE, .85f, 1.15f, Pattern.STRIPES, 0x8E8A74), s(0x3A2220, .80f, 1.0f, Pattern.CRACKS, 0xFF8A1A), s(0x4A7ACB, .75f, 1.05f, Pattern.FROST, 0xCFE8FF),
            s(0x5A7A3A, .70f, 1.0f, Pattern.MOSS, 0x2F5A22) };
        SPECS[Base.PHANTOM.ordinal()] = new Spec[] {
            s(0x3A2A6A, .60f, 1.0f, Pattern.SPOTS, 0xA0FFB0), s(0xE0B030, .75f, 1.1f, Pattern.NONE, 0), s(0xB02020, .70f, 1.0f, Pattern.CRACKS, 0xFF6A20),
            s(0x1FA860, .70f, 1.0f, Pattern.NONE, 0), s(0xEDEDF2, .85f, 1.2f, Pattern.FROST, 0xFFFFFF), s(0x20B8D8, .70f, 1.05f, Pattern.SPOTS, 0xE0FFFF),
            s(0x8A3AD8, .70f, 1.0f, Pattern.STRIPES, 0x3A1060) };
    }

    /** "mob:creeper#3" か。 */
    public static boolean is(String s) { return base(s) != null; }

    public static Base base(String s) {
        if (s == null || !s.startsWith("mob:")) return null;
        int h = s.indexOf('#');
        String k = h < 0 ? s.substring(4) : s.substring(4, h);
        for (Base b : Base.values()) if (b.name().equalsIgnoreCase(k)) return b;
        return null;
    }

    public static int variant(String s) { return DummyLook.variant(s); }

    public static String key(Base b, int variant) { return "mob:" + b.name().toLowerCase(java.util.Locale.ROOT) + "#" + variant; }

    public static int variants(Base b) { return SPECS[b.ordinal()].length; }

    public static Spec spec(String s) {
        Base b = base(s);
        if (b == null) return null;
        Spec[] a = SPECS[b.ordinal()];
        return a[Math.min(a.length - 1, variant(s))];
    }

    /** 馬の大きさに合わせた体の倍率(見た目なら1.0)。 */
    public static float scale(String s) {
        Base b = base(s);
        return b == null ? DummyLook.of(s).scale : b.scale;
    }
}
