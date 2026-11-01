package work.osmosis.gold.source;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import work.osmosis.gold.domain.PricePost;

/**
 * Watches the Syndicate's page: often during the Amman shop day, rarely at night. Each new post is saved with its
 * picture.
 */
@Component
public class Tracker {

    public static final ZoneId AMMAN = ZoneId.of("Asia/Amman");
    private static final Logger log = LoggerFactory.getLogger(Tracker.class);

    private final FacebookPage facebook;
    private final Posts posts;
    private final Leader leader;
    private final LocalTime dayStart;
    private final LocalTime dayEnd;
    private final Duration dayEvery;
    private final Duration nightEvery;

    private volatile Instant lastTry = Instant.EPOCH;
    private volatile Instant lastCheck;
    private volatile String lastError;

    public Tracker(FacebookPage facebook, Posts posts, Leader leader,
            @Value("${gold.check.day-start}") LocalTime dayStart, @Value("${gold.check.day-end}") LocalTime dayEnd,
            @Value("${gold.check.day-every}") Duration dayEvery, @Value("${gold.check.night-every}") Duration nightEvery) {
        this.facebook = facebook;
        this.posts = posts;
        this.leader = leader;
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
        // While a deploy runs two copies, only the one holding the lock asks Facebook.
        if (Duration.between(lastTry, now).compareTo(day ? dayEvery : nightEvery) >= 0 && leader.holds()) {
            check();
        }
    }

    public synchronized void check() {
        lastTry = Instant.now();
        try {
            // A picture known only by its id (the history import) counts as known too.
            List<FacebookPage.Post> seen = facebook.latest(photoId -> posts.known(photoId, photoId));
            // Oldest first, so the posts are stored in the order they were made.
            for (FacebookPage.Post p : seen.reversed()) {
                if (!posts.known(p.id(), p.photoId())) {
                    PricePost saved = posts.add(p.id(), p.photoId(), p.postedAt(), facebook.download(p.imageUrl()));
                    log.info("New post {} at {}: 21K {}", saved.getId(), saved.getPostedAt(), saved.getK21Sell());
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

    /**
     * How long without a successful check before the page says the prices may be out of date: two missed checks in a
     * row, with an hour to spare, so one slow or failed check never shows the warning.
     */
    public Duration staleAfter() {
        Duration longest = dayEvery.compareTo(nightEvery) > 0 ? dayEvery : nightEvery;
        return longest.multipliedBy(2).plusHours(1);
    }

    public Instant lastCheck() { return lastCheck; }
    public String lastError() { return lastError; }
}
