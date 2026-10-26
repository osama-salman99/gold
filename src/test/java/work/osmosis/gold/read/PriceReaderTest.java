package work.osmosis.gold.read;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable;

/**
 * Checks the reader against pictures whose values were read by a person looking at them (samples.txt), and
 * checks that it refuses anything it cannot be sure of.
 */
class PriceReaderTest {
    private static final PriceReader READER = new PriceReader();
    private static List<Sample> samples;

    @BeforeAll
    static void loadSamples() throws IOException {
        samples = Sample.load();
        assertFalse(samples.isEmpty());
    }

    static BufferedImage image(String file) throws IOException {
        try (InputStream in = PriceReaderTest.class.getResourceAsStream("/read/" + file)) {
            return ImageIO.read(in);
        }
    }

    static BufferedImage scale(BufferedImage src, int width) {
        int height = Math.round(src.getHeight() * (float) width / src.getWidth());
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src.getScaledInstance(width, height, Image.SCALE_AREA_AVERAGING), 0, 0, null);
        g.dispose();
        return out;
    }

    /** Every hand-checked picture reads exactly as a person read it, timestamp included. */
    @TestFactory
    Stream<DynamicTest> readsEverySampleExactly() {
        return samples.stream().map(s -> dynamicTest(s.file(), () -> {
            Parse.Trace trace = new Parse.Trace();
            Reading r = READER.read(image(s.file()), trace);
            assertEquals(s.expected(), r, () -> "refused or misread: " + trace);
        }));
    }

    /** The same pictures at the other sizes Facebook serves give the same prices, or nothing - never other ones. */
    @TestFactory
    Stream<DynamicTest> otherSizesGiveTheSamePricesOrNothing() {
        return samples.stream().flatMap(s -> Stream.of(400, 720, 1080).map(w -> dynamicTest(s.file() + " @" + w, () -> {
            BufferedImage src = image(s.file());
            if (src.getWidth() == w) {
                return;
            }
            Parse.Trace trace = new Parse.Trace();
            Reading r = READER.read(scale(src, w), trace);
            assertTrue(r != null, () -> "refused at width " + w + ": " + trace);
            assertEquals(s.k24(), r.k24());
            assertEquals(s.k21(), r.k21());
            assertEquals(s.k18(), r.k18());
            assertTrue(r.stampedAt() == null || r.stampedAt().equals(s.stampedAt()), "wrong timestamp " + r);
        })));
    }

    @Test
    void refusesPicturesWithoutAPriceTable() {
        BufferedImage blank = new BufferedImage(600, 1000, BufferedImage.TYPE_INT_RGB);
        assertEquals(Optional.empty(), READER.read(blank));

        BufferedImage noise = new BufferedImage(600, 1000, BufferedImage.TYPE_INT_RGB);
        Random rnd = new Random(7);
        for (int y = 0; y < noise.getHeight(); y++) {
            for (int x = 0; x < noise.getWidth(); x++) {
                noise.setRGB(x, y, rnd.nextInt(0x1000000));
            }
        }
        assertEquals(Optional.empty(), READER.read(noise));
        assertEquals(Optional.empty(), READER.read(new BufferedImage(50, 50, BufferedImage.TYPE_INT_RGB)));
        assertEquals(Optional.empty(), READER.read(null));
    }

    /** Half a picture, or one with part of the prices wiped out, must give nothing rather than a partial guess. */
    @TestFactory
    Stream<DynamicTest> refusesDamagedPictures() {
        return samples.stream().map(s -> dynamicTest(s.file(), () -> {
            BufferedImage src = image(s.file());
            BufferedImage top = src.getSubimage(0, 0, src.getWidth(), src.getHeight() / 2);
            assertEquals(Optional.empty(), READER.read(top), "top half");
            for (Region region : Region.values()) {
                BufferedImage wiped = copy(src);
                wipe(wiped, region);
                assertEquals(Optional.empty(), READER.read(wiped), "wiped " + region);
            }
        }));
    }

    enum Region { LEFT_THIRD, MIDDLE_THIRD, RIGHT_THIRD }

    private static BufferedImage copy(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }

    /** Smears each row's colour just left of the strip over a vertical strip in the table's half of the picture. */
    private static void wipe(BufferedImage im, Region region) {
        int w = im.getWidth();
        int x0 = w * region.ordinal() / 3 + w / 30;
        int x1 = w * (region.ordinal() + 1) / 3 - w / 30;
        for (int y = im.getHeight() / 5; y < im.getHeight() * 9 / 10; y++) {
            int c = im.getRGB(Math.max(0, x0 - 1), y);
            for (int x = x0; x < x1; x++) {
                im.setRGB(x, y, c);
            }
        }
    }

    /** A read takes ~120 ms on a quiet machine; the limit only catches a reader that has become several times
     * slower. Not on a shared build server: under load from other builds a read can take over a second, so no
     * limit there says anything about the reader. */
    @Test
    @DisabledIfEnvironmentVariable(named = "CI", matches = "true")
    void readsFastOnceWarm() throws IOException {
        for (Sample s : samples) {
            BufferedImage big = scale(image(s.file()), 1080);
            for (int i = 0; i < 5; i++) {
                READER.read(big);
            }
            long start = System.nanoTime();
            for (int i = 0; i < 5; i++) {
                READER.read(big);
            }
            long ms = (System.nanoTime() - start) / 5 / 1_000_000;
            assertTrue(ms < 1000, s.file() + " took " + ms + " ms at 1080 px");
        }
    }

    @Test
    void oneReaderCanBeSharedAcrossThreads() throws Exception {
        List<BufferedImage> images = new ArrayList<>();
        List<Reading> expected = new ArrayList<>();
        for (Sample s : samples) {
            images.add(image(s.file()));
            expected.add(s.expected());
        }
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Optional<Reading>>> results = new ArrayList<>();
            for (int i = 0; i < 64; i++) {
                BufferedImage im = images.get(i % images.size());
                results.add(pool.submit(() -> READER.read(im)));
            }
            for (int i = 0; i < results.size(); i++) {
                assertEquals(Optional.of(expected.get(i % expected.size())), results.get(i).get());
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
