package work.osmosis.gold.source;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import work.osmosis.gold.domain.PricePost;
import work.osmosis.gold.domain.PricePostRepository;
import work.osmosis.gold.domain.Setting;
import work.osmosis.gold.domain.SettingRepository;
import work.osmosis.gold.read.PriceReader;
import work.osmosis.gold.read.Reading;

/** Turns a post's picture into a stored post: the picture kept on disk, its prices read and saved. */
@Component
public class Posts {

    private static final Logger log = LoggerFactory.getLogger(Posts.class);

    private static final String REREAD_KEY = "reread-reader-version";

    private final PricePostRepository repo;
    private final SettingRepository settings;
    private final PriceReader reader = new PriceReader();
    private final Path images;

    public Posts(PricePostRepository repo, SettingRepository settings, @Value("${gold.data-dir}") String dataDir)
            throws IOException {
        this.repo = repo;
        this.settings = settings;
        this.images = Files.createDirectories(Path.of(dataDir, "images"));
    }

    private final AtomicLong changes = new AtomicLong();

    /** Goes up each time a change to the stored posts is committed, so a copy kept of them knows to make a new one. */
    public long changes() {
        return changes.get();
    }

    // Counted once the change is in the database, never before: a reader that sees the new number reads the new posts.
    private void countOnCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    changes.incrementAndGet();
                }
            });
        } else {
            changes.incrementAndGet();
        }
    }

    /** A post is known by its own id or by its picture's: the history import may only know the picture. */
    public boolean known(String id, String photoId) {
        return repo.existsById(id) || (photoId != null && repo.existsByPhotoId(photoId));
    }

    /** When the newest post on record was made, if there is one. */
    public Optional<Instant> newest() {
        return repo.findTopByOrderByPostedAtDesc().map(PricePost::getPostedAt);
    }

    /** Keeps the picture and whatever prices can safely be read from it. Returns the post, with or without prices. */
    @Transactional
    public PricePost add(String id, String photoId, Instant postedAt, byte[] picture) throws IOException {
        String file = id + extension(picture);
        Files.write(images.resolve(file), picture);
        PricePost post = new PricePost(id, photoId, postedAt, file);
        read(picture).ifPresentOrElse(r -> setPrices(post, r),
                () -> log.warn("Post {} has a picture without readable prices; kept without them", id));
        countOnCommit();
        return repo.save(post);
    }

    /**
     * Reads every kept picture that has no prices again, once for each reader version, so a reader that learns an
     * older design fills in the posts collected before it could. Returns how many gained prices.
     */
    @Transactional
    public int rereadUnpriced() {
        if (settings.findById(REREAD_KEY).map(Setting::getValue).filter(PriceReader.VERSION::equals).isPresent()) {
            return 0;
        }
        int filled = 0;
        for (PricePost post : repo.findByK21SellIsNull()) {
            try {
                Optional<Reading> r = read(Files.readAllBytes(image(post)));
                if (r.isPresent()) {
                    setPrices(post, r.get());
                    repo.save(post);
                    countOnCommit();
                    filled++;
                }
            } catch (IOException e) {
                log.warn("Post {}'s picture could not be opened: {}", post.getId(), e.toString());
            }
        }
        settings.save(new Setting(REREAD_KEY, PriceReader.VERSION));
        return filled;
    }

    private static void setPrices(PricePost post, Reading r) {
        post.setPrices(r.stampedAt(),
                r.k24() == null ? null : r.k24().sell(), r.k24() == null ? null : r.k24().buy(),
                r.k21().sell(), r.k21().buy(),
                r.k18() == null ? null : r.k18().sell(), r.k18() == null ? null : r.k18().buy());
    }

    public Path image(PricePost post) {
        return images.resolve(post.getImageFile());
    }

    private Optional<Reading> read(byte[] picture) {
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(picture));
            return img == null ? Optional.empty() : reader.read(img);
        } catch (IOException | RuntimeException e) {
            log.warn("Reading a picture failed: {}", e.toString());
            return Optional.empty();
        }
    }

    /** Facebook serves JPEG or PNG whatever the address says; the file name follows the bytes. */
    static String extension(byte[] b) {
        if (b.length > 4 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return ".png";
        }
        if (b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F') {
            return ".webp";
        }
        return ".jpg";
    }
}
