package work.osmosis.gold.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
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
}
