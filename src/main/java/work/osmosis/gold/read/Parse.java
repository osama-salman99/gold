package work.osmosis.gold.read;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Turns glyphs into text by structure first and shape second: a price is only accepted where the glyphs form the
 * exact pattern digit-digit-dot-digit-digit-digit, a date only where they form dddd-dd-dd, a time only dd:dd. Every
 * digit must then match its template clearly, or nothing is returned.
 */
final class Parse {
    /** A digit must look at least this much like its template (1 = identical). */
    static final double MIN_SCORE = 0.80;
    /** ... and this much more like it than like any other character. */
    static final double MIN_MARGIN = 0.08;

    private Parse() {
    }

    /** Lowest score and margin seen while reading one picture, for tuning and reports. */
    static final class Trace {
        double minScore = 9;
        double minMargin = 9;
        /** Which picture design was recognised, once a reader has found its layout. */
        String design;
        final List<String> notes = new ArrayList<>();

        @Override
        public String toString() {
            return "min score " + minScore + ", min margin " + minMargin + ", " + notes;
        }
        Consumer<String> sink;

        void note(String s) {
            notes.add(s);
        }

        void saw(Templates.Match m) {
            minScore = Math.min(minScore, m.score());
            minMargin = Math.min(minMargin, m.margin());
        }
    }

    static double median(double[] v) {
        double[] c = v.clone();
        java.util.Arrays.sort(c);
        return c.length == 0 ? 0 : c[c.length / 2];
    }

    /** Height of full-size characters among these glyphs: the median of those at least 60% of the tallest. */
    static double textHeight(List<Glyph> gs) {
        int max = gs.stream().mapToInt(Glyph::height).max().orElse(0);
        return median(gs.stream().filter(g -> g.height() >= 0.6 * max).mapToDouble(Glyph::height).toArray());
    }

    static boolean tall(Glyph g, double h, double top, double bottom) {
        return g.height() >= 0.85 * h && g.height() <= 1.15 * h && g.aspect() >= 0.2 && g.aspect() <= 1.05
                && Math.abs(g.y0 - top) <= 0.15 * h && Math.abs(g.y1 - bottom) <= 0.15 * h;
    }

    static boolean dot(Glyph g, double h, double bottom) {
        return g.height() <= 0.35 * h && g.width() <= 0.4 * h && g.aspect() >= 0.4 && g.aspect() <= 2.0
                && Math.abs(g.y1 - bottom) <= 0.15 * h;
    }

    static boolean dash(Glyph g, double h, double top) {
        double mid = (g.cy() - top) / h;
        return g.height() <= 0.4 * h && g.width() >= 0.3 * h && g.width() <= 1.0 * h && g.aspect() >= 1.2
                && mid >= 0.3 && mid <= 0.75;
    }

    static boolean colon(Glyph g, double h, double top, double bottom) {
        return g.width() <= 0.4 * h && g.height() >= 0.3 * h && g.height() <= 0.85 * h
                && g.y0 - top >= 0.1 * h && Math.abs(g.y1 - bottom) <= 0.2 * h;
    }

    /** One digit from a template set, or null when it is not a clear match. */
    static String digit(Templates t, String set, Glyph g, Trace trace) {
        Templates.Match m = t.match(set, g);
        if (m.label() == null) {
            return null;
        }
        trace.saw(m);
        if (m.score() < MIN_SCORE || m.margin() < MIN_MARGIN || m.label().length() != 1
                || !Character.isDigit(m.label().charAt(0))) {
            trace.note("weak " + set + " glyph " + g + " best " + m);
            return null;
        }
        return m.label();
    }

    /**
     * The one price in these same-coloured glyphs: a word shaped like 93.600 (2 or 3 digits before the dot, 3
     * after). Null when there is not exactly one such word or any of its digits is unclear.
     */
    static String price(List<Glyph> gs, Templates t, String set, Trace trace) {
        List<Glyph> w = priceGlyphs(gs);
        if (w == null) {
            trace.note("no single price-shaped run in " + gs);
            return null;
        }
        return priceText(w, t, set, trace);
    }

