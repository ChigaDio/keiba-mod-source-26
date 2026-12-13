package com.keiba.core;

import java.nio.charset.StandardCharsets;

/**
 * 最小のQRコード生成(バイトモード・誤り訂正M・バージョン1〜3=最大42バイト)。
 * 馬券の券面に載せる2次元コード用。マスクは8種を評価して最良を選ぶ。
 */
public final class Qr {
    private Qr() {}

    /** 誤り訂正M・1ブロックの [データcw数, 誤り訂正cw数] (バージョン1〜3) */
    private static final int[][] VER = {{16, 10}, {28, 16}, {44, 26}};

    public static final int MAX_BYTES = 42;

    /** true=黒。size×size。長すぎる文字列は IllegalArgumentException。 */
    public static boolean[][] encode(String text) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        int ver = -1;
        for (int v = 0; v < VER.length; v++) if (data.length <= VER[v][0] - 2) { ver = v; break; }
        if (ver < 0) throw new IllegalArgumentException("QRに入れる文字列が長すぎます(" + data.length + "バイト)");
        int dataCw = VER[ver][0], eccCw = VER[ver][1];

        // ---- ビット列(モード4bit + 長さ8bit + データ + 終端 + パディング)
        int[] bits = new int[dataCw * 8];
        int[] pos = {0};
        put(bits, pos, 0b0100, 4);
        put(bits, pos, data.length, 8);
        for (byte b : data) put(bits, pos, b & 0xFF, 8);
        int cap = dataCw * 8;
        put(bits, pos, 0, Math.min(4, cap - pos[0]));
        while (pos[0] % 8 != 0) bits[pos[0]++] = 0;
        int[] cw = new int[dataCw + eccCw];
        for (int i = 0; i < pos[0] / 8; i++) { int v = 0; for (int k = 0; k < 8; k++) v = (v << 1) | bits[i * 8 + k]; cw[i] = v; }
        for (int i = pos[0] / 8, pad = 0; i < dataCw; i++, pad++) cw[i] = pad % 2 == 0 ? 0xEC : 0x11;
        int[] ecc = reedSolomon(java.util.Arrays.copyOf(cw, dataCw), eccCw);
        System.arraycopy(ecc, 0, cw, dataCw, eccCw);

        int size = 17 + 4 * (ver + 1);
        boolean[][] base = new boolean[size][size];
        boolean[][] fn = new boolean[size][size];
        drawFunction(base, fn, size, ver + 1);
        place(base, fn, size, cw);

