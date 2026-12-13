package com.flatscan.mobile;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;

import androidx.core.content.FileProvider;
import androidx.core.view.WindowCompat;

import org.opencv.android.OpenCVLoader;

import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    private static final int CAMERA = 101,
            IMPORT = 102,
            EXPORT_PDF = 103,
            EXPORT_JPG = 104,
            EXPORT_PNG = 105;
    private static final int BG = 0xfff5f8f7,
            INK = 0xff142e2e,
            TEAL = 0xff006b60,
            MINT = 0xffcef5e6,
            MUTED = 0xff516963,
            PALE = 0xffe3efeb,
            WHITE = Color.WHITE;
    private static final int HOME = 0, CROP = 1, ADJUST = 2, PAGE = 3;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout root;
    private TextView status;
    private PageStore store;
    private boolean ready, busy;
    private String pendingCapture, pendingImage;
    private ArrayList<String> pendingPdf;
    private int screen;
    private Bitmap original, rectified;
    private CropView crop;
    private MeshView preview;
    private double autoBow;
    private SeekBar bowH, bowV;
    private Switch shadows;
    private int mode;
    private volatile int previewVersion;
    private Runnable pendingPreview;
    private ProgressBar rendering;
    private int scrollTo;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        if (state != null) {
            pendingCapture = state.getString("capture");
            pendingImage = state.getString("image");
            pendingPdf = state.getStringArrayList("pdf");
        }
        try {
            store = new PageStore(this);
            ready = OpenCVLoader.initLocal();
        } catch (Exception | LinkageError e) {
            ready = false;
        }
        showHome();
        if (!ready)
            message("Scanner initialization failed. Check the OpenCV build and local storage.");
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putString("capture", pendingCapture);
        b.putString("image", pendingImage);
        b.putStringArrayList("pdf", pendingPdf);
    }

    @Override
    protected void onDestroy() {
        cancelPreview();
        worker.shutdown();
        super.onDestroy();
    }

    private int dp(float x) {
        return Math.round(x * getResources().getDisplayMetrics().density);
    }

    private TextView text(String label, int size, int color) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        return t;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(radius));
        d.setColor(color);
        return d;
    }

    private LinearLayout.LayoutParams fill(int height) {
        return new LinearLayout.LayoutParams(MATCH_PARENT, dp(height));
    }

    private LinearLayout.LayoutParams flex() {
        return new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1);
    }

    private LinearLayout.LayoutParams slot(int height, int gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(height), 1);
        lp.setMarginStart(dp(gap));
        return lp;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(l, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        return l;
    }

    private void space(int height) {
        root.addView(new Space(this), fill(height));
    }

    private void icon(TextView view, int resource, int size) {
        Drawable d = getDrawable(resource).mutate();
        d.setBounds(0, 0, dp(size), dp(size));
        d.setTint(view.getCurrentTextColor());
        view.setCompoundDrawablesRelative(d, null, null, null);
        view.setCompoundDrawablePadding(dp(7));
    }

    private TextView button(String label, int img, int bg, Runnable action) {
        int fg = bg == TEAL ? WHITE : (bg == PALE || bg == MINT ? TEAL : INK);
        TextView b = text(label, 15, fg);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(8), 0, dp(8), 0);
        b.setBackground(
                new RippleDrawable(
                        ColorStateList.valueOf(0x27008070), round(bg, 16), round(WHITE, 16)));
        b.setOnClickListener(
                v -> {
                    if (!busy) action.run();
                });
        if (img != 0) icon(b, img, 20);
        b.setMaxLines(1);
        b.setAutoSizeTextTypeUniformWithConfiguration(
                11, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        return b;
    }

    private ImageButton iconButton(int img, String description, Runnable action) {
        ImageButton b = new ImageButton(this);
        b.setContentDescription(description);
        b.setImageResource(img);
        b.setImageTintList(ColorStateList.valueOf(INK));
        b.setBackground(
                new RippleDrawable(ColorStateList.valueOf(0x30008070), null, round(WHITE, 24)));
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        b.setOnClickListener(
                v -> {
                    if (!busy) action.run();
                });
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        return b;
    }

    private void base() {
        root = column();
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener(
                (v, in) -> {
                    int l, t, r, b;
                    if (Build.VERSION.SDK_INT >= 30) {
                        Insets i =
                                in.getInsets(
                                        WindowInsets.Type.systemBars()
                                                | WindowInsets.Type.displayCutout());
                        l = i.left;
                        t = i.top;
                        r = i.right;
                        b = i.bottom;
                    } else {
                        l = in.getSystemWindowInsetLeft();
                        t = in.getSystemWindowInsetTop();
                        r = in.getSystemWindowInsetRight();
                        b = in.getSystemWindowInsetBottom();
                    }
                    v.setPadding(dp(16) + l, dp(10) + t, dp(16) + r, dp(16) + b);
                    return in;
                });
        setContentView(root);
        root.requestApplyInsets();
        status = text("", 14, TEAL);
        status.setGravity(Gravity.CENTER);
        status.setVisibility(View.GONE);
        root.addView(status, fill(26));
    }

    private void header(String title, String hint, Runnable back) {
        base();
        LinearLayout bar = row(root);
        bar.addView(iconButton(R.drawable.ic_back, "Back", back));
        TextView h = text(title, 22, INK);
        h.setTypeface(null, Typeface.BOLD);
        h.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(h, slot(52, 2));
        bar.addView(text(hint, 13, MUTED));
        space(10);
    }

    private void message(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private void fail(Throwable t) {
        String s = t.getMessage();
        if (t instanceof OutOfMemoryError)
            s = "This image needs too much memory. Try a smaller photo.";
        message(s == null ? "Operation failed: " + t.getClass().getSimpleName() : s);
    }

    private <T> void work(String label, Callable<T> task, Consumer<T> done) {
        if (busy) return;
        busy = true;
        status.setText(label);
        status.setVisibility(View.VISIBLE);
        worker.execute(
                () -> {
                    try {
                        T result = task.call();
                        runOnUiThread(
                                () -> {
                                    if (isDestroyed()) return;
                                    busy = false;
                                    status.setVisibility(View.GONE);
                                    try {
                                        done.accept(result);
                                    } catch (RuntimeException e) {
                                        fail(e);
                                    }
                                });
                    } catch (Exception | OutOfMemoryError | LinkageError e) {
                        runOnUiThread(
                                () -> {
                                    if (isDestroyed()) return;
                                    busy = false;
                                    status.setVisibility(View.GONE);
                                    fail(e);
                                });
                    }
                });
    }

    private void showHome() {
        cancelPreview();
        preview = null;
        rectified = null;
        original = null;
        crop = null;
        shadows = null;
        bowH = bowV = null;
        rendering = null;
        screen = HOME;
        base();
        LinearLayout bar = row(root);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_scanner);
        bar.addView(logo, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView title = text("FlatScan", 25, INK);
        title.setLetterSpacing(-.035f);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(title, slot(54, 10));
        TextView offline = text("On device", 12, TEAL);
        offline.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        offline.setBackground(round(PALE, 20));
        offline.setPadding(dp(11), dp(7), dp(11), dp(7));
        icon(offline, R.drawable.ic_lock, 15);
        bar.addView(offline);

        if (store == null) {
            root.addView(
                    text(
                            "Couldn’t open your document. Check available storage and reopen"
                                    + " FlatScan.",
                            16,
                            INK));
            return;
        }
        List<String> ids = store.list();
        if (ids.isEmpty()) {
            LinearLayout empty = column();
            empty.setGravity(Gravity.CENTER);
            ScrollView body = new ScrollView(this);
            body.setFillViewport(true);
            body.addView(empty);
            root.addView(body, flex());
            ImageView art = new ImageView(this);
            art.setImageResource(R.drawable.scan_art);
            empty.addView(art, fill(206));
            TextView titleText = text("Scan your first page", 25, INK);
            titleText.setGravity(Gravity.CENTER);
            titleText.setTypeface(null, Typeface.BOLD);
            titleText.setPadding(0, dp(22), 0, dp(12));
            empty.addView(titleText);
            TextView caption =
                    text(
                            "Take a photo or choose an image.\n"
                                    + "FlatScan finds the edges and straightens\n"
                                    + "the page, even when you’re offline.",
                            15,
                            MUTED);
            caption.setGravity(Gravity.CENTER);
            caption.setLineSpacing(dp(4), 1);
            empty.addView(caption);
            space(12);
            root.addView(button("Take photo", R.drawable.ic_camera, TEAL, this::camera), fill(58));
            space(10);
            root.addView(
                    button("Import from gallery", R.drawable.ic_gallery, PALE, this::pick),
                    fill(54));
        } else {
            space(14);
            LinearLayout heading = row(root);
            TextView count = text(ids.size() == 1 ? "1 page" : ids.size() + " pages", 21, INK);
            count.setTypeface(null, Typeface.BOLD);
            count.setGravity(Gravity.CENTER_VERTICAL);
            heading.addView(count, slot(48, 0));
            heading.addView(
                    button("Clear all", R.drawable.ic_delete, Color.TRANSPARENT, this::clear));
            ListView list = new ListView(this);
            list.setDivider(new ColorDrawable(BG));
            list.setDividerHeight(dp(10));
            list.setSelector(android.R.color.transparent);
            list.setAdapter(new PageAdapter(ids));
            root.addView(list, flex());
            list.setSelection(Math.min(scrollTo, ids.size() - 1));
            space(12);
            LinearLayout add = row(root);
            add.addView(
                    button("Take photo", R.drawable.ic_camera, PALE, this::camera), slot(50, 0));
            add.addView(button("Import", R.drawable.ic_gallery, PALE, this::pick), slot(50, 10));
            space(10);
            root.addView(
                    button("Export PDF", R.drawable.ic_pdf, TEAL, this::startPdfExport), fill(56));
        }
    }

    private final class PageAdapter extends BaseAdapter {
        private final List<String> ids;

        PageAdapter(List<String> ids) {
            this.ids = ids;
        }

        public int getCount() {
            return ids.size();
        }

        public String getItem(int i) {
            return ids.get(i);
        }

        public long getItemId(int i) {
            return i;
        }

        public View getView(int i, View recycled, ViewGroup parent) {
            String id = getItem(i);
            LinearLayout item = new LinearLayout(MainActivity.this);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(12), dp(12), dp(2), dp(12));
            item.setBackground(round(WHITE, 18));
            ImageView thumb = new ImageView(MainActivity.this);
            thumb.setBackground(round(BG, 8));
            thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
            item.addView(thumb, new LinearLayout.LayoutParams(dp(72), dp(92)));
            worker.execute(
                    () -> {
                        if (screen != HOME) return;
                        Bitmap bitmap = store.thumbnail(id);
                        main.post(
                                () -> {
                                    if (thumb.isAttachedToWindow()) thumb.setImageBitmap(bitmap);
                                });
                    });
            LinearLayout details = column();
            TextView info = text("Page " + (i + 1), 16, INK);
            info.setTypeface(null, Typeface.BOLD);
            info.setGravity(Gravity.CENTER_VERTICAL);
            details.addView(info, fill(38));
            TextView rotate =
                    button(
                            getString(R.string.rotate),
                            R.drawable.ic_rotate,
                            PALE,
                            () ->
                                    rotatePage(
                                            id,
                                            bitmap -> {
                                                bitmap.recycle();
                                                notifyDataSetChanged();
                                            }));
            rotate.setContentDescription(getString(R.string.rotate_description, i + 1));
            details.addView(rotate, new LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)));
            item.addView(details, slot(86, 12));
            item.setOnClickListener(
                    v -> {
                        if (!busy) showPage(id, i);
                    });
            if (ids.size() > 1) {
                LinearLayout arrows = column();
                ImageButton up = iconButton(R.drawable.ic_up, "Move page up", () -> move(i, i - 1));
                ImageButton down =
                        iconButton(R.drawable.ic_down, "Move page down", () -> move(i, i + 1));
                if (i == 0) up.setVisibility(View.INVISIBLE);
                if (i == ids.size() - 1) down.setVisibility(View.INVISIBLE);
                arrows.addView(up);
                arrows.addView(down);
                item.addView(arrows);
            }
            ImageButton menu =
                    iconButton(R.drawable.ic_more, "Page " + (i + 1) + " options", () -> {});
            menu.setOnClickListener(
                    v -> {
                        if (busy) return;
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle("Page " + (i + 1))
                                .setItems(
                                        new String[] {"Save as JPEG", "Save as PNG", "Delete page"},
                                        (d, which) -> {
                                            if (which == 2) confirmDelete(i);
                                            else startImageExport(id, which == 1);
                                        })
                                .show();
                    });
            item.addView(menu);
            return item;
        }
    }

    private void clear() {
        new AlertDialog.Builder(this)
                .setTitle("Clear all pages?")
                .setMessage("Files you exported will stay on your device.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton(
                        "Clear",
                        (d, w) ->
                                work(
                                        "Clearing…",
                                        () -> {
                                            store.clear();
                                            return null;
                                        },
                                        r -> showHome()))
                .show();
    }

    private void move(int a, int b) {
        work(
                "Reordering…",
                () -> {
                    store.move(a, b);
                    return null;
                },
                r -> {
                    scrollTo = Math.max(0, b - 1);
                    showHome();
                });
    }

    private void confirmDelete(int i) {
        new AlertDialog.Builder(this)
                .setTitle("Delete page " + (i + 1) + "?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton(
                        "Delete",
                        (d, w) ->
                                work(
                                        "Deleting…",
                                        () -> {
                                            store.remove(i);
                                            return null;
                                        },
                                        r -> {
                                            scrollTo = Math.max(0, i - 1);
                                            showHome();
                                        }))
                .show();
    }

    private void rotatePage(String id, Consumer<Bitmap> onRotated) {
        work(getString(R.string.rotating), () -> store.rotateClockwise(id), onRotated);
    }

    private void showPage(String id, int i) {
        work(
                "Loading page…",
                () -> BitmapFactory.decodeFile(store.file(id).getPath()),
                b -> {
                    if (b == null) {
                        message("Page could not be opened");
                        return;
                    }
                    scrollTo = Math.max(0, i - 1);
                    screen = PAGE;
                    header("Page " + (i + 1), "Saved scan", this::showHome);
                    ImageView image = new ImageView(this);
                    image.setImageBitmap(b);
                    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    root.addView(image, flex());
                    space(14);
                    root.addView(
                            button(
                                    getString(R.string.rotate_clockwise),
                                    R.drawable.ic_rotate,
                                    PALE,
                                    () -> rotatePage(id, image::setImageBitmap)),
                            fill(50));
                    space(10);
                    LinearLayout actions = row(root);
                    actions.addView(
                            button("Save JPEG", 0, TEAL, () -> startImageExport(id, false)),
                            slot(52, 0));
                    actions.addView(
                            button("Save PNG", 0, TEAL, () -> startImageExport(id, true)),
                            slot(52, 10));
                });
    }

    private void camera() {
        if (!ready) {
            message("Scanner not initialized");
            return;
        }
        try {
            File folder = new File(getCacheDir(), "capture");
            if (!folder.isDirectory() && !folder.mkdirs())
                throw new IOException("Cannot create capture folder");
            File f = File.createTempFile("capture_", ".jpg", folder);
            pendingCapture = f.getAbsolutePath();
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            intent.setClipData(ClipData.newRawUri("photo", uri));
            intent.addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            startActivityForResult(intent, CAMERA);
        } catch (Exception e) {
            if (pendingCapture != null) new File(pendingCapture).delete();
            pendingCapture = null;
            fail(e);
        }
    }

    private void pick() {
        if (!ready) {
            message("Scanner not initialized");
            return;
        }
        Intent i =
                new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .setType("image/*")
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        try {
            startActivityForResult(i, IMPORT);
        } catch (ActivityNotFoundException e) {
            fail(e);
        }
    }

    private Bitmap decode(ImageDecoder.Source source) throws IOException {
        return ImageDecoder.decodeBitmap(
                source,
                (decoder, info, s) -> {
                    int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                    double scale = Math.min(1, 3000.0 / Math.max(w, h));
                    decoder.setTargetSize(
                            Math.max(1, (int) Math.round(w * scale)),
                            Math.max(1, (int) Math.round(h * scale)));
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
                });
    }

    private static final class Loaded {
        final Bitmap b;
        final ScanEngine.Detection d;

        Loaded(Bitmap b, ScanEngine.Detection d) {
            this.b = b;
            this.d = d;
        }
    }

    private Loaded loaded(Bitmap raw) {
        Bitmap b = raw;
        if (raw.getConfig() != Bitmap.Config.ARGB_8888) {
            b = raw.copy(Bitmap.Config.ARGB_8888, false);
            raw.recycle();
        }
        try {
            if (b.getWidth() < 32 || b.getHeight() < 32)
                throw new IllegalArgumentException("Image is too small");
            return new Loaded(b, ScanEngine.detect(b));
        } catch (RuntimeException | OutOfMemoryError e) {
            b.recycle();
            throw e;
        }
    }

    private void load(ImageDecoder.Source source, File cleanup) {
        work(
                "Detecting page edges…",
                () -> {
                    try {
                        return loaded(decode(source));
                    } finally {
                        if (cleanup != null) cleanup.delete();
                    }
                },
                v -> {
                    original = v.b;
                    showCrop(v.d);
                });
    }

    private void showCrop(ScanEngine.Detection d) {
        screen = CROP;
        header("Adjust corners", "1 of 2", this::onBackPressed);
        TextView hint =
                text(
                        d.found
                                ? "Drag the corners to fit the page."
                                : "No edges found. Drag each corner to the page.",
                        14,
                        MUTED);
        hint.setGravity(Gravity.CENTER);
        root.addView(hint);
        space(12);
        crop = new CropView(this, original, d.corners);
        crop.setBackground(round(INK, 18));
        crop.setClipToOutline(true);
        root.addView(crop, flex());
        space(12);
        LinearLayout tools = row(root);
        tools.addView(
                button(
                        "Detect",
                        R.drawable.ic_auto,
                        PALE,
                        () ->
                                work(
                                        "Detecting edges…",
                                        () -> ScanEngine.detect(original),
                                        v -> {
                                            if (v.found) crop.setCorners(v.corners);
                                            else
                                                message(
                                                        "No reliable page found. Adjust the corners"
                                                                + " manually.");
                                        })),
                slot(48, 0));
        tools.addView(
                button(
                        "Full",
                        R.drawable.ic_frame,
                        PALE,
                        () -> crop.setCorners(new double[] {0, 0, 1, 0, 1, 1, 0, 1})),
                slot(48, 6));
        tools.addView(
                button(
                        "Rotate",
                        R.drawable.ic_rotate,
                        PALE,
                        () -> {
                            Bitmap old = original;
                            work(
                                    "Rotating…",
                                    () -> {
                                        Matrix m = new Matrix();
                                        m.postRotate(90);
                                        return loaded(
                                                Bitmap.createBitmap(
                                                        old,
                                                        0,
                                                        0,
                                                        old.getWidth(),
                                                        old.getHeight(),
                                                        m,
                                                        true));
                                    },
                                    v -> {
                                        original = v.b;
                                        showCrop(v.d);
                                    });
                        }),
                slot(48, 6));
        space(10);
        root.addView(
                button(
                        "Correct perspective",
                        R.drawable.ic_check,
                        TEAL,
                        () -> {
                            double[] q = crop.corners();
                            work(
                                    "Straightening page…",
                                    () -> {
                                        Bitmap r = ScanEngine.rectify(original, q);
                                        return new Correction(r, ScanEngine.estimateBow(r));
                                    },
                                    v -> {
                                        rectified = v.page;
                                        autoBow = v.bow;
                                        showAdjust();
                                    });
                        }),
                fill(54));
    }

    private static final class Correction {
        final Bitmap page;
        final double bow;

        Correction(Bitmap page, double bow) {
            this.page = page;
            this.bow = bow;
        }
    }

    private void backToCrop() {
        cancelPreview();
        preview = null;
        rectified = null;
        showCrop(new ScanEngine.Detection(crop.corners(), true));
    }

    private void showAdjust() {
        screen = ADJUST;
        header("Enhance page", "2 of 2", this::backToCrop);
        preview = new MeshView(this, this::queuePreview);
        preview.setBackground(round(0xff1d3333, 18));
        preview.setClipToOutline(true);
        preview.setPadding(dp(10), dp(10), dp(10), dp(10));
        preview.setImageBitmap(rectified);
        root.addView(preview, flex());
        rendering = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        rendering.setIndeterminate(true);
        root.addView(rendering, fill(6));
        space(6);
        LinearLayout tabs = row(root);
        space(6);
        LinearLayout look = column(), curves = column(), mesh = column();
        for (LinearLayout group : new LinearLayout[] {look, curves, mesh}) {
            root.addView(group, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        tabs(
                tabs,
                new String[] {"Filters", "Curve", "Fine tune"},
                0,
                i -> {
                    look.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
                    curves.setVisibility(i == 1 ? View.VISIBLE : View.GONE);
                    mesh.setVisibility(i == 2 ? View.VISIBLE : View.GONE);
                    preview.showHandles(i == 2);
                });

        mode = 1;
        tabs(
                row(look),
                new String[] {"Original", "Color", "Gray", "B&W"},
                mode,
                i -> {
                    mode = i;
                    queuePreview();
                });
        shadows = new Switch(this);
        shadows.setText(R.string.remove_shadows);
        shadows.setTextSize(15);
        shadows.setTextColor(INK);
        shadows.setPadding(dp(8), 0, dp(8), 0);
        shadows.setChecked(true);
        shadows.setOnCheckedChangeListener((v, b) -> queuePreview());
        look.addView(shadows, fill(54));

        bowH = slider(curves, "Text bow", (int) Math.round(autoBow * 1000));
        bowV = slider(curves, "Side bow", 0);
        LinearLayout options = row(curves);
        options.addView(
                button(
                        "Auto curve",
                        R.drawable.ic_auto,
                        PALE,
                        () -> {
                            bowH.setProgress(120 + (int) Math.round(autoBow * 1000));
                            bowV.setProgress(120);
                        }),
                slot(44, 0));
        options.addView(
                button(
                        "Reset",
                        0,
                        PALE,
                        () -> {
                            bowH.setProgress(120);
                            bowV.setProgress(120);
                        }),
                slot(44, 8));

        TextView hint =
                text(
                        "Drag a dot up or down to straighten uneven lines. Switch tabs to hide the"
                                + " grid.",
                        14,
                        MUTED);
        hint.setGravity(Gravity.CENTER);
        hint.setLineSpacing(dp(2), 1);
        hint.setPadding(dp(5), dp(10), dp(5), dp(10));
        mesh.addView(hint);
        mesh.addView(button("Reset grid", 0, PALE, preview::reset), fill(44));
        space(10);
        root.addView(button("Add page", R.drawable.ic_check, TEAL, this::addPage), fill(54));
        queuePreview();
    }

    private void tabs(LinearLayout row, String[] labels, int selected, Consumer<Integer> onSelect) {
        TextView[] buttons = new TextView[labels.length];
        Consumer<Integer> select =
                index -> {
                    for (int j = 0; j < buttons.length; j++) {
                        TextView tab = buttons[j];
                        tab.setSelected(index == j);
                        tab.setTextColor(index == j ? TEAL : MUTED);
                        tab.setBackground(round(index == j ? MINT : Color.TRANSPARENT, 13));
                    }
                    onSelect.accept(index);
                };
        row.setBackground(round(WHITE, 15));
        row.setPadding(dp(3), dp(3), dp(3), dp(3));
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView tab = button(labels[i], 0, WHITE, () -> select.accept(idx));
            tab.setPadding(dp(3), 0, dp(3), 0);
            buttons[i] = tab;
            row.addView(tab, slot(42, 0));
        }
        select.accept(selected);
    }

    private SeekBar slider(LinearLayout parent, String label, int initial) {
        LinearLayout line = row(parent);
        TextView name = text(label, 13, INK);
        name.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(name);
        SeekBar s = new SeekBar(this);
        s.setContentDescription(label);
        s.setMax(240);
        s.setProgress(initial + 120);
        TextView percent = text("", 13, TEAL);
        percent.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        line.addView(s, slot(44, 4));
        line.addView(percent, new LinearLayout.LayoutParams(dp(62), dp(44)));
        percent.setText(String.format(Locale.US, "%+.1f%%", initial / 10.0));
        s.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
                    public void onStartTrackingTouch(SeekBar b) {}

                    public void onStopTrackingTouch(SeekBar b) {}

                    public void onProgressChanged(SeekBar b, int p, boolean user) {
                        percent.setText(String.format(Locale.US, "%+.1f%%", (p - 120) / 10.0));
                        queuePreview();
                    }
                });
        return s;
    }

    private void cancelPreview() {
        previewVersion++;
        if (pendingPreview != null) main.removeCallbacks(pendingPreview);
        pendingPreview = null;
    }

    // Debounce gestures and drop stale requests before and after OpenCV work.
    private void queuePreview() {
        if (screen != ADJUST || busy) return;
        cancelPreview();
        int version = previewVersion;
        rendering.setVisibility(View.VISIBLE);
        pendingPreview =
                () -> {
                    if (version != previewVersion || isDestroyed()) return;
                    Edits edits = new Edits();
                    Bitmap page = rectified;
                    worker.execute(
                            () -> {
                                if (version != previewVersion) return;
                                try {
                                    double scale =
                                            Math.min(
                                                    1,
                                                    1100.0
                                                            / Math.max(
                                                                    page.getWidth(),
                                                                    page.getHeight()));
                                    Bitmap small =
                                            Bitmap.createScaledBitmap(
                                                    page,
                                                    Math.max(1, (int) (page.getWidth() * scale)),
                                                    Math.max(1, (int) (page.getHeight() * scale)),
                                                    true);
                                    Bitmap result;
                                    try {
                                        result = edits.render(small);
                                    } finally {
                                        if (small != page) small.recycle();
                                    }
                                    main.post(
                                            () -> {
                                                if (version != previewVersion) {
                                                    result.recycle();
                                                    return;
                                                }
                                                preview.setImageBitmap(result);
                                                rendering.setVisibility(View.INVISIBLE);
                                            });
                                } catch (RuntimeException | OutOfMemoryError | LinkageError e) {
                                    main.post(
                                            () -> {
                                                if (version != previewVersion) return;
                                                rendering.setVisibility(View.INVISIBLE);
                                                fail(e);
                                            });
                                }
                            });
                };
        main.postDelayed(pendingPreview, 110);
    }

    // Snapshot every adjustment on the UI thread before handing pixels to the worker.
    private final class Edits {
        final double horizontal = (bowH.getProgress() - 120) / 1000.0;
        final double vertical = (bowV.getProgress() - 120) / 1000.0;
        final int filter = mode;
        final boolean removeShadows = shadows.isChecked();
        final double[] offsets = preview.offsets();

        Bitmap render(Bitmap b) {
            return ScanEngine.render(b, horizontal, vertical, filter, removeShadows, offsets);
        }
    }

    private void addPage() {
        cancelPreview();
        rendering.setVisibility(View.INVISIBLE);
        Edits edits = new Edits();
        work(
                "Saving page…",
                () -> {
                    Bitmap b = edits.render(rectified);
                    try {
                        store.add(b);
                        return null;
                    } finally {
                        b.recycle();
                    }
                },
                r -> {
                    scrollTo = Math.max(0, store.list().size() - 2);
                    showHome();
                });
    }

    private String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
    }

    private void saveAs(String type, String name, int code) {
        Intent i =
                new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .setType(type)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .putExtra(Intent.EXTRA_TITLE, name)
                        .putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        try {
            startActivityForResult(i, code);
        } catch (ActivityNotFoundException e) {
            fail(e);
        }
    }

    private void startImageExport(String id, boolean png) {
        pendingImage = id;
        saveAs(
                png ? "image/png" : "image/jpeg",
                "FlatScan_" + stamp() + (png ? ".png" : ".jpg"),
                png ? EXPORT_PNG : EXPORT_JPG);
    }

    private void startPdfExport() {
        pendingPdf = new ArrayList<>(store.list());
        saveAs("application/pdf", "FlatScan_" + stamp() + ".pdf", EXPORT_PDF);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == CAMERA) {
            String path = pendingCapture;
            pendingCapture = null;
            if (path == null) return;
            File f = new File(path);
            if (result == RESULT_OK && f.length() > 0) load(ImageDecoder.createSource(f), f);
            else {
                f.delete();
                if (result == RESULT_OK) message("Camera did not return a full-size image");
            }
            return;
        }
        if (result != RESULT_OK || data == null || data.getData() == null) {
            if (request == EXPORT_PDF) pendingPdf = null;
            if (request == EXPORT_JPG || request == EXPORT_PNG) pendingImage = null;
            return;
        }
        Uri uri = data.getData();
        if (request == IMPORT) {
            load(ImageDecoder.createSource(getContentResolver(), uri), null);
            return;
        }
        if (request == EXPORT_PDF) {
            List<String> ids = pendingPdf;
            pendingPdf = null;
            if (ids == null || ids.isEmpty()) {
                message("No pages selected");
                return;
            }
            work(
                    "Writing PDF…",
                    () -> {
                        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                            if (out == null) throw new IOException("Cannot open destination");
                            Exporter.pdf(store, ids, out);
                        }
                        return null;
                    },
                    r -> message("PDF saved"));
        } else if (request == EXPORT_JPG || request == EXPORT_PNG) {
            String id = pendingImage;
            pendingImage = null;
            if (id == null) return;
            work(
                    "Writing image…",
                    () -> {
                        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                            if (out == null) throw new IOException("Cannot open destination");
                            Exporter.image(store.file(id), out, request == EXPORT_PNG);
                        }
                        return null;
                    },
                    r -> message("Image saved"));
        }
    }

    @Override
    public void onBackPressed() {
        if (busy) return;
        if (screen == HOME) {
            super.onBackPressed();
            return;
        }
        if (screen == PAGE) {
            showHome();
            return;
        }
        if (screen == ADJUST) {
            backToCrop();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Discard this photo?")
                .setNegativeButton("Keep editing", null)
                .setPositiveButton("Discard", (d, w) -> showHome())
                .show();
    }
}
