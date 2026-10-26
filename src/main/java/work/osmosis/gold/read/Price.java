package work.osmosis.gold.read;

import java.math.BigDecimal;

/** One karat's prices in Jordanian dinars per gram, as printed (3 decimals). */
public record Price(BigDecimal sell, BigDecimal buy) {
}
