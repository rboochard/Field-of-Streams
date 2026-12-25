package com.streamfinder.app;

import java.util.Set;

/**
 * Label for a title the user can watch now.
 * "Free" when any service offers it free, "On my services" when a subscription
 * offer is on a marked service. Rent, buy, and in-theater offers do not count.
 */
final class WatchNow {
    static final String FREE = "Free";
    static final String MINE = "On my services";

    private WatchNow() {}

    /** Returns "Free", "On my services", or "" when the title is not watchable now. */
    static String label(JustWatchClient.Title match, Set<String> mine) {
        if (match == null || match.offers == null || mine == null) {
            return "";
        }
        boolean onMine = false;
        for (JustWatchClient.Offer offer : match.offers) {
            if (offer == null || offer.isInTheaters() || offer.isPaid()) {
                continue;
            }
            if (offer.rank == JustWatchClient.CAT_FREE) {
                return FREE;
            }
            if (offer.rank == JustWatchClient.CAT_SUB
                    && mine.contains(ServiceCatalog.keyFor(offer.tech, offer.service))) {
                onMine = true;
            }
        }
        return onMine ? MINE : "";
    }
}
