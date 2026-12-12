package com.flatscan.mobile;

import android.content.Context;
import android.graphics.*;
import android.util.AtomicFile;

import org.json.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Local, persistent ordered working document. Images are losslessly stored as PNG. */
public final class PageStore {
    private final File dir;
    private final AtomicFile index;
    private final ArrayList<String> ids = new ArrayList<>();

    public PageStore(Context c) throws IOException {
        dir = new File(c.getFilesDir(), "pages");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create page folder");
        index = new AtomicFile(new File(dir, "index.json"));
        if (index.getBaseFile().exists()
                || new File(index.getBaseFile().getPath() + ".bak").exists()) {
            try {
                JSONArray a = new JSONArray(new String(index.readFully(), StandardCharsets.UTF_8));
                for (int i = 0; i < a.length(); i++) {
                    String id = a.getString(i);
                    if (id.matches("[a-f0-9-]{36}") && file(id).isFile()) ids.add(id);
                }
            } catch (JSONException e) {
                throw new IOException("Page index is unreadable", e);
            }
        }
    }

    public synchronized List<String> list() {
        return new ArrayList<>(ids);
    }

    public File file(String id) {
        return new File(dir, id + ".png");
    }

    private void persist() throws IOException {
        JSONArray a = new JSONArray();
        for (String id : ids) a.put(id);
        FileOutputStream out = null;
        try {
            out = index.startWrite();
            out.write(a.toString().getBytes(StandardCharsets.UTF_8));
            index.finishWrite(out);
        } catch (IOException e) {
            if (out != null) index.failWrite(out);
            throw e;
        }
    }

    public synchronized void add(Bitmap b) throws IOException {
        String id = UUID.randomUUID().toString();
        File f = file(id);
        try {
            try (FileOutputStream out = new FileOutputStream(f)) {
                if (!b.compress(Bitmap.CompressFormat.PNG, 100, out))
                    throw new IOException("Image encoding failed");
            }
            ids.add(id);
            try {
                persist();
            } catch (IOException e) {
                ids.remove(id);
                throw e;
            }
        } catch (IOException e) {
            f.delete();
            throw e;
        }
    }

    public synchronized void move(int from, int to) throws IOException {
        if (from < 0 || to < 0 || from >= ids.size() || to >= ids.size()) return;
        Collections.swap(ids, from, to);
        try {
            persist();
        } catch (IOException e) {
            Collections.swap(ids, from, to);
            throw e;
        }
    }

    public synchronized void remove(int i) throws IOException {
        String id = ids.remove(i);
        try {
            persist();
        } catch (IOException e) {
            ids.add(i, id);
            throw e;
        }
        file(id).delete();
    }

    public synchronized void clear() throws IOException {
        ArrayList<String> old = new ArrayList<>(ids);
        ids.clear();
        try {
            persist();
        } catch (IOException e) {
            ids.addAll(old);
            throw e;
        }
        for (String id : old) file(id).delete();
    }

    public Bitmap thumbnail(String id) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file(id).getPath(), o);
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / s > 320) s *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = s;
        return BitmapFactory.decodeFile(file(id).getPath(), o);
    }
}
