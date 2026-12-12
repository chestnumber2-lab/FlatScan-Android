package com.flatscan.mobile;

import java.util.Arrays;
import java.util.Comparator;

/** Normalized corner coordinates in clockwise TL, TR, BR, BL order. */
public final class Geometry {
    private Geometry() {}

    public static double[] inset() {
        return new double[] {.05, .05, .95, .05, .95, .95, .05, .95};
    }

    public static double[] order(double[] raw) {
        if (raw.length != 8) throw new IllegalArgumentException("Four points required");
        double cx = 0, cy = 0;
        for (int i = 0; i < 8; i += 2) {
            cx += raw[i] / 4;
            cy += raw[i + 1] / 4;
        }
        final double x = cx, y = cy;
        Integer[] ids = {0, 2, 4, 6};
        Arrays.sort(ids, Comparator.comparingDouble(i -> Math.atan2(raw[i + 1] - y, raw[i] - x)));
        int start = 0;
        for (int i = 1; i < 4; i++)
            if (raw[ids[i]] + raw[ids[i] + 1] < raw[ids[start]] + raw[ids[start] + 1]) start = i;
        double[] out = new double[8];
        for (int i = 0; i < 4; i++) {
            int j = ids[(i + start) % 4];
            out[2 * i] = raw[j];
            out[2 * i + 1] = raw[j + 1];
        }
        return out;
    }

    public static double area(double[] q) {
        double a = 0;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            a += q[2 * i] * q[2 * j + 1] - q[2 * j] * q[2 * i + 1];
        }
        return a / 2;
    }

    public static boolean valid(double[] q) {
        if (q == null || q.length != 8) return false;
        for (double v : q) if (!Double.isFinite(v) || v < 0 || v > 1) return false;
        if (area(q) < .015) return false;
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4, k = (i + 2) % 4;
            double ax = q[2 * j] - q[2 * i],
                    ay = q[2 * j + 1] - q[2 * i + 1],
                    bx = q[2 * k] - q[2 * j],
                    by = q[2 * k + 1] - q[2 * j + 1];
            if (ax * by - ay * bx < .001 || Math.hypot(ax, ay) < .045) return false;
        }
        return true;
    }

    public static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    public static int[] outputSize(double[] q, int w, int h, int cap) {
        double ww = Math.max(distance(q, 0, 1, w, h), distance(q, 3, 2, w, h));
        double hh = Math.max(distance(q, 0, 3, w, h), distance(q, 1, 2, w, h));
        double s = Math.min(1, cap / Math.max(ww, hh));
        return new int[] {
            Math.max(32, (int) Math.round(ww * s)), Math.max(32, (int) Math.round(hh * s))
        };
    }

    private static double distance(double[] q, int a, int b, int w, int h) {
        return Math.hypot((q[2 * a] - q[2 * b]) * (w - 1), (q[2 * a + 1] - q[2 * b + 1]) * (h - 1));
    }
}
