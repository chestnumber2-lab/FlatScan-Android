package com.flatscan.mobile;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.opencv.android.OpenCVLoader;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Uses the packaged native library, Android bitmap codecs and system PDF reader. */
@RunWith(AndroidJUnit4.class)
public class ScannerTest {
    private final List<Bitmap> images = new ArrayList<>();

    @BeforeClass
    public static void loadOpenCV() {
        assertTrue("OpenCV could not load on this ABI", OpenCVLoader.initLocal());
    }

    private Bitmap track(Bitmap image) {
        assertNotNull(image);
        images.add(image);
        return image;
    }

    private Bitmap sheet(int width, int height, int color) {
        Bitmap image = track(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888));
        image.eraseColor(color);
        return image;
    }

    @After
    public void releaseImages() {
        for (Bitmap image : images) image.recycle();
    }

    @Test
    public void detectsAndRectifiesSkewedPage() {
        Bitmap photo = sheet(601, 501, Color.BLACK);
        Path outline = new Path();
        outline.moveTo(120, 50);
        outline.lineTo(510, 90);
        outline.lineTo(540, 440);
        outline.lineTo(60, 400);
        outline.close();
        Paint paper = new Paint();
        paper.setColor(Color.WHITE);
        new Canvas(photo).drawPath(outline, paper);

        ScanEngine.Detection result = ScanEngine.detect(photo);
        assertTrue(result.found);
        assertArrayEquals(
                new double[] {.20, .10, .85, .18, .90, .88, .10, .80}, result.corners, .02);
        Bitmap page = track(ScanEngine.rectify(photo, result.corners));
        assertEquals(482, page.getWidth(), 10);
        assertEquals(355, page.getHeight(), 10);
        for (int x : new int[] {12, page.getWidth() - 13}) {
            for (int y : new int[] {12, page.getHeight() - 13}) {
                assertEquals("Background left in rectified page", Color.WHITE, page.getPixel(x, y));
            }
        }
    }

    @Test
    public void localAdjustmentLiftsInkOnlyNearSelectedHandle() {
        Bitmap page = sheet(401, 401, Color.WHITE);
        new Canvas(page).drawRect(0, 214, 401, 219, new Paint());
        double[] offsets = new double[9];
        offsets[4] = .04;
        Bitmap output = track(ScanEngine.render(page, 0, 0, 0, false, offsets));
        assertEquals(Color.BLACK, output.getPixel(200, 200));
        assertEquals(Color.WHITE, output.getPixel(200, 216));
        assertEquals(Color.BLACK, output.getPixel(100, 216));
    }

    @Test
    public void removesUnevenLightWithoutErasingInk() {
        Bitmap page = sheet(480, 320, Color.WHITE);
        Canvas canvas = new Canvas(page);
        Paint background = new Paint();
        background.setShader(
                new LinearGradient(
                        0,
                        0,
                        480,
                        0,
                        Color.rgb(120, 120, 120),
                        Color.WHITE,
                        Shader.TileMode.CLAMP));
        canvas.drawPaint(background);
        canvas.drawRect(40, 159, 440, 162, new Paint());
        Bitmap clean = track(ScanEngine.render(page, 0, 0, 0, true, new double[9]));
        int left = Color.red(clean.getPixel(60, 80));
        int right = Color.red(clean.getPixel(420, 80));
        assertTrue(left > 210);
        assertTrue(Math.abs(left - right) < 20);
        assertTrue(Color.red(clean.getPixel(60, 160)) < 40);
    }

    // Redirect the whole store, including its atomic index, away from real scans.
    private static Context isolatedStore() throws java.io.IOException {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File temp = Files.createTempDirectory(app.getCacheDir().toPath(), "exports").toFile();
        return new ContextWrapper(app) {
            @Override
            public File getFilesDir() {
                return temp;
            }
        };
    }

    private Bitmap exportImage(File page, boolean png) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Exporter.image(page, out, png);
        byte[] data = out.toByteArray();
        BitmapFactory.Options info = new BitmapFactory.Options();
        Bitmap image = track(BitmapFactory.decodeByteArray(data, 0, data.length, info));
        assertEquals(png ? "image/png" : "image/jpeg", info.outMimeType);
        return image;
    }

    @Test
    public void exportsDecodableImagesAndAnOrderedTwoPagePdf() throws Exception {
        Context isolated = isolatedStore();
        File temp = isolated.getFilesDir();
        try {
            PageStore store = new PageStore(isolated);
            store.add(sheet(120, 180, Color.BLUE));
            store.add(sheet(180, 120, Color.RED));
            store.move(1, 0);
            PageStore reopened = new PageStore(isolated);
            List<String> ids = reopened.list();
            assertEquals(2, ids.size());
            for (boolean png : new boolean[] {true, false}) {
                Bitmap image = exportImage(reopened.file(ids.get(0)), png);
                assertEquals(180, image.getWidth());
                assertTrue(Color.red(image.getPixel(90, 60)) > 230);
            }

            File document = new File(temp, "scan.pdf");
            try (FileOutputStream out = new FileOutputStream(document)) {
                Exporter.pdf(reopened, ids, out);
            }
            try (ParcelFileDescriptor file =
                            ParcelFileDescriptor.open(
                                    document, ParcelFileDescriptor.MODE_READ_ONLY);
                    PdfRenderer pdf = new PdfRenderer(file)) {
                assertEquals(2, pdf.getPageCount());
                for (int i = 0; i < 2; i++) {
                    try (PdfRenderer.Page page = pdf.openPage(i)) {
                        assertEquals(i == 0, page.getWidth() > page.getHeight());
                        Bitmap output = sheet(200, 200, Color.WHITE);
                        page.render(output, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                        int center = output.getPixel(100, 100);
                        assertTrue(
                                i == 0
                                        ? Color.red(center) - Color.blue(center) > 180
                                        : Color.blue(center) - Color.red(center) > 180);
                    }
                }
            }
        } finally {
            deleteTestFiles(temp);
        }
    }

    // The black mark starts at top left. A clockwise turn puts it at top right.
    private static void assertClockwiseMarker(Bitmap image) {
        int w = image.getWidth(), h = image.getHeight();
        assertTrue("Expected portrait output", h > w);
        assertTrue(Color.red(image.getPixel(4 * w / 5, h / 6)) < 30);
        assertTrue(Color.red(image.getPixel(w / 5, h / 6)) > 225);
        assertTrue(Color.red(image.getPixel(w / 5, 5 * h / 6)) > 225);
    }

    private static int[] pixels(Bitmap image) {
        int w = image.getWidth(), h = image.getHeight();
        int[] colors = new int[w * h];
        image.getPixels(colors, 0, w, 0, 0, w, h);
        return colors;
    }

    @Test
    public void rotatingSecondSavedPagePersistsAcrossThumbnailsAndExports() throws Exception {
        Context isolated = isolatedStore();
        File temp = isolated.getFilesDir();
        try {
            PageStore store = new PageStore(isolated);
            Bitmap landscape = sheet(480, 320, Color.WHITE);
            new Canvas(landscape).drawRect(32, 24, 128, 96, new Paint());
            Bitmap[] originals = {
                sheet(120, 180, Color.RED),
                landscape,
                sheet(120, 180, Color.GREEN),
                sheet(120, 180, Color.BLUE),
                sheet(120, 180, Color.YELLOW)
            };
            for (Bitmap original : originals) store.add(original);
            List<String> ids = store.list();
            assertEquals(5, ids.size());
            String id = ids.get(1);
            Bitmap rotated = track(store.rotateClockwise(id));
            assertEquals(320, rotated.getWidth());
            assertEquals(480, rotated.getHeight());
            assertClockwiseMarker(rotated);

            PageStore reopened = new PageStore(isolated);
            assertEquals(ids, reopened.list());
            for (int i = 0; i < ids.size(); i++) {
                Bitmap saved = track(BitmapFactory.decodeFile(reopened.file(ids.get(i)).getPath()));
                Bitmap expected = i == 1 ? rotated : originals[i];
                assertEquals(expected.getWidth(), saved.getWidth());
                assertEquals(expected.getHeight(), saved.getHeight());
                assertArrayEquals("Page " + (i + 1), pixels(expected), pixels(saved));
            }
            assertClockwiseMarker(track(reopened.thumbnail(id)));
            for (boolean png : new boolean[] {true, false}) {
                Bitmap exported = exportImage(reopened.file(id), png);
                assertEquals(320, exported.getWidth());
                assertEquals(480, exported.getHeight());
                assertClockwiseMarker(exported);
            }

            File document = new File(temp, "rotated.pdf");
            try (FileOutputStream out = new FileOutputStream(document)) {
                Exporter.pdf(reopened, reopened.list(), out);
            }
            try (ParcelFileDescriptor file =
                            ParcelFileDescriptor.open(
                                    document, ParcelFileDescriptor.MODE_READ_ONLY);
                    PdfRenderer pdf = new PdfRenderer(file);
                    PdfRenderer.Page second = pdf.openPage(1)) {
                assertEquals(5, pdf.getPageCount());
                assertTrue(second.getHeight() > second.getWidth());
                Bitmap output = sheet(second.getWidth(), second.getHeight(), Color.WHITE);
                second.render(output, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                assertClockwiseMarker(output);
            }

            for (int turn = 0; turn < 3; turn++) track(reopened.rotateClockwise(id));
            PageStore restored = new PageStore(isolated);
            assertEquals(ids, restored.list());
            Bitmap original = track(BitmapFactory.decodeFile(restored.file(id).getPath()));
            assertEquals(480, original.getWidth());
            assertEquals(320, original.getHeight());
            assertArrayEquals("Four turns must be lossless", pixels(landscape), pixels(original));
        } finally {
            deleteTestFiles(temp);
        }
    }

    private static void deleteTestFiles(File file) throws java.io.IOException {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTestFiles(child);
        Files.deleteIfExists(file.toPath());
    }
}
