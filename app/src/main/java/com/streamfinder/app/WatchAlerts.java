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
 * when a title is on one of the services they marked on the Services tab, or
 * when a title becomes free on any service. Checks run when the Watch list
 * loads and on a 12-hour alarm. Alerts stay on the phone. No account or
 * server is used.
 */
final class WatchAlerts {
    static final String PREFS = "streamfinder";
    static final String PREF_ON = "watch_alerts_on";
    static final String PREF_SENT = "watch_alerts_sent";
    static final String PREF_COUNTRY = "watch_alerts_country";
    static final String PREF_LANGUAGE = "watch_alerts_language";
    static final String PREF_SERVICES = "my_services";
    static final String PREF_FREE = "watch_alerts_free";
    static final String PREF_PRICEDROP = "watch_alerts_pricedrop";
    static final String PREF_LAST_CHECKED = "watch_alerts_last_checked";
    static final String PREF_PRICES = "watch_alerts_prices";
    static final String PREF_PRICES_COUNTRY = "watch_alerts_prices_country";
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

    /** True when alerts also cover titles that become free on any service. On by default. */
    static boolean isFreeOn(Context context) {
        return freeOn(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE));
    }

    static boolean freeOn(SharedPreferences prefs) {
        return prefs == null || prefs.getBoolean(PREF_FREE, true);
    }

    /** Turns the alerts for free titles on or off. */
    static void setFree(Context context, boolean on) {
        Context app = appContext(context);
        if (app == null) {
            return;
        }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(PREF_FREE, on).apply();
    }

    /** True when alerts also cover rent and buy price drops. On by default. */
    static boolean isPriceDropOn(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(PREF_PRICEDROP, true);
    }

    static boolean priceDropsOn(SharedPreferences prefs) {
        return prefs == null || prefs.getBoolean(PREF_PRICEDROP, true);
    }

    /** Turns the alerts for rent and buy price drops on or off. */
    static void setPriceDrop(Context context, boolean on) {
        Context app = appContext(context);
        if (app == null) {
            return;
        }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(PREF_PRICEDROP, on).apply();
    }

    /** When the last Watch list check ran, in milliseconds. 0 when no check ran yet. */
    static long lastChecked(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(PREF_LAST_CHECKED, 0L);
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
        prefs.edit().putBoolean(PREF_ON, on)
                .remove(PREF_SENT).remove(PREF_PRICES).remove(PREF_PRICES_COUNTRY)
                .remove(PREF_LAST_CHECKED).apply();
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

    /**
     * Offers to tell the user about: on the marked services, and free offers on
     * any service when free title alerts are on. Best first, one entry per service.
     */
    static List<JustWatchClient.Offer> offersToAlert(JustWatchClient.Title match, Set<String> mine,
                                                     boolean includeFree) {
        List<JustWatchClient.Offer> found = new ArrayList<>();
        if (match == null || match.offers == null || match.offers.isEmpty()) {
            return found;
        }
        boolean hasMine = mine != null && !mine.isEmpty();
        if (!hasMine && !includeFree) {
            return found;
        }
        List<JustWatchClient.Offer> sorted = new ArrayList<>(match.offers);
        Collections.sort(sorted, (a, b) -> Integer.compare(a.rank, b.rank));
        Set<String> seen = new HashSet<>();
        for (JustWatchClient.Offer offer : sorted) {
            if (offer == null || offer.isInTheaters() || offer.url.isEmpty()) {
                continue;
            }
            boolean free = offer.rank == JustWatchClient.CAT_FREE;
            String key = ServiceCatalog.keyFor(offer.tech, offer.service);
            boolean onMine = hasMine && mine.contains(key);
            if (!onMine && !(includeFree && free)) {
                continue;
            }
            // One entry per service, so basic and ad tiers do not both show.
            if (seen.add(key)) {
                found.add(offer);
            }
        }
        return found;
    }

    /** One offer as a stable part for the alert record: service key and rank. */
    static String part(JustWatchClient.Offer offer) {
        return ServiceCatalog.keyFor(offer.tech, offer.service) + "|" + offer.rank;
    }

    /** True when there is at least one offer and all of them are free. */
    static boolean allFree(List<JustWatchClient.Offer> offers) {
        boolean any = false;
        for (JustWatchClient.Offer offer : offers) {
            if (offer == null) {
                continue;
            }
            any = true;
            if (offer.rank != JustWatchClient.CAT_FREE) {
                return false;
            }
        }
        return any;
    }

    /** Service names for the alert text. Free, and rent or buy offers say so. */
    static String servicesText(List<JustWatchClient.Offer> offers) {
        List<String> names = new ArrayList<>();
        boolean allFree = allFree(offers);
        for (JustWatchClient.Offer offer : offers) {
            String name = ServiceCatalog.shortName(offer.service);
            if (allFree) {
                names.add(name);
            } else if (offer.isPaid()) {
                names.add(name + " (rent or buy)");
            } else if (offer.rank == JustWatchClient.CAT_FREE) {
                boolean ads = offer.note != null && offer.note.contains("ads");
                names.add(name + (ads ? " (free with ads)" : " (free)"));
            } else {
                names.add(name);
            }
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
        prefs.edit().putLong(PREF_LAST_CHECKED, System.currentTimeMillis()).apply();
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
        if (mine.isEmpty() && !freeOn(prefs) && !priceDropsOn(prefs)) {
            return;
        }
        String country = prefs.getString(PREF_COUNTRY, "US");
        String language = prefs.getString(PREF_LANGUAGE, "en");
        List<Favorites.Title> titles = Favorites.loadWatchList(prefs);
        int posted = 0;
        boolean checkedAny = false;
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
                checkedAny = true;
                JustWatchClient.Title match = WatchListPane.bestMatch(results, fav);
                if (match != null && handleTitle(app, prefs, fav, match, mine)) {
                    posted++;
                }
            } catch (Exception ignored) {
                // Try again on the next check.
            }
        }
        if (checkedAny) {
            prefs.edit().putLong(PREF_LAST_CHECKED, System.currentTimeMillis()).apply();
        }
    }

    /**
     * Posts an alert for the offers that are new for this title: on a marked
     * service, free on any service, or with a rent or buy price that went down.
     * Returns true if posted.
     */
    private static boolean handleTitle(Context app, SharedPreferences prefs, Favorites.Title fav,
                                       JustWatchClient.Title match, Set<String> mine) {
        String key = fav.key();
        List<JustWatchClient.Offer> offers = offersToAlert(match, mine, freeOn(prefs));
        boolean priceAlerts = priceDropsOn(prefs);
        // Two checks can run at once (the list and the 12-hour alarm), so read and write under one lock.
        synchronized (LOCK) {
            JSONObject sent = loadJson(prefs, PREF_SENT);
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

            // Remember the last rent and buy price for each service and rank. The
            // first price seen is the starting point and does not alert. A lower
            // price at a later check alerts when price drop alerts are on.
            JSONObject prices = loadPrices(prefs);
            boolean pricesChanged = false;
            for (String savedKey : keySet(prices)) {
                if (!onList.contains(savedKey)) {
                    prices.remove(savedKey);
                    pricesChanged = true;
                }
            }
            JSONObject oldPrices = prices.optJSONObject(key);
            if (oldPrices == null) {
                oldPrices = new JSONObject();
            }
            JSONObject newPrices = new JSONObject();
            List<PriceDrop> drops = new ArrayList<>();
            for (JustWatchClient.Offer offer : paidOffers(match)) {
                double nowPrice = JustWatchClient.parsePrice(offer.price);
                if (nowPrice < 0) {
                    continue;
                }
                String pricePart = part(offer);
                String was = oldPrices.optString(pricePart, "");
                double wasPrice = JustWatchClient.parsePrice(was);
                if (priceAlerts && wasPrice >= 0 && nowPrice < wasPrice - 0.001) {
                    drops.add(new PriceDrop(offer, was));
                }
                try {
                    newPrices.put(pricePart, offer.price);
                } catch (Exception ignored) {
                    // Skip a price that cannot be saved.
                }
            }
            if (newPrices.length() == 0) {
                if (prices.has(key)) {
                    prices.remove(key);
                    pricesChanged = true;
                }
            } else if (!newPrices.toString().equals(oldPrices.toString())) {
                try {
                    prices.put(key, newPrices);
                    pricesChanged = true;
                } catch (Exception ignored) {
                    // Keep the old prices.
                }
            }
            if (pricesChanged) {
                savePrices(prefs, prices);
            }

            // A title with no offers to tell about now can alert again when an offer comes back.
            if (offers.isEmpty() && sent.has(key)) {
                sent.remove(key);
                changed = true;
            }
            // Keep every offer already told about, so a new service alerts once
            // and a change of services or settings does not repeat an old alert.
            Set<String> told = new HashSet<>();
            String stored = sent.optString(key, "");
            for (String oldPart : stored.split(",")) {
                if (!oldPart.isEmpty()) {
                    told.add(oldPart);
                }
            }
            List<JustWatchClient.Offer> fresh = new ArrayList<>();
            List<String> freshParts = new ArrayList<>();
            for (JustWatchClient.Offer offer : offers) {
                String p = part(offer);
                if (!told.contains(p)) {
                    fresh.add(offer);
                    freshParts.add(p);
                }
            }
            if (fresh.isEmpty() && drops.isEmpty()) {
                if (changed) {
                    prefs.edit().putString(PREF_SENT, sent.toString()).apply();
                }
                return false;
            }
            if (!postNotification(app, fav, fresh, drops)) {
                if (changed) {
                    prefs.edit().putString(PREF_SENT, sent.toString()).apply();
                }
                return false;
            }
            List<String> allParts = new ArrayList<>(told);
            allParts.addAll(freshParts);
            Collections.sort(allParts);
            try {
                sent.put(key, join(allParts, ","));
            } catch (Exception ignored) {
                // The alert stays sent for this session.
            }
            prefs.edit().putString(PREF_SENT, sent.toString()).apply();
            return true;
        }
    }

    /** Rent and buy offers with a price, from any service. */
    private static List<JustWatchClient.Offer> paidOffers(JustWatchClient.Title match) {
        List<JustWatchClient.Offer> found = new ArrayList<>();
        if (match == null || match.offers == null || match.offers.isEmpty()) {
            return found;
        }
        List<JustWatchClient.Offer> sorted = new ArrayList<>(match.offers);
        Collections.sort(sorted, (a, b) -> Integer.compare(a.rank, b.rank));
        for (JustWatchClient.Offer offer : sorted) {
            if (offer != null && offer.isPaid() && offer.price != null && !offer.price.isEmpty()) {
                found.add(offer);
            }
        }
        return found;
    }

    /** A rent or buy offer whose price is lower than at the last check. */
    private static final class PriceDrop {
        final JustWatchClient.Offer offer;
        final String oldPrice;

        PriceDrop(JustWatchClient.Offer offer, String oldPrice) {
            this.offer = offer;
            this.oldPrice = oldPrice;
        }
    }

    private static String titleLabel(Favorites.Title fav) {
        String name = fav.title == null || fav.title.isEmpty() ? "Watch list title" : fav.title;
        if (fav.year > 0) {
            name += " (" + fav.year + ")";
        }
        return name;
    }

    private static String dealName(JustWatchClient.Offer offer) {
        return offer.rank == JustWatchClient.CAT_RENT ? "rent" : "buy";
    }

    /** One price drop as a sentence, for example "Dune (2021): rent on Apple TV is now $2.99 (was $5.99)." */
    private static String dropLine(Favorites.Title fav, PriceDrop drop) {
        return titleLabel(fav) + ": " + dealName(drop.offer) + " on "
                + ServiceCatalog.shortName(drop.offer.service) + " is now "
                + drop.offer.price + " (was " + drop.oldPrice + ").";
    }

    /** Short notification text for price drops. */
    private static String dropShortText(List<PriceDrop> drops) {
        if (drops.size() == 1) {
            PriceDrop drop = drops.get(0);
            String deal = dealName(drop.offer);
            return Character.toUpperCase(deal.charAt(0)) + deal.substring(1)
                    + " now " + drop.offer.price + " on "
                    + ServiceCatalog.shortName(drop.offer.service);
        }
        return "Price drops on " + drops.size() + " services";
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
        for (String key : keySet(loadJson(prefs, PREF_SENT))) {
            try {
                manager.cancel(requestCode(key));
            } catch (Exception ignored) {
                // Nothing to remove.
            }
        }
    }

    private static JSONObject loadJson(SharedPreferences prefs, String prefKey) {
        String raw = prefs.getString(prefKey, "");
        if (raw == null || raw.isEmpty()) {
            return new JSONObject();
        }
        try {
            return new JSONObject(raw);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** Saved rent and buy prices. A region change starts them again, because the currency changes. */
    private static JSONObject loadPrices(SharedPreferences prefs) {
        String country = prefs.getString(PREF_COUNTRY, "US");
        if (!country.equals(prefs.getString(PREF_PRICES_COUNTRY, ""))) {
            return new JSONObject();
        }
        return loadJson(prefs, PREF_PRICES);
    }

    private static void savePrices(SharedPreferences prefs, JSONObject prices) {
        prefs.edit().putString(PREF_PRICES, prices.toString())
                .putString(PREF_PRICES_COUNTRY, prefs.getString(PREF_COUNTRY, "US")).apply();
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
                                            List<JustWatchClient.Offer> offers,
                                            List<PriceDrop> drops) {
        boolean hasFresh = offers != null && !offers.isEmpty();
        boolean hasDrops = drops != null && !drops.isEmpty();
        if (!hasFresh && !hasDrops) {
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
            channel.setDescription("Alerts when a Watch list title is on your services, becomes free, or a rent or buy price drops");
            manager.createNotificationChannel(channel);
        }

        String name = fav.title == null || fav.title.isEmpty() ? "Watch list title" : fav.title;
        String services = hasFresh ? servicesText(offers) : "";
        boolean freeOnly = hasFresh && allFree(offers);
        String shortText;
        StringBuilder big = new StringBuilder();
        if (hasDrops) {
            shortText = dropShortText(drops);
            for (PriceDrop drop : drops) {
                if (big.length() > 0) {
                    big.append('\n');
                }
                big.append(dropLine(fav, drop));
            }
            if (hasFresh) {
                big.append('\n').append(titleLabel(fav));
                big.append(freeOnly ? " is free on " : " is on ").append(services).append('.');
            }
        } else {
            shortText = (freeOnly ? "Free on " : "On ") + services;
            big.append(titleLabel(fav));
            big.append(freeOnly ? " is free on " : " is on ").append(services).append('.');
        }
        big.append(" Tap to open your Watch list.");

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
        final JustWatchClient.Offer first = hasDrops ? drops.get(0).offer : offers.get(0);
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
