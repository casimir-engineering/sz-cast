package com.intuition.szcast;

import android.graphics.Bitmap;

/**
 * Finds black bars around a video in one frame of the phone screen.
 *
 * A bar has to be black (brightest colour channel at most 12 of 255), start at the very edge of the
 * screen, and stay at the same black level as that edge line. Dark scenes are rarely that dark and are
 * never that even, so they are not mistaken for bars. Measured on a real video: bars read about 9,
 * the dark scene next to them 13 to 17.
 */
final class BarDetector {
    private static final int BLACK = 12;
    private static final int LEVEL_DRIFT = 1;      // how far a bar line's black level may differ from the edge line
    // A row is a bar when nearly all of it is black, so subtitles in a letterbox bar are kept.
    private static final float ROW_DARK_SHARE = 0.97f;
    // Columns tolerate more: floating buttons the phone draws on the sides must not hide a side bar.
    private static final float COL_DARK_SHARE = 0.85f;
    private static final float MIN_KEPT = 0.4f;    // never keep less than this share of the width or height

    /**
     * Crop margins (left, top, right, bottom) as fractions of the frame,
     * or null when the result would be implausible (a black screen, a dark fade).
     */
    static float[] detect(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        // Per row and per column: how many pixels sit at each black level 0..BLACK.
        int[][] rowHist = new int[h][BLACK + 1], colHist = new int[w][BLACK + 1];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int p = px[y * w + x];
                int v = Math.max((p >> 16) & 255, Math.max((p >> 8) & 255, p & 255));
                if (v <= BLACK) { rowHist[y][v]++; colHist[x][v]++; }
            }
        }
        int top = scan(rowHist, 0, 1, h, w, ROW_DARK_SHARE);
        int bottom = scan(rowHist, h - 1, -1, h, w, ROW_DARK_SHARE);
        int left = scan(colHist, 0, 1, w, h, COL_DARK_SHARE);
        int right = scan(colHist, w - 1, -1, w, h, COL_DARK_SHARE);
        if (h - top - bottom < MIN_KEPT * h || w - left - right < MIN_KEPT * w) return null;

        // Trim one more sample so a soft edge line does not show.
        return new float[]{
                left > 0 ? (left + 1f) / w : 0, top > 0 ? (top + 1f) / h : 0,
                right > 0 ? (right + 1f) / w : 0, bottom > 0 ? (bottom + 1f) / h : 0};
    }

    /** Number of lines, from one edge inward, that are black and at the edge line's black level. */
    private static int scan(int[][] hist, int start, int step, int count, int length, float share) {
        int ref = -1, n = 0;
        for (int i = start; n < count; i += step, n++) {
            int[] hl = hist[i];
            int dark = 0;
            for (int c : hl) dark += c;
            if (dark < share * length) break;
            int median = 0;
            for (int acc = 0; median <= BLACK; median++) { acc += hl[median]; if (acc * 2 >= dark) break; }
            if (ref < 0) ref = median;
            else if (Math.abs(median - ref) > LEVEL_DRIFT) break;
        }
        return n;
    }

    static boolean close(float[] a, float[] b) {
        if (a == null || b == null) return false;
        for (int i = 0; i < 4; i++) if (Math.abs(a[i] - b[i]) > 0.006f) return false;
        return true;
    }
}
