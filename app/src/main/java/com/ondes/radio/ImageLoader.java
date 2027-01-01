package com.ondes.radio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Charge et met en cache les logos des radios. */
public class ImageLoader {
    private static final LruCache<String, Bitmap> mem = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
    };
    private static final ExecutorService pool = Executors.newFixedThreadPool(4);
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Set<String> failed = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static File dir;

    public static void load(Context ctx, String url, ImageView iv) {
        synchronized (ImageLoader.class) {
            if (dir == null) dir = new File(ctx.getApplicationContext().getCacheDir(), "logos");
        }
        if (url == null || url.isEmpty()) {
            iv.setTag(null);
            iv.setImageDrawable(null);
            iv.setVisibility(View.GONE);
            return;
        }
        iv.setTag(url);
        Bitmap b = mem.get(url);
        if (b != null) {
            iv.setImageBitmap(b);
            iv.setVisibility(View.VISIBLE);
            return;
        }
        Bitmap db = readDisk(url);
        if (db != null) {
            mem.put(url, db);
            iv.setImageBitmap(db);
            iv.setVisibility(View.VISIBLE);
            return;
        }
        iv.setImageDrawable(null);
        iv.setVisibility(View.GONE);
        if (failed.contains(url)) return;
        final String u = url;
        pool.execute(new Runnable() {
            @Override public void run() {
                final Bitmap nb = fetch(u);
                if (nb == null) {
                    failed.add(u);
                    return;
                }
                mem.put(u, nb);
                writeDisk(u, nb);
                main.post(new Runnable() {
                    @Override public void run() {
                        if (u.equals(iv.getTag())) {
                            iv.setImageBitmap(nb);
                            iv.setVisibility(View.VISIBLE);
                        }
                    }
                });
            }
        });
    }

    private static Bitmap fetch(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(8000);
            c.setRequestProperty("User-Agent", RadioApi.UA);
            c.setInstanceFollowRedirects(true);
            if (c.getResponseCode() / 100 != 2) return null;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 400 * 1024) break;
                bo.write(buf, 0, n);
            }
            in.close();
            byte[] data = bo.toByteArray();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int sample = 1;
            int max = Math.max(o.outWidth, o.outHeight);
            while (max / sample > 256) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o2);
        } catch (Throwable t) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String nameOf(String url) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(url.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) sb.append(String.format("%02x", d[i]));
            return sb + ".img";
        } catch (Exception e) {
            return Integer.toHexString(url.hashCode()) + ".img";
        }
    }

    private static Bitmap readDisk(String url) {
        try {
            File f = new File(dir, nameOf(url));
            if (!f.exists()) return null;
            Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath());
            if (b == null) f.delete();
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void writeDisk(String url, Bitmap b) {
        try {
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, nameOf(url));
            FileOutputStream fo = new FileOutputStream(f);
            b.compress(Bitmap.CompressFormat.PNG, 100, fo);
            fo.close();
        } catch (Throwable ignored) {
        }
    }
}
