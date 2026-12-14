package com.keiba.core;

/**
 * 地下競馬のダミー馬の「見た目」。馬の姿はそのままに、色・柄・翼・角・とげ・大きさを変える。
 * 馬の名前と異名は、この見た目に合わせて {@link Underground} の表で1頭ずつ決めてある(同じ見た目でも異名は使い回さない)。
 * 文字列は "krone#2" のように 見た目ID + "#" + 個体の番号(同じ見た目の中での色違い)。
 */
public enum DummyLook {
    NONE("ふつう", 1.00f, 0, 0, false),
    OVERLORD("漆黒の覇王馬", 1.18f, 0, 0, false),
    CREEPER("クリーパー風", 0.96f, 0, 0, false),
    GOLEM("ゴーレム風", 1.22f, 0, 0, false),
    DRAGON("エンドラ風の飛竜馬", 1.15f, 2, 0, true),
    PEGASUS("ペガサス", 1.05f, 1, 0, false),
    BICORN("バイコーン", 1.08f, 0, 2, false),
    UNICORN("ユニコーン", 1.02f, 0, 1, false),
    SKELETON("スケルトンホース", 1.00f, 0, 0, false),
    ZOMBIE("ゾンビホース", 1.00f, 0, 0, false),
    MAGMA("マグマ馬", 1.10f, 0, 0, true),
    FROST("氷の馬", 1.04f, 0, 1, false),
    WRAITH("怨霊の馬", 1.06f, 2, 0, false);

    public final String label;
    /** 体の大きさの倍率 */
    public final float scale;
    /** 翼: 0=なし 1=羽根(天馬) 2=皮膜(竜・怨霊) */
    public final int wings;
    /** 角の数 */
    public final int horns;
    /** 背中のとげ */
    public final boolean spikes;

    DummyLook(String label, float scale, int wings, int horns, boolean spikes) {
        this.label = label; this.scale = scale; this.wings = wings; this.horns = horns; this.spikes = spikes;
    }

    /** "dragon#2" → DRAGON。わからなければ NONE。 */
    public static DummyLook of(String s) {
        if (s == null || s.isEmpty()) return NONE;
        int h = s.indexOf('#');
        String k = h < 0 ? s : s.substring(0, h);
        for (DummyLook l : values()) if (l.name().equalsIgnoreCase(k)) return l;
        return NONE;
    }

    /** 見た目ID + 色違い番号 → "dragon#2"。NONE は空文字(ふつうの馬)。 */
    public static String make(DummyLook l, int variant) {
        return l == null || l == NONE ? "" : l.name().toLowerCase() + "#" + Math.max(0, variant);
    }

    /** 特殊な姿か(ふつうの馬でない)。 */
    public static boolean special(String look) { return of(look) != NONE; }

    /** "dragon#2" の 2。なければ 0。 */
    public static int variant(String s) {
        if (s == null) return 0;
        int h = s.indexOf('#');
        if (h < 0) return 0;
        try { return Math.max(0, Integer.parseInt(s.substring(h + 1))); } catch (NumberFormatException e) { return 0; }
    }
}
