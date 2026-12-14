package com.keiba.mc.server;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 馬を出す・集める位置の安全な高さを探す(ブロックに埋もれない・水の中・木の上に出さない)。
 * 参考の高さ refY の近くから、上下に交互に調べて、足もとがしっかりした地面で、頭の上が2ブロック空いている高さを返す。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない(BlockState の API 名は 1.21 系の記憶による)。
 */
public final class Spots {
    private Spots() {
    }

    private static boolean free(ServerLevel lv, BlockPos p) {
        BlockState s = lv.getBlockState(p);
        return s.getCollisionShape(lv, p).isEmpty() && s.getFluidState().isEmpty();
    }

    /** 立てる高さ(足の位置のブロックY)。見つからなければ fallback。 */
    public static int groundY(ServerLevel lv, int x, int refY, int z, int up, int down, int fallback) {
        int span = up + down;
        for (int k = 0; k <= span; k++) {
            int off = (k % 2 == 1) ? (k + 1) / 2 : -(k / 2);
            if (off > up || off < -down) continue;
            BlockPos feet = new BlockPos(x, refY + off, z);
            if (!lv.hasChunkAt(feet))
                return fallback;
            BlockPos below = feet.below();
            BlockState b = lv.getBlockState(below);
            if (!b.isFaceSturdy(lv, below, Direction.UP) || !b.getFluidState().isEmpty())
                continue;
            if (free(lv, feet) && free(lv, feet.above()) && free(lv, feet.above(2)))
                return feet.getY();
        }
        return fallback;
    }

    /** 中心(cx,cz)から半径 r の円の中のランダムな点で、安全に立てる位置。{x, y, z}(ブロックの中心)。 */
    public static double[] around(ServerLevel lv, int cx, int cy, int cz, double r, java.util.Random rnd) {
        for (int t = 0; t < 8; t++) {
            double ang = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * r;
            int x = (int) Math.floor(cx + 0.5 + Math.cos(ang) * d), z = (int) Math.floor(cz + 0.5 + Math.sin(ang) * d);
            int y = groundY(lv, x, cy + 1, z, 4, 8, Integer.MIN_VALUE);
            if (y != Integer.MIN_VALUE)
                return new double[] { x + 0.5, y, z + 0.5 };
        }
        return new double[] { cx + 0.5, cy + 1, cz + 0.5 };
    }
}