    /** The text of a run already known to be price-shaped, or null if any digit is unclear. */
    static String priceText(List<Glyph> w, Templates t, String set, Trace trace) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < w.size(); i++) {
            if (i == w.size() - 4) {
                sb.append('.');
                continue;
            }
            String d = digit(t, set, w.get(i), trace);
            if (d == null) {
                return null;
            }
            sb.append(d);
        }
        return sb.toString();
    }

    /**
     * The glyphs of the one run shaped like 93.600 or 193.600 among these (sorted left to right), with no other
     * digit-sized glyph right next to it; null when there is not exactly one.
     */
    static List<Glyph> priceGlyphs(List<Glyph> gs) {
        List<List<Glyph>> runs = priceRuns(gs);
        return runs == null || runs.size() != 1 ? null : runs.getFirst();
    }

    /**
     * Every run shaped like 93.600 or 193.600 among these glyphs (sorted left to right), each with no other
     * digit-sized glyph right next to it; null when two such runs overlap, which means the line is ambiguous.
     */
    static List<List<Glyph>> priceRuns(List<Glyph> gs) {
        List<List<Glyph>> found = new ArrayList<>();
        if (gs.isEmpty()) {
            return found;
        }
        double h = textHeight(gs);
        for (int len = 6; len <= 7; len++) {
            for (int i = 0; i + len <= gs.size(); i++) {
                List<Glyph> w = gs.subList(i, i + len);
                if (!isPriceShape(w, h) || digitNear(gs, i - 1, w.getFirst(), h) || digitNear(gs, i + len, w.getLast(), h)) {
                    continue;
                }
                for (List<Glyph> f : found) {
                    if (f.getLast().x1 >= w.getFirst().x0 && w.getLast().x1 >= f.getFirst().x0) {
                        return null;
                    }
                }
                found.add(w);
            }
        }
        found.sort(java.util.Comparator.comparingInt(w -> w.getFirst().x0));
        return found;
    }

    private static boolean digitNear(List<Glyph> gs, int i, Glyph edge, double h) {
        if (i < 0 || i >= gs.size()) {
            return false;
        }
        Glyph g = gs.get(i);
        double gap = g.x0 > edge.x1 ? g.x0 - edge.x1 - 1 : edge.x0 - g.x1 - 1;
        return gap < 0.6 * h && g.height() >= 0.92 * h && g.aspect() <= 0.85;
    }

    static boolean isPriceShape(List<Glyph> w, double h) {
        if (w.size() != 6 && w.size() != 7) {
            return false;
        }
        int dotAt = w.size() - 4;
        double top = median(w.stream().filter(g -> g.height() >= 0.85 * h).mapToDouble(g -> g.y0).toArray());
        double bottom = median(w.stream().filter(g -> g.height() >= 0.85 * h).mapToDouble(g -> g.y1).toArray());
        for (int i = 0; i < w.size(); i++) {
            Glyph g = w.get(i);
            if (i > 0 && g.x0 - w.get(i - 1).x1 - 1 > 0.45 * h) {
                return false;
            }
            if (i == dotAt ? !dot(g, h, bottom) : !tall(g, h, top, bottom)) {
                return false;
            }
        }
        return true;
    }

    /** A line of text cut into glyphs, kept with its picture so pieces of one character can be rejoined. */
    record Line(List<Glyph> glyphs, Img im, int bg, int full) {
    }

    /**
     * The AM/PM letter just left of the time starting at glyph {@code timeStart}, rejoined from the pieces the cutter
     * may have split it into (the wide AM letter often is). Null if there is no separate letter there.
     */
    static Glyph marker(Line line, int timeStart) {
        List<Glyph> gs = line.glyphs();
        if (timeStart == 0) {
            return null;
        }
        Glyph first = gs.get(timeStart);
        double h = first.height();
        int from = timeStart - 1;
        if (first.x0 - gs.get(from).x1 < 0.25 * h) {
            return null;
        }
        while (from > 0 && gs.get(from).x0 - gs.get(from - 1).x1 <= 0.3 * h) {
            from--;
        }
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = -1, y1 = -1;
        for (int i = from; i < timeStart; i++) {
            Glyph g = gs.get(i);
            x0 = Math.min(x0, g.x0);
            y0 = Math.min(y0, g.y0);
            x1 = Math.max(x1, g.x1);
            y1 = Math.max(y1, g.y1);
        }
        if (y1 - y0 + 1 > 1.4 * h || x1 - x0 + 1 > 2 * h) {
            return null;
        }
        return Segmenter.region(line.im(), x0, y0, x1, y1, line.bg(), line.full());
    }

    /** Modern pictures print the date year first, the older white ones day first. */
    static final String YMD = "dddd-dd-dd";
    static final String DMY = "dd-dd-dddd";

    static LocalDateTime stamp(Line text, Templates t, String digitSet, String ampmSet, Trace trace) {
        return stamp(text, t, digitSet, ampmSet, YMD, trace);
    }

    /**
     * The printed date and time, from a line that holds the date ({@link #YMD} or {@link #DMY}) and "hh:mm" with the
     * AM/PM letter just left of the time (Arabic reads right to left). The hour may be printed on a 12- or 24-hour
     * clock; a 24-hour one must agree with the letter. Null unless all of it is clear.
     */
    static LocalDateTime stamp(Line text, Templates t, String digitSet, String ampmSet, String datePattern, Trace trace) {
        List<Glyph> line = text.glyphs();
        int[] date = find(line, datePattern);
        int[] time = find(line, "dd:dd");
        if (date == null || time == null || time[0] == 0) {
            trace.note("date pattern " + (date != null) + " time pattern " + (time != null));
            return null;
        }
        String ds = read(line, date, datePattern, t, digitSet, trace);
        String ts = read(line, time, "dd:dd", t, digitSet, trace);
        if (ds == null || ts == null) {
            return null;
        }
        Glyph marker = marker(text, time[0]);
        if (marker == null) {
            trace.note("no AM/PM letter left of the time");
            return null;
        }
        Templates.Match m = t.match(ampmSet, marker);
        if (m.label() == null || m.score() < MIN_SCORE || m.margin() < MIN_MARGIN) {
            trace.note("unclear AM/PM letter " + m);
            return null;
        }
        boolean pm = m.label().equals("pm");
        int hour = hour24(Integer.parseInt(ts.substring(0, 2)), pm);
        int minute = Integer.parseInt(ts.substring(3));
        if (hour < 0) {
            trace.note("hour does not fit the AM/PM letter " + ts + (pm ? " pm" : " am"));
            return null;
        }
        boolean ymd = datePattern.equals(YMD);
        int year = Integer.parseInt(ymd ? ds.substring(0, 4) : ds.substring(6));
        int month = Integer.parseInt(ds.substring(ymd ? 5 : 3, ymd ? 7 : 5));
        int day = Integer.parseInt(ymd ? ds.substring(8) : ds.substring(0, 2));
        try {
            LocalDateTime at = LocalDateTime.of(year, month, day, hour, minute);
            if (at.getYear() < 2015 || at.getYear() > 2100) {
                return null;
            }
            return at;
        } catch (DateTimeException e) {
            trace.note("impossible date " + ds + " " + ts);
            return null;
        }
    }

    /** The hour on a 24-hour clock from a printed hour (12- or 24-hour form) and the AM/PM letter; -1 if they clash. */
    static int hour24(int printed, boolean pm) {
        if (printed >= 1 && printed <= 12) {
            return printed % 12 + (pm ? 12 : 0);
        }
        if (printed >= 13 && printed <= 23) {
            return pm ? printed : -1;
        }
        if (printed == 0) {
            return pm ? -1 : 0;
        }
        return -1;
    }

    /** Glyph indexes of the one place the pattern occurs (d digit, - dash, : colon), or null if not exactly one. */
    static int[] find(List<Glyph> line, String pattern) {
        int[] hit = null;
        for (int i = 0; i + pattern.length() <= line.size(); i++) {
            if (fits(line, i, pattern)) {
                if (hit != null) {
                    return null;
                }
                hit = new int[] {i};
            }
        }
        return hit;
    }

    private static boolean fits(List<Glyph> line, int start, String pattern) {
        // the digits' common height and top/bottom lines: medians, so one clipped digit does not set the scale
        int n = 0;
        double[] hs = new double[pattern.length()], tops = new double[hs.length], bottoms = new double[hs.length];
        for (int k = 0; k < pattern.length(); k++) {
            if (pattern.charAt(k) == 'd') {
                Glyph g = line.get(start + k);
                hs[n] = g.height();
                tops[n] = g.y0;
                bottoms[n++] = g.y1;
            }
        }
        double h = median(java.util.Arrays.copyOf(hs, n));
        double top = median(java.util.Arrays.copyOf(tops, n)), bottom = median(java.util.Arrays.copyOf(bottoms, n));
        for (int k = 0; k < pattern.length(); k++) {
            Glyph g = line.get(start + k);
            if (k > 0 && g.x0 - line.get(start + k - 1).x1 - 1 > 0.6 * h) {
                return false;
            }
            boolean ok = switch (pattern.charAt(k)) {
                case 'd' -> tall(g, h, top, bottom);
                case '-' -> dash(g, h, top);
                case ':' -> colon(g, h, top, bottom);
                default -> false;
            };
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private static String read(List<Glyph> line, int[] at, String pattern, Templates t, String set, Trace trace) {
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < pattern.length(); k++) {
            char p = pattern.charAt(k);
            if (p != 'd') {
                sb.append(p);
                continue;
            }
            String d = digit(t, set, line.get(at[0] + k), trace);
            if (d == null) {
                return null;
            }
            sb.append(d);
        }
        return sb.toString();
    }
}
