package work.osmosis.gold.source;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import work.osmosis.gold.domain.PricePost;
import work.osmosis.gold.domain.PricePostRepository;
import work.osmosis.gold.push.WebPush;

/**
 * Watches the Syndicate's page: often during the Amman shop day, rarely at night. Each new post is saved with its
 * picture, and a new price goes to every phone that asked for it.
 */
@Component
public class Tracker {

    public static final ZoneId AMMAN = ZoneId.of("Asia/Amman");
    private static final Logger log = LoggerFactory.getLogger(Tracker.class);
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final FacebookPage facebook;
    private final Posts posts;
    private final PricePostRepository repo;
    private final WebPush push;
    private final LocalTime dayStart;
    private final LocalTime dayEnd;
    private final Duration dayEvery;
    private final Duration nightEvery;

    private volatile Instant lastTry = Instant.EPOCH;
    private volatile Instant lastCheck;
    private volatile String lastError;

    public Tracker(FacebookPage facebook, Posts posts, PricePostRepository repo, WebPush push,
            @Value("${gold.check.day-start}") LocalTime dayStart, @Value("${gold.check.day-end}") LocalTime dayEnd,
            @Value("${gold.check.day-every}") Duration dayEvery, @Value("${gold.check.night-every}") Duration nightEvery) {
        this.facebook = facebook;
        this.posts = posts;
        this.repo = repo;
        this.push = push;
        this.dayStart = dayStart;
        this.dayEnd = dayEnd;
        this.dayEvery = dayEvery;
        this.nightEvery = nightEvery;
    }

    /** Ticks every 20 seconds and checks when the day or night interval has passed since the last try. */
    @Scheduled(initialDelay = 10_000, fixedDelay = 20_000)
    public void tick() {
        Instant now = Instant.now();
        LocalTime amman = now.atZone(AMMAN).toLocalTime();
        boolean day = !amman.isBefore(dayStart) && amman.isBefore(dayEnd);
        if (Duration.between(lastTry, now).compareTo(day ? dayEvery : nightEvery) >= 0) {
            check();
        }
    }

    public synchronized void check() {
        lastTry = Instant.now();
        try {
            // A picture known only by its id (the history import) counts as known too.
            List<FacebookPage.Post> seen = facebook.latest(photoId -> posts.known(photoId, photoId));
            // Oldest first, so a burst of several new posts notifies in order and only the newest price counts.
            for (FacebookPage.Post p : seen.reversed()) {
                if (!posts.known(p.id(), p.photoId())) {
                    PricePost saved = posts.add(p.id(), p.photoId(), p.postedAt(), facebook.download(p.imageUrl()));
                    log.info("New post {} at {}: 21K {}", saved.getId(), saved.getPostedAt(), saved.getK21Sell());
                    if (saved.hasPrices()) {
                        announce(saved);
                    }
                }
            }
            lastCheck = Instant.now();
            lastError = null;
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            lastError = e.getMessage();
            log.warn("Checking Facebook failed: {}", e.toString());
        }
    }

    /** "21K 81.500 JD" / "▲ 0.100 since 12:00 · buy 77.700 · posted 17:00". Only when the price moved. */
    void announce(PricePost post) {
        PricePost before = repo.findAllByOrderByPostedAtAsc().stream()
                .filter(p -> p.hasPrices() && p.getPostedAt().isBefore(post.getPostedAt()))
                .reduce((a, b) -> b).orElse(null);
        if (before != null && before.getK21Sell().compareTo(post.getK21Sell()) == 0
                && before.getK21Buy().compareTo(post.getK21Buy()) == 0) {
            return;
        }
        String change = before == null ? "" : arrow(post.getK21Sell().subtract(before.getK21Sell()))
                + " since " + time(before) + " · ";
        push.send("21K " + post.getK21Sell().toPlainString() + " JD",
                change + "buy " + post.getK21Buy().toPlainString() + " · posted " + time(post), "/", "price");
    }

    static String arrow(BigDecimal d) {
        int s = d.signum();
        return (s > 0 ? "▲ " : s < 0 ? "▼ " : "= ") + d.abs().toPlainString();
    }

    private static String time(PricePost p) {
        return p.getStampedAt() != null ? p.getStampedAt().format(HH_MM)
                : ZonedDateTime.ofInstant(p.getPostedAt(), AMMAN).format(HH_MM);
    }

    public Instant lastCheck() { return lastCheck; }
    public String lastError() { return lastError; }
}
