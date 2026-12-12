package com.flatscan.mobile;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Small streaming PDF 1.4 writer for opaque RGB JPEG scan pages. No full-document bitmap cache. */
public final class RasterPdf {
    private final OutputStream out;
    private final long[] offsets;
    private final int pages;
    private long position;
    private int written;
    private boolean finished;

    public RasterPdf(OutputStream out, int pages) throws IOException {
        if (pages < 1 || pages > 10000) throw new IllegalArgumentException("Invalid page count");
        this.out = out;
        this.pages = pages;
        offsets = new long[3 + 3 * pages];
        write("%PDF-1.4\n");
        bytes(new byte[] {'%', (byte) 0xe2, (byte) 0xe3, (byte) 0xcf, (byte) 0xd3, '\n'});
        obj(1);
        write("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        obj(2);
        write("<< /Type /Pages /Count " + pages + " /Kids [");
        for (int i = 0; i < pages; i++) write((3 + i * 3) + " 0 R ");
        write("] >>\nendobj\n");
    }

    public void addJpeg(byte[] jpeg, int width, int height) throws IOException {
        if (finished
                || written >= pages
                || width < 1
                || height < 1
                || jpeg.length < 4
                || (jpeg[0] & 255) != 255
                || (jpeg[1] & 255) != 216) throw new IllegalArgumentException("Invalid JPEG page");
        int p = 3 + written * 3, img = p + 1, content = p + 2;
        int pw = width > height ? 842 : 595, ph = width > height ? 595 : 842;
        double s = Math.min((pw - 24.0) / width, (ph - 24.0) / height),
                w = width * s,
                h = height * s;
        obj(p);
        write(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 "
                        + pw
                        + " "
                        + ph
                        + "] /Resources << /XObject << /Im0 "
                        + img
                        + " 0 R >> >> /Contents "
                        + content
                        + " 0 R >>\nendobj\n");
        obj(img);
        write(
                "<< /Type /XObject /Subtype /Image /Width "
                        + width
                        + " /Height "
                        + height
                        + " /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length "
                        + jpeg.length
                        + " >>\nstream\n");
        bytes(jpeg);
        write("\nendstream\nendobj\n");
        String ops =
                String.format(
                        Locale.US,
                        "q\n%.4f 0 0 %.4f %.4f %.4f cm\n/Im0 Do\nQ\n",
                        w,
                        h,
                        (pw - w) / 2,
                        (ph - h) / 2);
        obj(content);
        write("<< /Length " + ops.length() + " >>\nstream\n");
        write(ops);
        write("endstream\nendobj\n");
        written++;
    }

    public void finish() throws IOException {
        if (finished || written != pages)
            throw new IllegalStateException("PDF page count mismatch");
        long xref = position;
        write("xref\n0 " + offsets.length + "\n0000000000 65535 f \n");
        for (int i = 1; i < offsets.length; i++) {
            if (offsets[i] > 9999999999L)
                throw new IOException("PDF exceeds classic xref capacity");
            write(String.format(Locale.US, "%010d 00000 n \n", offsets[i]));
        }
        write(
                "trailer\n<< /Size "
                        + offsets.length
                        + " /Root 1 0 R >>\nstartxref\n"
                        + xref
                        + "\n%%EOF\n");
        out.flush();
        finished = true;
    }

    private void obj(int n) throws IOException {
        offsets[n] = position;
        write(n + " 0 obj\n");
    }

    private void write(String s) throws IOException {
        bytes(s.getBytes(StandardCharsets.US_ASCII));
    }

    private void bytes(byte[] b) throws IOException {
        out.write(b);
        position += b.length;
    }
}
