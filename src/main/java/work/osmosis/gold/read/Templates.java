package work.osmosis.gold.read;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reference shapes of every character the reader needs, grouped in sets (one per font use, e.g. "price" for the
 * big table digits, "date" for the small date digits). Each line of the resource is
 * {@code set label aspect v0 ... v191}: the shape grid of {@link Glyph} averaged over hand-checked samples.
 */
final class Templates {
    record Template(String set, String label, double aspect, float[] shape) {
    }

    /** The best label for a glyph, its score (1 = identical) and how far ahead it is of the best other label. */
    record Match(String label, double score, double margin) {
    }

    static final String RESOURCE = "/read/glyphs.txt";

    private final List<Template> all;

    Templates(List<Template> all) {
        this.all = List.copyOf(all);
    }

    static Templates load() {
        try (InputStream in = Templates.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                return new Templates(List.of());
            }
            return parse(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static Templates parse(InputStream in) throws IOException {
        List<Template> list = new ArrayList<>();
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        for (String line; (line = r.readLine()) != null; ) {
            line = line.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] f = line.split(" ");
            float[] shape = new float[Glyph.GW * Glyph.GH];
            for (int i = 0; i < shape.length; i++) {
                shape[i] = Float.parseFloat(f[3 + i]);
            }
            Segmenter.normalise(shape);
            list.add(new Template(f[0], f[1], Double.parseDouble(f[2]), shape));
        }
        return new Templates(list);
    }

    List<Template> all() {
        return all;
    }

    boolean has(String set) {
        return all.stream().anyMatch(t -> t.set().equals(set));
    }

    Match match(String set, Glyph g) {
        Map<String, Double> perLabel = new HashMap<>();
        for (Template t : all) {
            if (t.set().equals(set)) {
                perLabel.merge(t.label(), score(g, t), Math::max);
            }
        }
        String best = null;
        double bestScore = -9, second = -9;
        for (Map.Entry<String, Double> e : perLabel.entrySet()) {
            if (e.getValue() > bestScore) {
                second = bestScore;
                bestScore = e.getValue();
                best = e.getKey();
            } else if (e.getValue() > second) {
                second = e.getValue();
            }
        }
        return new Match(best, bestScore, bestScore - second);
    }

    static double score(Glyph g, Template t) {
        double dot = 0;
        for (int i = 0; i < g.shape.length; i++) {
            dot += g.shape[i] * t.shape()[i];
        }
        double off = Math.abs(Math.log(g.aspect() / t.aspect()));
        return dot - Math.max(0, off - 0.15);
    }
}
