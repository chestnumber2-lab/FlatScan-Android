package com.flatscan.mobile;

/** Bounded, edge-anchored inverse remapping model. No Android dependencies. */
public final class CurveModel {
    private CurveModel() {}

    public static double arch(double x) {
        return 4 * x * (1 - x);
    }

    public static double sourceY(double x, double y, double bow) {
        return Geometry.clamp(y + bow * arch(x) * arch(y));
    }

    public static double sourceX(double x, double y, double bow) {
        return Geometry.clamp(x + bow * arch(y) * arch(x));
    }

    public static double destY(double x, double source, double bow) {
        double y = source;
        for (int i = 0; i < 5; i++) y = source - bow * arch(x) * arch(y);
        return Geometry.clamp(y);
    }

    /** Vertical corrections at quarter-page intervals, surrounded by a fixed rim. */
    public static final class Mesh {
        private final double[] grid = new double[25];
        private final boolean active;

        public Mesh(double[] offsets) {
            if (offsets == null || offsets.length != 9) {
                throw new IllegalArgumentException("Expected 9 page adjustments");
            }
            boolean moved = false;
            for (int i = 0; i < offsets.length; i++) {
                double d = offsets[i];
                if (!Double.isFinite(d))
                    throw new IllegalArgumentException("Invalid page adjustment");
                grid[6 + (i / 3) * 5 + i % 3] = Math.max(-.06, Math.min(.06, d));
                moved |= d != 0;
            }
            active = moved;
        }

        public boolean isActive() {
            return active;
        }

        private static double smooth(double t) {
            return t * t * (3 - 2 * t);
        }

        // Smoothstep has maximum slope 1.5. Even opposite extremes on adjacent
        // rows give dy'/dy >= 1 - 4 * .12 * 1.5 = .28, so rows cannot cross.
        public double sourceY(double x, double y) {
            if (!active) return y;
            int col = Math.min(3, (int) (4 * x));
            int row = Math.min(3, (int) (4 * y));
            double u = smooth(4 * x - col), v = smooth(4 * y - row);
            int i = 5 * row + col;
            double top = grid[i] * (1 - u) + grid[i + 1] * u;
            double bottom = grid[i + 5] * (1 - u) + grid[i + 6] * u;
            return y + top * (1 - v) + bottom * v;
        }
    }

    /** Estimate horizontal text-line bow via row projection. Mask: nonzero = dark ink. */
    public static double estimate(byte[] mask, int w, int h) {
        if (w < 80 || h < 80 || mask.length != w * h) return 0;
        int x0 = w / 12, x1 = w - x0, y0 = h / 10, y1 = h - y0;
        int[] xs = new int[w * h], ys = new int[w * h];
        int n = 0;
        int[] bands = new int[5];
        for (int y = y0; y < y1; y++)
            for (int x = x0; x < x1; x++)
                if (mask[y * w + x] != 0) {
                    xs[n] = x;
                    ys[n++] = y;
                    bands[Math.min(4, x * 5 / w)]++;
                }
        double fraction = n / (double) ((x1 - x0) * (y1 - y0));
        if (fraction < .008 || fraction > .36) return 0;
        for (int b : bands) if (b < n * .035) return 0;
        double base = score(xs, ys, n, w, h, 0), best = base, bow = 0;
        for (int i = -12; i <= 12; i++) {
            if (i == 0) continue;
            double b = i * .005, s = score(xs, ys, n, w, h, b);
            if (s > best) {
                best = s;
                bow = b;
            }
        }
        return best > base * 1.12 && Math.abs(bow) >= .01 ? bow : 0;
    }

    private static double score(int[] xs, int[] ys, int n, int w, int h, double b) {
        int[] bins = new int[h];
        for (int i = 0; i < n; i++) {
            double y = destY(xs[i] / (double) (w - 1), ys[i] / (double) (h - 1), b);
            int r = (int) Math.round(y * (h - 1));
            bins[r]++;
        }
        // Squared short-window projection emphasizes coherent text rows.
        double sum = 0;
        for (int i = h / 12 + 1; i < h - h / 12 - 1; i++) {
            double v = bins[i - 1] + 2.0 * bins[i] + bins[i + 1];
            sum += v * v;
        }
        return sum;
    }
}
