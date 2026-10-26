package work.osmosis.gold.read;

/** One character-sized blob of ink cut out of a text line, with its shape reduced to a fixed grid. */
final class Glyph {
    static final int GW = 12;
    static final int GH = 16;

    final int x0;
    final int y0;
    final int x1;
    final int y1;
    final int r;
    final int g;
    final int b;
    /** The ink inside the bounding box averaged onto a GW x GH grid, mean-free and of unit length. */
    final float[] shape;

    Glyph(int x0, int y0, int x1, int y1, int r, int g, int b, float[] shape) {
        this.x0 = x0;
        this.y0 = y0;
        this.x1 = x1;
        this.y1 = y1;
        this.r = r;
        this.g = g;
        this.b = b;
        this.shape = shape;
    }

    int width() {
        return x1 - x0 + 1;
    }

    int height() {
        return y1 - y0 + 1;
    }

    double aspect() {
        return (double) width() / height();
    }

    double cx() {
        return (x0 + x1) / 2.0;
    }

    double cy() {
        return (y0 + y1) / 2.0;
    }

    boolean greenish() {
        return g > r + 25 && g >= b;
    }

    boolean pinkish() {
        return r > g + 25 && b >= g - 5;
    }

    boolean whitish() {
        return Math.min(r, Math.min(g, b)) > 140 && Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) < 60;
    }

    @Override
    public String toString() {
        return "[" + x0 + "," + y0 + " " + width() + "x" + height() + " rgb(" + r + "," + g + "," + b + ")]";
    }
}
