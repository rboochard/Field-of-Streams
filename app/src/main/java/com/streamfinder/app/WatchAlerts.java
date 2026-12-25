package com.streamfinder.app;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Watch list alerts. The app checks the Watch list titles and tells the user
 * when a title is on one of the services they marked on the Services tab.
 * Checks run when the Watch list loads and on a 12-hour alarm. Alerts stay on
 * the phone. No account or server is used.
 */
final class WatchAlerts {
    static final String PREFS = "streamfinder";
    static final String PREF_ON = "watch_alerts_on";
    static final String PREF_SENT = "watch_alerts_sent";
    static final String PREF_COUNTRY = "watch_alerts_country";
    static final String PREF_LANGUAGE = "watch_alerts_language";
    static final String PREF_SERVICES = "my_services";
    static final String CHANNEL_ID = "watch_list_alerts";
    static final String ACTION_CHECK = "com.streamfinder.app.WATCH_ALERT_CHECK";
    static final String ACTION_OPEN_WATCH = "com.streamfinder.app.OPEN_WATCH_LIST";
    static final long INTERVAL_MS = 12L * 60 * 60 * 1000;
    static final int MAX_PER_CHECK = 5;
    /** A background check must finish inside the broadcast time limit. */
    static final long MAX_CHECK_MS = 25_000;
    private static final Object LOCK = new Object();

    private WatchAlerts() {}

