package work.osmosis.gold.read;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the parts of the current price picture (used since about April 2026): a gold header with a dark rounded
 * "date / time" pill, then a dark table whose three rows show the karat in white, the sell price in green and the
 * buy price in pink. Everything is found from colour, so scaled copies of the picture work the same.
 */
final class ModernLayout {
    /** One price row: its glyphs left to right. */
    record Row(int y0, int y1, List<Glyph> glyphs) {
    }

    record Found(List<Row> rows, Parse.Line dateLine) {
    }

    private ModernLayout() {
    }

    static boolean strictGreen(int c) {
        int r = Img.r(c), g = Img.g(c), b = Img.b(c);
        return g > r + 40 && g > b + 10 && g > 110;
    }

    static boolean strictPink(int c) {
        int r = Img.r(c), g = Img.g(c), b = Img.b(c);
        return r > g + 40 && b > g + 10 && r > 140;
    }

    /** Null when the picture does not look like this design. */
    static Found find(Img im) {
        int[] green = new int[im.h];
        int[] pink = new int[im.h];
        for (int y = 0; y < im.h; y++) {
            for (int x = 0; x < im.w; x++) {
                int c = im.rgb(x, y);
                if (strictGreen(c)) {
                    green[y]++;
                } else if (strictPink(c)) {
                    pink[y]++;
                }
            }
        }
        int minRun = Math.max(4, im.h / 100);
        List<int[]> gRuns = runs(green, 2, Math.max(1, im.h / 300), minRun);
        List<int[]> pRuns = runs(pink, 2, Math.max(1, im.h / 300), minRun);
        List<int[]> bands = new ArrayList<>();
        for (int[] g : gRuns) {
            for (int[] p : pRuns) {
                int overlap = Math.min(g[1], p[1]) - Math.max(g[0], p[0]);
                if (overlap > 0.6 * Math.min(g[1] - g[0], p[1] - p[0])) {
                    bands.add(new int[] {Math.min(g[0], p[0]), Math.max(g[1], p[1])});
                }
            }
        }
        if (bands.size() != 3) {
            return null;
        }
        List<Row> rows = new ArrayList<>();
        for (int[] band : bands) {
            int bh = band[1] - band[0] + 1;
            int y0 = band[0] - (int) Math.ceil(bh * 0.3);
            int y1 = band[1] + (int) Math.ceil(bh * 0.3);
            int bg = im.dominant(0, y0, im.w - 1, y1);
            int minArea = Math.max(2, bh * bh / 200);
            rows.add(new Row(band[0], band[1], Segmenter.glyphs(im, 0, y0, im.w - 1, y1, bg, 250, minArea, 1.1)));
        }
        return new Found(rows, dateLine(im, bands.get(0)[0]));
    }

    /** Colour of each glyph of a row: 'g' green, 'p' pink, 'w' white, '?' unclear. */
    static char[] colours(List<Glyph> gs) {
        char[] c = new char[gs.size()];
        for (int i = 0; i < c.length; i++) {
            Glyph g = gs.get(i);
            c[i] = g.greenish() ? 'g' : g.pinkish() ? 'p' : g.whitish() ? 'w' : '?';
        }
        // a small blurred glyph (the decimal dot) takes the colour of the glyphs on both sides when they agree
        for (int i = 1; i + 1 < c.length; i++) {
            if (c[i] == '?' && c[i - 1] == c[i + 1] && c[i - 1] != '?') {
                c[i] = c[i - 1];
            }
        }
        return c;
    }

    /** The white text inside the first wide colourless band above the table (the dark pill); empty if none. */
    private static Parse.Line dateLine(Img im, int tableTop) {
        int[] dark = new int[tableTop];
        for (int y = 0; y < tableTop; y++) {
            for (int x = 0; x < im.w; x++) {
                int c = im.rgb(x, y);
                int max = Math.max(Img.r(c), Math.max(Img.g(c), Img.b(c)));
                int min = Math.min(Img.r(c), Math.min(Img.g(c), Img.b(c)));
                // the pill and its white text are colourless; the gold around it is not
                if (max - min < 45 && min < 235) {
                    dark[y]++;
                }
            }
        }
        List<int[]> pills = runs(dark, (int) (im.w * 0.4), 1, Math.max(6, im.h / 60));
        if (pills.isEmpty()) {
            return new Parse.Line(List.of(), im, 0, 250);
        }
        int[] pill = pills.get(0);
        int bg = im.dominant(0, pill[0], im.w - 1, pill[1]);
        int ph = pill[1] - pill[0] + 1;
        int trim = Math.max(1, ph / 20); // the pill's blurred rim is not text
        return new Parse.Line(Segmenter.glyphs(im, 0, pill[0] + trim, im.w - 1, pill[1] - trim, bg, 250,
                Math.max(2, ph * ph / 800), 0.9), im, bg, 250);
    }

    /** Runs of consecutive indices whose count is at least min, joining gaps up to maxGap, at least minLen long. */
    static List<int[]> runs(int[] counts, int min, int maxGap, int minLen) {
        List<int[]> out = new ArrayList<>();
        int start = -1, last = -1;
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] >= min) {
                if (start >= 0 && i - last - 1 <= maxGap) {
                    last = i;
                } else {
                    if (start >= 0 && last - start + 1 >= minLen) {
                        out.add(new int[] {start, last});
                    }
                    start = i;
                    last = i;
                }
            }
        }
        if (start >= 0 && last - start + 1 >= minLen) {
            out.add(new int[] {start, last});
        }
        return out;
    }
}
