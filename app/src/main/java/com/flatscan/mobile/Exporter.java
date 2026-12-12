package com.flatscan.mobile;

import android.graphics.*;

import java.io.*;
import java.util.*;

public final class Exporter {
    private Exporter() {}

    public static void image(File file, OutputStream out, boolean png) throws IOException {
        if (png) {
            try (InputStream in = new FileInputStream(file)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            return;
        }
        Bitmap b = BitmapFactory.decodeFile(file.getPath());
        if (b == null) throw new IOException("Missing page");
        try {
            if (!b.compress(Bitmap.CompressFormat.JPEG, 94, out))
                throw new IOException("Image export failed");
        } finally {
            b.recycle();
        }
    }

    public static void pdf(PageStore store, List<String> ids, OutputStream out) throws IOException {
        if (ids.isEmpty()) throw new IOException("No pages to export");
        RasterPdf pdf = new RasterPdf(out, ids.size());
        for (String id : ids) {
            Bitmap b = BitmapFactory.decodeFile(store.file(id).getPath());
            if (b == null) throw new IOException("Unreadable page");
            try {
                ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
                if (!b.compress(Bitmap.CompressFormat.JPEG, 94, jpeg))
                    throw new IOException("Page encoding failed");
                pdf.addJpeg(jpeg.toByteArray(), b.getWidth(), b.getHeight());
            } finally {
                b.recycle();
            }
        }
        pdf.finish();
    }
}