    static boolean isOn(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PREF_ON, false);
    }

    /** Keys of the services the user marked on the Services tab. */
    static Set<String> myServices(SharedPreferences prefs) {
        Set<String> keys = new LinkedHashSet<>();
        String raw = prefs.getString(PREF_SERVICES, "");
        for (String part : raw.split(",")) {
            String key = part.trim();
            if (!key.isEmpty()) {
                keys.add(key);
            }
        }
        return keys;
    }

    /** Names of the marked services, for the alert card on the Watch list. */
    static String myServicesText(SharedPreferences prefs) {
        List<String> names = new ArrayList<>();
        for (String key : myServices(prefs)) {
            names.add(ServiceCatalog.nameForKey(key));
        }
        return join(names, ", ");
    }

    /** Turns alerts on or off. Turning on or off starts the alerts from a clean state. */
    static void setOn(Context context, boolean on, String country, String language) {
        Context app = appContext(context);
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!on) {
            clearPosted(app, prefs);
        }
        prefs.edit().putBoolean(PREF_ON, on).remove(PREF_SENT).apply();
        if (on) {
            setRegion(app, country, language);
            ensureScheduled(app);
        } else {
            cancelAlarm(app);
        }
    }

    /** Remembers the region for the background check. */
    static void setRegion(Context context, String country, String language) {
        SharedPreferences prefs = appContext(context).getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit()
                .putString(PREF_COUNTRY, country == null || country.isEmpty() ? "US" : country)
                .putString(PREF_LANGUAGE, language == null || language.isEmpty() ? "en" : language)
                .apply();
    }

    private static Context appContext(Context context) {
        if (context == null) {
            return null;
        }
        Context app = context.getApplicationContext();
        return app == null ? context : app;
    }

    // ---------------------------------------------------------------------
    // Matching offers with the user's services
    // ---------------------------------------------------------------------

    /** Offers on the marked services, best first, with one entry per service. */
    static List<JustWatchClient.Offer> offersOnServices(JustWatchClient.Title match, Set<String> mine) {
        List<JustWatchClient.Offer> found = new ArrayList<>();
        if (match == null || match.offers == null || mine == null || mine.isEmpty()) {
            return found;
        }
        List<JustWatchClient.Offer> sorted = new ArrayList<>(match.offers);
        Collections.sort(sorted, (a, b) -> Integer.compare(a.rank, b.rank));
        Set<String> seen = new HashSet<>();
        for (JustWatchClient.Offer offer : sorted) {
            if (offer == null || offer.isInTheaters() || offer.url.isEmpty()) {
                continue;
            }
            String key = ServiceCatalog.keyFor(offer.tech, offer.service);
            if (!mine.contains(key)) {
                continue;
            }
            // One entry per service, so basic and ad tiers do not both show.
            if (seen.add(key)) {
                found.add(offer);
            }
        }
        return found;
    }

    /** A stable text for the offers on the marked services, so a repeat check stays quiet. */
    static String signature(List<JustWatchClient.Offer> offers) {
        List<String> parts = new ArrayList<>();
        for (JustWatchClient.Offer offer : offers) {
            parts.add(ServiceCatalog.keyFor(offer.tech, offer.service) + "|" + offer.rank);
        }
        Collections.sort(parts);
        return join(parts, ",");
    }

    /** Service names for the alert text. Rent and buy offers say so. */
    static String servicesText(List<JustWatchClient.Offer> offers) {
        List<String> names = new ArrayList<>();
        for (JustWatchClient.Offer offer : offers) {
            String name = ServiceCatalog.shortName(offer.service);
            names.add(offer.isPaid() ? name + " (rent or buy)" : name);
        }
        return join(names, ", ");
    }

    /** Checks a title whose offers just loaded on the Watch list. */
    static void onMatch(Context context, SharedPreferences prefs, Favorites.Title fav,
                        JustWatchClient.Title match) {
        Context app = appContext(context);
        if (app == null || prefs == null || fav == null) {
            return;
        }
        if (!prefs.getBoolean(PREF_ON, false)) {
            return;
        }
        handleTitle(app, prefs, fav, match, myServices(prefs));
    }

    /**
     * Loads the offers for every Watch list title and posts an alert for each
     * new match on the marked services. Runs on a background thread.
     */
    static void checkNow(Context context) {
        Context app = appContext(context);
        if (app == null) {
            return;
        }
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(PREF_ON, false)) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        Set<String> mine = myServices(prefs);
        if (mine.isEmpty()) {
            return;
        }
        String country = prefs.getString(PREF_COUNTRY, "US");
        String language = prefs.getString(PREF_LANGUAGE, "en");
        List<Favorites.Title> titles = Favorites.loadWatchList(prefs);
        int posted = 0;
        long started = System.currentTimeMillis();
        for (Favorites.Title fav : titles) {
            if (posted >= MAX_PER_CHECK) {
                break;
            }
            // Stop starting new lookups near the limit. The rest wait for the next check.
            if (System.currentTimeMillis() - started > MAX_CHECK_MS) {
                break;
            }
            if (fav == null) {
                continue;
            }
            String query = WatchListPane.lookupQuery(fav);
            if (query.isEmpty()) {
                continue;
            }
            try {
                List<JustWatchClient.Title> results = JustWatchClient.search(
                        query, country, language, WatchListPane.lookupType(fav));
                JustWatchClient.Title match = WatchListPane.bestMatch(results, fav);
                if (match != null && handleTitle(app, prefs, fav, match, mine)) {
                    posted++;
                }
            } catch (Exception ignored) {
                // Try again on the next check.
            }
        }
    }

    /** Posts an alert when the title is on a marked service and this is new. Returns true if posted. */
    private static boolean handleTitle(Context app, SharedPreferences prefs, Favorites.Title fav,
                                       JustWatchClient.Title match, Set<String> mine) {
        String key = fav.key();
        List<JustWatchClient.Offer> offers = offersOnServices(match, mine);
        String sig = signature(offers);
        // Two checks can run at once (the list and the 12-hour alarm), so read and write under one lock.
        synchronized (LOCK) {
            JSONObject sent = loadSent(prefs);
            boolean changed = false;
            // Forget titles that left the Watch list, so a title added again can alert again.
            Set<String> onList = new HashSet<>();
            for (Favorites.Title saved : Favorites.loadWatchList(prefs)) {
                if (saved != null) {
                    onList.add(saved.key());
                }
            }
            for (String savedKey : keySet(sent)) {
                if (!onList.contains(savedKey)) {
                    sent.remove(savedKey);
                    changed = true;
                }
            }
            if (sig.isEmpty() || sig.equals(sent.optString(key, ""))) {
                if (sig.isEmpty() && sent.has(key)) {
                    sent.remove(key);
                    changed = true;
                }
                if (changed) {
                    prefs.edit().putString(PREF_SENT, sent.toString()).apply();
                }
                return false;
            }
            if (!postNotification(app, fav, offers)) {
                return false;
            }
            try {
                sent.put(key, sig);
            } catch (Exception ignored) {
                // The alert stays sent for this session.
            }
            prefs.edit().putString(PREF_SENT, sent.toString()).apply();
            return true;
        }
    }

    private static List<String> keySet(JSONObject object) {
        List<String> keys = new ArrayList<>();
        Iterator<String> iterator = object.keys();
        while (iterator.hasNext()) {
            keys.add(iterator.next());
        }
        return keys;
    }

    /** Removes the alerts that are still in the notification shade. */
    private static void clearPosted(Context app, SharedPreferences prefs) {
        NotificationManager manager;
        try {
            manager = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        } catch (Exception e) {
            return;
        }
        if (manager == null) {
            return;
        }
        for (String key : keySet(loadSent(prefs))) {
            try {
                manager.cancel(requestCode(key));
            } catch (Exception ignored) {
                // Nothing to remove.
            }
        }
    }

    private static JSONObject loadSent(SharedPreferences prefs) {
        String raw = prefs.getString(PREF_SENT, "");
        if (raw == null || raw.isEmpty()) {
            return new JSONObject();
        }
        try {
            return new JSONObject(raw);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    // ---------------------------------------------------------------------
    // Alarms
    // ---------------------------------------------------------------------

    private static int requestCode(String key) {
        return ("fos_watch_alert_" + key).hashCode();
    }

    private static Intent checkIntent(Context context) {
        Intent intent = new Intent(context, WatchAlertReceiver.class);
        intent.setAction(ACTION_CHECK);
        return intent;
    }

    private static PendingIntent alarmIntent(Context context) {
        return PendingIntent.getBroadcast(context, 0x5741, checkIntent(context),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static AlarmManager alarms(Context context) {
        try {
            return (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        } catch (Exception e) {
            return null;
        }
    }

    /** Sets the next check when alerts are on and no check is set. */
    static void ensureScheduled(Context context) {
        Context app = appContext(context);
        if (app == null) {
            return;
        }
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(PREF_ON, false)) {
            return;
        }
        AlarmManager manager = alarms(app);
        if (manager == null) {
            return;
        }
        try {
            PendingIntent existing = PendingIntent.getBroadcast(app, 0x5741, checkIntent(app),
                    PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
            if (existing != null) {
                return;
            }
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + INTERVAL_MS, alarmIntent(app));
        } catch (Exception ignored) {
            // The check runs again the next time the app opens.
        }
    }

    /** Sets the check 12 hours from now, after a check just ran. */
    static void scheduleNext(Context context) {
        Context app = appContext(context);
        if (app == null) {
            return;
        }
        SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(PREF_ON, false)) {
            return;
        }
        AlarmManager manager = alarms(app);
        if (manager == null) {
            return;
        }
        try {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + INTERVAL_MS, alarmIntent(app));
        } catch (Exception ignored) {
            // The next app start tries again.
        }
    }

    private static void cancelAlarm(Context context) {
        AlarmManager manager = alarms(context);
        if (manager == null) {
            return;
        }
        try {
            PendingIntent pending = alarmIntent(context);
            manager.cancel(pending);
            pending.cancel();
        } catch (Exception ignored) {
            // Nothing to cancel.
        }
    }

    // ---------------------------------------------------------------------
    // Notification
    // ---------------------------------------------------------------------

    private static boolean postNotification(Context app, Favorites.Title fav,
                                            List<JustWatchClient.Offer> offers) {
        if (offers == null || offers.isEmpty()) {
            return false;
        }
        NotificationManager manager;
        try {
            manager = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        } catch (Exception e) {
            return false;
        }
        if (manager == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 33
                && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    "Watch list alerts", NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("Alerts when a Watch list title is on your services");
            manager.createNotificationChannel(channel);
        }

        String name = fav.title == null || fav.title.isEmpty() ? "Watch list title" : fav.title;
        String services = servicesText(offers);
        String shortText = "On " + services;
        StringBuilder big = new StringBuilder();
        big.append(name);
        if (fav.year > 0) {
            big.append(" (").append(fav.year).append(")");
        }
        big.append(" is on ").append(services).append(". Tap to open your Watch list.");

        int code = requestCode(fav.key());
        Intent open = new Intent(app, MainActivity.class);
        open.setAction(ACTION_OPEN_WATCH);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(app, code, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = new Notification.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_favorite)
                .setColor(Ui.ACCENT)
                .setContentTitle(name)
                .setContentText(shortText)
                .setStyle(new Notification.BigTextStyle().bigText(big.toString()))
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_STATUS)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(content);

        // The action opens the first matching service app, or its website.
        final JustWatchClient.Offer first = offers.get(0);
        String serviceKey = ServiceCatalog.keyFor(first.tech, first.service);
        String pkg = "";
        String web = first.url == null ? "" : first.url;
        String serviceName = ServiceCatalog.shortName(first.service);
        for (ServiceCatalog.Service service : ServiceCatalog.SERVICES) {
            if (ServiceCatalog.keyFor(null, service.name).equals(serviceKey)) {
                pkg = service.pkg;
                web = service.webUrl;
                serviceName = service.name;
                break;
            }
        }
        PendingIntent action = null;
        String actionLabel = "";
        try {
            Intent launch = pkg.isEmpty() ? null
                    : app.getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                action = PendingIntent.getActivity(app, code + 1, launch,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                actionLabel = "Open " + serviceName;
            } else if (!web.isEmpty()) {
                Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(web));
                view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                action = PendingIntent.getActivity(app, code + 1, view,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                actionLabel = "Open " + serviceName;
            }
        } catch (Exception ignored) {
            action = null;
        }
        if (action != null) {
            builder.addAction(0, actionLabel, action);
        }

        try {
            manager.notify(code, builder.build());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String join(List<String> parts, String sep) {
        StringBuilder builder = new StringBuilder();
        for (String part : parts) {
            if (builder.length() > 0) {
                builder.append(sep);
            }
            builder.append(part);
        }
        return builder.toString();
    }
}
