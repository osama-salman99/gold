package work.osmosis.gold.read;

import java.awt.image.BufferedImage;

/** Packed 0xRRGGBB pixels of a picture, read once so the rest of the reader can index them cheaply. */
final class Img {
    final int w;
    final int h;
    final int[] px;

    Img(BufferedImage image) {
        w = image.getWidth();
        h = image.getHeight();
        px = image.getRGB(0, 0, w, h, null, 0, w);
    }

    int rgb(int x, int y) {
        return px[y * w + x] & 0xFFFFFF;
    }

    static int r(int c) {
        return (c >> 16) & 0xFF;
    }

    static int g(int c) {
        return (c >> 8) & 0xFF;
    }

    static int b(int c) {
        return c & 0xFF;
    }

    static int dist(int a, int b) {
        return Math.abs(r(a) - r(b)) + Math.abs(g(a) - g(b)) + Math.abs(b(a) - b(b));
    }

    static int luma(int c) {
        return (r(c) * 299 + g(c) * 587 + b(c) * 114) / 1000;
    }

    /** The most common colour in a rectangle, after rounding each channel to 8 levels' worth of buckets. */
    int dominant(int x0, int y0, int x1, int y1) {
        int[] counts = new int[32 * 32 * 32];
        long[] sums = new long[32 * 32 * 32 * 3];
        for (int y = Math.max(0, y0); y <= Math.min(h - 1, y1); y++) {
            for (int x = Math.max(0, x0); x <= Math.min(w - 1, x1); x++) {
                int c = rgb(x, y);
                int k = (r(c) >> 3) * 1024 + (g(c) >> 3) * 32 + (b(c) >> 3);
                counts[k]++;
                sums[k * 3] += r(c);
                sums[k * 3 + 1] += g(c);
                sums[k * 3 + 2] += b(c);
            }
        }
        int best = 0;
        for (int k = 1; k < counts.length; k++) {
            if (counts[k] > counts[best]) {
                best = k;
            }
        }
        int n = Math.max(1, counts[best]);
        return (int) (sums[best * 3] / n) << 16 | (int) (sums[best * 3 + 1] / n) << 8 | (int) (sums[best * 3 + 2] / n);
    }
}
