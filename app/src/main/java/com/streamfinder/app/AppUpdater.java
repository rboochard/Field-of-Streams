package com.streamfinder.app;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * In-app updates from the public GitHub releases page
 * (https://github.com/rboochard/Field-of-Streams/releases). Reads the latest
 * release, compares its version with the version on the phone, and downloads
 * the release APK with Android's DownloadManager. The phone then shows its
 * own install screen. No account or server is used.
 */
final class AppUpdater {
    static final String REPO = "rboochard/Field-of-Streams";
    static final String LATEST_URL = "https://api.github.com/repos/" + REPO + "/releases/latest";
    static final String RELEASES_URL = "https://github.com/" + REPO + "/releases/latest";
    private static final String USER_AGENT = "FieldOfStreams (Android)";

    private static final String STATE_PREFS = "update_state";
    private static final String PREF_DOWNLOAD_ID = "download_id";
    private static final String PREF_DOWNLOAD_URL = "download_url";

    private static BroadcastReceiver pendingReceiver;
    private static Update pendingPermissionUpdate;
    private static volatile boolean appVisible = false;
    private static long lastHandledDownloadId = -1L;

    private AppUpdater() {}

    static final class Update {
        String tag = "";
        String version = "";
        String notes = "";
        String apkUrl = "";
        String apkName = "";
        String pageUrl = "";
        boolean newer;
        String currentVersion = "";
    }

    /** Version name of the app on the phone, for example "1.50.0". */
    static String currentVersion(Context context) {
        if (context == null) {
            return "";
        }
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return info.versionName == null ? "" : info.versionName.trim();
        } catch (Exception e) {
            return "";
        }
    }

    /** Reads the latest GitHub release. Runs on a background thread. */
    static Update checkForUpdate(Context context) throws IOException {
        String text = get(LATEST_URL);
        Update update = new Update();
        try {
            JSONObject root = new JSONObject(text);
            update.tag = root.optString("tag_name", "").trim();
            update.version = stripV(update.tag);
            if (update.version.isEmpty()) {
                update.version = stripV(root.optString("name", "").trim());
            }
            if (update.version.isEmpty()) {
                throw new IOException("The latest release has no version.");
            }
            update.pageUrl = root.optString("html_url", RELEASES_URL);
            if (update.pageUrl.isEmpty()) {
                update.pageUrl = "https://github.com/" + REPO + "/releases/tag/" + update.tag;
            }
            update.notes = cleanNotes(root.optString("body", ""));
            JSONArray assets = root.optJSONArray("assets");
            if (assets != null) {
                String wanted = "FieldOfStreams-" + update.version + ".apk";
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.optJSONObject(i);
                    if (asset == null) {
                        continue;
                    }
                    String name = asset.optString("name", "");
                    String url = asset.optString("browser_download_url", "");
                    if (name.isEmpty() || url.isEmpty()) {
                        continue;
                    }
                    if (name.equalsIgnoreCase(wanted)) {
                        update.apkName = name;
                        update.apkUrl = url;
                        break;
                    }
                    if (update.apkUrl.isEmpty() && name.toLowerCase(java.util.Locale.US).endsWith(".apk")) {
                        update.apkName = name;
                        update.apkUrl = url;
                    }
                }
            }
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("GitHub sent an unexpected response.", e);
        }
        update.currentVersion = currentVersion(context);
        if (update.currentVersion.isEmpty()) {
            update.currentVersion = "0";
        }
        update.newer = compareVersions(update.version, update.currentVersion) > 0;
        return update;
    }

    /**
     * True when version a is newer than version b. Only the numbers count, so
     * "1.50.0" is newer than "1.49.0".
     */
    static int compareVersions(String a, String b) {
        int[] left = parts(a);
        int[] right = parts(b);
        int count = Math.max(left.length, right.length);
        for (int i = 0; i < count; i++) {
            int x = i < left.length ? left[i] : 0;
            int y = i < right.length ? right[i] : 0;
            if (x != y) {
                return x < y ? -1 : 1;
            }
        }
        return 0;
    }

    private static int[] parts(String version) {
        String value = version == null ? "" : version.trim();
        if (value.startsWith("v") || value.startsWith("V")) {
            value = value.substring(1);
        }
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if ((c >= '0' && c <= '9') || c == '.') {
                digits.append(c);
            } else if (digits.length() > 0) {
                break;
            }
        }
        if (digits.length() == 0) {
            return new int[]{0};
        }
        String[] raw = digits.toString().split("\\.");
        int[] out = new int[raw.length];
        for (int i = 0; i < raw.length; i++) {
            try {
                out[i] = Integer.parseInt(raw[i]);
            } catch (NumberFormatException e) {
                out[i] = 0;
            }
        }
        return out;
    }

    private static String stripV(String value) {
        if (value == null) {
            return "";
        }
        String out = value.trim();
        if (out.startsWith("v") || out.startsWith("V")) {
            out = out.substring(1);
        }
        return out.trim();
    }

    private static String cleanNotes(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace("\r\n", "\n").replace("\r", "\n");
        text = text.replaceAll("(?m)^#{1,6}\\s*", "");
        text = text.replace("**", "").replace("`", "");
        text = text.replaceAll("\n{3,}", "\n\n");
        return text.trim();
    }

    private static String get(String urlText) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(urlText).openConnection();
            connection.setConnectTimeout(9000);
            connection.setReadTimeout(16000);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            connection.setRequestProperty("User-Agent", USER_AGENT);
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();
            String text = stream == null ? "" : readAll(stream);
            if (code < 200 || code >= 300) {
                throw new IOException("GitHub returned HTTP " + code + ".");
            }
            if (text.isEmpty()) {
                throw new IOException("GitHub returned an empty response.");
            }
            return text;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readAll(InputStream stream) throws IOException {
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            char[] buffer = new char[8192];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                builder.append(buffer, 0, count);
            }
        }
        return builder.toString();
    }

    /** Opens the GitHub release page in the browser. */
    static void openReleasePage(Context context, Update update) {
        if (context == null) {
            return;
        }
        String url = update == null || update.pageUrl == null || update.pageUrl.isEmpty()
                ? RELEASES_URL : update.pageUrl;
        openUrl(context, url);
    }

    private static void openUrl(Context context, String url) {
        try {
            Intent open = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(open);
        } catch (Exception e) {
            Toast.makeText(context, "Could not open the GitHub release page.", Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Call from the activity's onResume. Starts the download after the user
     * allows installs from Field of Streams, and opens the install screen when
     * a finished download is waiting (for example after the app was closed).
     */
    static void onResume(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        appVisible = true;
        Update pending;
        synchronized (AppUpdater.class) {
            pending = pendingPermissionUpdate;
            pendingPermissionUpdate = null;
        }
        if (pending != null) {
            boolean allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                    || activity.getPackageManager().canRequestPackageInstalls();
            if (allowed) {
                downloadAndInstall(activity, pending);
            }
        }
        checkFinishedDownload(activity);
    }

    /** Call from the activity's onPause. Background downloads wait for the next resume. */
    static void onPause() {
        appVisible = false;
    }

    /** Opens the install screen when a saved download finished while the app was away. */
    private static void checkFinishedDownload(Activity activity) {
        Context app = activity.getApplicationContext() == null
                ? activity : activity.getApplicationContext();
        try {
            SharedPreferences prefs = app.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE);
            long id = prefs.getLong(PREF_DOWNLOAD_ID, -1L);
            if (id <= 0) {
                return;
            }
            DownloadManager manager;
            try {
                manager = (DownloadManager) app.getSystemService(Context.DOWNLOAD_SERVICE);
            } catch (Exception e) {
                manager = null;
            }
            if (manager == null) {
                return;
            }
            int status = downloadStatus(manager, id);
            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                String url = prefs.getString(PREF_DOWNLOAD_URL, "");
                clearSavedDownload(prefs);
                if (claimDownload(id)) {
                    openInstaller(app, manager, id, url);
                }
            } else if (status == DownloadManager.STATUS_FAILED || status < 0) {
                clearSavedDownload(prefs);
                if (status == DownloadManager.STATUS_FAILED) {
                    Toast.makeText(app, "Update download failed. Check for updates to try again.",
                            Toast.LENGTH_LONG).show();
                }
            }
        } catch (Exception ignored) {
            // The next resume or download handles it.
        }
    }

    /**
     * Downloads the release APK from GitHub with Android's DownloadManager and
     * opens the phone's install screen when the download finishes. On Android 8
     * and newer, the user must first allow installs from Field of Streams. After
     * the user allows it, the download starts when the app resumes.
     */
    static void downloadAndInstall(final Activity activity, final Update update) {
        if (activity == null || update == null) {
            return;
        }
        final Context app = activity.getApplicationContext() == null
                ? activity : activity.getApplicationContext();
        if (update.apkUrl == null || update.apkUrl.isEmpty()) {
            openReleasePage(app, update);
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            synchronized (AppUpdater.class) {
                pendingPermissionUpdate = update;
            }
            Toast.makeText(activity,
                    "Allow installs from Field of Streams. The update starts when you return.",
                    Toast.LENGTH_LONG).show();
            try {
                Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName()));
                settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(settings);
            } catch (Exception e) {
                synchronized (AppUpdater.class) {
                    pendingPermissionUpdate = null;
                }
                openReleasePage(app, update);
            }
            return;
        }
        synchronized (AppUpdater.class) {
            pendingPermissionUpdate = null;
        }
        DownloadManager manager;
        try {
            manager = (DownloadManager) app.getSystemService(Context.DOWNLOAD_SERVICE);
        } catch (Exception e) {
            manager = null;
        }
        if (manager == null) {
            openReleasePage(app, update);
            return;
        }
        final SharedPreferences prefs = app.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE);
        final DownloadManager downloadManager = manager;
        long savedId = prefs.getLong(PREF_DOWNLOAD_ID, -1L);
        if (savedId > 0) {
            int status = downloadStatus(downloadManager, savedId);
            if (status == DownloadManager.STATUS_RUNNING
                    || status == DownloadManager.STATUS_PENDING
                    || status == DownloadManager.STATUS_PAUSED) {
                Toast.makeText(activity, "The update is already downloading\u2026",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                String url = prefs.getString(PREF_DOWNLOAD_URL, update.apkUrl);
                clearSavedDownload(prefs);
                if (claimDownload(savedId)) {
                    openInstaller(app, downloadManager, savedId, url);
                }
                return;
            }
            clearSavedDownload(prefs);
        }

        String fileName = update.apkName == null || update.apkName.isEmpty()
                ? "FieldOfStreams-" + update.version + ".apk" : update.apkName;
        try {
            File dir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir != null) {
                if (!dir.exists()) {
                    dir.mkdirs();
                }
                File old = new File(dir, fileName);
                if (old.exists()) {
                    old.delete();
                }
            }
        } catch (Exception ignored) {
            // DownloadManager handles the folder.
        }
        DownloadManager.Request request;
        try {
            request = new DownloadManager.Request(Uri.parse(update.apkUrl));
            request.setTitle("Field of Streams " + update.version);
            request.setDescription("Downloading the update from GitHub");
            request.setMimeType("application/vnd.android.package-archive");
            request.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setAllowedOverMetered(true);
            request.setAllowedOverRoaming(true);
            request.setDestinationInExternalFilesDir(app, Environment.DIRECTORY_DOWNLOADS, fileName);
        } catch (Exception e) {
            Toast.makeText(activity, "Could not start the update download. Opening the GitHub release page.",
                    Toast.LENGTH_LONG).show();
            openReleasePage(app, update);
            return;
        }

        final String fallbackUrl = update.apkUrl;
        final long[] downloadIdHolder = new long[]{-1L};
        final BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) {
                    return;
                }
                long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L);
                if (id <= 0 || id != downloadIdHolder[0]) {
                    return;
                }
                cleanupReceiver(app, this);
                completeDownload(app, downloadManager, id, fallbackUrl);
            }
        };
        synchronized (AppUpdater.class) {
            unregisterPendingReceiver(app);
            try {
                IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
                if (Build.VERSION.SDK_INT >= 33) {
                    app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
                } else {
                    app.registerReceiver(receiver, filter);
                }
                pendingReceiver = receiver;
            } catch (Exception e) {
                Toast.makeText(activity,
                        "Could not watch the update download. Opening the GitHub release page.",
                        Toast.LENGTH_LONG).show();
                openReleasePage(app, update);
                return;
            }
        }

        // Register the receiver before the download starts, so a fast download
        // cannot finish before the completion broadcast has a receiver.
        long downloadId;
        try {
            downloadId = downloadManager.enqueue(request);
        } catch (Exception e) {
            cleanupReceiver(app, receiver);
            Toast.makeText(activity, "Could not start the update download. Opening the GitHub release page.",
                    Toast.LENGTH_LONG).show();
            openReleasePage(app, update);
            return;
        }
        downloadIdHolder[0] = downloadId;
        prefs.edit().putLong(PREF_DOWNLOAD_ID, downloadId)
                .putString(PREF_DOWNLOAD_URL, fallbackUrl).apply();
        Toast.makeText(activity, "Downloading Field of Streams " + update.version + "\u2026",
                Toast.LENGTH_SHORT).show();
    }

    private static void completeDownload(Context app, DownloadManager manager, long id,
                                         String fallbackUrl) {
        try {
            SharedPreferences prefs = app.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE);
            int status = downloadStatus(manager, id);
            if (status != DownloadManager.STATUS_SUCCESSFUL) {
                if (prefs.getLong(PREF_DOWNLOAD_ID, -1L) == id) {
                    clearSavedDownload(prefs);
                }
                Toast.makeText(app, "Update download failed. Check for updates to try again.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            // In the background, Android can block a new screen from opening.
            // Keep the saved download so the app opens the install screen on resume.
            if (!appVisible) {
                return;
            }
            String url = prefs.getString(PREF_DOWNLOAD_URL, fallbackUrl);
            if (url == null || url.isEmpty()) {
                url = fallbackUrl == null ? "" : fallbackUrl;
            }
            if (prefs.getLong(PREF_DOWNLOAD_ID, -1L) == id) {
                clearSavedDownload(prefs);
            }
            if (claimDownload(id)) {
                openInstaller(app, manager, id, url);
            }
        } catch (Exception e) {
            Toast.makeText(app, "Update download failed. Check for updates to try again.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private static void clearSavedDownload(SharedPreferences prefs) {
        try {
            prefs.edit().remove(PREF_DOWNLOAD_ID).remove(PREF_DOWNLOAD_URL).apply();
        } catch (Exception ignored) {
            // Nothing saved.
        }
    }

    /** True the first time a finished download is handled, so the installer opens only once. */
    private static boolean claimDownload(long id) {
        synchronized (AppUpdater.class) {
            if (lastHandledDownloadId == id) {
                return false;
            }
            lastHandledDownloadId = id;
            return true;
        }
    }

    private static void unregisterPendingReceiver(Context app) {
        if (pendingReceiver != null) {
            try {
                app.unregisterReceiver(pendingReceiver);
            } catch (Exception ignored) {
                // The old receiver is already gone.
            }
            pendingReceiver = null;
        }
    }

    private static void cleanupReceiver(Context app, BroadcastReceiver receiver) {
        synchronized (AppUpdater.class) {
            if (pendingReceiver == receiver) {
                pendingReceiver = null;
            }
        }
        try {
            app.unregisterReceiver(receiver);
        } catch (Exception ignored) {
            // Already unregistered.
        }
    }

    private static void openInstaller(Context app, DownloadManager manager, long downloadId,
                                      String fallbackUrl) {
        Uri uri = manager.getUriForDownloadedFile(downloadId);
        if (uri == null) {
            openUrl(app, fallbackUrl);
            return;
        }
        try {
            Intent install = new Intent(Intent.ACTION_VIEW);
            install.setDataAndType(uri, "application/vnd.android.package-archive");
            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                install.setClipData(ClipData.newRawUri("Field of Streams update", uri));
            } catch (Exception ignored) {
                // The read grant on the data URI is enough on most phones.
            }
            app.startActivity(install);
        } catch (Exception e) {
            openUrl(app, fallbackUrl);
        }
    }

    /** Download status, or -1 when DownloadManager has no row for the ID. */
    private static int downloadStatus(DownloadManager manager, long downloadId) {
        Cursor cursor = null;
        try {
            cursor = manager.query(new DownloadManager.Query().setFilterById(downloadId));
            if (cursor == null || !cursor.moveToFirst()) {
                return -1;
            }
            int column = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
            return column < 0 ? -1 : cursor.getInt(column);
        } catch (Exception e) {
            return -1;
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception ignored) {
                    // Nothing to close.
                }
            }
        }
    }
}
