package work.osmosis.gold.read;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable;

/** Kept apart from PriceReaderTest, whose pictures are read side by side: a time taken then would say nothing. */
class PriceReaderSpeedTest {
    /** A read takes ~120 ms on a quiet machine; the limit only catches a reader that has become several times
     * slower. Not on a shared build server: under load from other builds a read can take over a second, so no
     * limit there says anything about the reader. Two pictures tell as much as all of them, in a tenth of the time. */
    @Test
    @DisabledIfEnvironmentVariable(named = "CI", matches = "true")
    void readsFastOnceWarm() throws IOException {
        PriceReader reader = new PriceReader();
        for (Sample s : Sample.load().subList(0, 2)) {
            BufferedImage big = PriceReaderTest.scale(PriceReaderTest.image(s.file()), 1080);
            for (int i = 0; i < 5; i++) {
                reader.read(big);
            }
            long start = System.nanoTime();
            for (int i = 0; i < 5; i++) {
                reader.read(big);
            }
            long ms = (System.nanoTime() - start) / 5 / 1_000_000;
            assertTrue(ms < 1000, s.file() + " took " + ms + " ms at 1080 px");
        }
    }
}
