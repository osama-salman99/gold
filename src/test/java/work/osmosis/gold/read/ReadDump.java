package work.osmosis.gold.read;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;

/**
 * Tool: reads every picture given (files or folders) and prints one tab-separated line each:
 * file, ok/empty, milliseconds, lowest digit score, lowest margin, the reading or the reasons it was refused.
 */
public final class ReadDump {
    public static void main(String[] args) throws Exception {
        List<File> files = new ArrayList<>();
        for (String a : args) {
            File f = new File(a);
            if (f.isDirectory()) {
                File[] list = f.listFiles((d, n) -> n.matches("(?i).*\\.(jpe?g|png)$"));
                Arrays.sort(list);
                files.addAll(Arrays.asList(list));
            } else {
                files.add(f);
            }
        }
        PriceReader reader = new PriceReader();
        for (File f : files) {
            BufferedImage img = ImageIO.read(f);
            Parse.Trace trace = new Parse.Trace();
            long t0 = System.nanoTime();
            Reading r = reader.read(img, trace);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            System.out.println(String.join("\t", f.getName(), r != null ? "ok" : "empty", String.valueOf(ms),
                    String.format(Locale.ROOT, "%.3f", trace.minScore), String.format(Locale.ROOT, "%.3f", trace.minMargin),
                    img == null ? "unreadable" : img.getWidth() + "x" + img.getHeight(),
                    r != null ? format(r) : "", String.join(" ; ", trace.notes), String.valueOf(trace.design)));
        }
    }

    static String format(Reading r) {
        return r.stampedAt() + " 24:" + p(r.k24()) + " 21:" + p(r.k21()) + " 18:" + p(r.k18());
    }

    private static String p(Price p) {
        return p == null ? "-" : p.sell().toPlainString() + "/" + p.buy().toPlainString();
    }
}
