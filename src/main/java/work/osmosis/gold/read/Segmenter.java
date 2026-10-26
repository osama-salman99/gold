package work.osmosis.gold.read;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Cuts the text inside a rectangle of flat background into glyphs: every pixel gets an "ink" level from its colour
 * distance to the background, pixels at half ink or more form 8-connected blobs, and blobs stacked above each other
 * (the two dots of a colon, a letter and its dots) are joined into one glyph.
 */
final class Segmenter {
    private Segmenter() {
    }

    /**
     * @param bg      background colour
     * @param full    colour distance that counts as full ink (anything closer to bg than full/4 counts as none)
     * @param minArea blobs smaller than this many pixels are noise
     */
    static List<Glyph> glyphs(Img im, int x0, int y0, int x1, int y1, int bg, int full, int minArea) {
        return glyphs(im, x0, y0, x1, y1, bg, full, minArea, 0);
    }

    /**
     * @param splitAspect when above 0, blobs wider than this times their height are cut at their faintest column
     *                    (repeatedly), which separates characters that touch in small pictures
     */
    static List<Glyph> glyphs(Img im, int x0, int y0, int x1, int y1, int bg, int full, int minArea,
                              double splitAspect) {
        x0 = Math.max(0, x0);
        y0 = Math.max(0, y0);
        x1 = Math.min(im.w - 1, x1);
        y1 = Math.min(im.h - 1, y1);
        int w = x1 - x0 + 1;
        int h = y1 - y0 + 1;
        if (w < 4 || h < 4) {
            return List.of();
        }
        float lo = full * 0.25f;
        float hi = full * 0.75f;
        float[] ink = new float[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float d = Img.dist(im.rgb(x0 + x, y0 + y), bg);
                ink[y * w + x] = Math.max(0f, Math.min(1f, (d - lo) / (hi - lo)));
            }
        }
        int[] label = new int[w * h];
        int[] stack = new int[w * h];
        List<int[]> boxes = new ArrayList<>(); // x0,y0,x1,y1,area,label
        int next = 0;
        for (int start = 0; start < w * h; start++) {
            if (label[start] != 0 || ink[start] < 0.5f) {
                continue;
            }
            next++;
            int sp = 0;
            stack[sp++] = start;
            label[start] = next;
            int bx0 = w, by0 = h, bx1 = -1, by1 = -1, area = 0;
            while (sp > 0) {
                int p = stack[--sp];
                int px = p % w;
                int py = p / w;
                area++;
                bx0 = Math.min(bx0, px);
                bx1 = Math.max(bx1, px);
                by0 = Math.min(by0, py);
                by1 = Math.max(by1, py);
                for (int dy = -1; dy <= 1; dy++) {
                    int ny = py + dy;
                    if (ny < 0 || ny >= h) {
                        continue;
                    }
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = px + dx;
                        if (nx < 0 || nx >= w) {
                            continue;
                        }
                        int q = ny * w + nx;
                        if (label[q] == 0 && ink[q] >= 0.5f) {
                            label[q] = next;
                            stack[sp++] = q;
                        }
                    }
                }
            }
            boolean touchesTopAndBottom = by0 == 0 && by1 == h - 1;
            boolean touchesSide = bx0 == 0 || bx1 == w - 1;
            if (area >= minArea && !touchesTopAndBottom && !touchesSide) {
                boxes.add(new int[] {bx0, by0, bx1, by1, area, next});
            }
        }
        if (splitAspect > 0 && !boxes.isEmpty()) {
            // only blobs of about full text height are cut, never hyphens, dots or short letters
            int max = boxes.stream().mapToInt(a -> a[3] - a[1] + 1).max().getAsInt();
            int[] heights = boxes.stream().mapToInt(a -> a[3] - a[1] + 1).filter(v -> v >= max / 2).sorted().toArray();
            int tall = heights[heights.length / 2];
            List<int[]> cut = new ArrayList<>();
            for (int[] bx : boxes) {
                if (bx[3] - bx[1] + 1 >= 0.8 * tall) {
                    split(label, w, bx[5], bx[0], bx[1], bx[2], bx[3], splitAspect, 0.8 * tall, cut);
                } else {
                    cut.add(bx);
                }
            }
            boxes = cut;
        }
        boxes.sort(Comparator.comparingInt(a -> a[0]));
        // join blobs that are stacked: horizontal overlap of at least 60% of the narrower one
        List<int[]> merged = new ArrayList<>();
        for (int[] bx : boxes) {
            boolean joined = false;
            for (int[] m : merged) {
                int overlap = Math.min(m[2], bx[2]) - Math.max(m[0], bx[0]) + 1;
                int narrow = Math.min(m[2] - m[0] + 1, bx[2] - bx[0] + 1);
                int gap = Math.max(m[1], bx[1]) - Math.min(m[3], bx[3]) - 1;
                int shorter = Math.min(m[3] - m[1] + 1, bx[3] - bx[1] + 1);
                if (overlap >= 0.6 * narrow && gap <= 2 * shorter + 1) {
                    m[0] = Math.min(m[0], bx[0]);
                    m[1] = Math.min(m[1], bx[1]);
                    m[2] = Math.max(m[2], bx[2]);
                    m[3] = Math.max(m[3], bx[3]);
                    m[4] += bx[4];
                    joined = true;
                    break;
                }
            }
            if (!joined) {
                merged.add(bx.clone());
            }
        }
        merged.sort(Comparator.comparingInt(a -> a[0]));
        List<Glyph> out = new ArrayList<>(merged.size());
        for (int[] m : merged) {
            out.add(make(im, ink, w, x0, y0, m[0], m[1], m[2], m[3]));
        }
        return out;
    }

    /** Adds the blob's box, cut at its faintest columns while it is wider than splitAspect times its height. */
    private static void split(int[] label, int stride, int id, int bx0, int by0, int bx1, int by1,
                              double splitAspect, double minHeight, List<int[]> out) {
        // tighten the box to the blob's pixels in these columns
        int ty0 = Integer.MAX_VALUE, ty1 = -1, area = 0;
        for (int y = by0; y <= by1; y++) {
            for (int x = bx0; x <= bx1; x++) {
                if (label[y * stride + x] == id) {
                    ty0 = Math.min(ty0, y);
                    ty1 = Math.max(ty1, y);
                    area++;
                }
            }
        }
        if (ty1 < 0) {
            return;
        }
        int w = bx1 - bx0 + 1;
        int h = ty1 - ty0 + 1;
        int minPiece = Math.max(2, (int) Math.round(h * 0.2));
        if (w <= splitAspect * h || w < 2 * minPiece + 1 || h < minHeight) {
            out.add(new int[] {bx0, ty0, bx1, ty1, area});
            return;
        }
        // the cut goes through the column with the least ink; a column crossing two or more separate strokes is
        // the inside of a character (the hollow of a 0, the bars of a 5), so those come last
        int best = -1, bestCost = Integer.MAX_VALUE;
        for (int x = bx0 + minPiece; x <= bx1 - minPiece; x++) {
            int sum = 0, strokes = 0;
            boolean in = false;
            for (int y = ty0; y <= ty1; y++) {
                boolean ink = label[y * stride + x] == id;
                if (ink) {
                    sum++;
                    if (!in) {
                        strokes++;
                    }
                }
                in = ink;
            }
            int cost = sum + (strokes >= 2 ? h : 0);
            if (cost < bestCost) {
                bestCost = cost;
                best = x;
            }
        }
        split(label, stride, id, bx0, ty0, best - 1, ty1, splitAspect, minHeight, out);
        split(label, stride, id, best + 1, ty0, bx1, ty1, splitAspect, minHeight, out);
    }

    /** One glyph made of all the ink inside a box, for a character the cutter split into pieces; null if empty. */
    static Glyph region(Img im, int x0, int y0, int x1, int y1, int bg, int full) {
        x0 = Math.max(0, x0);
        y0 = Math.max(0, y0);
        x1 = Math.min(im.w - 1, x1);
        y1 = Math.min(im.h - 1, y1);
        int w = x1 - x0 + 1;
        int h = y1 - y0 + 1;
        if (w < 1 || h < 1) {
            return null;
        }
        float lo = full * 0.25f;
        float hi = full * 0.75f;
        float[] ink = new float[w * h];
        int gx0 = w, gy0 = h, gx1 = -1, gy1 = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float d = Img.dist(im.rgb(x0 + x, y0 + y), bg);
                float v = Math.max(0f, Math.min(1f, (d - lo) / (hi - lo)));
                ink[y * w + x] = v;
                if (v >= 0.5f) {
                    gx0 = Math.min(gx0, x);
                    gy0 = Math.min(gy0, y);
                    gx1 = Math.max(gx1, x);
                    gy1 = Math.max(gy1, y);
                }
            }
        }
        return gx1 < 0 ? null : make(im, ink, w, x0, y0, gx0, gy0, gx1, gy1);
    }

    private static Glyph make(Img im, float[] ink, int stride, int ox, int oy, int gx0, int gy0, int gx1, int gy1) {
        int w = gx1 - gx0 + 1;
        int h = gy1 - gy0 + 1;
        long sr = 0, sg = 0, sb = 0;
        int n = 0;
        for (int y = gy0; y <= gy1; y++) {
            for (int x = gx0; x <= gx1; x++) {
                if (ink[y * stride + x] >= 0.75f) {
                    int c = im.rgb(ox + x, oy + y);
                    sr += Img.r(c);
                    sg += Img.g(c);
                    sb += Img.b(c);
                    n++;
                }
            }
        }
        n = Math.max(1, n);
        // area-average the ink onto the grid, one axis at a time
        float[] rows = new float[h * Glyph.GW];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float v = ink[(gy0 + y) * stride + gx0 + x];
                if (v == 0f) {
                    continue;
                }
                spread(v, x, w, Glyph.GW, rows, y * Glyph.GW, 1);
            }
        }
        float[] grid = new float[Glyph.GW * Glyph.GH];
        for (int y = 0; y < h; y++) {
            for (int cx = 0; cx < Glyph.GW; cx++) {
                float v = rows[y * Glyph.GW + cx];
                if (v != 0f) {
                    spread(v, y, h, Glyph.GH, grid, cx, Glyph.GW);
                }
            }
        }
        normalise(grid);
        return new Glyph(ox + gx0, oy + gy0, ox + gx1, oy + gy1, (int) (sr / n), (int) (sg / n), (int) (sb / n), grid);
    }

    /** Adds pixel i (of n) with value v to the cells (of m) it overlaps, weighted by overlap. */
    private static void spread(float v, int i, int n, int m, float[] out, int base, int step) {
        double a = (double) i * m / n;
        double e = (double) (i + 1) * m / n;
        int c = (int) a;
        while (a < e - 1e-9 && c < m) {
            double end = Math.min(e, c + 1);
            out[base + c * step] += (float) (v * (end - a));
            a = end;
            c++;
        }
    }

    static void normalise(float[] v) {
        double mean = 0;
        for (float f : v) {
            mean += f;
        }
        mean /= v.length;
        double norm = 0;
        for (int i = 0; i < v.length; i++) {
            v[i] -= (float) mean;
            norm += v[i] * v[i];
        }
        norm = Math.sqrt(norm);
        if (norm > 1e-9) {
            for (int i = 0; i < v.length; i++) {
                v[i] /= (float) norm;
            }
        }
    }
}
