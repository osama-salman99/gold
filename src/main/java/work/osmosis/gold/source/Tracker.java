package work.osmosis.gold.source;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import work.osmosis.gold.domain.PricePost;
import work.osmosis.gold.domain.Setting;
import work.osmosis.gold.domain.SettingRepository;

/**
 * Watches the Syndicate's page. It posts at about the same times every day (10:00 and 17:00 in Amman), so around each
 * of those Gold asks every few minutes until that post is in, and otherwise at the day or night pace. Each new post is
 * saved with its picture.
 */
@Component
public class Tracker {

    public static final ZoneId AMMAN = ZoneId.of("Asia/Amman");
    private static final String LAST_CHECK = "last-good-check";
    private static final String LAST_TRY = "last-try";
    private static final Logger log = LoggerFactory.getLogger(Tracker.class);

    private final FacebookPage facebook;
    private final Posts posts;
    private final Leader leader;
    private final SettingRepository settings;
    private final LocalTime dayStart;
    private final LocalTime dayEnd;
    private final Duration dayEvery;
    private final Duration nightEvery;
    private final List<LocalTime> postsAt;
    private final Duration watchBefore;
    private final Duration watchAfter;
    private final Duration watchEvery;

    private volatile Instant newest;          // when the newest post on record was made; read from the store at first
    private volatile Instant lastTry = Instant.EPOCH;
    private volatile boolean triedBefore;   // whether the last try saved by an earlier start has been read yet
    private volatile boolean failedBefore;  // that earlier start's last try got no answer, and none has come since
    private volatile Instant lastCheck;
    private volatile boolean recalled;      // whether a good check saved by an earlier start has been read yet
    private final Instant startedAt = Instant.now();
    private volatile String lastError;

    public Tracker(FacebookPage facebook, Posts posts, Leader leader, SettingRepository settings,
            @Value("${gold.check.day-start}") LocalTime dayStart, @Value("${gold.check.day-end}") LocalTime dayEnd,
            @Value("${gold.check.day-every}") Duration dayEvery, @Value("${gold.check.night-every}") Duration nightEvery,
            @Value("${gold.check.posts-at:}") String postsAt, @Value("${gold.check.watch-before:5m}") Duration watchBefore,
            @Value("${gold.check.watch-after:75m}") Duration watchAfter, @Value("${gold.check.watch-every:5m}") Duration watchEvery) {
        this.facebook = facebook;
        this.posts = posts;
        this.leader = leader;
        this.settings = settings;
        this.dayStart = dayStart;
        this.dayEnd = dayEnd;
        this.dayEvery = dayEvery;
        this.nightEvery = nightEvery;
        this.postsAt = Arrays.stream(postsAt.split(",")).map(String::trim).filter(t -> !t.isEmpty()).map(LocalTime::parse).toList();
        this.watchBefore = watchBefore;
        this.watchAfter = watchAfter;
        this.watchEvery = watchEvery;
    }

    /** Ticks every 20 seconds and checks once the interval for this moment has passed since the last try. */
    @Scheduled(initialDelay = 10_000, fixedDelay = 20_000)
    public void tick() {
        Instant now = Instant.now();
        if (newest == null) {
            newest = posts.newest().orElse(Instant.EPOCH);
        }
        if (!triedBefore) {
            triedBefore = true;
            recallTry();
        }
        // While a deploy runs two copies, only the one holding the lock asks Facebook.
        boolean failed = lastError != null || failedBefore;
        if (Duration.between(lastTry, now).compareTo(interval(now, newest, failed)) >= 0 && leader.holds()) {
            check();
        }
    }

    /**
     * How long to wait between checks at this moment. From a few minutes before a usual posting time until a while
     * after it, every few minutes, but only until a post made in that stretch is in, and never right after a failed
     * check (then the day or night pace, so a page that sends Gold to its login is not asked again and again).
     */
    Duration interval(Instant now, Instant newestPost, boolean failed) {
        ZonedDateTime at = now.atZone(AMMAN);
        LocalTime amman = at.toLocalTime();
        Duration pace = !amman.isBefore(dayStart) && amman.isBefore(dayEnd) ? dayEvery : nightEvery;
        if (failed) {
            return pace;
        }
        for (LocalTime t : postsAt) {
            Instant due = at.toLocalDate().atTime(t).atZone(AMMAN).toInstant();
            Instant from = due.minus(watchBefore);
            boolean watching = !now.isBefore(from) && now.isBefore(due.plus(watchAfter));
            if (watching && (newestPost == null || newestPost.isBefore(from))) {
                return watchEvery.compareTo(pace) < 0 ? watchEvery : pace;
            }
        }
        return pace;
    }

    public synchronized void check() {
        lastTry = Instant.now();
        save(LAST_TRY, lastTry);
        try {
            // A picture known only by its id (the history import) counts as known too.
            List<FacebookPage.Post> seen = facebook.latest(photoId -> posts.known(photoId, photoId));
            // Oldest first, so the posts are stored in the order they were made.
            for (FacebookPage.Post p : seen.reversed()) {
                if (!posts.known(p.id(), p.photoId())) {
                    PricePost saved = posts.add(p.id(), p.photoId(), p.postedAt(), facebook.download(p.imageUrl()));
                    log.info("New post {} at {}: 21K {}", saved.getId(), saved.getPostedAt(), saved.getK21Sell());
                    if (newest == null || saved.getPostedAt().isAfter(newest)) {
                        newest = saved.getPostedAt();
                    }
                }
            }
            lastCheck = Instant.now();
            lastError = null;
            failedBefore = false;
            save(LAST_CHECK, lastCheck);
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

    /**
     * When Facebook last answered: this copy's own last good check, or else the one an earlier start saved, so a deploy
     * or a restart does not forget it.
     */
    public Instant lastCheck() {
        if (lastCheck == null && !recalled && settings != null) {
            recalled = true;
            try {
                lastCheck = settings.findById(LAST_CHECK).map(s -> Instant.parse(s.getValue())).orElse(null);
            } catch (RuntimeException e) {
                log.warn("Could not read the last good check: {}", e.toString());
            }
        }
        return lastCheck;
    }

    /**
     * Whether the prices can be called current: a good check within {@link #staleAfter()}. With none on record, the
     * time counts from this start, so one failed first check after a deploy is not yet a warning.
     */
    public boolean current(Instant now) {
        Instant since = lastCheck();
        return Duration.between(since == null ? startedAt : since, now).compareTo(staleAfter()) < 0;
    }

    /**
     * Picks up where the copy before this one left off, so a deploy or a restart does not ask Facebook again straight
     * away, nor sooner than the slow pace when that copy's last try got no answer.
     */
    private void recallTry() {
        if (settings == null) {
            return;
        }
        try {
            settings.findById(LAST_TRY).map(s -> Instant.parse(s.getValue())).ifPresent(tried -> {
                lastTry = tried;
                Instant good = lastCheck();
                failedBefore = good == null || tried.isAfter(good);
            });
        } catch (RuntimeException e) {
            log.warn("Could not read the last try: {}", e.toString());
        }
    }

    private void save(String name, Instant at) {
        if (settings == null) {
            return;
        }
        try {
            settings.save(new Setting(name, at.toString()));
        } catch (RuntimeException e) {
            log.warn("Could not save {}: {}", name, e.toString());
        }
    }
    public String lastError() { return lastError; }
}
