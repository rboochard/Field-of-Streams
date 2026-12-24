package com.streamfinder.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Small async image loader with an in-memory cache and an on-disk cache.
 * The disk cache keeps posters for offline Plex browsing.
 */
public final class ImageLoader {
    private static final String TAG = "FieldOfStreams";
    private static final int MAX_DISK_FILES = 400;
    private static final ImageLoader INSTANCE = new ImageLoader();

    private final LruCache<String, Bitmap> cache;
    private final ExecutorService pool;
    private final Handler mainHandler;
    private File diskDir;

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

    /** Sets the folder for saved images. Call once from the main screen. */
    public void init(Context context) {
        if (diskDir != null || context == null) {
            return;
        }
        File dir = new File(context.getCacheDir(), "images");
        if (!dir.exists() && !dir.mkdirs()) {
            return;
        }
        diskDir = dir;
        trimDisk(dir);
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
                    bitmap = readDisk(key);
                    if (bitmap == null) {
                        bitmap = download(url, token);
                        if (bitmap != null) {
                            writeDisk(key, bitmap);
                        }
                    }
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

    private File diskFile(String key) {
        if (diskDir == null) {
            return null;
        }
        String name = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
        return new File(diskDir, name);
    }

    private Bitmap readDisk(String key) {
        File file = diskFile(key);
        if (file == null || !file.exists()) {
            return null;
        }
        try {
            Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
            if (bitmap != null) {
                file.setLastModified(System.currentTimeMillis());
            }
            return bitmap;
        } catch (Exception e) {
            return null;
        }
    }

    private void writeDisk(String key, Bitmap bitmap) {
        File file = diskFile(key);
        if (file == null) {
            return;
        }
        File temp = new File(diskDir, file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)) {
                temp.delete();
                return;
            }
        } catch (Exception e) {
            temp.delete();
            return;
        }
        if (!temp.renameTo(file)) {
            file.delete();
            if (!temp.renameTo(file)) {
                temp.delete();
            }
        }
    }

    private static void trimDisk(File dir) {
        File[] files = dir.listFiles();
        if (files == null || files.length <= MAX_DISK_FILES) {
            return;
        }
        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(a.lastModified(), b.lastModified());
            }
        });
        for (int i = 0; i < files.length - MAX_DISK_FILES; i++) {
            files[i].delete();
        }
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
