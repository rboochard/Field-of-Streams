package com.streamfinder.app;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Links to the official streaming apps and websites. No credentials are handled here. */
public final class ServiceCatalog {
    private ServiceCatalog() {}

    public static final class Service {
        public final String name;
        public final String tagline;
        public final String pkg;
        public final String webUrl;
        public final String playUrl;
        public final int color;
        public final String monogram;
        public final int monogramColor;

        Service(String name, String tagline, String pkg, String webUrl, int color, String monogram, int monogramColor) {
            this.name = name;
            this.tagline = tagline;
            this.pkg = pkg;
            this.webUrl = webUrl;
            this.playUrl = "https://play.google.com/store/apps/details?id=" + pkg;
            this.color = color;
            this.monogram = monogram;
            this.monogramColor = monogramColor;
        }
    }

    public static final List<Service> SERVICES = Collections.unmodifiableList(new ArrayList<>(Arrays.asList(
            new Service("Netflix", "Series, films, and originals",
                    "com.netflix.mediaclient", "https://www.netflix.com", 0xFFE50914, "N", 0xFFFFFFFF),
            new Service("Disney+", "Disney, Pixar, Marvel, and Star Wars",
                    "com.disney.disneyplus", "https://www.disneyplus.com", 0xFF1B3B8B, "D+", 0xFFFFFFFF),
            new Service("ESPN", "Live sports and ESPN+",
                    "com.espn.score_center", "https://www.espn.com", 0xFFD71920, "ES", 0xFFFFFFFF),
            new Service("Peacock", "Live TV, films, and originals",
                    "com.peacocktv.peacockandroid", "https://www.peacocktv.com", 0xFF6C4CF1, "P", 0xFFFFFFFF),
            new Service("Apple TV", "Apple TV+ and the Apple TV Store",
                    "com.apple.atve.androidtv.appletv", "https://tv.apple.com", 0xFF3A3A3C, "tv", 0xFFFFFFFF),
            new Service("Hulu", "Series, films, and live TV",
                    "com.hulu.plus", "https://www.hulu.com", 0xFF1CE783, "H", 0xFF06140D),
            new Service("HBO Max", "HBO, Warner Bros., DC, and more",
                    "com.wbd.stream", "https://www.hbomax.com", 0xFF6B2BE0, "HB", 0xFFFFFFFF),
            new Service("Prime Video", "Films, series, and channels",
                    "com.amazon.avod.thirdpartyclient", "https://www.primevideo.com", 0xFF00A8E1, "PV", 0xFF04121A),
            new Service("Paramount+", "Paramount films, series, and live TV",
                    "com.cbs.app", "https://www.paramountplus.com", 0xFF0064FF, "P+", 0xFFFFFFFF),
            new Service("Plex", "Free films, shows, and your own media",
                    "com.plexapp.android", "https://app.plex.tv", 0xFFE5A00D, "P", 0xFF1B1402),
            new Service("FOX One", "Fox news, sports, and entertainment",
                    "com.fox.foxone", "https://www.fox.com/foxone/", 0xFF16233F, "FOX", 0xFFFFFFFF),
            new Service("TNT", "Live sports and TNT series",
                    "com.turner.tnt.android.networkapp", "https://www.tntdrama.com", 0xFFE11B22, "TNT", 0xFFFFFFFF),
            new Service("YouTube", "Free videos and films",
                    "com.google.android.youtube", "https://www.youtube.com", 0xFFFF0000, "YT", 0xFFFFFFFF),
            new Service("YouTube TV", "Live TV and cloud DVR",
                    "com.google.android.youtube.tvunplugged", "https://tv.youtube.com", 0xFFFF0000, "YTV", 0xFFFFFFFF),
            new Service("Tubi", "Free films and TV with ads",
                    "com.tubitv", "https://tubitv.com", 0xFFFA382F, "T", 0xFFFFFFFF),
            new Service("Pluto TV", "Free live TV and on-demand",
                    "tv.pluto.android", "https://pluto.tv", 0xFFFFEA00, "PL", 0xFF1A1600),
            new Service("Crunchyroll", "Anime series and films",
                    "com.crunchyroll.crunchyroid", "https://www.crunchyroll.com", 0xFFF47521, "CR", 0xFF1A0D03),
            new Service("Fubo", "Live sports and TV",
                    "com.fubo.firetv.screen", "https://www.fubo.tv", 0xFF00A65A, "F", 0xFFFFFFFF),
            new Service("Starz", "Starz originals and films",
                    "com.bydeluxe.d3.android.program.starz", "https://www.starz.com", 0xFF171717, "S", 0xFFE1B85A),
            new Service("Fandango at Home", "Rent or buy films and shows",
                    "air.com.vudu.air.DownloaderTablet", "https://athome.fandango.com", 0xFFFF6A00, "FH", 0xFF1B0C02),
            new Service("Discovery+", "Reality, documentaries, and more",
                    "com.discovery.dplay", "https://www.discoveryplus.com", 0xFF0073FF, "D+", 0xFFFFFFFF),
            new Service("beIN Sports", "Live soccer from many leagues",
                    "com.beinsports.andcontent", "https://www.beinsports.com", 0xFF4B1E78, "bI", 0xFFFFFFFF),
            new Service("Sky Sports", "Live soccer and sport in the UK and Ireland",
                    "com.bskyb.sportnews", "https://www.skysports.com", 0xFF0072C9, "Sky", 0xFFFFFFFF)
    )));

