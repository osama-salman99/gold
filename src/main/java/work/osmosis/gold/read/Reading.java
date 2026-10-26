package work.osmosis.gold.read;

import java.time.LocalDateTime;

/**
 * Everything read from one price picture.
 *
 * @param stampedAt the Amman local date and time printed on the picture; null when the picture has none
 *                  or it could not be read with confidence (the prices are still trustworthy then)
 * @param k24 24 karat, null only for a design that does not show it
 * @param k21 21 karat, always present
 * @param k18 18 karat, null only for a design that does not show it
 */
public record Reading(LocalDateTime stampedAt, Price k24, Price k21, Price k18) {
}
