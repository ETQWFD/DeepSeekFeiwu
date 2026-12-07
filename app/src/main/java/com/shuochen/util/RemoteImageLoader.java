package com.shuochen.util;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** 小尺寸远程缩略图加载：导入的 DeepSeek 对话里图片通常是 https URL，不能让主线程卡住。 */
public final class RemoteImageLoader {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .build();
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value == null ? 0 : value.getByteCount();
        }
    };

    public interface Cb { void onBitmap(Bitmap b); }

    private RemoteImageLoader() {}

    public static Bitmap cached(String url) { return CACHE.get(url); }

    public static void load(String url, int maxEdge, Cb cb) {
        if (url == null || url.isEmpty()) return;
        Bitmap hit = CACHE.get(url);
        if (hit != null) { cb.onBitmap(hit); return; }
        POOL.execute(() -> {
            Bitmap out = null;
            try {
                Request req = new Request.Builder().url(url)
                        .header("User-Agent", "DeepSeekFeiwu-Android").get().build();
                try (Response resp = HTTP.newCall(req).execute()) {
                    if (resp.isSuccessful() && resp.body() != null) {
                        byte[] data;
                        try (InputStream in = resp.body().byteStream()) {
                            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                            byte[] buf = new byte[8192];
                            int n, total = 0;
                            while ((n = in.read(buf)) != -1) {
                                total += n;
                                if (total > 16 * 1024 * 1024) break;
                                bos.write(buf, 0, n);
                            }
                            data = bos.toByteArray();
                        }
                        BitmapFactory.Options b = new BitmapFactory.Options();
                        b.inJustDecodeBounds = true;
                        BitmapFactory.decodeByteArray(data, 0, data.length, b);
                        int sample = 1;
                        int m = Math.max(1, maxEdge);
                        while (b.outWidth / (sample * 2) >= m && b.outHeight / (sample * 2) >= m) sample *= 2;
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inSampleSize = sample;
                        out = BitmapFactory.decodeByteArray(data, 0, data.length, o);
                        if (out != null) CACHE.put(url, out);
                    }
                }
            } catch (Throwable ignored) { }
            final Bitmap f = out;
            MAIN.post(() -> cb.onBitmap(f));
        });
    }
}