        boolean[][] best = null; int bestPen = Integer.MAX_VALUE;
        for (int m = 0; m < 8; m++) {
            boolean[][] mm = new boolean[size][size];
            for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) mm[y][x] = base[y][x] ^ (!fn[y][x] && mask(m, x, y));
            drawFormat(mm, size, m);
            int pen = penalty(mm, size);
            if (pen < bestPen) { bestPen = pen; best = mm; }
        }
        return best;
    }

    /** 行ごとの "0101…" 文字列(1=黒)。Web・クライアントへ渡す形。 */
    public static String[] rows(boolean[][] m) {
        String[] r = new String[m.length];
        for (int y = 0; y < m.length; y++) {
            StringBuilder sb = new StringBuilder();
            for (boolean b : m[y]) sb.append(b ? '1' : '0');
            r[y] = sb.toString();
        }
        return r;
    }

    // ------------------------------------------------------------------ 内部

    private static void put(int[] bits, int[] pos, int val, int n) {
        for (int i = n - 1; i >= 0; i--) bits[pos[0]++] = (val >> i) & 1;
    }

    private static int gmul(int a, int b) {
        int r = 0;
        while (b > 0) { if ((b & 1) != 0) r ^= a; a <<= 1; if ((a & 0x100) != 0) a ^= 0x11D; b >>= 1; }
        return r;
    }

    private static int[] reedSolomon(int[] data, int degree) {
        int[] gen = new int[degree]; gen[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                gen[j] = gmul(gen[j], root);
                if (j + 1 < degree) gen[j] ^= gen[j + 1];
            }
            root = gmul(root, 2);
        }
        int[] res = new int[degree];
        for (int d : data) {
            int f = d ^ res[0];
            System.arraycopy(res, 1, res, 0, degree - 1);
            res[degree - 1] = 0;
            for (int j = 0; j < degree; j++) res[j] ^= gmul(gen[j], f);
        }
        return res;
    }

    private static void set(boolean[][] m, boolean[][] fn, int size, int x, int y, boolean v) {
        if (x < 0 || y < 0 || x >= size || y >= size) return;
        m[y][x] = v; fn[y][x] = true;
    }

    private static void drawFunction(boolean[][] m, boolean[][] fn, int size, int ver) {
        for (int i = 0; i < size; i++) { set(m, fn, size, 6, i, i % 2 == 0); set(m, fn, size, i, 6, i % 2 == 0); }
        int[][] finders = {{3, 3}, {size - 4, 3}, {3, size - 4}};
        for (int[] f : finders)
            for (int dy = -4; dy <= 4; dy++) for (int dx = -4; dx <= 4; dx++) {
                int d = Math.max(Math.abs(dx), Math.abs(dy));
                set(m, fn, size, f[0] + dx, f[1] + dy, d != 2 && d != 4);
            }
        if (ver >= 2) {
            int c = size - 7;
            for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++)
                set(m, fn, size, c + dx, c + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
        }
        drawFormat(m, size, 0);          // 場所の予約(あとで本物を書く)
        markFormat(fn, size);
    }

    private static void markFormat(boolean[][] fn, int size) {
        for (int i = 0; i < 9; i++) { fn[8][i] = true; fn[i][8] = true; }
        for (int i = 0; i < 8; i++) { fn[8][size - 1 - i] = true; fn[size - 1 - i][8] = true; }
        fn[size - 8][8] = true;
    }

    private static void drawFormat(boolean[][] m, int size, int mask) {
        int data = (0 << 3) | mask;          // 誤り訂正M = 00
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = ((data << 10) | rem) ^ 0x5412;
        for (int i = 0; i <= 5; i++) m[i][8] = bit(bits, i);
        m[7][8] = bit(bits, 6); m[8][8] = bit(bits, 7); m[8][7] = bit(bits, 8);
        for (int i = 9; i < 15; i++) m[8][14 - i] = bit(bits, i);
        for (int i = 0; i < 8; i++) m[8][size - 1 - i] = bit(bits, i);
        for (int i = 8; i < 15; i++) m[size - 15 + i][8] = bit(bits, i);
        m[size - 8][8] = true;               // 暗モジュール
    }

    private static boolean bit(int v, int i) { return ((v >>> i) & 1) != 0; }

    private static void place(boolean[][] m, boolean[][] fn, int size, int[] cw) {
        int i = 0, total = cw.length * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean up = ((right + 1) & 2) == 0;
                    int y = up ? size - 1 - vert : vert;
                    if (!fn[y][x] && i < total) { m[y][x] = bit(cw[i >>> 3], 7 - (i & 7)); i++; }
                }
            }
        }
    }

    private static boolean mask(int m, int x, int y) {
        switch (m) {
            case 0: return (x + y) % 2 == 0;
            case 1: return y % 2 == 0;
            case 2: return x % 3 == 0;
            case 3: return (x + y) % 3 == 0;
            case 4: return (x / 3 + y / 2) % 2 == 0;
            case 5: return x * y % 2 + x * y % 3 == 0;
            case 6: return (x * y % 2 + x * y % 3) % 2 == 0;
            default: return ((x + y) % 2 + x * y % 3) % 2 == 0;
        }
    }

    private static int penalty(boolean[][] m, int n) {
        int p = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int a = 0; a < n; a++) {
                int run = 1;
                StringBuilder sb = new StringBuilder();
                for (int b = 0; b < n; b++) {
                    boolean cur = pass == 0 ? m[a][b] : m[b][a];
                    sb.append(cur ? '1' : '0');
                    if (b > 0) {
                        boolean prev = pass == 0 ? m[a][b - 1] : m[b - 1][a];
                        if (cur == prev) { run++; if (run == 5) p += 3; else if (run > 5) p++; } else run = 1;
                    }
                }
                String s = sb.toString();
                for (String pat : new String[]{"10111010000", "00001011101"}) {
                    for (int k = s.indexOf(pat); k >= 0; k = s.indexOf(pat, k + 1)) p += 40;
                }
            }
        }
        for (int y = 0; y + 1 < n; y++) for (int x = 0; x + 1 < n; x++) {
            boolean c = m[y][x];
            if (c == m[y][x + 1] && c == m[y + 1][x] && c == m[y + 1][x + 1]) p += 3;
        }
        int dark = 0;
        for (boolean[] r : m) for (boolean b : r) if (b) dark++;
        int total = n * n;
        p += (int) (Math.ceil(Math.abs(dark * 20.0 - total * 10.0) / total) - 1) * 10;
        return p;
    }
}
