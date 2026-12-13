package com.keiba.core;

/**
 * xoshiro256** 乱数。JVM・バージョンに依存せず、同じシードなら必ず同じ列を返す。
 * レースの再現性(同じシード→同じレース展開)の根拠となるクラス。
 */
public final class Rng {
    private long s0, s1, s2, s3;

    public Rng(long seed) {
        long x = seed;
        s0 = splitMix(x += 0x9E3779B97F4A7C15L);
        s1 = splitMix(x += 0x9E3779B97F4A7C15L);
        s2 = splitMix(x += 0x9E3779B97F4A7C15L);
        s3 = splitMix(x += 0x9E3779B97F4A7C15L);
        if ((s0 | s1 | s2 | s3) == 0) s0 = 1;
    }

    private static long splitMix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** 別の用途(馬ごと・スキルごと)用に独立した乱数列を派生する。 */
    public static Rng derive(long seed, long salt) {
        return new Rng(splitMix(seed ^ splitMix(salt * 0x2545F4914F6CDD1DL + 0x1234567L)));
    }

    public long nextLong() {
        long result = Long.rotateLeft(s1 * 5, 7) * 9;
        long t = s1 << 17;
        s2 ^= s0; s3 ^= s1; s1 ^= s2; s0 ^= s3;
        s2 ^= t;
        s3 = Long.rotateLeft(s3, 45);
        return result;
    }

    /** [0,1) */
    public double nextDouble() {
        return (nextLong() >>> 11) * 0x1.0p-53;
    }

    /** [0,n) */
    public int nextInt(int n) {
        if (n <= 0) return 0;
        return (int) (nextDouble() * n);
    }

    public int nextInt(int lo, int hiInclusive) {
        return lo + nextInt(hiInclusive - lo + 1);
    }

    public double range(double lo, double hi) {
        return lo + (hi - lo) * nextDouble();
    }

    public boolean chance(double p) {
        return nextDouble() < p;
    }

    /** 標準正規分布(Box-Muller)。 */
    public double gaussian() {
        double u1 = Math.max(nextDouble(), 1e-12);
        double u2 = nextDouble();
        return Math.sqrt(-2.0 * Math.log(u1)) * Math.cos(2 * Math.PI * u2);
    }

    public <T> T pick(java.util.List<T> list) {
        return list.get(nextInt(list.size()));
    }
}
