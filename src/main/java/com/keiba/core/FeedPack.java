package com.keiba.core;

/**
 * 標準のエサ(Minecraft の食べ物・植物)。基本の10種に加えて約42種を用意し、合計52種になる。
 * 効果の考え方:
 *   - 疲労回復(fatigue)・健康(health)・機嫌(mood)・満腹(fullness)の4つ + 訓練効果アップ(buff)
 *   - buffKind: 0=スピード 1=スタミナ 2=パワー 3=賢さ 4=柔軟 5=全般 / -1=なし
 *   - 値段が高いほど効果が大きい(おおよそ「倍率の上乗せ × 持続時間」に比例)。屋台(安い)→ご馳走(高い)→最高級
 * 値段は Ranch.FEED_PRICE(管理画面の「エサ価格の倍率」で全体を変えられる)。
 */
public final class FeedPack {
    private FeedPack() {}

    /** {id, ラベル, 疲労, 健康, 機嫌, 満腹, buffKind, 倍率, 分, 価格}。 */
    private static final Object[][] ROWS = {
        // ---- ふつうのエサ(バフ無し・回復と満腹)
        {"minecraft:potato", "ジャガイモ", 5, 1, 0, 14, -1, 1.0, 0, 20},
        {"minecraft:baked_potato", "焼きジャガイモ", 8, 2, 0, 18, -1, 1.0, 0, 35},
        {"minecraft:bread", "パン", 6, 2, 0, 16, -1, 1.0, 0, 30},
        {"minecraft:short_grass", "草", 2, 0, 0, 8, -1, 1.0, 0, 8},
        {"minecraft:fern", "シダ", 3, 1, 0, 8, -1, 1.0, 0, 12},
        {"minecraft:moss_block", "苔", 10, 3, 0, 14, -1, 1.0, 0, 45},
        // ---- ごきげんエサ(機嫌が上がる花)
        {"minecraft:dandelion", "タンポポ", 1, 0, 1, 3, -1, 1.0, 0, 25},
        {"minecraft:oxeye_daisy", "フランスギク", 1, 0, 1, 3, -1, 1.0, 0, 25},
        {"minecraft:cornflower", "ヤグルマギク", 1, 0, 1, 3, -1, 1.0, 0, 30},
        {"minecraft:sunflower", "ヒマワリ", 2, 1, 1, 5, -1, 1.0, 0, 60},
        // ---- スピード系
        {"minecraft:sugar_cane", "サトウキビ", 1, 0, 0, 5, 0, 1.15, 8, 35},
        {"minecraft:sweet_berries", "スイートベリー", 3, 1, 0, 6, 0, 1.15, 8, 45},
        {"minecraft:cocoa_beans", "カカオ豆", 2, 0, 0, 4, 0, 1.20, 10, 60},
        {"minecraft:cookie", "クッキー", 3, 0, 1, 5, 0, 1.22, 10, 70},
        {"minecraft:glow_berries", "グロウベリー", 4, 1, 0, 6, 0, 1.25, 12, 110},
        {"minecraft:chorus_fruit", "コーラスフルーツ", 6, 2, 0, 6, 0, 1.30, 15, 220},
        // ---- スタミナ系
        {"minecraft:wheat_seeds", "小麦の種", 2, 1, 0, 6, 1, 1.10, 6, 15},
        {"minecraft:kelp", "コンブ", 3, 1, 0, 6, 1, 1.12, 8, 25},
        {"minecraft:bamboo", "竹", 3, 1, 0, 8, 1, 1.15, 8, 30},
        {"minecraft:dried_kelp", "干しコンブ", 4, 2, 0, 8, 1, 1.18, 10, 45},
        {"minecraft:sea_pickle", "ウミガメの好物(シーピクルス)", 5, 2, 0, 8, 1, 1.22, 12, 80},
        // ---- パワー系
        {"minecraft:pumpkin_seeds", "カボチャの種", 2, 1, 0, 6, 2, 1.15, 8, 40},
        {"minecraft:brown_mushroom", "茶キノコ", 4, 1, 0, 6, 2, 1.18, 10, 55},
        {"minecraft:red_mushroom", "赤キノコ", 4, 1, 0, 6, 2, 1.20, 10, 60},
        {"minecraft:pumpkin", "カボチャ", 8, 2, 0, 20, 2, 1.20, 10, 70},
        {"minecraft:mushroom_stew", "キノコシチュー", 12, 4, 0, 24, 2, 1.28, 15, 150},
        // ---- 賢さ系
        {"minecraft:melon_seeds", "スイカの種", 2, 1, 0, 6, 3, 1.12, 8, 30},
        {"minecraft:egg", "たまご", 4, 2, 0, 8, 3, 1.18, 10, 60},
        {"minecraft:melon", "スイカ丸ごと", 9, 2, 0, 20, 3, 1.25, 12, 100},
        {"minecraft:beetroot_soup", "ビートルートスープ", 10, 4, 0, 22, 3, 1.28, 15, 140},
        {"minecraft:glistering_melon_slice", "きらめくスイカ", 14, 6, 1, 10, 3, 1.35, 20, 320},
        // ---- 柔軟系
        {"minecraft:vine", "ツタ", 2, 1, 0, 5, 4, 1.12, 6, 25},
        {"minecraft:lily_pad", "スイレン", 3, 1, 0, 5, 4, 1.15, 8, 30},
        {"minecraft:cactus", "サボテン", 3, 1, 0, 6, 4, 1.15, 8, 35},
        {"minecraft:milk_bucket", "ミルク", 8, 6, 0, 12, 4, 1.20, 10, 90},
        {"minecraft:honeycomb", "ハニカム", 6, 2, 1, 6, 4, 1.20, 10, 100},
        {"minecraft:honey_block", "ハチミツブロック", 20, 8, 1, 30, 4, 1.35, 20, 400},
        // ---- 全般(ご馳走)
        {"minecraft:pumpkin_pie", "パンプキンパイ", 12, 4, 1, 20, 5, 1.18, 12, 150},
        {"minecraft:suspicious_stew", "怪しげなシチュー", 12, 4, 0, 22, 5, 1.18, 12, 160},
        {"minecraft:rabbit_stew", "ラビットシチュー", 16, 6, 0, 28, 5, 1.22, 15, 200},
        {"minecraft:cake", "ケーキ", 20, 8, 2, 30, 5, 1.25, 15, 260},
        {"minecraft:enchanted_golden_apple", "エンチャントされた金のリンゴ", 60, 30, 2, 30, 5, 1.50, 30, 4500},
    };

    /** Training の静的初期化から呼ぶ。既に登録済みのIDは上書きしない。 */
    static void registerFeeds(java.util.Map<String, Training.Feed> feeds) {
        for (Object[] r : ROWS) {
            String id = (String) r[0];
            feeds.putIfAbsent(id, new Training.Feed(id, (String) r[1], (Integer) r[2], (Integer) r[3], (Integer) r[4], (Integer) r[5], (Integer) r[6], (Double) r[7], ((Integer) r[8]) * 60_000L));
        }
    }

    /** Ranch の静的初期化から呼ぶ(ショップの標準価格)。 */
    static void registerPrices(java.util.Map<String, Long> prices) {
        for (Object[] r : ROWS) prices.putIfAbsent((String) r[0], ((Integer) r[9]).longValue());
    }

    public static int count() { return ROWS.length; }
}
