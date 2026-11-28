package work.osmosis.gold.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import work.osmosis.gold.domain.Setting;
import work.osmosis.gold.domain.SettingRepository;

class TrackerTest {

    private static Tracker every(Duration day, Duration night) {
        return new Tracker(null, null, null, null, LocalTime.of(7, 0), LocalTime.of(22, 0), day, night, "", Duration.ofMinutes(5),
                Duration.ofMinutes(75), Duration.ofMinutes(5));
    }

    private static final Duration TWO_HOURS = Duration.ofHours(2), FIVE_MINUTES = Duration.ofMinutes(5);

    private static Tracker watching() {
        return new Tracker(null, null, null, null, LocalTime.of(7, 0), LocalTime.of(23, 0), TWO_HOURS, TWO_HOURS, "10:00, 17:00",
                FIVE_MINUTES, Duration.ofMinutes(75), FIVE_MINUTES);
    }

    private static Instant amman(String dateTime) {
        return LocalDateTime.parse(dateTime).atZone(Tracker.AMMAN).toInstant();
    }

    /** Around a usual posting time Gold asks every 5 minutes, until a post made in that stretch is in. */
    @Test
    void asksOftenAroundThePostingTimesUntilThePostIsIn() {
        Tracker t = watching();
        Instant yesterdayEvening = amman("2026-11-17T17:00:49");
        assertEquals(FIVE_MINUTES, t.interval(amman("2026-11-18T09:56:00"), yesterdayEvening, false));
        assertEquals(FIVE_MINUTES, t.interval(amman("2026-11-18T11:10:00"), yesterdayEvening, false));
        // The morning post is in: back to every 2 hours until the evening.
        assertEquals(TWO_HOURS, t.interval(amman("2026-11-18T10:07:00"), amman("2026-11-18T10:02:10"), false));
        assertEquals(FIVE_MINUTES, t.interval(amman("2026-11-18T16:58:00"), amman("2026-11-18T10:02:10"), false));
        // Outside the stretches, and at night, every 2 hours as before.
        assertEquals(TWO_HOURS, t.interval(amman("2026-11-18T09:50:00"), yesterdayEvening, false));
        assertEquals(TWO_HOURS, t.interval(amman("2026-11-18T11:20:00"), yesterdayEvening, false));
        assertEquals(TWO_HOURS, t.interval(amman("2026-11-18T03:00:00"), yesterdayEvening, false));
    }

    /** A failed check (Facebook's login page, say) keeps the 2-hour pace, so a blocked page is not asked again and again. */
    @Test
    void neverHurriesAfterAFailedCheck() {
        assertEquals(TWO_HOURS, watching().interval(amman("2026-11-18T10:05:00"), amman("2026-11-17T17:00:49"), true));
    }

    /** Without posting times it is the day or night pace alone, as before. */
    @Test
    void keepsThePaceWithoutPostingTimes() {
        assertEquals(TWO_HOURS, every(TWO_HOURS, TWO_HOURS).interval(amman("2026-11-18T10:05:00"), Instant.EPOCH, false));
    }

    /** With a check every 2 hours, the time between two good checks must never read as out of date. */
    @Test
    void waitsForTwoMissedChecksBeforeWarning() {
        assertEquals(Duration.ofHours(5), every(Duration.ofHours(2), Duration.ofHours(2)).staleAfter());
    }

    /** Day and night can differ; the longer of the two decides. */
    @Test
    void followsTheLongerInterval() {
        assertEquals(Duration.ofHours(5), every(Duration.ofMinutes(30), Duration.ofHours(2)).staleAfter());
        assertEquals(Duration.ofMinutes(120), every(Duration.ofMinutes(30), Duration.ofMinutes(30)).staleAfter());
    }

    private static Tracker remembering(Instant lastGood) {
        SettingRepository settings = mock(SettingRepository.class);
        when(settings.findById("last-good-check")).thenReturn(Optional.of(new Setting("last-good-check", lastGood.toString())));
        return new Tracker(null, null, null, settings, LocalTime.of(7, 0), LocalTime.of(23, 0), TWO_HOURS, TWO_HOURS, "",
                FIVE_MINUTES, Duration.ofMinutes(75), FIVE_MINUTES);
    }

