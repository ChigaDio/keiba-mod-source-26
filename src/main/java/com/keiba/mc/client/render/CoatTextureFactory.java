package com.keiba.mc.client.render;

import com.keiba.core.Coat;
import net.minecraft.resources.Identifier;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 毛色(+勝負服色+馬番+芦毛の白さ)ごとの競走馬テクスチャを生成してキャッシュする(クライアント、レンダースレッド専用)。
 * 描画は {@link CoatPainter}(純Java)。ここは NativeImage/DynamicTexture への登録と LRU 管理だけ。
 */
public final class CoatTextureFactory {
    private CoatTextureFactory() {
    }

    /** キャッシュ上限(超えたら最近使っていないものから解放) */
    private static final int MAX_ENTRIES = 96;

    private static final Map<String, Identifier> CACHE = new LinkedHashMap<>(128, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Identifier> eldest) {
            if (size() > MAX_ENTRIES) {
                DynTex.release(eldest.getValue());
                return true;
            }
            return false;
        }
    };

    /** 芦毛の白さ(0..1)。馬齢から決める。芦毛でなければ 0。8段階に量子化してテクスチャ数を抑える。 */
    public static float greyness(Coat coat, float ageYears) {
        if (!coat.isGrey())
            return 0F;
        float g = Math.max(0F, Math.min(1F, ageYears / 7F));
        return Math.round(g * 7F) / 7F;
    }

    public static Identifier get(Coat coat, int silks, int number, float ageYears) {
        return get(coat, silks, number, ageYears, "");
    }

    /** menko: メンコのコード(空 = 着けない)。 */
    public static Identifier get(Coat coat, int silks, int number, float ageYears, String menko) {
        float grey = greyness(coat, ageYears);
        String key = coat.key() + "|" + silks + "|" + number + "|" + grey + "|" + (menko == null ? "" : menko);
        Identifier id = CACHE.get(key);
        if (id == null) {
            int[] px = CoatPainter.paint(coat, silks, number, grey,
                    menko == null || menko.isEmpty() ? null : com.keiba.core.Livery.Menko.fromCode(menko));
            id = DynTex.register("dyn/coat/" + DynTex.hashId(key), px, HorseParts.TEX_W, HorseParts.TEX_H);
            CACHE.put(key, id);
        }
        return id;
    }

    /** 全テクスチャを解放する(ワールドを抜けるとき等)。 */
    public static void clear() {
        for (Identifier id : CACHE.values())
            DynTex.release(id);
        CACHE.clear();
    }
}
