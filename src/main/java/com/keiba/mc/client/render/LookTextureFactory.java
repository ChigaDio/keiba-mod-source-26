package com.keiba.mc.client.render;

import net.minecraft.resources.Identifier;

import java.util.LinkedHashMap;
import java.util.Map;

/** 地下のダミー馬の見た目テクスチャ(見た目+鞍掛け布色ごと)を生成してキャッシュする(クライアント、レンダースレッド専用)。 */
public final class LookTextureFactory {
    private LookTextureFactory() {}

    private static final int MAX_ENTRIES = 64;

    private static final Map<String, Identifier> CACHE = new LinkedHashMap<>(96, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Identifier> eldest) {
            if (size() > MAX_ENTRIES) {
                DynTex.release(eldest.getValue());
                return true;
            }
            return false;
        }
    };

    public static Identifier get(String look, int silks, int number) {
        String key = look + "|" + silks;
        Identifier id = CACHE.get(key);
        if (id == null) {
            int[] px = LookPainter.paint(look, silks, number);
            id = DynTex.register("dyn/look/" + DynTex.hashId(key), px, HorseParts.TEX_W, HorseParts.TEX_H);
            CACHE.put(key, id);
        }
        return id;
    }

    public static void clear() {
        for (Identifier id : CACHE.values())
            DynTex.release(id);
        CACHE.clear();
    }
}
