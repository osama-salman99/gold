package work.osmosis.gold.read;

/** The older design(s); filled in once samples are available. */
final class LegacyLayout {
    private LegacyLayout() {
    }

    static boolean matches(Img im) {
        return false;
    }

    static void learn(Img im, Object sample, Object builder) {
        throw new UnsupportedOperationException();
    }
}
