package work.osmosis.gold.read;

import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import javax.imageio.ImageIO;

/**
 * Rebuilds src/main/resources/read/glyphs.txt from the "train" pictures in samples.txt: each picture is cut into
 * glyphs exactly as the reader does, the glyphs are paired with the hand-read text, and the shapes of each character
 * are averaged. Run: java ... TemplateBuilder <path of glyphs.txt to write>
 */
public final class TemplateBuilder {
    private final Map<String, float[]> sums = new TreeMap<>();
    private final Map<String, double[]> aspects = new TreeMap<>();

    public static void main(String[] args) throws Exception {
        TemplateBuilder b = new TemplateBuilder();
        for (Sample s : Sample.load()) {
            if (s.train()) {
                b.learn(s);
            }
        }
        Files.writeString(Path.of(args[0]), b.render(), StandardCharsets.UTF_8);
        System.out.println("wrote " + b.sums.size() + " templates to " + args[0]);
    }

    /** Picture widths the templates are made at: glyph shapes and proportions change with size. */
    static final int[] WIDTHS = {400, 525, 720, 1080};

    void learn(Sample s) throws IOException {
        BufferedImage original;
        try (InputStream in = Sample.class.getResourceAsStream("/read/" + s.file())) {
            original = ImageIO.read(in);
        }
        for (int width : WIDTHS) {
            bucket = "@" + width;
            learn(new Img(scale(original, width)), s);
        }
    }

    static BufferedImage scale(BufferedImage src, int width) {
        int height = Math.round((float) src.getHeight() * width / src.getWidth());
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src.getScaledInstance(width, height, Image.SCALE_AREA_AVERAGING), 0, 0, null);
        g.dispose();
        return out;
    }

    private String bucket = "";

    void learn(Img im, Sample s) {
        if (LegacyLayout.matches(im)) {
            LegacyLayout.learn(im, s, this);
            return;
        }
        ModernLayout.Found f = ModernLayout.find(im);
        if (f == null) {
            throw new IllegalStateException(s.file() + ": layout not found");
        }
        String[] karats = {"24K", "21K", "18K"};
        Price[] prices = {s.k24(), s.k21(), s.k18()};
        for (int i = 0; i < 3; i++) {
            List<Glyph> green = new ArrayList<>(), pink = new ArrayList<>(), white = new ArrayList<>();
            List<Glyph> all = f.rows().get(i).glyphs();
            char[] colour = ModernLayout.colours(all);
            for (int k = 0; k < colour.length; k++) {
                switch (colour[k]) {
                    case 'g' -> green.add(all.get(k));
                    case 'p' -> pink.add(all.get(k));
                    case 'w' -> white.add(all.get(k));
                    default -> { }
                }
            }
            price(s, "price", green, prices[i].sell().toPlainString());
            price(s, "price", pink, prices[i].buy().toPlainString());
            if (white.size() != 3) {
                throw new IllegalStateException(s.file() + ": label glyphs " + white.size());
            }
            for (int k = 0; k < 2; k++) {
                add("label", String.valueOf(karats[i].charAt(k)), white.get(k));
            }
        }
        if (s.stampedAt() != null) {
            stamp(s, f.dateLine(), "date", "ampm");
        }
    }

    void price(Sample s, String set, List<Glyph> gs, String text) {
        List<Glyph> w = Parse.priceGlyphs(gs);
        if (w == null || w.size() != text.length()) {
            throw new IllegalStateException(s.file() + ": price glyphs for " + text + " not found");
        }
        for (int k = 0; k < text.length(); k++) {
            if (text.charAt(k) != '.') {
                add(set, String.valueOf(text.charAt(k)), w.get(k));
            }
        }
    }

    void stamp(Sample s, Parse.Line text, String set, String ampmSet) {
        List<Glyph> line = text.glyphs();
        LocalDateTime at = s.stampedAt();
        String date = String.format(Locale.ROOT, "%04d-%02d-%02d", at.getYear(), at.getMonthValue(), at.getDayOfMonth());
        int h12 = at.getHour() % 12 == 0 ? 12 : at.getHour() % 12;
        String time = String.format(Locale.ROOT, "%02d:%02d", h12, at.getMinute());
        int[] d = Parse.find(line, "dddd-dd-dd");
        int[] t = Parse.find(line, "dd:dd");
        if (d == null || t == null) {
            throw new IllegalStateException(s.file() + bucket + ": date/time pattern not found");
        }
        for (int k = 0; k < date.length(); k++) {
            if (Character.isDigit(date.charAt(k))) {
                add(set, String.valueOf(date.charAt(k)), line.get(d[0] + k));
            }
        }
        for (int k = 0; k < time.length(); k++) {
            if (Character.isDigit(time.charAt(k))) {
                add(set, String.valueOf(time.charAt(k)), line.get(t[0] + k));
            }
        }
        Glyph marker = Parse.marker(text, t[0]);
        if (marker == null) {
            throw new IllegalStateException(s.file() + bucket + ": no AM/PM letter");
        }
        add(ampmSet, at.getHour() >= 12 ? "pm" : "am", marker);
    }

    void add(String set, String label, Glyph g) {
        String key = set + " " + label + " " + bucket;
        float[] sum = sums.computeIfAbsent(key, k -> new float[g.shape.length]);
        for (int i = 0; i < sum.length; i++) {
            sum[i] += g.shape[i];
        }
        double[] a = aspects.computeIfAbsent(key, k -> new double[2]);
        a[0] += g.aspect();
        a[1]++;
    }

    String render() {
        StringBuilder sb = new StringBuilder("# set label aspect shape(" + Glyph.GW + "x" + Glyph.GH
                + ") - generated by TemplateBuilder (src/test) from the train pictures in samples.txt\n");
        for (Map.Entry<String, float[]> e : sums.entrySet()) {
            double[] a = aspects.get(e.getKey());
            float[] v = e.getValue().clone();
            Segmenter.normalise(v);
            sb.append(e.getKey().substring(0, e.getKey().lastIndexOf(' '))).append(' ').append(String.format(Locale.ROOT, "%.3f", a[0] / a[1]));
            for (float f : v) {
                sb.append(' ').append(String.format(Locale.ROOT, "%.3f", f));
            }
            sb.append(" # n=").append((int) a[1]).append(' ').append(e.getKey().substring(e.getKey().lastIndexOf(' ') + 1)).append('\n');
        }
        return sb.toString();
    }
}