    private static final int[] FALLBACK_COLORS = {
            0xFF2D4A63, 0xFF5A3A6B, 0xFF2F5D50, 0xFF6B3F2A, 0xFF3A4E7A, 0xFF5B4B2A
    };

    /** The service name without a channel add-on suffix, in lower case. Used to merge duplicates. */
    public static String brandFor(String name) {
        String lower = name == null ? "" : name.trim().toLowerCase(Locale.US);
        String[] suffixes = {" amazon channel", " apple tv channel", " roku premium channel"};
        for (String suffix : suffixes) {
            if (lower.endsWith(suffix)) {
                return lower.substring(0, lower.length() - suffix.length()).trim();
            }
        }
        return lower;
    }

    /** A shorter service name for lists and tags. Channel add-ons say where they live. */
    public static String shortName(String name) {
        String text = name == null ? "" : name.trim();
        String lower = text.toLowerCase(Locale.US);
        String base = text;
        String note = "";
        if (lower.endsWith(" amazon channel")) {
            base = text.substring(0, text.length() - " amazon channel".length());
            note = " (Amazon)";
        } else if (lower.endsWith(" apple tv channel")) {
            base = text.substring(0, text.length() - " apple tv channel".length());
            note = " (Apple TV)";
        }
        base = friendlyName(base);
        return note.isEmpty() ? base : base + note;
    }

    /** The service name alone, for short tags. */
    public static String tagName(String name) {
        return friendlyName(shortName(name).replaceAll(" \\((Amazon|Apple TV)\\)$", ""));
    }

    private static String friendlyName(String name) {
        String text = name == null ? "" : name.trim();
        if (text.equalsIgnoreCase("Paramount Plus")) {
            return "Paramount+";
        }
        if (text.equalsIgnoreCase("Apple TV Plus") || text.equalsIgnoreCase("Apple TV+")) {
            return "Apple TV+";
        }
        if (text.equalsIgnoreCase("Amazon Prime Video")) {
            return "Prime Video";
        }
        return text;
    }

    /** A short, stable key for a service, used to remember the user's services. */
    public static String keyFor(String tech, String name) {
        String key = ((tech == null ? "" : tech) + " " + (name == null ? "" : name)).toLowerCase(Locale.US);
        if (key.contains("netflix")) return "netflix";
        if (key.contains("disney")) return "disney";
        if (key.contains("espn")) return "espn";
        if (key.contains("peacock")) return "peacock";
        if (key.contains("hulu")) return "hulu";
        if (key.contains("apple") || key.contains("itunes")) return "apple";
        if (key.contains("hbo") || key.contains("max")) return "hbo";
        if (key.contains("amazon") || key.contains("prime")) return "prime";
        if (key.contains("paramount") || key.contains("cbs")) return "paramount";
        if (key.contains("plex")) return "plex";
        if (key.contains("fox")) return "fox";
        if (key.contains("tnt") || key.contains("turner")) return "tnt";
        if (key.contains("youtube tv")) return "youtube_tv";
        if (key.contains("youtube")) return "youtube";
        if (key.contains("tubi")) return "tubi";
        if (key.contains("pluto")) return "pluto";
        if (key.contains("crunchy")) return "crunchyroll";
        if (key.contains("fubo")) return "fubo";
        if (key.contains("starz")) return "starz";
        if (key.contains("vudu") || key.contains("fandango")) return "fandango";
        if (key.contains("discovery")) return "discovery";
        return (name == null ? "" : name).trim().toLowerCase(Locale.US);
    }

