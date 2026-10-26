package work.osmosis.gold.read;

import java.math.BigDecimal;

/** Checks that a set of prices is internally consistent, so a misread digit is caught rather than published. */
final class Sanity {
    private Sanity() {
    }

    static String problem(Reading r) {
        if (r.k21() == null) {
            return "no 21K";
        }
        for (Price p : new Price[] {r.k24(), r.k21(), r.k18()}) {
            if (p == null) {
                continue;
            }
            if (p.sell().scale() != 3 || p.buy().scale() != 3) {
                return "not 3 decimals";
            }
            if (p.sell().compareTo(BigDecimal.TEN) < 0 || p.sell().compareTo(BigDecimal.valueOf(1000)) > 0) {
                return "price out of range " + p;
            }
            if (p.sell().compareTo(p.buy()) <= 0) {
                return "sell not above buy " + p;
            }
            // the shops' margin: a few percent; 25% would mean a misread digit
            if (p.buy().doubleValue() < p.sell().doubleValue() * 0.75) {
                return "sell/buy gap too wide " + p;
            }
        }
        if (r.k24() != null && !purity(r.k24(), r.k21(), 24.0 / 21.0)) {
            return "24K/21K out of proportion";
        }
        if (r.k18() != null && !purity(r.k21(), r.k18(), 21.0 / 18.0)) {
            return "21K/18K out of proportion";
        }
        return null;
    }

    /** True when higher is more expensive than lower, in about the ratio of their gold content (within 7%). */
    private static boolean purity(Price higher, Price lower, double ratio) {
        double sell = higher.sell().doubleValue() / lower.sell().doubleValue();
        double buy = higher.buy().doubleValue() / lower.buy().doubleValue();
        return sell > 1 && buy > 1 && Math.abs(sell / ratio - 1) <= 0.07 && Math.abs(buy / ratio - 1) <= 0.07;
    }
}
