package work.osmosis.gold.read;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Reads the white design of August 2024 to April 2026 (see {@link LegacyLayout}). */
final class LegacyReader {
    private LegacyReader() {
    }

    /** The karat labels top to bottom, with or without the 14K row. */
    private static final List<String> THREE = List.of("24", "21", "18");
    private static final List<String> FOUR = List.of("24", "21", "18", "14");

    static Reading read(Img im, Templates t, Parse.Trace trace) {
        LegacyLayout.Found f = LegacyLayout.find(im);
        if (f == null) {
            trace.note("legacy: layout not found");
            return null;
        }
        List<String> karats = new ArrayList<>();
        List<Price> prices = new ArrayList<>();
        for (LegacyLayout.Row row : f.rows()) {
            Cells c = cells(row.glyphs());
            if (c == null) {
                trace.note("legacy: row " + row.y0() + " is not buy, sell, label");
                return null;
            }
            String karat = karat(c.label(), t, trace);
            if (karat == null) {
                trace.note("legacy: row " + row.y0() + " karat unclear");
                return null;
            }
            karats.add(karat);
            if (karats.size() > 3) {
                break; // the 14K row only confirms the table's shape; its prices are not reported
            }
            String buy = Parse.priceText(c.buy(), t, "wprice", trace);
            String sell = Parse.priceText(c.sell(), t, "wprice", trace);
            if (buy == null || sell == null) {
                trace.note("legacy: row " + row.y0() + " karat=" + karat + " sell=" + sell + " buy=" + buy);
                return null;
            }
            prices.add(new Price(new BigDecimal(sell), new BigDecimal(buy)));
        }
        if (!karats.equals(THREE) && !karats.equals(FOUR)) {
            trace.note("legacy: karats " + karats);
            return null;
        }
        LocalDateTime at = f.dateLine().glyphs().isEmpty() ? null
                : Parse.stamp(f.dateLine(), t, "wdate", "wampm", Parse.DMY, trace);
        return new Reading(at, prices.get(0), prices.get(1), prices.get(2));
    }

    /** A row cut into its three cells; null unless it holds exactly two prices followed by a label. */
    record Cells(List<Glyph> buy, List<Glyph> sell, List<Glyph> label) {
    }

    static Cells cells(List<Glyph> gs) {
        List<List<Glyph>> runs = Parse.priceRuns(gs);
        if (runs == null || runs.size() != 2) {
            return null;
        }
        List<Glyph> buy = runs.get(0), sell = runs.get(1);
        double h = Parse.textHeight(gs);
        List<Glyph> label = new ArrayList<>();
        for (Glyph g : gs) {
            if (g.x0 > sell.getLast().x1) {
                label.add(g);
            } else if (g.x1 < buy.getFirst().x0 || (g.x0 > buy.getLast().x1 && g.x1 < sell.getFirst().x0)) {
                if (g.height() >= 0.5 * h) {
                    return null; // text outside the three cells: not this table
                }
            }
        }
        if (label.size() < 3) {
            return null;
        }
        return new Cells(buy, sell, label);
    }

    /** "24", "21", "18" or "14" from the first two glyphs of a label such as "24K"; null if unclear. */
    private static String karat(List<Glyph> label, Templates t, Parse.Trace trace) {
        StringBuilder sb = new StringBuilder();
        for (Glyph g : label.subList(0, 2)) {
            String d = Parse.digit(t, "wlabel", g, trace);
            if (d == null) {
                return null;
            }
            sb.append(d);
        }
        return sb.toString();
    }
}
