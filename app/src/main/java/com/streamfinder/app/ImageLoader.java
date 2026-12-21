package com.streamfinder.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Small async image loader with an in-memory cache. No extra libraries needed. */
public final class ImageLoader {
    private static final String TAG = "StreamFinder";
    private static final ImageLoader INSTANCE = new ImageLoader();

    private final LruCache<String, Bitmap> cache;
    private final ExecutorService pool;
    private final Handler mainHandler;

    private ImageLoader() {
        cache = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount();
            }
        };
        pool = Executors.newFixedThreadPool(4);
        mainHandler = new Handler(Looper.getMainLooper());
    }

    public static ImageLoader get() {
        return INSTANCE;
    }

    public void load(final String url, final ImageView target) {
        if (url == null || url.isEmpty()) {
            target.setTag(null);
            target.setImageDrawable(null);
            return;
        }

        target.setTag(url);
        Bitmap cached = cache.get(url);
        if (cached != null) {
            target.setImageBitmap(cached);
            return;
        }

        target.setImageDrawable(null);
        pool.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bitmap = null;
                try {
                    bitmap = download(url);
                } catch (Exception e) {
                    Log.w(TAG, "Image load failed: " + e.getMessage());
                }
                if (bitmap == null) {
                    return;
                }
                cache.put(url, bitmap);
                final Bitmap result = bitmap;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (url.equals(target.getTag())) {
                            target.setImageBitmap(result);
                        }
                    }
                });
            }
        });
    }

    private static Bitmap download(String url) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(9000);
            connection.setReadTimeout(14000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36");
            connection.setRequestProperty("Accept", "image/*,*/*;q=0.8");
            if (connection.getResponseCode() != 200) {
                return null;
            }
            try (InputStream input = connection.getInputStream()) {
                return BitmapFactory.decodeStream(input);
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
