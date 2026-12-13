package com.keiba.mc.client.render;

import com.keiba.core.VanillaLook;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

import java.io.InputStream;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * マイクラ本物の敵テクスチャを読み込み、見た目ごとに色・模様を変えたテクスチャを作ってキャッシュする(クライアント、レンダースレッド専用)。
 * 読めなかったもの(リソースのパス違い等)は null を返し、呼び出し側は馬の姿に戻す。
 */
public final class VanillaTextureFactory {
    private VanillaTextureFactory() {}

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private static final int MAX_ENTRIES = 64;
    private static final Set<String> FAILED = new HashSet<>();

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

    /** その見た目の染め直したテクスチャ。作れなければ null。 */
    public static Identifier get(String look) {
        VanillaLook.Base b = VanillaLook.base(look);
        VanillaLook.Spec sp = VanillaLook.spec(look);
        if (b == null || sp == null || FAILED.contains(b.name()))
            return null;
        Identifier id = CACHE.get(look);
        if (id != null)
            return id;
        try {
            Identifier src = Identifier.fromNamespaceAndPath("minecraft", b.texture);
            Optional<Resource> res = Minecraft.getInstance().getResourceManager().getResource(src);
            if (res.isEmpty())
                throw new IllegalStateException("テクスチャが見つかりません: " + src);
            int w, h;
            int[] argb;
            try (InputStream in = res.get().open(); NativeImage img = NativeImage.read(in)) {
                w = img.getWidth();
                h = img.getHeight();
                argb = new int[w * h];
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        argb[y * w + x] = img.getPixel(x, y); // 26.x の getPixel は ARGB で返す(getPixelABGR は非公開)
                    }
                }
            }
            int[] px = VanillaLookPainter.recolor(argb, w, h, sp, DummyHash.of(look));
            id = DynTex.register("dyn/mob/" + DynTex.hashId(look), px, w, h);
            CACHE.put(look, id);
            return id;
        } catch (Exception | LinkageError e) {
            FAILED.add(b.name());
            LOG.warn("[keiba] 敵モデルのテクスチャを作れませんでした({} → 馬の姿で表示します): {}", b, e.toString());
            return null;
        }
    }

    public static void clear() {
        for (Identifier id : CACHE.values())
            DynTex.release(id);
        CACHE.clear();
    }

    private static final class DummyHash {
        static int of(String s) {
            int h = 17;
            for (int i = 0; i < s.length(); i++) h = h * 31 + s.charAt(i);
            return h & 0x7FFF;
        }
    }
}
