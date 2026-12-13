package com.keiba.mc.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

/** ARGB ピクセル配列 → DynamicTexture の登録・解放(レンダースレッドで呼ぶこと)。 */
final class DynTex {
    private DynTex() {
    }

    static Identifier register(String path, int[] argb, int w, int h) {
        NativeImage img = new NativeImage(NativeImage.Format.RGBA, w, h, true);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = argb[y * w + x];
                int a = (c >>> 24) & 255, r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
                img.setPixelABGR(x, y, (a << 24) | (b << 16) | (g << 8) | r);
            }
        }
        Identifier id = Identifier.fromNamespaceAndPath("keiba", path);
        TextureResources resources = TextureResources.from2dImage(() -> "keiba:" + path, img);
        Minecraft.getInstance().getTextureManager().registerProvider(id,
                new ExternalTextureProvider(resources));
        return id;
    }

    static void release(Identifier id) {
        Minecraft.getInstance().getTextureManager().release(id);
    }

    /** 文字列キー → 衝突しにくい小文字英数の短いID(Identifier のパスに使える)。 */
    static String hashId(String key) {
        long h = 0xCBF29CE484222325L;
        for (int i = 0; i < key.length(); i++) {
            h ^= key.charAt(i);
            h *= 0x100000001B3L;
        }
        long h2 = 0x9E3779B97F4A7C15L;
        for (int i = key.length() - 1; i >= 0; i--) {
            h2 = (h2 ^ key.charAt(i)) * 0xC2B2AE3D27D4EB4FL;
            h2 ^= h2 >>> 29;
        }
        return Long.toString(h & Long.MAX_VALUE, 36) + Long.toString(h2 & Long.MAX_VALUE, 36);
    }
}
