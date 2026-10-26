package work.osmosis.gold.read;

import java.awt.image.BufferedImage;
import java.util.Optional;

/**
 * Reads the official prices out of the Jordanian Jewelers Syndicate's price picture, with no network and no
 * external OCR: the table is located by its colours, characters are cut out as blobs of ink, and each digit is
 * compared with reference shapes of the picture's own font.
 *
 * <p>It is deliberately conservative: unless every digit is a clear match, the numbers have the exact printed
 * format and the prices are consistent with each other (sell above buy, 24K above 21K above 18K, roughly in
 * proportion to their gold content), it returns empty. Thread-safe; one instance can be shared.
 */
public final class PriceReader {
    /** Raise when the reader learns a new design, so pictures it refused before are read again at start-up. */
    public static final String VERSION = "2-white-design";

    private final Templates templates;

    public PriceReader() {
        this(Templates.load());
    }

    PriceReader(Templates templates) {
        this.templates = templates;
    }

    public Optional<Reading> read(BufferedImage image) {
        return Optional.ofNullable(read(image, new Parse.Trace()));
    }

    /** Same as {@link #read(BufferedImage)}, recording why a picture was refused and how close the matches were. */
    Reading read(BufferedImage image, Parse.Trace trace) {
        if (image == null || image.getWidth() < 200 || image.getHeight() < 200) {
            trace.note("too small");
            return null;
        }
        try {
            Img im = new Img(image);
            Reading r = ModernReader.read(im, templates, trace);
            if (r != null) {
                trace.design = "modern";
            } else {
                r = LegacyReader.read(im, templates, trace);
                if (r != null) {
                    trace.design = "legacy";
                }
            }
            if (r == null) {
                return null;
            }
            String problem = Sanity.problem(r);
            if (problem != null) {
                trace.note("sanity: " + problem);
                return null;
            }
            return r;
        } catch (RuntimeException e) {
            trace.note("error: " + e);
            return null;
        }
    }
}
