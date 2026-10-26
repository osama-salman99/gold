package work.osmosis.gold.read;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * One hand-checked picture from samples.txt: values read by a person looking at the picture, never by the reader.
 * Line format: {@code file | yyyy-MM-dd HH:mm or - | 24K sell buy | 21K sell buy | 18K sell buy | train/test}
 * (a karat a design lacks is written "-").
 */
record Sample(String file, LocalDateTime stampedAt, Price k24, Price k21, Price k18, boolean train) {
    static List<Sample> load() throws IOException {
        try (InputStream in = Sample.class.getResourceAsStream("/read/samples.txt")) {
            List<Sample> out = new ArrayList<>();
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                line = line.strip();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                String[] f = line.split("\\|");
                String at = f[1].strip();
                out.add(new Sample(f[0].strip(),
                        at.equals("-") ? null : LocalDateTime.parse(at, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),
                        price(f[2]), price(f[3]), price(f[4]), f[5].strip().equals("train")));
            }
            return out;
        }
    }

    private static Price price(String s) {
        String[] p = s.strip().split("\\s+");
        return p[0].equals("-") ? null : new Price(new BigDecimal(p[0]), new BigDecimal(p[1]));
    }

    Reading expected() {
        return new Reading(stampedAt, k24, k21, k18);
    }
}
