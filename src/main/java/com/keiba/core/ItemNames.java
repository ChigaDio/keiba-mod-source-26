package com.keiba.core;

import java.util.*;

/** 贈り物・請求書でよく出るアイテムの日本語名(Minecraft側がなくても名前を出すため)。ないものは ID を読みやすくして出す。 */
public final class ItemNames {
    private ItemNames() {}
    private static final Map<String, String> JA = new HashMap<>();
    private static void a(String id, String ja) { JA.put("minecraft:" + id, ja); }
    static {
        a("carrot", "ニンジン"); a("apple", "リンゴ"); a("wheat", "小麦"); a("sugar", "角砂糖"); a("beetroot", "ビートルート"); a("melon_slice", "スイカ");
        a("hay_block", "干し草の俵"); a("golden_carrot", "金のニンジン"); a("golden_apple", "金のリンゴ"); a("enchanted_golden_apple", "エンチャントされた金のリンゴ");
        a("honey_bottle", "はちみつ"); a("bread", "パン"); a("cooked_beef", "焼いた牛肉");
        a("coal", "石炭"); a("copper_ingot", "銅インゴット"); a("iron_ingot", "鉄インゴット"); a("gold_ingot", "金インゴット"); a("redstone", "レッドストーン");
        a("lapis_lazuli", "ラピスラズリ"); a("oak_planks", "オークの板材"); a("stone_bricks", "石レンガ"); a("glass", "ガラス"); a("amethyst_shard", "アメジストの欠片");
        a("quartz", "ネザークォーツ"); a("emerald", "エメラルド"); a("copper_block", "銅ブロック"); a("lapis_block", "ラピスラズリブロック"); a("glowstone", "グロウストーン");
        a("white_wool", "白色の羊毛"); a("diamond", "ダイヤモンド"); a("gold_block", "金ブロック"); a("iron_block", "鉄ブロック"); a("netherite_scrap", "ネザライトの欠片");
        a("experience_bottle", "エンチャントの瓶"); a("ender_pearl", "エンダーパール"); a("name_tag", "名札"); a("saddle", "鞍"); a("iron_horse_armor", "鉄の馬鎧");
        a("golden_horse_armor", "金の馬鎧"); a("diamond_horse_armor", "ダイヤの馬鎧"); a("emerald_block", "エメラルドブロック"); a("netherite_ingot", "ネザライトインゴット");
        a("totem_of_undying", "不死のトーテム"); a("diamond_block", "ダイヤモンドブロック"); a("cooked_porkchop", "焼き豚"); a("cake", "ケーキ"); a("pumpkin_pie", "パンプキンパイ");
        a("netherite_block", "ネザライトブロック"); a("beacon", "ビーコン"); a("elytra", "エリトラ"); a("nether_star", "ネザースター");
    }

    /** 日本語名が分かればそれ、なければ(Minecraftが答えた)名前。 */
    public static String JA_OR(String id, String fallback) { String s = JA.get(id); return s != null ? s : (fallback == null || fallback.isEmpty() ? ja(id) : fallback); }

    public static Set<String> ids() { return JA.keySet(); }

    public static String ja(String id) {
        String s = JA.get(id);
        if (s != null) return s;
        String p = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        return p.replace('_', ' ');
    }
}
