package com.airtv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import java.nio.charset.StandardCharsets;

/**
 * Zero-dependency pure-Java ISO/IEC 18004 QR Code encoder (Version 3-L, 29x29 modules, up to 53 UTF-8 bytes)
 * with Reed-Solomon GF(256) error correction and automatic optimal mask selection.
 */
public final class QrCodeView extends View {

    private static final int SIZE = 29;
    private static final int DATA_CODEWORDS = 55;
    private static final int EC_CODEWORDS = 15;

    private final boolean[][] modules;
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint darkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bgRect = new RectF();

    public QrCodeView(Context ctx, String text) {
        super(ctx);
        this.modules = encodeVersion3L(text != null ? text : "");
        setWillNotDraw(false);
        bgPaint.setColor(0xFFF8FAFC);
        darkPaint.setColor(0xFF090A0D);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        float side = Math.min(w, h);
        if (side <= 0) return;

        float ox = (w - side) * 0.5f;
        float oy = (h - side) * 0.5f;
        bgRect.set(ox, oy, ox + side, oy + side);
        float rad = Ui.dpf(getContext(), 14);
        c.drawRoundRect(bgRect, rad, rad, bgPaint);

        int quiet = 4;
        float cell = side / (SIZE + quiet * 2f);
        float startX = ox + quiet * cell;
        float startY = oy + quiet * cell;
        for (int r = 0; r < SIZE; r++) {
            for (int col = 0; col < SIZE; col++) {
                if (modules[r][col]) {
                    float l = startX + col * cell;
                    float t = startY + r * cell;
                    c.drawRect(l, t, l + cell + 0.4f, t + cell + 0.4f, darkPaint);
                }
            }
        }
    }

    private static boolean[][] encodeVersion3L(String text) {
        byte[] raw = text.getBytes(StandardCharsets.UTF_8);
        int len = Math.min(raw.length, DATA_CODEWORDS - 2);

        // 1. Build bit stream: Mode 0100 (Byte), 8-bit length, payload, terminator, pad bytes
        byte[] data = new byte[DATA_CODEWORDS];
        int bitPos = 0;
        bitPos = putBits(data, bitPos, 0b0100, 4);
        bitPos = putBits(data, bitPos, len, 8);
        for (int i = 0; i < len; i++) {
            bitPos = putBits(data, bitPos, raw[i] & 0xFF, 8);
        }
        bitPos = putBits(data, bitPos, 0, Math.min(4, DATA_CODEWORDS * 8 - bitPos));
        while ((bitPos & 7) != 0) bitPos++;
        int byteIdx = bitPos / 8;
        int padIdx = 0;
        while (byteIdx < DATA_CODEWORDS) {
            data[byteIdx++] = (byte) ((padIdx++ & 1) == 0 ? 0xEC : 0x11);
        }

        // 2. Compute 15 Reed-Solomon EC bytes over GF(256) poly 0x11D
        byte[] ec = computeReedSolomon(data, EC_CODEWORDS);
        byte[] all = new byte[DATA_CODEWORDS + EC_CODEWORDS];
        System.arraycopy(data, 0, all, 0, DATA_CODEWORDS);
        System.arraycopy(ec, 0, all, DATA_CODEWORDS, EC_CODEWORDS);

        // 3. Place function patterns and track reserved cells
        boolean[][] base = new boolean[SIZE][SIZE];
        boolean[][] func = new boolean[SIZE][SIZE];
        placeFinder(base, func, 0, 0);
        placeFinder(base, func, 0, SIZE - 7);
        placeFinder(base, func, SIZE - 7, 0);
        placeAlignment(base, func, 22, 22);

        for (int i = 8; i < SIZE - 8; i++) {
            boolean dark = (i & 1) == 0;
            base[6][i] = dark; func[6][i] = true;
            base[i][6] = dark; func[i][6] = true;
        }
        // Dark module
        base[4 * 3 + 9][8] = true;
        func[4 * 3 + 9][8] = true;
        // Reserve format info cells
        reserveFormatInfo(func);

        // 4. Zigzag data placement
        int bitIdx = 0;
        int totalBits = all.length * 8;
        boolean upward = true;
        for (int col = SIZE - 1; col >= 1; col -= 2) {
            if (col == 6) col--;
            for (int step = 0; step < SIZE; step++) {
                int r = upward ? (SIZE - 1 - step) : step;
                for (int dx = 0; dx < 2; dx++) {
                    int c = col - dx;
                    if (!func[r][c]) {
                        boolean bit = false;
                        if (bitIdx < totalBits) {
                            bit = ((all[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) != 0;
                            bitIdx++;
                        }
                        base[r][c] = bit;
                    }
                }
            }
            upward = !upward;
        }

        // 5. Evaluate all 8 masks and pick lowest penalty
        boolean[][] best = null;
        int bestPenalty = Integer.MAX_VALUE;
        for (int mask = 0; mask < 8; mask++) {
            boolean[][] cand = applyMaskAndFormat(base, func, mask);
            int pen = computePenalty(cand);
            if (pen < bestPenalty) {
                bestPenalty = pen;
                best = cand;
            }
        }
        return best != null ? best : base;
    }

    private static int putBits(byte[] buf, int bitPos, int value, int count) {
        for (int i = count - 1; i >= 0; i--) {
            if (((value >>> i) & 1) != 0) {
                buf[bitPos >>> 3] |= (1 << (7 - (bitPos & 7)));
            }
            bitPos++;
        }
        return bitPos;
    }

    private static byte[] computeReedSolomon(byte[] data, int ecLen) {
        int[] gen = new int[ecLen + 1];
        gen[0] = 1;
        int root = 1;
        for (int i = 0; i < ecLen; i++) {
            for (int j = i + 1; j >= 1; j--) {
                gen[j] = gen[j] ^ gfMul(gen[j - 1], root);
            }
            root = gfMul(root, 2);
        }
        int[] rem = new int[ecLen];
        for (byte b : data) {
            int factor = (b & 0xFF) ^ rem[0];
            System.arraycopy(rem, 1, rem, 0, ecLen - 1);
            rem[ecLen - 1] = 0;
            for (int j = 0; j < ecLen; j++) {
                rem[j] ^= gfMul(gen[j + 1], factor);
            }
        }
        byte[] out = new byte[ecLen];
        for (int i = 0; i < ecLen; i++) out[i] = (byte) rem[i];
        return out;
    }

    private static int gfMul(int a, int b) {
        int res = 0;
        for (int i = 0; i < 8; i++) {
            if ((b & 1) != 0) res ^= a;
            boolean hi = (a & 0x80) != 0;
            a = (a << 1) & 0xFF;
            if (hi) a ^= 0x1D;
            b >>>= 1;
        }
        return res;
    }

    private static void placeFinder(boolean[][] m, boolean[][] f, int top, int left) {
        for (int dr = -1; dr <= 7; dr++) {
            for (int dc = -1; dc <= 7; dc++) {
                int r = top + dr, c = left + dc;
                if (r < 0 || r >= SIZE || c < 0 || c >= SIZE) continue;
                boolean dark = dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6
                        && (dr == 0 || dr == 6 || dc == 0 || dc == 6
                        || (dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4));
                m[r][c] = dark;
                f[r][c] = true;
            }
        }
    }

    private static void placeAlignment(boolean[][] m, boolean[][] f, int cr, int cc) {
        for (int dr = -2; dr <= 2; dr++) {
            for (int dc = -2; dc <= 2; dc++) {
                int r = cr + dr, c = cc + dc;
                boolean dark = Math.max(Math.abs(dr), Math.abs(dc)) != 1;
                m[r][c] = dark;
                f[r][c] = true;
            }
        }
    }

    private static void reserveFormatInfo(boolean[][] f) {
        for (int i = 0; i <= 8; i++) {
            f[8][i] = true;
            f[i][8] = true;
        }
        for (int i = SIZE - 8; i < SIZE; i++) {
            f[8][i] = true;
            f[i][8] = true;
        }
    }

    private static boolean[][] applyMaskAndFormat(boolean[][] base, boolean[][] func, int mask) {
        boolean[][] out = new boolean[SIZE][SIZE];
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                boolean v = base[r][c];
                if (!func[r][c] && maskBit(mask, r, c)) v = !v;
                out[r][c] = v;
            }
        }
        // EC level L = 01 (bits 4..3), mask (bits 2..0)
        int data5 = (0b01 << 3) | (mask & 7);
        int rem = data5 << 10;
        for (int i = 14; i >= 10; i--) {
            if (((rem >>> i) & 1) != 0) rem ^= (0x537 << (i - 10));
        }
        int fmt = ((data5 << 10) | rem) ^ 0x5412;

        int[] r1 = {8, 8, 8, 8, 8, 8, 8, 8, 7, 5, 4, 3, 2, 1, 0};
        int[] c1 = {0, 1, 2, 3, 4, 5, 7, 8, 8, 8, 8, 8, 8, 8, 8};
        int[] r2 = {SIZE - 1, SIZE - 2, SIZE - 3, SIZE - 4, SIZE - 5, SIZE - 6, SIZE - 7,
                8, 8, 8, 8, 8, 8, 8, 8};
        int[] c2 = {8, 8, 8, 8, 8, 8, 8,
                SIZE - 8, SIZE - 7, SIZE - 6, SIZE - 5, SIZE - 4, SIZE - 3, SIZE - 2, SIZE - 1};
        for (int i = 0; i < 15; i++) {
            boolean bit = ((fmt >>> (14 - i)) & 1) != 0;
            out[r1[i]][c1[i]] = bit;
            out[r2[i]][c2[i]] = bit;
        }
        return out;
    }

