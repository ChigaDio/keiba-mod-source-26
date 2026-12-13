package com.keiba.mc.world;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * 地下競馬場の見た目。地上の競馬場と同じ作り方(TrackBuilder)で建てたあと、ブロックを黒系・ネザー風に置き換える。
 * 芝=マグマブロック、ターフ=黒曜石、柵=石(黒石の壁)。向き・段の形・水浸しなどの状態は、置き換え前から引き継ぐ。
 * UNVERIFIED: 実機未確認。登録名が無い版では、その置き換えだけを飛ばす。
 */
final class UndergroundStyle {
    private UndergroundStyle() {
    }

    private static Map<Block, Block> map;

    static Block named(String id) {
        Identifier key = Identifier.fromNamespaceAndPath("minecraft", id);
        return BuiltInRegistries.BLOCK.containsKey(key) ? BuiltInRegistries.BLOCK.getValue(key) : null;
    }

    private static void m(Block from, String to) {
        Block b = named(to);
        if (from != null && b != null)
            map.put(from, b);
    }

    private static synchronized Map<Block, Block> map() {
        if (map != null)
            return map;
        map = new HashMap<>();
        m(Blocks.GRASS_BLOCK, "magma_block");            // 芝
        m(Blocks.DIRT, "blackstone");
        m(Blocks.COARSE_DIRT, "blackstone");
        m(Blocks.DIRT_PATH, "smooth_basalt");
        m(Blocks.STONE, "deepslate");
        m(Blocks.STONE_BRICKS, "deepslate_bricks");
        m(Blocks.SAND, "soul_sand");
        m(Blocks.HAY_BLOCK, "nether_wart_block");
        m(named("white_concrete"), "polished_blackstone");
        m(named("light_gray_concrete"), "polished_deepslate");
        m(named("gray_concrete"), "deepslate_tiles");
        m(named("red_concrete"), "red_nether_bricks");
        m(named("red_wool"), "nether_wart_block");
        m(named("white_wool"), "smooth_basalt");
        m(named("light_gray_stained_glass"), "red_stained_glass");
        m(named("white_stained_glass"), "red_stained_glass");
        m(Blocks.POLISHED_ANDESITE, "polished_blackstone_bricks");
        m(Blocks.SEA_LANTERN, "shroomlight");
        m(Blocks.LANTERN, "soul_lantern");
        m(Blocks.QUARTZ_PILLAR, "polished_basalt");
        m(Blocks.QUARTZ_BLOCK, "polished_blackstone");
        m(Blocks.QUARTZ_BRICKS, "polished_blackstone_bricks");
        m(Blocks.SMOOTH_QUARTZ, "polished_blackstone");
        m(Blocks.SMOOTH_QUARTZ_STAIRS, "polished_blackstone_stairs");
        m(Blocks.SMOOTH_QUARTZ_SLAB, "polished_blackstone_slab");
        m(Blocks.QUARTZ_SLAB, "polished_blackstone_slab");
        m(Blocks.QUARTZ_STAIRS, "polished_blackstone_stairs");
        m(Blocks.SMOOTH_STONE_SLAB, "blackstone_slab");
        m(Blocks.DARK_PRISMARINE_STAIRS, "blackstone_stairs");
        m(Blocks.PRISMARINE_BRICK_STAIRS, "polished_blackstone_brick_stairs");
        m(Blocks.BIRCH_FENCE, "blackstone_wall");        // 柵は石
        m(Blocks.BIRCH_FENCE_GATE, "crimson_fence_gate");
        m(Blocks.DARK_OAK_PLANKS, "crimson_planks");
        m(Blocks.DARK_OAK_LOG, "crimson_stem");
        m(Blocks.DARK_OAK_STAIRS, "crimson_stairs");
        m(Blocks.DARK_OAK_FENCE, "crimson_fence");
        m(Blocks.DARK_OAK_DOOR, "crimson_door");
        m(Blocks.COBBLESTONE_WALL, "blackstone_wall");
        return map;
    }

    /** 地上の見た目のブロックを、地下の見た目にする(対応が無ければそのまま)。 */
    static BlockState theme(BlockState s) {
        Block to = map().get(s.getBlock());
        return to == null ? s : carry(s, to);
    }

    /** 向き・段・水浸しなど、同じ名前の状態を引き継いで to の状態を作る。 */
    static BlockState carry(BlockState from, Block to) {
        BlockState r = to.defaultBlockState();
        for (Property<?> p : from.getProperties())
            r = copy(r, from, p);
        return r;
    }

    private static <T extends Comparable<T>> BlockState copy(BlockState r, BlockState from, Property<T> p) {
        return r.hasProperty(p) ? r.setValue(p, from.getValue(p)) : r;
    }

    // ------------------------------------------------------------------ パーリンノイズ

    /** 2次元のパーリンノイズ(勾配ノイズ)。値は約 -1〜1。 */
    static final class Perlin {
        private final int[] p = new int[512];

        Perlin(long seed) {
            int[] a = new int[256];
            for (int i = 0; i < 256; i++)
                a[i] = i;
            Random r = new Random(seed);
            for (int i = 255; i > 0; i--) {
                int j = r.nextInt(i + 1), t = a[i];
                a[i] = a[j];
                a[j] = t;
            }
            for (int i = 0; i < 512; i++)
                p[i] = a[i & 255];
        }

        private static double fade(double t) {
            return t * t * t * (t * (t * 6 - 15) + 10);
        }

        private static double grad(int h, double x, double y) {
            switch (h & 7) {
                case 0: return x + y;
                case 1: return x - y;
                case 2: return -x + y;
                case 3: return -x - y;
                case 4: return x;
                case 5: return -x;
                case 6: return y;
                default: return -y;
            }
        }

        double noise(double x, double y) {
            int xi = (int) Math.floor(x), yi = (int) Math.floor(y);
            double xf = x - xi, yf = y - yi;
            int X = xi & 255, Y = yi & 255;
            double u = fade(xf), v = fade(yf);
            int aa = p[p[X] + Y], ab = p[p[X] + Y + 1], ba = p[p[X + 1] + Y], bb = p[p[X + 1] + Y + 1];
            double x1 = lerp(grad(aa, xf, yf), grad(ba, xf - 1, yf), u);
            double x2 = lerp(grad(ab, xf, yf - 1), grad(bb, xf - 1, yf - 1), u);
            return lerp(x1, x2, v) * 1.4; // 約 -1〜1 に
        }

        private static double lerp(double a, double b, double t) {
            return a + (b - a) * t;
        }

        /** 重ねたノイズ(大きな起伏+細かい起伏)。約 -1〜1。 */
        double fbm(double x, double y, int octaves) {
            double sum = 0, amp = 1, norm = 0, f = 1;
            for (int i = 0; i < octaves; i++) {
                sum += noise(x * f, y * f) * amp;
                norm += amp;
                amp *= 0.5;
                f *= 2.0;
            }
            return sum / norm;
        }
    }
}
