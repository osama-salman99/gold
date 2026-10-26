package work.osmosis.gold.read;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the parts of the white price picture used from about August 2024 to April 2026: the date line ("التاريخ:
 * dd-mm-yyyy", from mid 2025 also "الساعة: hh:mm" with the AM/PM letter), then a table with a gold header and three
 * or four rows of black text, each "buy price, sell price, karat label" from left to right (24K, 21K, 18K and from
 * March 2025 also 14K). Everything is found from colour and text lines, so scaled copies work the same.
 */
final class LegacyLayout {
    /** One table row: its glyphs left to right. */
    record Row(int y0, int y1, List<Glyph> glyphs) {
    }

    record Found(List<Row> rows, Parse.Line dateLine) {
    }

    /** Colour distance that counts as full ink for black text on white (the pale gold table border stays below half). */
    static final int FULL = 500;
    /** Blobs wider than this times their height are two digits touching (a bold "71" is about 1.1). */
    static final double SPLIT = 0.95;

    private LegacyLayout() {
    }

    static boolean gold(int c) {
        int r = Img.r(c), g = Img.g(c), b = Img.b(c);
        return r > 150 && r - b > 100 && g > b + 60 && r > g + 20;
    }

    static boolean dark(int c) {
        return Img.luma(c) < 100;
    }

    /** Null when the picture does not look like this design. */
    static Found find(Img im) {
        int[] gold = new int[im.h];
        int[] dark = new int[im.h];
        for (int y = 0; y < im.h; y++) {
            for (int x = 0; x < im.w; x++) {
                int c = im.rgb(x, y);
                if (gold(c)) {
                    gold[y]++;
                } else if (dark(c)) {
                    dark[y]++;
                }
            }
        }
        List<int[]> heads = ModernLayout.runs(gold, (int) (im.w * 0.3), Math.max(1, im.h / 200), Math.max(4, im.h / 60));
        if (heads.isEmpty()) {
            return null;
        }
        int[] head = heads.getFirst();
        List<int[]> lines = ModernLayout.runs(dark, 2, Math.max(1, im.h / 300), Math.max(4, im.h / 120));
        List<int[]> below = new ArrayList<>();
        int[] dateBand = null;
        for (int[] l : lines) {
            if (l[0] > head[1]) {
                below.add(l);
            } else if (l[1] < head[0]) {
                dateBand = l;
            }
        }
        if (below.size() < 3) {
            return null;
        }
        // the price rows: the first lines below the header, all about as tall as the first and evenly spaced
        int[] first = below.getFirst();
        int h0 = first[1] - first[0] + 1;
        if (first[0] - head[1] > 4 * h0) {
            return null;
        }
        List<int[]> bands = new ArrayList<>(List.of(first));
        double pitch = -1;
        for (int i = 1; i < below.size() && bands.size() < 4; i++) {
            int[] l = below.get(i);
            int lh = l[1] - l[0] + 1;
            double step = (l[0] + l[1]) / 2.0 - (below.get(i - 1)[0] + below.get(i - 1)[1]) / 2.0;
            if (lh < 0.75 * h0 || lh > 1.3 * h0 || (pitch > 0 && Math.abs(step / pitch - 1) > 0.15)) {
                break;
            }
            if (pitch < 0) {
                pitch = step;
            }
            bands.add(l);
        }
        if (bands.size() < 3 || pitch < 1.5 * h0) {
            return null;
        }
        List<Row> rows = new ArrayList<>();
        for (int[] band : bands) {
            int bh = band[1] - band[0] + 1;
            int y0 = band[0] - (int) Math.ceil(bh * 0.3);
            int y1 = band[1] + (int) Math.ceil(bh * 0.3);
            int bg = im.dominant(0, y0, im.w - 1, y1);
            rows.add(new Row(band[0], band[1], Segmenter.glyphs(im, 0, y0, im.w - 1, y1, bg, FULL, Math.max(2, bh * bh / 200), SPLIT)));
        }
        Parse.Line date = new Parse.Line(List.of(), im, 0, FULL);
        if (dateBand != null && head[0] - dateBand[1] <= 3 * (dateBand[1] - dateBand[0] + 1)) {
            int dh = dateBand[1] - dateBand[0] + 1;
            int y0 = dateBand[0] - Math.max(1, dh / 6);
            int y1 = dateBand[1] + Math.max(1, dh / 6);
            int bg = im.dominant(0, y0, im.w - 1, y1);
            date = new Parse.Line(Segmenter.glyphs(im, 0, y0, im.w - 1, y1, bg, FULL, Math.max(2, dh * dh / 800), 0.9), im, bg, FULL);
        }
        return new Found(rows, date);
    }
}