    /** A restart keeps the last good check, so the warning is as right after a deploy as before it. */
    @Test
    void remembersTheLastGoodCheckAcrossARestart() {
        Instant now = Instant.now();
        Tracker recent = remembering(now.minus(Duration.ofHours(1)));
        assertEquals(now.minus(Duration.ofHours(1)), recent.lastCheck());
        assertTrue(recent.current(now));
        assertFalse(remembering(now.minus(Duration.ofHours(6))).current(now), "six hours without an answer is a warning");
    }

    /** With nothing on record the time counts from the start: no warning at once, a warning after two missed checks. */
    @Test
    void countsFromTheStartWhenNothingIsOnRecord() {
        Tracker t = new Tracker(null, null, null, null, LocalTime.of(7, 0), LocalTime.of(23, 0), TWO_HOURS, TWO_HOURS, "",
                FIVE_MINUTES, Duration.ofMinutes(75), FIVE_MINUTES);
        t.check();   // no page to ask: fails
        assertTrue(t.current(Instant.now()));
        assertFalse(t.current(Instant.now().plus(Duration.ofHours(6))));
    }

    /**
     * A copy that starts with this setting on record: when the last copy last asked Facebook and when it last got an
     * answer. Posts are due at this very minute, so a copy that has not asked lately asks every few minutes.
     */
    private static Tracker startedAfter(Duration triedAgo, Duration answeredAgo, FacebookPage facebook) {
        Instant now = Instant.now();
        SettingRepository settings = mock(SettingRepository.class);
        when(settings.findById("last-try")).thenReturn(Optional.ofNullable(triedAgo).map(d -> new Setting("last-try", now.minus(d).toString())));
        when(settings.findById("last-good-check")).thenReturn(Optional.ofNullable(answeredAgo).map(d -> new Setting("last-good-check", now.minus(d).toString())));
        Posts posts = mock(Posts.class);
        when(posts.newest()).thenReturn(Optional.of(Instant.EPOCH));
        Leader leader = mock(Leader.class);
        when(leader.holds()).thenReturn(true);
        String dueNow = now.atZone(ZoneId.of("Asia/Amman")).toLocalTime().truncatedTo(ChronoUnit.MINUTES).toString();
        return new Tracker(facebook, posts, leader, settings, LocalTime.MIN, LocalTime.MAX, TWO_HOURS, TWO_HOURS, dueNow,
                FIVE_MINUTES, Duration.ofMinutes(75), FIVE_MINUTES);
    }

    /** A deploy does not ask Facebook again when the copy before it asked a moment ago. */
    @Test
    void aRestartWaitsForTheLastCopysTry() throws Exception {
        FacebookPage facebook = mock(FacebookPage.class);
        startedAfter(Duration.ofMinutes(2), Duration.ofMinutes(2), facebook).tick();
        verify(facebook, never()).latest(any());
    }

    /** When the last copy's try failed, the restart keeps the slow pace too, so a login wall is not asked again soon. */
    @Test
    void aRestartAfterAFailedTryKeepsTheSlowPace() throws Exception {
        FacebookPage facebook = mock(FacebookPage.class);
        startedAfter(Duration.ofMinutes(10), Duration.ofHours(3), facebook).tick();
        verify(facebook, never()).latest(any());
    }

    /** With a good try ten minutes ago, the posting time's quick pace asks again; with none on record, it asks at once. */
    @Test
    void aRestartStillAsksWhenItIsDue() throws Exception {
        FacebookPage answered = mock(FacebookPage.class);
        when(answered.latest(any())).thenReturn(List.of());
        startedAfter(Duration.ofMinutes(10), Duration.ofMinutes(10), answered).tick();
        verify(answered).latest(any());
        FacebookPage fresh = mock(FacebookPage.class);
        when(fresh.latest(any())).thenReturn(List.of());
        startedAfter(null, null, fresh).tick();
        verify(fresh).latest(any());
    }
}