    /** Movie theater chains and ticket sites that JustWatch lists, in display order. */
    public static final String[] THEATERS = {
            "AMC Theatres", "Regal Cinemas", "Cinemark", "B&B Theatres", "Harkins Theatres",
            "Marcus Theatres", "Cin\u00e9polis Cinemas", "Fandango", "Atom Tickets", "Big Rapids Theater"
    };

    /** Showtimes page for a local theater, or empty for chains that JustWatch links directly. */
    public static String theaterUrl(String name) {
        if (name != null && name.trim().equalsIgnoreCase("Big Rapids Theater")) {
            return "https://bigrapidsmovies.com/movies/";
        }
        return "";
    }

    /** A stable key for a movie theater chain or ticket site. */
    public static String theaterKey(String tech, String name) {
        String key = ((tech == null ? "" : tech) + " " + (name == null ? "" : name))
                .toLowerCase(Locale.US).replace('_', ' ');
        if (key.contains("amc")) return "amc";
        if (key.contains("regal")) return "regal";
        if (key.contains("cinemark")) return "cinemark";
        if (key.contains("b&b") || key.contains("bb theatres") || key.contains("bbtheatres")) return "bb";
        if (key.contains("harkins")) return "harkins";
        if (key.contains("marcus")) return "marcus";
        if (key.contains("cinepolis") || key.contains("cin\u00e9polis")) return "cinepolis";
        if (key.contains("fandango")) return "fandango";
        if (key.contains("atom")) return "atom";
        return (name == null ? "" : name).trim().toLowerCase(Locale.US);
    }

    /** The display name for a service key. */
    public static String nameForKey(String key) {
        if (key == null || key.isEmpty()) {
            return "";
        }
        for (Service service : SERVICES) {
            if (keyFor(null, service.name).equals(key)) {
                return service.name;
            }
        }
        return key;
    }

    /** The Android app package for a service, or empty when the service has no app in the list. */
    public static String packageFor(String tech, String name) {
        String key = keyFor(tech, name);
        if (key.isEmpty()) {
            return "";
        }
        for (Service service : SERVICES) {
            if (keyFor(null, service.name).equals(key)) {
                return service.pkg;
            }
        }
        return "";
    }

    /** Color for a provider returned by JustWatch, matched by its name or technical id. */
    public static int colorFor(String tech, String name) {
        String key = ((tech == null ? "" : tech) + " " + (name == null ? "" : name)).toLowerCase(Locale.US);
        if (key.contains("netflix")) return 0xFFE50914;
        if (key.contains("disney")) return 0xFF1B3B8B;
        if (key.contains("espn")) return 0xFFD71920;
        if (key.contains("peacock")) return 0xFF6C4CF1;
        if (key.contains("hulu")) return 0xFF1CE783;
        if (key.contains("apple") || key.contains("itunes")) return 0xFF3A3A3C;
        if (key.contains("hbo") || key.contains("max")) return 0xFF6B2BE0;
        if (key.contains("amazon") || key.contains("prime")) return 0xFF00A8E1;
        if (key.contains("paramount") || key.contains("cbs")) return 0xFF0064FF;
        if (key.contains("plex")) return 0xFFE5A00D;
        if (key.contains("fox")) return 0xFF16233F;
        if (key.contains("tnt") || key.contains("turner")) return 0xFFE11B22;
        if (key.contains("youtube")) return 0xFFFF0000;
        if (key.contains("tubi")) return 0xFFFA382F;
        if (key.contains("pluto")) return 0xFFFFEA00;
        if (key.contains("crunchy")) return 0xFFF47521;
        if (key.contains("fubo")) return 0xFF00A65A;
        if (key.contains("starz")) return 0xFF171717;
        if (key.contains("vudu") || key.contains("fandango")) return 0xFFFF6A00;
        if (key.contains("discovery")) return 0xFF0073FF;
        if (key.contains("spectrum")) return 0xFF0B5FFF;
        if (key.contains("sling")) return 0xFFFF6F00;
        if (key.contains("criterion")) return 0xFF1A1A1A;
        return FALLBACK_COLORS[(key.hashCode() & 0x7fffffff) % FALLBACK_COLORS.length];
    }

