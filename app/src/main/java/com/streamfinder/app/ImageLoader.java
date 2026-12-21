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
    private static final String TAG = "FieldOfStreams";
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
        load(url, null, target);
    }

    /**
     * Loads an image. When token is set, it is sent as X-Plex-Token in a header
     * so the token never appears in a URL or in cache keys on disk.
     */
    public void load(final String url, final String token, final ImageView target) {
        if (url == null || url.isEmpty()) {
            target.setTag(null);
            target.setImageDrawable(null);
            return;
        }

        final String key = (token == null || token.isEmpty())
                ? url
                : url + "#" + Integer.toHexString(token.hashCode());
        target.setTag(key);
        Bitmap cached = cache.get(key);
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
                    bitmap = download(url, token);
                } catch (Exception e) {
                    Log.w(TAG, "Image load failed: " + e.getMessage());
                }
                if (bitmap == null) {
                    return;
                }
                cache.put(key, bitmap);
                final Bitmap result = bitmap;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (key.equals(target.getTag())) {
                            target.setImageBitmap(result);
                        }
                    }
                });
            }
        });
    }

    private static Bitmap download(String url, String token) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(9000);
            connection.setReadTimeout(14000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36");
            connection.setRequestProperty("Accept", "image/*,*/*;q=0.8");
            if (token != null && !token.isEmpty()) {
                connection.setRequestProperty("X-Plex-Token", token);
            }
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
