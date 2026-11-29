package gym.desktop;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Bộ sinh mã QR chuẩn ISO/IEC 18004 (Byte mode, ECC Level L, Version 1–10) viết thuần Java,
 * không cần thư viện ngoài. Quét được trực tiếp bằng Camera iOS/Android và Zalo.
 */
public final class QrCode {
    // Tổng số byte dữ liệu và byte sửa lỗi ECC Level L cho Version 1..10
    private static final int[] DATA_CODEWORDS = {0, 19, 34, 55, 80, 108, 136, 156, 194, 232, 274};
    private static final int[] ECC_PER_BLOCK  = {0,  7, 10, 15, 20,  26,  18,  20,  24,  30,  18};
    private static final int[] NUM_BLOCKS     = {0,  1,  1,  1,  1,   1,   2,   2,   2,   2,   4};
    private static final int[] ALIGN_POS      = {0,  0, 18, 22, 26,  30,  34,  22,  24,  26,  28};

    private QrCode() {}

    public static BufferedImage render(String text, int scale) {
        boolean[][] m = encode(text);
        int n = m.length;
        int quiet = 4;
        int imgSize = (n + 2 * quiet) * scale;
        BufferedImage img = new BufferedImage(imgSize, imgSize, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, imgSize, imgSize);
        g.setColor(Color.BLACK);
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (m[y][x]) g.fillRect((x + quiet) * scale, (y + quiet) * scale, scale, scale);
            }
        }
        g.dispose();
        return img;
    }

    public static boolean[][] encode(String text) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        int ver = 1;
        while (ver <= 10) {
            int capBits = DATA_CODEWORDS[ver] * 8;
            int headerBits = 4 + (ver <= 9 ? 8 : 16);
            if (headerBits + data.length * 8 <= capBits) break;
            ver++;
        }
        if (ver > 10) throw new IllegalArgumentException("Nội dung QR quá dài: " + data.length + " byte");

        int totalDataBytes = DATA_CODEWORDS[ver];
        int[] bits = new int[totalDataBytes * 8];
        int bitPos = 0;

        // Mode indicator: Byte = 0100
        bitPos = putBits(bits, bitPos, 0b0100, 4);
        // Character count
        bitPos = putBits(bits, bitPos, data.length, ver <= 9 ? 8 : 16);
        for (byte b : data) bitPos = putBits(bits, bitPos, b & 0xFF, 8);
        // Terminator
        int rem = totalDataBytes * 8 - bitPos;
        bitPos = putBits(bits, bitPos, 0, Math.min(4, rem));
        while (bitPos % 8 != 0) bits[bitPos++] = 0;

        byte[] codewords = new byte[totalDataBytes];
        for (int i = 0; i < bitPos / 8; i++) {
            int v = 0;
            for (int j = 0; j < 8; j++) v = (v << 1) | bits[i * 8 + j];
            codewords[i] = (byte) v;
        }
        for (int i = bitPos / 8, k = 0; i < totalDataBytes; i++, k++) {
            codewords[i] = (byte) ((k & 1) == 0 ? 0xEC : 0x11);
        }

        // Chia block + sinh mã sửa lỗi Reed-Solomon
        int blocks = NUM_BLOCKS[ver];
        int eccLen = ECC_PER_BLOCK[ver];
        int shortLen = totalDataBytes / blocks;
        int numLong = totalDataBytes % blocks;
        byte[][] dataBlocks = new byte[blocks][];
        byte[][] eccBlocks = new byte[blocks][];
        byte[] gen = rsGenerator(eccLen);

        int off = 0;
        for (int b = 0; b < blocks; b++) {
            int len = shortLen + (b >= blocks - numLong ? 1 : 0);
            dataBlocks[b] = Arrays.copyOfRange(codewords, off, off + len);
            eccBlocks[b] = rsRemainder(dataBlocks[b], gen);
            off += len;
        }

        byte[] finalBytes = new byte[totalDataBytes + blocks * eccLen];
        int fp = 0;
        int maxDataLen = shortLen + (numLong > 0 ? 1 : 0);
        for (int i = 0; i < maxDataLen; i++) {
            for (int b = 0; b < blocks; b++) {
                if (i < dataBlocks[b].length) finalBytes[fp++] = dataBlocks[b][i];
            }
        }
        for (int i = 0; i < eccLen; i++) {
            for (int b = 0; b < blocks; b++) {
                finalBytes[fp++] = eccBlocks[b][i];
            }
        }

        int size = ver * 4 + 17;
        boolean[][] modules = new boolean[size][size];
        boolean[][] isFunction = new boolean[size][size];

        drawFunctionPatterns(modules, isFunction, ver, size);
        placeDataBits(modules, isFunction, finalBytes, size);

        // Chọn mask có điểm phạt thấp nhất
        int bestMask = 0;
        int bestScore = Integer.MAX_VALUE;
        for (int mask = 0; mask < 8; mask++) {
            boolean[][] cand = copy(modules);
            applyMask(cand, isFunction, mask, size);
            drawFormatBits(cand, mask, size);
            int score = penaltyScore(cand, size);
            if (score < bestScore) {
                bestScore = score;
                bestMask = mask;
            }
        }
        applyMask(modules, isFunction, bestMask, size);
        drawFormatBits(modules, bestMask, size);
        return modules;
    }

    private static int putBits(int[] bits, int pos, int val, int len) {
        for (int i = len - 1; i >= 0; i--) bits[pos++] = (val >>> i) & 1;
        return pos;
    }

    private static void drawFunctionPatterns(boolean[][] m, boolean[][] fn, int ver, int size) {
        for (int i = 0; i < size; i++) {
            setFn(m, fn, 6, i, i % 2 == 0);
            setFn(m, fn, i, 6, i % 2 == 0);
        }
        drawFinder(m, fn, 3, 3, size);
        drawFinder(m, fn, size - 4, 3, size);
        drawFinder(m, fn, 3, size - 4, size);

        if (ver >= 2) {
            int pos = ALIGN_POS[ver];
            int[] coords = ver <= 6 ? new int[]{6, pos} : new int[]{6, (6 + pos) / 2, pos};
            for (int y : coords) {
                for (int x : coords) {
                    if ((x == 6 && y == 6) || (x == 6 && y == pos) || (x == pos && y == 6)) continue;
                    drawAlignment(m, fn, x, y);
                }
            }
        }
        // Format reservation
        for (int i = 0; i <= 8; i++) {
            if (i != 6) {
                fn[8][i] = true;
                fn[i][8] = true;
            }
        }
        for (int i = size - 8; i < size; i++) {
            fn[8][i] = true;
            fn[i][8] = true;
        }
        setFn(m, fn, 8, size - 8, true); // Dark module

        // Version info (ver >= 7)
        if (ver >= 7) {
            int rem = ver;
            for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
            int bits = (ver << 12) | rem;
            for (int i = 0; i < 18; i++) {
                boolean bit = ((bits >>> i) & 1) != 0;
                int a = size - 11 + i % 3;
                int b = i / 3;
                setFn(m, fn, a, b, bit);
                setFn(m, fn, b, a, bit);
            }
        }
    }

    private static void drawFinder(boolean[][] m, boolean[][] fn, int cx, int cy, int size) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx, y = cy + dy;
                if (x < 0 || y < 0 || x >= size || y >= size) continue;
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                setFn(m, fn, x, y, dist != 2 && dist != 4);
            }
        }
    }

    private static void drawAlignment(boolean[][] m, boolean[][] fn, int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                setFn(m, fn, cx + dx, cy + dy, dist != 1);
            }
        }
    }

    private static void setFn(boolean[][] m, boolean[][] fn, int x, int y, boolean val) {
        m[y][x] = val;
        fn[y][x] = true;
    }

    private static void placeDataBits(boolean[][] m, boolean[][] fn, byte[] data, int size) {
        int bitIdx = 0;
        int totalBits = data.length * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = ((right + 1) & 2) == 0;
                    int y = upward ? size - 1 - vert : vert;
                    if (!fn[y][x] && bitIdx < totalBits) {
                        m[y][x] = ((data[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) != 0;
                        bitIdx++;
                    }
                }
            }
        }
    }

    private static void applyMask(boolean[][] m, boolean[][] fn, int mask, int size) {
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (fn[y][x]) continue;
                boolean inv = switch (mask) {
                    case 0 -> (x + y) % 2 == 0;
                    case 1 -> y % 2 == 0;
                    case 2 -> x % 3 == 0;
                    case 3 -> (x + y) % 3 == 0;
                    case 4 -> (x / 3 + y / 2) % 2 == 0;
                    case 5 -> (x * y) % 2 + (x * y) % 3 == 0;
                    case 6 -> ((x * y) % 2 + (x * y) % 3) % 2 == 0;
                    default -> ((x + y) % 2 + (x * y) % 3) % 2 == 0;
                };
                if (inv) m[y][x] = !m[y][x];
            }
        }
    }

    private static void drawFormatBits(boolean[][] m, int mask, int size) {
        // ECC Level L = 01
        int data = (0b01 << 3) | mask;
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = ((data << 10) | rem) ^ 0x5412;
        for (int i = 0; i <= 5; i++) m[8][i] = bit(bits, i);
        m[8][7] = bit(bits, 6);
        m[8][8] = bit(bits, 7);
        m[7][8] = bit(bits, 8);
        for (int i = 9; i < 15; i++) m[14 - i][8] = bit(bits, i);
        for (int i = 0; i < 8; i++) m[8][size - 1 - i] = bit(bits, i);
        for (int i = 8; i < 15; i++) m[size - 15 + i][8] = bit(bits, i);
        m[size - 8][8] = true;
    }

    private static boolean bit(int val, int i) {
        return ((val >>> i) & 1) != 0;
    }

    private static int penaltyScore(boolean[][] m, int size) {
        int score = 0;
        for (int y = 0; y < size; y++) {
            int run = 1;
            for (int x = 1; x < size; x++) {
                if (m[y][x] == m[y][x - 1]) {
                    run++;
                    if (run == 5) score += 3;
                    else if (run > 5) score++;
                } else run = 1;
            }
        }
        for (int x = 0; x < size; x++) {
            int run = 1;
            for (int y = 1; y < size; y++) {
                if (m[y][x] == m[y - 1][x]) {
                    run++;
                    if (run == 5) score += 3;
                    else if (run > 5) score++;
                } else run = 1;
            }
        }
        for (int y = 0; y < size - 1; y++) {
            for (int x = 0; x < size - 1; x++) {
                boolean c = m[y][x];
                if (c == m[y][x + 1] && c == m[y + 1][x] && c == m[y + 1][x + 1]) score += 3;
            }
        }
        return score;
    }

    private static byte[] rsGenerator(int degree) {
        byte[] result = new byte[degree];
        result[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                result[j] = (byte) gfMul(result[j] & 0xFF, root);
                if (j + 1 < degree) result[j] ^= result[j + 1];
            }
            root = gfMul(root, 0x02);
        }
        return result;
    }

    private static byte[] rsRemainder(byte[] data, byte[] gen) {
        byte[] res = new byte[gen.length];
        for (byte b : data) {
            int factor = (b ^ res[0]) & 0xFF;
            System.arraycopy(res, 1, res, 0, res.length - 1);
            res[res.length - 1] = 0;
            for (int i = 0; i < res.length; i++) {
                res[i] ^= (byte) gfMul(gen[i] & 0xFF, factor);
            }
        }
        return res;
    }

    private static int gfMul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            if (((y >>> i) & 1) != 0) z ^= x;
        }
        return z;
    }

    private static boolean[][] copy(boolean[][] src) {
        boolean[][] dst = new boolean[src.length][];
        for (int i = 0; i < src.length; i++) dst[i] = src[i].clone();
        return dst;
    }
}