    /** A short monogram shown when a provider logo is missing or still loading. */
    public static String monogramFor(String tech, String name) {
        String key = ((tech == null ? "" : tech) + " " + (name == null ? "" : name)).toLowerCase(Locale.US);
        if (key.contains("netflix")) return "N";
        if (key.contains("disney")) return "D+";
        if (key.contains("espn")) return "ES";
        if (key.contains("peacock")) return "P";
        if (key.contains("hulu")) return "H";
        if (key.contains("apple") || key.contains("itunes")) return "tv";
        if (key.contains("hbo") || key.contains("max")) return "HB";
        if (key.contains("amazon") || key.contains("prime")) return "PV";
        if (key.contains("paramount") || key.contains("cbs")) return "P+";
        if (key.contains("plex")) return "P";
        if (key.contains("fox")) return "FOX";
        if (key.contains("tnt") || key.contains("turner")) return "TNT";
        if (key.contains("youtube")) return "YT";
        if (key.contains("tubi")) return "T";
        if (key.contains("pluto")) return "PL";
        if (key.contains("crunchy")) return "CR";
        if (key.contains("fubo")) return "F";
        if (key.contains("starz")) return "S";
        if (key.contains("vudu") || key.contains("fandango")) return "FH";
        if (key.contains("discovery")) return "D+";
        if (key.contains("spectrum")) return "SP";

        String[] words = (name == null ? "" : name).trim().split("\\s+");
        StringBuilder letters = new StringBuilder();
        for (String word : words) {
            String cleaned = word.replaceAll("[^A-Za-z0-9]", "");
            if (cleaned.isEmpty()) {
                continue;
            }
            letters.append(Character.toUpperCase(cleaned.charAt(0)));
            if (letters.length() == 2) {
                break;
            }
        }
        if (letters.length() == 0) {
            return "?";
        }
        if (letters.length() == 1 && words.length > 0) {
            String cleaned = words[0].replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.US);
            if (cleaned.length() >= 2) {
                return cleaned.substring(0, 2);
            }
        }
        return letters.toString();
    }

    /** Maps a sports broadcast name to an official service when one is known. */
    public static Service serviceForBroadcast(String broadcast) {
        if (broadcast == null) {
            return null;
        }
        String b = broadcast.toLowerCase(Locale.US);
        if (b.contains("espn") || b.contains("abc") || b.contains("sec network") || b.contains("acc network")) {
            return byName("ESPN");
        }
        if (b.contains("fox") || b.contains("fs1") || b.contains("fs2") || b.contains("big ten network")) {
            return byName("FOX One");
        }
        if (b.contains("peacock") || b.contains("nbc") || b.contains("usa net") || b.contains("cnbc")) {
            return byName("Peacock");
        }
        if (b.contains("paramount") || b.contains("cbs")) {
            return byName("Paramount+");
        }
        if (b.contains("prime video") || b.contains("amazon")) {
            return byName("Prime Video");
        }
        if (b.contains("tnt") || b.contains("tbs") || b.contains("tru")) {
            return byName("TNT");
        }
        if (b.contains("hbo") || b.equals("max") || b.startsWith("max ")) {
            return byName("HBO Max");
        }
        if (b.contains("apple")) {
            return byName("Apple TV");
        }
        if (b.contains("hulu")) {
            return byName("Hulu");
        }
        if (b.contains("netflix")) {
            return byName("Netflix");
        }
        if (b.contains("youtube tv") || b.contains("nfl sunday ticket")) {
            return byName("YouTube TV");
        }
        if (b.contains("youtube")) {
            return byName("YouTube");
        }
        if (b.contains("fubo")) {
            return byName("Fubo");
        }
        if (b.contains("tubi")) {
            return byName("Tubi");
        }
        if (b.contains("pluto")) {
            return byName("Pluto TV");
        }
        if (b.contains("crunchy")) {
            return byName("Crunchyroll");
        }
        if (b.contains("starz")) {
            return byName("Starz");
        }
        if (b.contains("discovery")) {
            return byName("Discovery+");
        }
        if (b.contains("bein")) {
            return byName("beIN Sports");
        }
        if (b.contains("sky")) {
            return byName("Sky Sports");
        }
        if (b.contains("universo") || b.contains("telemundo") || b.equals("tele")) {
            return byName("Peacock");
        }
        if (b.contains("fandango") || b.contains("vudu")) {
            return byName("Fandango at Home");
        }
        if (b.contains("plex")) {
            return byName("Plex");
        }
        return null;
    }

    private static Service byName(String name) {
        for (Service service : SERVICES) {
            if (service.name.equals(name)) {
                return service;
            }
        }
        return null;
    }
}
