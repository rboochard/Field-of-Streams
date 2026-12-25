package com.streamfinder.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;

/**
 * Opens a streaming title inside the service app when that app is on the phone.
 * The JustWatch offer link goes to the app first, so the title page opens in the
 * app. When the app does not take the link, the app's own start screen opens.
 */
final class ServiceApps {
    private ServiceApps() {}

    /**
     * The app package for an offer when that app is installed on this phone.
     * Returns empty for theater offers, unknown services, and apps not installed.
     */
    static String installedPackage(Context context, JustWatchClient.Offer offer) {
        if (context == null || offer == null || offer.isInTheaters()) {
            return "";
        }
        String pkg = ServiceCatalog.packageFor(offer.tech, offer.service);
        if (pkg == null || pkg.isEmpty()) {
            return "";
        }
        try {
            PackageManager manager = context.getPackageManager();
            if (manager != null && manager.getLaunchIntentForPackage(pkg) != null) {
                return pkg;
            }
        } catch (Exception ignored) {
            // Treat the app as not installed.
        }
        return "";
    }

    /** True when the offer has a service app on this phone that can open it. */
    static boolean canOpenInApp(Context context, JustWatchClient.Offer offer) {
        return offer != null && !offer.url.isEmpty()
                && !installedPackage(context, offer).isEmpty();
    }

    /**
     * Opens the offer in the service app. First the offer link is sent to the
     * app, so the title opens inside the app. When the app cannot take the link,
     * the app starts on its own screen. Returns false when the app is not installed.
     */
    static boolean openInApp(Context context, JustWatchClient.Offer offer) {
        String pkg = installedPackage(context, offer);
        if (pkg.isEmpty()) {
            return false;
        }
        // 1. The title link, sent to this app only.
        if (!offer.url.isEmpty()) {
            try {
                Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(offer.url));
                view.setPackage(pkg);
                view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(view);
                return true;
            } catch (Exception ignored) {
                // The app does not take this link. Try its start screen.
            }
        }
        // 2. The app's own start screen.
        try {
            Intent launch = context.getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(launch);
                return true;
            }
        } catch (Exception ignored) {
            // Fall back to the web link.
        }
        return false;
    }
}
