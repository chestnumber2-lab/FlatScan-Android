package com.flatscan.mobile;

import android.graphics.Bitmap;

import org.opencv.android.Utils;
import org.opencv.core.*;
import org.opencv.imgproc.CLAHE;
import org.opencv.imgproc.Imgproc;

import java.util.*;

public final class ScanEngine {
    public static final String[] MODES = {
        "Original color", "Enhanced color", "Grayscale", "Black & white"
    };

    public static final class Detection {
        public final double[] corners;
        public final boolean found;

        Detection(double[] c, boolean f) {
            corners = c;
            found = f;
        }
    }

    private ScanEngine() {}

    public static Detection detect(Bitmap bitmap) {
        Mat src = new Mat(),
                small = new Mat(),
                gray = new Mat(),
                blur = new Mat(),
                edge = new Mat(),
                binary = new Mat(),
                kernel = new Mat();
        try {
            Utils.bitmapToMat(bitmap, src);
            double scale = Math.min(1, 1000.0 / Math.max(src.cols(), src.rows()));
            Imgproc.resize(
                    src,
                    small,
                    new Size(Math.round(src.cols() * scale), Math.round(src.rows() * scale)));
            Imgproc.cvtColor(small, gray, Imgproc.COLOR_RGBA2GRAY);
            Imgproc.GaussianBlur(gray, blur, new Size(5, 5), 0);
            kernel.release();
            kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(5, 5));
            Imgproc.Canny(blur, edge, 45, 135);
            Imgproc.morphologyEx(edge, edge, Imgproc.MORPH_CLOSE, kernel);
            Imgproc.threshold(blur, binary, 0, 255, Imgproc.THRESH_BINARY | Imgproc.THRESH_OTSU);
            Imgproc.morphologyEx(binary, binary, Imgproc.MORPH_CLOSE, kernel);
            double[] best = null;
            double bestScore = 0;
            for (Mat mask : new Mat[] {edge, binary}) {
                List<MatOfPoint> contours = new ArrayList<>();
                Mat hierarchy = new Mat();
                try {
                    Imgproc.findContours(
                            mask,
                            contours,
                            hierarchy,
                            Imgproc.RETR_LIST,
                            Imgproc.CHAIN_APPROX_SIMPLE);
                    contours.sort(
                            (a, b) ->
                                    Double.compare(Imgproc.contourArea(b), Imgproc.contourArea(a)));
                    for (int i = 0; i < Math.min(35, contours.size()); i++) {
                        MatOfPoint c = contours.get(i);
                        double area =
                                Imgproc.contourArea(c) / (small.cols() * (double) small.rows());
                        if (area < .07 || area > .985) continue;
                        MatOfPoint2f f = new MatOfPoint2f(c.toArray()), approx = new MatOfPoint2f();
                        try {
                            double perimeter = Imgproc.arcLength(f, true);
                            for (double eps : new double[] {.015, .025, .035, .05}) {
                                Imgproc.approxPolyDP(f, approx, eps * perimeter, true);
                                Point[] p = approx.toArray();
                                if (p.length != 4) continue;
                                double[] q = new double[8];
                                for (int j = 0; j < 4; j++) {
                                    q[2 * j] = Geometry.clamp(p[j].x / (small.cols() - 1));
                                    q[2 * j + 1] = Geometry.clamp(p[j].y / (small.rows() - 1));
                                }
                                q = Geometry.order(q);
                                if (!Geometry.valid(q)) continue;
                                double qa = Geometry.area(q);
                                if (qa < .08 || qa > .97) continue;
                                int border = 0;
                                for (double v : q) if (v < .012 || v > .988) border++;
                                double fit = Math.min(area / qa, qa / area);
                                double score = qa * fit * (1 - .075 * border);
                                if (score > bestScore) {
                                    bestScore = score;
                                    best = q;
                                }
                                break;
                            }
                        } finally {
                            f.release();
                            approx.release();
                        }
                    }
                } finally {
                    hierarchy.release();
                    for (MatOfPoint c : contours) c.release();
                }
            }
            return best == null
                    ? new Detection(Geometry.inset(), false)
                    : new Detection(best, true);
        } finally {
            src.release();
            small.release();
            gray.release();
            blur.release();
            edge.release();
            binary.release();
            kernel.release();
        }
    }

    public static Bitmap rectify(Bitmap original, double[] q) {
        if (!Geometry.valid(q))
            throw new IllegalArgumentException("Corners must form a convex page");
        Mat src = new Mat(), dst = new Mat(), transform = null;
        MatOfPoint2f from = new MatOfPoint2f(), to = new MatOfPoint2f();
        try {
            Utils.bitmapToMat(original, src);
            int[] size = Geometry.outputSize(q, src.cols(), src.rows(), 2400);
            Point[] p = new Point[4];
            for (int i = 0; i < 4; i++)
                p[i] = new Point(q[2 * i] * (src.cols() - 1), q[2 * i + 1] * (src.rows() - 1));
            from.fromArray(p);
            to.fromArray(
                    new Point(0, 0),
                    new Point(size[0] - 1, 0),
                    new Point(size[0] - 1, size[1] - 1),
                    new Point(0, size[1] - 1));
            transform = Imgproc.getPerspectiveTransform(from, to);
            Imgproc.warpPerspective(
                    src,
                    dst,
                    transform,
                    new Size(size[0], size[1]),
                    Imgproc.INTER_CUBIC,
                    Core.BORDER_REPLICATE,
                    new Scalar(255, 255, 255, 255));
            return bitmap(dst);
        } finally {
            src.release();
            dst.release();
            from.release();
            to.release();
            if (transform != null) transform.release();
        }
    }

    public static double estimateBow(Bitmap rectified) {
        Mat src = new Mat(), small = new Mat(), gray = new Mat(), mask = new Mat();
        try {
            Utils.bitmapToMat(rectified, src);
            double s = Math.min(1, 560.0 / Math.max(src.cols(), src.rows()));
            Imgproc.resize(
                    src,
                    small,
                    new Size(
                            Math.max(1, Math.round(src.cols() * s)),
                            Math.max(1, Math.round(src.rows() * s))));
            if (Math.min(small.cols(), small.rows()) < 80) return 0;
            Imgproc.cvtColor(small, gray, Imgproc.COLOR_RGBA2GRAY);
            Imgproc.adaptiveThreshold(
                    gray,
                    mask,
                    255,
                    Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                    Imgproc.THRESH_BINARY_INV,
                    31,
                    12);
            byte[] bytes = new byte[mask.rows() * mask.cols()];
            mask.get(0, 0, bytes);
            return CurveModel.estimate(bytes, mask.cols(), mask.rows());
        } finally {
            src.release();
            small.release();
            gray.release();
            mask.release();
        }
    }

    public static Bitmap render(Bitmap rectified, double horizontal, double vertical, int mode) {
        return render(rectified, horizontal, vertical, mode, false, new double[9]);
    }

    public static Bitmap render(
            Bitmap rectified,
            double horizontal,
            double vertical,
            int mode,
            boolean shadows,
            double[] offsets) {
        CurveModel.Mesh mesh = new CurveModel.Mesh(offsets);
        Mat page = new Mat();
        try {
            Utils.bitmapToMat(rectified, page);
            if (mesh.isActive() || horizontal != 0 || vertical != 0) {
                Mat warped = new Mat();
                try {
                    remap(page, warped, mesh, horizontal, vertical);
                } catch (RuntimeException | Error e) {
                    warped.release();
                    throw e;
                }
                page.release();
                page = warped;
            }
            if (shadows) removeShadows(page);
            return filter(page, mode);
        } finally {
            page.release();
        }
    }

    private static void remap(
            Mat src, Mat dst, CurveModel.Mesh mesh, double horizontal, double vertical) {
        int w = src.cols(), h = src.rows();
        Mat mx = new Mat(), my = new Mat();
        try {
            mx.create(h, w, CvType.CV_32FC1);
            my.create(h, w, CvType.CV_32FC1);
            float[] xx = new float[w], yy = new float[w];
            for (int j = 0; j < h; j++) {
                double y = j / (double) (h - 1);
                for (int i = 0; i < w; i++) {
                    double x = i / (double) (w - 1);
                    // Compose inverse maps so both corrections need just one resampling.
                    double localY = mesh.sourceY(x, y);
                    xx[i] = (float) (CurveModel.sourceX(x, localY, vertical) * (w - 1));
                    yy[i] = (float) (CurveModel.sourceY(x, localY, horizontal) * (h - 1));
                }
                mx.put(j, 0, xx);
                my.put(j, 0, yy);
            }
            Imgproc.remap(src, dst, mx, my, Imgproc.INTER_LINEAR, Core.BORDER_REPLICATE);
        } finally {
            mx.release();
            my.release();
        }
    }

    /** Estimate paper illumination separately from ink and correct RGB with one gain field. */
    private static void removeShadows(Mat page) {
        Mat small = new Mat(), light = new Mat(), background = new Mat(), channel = new Mat();
        Mat kernel = null;
        try {
            double scale = Math.min(1, 640.0 / Math.max(page.cols(), page.rows()));
            Size size =
                    new Size(
                            Math.max(1, Math.round(page.cols() * scale)),
                            Math.max(1, Math.round(page.rows() * scale)));
            Imgproc.resize(page, small, size, 0, 0, Imgproc.INTER_AREA);
            Imgproc.cvtColor(small, light, Imgproc.COLOR_RGBA2GRAY);
            int radius = Math.max(2, Math.min(light.cols(), light.rows()) / 50);
            int diameter = 2 * radius + 1;
            kernel =
                    Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(diameter, diameter));
            // Closing fills dark glyphs. Blur the remaining background to avoid halos.
            Imgproc.morphologyEx(light, light, Imgproc.MORPH_CLOSE, kernel);
            Imgproc.GaussianBlur(light, light, new Size(0, 0), radius * .65);
            Core.max(light, new Scalar(96), light); // Bound gain on ink and very dark regions.
            Imgproc.resize(light, background, page.size(), 0, 0, Imgproc.INTER_LINEAR);
            for (int c = 0; c < 3; c++) {
                Core.extractChannel(page, channel, c);
                Core.divide(channel, background, channel, 250.0);
                Core.insertChannel(channel, page, c);
            }
        } finally {
            if (kernel != null) kernel.release();
            small.release();
            light.release();
            background.release();
            channel.release();
        }
    }

    private static Bitmap filter(Mat page, int mode) {
        if (mode == 0) return bitmap(page);
        Mat rgb = new Mat(), lab = new Mat(), gray = new Mat(), out = new Mat();
        CLAHE clahe = null;
        try {
            if (mode == 1 || mode == 2) clahe = Imgproc.createCLAHE(2.0, new Size(8, 8));
            if (mode == 1) {
                Imgproc.cvtColor(page, rgb, Imgproc.COLOR_RGBA2RGB);
                Imgproc.cvtColor(rgb, lab, Imgproc.COLOR_RGB2Lab);
                Core.extractChannel(lab, gray, 0);
                clahe.apply(gray, out);
                Core.insertChannel(out, lab, 0);
                Imgproc.cvtColor(lab, rgb, Imgproc.COLOR_Lab2RGB);
                Imgproc.cvtColor(rgb, page, Imgproc.COLOR_RGB2RGBA);
            } else {
                Imgproc.cvtColor(page, gray, Imgproc.COLOR_RGBA2GRAY);
                if (mode == 2) {
                    clahe.apply(gray, out);
                } else {
                    int block =
                            Math.min(
                                    51, Math.max(3, (Math.min(page.cols(), page.rows()) / 25) | 1));
                    Imgproc.adaptiveThreshold(
                            gray,
                            out,
                            255,
                            Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                            Imgproc.THRESH_BINARY,
                            block,
                            13);
                }
                Imgproc.cvtColor(out, page, Imgproc.COLOR_GRAY2RGBA);
            }
            return bitmap(page);
        } finally {
            if (clahe != null) {
                clahe.collectGarbage();
                clahe.clear();
            }
            rgb.release();
            lab.release();
            gray.release();
            out.release();
        }
    }

    private static Bitmap bitmap(Mat m) {
        Bitmap b = Bitmap.createBitmap(m.cols(), m.rows(), Bitmap.Config.ARGB_8888);
        Utils.matToBitmap(m, b);
        return b;
    }
}