    private static boolean maskBit(int mask, int r, int c) {
        switch (mask) {
            case 0: return ((r + c) & 1) == 0;
            case 1: return (r & 1) == 0;
            case 2: return (c % 3) == 0;
            case 3: return ((r + c) % 3) == 0;
            case 4: return (((r / 2) + (c / 3)) & 1) == 0;
            case 5: return ((r * c) % 2) + ((r * c) % 3) == 0;
            case 6: return ((((r * c) % 2) + ((r * c) % 3)) & 1) == 0;
            case 7: return ((((r + c) % 2) + ((r * c) % 3)) & 1) == 0;
            default: return false;
        }
    }

    private static int computePenalty(boolean[][] m) {
        int pen = 0;
        for (int r = 0; r < SIZE; r++) {
            int run = 1;
            for (int c = 1; c < SIZE; c++) {
                if (m[r][c] == m[r][c - 1]) {
                    run++;
                } else {
                    if (run >= 5) pen += 3 + (run - 5);
                    run = 1;
                }
            }
            if (run >= 5) pen += 3 + (run - 5);
        }
        for (int c = 0; c < SIZE; c++) {
            int run = 1;
            for (int r = 1; r < SIZE; r++) {
                if (m[r][c] == m[r - 1][c]) {
                    run++;
                } else {
                    if (run >= 5) pen += 3 + (run - 5);
                    run = 1;
                }
            }
            if (run >= 5) pen += 3 + (run - 5);
        }
        for (int r = 0; r < SIZE - 1; r++) {
            for (int c = 0; c < SIZE - 1; c++) {
                boolean v = m[r][c];
                if (v == m[r][c + 1] && v == m[r + 1][c] && v == m[r + 1][c + 1]) pen += 3;
            }
        }
        return pen;
    }
}
