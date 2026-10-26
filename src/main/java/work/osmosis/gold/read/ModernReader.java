package work.osmosis.gold.read;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Reads the current design (see {@link ModernLayout}). */
final class ModernReader {
    private ModernReader() {
    }

    static Reading read(Img im, Templates t, Parse.Trace trace) {
        ModernLayout.Found f = ModernLayout.find(im);
        if (f == null) {
            trace.note("modern: layout not found");
            return null;
        }
        Map<String, Price> byKarat = new java.util.LinkedHashMap<>();
        for (ModernLayout.Row row : f.rows()) {
            List<Glyph> green = new ArrayList<>(), pink = new ArrayList<>(), white = new ArrayList<>();
            char[] colour = ModernLayout.colours(row.glyphs());
            for (int i = 0; i < colour.length; i++) {
                switch (colour[i]) {
                    case 'g' -> green.add(row.glyphs().get(i));
                    case 'p' -> pink.add(row.glyphs().get(i));
                    case 'w' -> white.add(row.glyphs().get(i));
                    default -> { }
                }
            }
            String karat = karat(white, t, trace);
            String sell = Parse.price(green, t, "price", trace);
            String buy = Parse.price(pink, t, "price", trace);
            if (karat == null || sell == null || buy == null) {
                trace.note("modern: row " + row.y0() + " karat=" + karat + " sell=" + sell + " buy=" + buy);
                return null;
            }
            // the sell price is right of the buy price, the karat right of both
            if (byKarat.put(karat, new Price(new BigDecimal(sell), new BigDecimal(buy))) != null) {
                trace.note("modern: karat twice " + karat);
                return null;
            }
        }
        if (!List.copyOf(byKarat.keySet()).equals(List.of("24", "21", "18"))) {
            trace.note("modern: karats " + byKarat.keySet());
            return null;
        }
        LocalDateTime at = f.dateLine().glyphs().isEmpty() ? null
                : Parse.stamp(f.dateLine(), t, "date", "ampm", trace);
        return new Reading(at, byKarat.get("24"), byKarat.get("21"), byKarat.get("18"));
    }

    /** "24", "21" or "18" from the first two glyphs of the white label such as "24K"; null if unclear. */
    private static String karat(List<Glyph> white, Templates t, Parse.Trace trace) {
        if (white.size() < 3) {
            trace.note("modern: karat label has " + white.size() + " glyphs");
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (Glyph g : white.subList(0, 2)) {
            String d = Parse.digit(t, "label", g, trace);
            if (d == null) {
                return null;
            }
            sb.append(d);
        }
        return sb.toString();
    }
}
