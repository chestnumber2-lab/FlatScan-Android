import com.flatscan.mobile.*;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;

import javax.imageio.ImageIO;

public class CoreTest {
    private static void check(boolean b, String message) {
        if (!b) throw new AssertionError(message);
    }

    private static void testMesh() {
        CurveModel.Mesh flat = new CurveModel.Mesh(new double[9]);
        check(!flat.isActive() && flat.sourceY(.57, .32) == .32, "neutral mesh");
        for (int i = 0; i < 9; i++) {
            double[] shifts = new double[9];
            shifts[i] = .04;
            CurveModel.Mesh mesh = new CurveModel.Mesh(shifts);
            shifts[i] = 0; // Subsequent edits cannot affect this render.
            for (int j = 0; j < 9; j++) {
                double x = (1 + j % 3) * .25, y = (1 + j / 3) * .25;
                check(mesh.sourceY(x, y) == y + (i == j ? .04 : 0), "local mesh control");
            }
        }
        // Alternate saturated adjustments to maximize gradients between neighbors.
        for (double sign : new double[] {-1, 1}) {
            double[] shifts = new double[9];
            for (int i = 0; i < 9; i++) shifts[i] = sign * (i % 2 == 0 ? .1 : -.1);
            CurveModel.Mesh mesh = new CurveModel.Mesh(shifts);
            check(mesh.sourceY(.5, .5) == .5 + sign * .06, "mesh limit");
            for (int i = 0; i <= 80; i++) {
                double x = i / 80.0;
                check(mesh.sourceY(x, 0) == 0 && mesh.sourceY(x, 1) == 1, "top and bottom fixed");
                check(mesh.sourceY(0, x) == x && mesh.sourceY(1, x) == x, "sides fixed");
                double prev = 0;
                for (int j = 1; j <= 80; j++) {
                    double localY = mesh.sourceY(x, j / 80.0);
                    double warpedY = CurveModel.sourceY(x, localY, sign * .12);
                    check(warpedY > prev, "combined warp must preserve row order");
                    prev = warpedY;
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        testMesh();
        double[] q = Geometry.order(new double[] {.9, .9, .12, .11, .1, .8, .91, .14});
        check(Geometry.valid(q), "valid ordered quad");
        check(q[0] == .12, "top-left first");
        check(!Geometry.valid(new double[] {0, 0, 1, 1, 1, 0, 0, 1}), "reject crossed quad");
        check(
                !Geometry.valid(new double[] {0, 0, .001, 0, .001, .001, 0, .001}),
                "reject tiny quad");
        int[] size = Geometry.outputSize(new double[] {0, 0, 1, 0, 1, 1, 0, 1}, 3000, 4000, 2400);
        check(size[1] == 2400 && Math.abs(size[0] - 1800) < 2, "size cap/aspect");
        check(
                CurveModel.sourceY(0, .5, .1) == .5 && CurveModel.sourceY(.5, 0, .1) == 0,
                "edge anchored");
        for (double bow : new double[] {-.12, .12})
            for (int x = 0; x <= 20; x++)
                for (int y = 0; y < 20; y++)
                    check(
                            CurveModel.sourceY(x / 20.0, y / 20.0, bow)
                                    < CurveModel.sourceY(x / 20.0, (y + 1) / 20.0, bow),
                            "monotonic warp");
        int w = 400, h = 500;
        for (double bow : new double[] {-.04, 0, .035}) {
            byte[] mask = new byte[w * h];
            for (int line = 1; line <= 12; line++) {
                double y = .12 + line * .057;
                for (int x = 30; x < w - 30; x++) {
                    if ((x / 11) % 5 == 4) continue;
                    int sy =
                            (int)
                                    Math.round(
                                            CurveModel.sourceY(x / (double) (w - 1), y, bow)
                                                    * (h - 1));
                    for (int t = -2; t <= 2; t++) mask[(sy + t) * w + x] = (byte) 255;
                }
            }
            double got = CurveModel.estimate(mask, w, h);
            System.out.println("Bow expected " + bow + ", estimated " + got);
            check(Math.abs(got - bow) <= .01, "synthetic bow estimate");
        }
        check(CurveModel.estimate(new byte[w * h], w, h) == 0, "blank fallback");
        if (args.length > 0) {
            try (OutputStream out = new FileOutputStream(args[0])) {
                RasterPdf pdf = new RasterPdf(out, 2);
                for (int i = 0; i < 2; i++) {
                    int iw = i == 0 ? 400 : 600, ih = i == 0 ? 600 : 400;
                    BufferedImage im = new BufferedImage(iw, ih, BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = im.createGraphics();
                    g.setColor(Color.WHITE);
                    g.fillRect(0, 0, iw, ih);
                    g.setColor(Color.BLACK);
                    g.setFont(new Font("SansSerif", Font.BOLD, 32));
                    g.drawString("Test page " + (i + 1), 25, 60);
                    g.setColor(Color.BLUE);
                    g.fillRect(25, 90, iw - 50, ih - 120);
                    g.dispose();
                    ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
                    ImageIO.write(im, "jpeg", jpeg);
                    pdf.addJpeg(jpeg.toByteArray(), iw, ih);
                }
                pdf.finish();
            }
        }
        System.out.println("Core tests passed");
    }
}
