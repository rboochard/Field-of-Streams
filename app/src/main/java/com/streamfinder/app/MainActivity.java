package com.streamfinder.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Field of Streams: search movies and shows, compare legal streaming offers, and
 * open the official service app or website. Sign-in and playback always happen
 * in the official service.
 */
public class MainActivity extends Activity {
    private static final String TAG = "FieldOfStreams";
    private static final String PREFS = "streamfinder";
    private static final String PREF_COUNTRY = "country";
    private static final String PREF_RECENT = "recent";
    private static final String PREF_SERVICES = "my_services";
    private static final String PREF_SERVICE_SORT = "service_sort";
    private static final String PREF_SERVICE_SORT_DIR = "service_sort_dir";
    private static final String PREF_SERVICE_SORT_INSTALLED = "service_sort_installed";
    private static final String PREF_SERVICE_SORT_PLAN = "service_sort_plan";
    private static final String PREF_SETUP_DONE = "setup_done";
    // Plex sign-in lives in its own settings file so Android backup leaves it on this phone.
    private static final String PLEX_AUTH_PREFS = "plex_auth";
    private static final String[] PLEX_AUTH_KEYS = {
            "plex_client_id", "plex_account_token", "plex_server_token", "plex_server_url",
            "plex_server_name", "plex_server_label", "plex_server_id", "plex_manual",
            "plex_continue"
    };
    private static final int REQ_BACKUP = 4201;
    private static final int REQ_RESTORE = 4202;

    private static final int TAB_SEARCH = 0;
    private static final int TAB_SPORTS = 1;
    private static final int TAB_FAVORITES = 2;
    private static final int TAB_FORYOU = 3;
    private static final int TAB_SERVICES = 4;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private static final String[][] REGIONS = {
            {"US", "United States", "en"},
            {"CA", "Canada", "en"},
            {"GB", "United Kingdom", "en"},
            {"AU", "Australia", "en"},
            {"DE", "Germany", "de"},
            {"FR", "France", "fr"},
            {"ES", "Spain", "es"},
            {"IT", "Italy", "it"},
            {"BR", "Brazil", "pt"},
            {"MX", "Mexico", "es"},
            {"IN", "India", "en"},
            {"JP", "Japan", "ja"}
    };

    private static final int[] POSTER_COLORS = {
            0xFF23395B, 0xFF3A2E5C, 0xFF1F4A4A, 0xFF5A2E3D, 0xFF2F4858, 0xFF4B3F2A
    };

    // Layout
    private LinearLayout root;
    private FrameLayout contentHost;
    private LinearLayout searchScreen;
    private LinearLayout servicesScreen;
    private View sportsScreen;
    private View favoritesScreen;
    private View plexScreen;
    private SportsPane sportsPane;
    private FavoritesPane favoritesPane;
    private ForYouPane forYouPane;
    private View forYouScreen;
    private PlexPane plexPane;
    private WatchListPane watchListPane;
    private FrameLayout detailHost;
    private ScrollView searchScroll;
    private ScrollView servicesScroll;
    private LinearLayout servicesBody;
    private LinearLayout resultsContainer;
    private FrameLayout watchListHost;
    private LinearLayout recentContainer;
    private LinearLayout filterRow;
    private HorizontalScrollView filterScroll;
    private View searchRow;
    private TextView resultsSummary;
    private TextView searchSubtitle;
    private EditText searchInput;
    private boolean plexOpen = false;
    private final List<TextView> filterChips = new ArrayList<>();
    private final List<LinearLayout> navItems = new ArrayList<>();
    private final List<ImageView> navIcons = new ArrayList<>();
    private final List<TextView> navLabels = new ArrayList<>();

    // State
    private SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean updateChecking = false;
    private ExecutorService netPool;
    /** Counts title screens opened, so a late response does not draw on a newer title. */
    private int detailSeq = 0;
    private String country = "US";
    private String language = "en";
    private String serviceSortDir = "az";
    private boolean serviceSortInstalled = false;
    private boolean serviceSortPlan = false;
    private String typeFilter = "";
    private final Set<String> myServices = new LinkedHashSet<>();
    private List<JustWatchClient.Title> lastResults;
    private String lastCountry = "";
    private String currentQuery = "";
    private int searchSeq = 0;
    private boolean searchLoading = false;
    private List<PlexClient.Item> plexResults = null;
    private boolean plexLoading = false;
    private String plexError = "";
    private List<JustWatchClient.Title> discoverMovies = null;
    private List<JustWatchClient.Title> discoverShows = null;
    private boolean discoverLoading = false;
    private String discoverError = "";
    private String discoverCountry = "";
    private boolean discoverSaved = false;
    private int discoverSeq = 0;
    private int activeTab = TAB_SEARCH;
    private boolean showingDetail = false;
    private TextView firstRunRegionButton;
    private SharedPreferences plexAuthPrefs;
    private final ImageLoader images = ImageLoader.get();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        plexAuthPrefs = getSharedPreferences(PLEX_AUTH_PREFS, MODE_PRIVATE);
        migratePlexAuth();
        images.init(getApplicationContext());
        country = prefs.getString(PREF_COUNTRY, defaultCountry());
        language = languageFor(country);
        loadServiceSort();
        loadMyServices();
        GameReminders.rescheduleAll(this);
        WatchAlerts.ensureScheduled(this);
        TeamAlerts.ensureScheduled(this);
        ShowAlerts.ensureScheduled(this);
        netPool = Executors.newCachedThreadPool();

        setupWindow();

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        buildUi();
        setContentView(root);
        root.setFocusableInTouchMode(true);
        root.requestFocus();
        applyInsets();

        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
        }

        showTab(TAB_SEARCH);
        handleIncomingIntent(getIntent());
        if (!prefs.getBoolean(PREF_SETUP_DONE, false)) {
            showFirstRunDialog();
        }
    }

    /** Moves Plex sign-in keys out of the picks file, so Android backup does not copy them. */
    private void migratePlexAuth() {
        Map<String, ?> saved = prefs.getAll();
        boolean moved = false;
        boolean removed = false;
        SharedPreferences.Editor toAuth = plexAuthPrefs.edit();
        SharedPreferences.Editor fromPicks = prefs.edit();
        for (String key : PLEX_AUTH_KEYS) {
            if (!saved.containsKey(key)) {
                continue;
            }
            if (!plexAuthPrefs.contains(key)) {
                Object value = saved.get(key);
                if (value instanceof String) {
                    toAuth.putString(key, (String) value);
                    moved = true;
                } else if (value instanceof Boolean) {
                    toAuth.putBoolean(key, (Boolean) value);
                    moved = true;
                }
            }
            fromPicks.remove(key);
            removed = true;
        }
        if (moved) {
            toAuth.apply();
        }
        if (removed) {
            fromPicks.apply();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    // ---------------------------------------------------------------------
    // Shared text, shared video files, and video links from other apps
    // ---------------------------------------------------------------------

    private static final String[] VIDEO_EXTENSIONS = {
            ".mp4", ".m4v", ".mkv", ".webm", ".mov", ".3gp", ".ts", ".m3u8"
    };

    private void handleIncomingIntent(Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        String action = intent.getAction();
        // Mark the intent as handled so a recreated activity does not repeat the share.
        intent.setAction(null);
        // A game reminder notification was tapped: show the Sports tab.
        if (GameReminders.ACTION_OPEN_SPORTS.equals(action)) {
            showTab(TAB_SPORTS);
            return;
        }
        // A Watch list alert was tapped: show the Watch list.
        if (WatchAlerts.ACTION_OPEN_WATCH.equals(action)) {
            showTab(TAB_SEARCH);
            onFilterClicked("WATCHLIST");
            return;
        }
        // A new episode alert was tapped: show the Favorites tab.
        if (ShowAlerts.ACTION_OPEN_FAVORITES.equals(action)) {
            showTab(TAB_FAVORITES);
            return;
        }
        // The Watch next widget was tapped: show Favorites > History.
        if (WidgetProvider.ACTION_OPEN_HISTORY.equals(action)) {
            showTab(TAB_FAVORITES);
            if (favoritesPane != null) {
                favoritesPane.showHistory();
            }
            return;
        }
        // The My Sports widget was tapped: show Sports > Team > My teams.
        if (SportsWidgetProvider.ACTION_OPEN_MY_TEAMS.equals(action)) {
            showTab(TAB_SPORTS);
            if (sportsPane != null) {
                sportsPane.openMyTeams();
            }
            return;
        }
        // A game row on the My Sports widget was tapped: show that team's games.
        if (SportsWidgetProvider.ACTION_OPEN_TEAM.equals(action)) {
            String teamId = intent.getStringExtra(SportsWidgetProvider.EXTRA_TEAM_ID);
            String teamName = intent.getStringExtra(SportsWidgetProvider.EXTRA_TEAM_NAME);
            String leaguePath = intent.getStringExtra(SportsWidgetProvider.EXTRA_LEAGUE_PATH);
            String leagueLabel = intent.getStringExtra(SportsWidgetProvider.EXTRA_LEAGUE_LABEL);
            showTab(TAB_SPORTS);
            if (sportsPane != null) {
                if (teamId != null && !teamId.isEmpty()) {
                    sportsPane.openTeamGames(leaguePath, leagueLabel, teamId, teamName);
                } else {
                    sportsPane.openMyTeams();
                }
            }
            return;
        }
        String type = intent.getType() == null ? "" : intent.getType();
        if (Intent.ACTION_SEND.equals(action)) {
            Object streamExtra = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            Uri stream = streamExtra instanceof Uri ? (Uri) streamExtra : null;
            if (stream != null && (type.startsWith("video/") || hasVideoExtension(stream))) {
                playSharedUri(stream);
                return;
            }
            String text = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (text == null || text.trim().isEmpty()) {
                text = intent.getStringExtra(Intent.EXTRA_SUBJECT);
            }
            if (text == null || text.trim().isEmpty()) {
                Toast.makeText(this, "There was nothing to share.", Toast.LENGTH_SHORT).show();
                return;
            }
            String sharedUrl = firstUrl(text);
            if (sharedUrl != null && (type.startsWith("video/") || isDirectVideoUrl(sharedUrl))) {
                playSharedUrl(sharedUrl);
                return;
            }
            searchSharedText(text, sharedUrl);
            return;
        }
        if (Intent.ACTION_VIEW.equals(action)) {
            Uri data = intent.getData();
            if (data == null) {
                return;
            }
            String scheme = data.getScheme() == null ? "" : data.getScheme().toLowerCase(Locale.US);
            if ("content".equals(scheme) || "file".equals(scheme)) {
                playSharedUri(data);
            } else if (isDirectVideoUrl(data.toString())) {
                playSharedUrl(data.toString());
            } else {
                searchSharedText(data.toString(), data.toString());
            }
        }
    }

    private void playSharedUri(Uri uri) {
        String title = displayNameFor(uri);
        PlayerActivity.launch(this, title, "Shared video", uri.toString(), "", "",
                new String[0], new String[0], new String[0], new String[0], "", "");
    }

    private void playSharedUrl(String url) {
        Uri uri = Uri.parse(url);
        PlayerActivity.launch(this, titleFromUri(uri), "Shared video link", url, "", "",
                new String[0], new String[0], new String[0], new String[0], "", "");
    }

    /** Puts shared words or a shared page link into Search and starts the search. */
    private void searchSharedText(String text, String sharedUrl) {
        String query = text == null ? "" : text.trim();
        if (sharedUrl != null) {
            query = query.replace(sharedUrl, " ");
        }
        query = query.replaceAll("\\s+", " ").trim();
        if (query.isEmpty() && sharedUrl != null) {
            // A shared page link with no words: search for words in its last path part.
            query = titleFromUri(Uri.parse(sharedUrl));
        }
        if (query.isEmpty()) {
            Toast.makeText(this, "There were no search words in that share.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (query.length() > 100) {
            query = query.substring(0, 100).trim();
        }
        if (showingDetail) {
            closeDetail();
        }
        showTab(TAB_SEARCH);
        searchInput.setText(query);
        searchInput.setSelection(query.length());
        startSearchFromInput();
    }

    private static String firstUrl(String text) {
        if (text == null) {
            return null;
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("https?://[^\\s<>\"]+", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(text);
        return matcher.find() ? matcher.group() : null;
    }

    private static boolean isDirectVideoUrl(String url) {
        if (url == null) {
            return false;
        }
        try {
            Uri uri = Uri.parse(url);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.US);
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                return false;
            }
            String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.US);
            for (String extension : VIDEO_EXTENSIONS) {
                if (path.endsWith(extension)) {
                    return true;
                }
            }
        } catch (Exception ignored) {
            // Not a URL we can read.
        }
        return false;
    }

    private static boolean hasVideoExtension(Uri uri) {
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.US);
        for (String extension : VIDEO_EXTENSIONS) {
            if (path.endsWith(extension)) {
                return true;
            }
        }
        return false;
    }

    private static String titleFromUri(Uri uri) {
        String last = uri == null ? null : uri.getLastPathSegment();
        if (last == null || last.trim().isEmpty()) {
            return "Shared video";
        }
        String name = Uri.decode(last).trim();
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        name = name.replace('_', ' ').replace('-', ' ').replaceAll("\\s+", " ").trim();
        return name.isEmpty() ? "Shared video" : name;
    }

    private String displayNameFor(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String name = cursor.getString(0);
                if (name != null && !name.trim().isEmpty()) {
                    int dot = name.lastIndexOf('.');
                    if (dot > 0) {
                        name = name.substring(0, dot);
                    }
                    name = name.trim();
                    if (!name.isEmpty()) {
                        return name;
                    }
                }
            }
        } catch (Exception ignored) {
            // Fall back to the file name in the address.
        }
        return titleFromUri(uri);
    }

    @Override
    protected void onPause() {
        AppUpdater.onPause();
        if (sportsPane != null) {
            sportsPane.onHidden();
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Sets game reminders again. This also picks up the exact alarm setting
        // when the user returns from Android settings.
        GameReminders.rescheduleAll(this);
        WatchAlerts.ensureScheduled(this);
        TeamAlerts.ensureScheduled(this);
        ShowAlerts.ensureScheduled(this);
        WidgetProvider.refresh(this);
        SportsWidgetProvider.refresh(this);
        AppUpdater.onResume(this);
        if (showingDetail) {
            return;
        }
        if (plexOpen && plexPane != null) {
            plexPane.onResume();
        } else if (activeTab == TAB_SERVICES && servicesScreen != null) {
            renderServices();
        } else if (activeTab == TAB_SPORTS && sportsPane != null) {
            sportsPane.onShown();
        } else if (activeTab == TAB_FAVORITES && favoritesPane != null) {
            favoritesPane.onShown();
        } else if (activeTab == TAB_FORYOU && forYouPane != null) {
            forYouPane.onShown();
        } else if (activeTab == TAB_SEARCH && "WATCHLIST".equals(typeFilter) && watchListPane != null) {
            watchListPane.onShown();
        }
    }

    @Override
    protected void onDestroy() {
        if (plexPane != null) {
            plexPane.shutdown();
        }
        if (favoritesPane != null) {
            favoritesPane.shutdown();
        }
        if (forYouPane != null) {
            forYouPane.shutdown();
        }
        if (watchListPane != null) {
            watchListPane.shutdown();
        }
        if (netPool != null) {
            netPool.shutdownNow();
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    private void handleBack() {
        if (showingDetail) {
            closeDetail();
            return;
        }
        if (plexOpen) {
            if (plexPane != null && plexPane.handleBack()) {
                return;
            }
            closePlex();
            return;
        }
        if (activeTab == TAB_FAVORITES && favoritesPane != null && favoritesPane.handleBack()) {
            return;
        }
        if (activeTab != TAB_SEARCH) {
            showTab(TAB_SEARCH);
            return;
        }
        finish();
    }

    // ---------------------------------------------------------------------
    // Window and shared helpers
    // ---------------------------------------------------------------------

    private void setupWindow() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarContrastEnforced(false);
        } else {
            getWindow().setStatusBarColor(Ui.BG);
            getWindow().setNavigationBarColor(Ui.BG);
        }
    }

    private void applyInsets() {
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars()
                                | WindowInsets.Type.displayCutout()
                                | WindowInsets.Type.ime());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
            root.requestApplyInsets();
        }
    }

    private static int dp(float value) {
        return Ui.dp(value);
    }

    private TextView tv(CharSequence value, float sizeSp, int color, boolean bold) {
        return Ui.text(this, value, sizeSp, color, bold);
    }

    private void add(LinearLayout parent, View child, int width, int height) {
        parent.addView(child, new LinearLayout.LayoutParams(width, height));
    }

    private void add(LinearLayout parent, View child, int width, int height,
                     int leftDp, int topDp, int rightDp, int bottomDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.setMargins(dp(leftDp), dp(topDp), dp(rightDp), dp(bottomDp));
        parent.addView(child, params);
    }

    private LinearLayout.LayoutParams weightedParams(float weight, int height) {
        return new LinearLayout.LayoutParams(0, height, weight);
    }

    private void hideKeyboard() {
        View focused = getCurrentFocus();
        if (focused != null) {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(focused.getWindowToken(), 0);
            }
            focused.clearFocus();
        }
    }

    private void openExternal(String url, String errorMessage) {
        if (url == null || url.isEmpty()) {
            Toast.makeText(this, errorMessage, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, errorMessage, Toast.LENGTH_SHORT).show();
        }
    }


    // ---------------------------------------------------------------------
    // App shell
    // ---------------------------------------------------------------------

    private void buildUi() {
        contentHost = new FrameLayout(this);
        root.addView(contentHost, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        sportsPane = new SportsPane(this, prefs, netPool, main, this::showAboutDialog);
        plexPane = new PlexPane(this, prefs, plexAuthPrefs, netPool, main, new PlexPane.Listener() {
            @Override
            public void onBack() {
                closePlex();
            }

            @Override
            public void onAbout() {
                showAboutDialog();
            }

            @Override
            public void onWatchChanged() {
                if (watchListPane != null) {
                    watchListPane.notifyChanged();
                }
            }

            @Override
            public void onSetupChanged() {
                renderServices();
            }

            @Override
            public void onOpenServices() {
                showTab(TAB_SERVICES);
            }

            @Override
            public void onOpenPlex() {
                openPlex();
            }
        });
        plexPane.setRegion(country, language, regionPhrase());
        favoritesPane = new FavoritesPane(this, prefs, netPool, main, country, language, regionPhrase(),
                new FavoritesPane.Listener() {
                    @Override
                    public void openTitle(JustWatchClient.Title title) {
                        openDetail(title);
                    }

                    @Override
                    public void openPlex(History.Entry entry) {
                        MainActivity.this.openPlex();
                        if (plexPane != null) {
                            plexPane.openFromSearch(entry.toPlexItem());
                        }
                    }

                    @Override
                    public void loadPlexImage(History.Entry entry, ImageView target) {
                        if (plexPane != null) {
                            plexPane.loadItemImage(entry.toPlexItem(), target);
                        }
                    }
                },
                this::showAboutDialog);
        watchListPane = new WatchListPane(this, prefs, netPool, main, country, language, regionPhrase(),
                new WatchListPane.Listener() {
                    @Override
                    public void openTitle(JustWatchClient.Title title) {
                        openDetail(title);
                    }

                    @Override
                    public void openPlex(Favorites.Title fav) {
                        MainActivity.this.openPlex();
                        if (plexPane != null) {
                            plexPane.openFromSearch(fav.toPlexItem());
                        }
                    }

                    @Override
                    public void loadPlexImage(Favorites.Title fav, ImageView target) {
                        if (plexPane != null) {
                            plexPane.loadItemImage(fav.toPlexItem(), target);
                        }
                    }

                    @Override
                    public void openExternal(String url, String errorMessage) {
                        MainActivity.this.openExternal(url, errorMessage);
                    }

                    @Override
                    public void openServices() {
                        showTab(TAB_SERVICES);
                    }
                });

        forYouPane = new ForYouPane(this, prefs, netPool, main, country, language,
                new ForYouPane.Listener() {
                    @Override
                    public void openTitle(JustWatchClient.Title title) {
                        openDetail(title);
                    }

                    @Override
                    public void watchChanged() {
                        if (watchListPane != null) {
                            watchListPane.notifyChanged();
                        }
                    }
                },
                this::showAboutDialog);

        searchScreen = buildSearchScreen();
        contentHost.addView(searchScreen, new FrameLayout.LayoutParams(MATCH, MATCH));

        sportsScreen = sportsPane.getView();
        sportsScreen.setVisibility(View.GONE);
        contentHost.addView(sportsScreen, new FrameLayout.LayoutParams(MATCH, MATCH));

        favoritesScreen = favoritesPane.getView();
        favoritesScreen.setVisibility(View.GONE);
        contentHost.addView(favoritesScreen, new FrameLayout.LayoutParams(MATCH, MATCH));

        forYouScreen = forYouPane.getView();
        forYouScreen.setVisibility(View.GONE);
        contentHost.addView(forYouScreen, new FrameLayout.LayoutParams(MATCH, MATCH));

        servicesScreen = buildServicesScreen();
        servicesScreen.setVisibility(View.GONE);
        contentHost.addView(servicesScreen, new FrameLayout.LayoutParams(MATCH, MATCH));

        plexScreen = plexPane.getView();
        plexScreen.setVisibility(View.GONE);
        contentHost.addView(plexScreen, new FrameLayout.LayoutParams(MATCH, MATCH));

        detailHost = new FrameLayout(this);
        detailHost.setBackgroundColor(Ui.BG);
        detailHost.setClickable(true);
        detailHost.setVisibility(View.GONE);
        contentHost.addView(detailHost, new FrameLayout.LayoutParams(MATCH, MATCH));

        root.addView(buildBottomNav(), new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private LinearLayout buildBottomNav() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(Ui.BG);

        View line = new View(this);
        line.setBackgroundColor(Ui.SURFACE_2);
        wrap.addView(line, new LinearLayout.LayoutParams(MATCH, dp(1)));

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        nav.setBackgroundColor(Ui.BG);
        nav.setPadding(dp(8), dp(6), dp(8), dp(8));

        String[] labels = {"Search", "Sports", "Favorites", "For you", "Services"};
        int[] icons = {R.drawable.ic_search, R.drawable.ic_sports, R.drawable.ic_favorite,
                R.drawable.ic_foryou, R.drawable.ic_services};
        for (int tab = 0; tab < labels.length; tab++) {
            LinearLayout item = buildNavItem(labels[tab], icons[tab], tab);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, MATCH, 1f);
            if (tab > 0) {
                params.leftMargin = dp(3);
            }
            nav.addView(item, params);
        }
        wrap.addView(nav, new LinearLayout.LayoutParams(MATCH, dp(62)));
        return wrap;
    }

    private LinearLayout buildNavItem(String label, int iconRes, final int tab) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setClickable(true);
        item.setFocusable(true);
        item.setContentDescription(label + " tab");
        item.setOnClickListener(v -> showTab(tab));

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        item.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView text = tv(label, 10.5f, Ui.MUTED, true);
        // Shrink the tab label at large text so it never gets cut off.
        text.setSingleLine(true);
        text.setAutoSizeTextTypeUniformWithConfiguration(6, 10, 1, TypedValue.COMPLEX_UNIT_SP);
        add(item, text, WRAP, WRAP, 0, 2, 0, 0);

        navItems.add(item);
        navIcons.add(icon);
        navLabels.add(text);
        return item;
    }

    private void showTab(int tab) {
        if (activeTab == TAB_SPORTS && tab != TAB_SPORTS && sportsPane != null) {
            sportsPane.onHidden();
        }
        activeTab = tab;
        closeDetail();
        closePlex();
        searchScreen.setVisibility(tab == TAB_SEARCH ? View.VISIBLE : View.GONE);
        sportsScreen.setVisibility(tab == TAB_SPORTS ? View.VISIBLE : View.GONE);
        favoritesScreen.setVisibility(tab == TAB_FAVORITES ? View.VISIBLE : View.GONE);
        forYouScreen.setVisibility(tab == TAB_FORYOU ? View.VISIBLE : View.GONE);
        servicesScreen.setVisibility(tab == TAB_SERVICES ? View.VISIBLE : View.GONE);
        updateNav();
        hideKeyboard();
        if (tab == TAB_SERVICES) {
            renderServices();
            if (servicesScroll != null) {
                servicesScroll.post(() -> servicesScroll.scrollTo(0, 0));
            }
        } else if (tab == TAB_SEARCH) {
            if ("WATCHLIST".equals(typeFilter) && watchListPane != null) {
                showWatchListMode();
            } else if (lastResults != null) {
                renderResults(lastResults, lastCountry);
                if (plexPane != null && plexPane.isConnected() && plexResults == null
                        && !plexLoading && plexError.isEmpty() && !searchLoading
                        && !currentQuery.isEmpty()) {
                    startPlexSearch(currentQuery, searchSeq);
                }
            }
        } else if (tab == TAB_SPORTS && sportsPane != null) {
            sportsPane.onShown();
        } else if (tab == TAB_FAVORITES && favoritesPane != null) {
            favoritesPane.onShown();
        } else if (tab == TAB_FORYOU && forYouPane != null) {
            forYouPane.onShown();
        }
    }

    /** Opens the Plex library screen above the current tab. Back returns to that tab. */
    private void openPlex() {
        if (plexPane == null || plexScreen == null) {
            return;
        }
        hideKeyboard();
        if (activeTab == TAB_SPORTS && sportsPane != null) {
            sportsPane.onHidden();
        }
        plexOpen = true;
        plexScreen.setVisibility(View.VISIBLE);
        plexScreen.bringToFront();
        plexPane.onShown();
    }

    /** Closes the Plex library screen and returns to the tab underneath. */
    private void closePlex() {
        if (!plexOpen) {
            return;
        }
        plexOpen = false;
        if (plexScreen != null) {
            plexScreen.setVisibility(View.GONE);
        }
        if (activeTab == TAB_SEARCH && "WATCHLIST".equals(typeFilter) && watchListPane != null) {
            watchListPane.onShown();
        } else if (activeTab == TAB_SPORTS && sportsPane != null) {
            sportsPane.onShown();
        }
    }

    private void updateNav() {
        for (int tab = 0; tab < navItems.size(); tab++) {
            styleNavItem(navItems.get(tab), navIcons.get(tab), navLabels.get(tab), activeTab == tab);
        }
    }

    private void styleNavItem(LinearLayout item, ImageView icon, TextView label, boolean selected) {
        int color = selected ? Ui.TEXT : Ui.DIM;
        if (icon != null) {
            icon.setColorFilter(color);
        }
        if (label != null) {
            label.setTextColor(color);
        }
        if (item != null) {
            item.setBackground(Ui.ripple(
                    Ui.rounded(Ui.R_CONTROL, Color.TRANSPARENT, 0, 0), 0x22FFFFFF));
        }
    }

    // ---------------------------------------------------------------------
    // Search screen
    // ---------------------------------------------------------------------

    private LinearLayout buildSearchScreen() {
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(Ui.BG);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(10), dp(14), dp(6));

        header.addView(Ui.headerTitle(this, "Search"), new LinearLayout.LayoutParams(0, WRAP, 1f));

        TextView refresh = Ui.button(this, "Refresh", 12, Ui.BTN_SECONDARY);
        refresh.setContentDescription("Refresh search");
        refresh.setOnClickListener(v -> refreshSearchScreen());
        header.addView(refresh, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));

        TextView info = Ui.infoButton(this, v -> showAboutDialog());
        LinearLayout.LayoutParams infoParams = new LinearLayout.LayoutParams(dp(Ui.BTN_HEIGHT), dp(Ui.BTN_HEIGHT));
        infoParams.leftMargin = dp(8);
        header.addView(info, infoParams);
        screen.addView(header, new LinearLayout.LayoutParams(MATCH, WRAP));

        searchScroll = new ScrollView(this);
        searchScroll.setFillViewport(true);
        searchScroll.setVerticalScrollBarEnabled(false);
        searchScroll.setClipToPadding(false);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(8), dp(20), dp(28));
        searchScroll.addView(body, new FrameLayout.LayoutParams(MATCH, WRAP));

        searchSubtitle = tv("", 13.5f, Ui.MUTED, false);
        searchSubtitle.setLineSpacing(0, 1.15f);
        add(body, searchSubtitle, MATCH, WRAP, 0, 0, 0, 0);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow = inputRow;

        searchInput = new EditText(this);
        Ui.hint(searchInput, "Search movies and shows");
        searchInput.setHintTextColor(Ui.DIM);
        searchInput.setTextColor(Ui.TEXT);
        searchInput.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
        searchInput.setSingleLine(true);
        searchInput.setInputType(InputType.TYPE_CLASS_TEXT);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setSelectAllOnFocus(false);
        searchInput.setBackground(Ui.field());
        searchInput.setPadding(dp(20), 0, dp(14), 0);
        searchInput.setContentDescription("Search movies and shows");
        searchInput.setOnEditorActionListener((view, actionId, event) -> {
            boolean enter = event != null
                    && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || enter) {
                startSearchFromInput();
                return true;
            }
            return false;
        });
        inputRow.addView(searchInput, new LinearLayout.LayoutParams(0, dp(48), 1f));

        TextView searchButton = Ui.button(this, "Search", 14, Ui.BTN_PRIMARY);
        searchButton.setMinWidth(dp(86));
        searchButton.setOnClickListener(v -> startSearchFromInput());
        LinearLayout.LayoutParams searchButtonParams = new LinearLayout.LayoutParams(WRAP, dp(48));
        searchButtonParams.leftMargin = dp(8);
        inputRow.addView(searchButton, searchButtonParams);
        add(body, inputRow, MATCH, WRAP, 0, 16, 0, 0);

        filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        addFilterChip(filterRow, "All", "");
        addFilterChip(filterRow, "Movies", "MOVIE");
        addFilterChip(filterRow, "TV shows", "SHOW");
        addFilterChip(filterRow, "In theaters", "CINEMA");
        addFilterChip(filterRow, "Watch list", "WATCHLIST");
        addPlexChip(filterRow);
        filterScroll = new HorizontalScrollView(this);
        filterScroll.setHorizontalScrollBarEnabled(false);
        filterScroll.setClipToPadding(false);
        filterScroll.addView(filterRow, new FrameLayout.LayoutParams(WRAP, WRAP));
        add(body, filterScroll, MATCH, WRAP, 0, 12, 0, 0);

        recentContainer = new LinearLayout(this);
        recentContainer.setOrientation(LinearLayout.VERTICAL);
        recentContainer.setVisibility(View.GONE);
        add(body, recentContainer, MATCH, WRAP, 0, 14, 0, 0);

        resultsSummary = tv("", 13, Ui.MUTED, false);
        resultsSummary.setVisibility(View.GONE);
        add(body, resultsSummary, MATCH, WRAP, 0, 18, 0, 0);

        watchListHost = new FrameLayout(this);
        watchListHost.setVisibility(View.GONE);
        add(body, watchListHost, MATCH, WRAP, 0, 0, 0, 0);

        resultsContainer = new LinearLayout(this);
        resultsContainer.setOrientation(LinearLayout.VERTICAL);
        add(body, resultsContainer, MATCH, WRAP, 0, 10, 0, 0);

        TextView footer = tv("Availability data from JustWatch. Field of Streams is not affiliated with any streaming service.",
                11, Ui.DIM, false);
        footer.setGravity(Gravity.CENTER);
        footer.setLineSpacing(0, 1.18f);
        add(body, footer, MATCH, WRAP, 0, 26, 0, 0);

        screen.addView(searchScroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        refreshRegionTexts();
        updateFilterStyles();
        updateRecentChips();
        renderDiscover();
        return screen;
    }

    private void addFilterChip(LinearLayout parent, String label, final String type) {
        TextView chip = tv(label, 12, Ui.MUTED, true);
        chip.setTag(type);
        chip.setOnClickListener(v -> onFilterClicked((String) v.getTag()));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP, dp(Ui.CHIP_HEIGHT));
        params.rightMargin = dp(5);
        parent.addView(chip, params);
        filterChips.add(chip);
    }

    /** Chip look for the Search filter row, with tighter padding so all six chips fit. */
    private void styleFilterChip(TextView chip, boolean selected) {
        Ui.styleChip(chip, selected);
        chip.setPadding(dp(8), 0, dp(8), 0);
    }

    /** Plex chip: opens the Plex library when the search field is empty, or filters a search to your Plex library. */
    private void addPlexChip(LinearLayout parent) {
        TextView chip = tv("Plex", 12, Ui.MUTED, true);
        chip.setTag("PLEX");
        chip.setOnClickListener(v -> onFilterClicked((String) v.getTag()));
        styleFilterChip(chip, false);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP, dp(Ui.CHIP_HEIGHT));
        params.rightMargin = dp(5);
        parent.addView(chip, params);
        filterChips.add(chip);
    }

    private void updateFilterStyles() {
        TextView selectedChip = null;
        for (TextView chip : filterChips) {
            Object tag = chip.getTag();
            boolean selected = typeFilter.equals(tag == null ? "" : tag.toString());
            styleFilterChip(chip, selected);
            if ("PLEX".equals(tag)) {
                chip.setContentDescription("Plex" + (selected ? ", selected" : "")
                        + ". Empty search opens your Plex library. A typed title searches your Plex library.");
            } else {
                chip.setContentDescription(chip.getText() + (selected ? ", selected" : ""));
            }
            if (selected) {
                selectedChip = chip;
            }
        }
        // Keep the selected chip in view when the row scrolls.
        final TextView chip = selectedChip;
        if (filterScroll != null && chip != null) {
            filterScroll.post(() -> filterScroll.scrollTo(Math.max(0, chip.getLeft() - dp(16)), 0));
        }
    }

    private void onFilterClicked(String type) {
        if ("PLEX".equals(type)) {
            String typed = normalizedInput();
            if (typed.isEmpty() || plexPane == null || !plexPane.isConnected()) {
                // Leave a Plex-only search behind so the Search tab is not stuck on old matches.
                if ("PLEX".equals(typeFilter)) {
                    typeFilter = "";
                    currentQuery = "";
                    updateFilterStyles();
                    showSearchMode();
                    updateRecentChips();
                    renderDiscover();
                }
                openPlex();
                return;
            }
            if (searchLoading) {
                searchSeq++;
                searchLoading = false;
            }
            typeFilter = "PLEX";
            updateFilterStyles();
            showSearchMode();
            updateRecentChips();
            performSearch(typed, false);
            return;
        }
        if (searchLoading) {
            searchSeq++;
            searchLoading = false;
        }
        if ("WATCHLIST".equals(type)) {
            typeFilter = "WATCHLIST";
            currentQuery = "";
            lastResults = null;
            plexResults = null;
            plexLoading = false;
            plexError = "";
            updateFilterStyles();
            showWatchListMode();
            hideKeyboard();
            return;
        }
        typeFilter = type;
        updateFilterStyles();
        showSearchMode();
        String query = normalizedInput();
        if (query.isEmpty()) {
            currentQuery = "";
            if ("CINEMA".equals(type)) {
                loadTheaters();
            } else {
                updateRecentChips();
                renderDiscover();
            }
            hideKeyboard();
            return;
        }
        performSearch(query, false);
    }

    /** Normal search layout: search field, recent searches, and result cards. */
    private void showSearchMode() {
        if (watchListHost != null) {
            watchListHost.setVisibility(View.GONE);
        }
        if (resultsContainer != null) {
            resultsContainer.setVisibility(View.VISIBLE);
        }
        if (searchRow != null) {
            searchRow.setVisibility(View.VISIBLE);
        }
        refreshRegionTexts();
    }

    /** Watch list layout inside Search: the watch list pane replaces the result cards. */
    private void showWatchListMode() {
        if (resultsContainer != null) {
            resultsContainer.removeAllViews();
            resultsContainer.setVisibility(View.GONE);
        }
        if (resultsSummary != null) {
            resultsSummary.setVisibility(View.GONE);
        }
        if (recentContainer != null) {
            recentContainer.setVisibility(View.GONE);
        }
        if (searchRow != null) {
            searchRow.setVisibility(View.GONE);
        }
        if (searchSubtitle != null) {
            searchSubtitle.setText("Your Watch list: movies and shows you want to watch. Each title links to where you can watch it in "
                    + regionPhrase() + ".");
        }
        if (watchListHost != null && watchListPane != null) {
            View paneView = watchListPane.getView();
            if (paneView.getParent() instanceof ViewGroup) {
                ((ViewGroup) paneView.getParent()).removeView(paneView);
            }
            watchListHost.removeAllViews();
            watchListHost.addView(paneView, new FrameLayout.LayoutParams(MATCH, WRAP));
            watchListHost.setVisibility(View.VISIBLE);
            watchListPane.onShown();
        }
    }

    private String normalizedInput() {
        String query = searchInput.getText().toString().replace('\n', ' ').replace('\r', ' ').trim();
        if (query.length() > 100) {
            query = query.substring(0, 100).trim();
        }
        return query;
    }

    /** Top bar Refresh: runs the current search again, or reloads the start screen. */
    private void refreshSearchScreen() {
        if ("WATCHLIST".equals(typeFilter)) {
            if (watchListPane != null) {
                watchListPane.refresh();
            }
            return;
        }
        if (searchLoading) {
            return;
        }
        if (!currentQuery.isEmpty()) {
            performSearch(currentQuery, false);
        } else if ("CINEMA".equals(typeFilter)) {
            loadTheaters();
        } else if (!normalizedInput().isEmpty()) {
            startSearchFromInput();
        } else {
            reloadDiscover();
        }
    }

    private void startSearchFromInput() {
        if ("WATCHLIST".equals(typeFilter)) {
            // Typing a search leaves the Watch list view and searches all titles again.
            typeFilter = "";
            updateFilterStyles();
            showSearchMode();
            updateRecentChips();
            renderDiscover();
        }
        String query = normalizedInput();
        if (query.isEmpty()) {
            if ("CINEMA".equals(typeFilter)) {
                loadTheaters();
                return;
            }
            Toast.makeText(this, "Type a movie or show name.", Toast.LENGTH_SHORT).show();
            searchInput.requestFocus();
            return;
        }
        searchInput.setText(query);
        searchInput.setSelection(query.length());
        performSearch(query, true);
    }

    private void performSearch(final String query, final boolean remember) {
        if ("PLEX".equals(typeFilter)) {
            performPlexSearch(query, remember);
            return;
        }
        currentQuery = query;
        final int sequence = ++searchSeq;
        searchLoading = true;
        hideKeyboard();
        searchInput.clearFocus();

        resultsSummary.setVisibility(View.VISIBLE);
        resultsSummary.setText("Searching for \u201C" + query + "\u201D\u2026");
        resultsContainer.removeAllViews();
        showLoading();

        startPlexSearch(query, sequence);

        final String usedCountry = country;
        final String usedLanguage = language;
        final String usedType = typeFilter;

        netPool.execute(() -> {
            List<JustWatchClient.Title> result = null;
            Exception error = null;
            try {
                result = JustWatchClient.search(query, usedCountry, usedLanguage, usedType);
                if (result != null && !result.isEmpty()) {
                    SearchCache.saveSearch(getApplicationContext(), usedCountry, usedType,
                            query, result);
                }
            } catch (Exception e) {
                error = e;
                Log.w(TAG, "Search failed", e);
            }
            final List<JustWatchClient.Title> found = result;
            final Exception failure = error;
            main.post(() -> {
                if (sequence != searchSeq) {
                    return;
                }
                onSearchFinished(query, found, failure, remember, usedCountry, usedType);
            });
        });
    }

    /** Plex chip with a typed title: searches only the saved Plex server and shows the matches. */
    private void performPlexSearch(final String query, final boolean remember) {
        currentQuery = query;
        final int sequence = ++searchSeq;
        searchLoading = true;
        hideKeyboard();
        searchInput.clearFocus();
        lastResults = null;
        plexResults = null;
        plexError = "";

        resultsSummary.setVisibility(View.VISIBLE);
        resultsSummary.setText("Searching your Plex server for \u201C" + query + "\u201D\u2026");
        resultsContainer.removeAllViews();

        if (plexPane == null || !plexPane.isConnected()) {
            searchLoading = false;
            renderPlexOnlyResults(query);
            return;
        }
        showLoading();
        plexPane.searchLibrary(query, (items, error) -> {
            if (sequence != searchSeq) {
                return;
            }
            searchLoading = false;
            plexResults = items;
            plexError = error == null ? "" : error;
            if (remember && items != null && !items.isEmpty()) {
                addRecent(query);
                updateRecentChips();
            }
            renderPlexOnlyResults(query);
        });
    }

    /** Draws the Plex-only results for a typed title: each movie or episode has a Play button. */
    private void renderPlexOnlyResults(String query) {
        if (resultsContainer == null) {
            return;
        }
        resultsContainer.removeAllViews();
        if (plexPane == null || !plexPane.isConnected()) {
            resultsSummary.setVisibility(View.VISIBLE);
            resultsSummary.setText("Plex is not connected");
            addMessageCard("Can't search your Plex library",
                    "Connect your Plex server on the Services tab, then search again.", "Open Plex");
            return;
        }
        if (!plexError.isEmpty()) {
            resultsSummary.setVisibility(View.VISIBLE);
            resultsSummary.setText("Couldn't search your Plex server");
            addMessageCard("Couldn't search your Plex server", plexError, "Try again");
            return;
        }
        List<PlexClient.Item> items = plexResults == null
                ? new ArrayList<PlexClient.Item>() : plexResults;
        if (items.isEmpty()) {
            String server = plexPane.serverDisplayName();
            resultsSummary.setVisibility(View.VISIBLE);
            resultsSummary.setText("No Plex matches for \u201C" + query + "\u201D");
            addMessageCard("No matches on your Plex",
                    "No movie, show, or episode on " + (server.isEmpty() ? "your Plex server" : server)
                            + " matches \u201C" + query + "\u201D. Check the spelling or try a shorter title.",
                    "Open Plex library");
            return;
        }
        resultsSummary.setVisibility(View.VISIBLE);
        resultsSummary.setText(items.size() + (items.size() == 1 ? " result" : " results")
                + " for \u201C" + query + "\u201D on your Plex");
        for (PlexClient.Item item : items) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
            params.bottomMargin = dp(9);
            resultsContainer.addView(buildPlexResultRow(item), params);
        }
        add(resultsContainer, tv("Videos from your Plex server play inside this app.",
                11.5f, Ui.DIM, false), MATCH, WRAP, 0, 4, 0, 10);
    }

    /** Card with a title, a message, and one button that opens Plex or tries the search again. */
    private void addMessageCard(String title, String message, String buttonLabel) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.card());
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.addView(tv(title, 16, Ui.TEXT, true), new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView body = tv(message, 13, Ui.MUTED, false);
        body.setLineSpacing(0, 1.15f);
        add(card, body, MATCH, WRAP, 0, 6, 0, 0);
        TextView button = Ui.button(this, buttonLabel, 12, Ui.BTN_PRIMARY);
        button.setOnClickListener(v -> {
            if ("Try again".equals(buttonLabel) && !currentQuery.isEmpty()) {
                performPlexSearch(currentQuery, false);
            } else {
                openPlex();
            }
        });
        add(card, button, WRAP, dp(Ui.BTN_HEIGHT), 0, 14, 0, 0);
        resultsContainer.addView(card, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void loadTheaters() {
        currentQuery = "";
        final int sequence = ++searchSeq;
        searchLoading = true;
        hideKeyboard();
        searchInput.clearFocus();
        plexResults = null;
        plexLoading = false;
        plexError = "";

        resultsSummary.setVisibility(View.VISIBLE);
        resultsSummary.setText("Loading movies in theaters in " + regionPhrase() + "\u2026");
        resultsContainer.removeAllViews();
        showLoading();

        final String usedCountry = country;
        final String usedLanguage = language;
        netPool.execute(() -> {
            List<JustWatchClient.Title> result = null;
            Exception error = null;
            try {
                result = JustWatchClient.inTheaters(usedCountry, usedLanguage);
                if (result != null && !result.isEmpty()) {
                    SearchCache.saveInTheaters(getApplicationContext(), usedCountry, result);
                }
            } catch (Exception e) {
                error = e;
                Log.w(TAG, "Theaters load failed", e);
            }
            final List<JustWatchClient.Title> found = result;
            final Exception failure = error;
            main.post(() -> {
                if (sequence != searchSeq) {
                    return;
                }
                onTheatersFinished(found, failure, usedCountry);
            });
        });
    }

    private void onTheatersFinished(List<JustWatchClient.Title> results, Exception error, String usedCountry) {
        searchLoading = false;
        if (error != null || results == null) {
            List<JustWatchClient.Title> saved = SearchCache.loadInTheaters(this, usedCountry);
            if (saved != null && !saved.isEmpty()) {
                lastResults = saved;
                lastCountry = usedCountry;
                resultsSummary.setVisibility(View.VISIBLE);
                resultsSummary.setText(saved.size() + (saved.size() == 1 ? " movie" : " movies")
                        + " in theaters in " + regionPhraseFor(usedCountry) + " \u00B7 Saved data");
                renderResults(saved, usedCountry);
                addSavedBanner();
                return;
            }
            resultsSummary.setVisibility(View.VISIBLE);
            resultsSummary.setText("Couldn't load movies in theaters");
            renderError();
            return;
        }
        String where = regionPhraseFor(usedCountry);
        resultsSummary.setVisibility(View.VISIBLE);
        if (results.isEmpty()) {
            resultsSummary.setText("No movies in theaters in " + where + " right now");
        } else {
            resultsSummary.setText(results.size() + (results.size() == 1 ? " movie" : " movies")
                    + " in theaters in " + where);
        }
        lastResults = results;
        lastCountry = usedCountry;
        renderResults(results, usedCountry);
    }

    private void startPlexSearch(String query, final int sequence) {
        plexResults = null;
        plexError = "";
        plexLoading = plexPane != null && plexPane.isConnected();
        if (!plexLoading) {
            return;
        }
        plexPane.searchLibrary(query, (items, error) -> {
            if (sequence != searchSeq) {
                return;
            }
            plexLoading = false;
            plexResults = items;
            plexError = error == null ? "" : error;
            if (!searchLoading && activeTab == TAB_SEARCH && !showingDetail
                    && query.equals(currentQuery)) {
                if (lastResults != null) {
                    renderResults(lastResults, lastCountry);
                } else {
                    renderError();
                }
            }
        });
    }

    private void showLoading() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(0, dp(22), 0, dp(22));

        ProgressBar progress = new ProgressBar(this);
        progress.setIndeterminate(true);
        if (progress.getIndeterminateDrawable() != null) {
            progress.getIndeterminateDrawable().setColorFilter(Ui.ACCENT, PorterDuff.Mode.SRC_IN);
        }
        box.addView(progress, new LinearLayout.LayoutParams(dp(24), dp(24)));

        TextView text = tv("Looking up availability\u2026", 13, Ui.MUTED, false);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        textParams.leftMargin = dp(12);
        box.addView(text, textParams);
        resultsContainer.addView(box, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void onSearchFinished(String query, List<JustWatchClient.Title> results, Exception error,
                                  boolean remember, String usedCountry, String usedType) {
        searchLoading = false;
        if (error != null || results == null) {
            List<JustWatchClient.Title> saved = SearchCache.loadSearch(this, usedCountry, usedType, query);
            if (saved != null && !saved.isEmpty()) {
                lastResults = saved;
                lastCountry = usedCountry;
                resultsSummary.setVisibility(View.VISIBLE);
                resultsSummary.setText(saved.size() + (saved.size() == 1 ? " result" : " results")
                        + " for \u201C" + query + "\u201D \u00B7 Saved data");
                renderResults(saved, usedCountry);
                addSavedBanner();
                return;
            }
            resultsSummary.setVisibility(View.VISIBLE);
            resultsSummary.setText("Search failed");
            renderError();
            return;
        }

        if (remember && !results.isEmpty()) {
            addRecent(query);
            updateRecentChips();
        }

        String where = regionPhraseFor(usedCountry);
        resultsSummary.setVisibility(View.VISIBLE);
        if (results.isEmpty()) {
            resultsSummary.setText("No results for \u201C" + query + "\u201D in " + where);
        } else if ("CINEMA".equals(typeFilter)) {
            String count = results.size() + (results.size() == 1 ? " movie" : " movies");
            resultsSummary.setText(count + " in theaters for \u201C" + query + "\u201D in " + where);
        } else {
            String count = results.size() + (results.size() == 1 ? " result" : " results");
            resultsSummary.setText(count + " for \u201C" + query + "\u201D in " + where);
        }
        lastResults = results;
        lastCountry = usedCountry;
        renderResults(results, usedCountry);
    }

    private void renderError() {
        lastResults = null;
        resultsContainer.removeAllViews();
        if (!currentQuery.isEmpty()) {
            addPlexSection(resultsContainer);
        }
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.card());
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        card.addView(tv("Couldn't load results", 16, Ui.TEXT, true),
                new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView body = tv("Check your internet connection and try again. The availability service may be busy.",
                13, Ui.MUTED, false);
        body.setLineSpacing(0, 1.15f);
        add(card, body, MATCH, WRAP, 0, 6, 0, 0);

        TextView retry = Ui.button(this, "Try again", 12, Ui.BTN_PRIMARY);
        retry.setOnClickListener(v -> {
            if ("CINEMA".equals(typeFilter) && currentQuery.isEmpty()) {
                loadTheaters();
            } else if (!currentQuery.isEmpty()) {
                performSearch(currentQuery, false);
            }
        });
        add(card, retry, WRAP, dp(Ui.BTN_HEIGHT), 0, 14, 0, 0);
        resultsContainer.addView(card, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    /** Notice shown above saved results when the phone has no network. */
    private LinearLayout savedNotice() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.rounded(Ui.R_CARD, Ui.withAlpha(Ui.TEXT, 0.10f), 0, 0));
        box.setPadding(dp(13), dp(11), dp(13), dp(11));
        TextView text = tv("Offline \u00B7 Saved data from your last visit. Connect to the internet to update it.",
                12.5f, Ui.MUTED, false);
        text.setLineSpacing(0, 1.15f);
        box.addView(text, new LinearLayout.LayoutParams(MATCH, WRAP));
        return box;
    }

    /** Puts the saved-data notice at the top of the result list. */
    private void addSavedBanner() {
        if (resultsContainer == null || resultsContainer.getChildCount() == 0) {
            return;
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.bottomMargin = dp(12);
        resultsContainer.addView(savedNotice(), 0, params);
    }

    private void renderResults(List<JustWatchClient.Title> results, String usedCountry) {
        resultsContainer.removeAllViews();
        if (!myServices.isEmpty()) {
            TextView note = tv("Showing only your services: " + myServicesNames()
                            + ". Movies in theaters still show. Change this on the Services tab.",
                    12, Ui.MUTED, false);
            note.setLineSpacing(0, 1.15f);
            add(resultsContainer, note, MATCH, WRAP, 0, 0, 0, 8);
        }
        if (!currentQuery.isEmpty()) {
            addPlexSection(resultsContainer);
        }
        if (results.isEmpty()) {
            if (plexLoading || (!currentQuery.isEmpty() && !filteredPlexItems().isEmpty())) {
                return;
            }
            boolean theaters = "CINEMA".equals(typeFilter) && currentQuery.isEmpty();
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(Ui.card());
            card.setPadding(dp(16), dp(16), dp(16), dp(16));
            card.addView(tv(theaters ? "Nothing in theaters right now" : "No matches",
                            16, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv(theaters
                            ? "JustWatch has no movies in theaters for this region. Try another region or check again later."
                            : "Check the spelling, try a shorter title, or choose All instead of Movies or TV shows. "
                                    + "Streaming availability also differs by region.",
                    13, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 6, 0, 0);
            resultsContainer.addView(card, new LinearLayout.LayoutParams(MATCH, WRAP));
            return;
        }

        for (JustWatchClient.Title title : results) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
            params.bottomMargin = dp(12);
            resultsContainer.addView(buildResultCard(title, usedCountry), params);
        }
    }

    private List<PlexClient.Item> filteredPlexItems() {
        List<PlexClient.Item> list = new ArrayList<>();
        if (plexResults == null) {
            return list;
        }
        for (PlexClient.Item item : plexResults) {
            if ("MOVIE".equals(typeFilter)) {
                if (!"movie".equals(item.type)) {
                    continue;
                }
            } else if ("SHOW".equals(typeFilter)) {
                if (!"show".equals(item.type) && !"episode".equals(item.type)) {
                    continue;
                }
            }
            list.add(item);
        }
        return list;
    }

    private void addPlexSection(LinearLayout parent) {
        if (plexPane == null || !plexPane.isConnected()) {
            return;
        }
        String server = plexPane.serverDisplayName();
        add(parent, Ui.eyebrow(this, "ON YOUR PLEX" + (server.isEmpty() ? "" : " \u00B7 " + server)),
                MATCH, WRAP, 0, 2, 0, 6);

        if (plexLoading) {
            add(parent, tv("Searching your Plex server\u2026", 12.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 0, 0, 8);
            return;
        }
        if (!plexError.isEmpty()) {
            add(parent, tv(plexError, 12.5f, Ui.RED, false), MATCH, WRAP, 0, 0, 0, 8);
            return;
        }
        List<PlexClient.Item> items = filteredPlexItems();
        if (items.isEmpty()) {
            add(parent, tv("No matches on your Plex server.", 12.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 0, 0, 8);
            return;
        }
        int count = Math.min(6, items.size());
        for (int i = 0; i < count; i++) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
            params.bottomMargin = dp(9);
            parent.addView(buildPlexResultRow(items.get(i)), params);
        }
        if (items.size() > count) {
            TextView more = tv("Showing " + count + " of " + items.size()
                            + " Plex matches. Open the Plex library from Services to search all.",
                    11.5f, Ui.DIM, false);
            add(parent, more, MATCH, WRAP, 0, 0, 0, 8);
        }
        add(parent, tv("Videos from your Plex server play inside this app.",
                11.5f, Ui.DIM, false), MATCH, WRAP, 0, 0, 0, 10);
    }

    private LinearLayout buildPlexResultRow(final PlexClient.Item item) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.cardRipple());
        row.setPadding(dp(10), dp(10), dp(10), dp(10));
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(v -> openPlexSearchResult(item));

        FrameLayout posterBox = new FrameLayout(this);
        posterBox.setBackground(Ui.rounded(Ui.R_CONTROL, Ui.SURFACE_2, 0, 0));
        posterBox.setClipToOutline(true);
        TextView placeholder = tv(initials(item.title), 16, 0x99FFFFFF, true);
        placeholder.setGravity(Gravity.CENTER);
        placeholder.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        posterBox.addView(placeholder, new FrameLayout.LayoutParams(MATCH, MATCH));
        ImageView poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        posterBox.addView(poster, new FrameLayout.LayoutParams(MATCH, MATCH));
        if (plexPane != null) {
            plexPane.loadItemImage(item, poster);
        }
        row.addView(posterBox, new LinearLayout.LayoutParams(dp(50), dp(74)));

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        columnParams.leftMargin = dp(12);
        row.addView(column, columnParams);

        String displayName = item.isEpisode() && !item.showTitle.isEmpty()
                ? item.showTitle : item.title;
        TextView titleView = tv(displayName, 14.5f, Ui.TEXT, true);
        int titleHeight = Ui.fitLines(titleView, 14.5f, 2, 8f);
        column.addView(titleView, new LinearLayout.LayoutParams(MATCH, titleHeight));

        if (item.isEpisode() && !item.title.isEmpty()) {
            TextView episode = tv(item.title, 12, Ui.MUTED, false);
            episode.setSingleLine(true);
            episode.setEllipsize(TextUtils.TruncateAt.END);
            add(column, episode, MATCH, WRAP, 0, 2, 0, 0);
        }
        add(column, tv(plexItemMeta(item), 11.5f, Ui.MUTED, false),
                MATCH, WRAP, 0, 3, 0, 0);

        boolean playable = !item.isShow();
        TextView open = Ui.button(this, playable ? "Play" : "Episodes", 11.5f, Ui.BTN_PRIMARY);
        if (playable) {
            open.setContentDescription("Play " + displayName + " in the app player");
            open.setOnClickListener(v -> playPlexSearchResult(item));
        } else {
            open.setContentDescription("Open episodes of " + displayName);
            open.setOnClickListener(v -> openPlexSearchResult(item));
        }
        LinearLayout.LayoutParams openParams = new LinearLayout.LayoutParams(WRAP, dp(38));
        openParams.leftMargin = dp(8);
        row.addView(open, openParams);
        return row;
    }

    private void openPlexSearchResult(PlexClient.Item item) {
        openPlex();
        if (plexPane != null) {
            plexPane.openFromSearch(item);
        }
    }

    /** Plays a movie or episode from Search in the app player, without opening the Plex screen. */
    private void playPlexSearchResult(PlexClient.Item item) {
        if (plexPane == null) {
            return;
        }
        hideKeyboard();
        plexPane.playFromSearch(item);
    }

    private String plexItemMeta(PlexClient.Item item) {
        StringBuilder builder = new StringBuilder();
        if (item.isEpisode()) {
            builder.append("Episode");
            String code = item.episodeCode();
            if (!code.isEmpty()) {
                builder.append(" \u00B7 ").append(code);
            }
        } else if (item.isShow()) {
            builder.append("TV show");
            if (!item.year.isEmpty()) {
                builder.append(" \u00B7 ").append(item.year);
            }
        } else {
            builder.append("Movie");
            if (!item.year.isEmpty()) {
                builder.append(" \u00B7 ").append(item.year);
            }
        }
        String server = plexPane == null ? "" : plexPane.serverDisplayName();
        if (!server.isEmpty()) {
            builder.append(" \u00B7 From ").append(server);
        }
        return builder.toString();
    }

    private LinearLayout buildResultCard(final JustWatchClient.Title title, String usedCountry) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackground(Ui.cardRipple());
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> openDetail(title));

        FrameLayout posterBox = new FrameLayout(this);
        int posterColor = POSTER_COLORS[(title.title.hashCode() & 0x7fffffff) % POSTER_COLORS.length];
        posterBox.setBackground(Ui.rounded(Ui.R_CONTROL, posterColor, 0, 0));
        posterBox.setClipToOutline(true);

        TextView placeholder = tv(initials(title.title), 23, 0x99FFFFFF, true);
        placeholder.setGravity(Gravity.CENTER);
        placeholder.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        posterBox.addView(placeholder, new FrameLayout.LayoutParams(MATCH, MATCH));

        ImageView poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        posterBox.addView(poster, new FrameLayout.LayoutParams(MATCH, MATCH));
        card.addView(posterBox, new LinearLayout.LayoutParams(dp(86), dp(127)));
        images.load(title.posterUrl, poster);

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rightParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        rightParams.leftMargin = dp(14);
        card.addView(right, rightParams);

        TextView titleView = tv(title.title, 16, Ui.TEXT, true);
        int titleHeight = Ui.fitLines(titleView, 16, 2, 8f);
        right.addView(titleView, new LinearLayout.LayoutParams(MATCH, titleHeight));

        TextView meta = tv(metaLine(title), 12, Ui.MUTED, false);
        add(right, meta, MATCH, WRAP, 0, 4, 0, 0);

        if (!title.overview.isEmpty()) {
            TextView overview = tv(title.overview, 12.5f, Ui.MUTED, false);
            overview.setMaxLines(2);
            overview.setEllipsize(TextUtils.TruncateAt.END);
            overview.setLineSpacing(0, 1.12f);
            add(right, overview, MATCH, WRAP, 0, 6, 0, 0);
        }

        LinearLayout badges = new LinearLayout(this);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        badges.setGravity(Gravity.CENTER_VERTICAL);

        Set<String> uniqueTech = new LinkedHashSet<>();
        List<JustWatchClient.Offer> offers = visibleOffers(title);
        boolean inTheaters = false;
        List<JustWatchClient.Offer> streaming = new ArrayList<>();
        for (JustWatchClient.Offer offer : offers) {
            if (offer.isInTheaters()) {
                inTheaters = true;
            } else {
                uniqueTech.add(ServiceCatalog.brandFor(offer.service));
                streaming.add(offer);
            }
        }
        int totalServices = uniqueTech.size();

        List<TextView> badgeViews = new ArrayList<>();
        List<Integer> badgeColors = new ArrayList<>();
        if (inTheaters) {
            badgeViews.add(tv("In theaters", 10, Ui.RED, true));
            badgeColors.add(categoryColor(JustWatchClient.CAT_CINEMA));
        }
        List<JustWatchClient.Offer> summary = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JustWatchClient.Offer offer : streaming) {
            if (seen.add(ServiceCatalog.brandFor(offer.service))) {
                summary.add(offer);
                if (summary.size() == 2) {
                    break;
                }
            }
        }
        for (JustWatchClient.Offer offer : summary) {
            int color = categoryColor(offer.rank);
            badgeViews.add(tv(offer.badgeLabel(), 10, color, true));
            badgeColors.add(color);
        }
        int shown = badgeViews.size();
        for (int i = 0; i < shown; i++) {
            TextView badge = badgeViews.get(i);
            int color = badgeColors.get(i);
            badge.setMaxLines(1);
            badge.setEllipsize(TextUtils.TruncateAt.END);
            badge.setMaxWidth(dp(160));
            Ui.fit(badge, 7.5f);
            badge.setPadding(dp(7), dp(4), dp(7), dp(4));
            badge.setBackground(Ui.rounded(Ui.R_SMALL, Ui.withAlpha(color, 0.16f), 0, 0));
            LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(WRAP, WRAP);
            badgeParams.rightMargin = dp(5);
            badges.addView(badge, badgeParams);
        }
        if (badgeViews.isEmpty()) {
            String label = title.offers.isEmpty()
                    ? "Not streaming in " + usedCountry
                    : "Not on your services";
            TextView none = tv(label, 10, Ui.MUTED, true);
            none.setMaxLines(1);
            none.setEllipsize(TextUtils.TruncateAt.END);
            Ui.fit(none, 7.5f);
            none.setPadding(dp(8), dp(4), dp(8), dp(4));
            none.setBackground(Ui.rounded(Ui.R_SMALL, Ui.SURFACE_2, 0, 0));
            badges.addView(none, new LinearLayout.LayoutParams(WRAP, WRAP));
        } else if (totalServices > summary.size()) {
            TextView more = tv("+" + (totalServices - summary.size()), 10, Ui.DIM, true);
            badges.addView(more, new LinearLayout.LayoutParams(WRAP, WRAP));
        }
        add(right, badges, MATCH, WRAP, 0, 9, 0, 0);

        return card;
    }

    private String metaLine(JustWatchClient.Title title) {
        StringBuilder builder = new StringBuilder();
        if (title.year > 0) {
            builder.append(title.year).append(" \u00B7 ");
        }
        builder.append(title.isShow() ? "TV show" : "Movie");
        if (!title.isShow() && title.runtime > 0) {
            builder.append(" \u00B7 ").append(formatRuntime(title.runtime));
        }
        return builder.toString();
    }

    private static String formatRuntime(int minutes) {
        if (minutes < 60) {
            return minutes + "m";
        }
        int hours = minutes / 60;
        int rest = minutes % 60;
        return rest == 0 ? hours + "h" : hours + "h " + rest + "m";
    }

    private static String initials(String title) {
        String[] words = title.trim().split("\\s+");
        StringBuilder builder = new StringBuilder();
        for (String word : words) {
            String cleaned = word.replaceAll("[^\\p{L}\\p{N}]", "");
            if (cleaned.isEmpty()) {
                continue;
            }
            builder.append(Character.toUpperCase(cleaned.charAt(0)));
            if (builder.length() == 2) {
                break;
            }
        }
        if (builder.length() == 0) {
            return "?";
        }
        if (builder.length() == 1 && words.length > 0) {
            String first = words[0].replaceAll("[^\\p{L}\\p{N}]", "");
            if (first.length() >= 2) {
                builder.append(Character.toUpperCase(first.charAt(1)));
            }
        }
        return builder.toString();
    }

    private void renderDiscover() {
        lastResults = null;
        plexResults = null;
        plexLoading = false;
        plexError = "";
        resultsSummary.setVisibility(View.GONE);
        resultsContainer.removeAllViews();

        renderDiscoverRows();

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.card());
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        card.addView(Ui.eyebrow(this, "HOW IT WORKS"), new LinearLayout.LayoutParams(MATCH, WRAP));
        addStep(card, "1", "Search a title", "Type the name of a movie or show.");
        addStep(card, "2", "Compare options", "See which services have it, and the price.");
        addStep(card, "3", "Watch where it fits", "Plex items play in this app. Other services open in their official app or site.");
        resultsContainer.addView(card, new LinearLayout.LayoutParams(MATCH, WRAP));

        add(resultsContainer, Ui.eyebrow(this, "TRY A SEARCH"), MATCH, WRAP, 2, 20, 0, 0);

        HorizontalScrollView scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, 0);

        String[] suggestions = {"The Matrix", "Severance", "Dune", "The Bear", "Sinners", "Andor"};
        for (final String suggestion : suggestions) {
            TextView chip = Ui.button(this, suggestion, 12, Ui.BTN_SECONDARY);
            chip.setOnClickListener(v -> {
                searchInput.setText(suggestion);
                searchInput.setSelection(suggestion.length());
                startSearchFromInput();
            });
            LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(WRAP, dp(Ui.CHIP_HEIGHT));
            chipParams.rightMargin = dp(8);
            row.addView(chip, chipParams);
        }
        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        resultsContainer.addView(scroller, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    /** Drops the saved discovery rows and loads them again for the current region. */
    private void reloadDiscover() {
        discoverCountry = "";
        renderDiscover();
    }

    /** Popular movies and TV shows for the current region, from JustWatch. */
    private void renderDiscoverRows() {
        if (!country.equals(discoverCountry)) {
            // First load, a new region, or Refresh: drop old rows and start a fresh lookup.
            discoverSeq++;
            discoverLoading = false;
            discoverMovies = null;
            discoverShows = null;
            discoverSaved = false;
            discoverError = "";
            loadDiscover();
        }
        boolean haveMovies = discoverMovies != null && !discoverMovies.isEmpty();
        boolean haveShows = discoverShows != null && !discoverShows.isEmpty();
        if (haveMovies || haveShows) {
            if (discoverSaved) {
                add(resultsContainer, savedNotice(), MATCH, WRAP, 0, 6, 0, 0);
            }
            TextView note = tv("Popular on JustWatch in " + regionPhrase()
                    + ". Tap a poster for details and where to watch it.", 12, Ui.MUTED, false);
            note.setLineSpacing(0, 1.15f);
            add(resultsContainer, note, MATCH, WRAP, 0, 4, 0, 0);
            String region = regionPhrase().toUpperCase(Locale.US);
            addDiscoverRow("POPULAR MOVIES \u00B7 " + region, discoverMovies);
            addDiscoverRow("POPULAR TV SHOWS \u00B7 " + region, discoverShows);
            return;
        }
        if (discoverLoading) {
            add(resultsContainer, tv("Loading popular titles in " + regionPhrase() + "\u2026",
                    12.5f, Ui.MUTED, false), MATCH, WRAP, 0, 18, 0, 0);
            return;
        }
        if (!discoverError.isEmpty()) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(Ui.card());
            card.setPadding(dp(16), dp(16), dp(16), dp(16));
            card.addView(tv("Couldn't load popular titles", 15, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView body = tv(discoverError, 12.5f, Ui.MUTED, false);
            body.setLineSpacing(0, 1.15f);
            add(card, body, MATCH, WRAP, 0, 5, 0, 0);
            TextView retry = Ui.button(this, "Try again", 12, Ui.BTN_SECONDARY);
            retry.setOnClickListener(v -> reloadDiscover());
            add(card, retry, WRAP, dp(Ui.BTN_HEIGHT), 0, 10, 0, 0);
            add(resultsContainer, card, MATCH, WRAP, 0, 14, 0, 0);
        }
    }

    private void loadDiscover() {
        final int sequence = ++discoverSeq;
        discoverLoading = true;
        discoverError = "";
        discoverCountry = country;
        final String usedCountry = country;
        final String usedLanguage = language;
        netPool.execute(() -> {
            List<JustWatchClient.Title> movies = null;
            List<JustWatchClient.Title> shows = null;
            try {
                movies = JustWatchClient.popular(usedCountry, usedLanguage, "MOVIE");
                if (movies != null && !movies.isEmpty()) {
                    SearchCache.savePopular(getApplicationContext(), usedCountry, "MOVIE", movies);
                }
            } catch (Exception e) {
                Log.w(TAG, "Popular movies load failed", e);
            }
            try {
                shows = JustWatchClient.popular(usedCountry, usedLanguage, "SHOW");
                if (shows != null && !shows.isEmpty()) {
                    SearchCache.savePopular(getApplicationContext(), usedCountry, "SHOW", shows);
                }
            } catch (Exception e) {
                Log.w(TAG, "Popular shows load failed", e);
            }
            final List<JustWatchClient.Title> movieList = movies;
            final List<JustWatchClient.Title> showList = shows;
            main.post(() -> {
                if (sequence != discoverSeq) {
                    return;
                }
                discoverLoading = false;
                if (movieList == null && showList == null) {
                    // No network: show the popular titles saved from the last visit.
                    List<JustWatchClient.Title> savedMovies = SearchCache.loadPopular(
                            MainActivity.this, usedCountry, "MOVIE");
                    List<JustWatchClient.Title> savedShows = SearchCache.loadPopular(
                            MainActivity.this, usedCountry, "SHOW");
                    boolean hasMovies = savedMovies != null && !savedMovies.isEmpty();
                    boolean hasShows = savedShows != null && !savedShows.isEmpty();
                    if (hasMovies || hasShows) {
                        discoverMovies = savedMovies == null ? new ArrayList<>() : savedMovies;
                        discoverShows = savedShows == null ? new ArrayList<>() : savedShows;
                        discoverSaved = true;
                        discoverError = "";
                    } else {
                        discoverMovies = null;
                        discoverShows = null;
                        discoverError = "Check your internet connection and try again.";
                    }
                } else {
                    discoverMovies = movieList == null ? new ArrayList<>() : movieList;
                    discoverShows = showList == null ? new ArrayList<>() : showList;
                    discoverSaved = false;
                    discoverError = "";
                }
                boolean onStartScreen = activeTab == TAB_SEARCH && !showingDetail
                        && currentQuery.isEmpty() && !"WATCHLIST".equals(typeFilter)
                        && !"CINEMA".equals(typeFilter) && normalizedInput().isEmpty();
                if (onStartScreen) {
                    renderDiscover();
                }
            });
        });
    }

    private void addDiscoverRow(String label, List<JustWatchClient.Title> titles) {
        if (titles == null || titles.isEmpty()) {
            return;
        }
        add(resultsContainer, Ui.eyebrow(this, label), MATCH, WRAP, 0, 18, 0, 0);
        HorizontalScrollView scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(10), 0, 0);
        for (final JustWatchClient.Title title : titles) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(112), WRAP);
            params.rightMargin = dp(10);
            row.addView(buildDiscoverCard(title), params);
        }
        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        resultsContainer.addView(scroller, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private LinearLayout buildDiscoverCard(final JustWatchClient.Title title) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        card.setFocusable(true);
        card.setContentDescription(title.title + (title.year > 0 ? ", " + title.year : ""));
        card.setOnClickListener(v -> openDetail(title));

        FrameLayout posterBox = new FrameLayout(this);
        int posterColor = POSTER_COLORS[(title.title.hashCode() & 0x7fffffff) % POSTER_COLORS.length];
        posterBox.setBackground(Ui.rounded(Ui.R_CONTROL, posterColor, 0, 0));
        posterBox.setClipToOutline(true);
        TextView placeholder = tv(initials(title.title), 23, 0x99FFFFFF, true);
        placeholder.setGravity(Gravity.CENTER);
        placeholder.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        posterBox.addView(placeholder, new FrameLayout.LayoutParams(MATCH, MATCH));
        ImageView poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        posterBox.addView(poster, new FrameLayout.LayoutParams(MATCH, MATCH));
        images.load(title.posterUrl, poster);
        card.addView(posterBox, new LinearLayout.LayoutParams(dp(112), dp(168)));

        TextView name = tv(title.title, 12, Ui.TEXT, true);
        name.setLineSpacing(0, 1.08f);
        int nameHeight = Ui.fitLines(name, 12, 2, 7f);
        add(card, name, MATCH, nameHeight, 0, 7, 0, 0);
        if (title.year > 0) {
            add(card, tv(String.valueOf(title.year), 11, Ui.MUTED, false), MATCH, WRAP, 0, 2, 0, 0);
        }
        return card;
    }

    private void addStep(LinearLayout parent, String number, String title, String body) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        TextView badge = tv(number, 12, Ui.ON_ACCENT, true);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(Ui.rounded(13, Ui.ACCENT, 0, 0));
        row.addView(badge, new LinearLayout.LayoutParams(dp(26), dp(26)));

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        columnParams.leftMargin = dp(12);
        row.addView(column, columnParams);

        column.addView(tv(title, 14, Ui.TEXT, true), new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView bodyView = tv(body, 12.5f, Ui.MUTED, false);
        bodyView.setLineSpacing(0, 1.12f);
        add(column, bodyView, MATCH, WRAP, 0, 3, 0, 0);
        add(parent, row, MATCH, WRAP, 0, 14, 0, 0);
    }

    // ---------------------------------------------------------------------
    // Recent searches
    // ---------------------------------------------------------------------

    private List<String> getRecent() {
        List<String> recent = new ArrayList<>();
        String raw = prefs.getString(PREF_RECENT, "");
        if (raw.isEmpty()) {
            return recent;
        }
        for (String item : raw.split("\n")) {
            String value = item.trim();
            if (!value.isEmpty()) {
                recent.add(value);
            }
        }
        return recent;
    }

    private void removeRecent(String query) {
        List<String> recent = getRecent();
        for (int i = recent.size() - 1; i >= 0; i--) {
            if (recent.get(i).equalsIgnoreCase(query)) {
                recent.remove(i);
            }
        }
        prefs.edit().putString(PREF_RECENT, TextUtils.join("\n", recent)).apply();
        updateRecentChips();
    }

    private void addRecent(String query) {
        List<String> recent = getRecent();
        for (int i = recent.size() - 1; i >= 0; i--) {
            if (recent.get(i).equalsIgnoreCase(query)) {
                recent.remove(i);
            }
        }
        recent.add(0, query);
        while (recent.size() > 6) {
            recent.remove(recent.size() - 1);
        }
        prefs.edit().putString(PREF_RECENT, TextUtils.join("\n", recent)).apply();
    }

    private void updateRecentChips() {
        if (recentContainer == null) {
            return;
        }
        recentContainer.removeAllViews();
        List<String> recent = getRecent();
        if (recent.isEmpty()) {
            recentContainer.setVisibility(View.GONE);
            return;
        }
        recentContainer.setVisibility(View.VISIBLE);

        recentContainer.addView(Ui.eyebrow(this, "RECENT SEARCHES"),
                new LinearLayout.LayoutParams(MATCH, WRAP));

        HorizontalScrollView scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, 0);

        for (String item : recent) {
            final String query = item;
            // One button holds both the search words and the x, so the x is not in its own box.
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackground(Ui.rounded(Ui.R_PILL, Ui.SURFACE_2, 0, 0));
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setContentDescription(query);
            chip.setOnClickListener(v -> {
                searchInput.setText(query);
                searchInput.setSelection(query.length());
                startSearchFromInput();
            });

            TextView words = Ui.text(this, query, 12.5f, Ui.TEXT, true);
            words.setMaxLines(1);
            words.setEllipsize(TextUtils.TruncateAt.END);
            Ui.fit(words, 9f);
            words.setMaxWidth(dp(160));
            words.setPadding(dp(14), 0, dp(6), 0);
            words.setGravity(Gravity.CENTER_VERTICAL);
            words.setDuplicateParentStateEnabled(true);
            chip.addView(words, new LinearLayout.LayoutParams(WRAP, MATCH));

            TextView remove = Ui.text(this, "\u00D7", 15, Ui.MUTED, true);
            remove.setGravity(Gravity.CENTER);
            remove.setPadding(dp(6), 0, dp(12), 0);
            remove.setContentDescription("Remove recent search " + query);
            remove.setOnClickListener(v -> removeRecent(query));
            chip.addView(remove, new LinearLayout.LayoutParams(WRAP, MATCH));

            LinearLayout.LayoutParams entryParams = new LinearLayout.LayoutParams(WRAP, dp(Ui.CHIP_HEIGHT));
            entryParams.rightMargin = dp(8);
            row.addView(chip, entryParams);
        }
        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        recentContainer.addView(scroller, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    // ---------------------------------------------------------------------
    // My services filter
    // ---------------------------------------------------------------------

    private void loadMyServices() {
        myServices.clear();
        String raw = prefs.getString(PREF_SERVICES, "");
        for (String key : raw.split(",")) {
            String trimmed = key.trim();
            if (!trimmed.isEmpty()) {
                myServices.add(trimmed);
            }
        }
    }

    private void saveMyServices() {
        StringBuilder raw = new StringBuilder();
        for (String key : myServices) {
            if (raw.length() > 0) {
                raw.append(',');
            }
            raw.append(key);
        }
        prefs.edit().putString(PREF_SERVICES, raw.toString()).apply();
    }

    private boolean isMyService(String tech, String name) {
        return myServices.isEmpty() || myServices.contains(ServiceCatalog.keyFor(tech, name));
    }

    private List<JustWatchClient.Offer> visibleOffers(JustWatchClient.Title title) {
        List<JustWatchClient.Offer> list = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JustWatchClient.Offer offer : title.offers) {
            if (!offer.isInTheaters() && !isMyService(offer.tech, offer.service)) {
                continue;
            }
            // Merge channel add-ons (for example Apple TV on Amazon) with the direct service.
            String key = ServiceCatalog.brandFor(offer.service) + "|" + offer.rank;
            if (seen.add(key)) {
                list.add(offer);
            }
        }
        return list;
    }

    private String myServicesNames() {
        StringBuilder names = new StringBuilder();
        for (String key : myServices) {
            if (names.length() > 0) {
                names.append(", ");
            }
            names.append(ServiceCatalog.nameForKey(key));
        }
        return names.toString();
    }

    private void toggleMyService(String key) {
        if (!myServices.remove(key)) {
            myServices.add(key);
        }
        saveMyServices();
        final int scrollY = servicesScroll != null ? servicesScroll.getScrollY() : 0;
        renderServices();
        if (servicesScroll != null) {
            servicesScroll.post(() -> servicesScroll.scrollTo(0, scrollY));
        }
    }

    // ---------------------------------------------------------------------
    // Title details
    // ---------------------------------------------------------------------

    private void openDetail(final JustWatchClient.Title title) {
        showingDetail = true;
        final int mySeq = ++detailSeq;
        hideKeyboard();
        detailHost.removeAllViews();

        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setBackgroundColor(Ui.BG);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(12), dp(6), dp(18), dp(4));

        TextView back = Ui.button(this, "\u2190  Back", 12, Ui.BTN_SECONDARY);
        back.setContentDescription("Back to results");
        back.setOnClickListener(v -> closeDetail());
        topBar.addView(back, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));

        // Share sits at the right end of the top bar.
        topBar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView share = Ui.button(this, "Share", 12, Ui.BTN_SECONDARY);
        share.setContentDescription("Share " + title.title);
        share.setOnClickListener(v -> shareTitle(title));
        topBar.addView(share, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));

        wrapper.addView(topBar, new LinearLayout.LayoutParams(MATCH, WRAP));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new FrameLayout.LayoutParams(MATCH, WRAP));
        wrapper.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        if (!title.backdropUrl.isEmpty()) {
            FrameLayout hero = new FrameLayout(this);
            hero.setBackgroundColor(Ui.SURFACE);
            ImageView backdrop = new ImageView(this);
            backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
            backdrop.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            hero.addView(backdrop, new FrameLayout.LayoutParams(MATCH, MATCH));
            images.load(title.backdropUrl, backdrop);

            View fade = new View(this);
            fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Ui.withAlpha(Ui.BG, 0f), Ui.BG}));
            FrameLayout.LayoutParams fadeParams = new FrameLayout.LayoutParams(MATCH, dp(110));
            fadeParams.gravity = Gravity.BOTTOM;
            hero.addView(fade, fadeParams);
            content.addView(hero, new LinearLayout.LayoutParams(MATCH, dp(200)));
        }

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(title.backdropUrl.isEmpty() ? 6 : 6), dp(20), dp(28));
        content.addView(body, new LinearLayout.LayoutParams(MATCH, WRAP));

        body.addView(Ui.eyebrow(this, title.isShow() ? "TV SHOW" : "MOVIE"),
                new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView titleView = tv(title.title, 28, Ui.TEXT, true);
        titleView.setLetterSpacing(-0.02f);
        add(body, titleView, MATCH, WRAP, 0, 4, 0, 0);

        TextView meta = tv(metaLine(title), 13, Ui.MUTED, false);
        add(body, meta, MATCH, WRAP, 0, 6, 0, 0);

        final boolean onWatchList = Favorites.isOnWatchList(prefs, title);
        TextView watchButton = Ui.button(this,
                onWatchList ? "\u2605 In Watch list" : "\u2606 Add to Watch list",
                12, onWatchList ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        watchButton.setContentDescription(onWatchList
                ? "Remove from your Watch list" : "Add to your Watch list");
        watchButton.setOnClickListener(v -> {
            Favorites.toggleWatchTitle(prefs, title);
            WidgetProvider.refresh(this);
            if (watchListPane != null) {
                watchListPane.notifyChanged();
            }
            openDetail(title);
        });
        add(body, watchButton, WRAP, dp(38), 0, 10, 0, 0);

        final boolean favorite = Favorites.isFavoriteTitle(prefs, title);
        TextView favoriteButton = Ui.button(this,
                favorite ? "\u2605 In favorites" : "\u2606 Add to favorites",
                12, favorite ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        favoriteButton.setContentDescription(favorite
                ? "Remove from your favorite movies and shows"
                : "Add to your favorite movies and shows");
        favoriteButton.setOnClickListener(v -> {
            Favorites.toggleFavoriteTitle(prefs, title);
            if (favoritesPane != null) {
                favoritesPane.notifyFavoritesChanged();
            }
            openDetail(title);
        });
        add(body, favoriteButton, WRAP, dp(38), 0, 9, 0, 0);

        // Movies can be marked as watched. They then show in History on the Favorites tab.
        if (!title.isShow()) {
            final History.Entry watchedEntry = History.fromTitle(title);
            final boolean watched = History.isWatched(prefs, watchedEntry);
            TextView watchedButton = Ui.button(this,
                    watched ? "\u2713 Watched" : "Mark as watched",
                    12, watched ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
            watchedButton.setContentDescription(watched
                    ? "Watched. Tap to remove " + title.title + " from your watched history."
                    : "Mark " + title.title + " as watched and add it to your history.");
            watchedButton.setOnClickListener(v -> {
                if (History.isWatched(prefs, watchedEntry)) {
                    History.remove(prefs, watchedEntry.key());
                    Toast.makeText(this, "Removed from watched history.", Toast.LENGTH_SHORT).show();
                } else {
                    History.markWatched(prefs, watchedEntry);
                    Toast.makeText(this,
                            "Marked as watched. It is in History on the Favorites tab.",
                            Toast.LENGTH_SHORT).show();
                }
                if (favoritesPane != null) {
                    favoritesPane.notifyFavoritesChanged();
                }
                openDetail(title);
            });
            add(body, watchedButton, WRAP, dp(38), 0, 9, 0, 0);
        }

        // TV shows track the next episode to watch, with episode dates from TVmaze.
        if (title.isShow()) {
            final LinearLayout episodeBox = new LinearLayout(this);
            episodeBox.setOrientation(LinearLayout.VERTICAL);
            add(body, episodeBox, MATCH, WRAP, 0, 0, 0, 0);
            loadShowEpisodes(title, episodeBox, mySeq);
        }

        if (!title.overview.isEmpty()) {
            TextView overview = tv(title.overview, 14.5f, Ui.MUTED, false);
            overview.setLineSpacing(0, 1.2f);
            add(body, overview, MATCH, WRAP, 0, 12, 0, 0);
        }

        View divider = new View(this);
        divider.setBackgroundColor(Ui.OUTLINE);
        add(body, divider, MATCH, dp(1), 0, 20, 0, 0);

        add(body, tv("Where to watch", 19, Ui.TEXT, true), MATCH, WRAP, 0, 20, 0, 0);
        List<JustWatchClient.Offer> offers = visibleOffers(title);
        String explainText = myServices.isEmpty()
                ? "Streaming and theater options in " + regionPhrase()
                        + ". Buttons open the official app or website."
                : "Showing only your services in " + regionPhrase()
                        + ". Movies in theaters also show. Buttons open the official app or website.";
        TextView explain = tv(explainText, 12.5f, Ui.MUTED, false);
        explain.setLineSpacing(0, 1.15f);
        add(body, explain, MATCH, WRAP, 0, 4, 0, 0);

        if (title.offers.isEmpty()) {
            LinearLayout notice = new LinearLayout(this);
            notice.setOrientation(LinearLayout.VERTICAL);
            notice.setBackground(Ui.card());
            notice.setPadding(dp(16), dp(16), dp(16), dp(16));
            notice.addView(tv("Not streaming or in theaters in " + regionPhrase() + " right now",
                            16, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView note = tv("Availability changes often. Open JustWatch to check for updates.",
                    13, Ui.MUTED, false);
            note.setLineSpacing(0, 1.15f);
            add(notice, note, MATCH, WRAP, 0, 5, 0, 0);

            TextView openJw = Ui.button(this, "Open JustWatch", 12.5f, Ui.BTN_PRIMARY);
            openJw.setOnClickListener(v -> openExternal(title.justWatchUrl, "Could not open JustWatch."));
            add(notice, openJw, MATCH, dp(Ui.BTN_HEIGHT), 0, 12, 0, 0);
            add(body, notice, MATCH, WRAP, 0, 14, 0, 0);
        } else if (offers.isEmpty()) {
            LinearLayout notice = new LinearLayout(this);
            notice.setOrientation(LinearLayout.VERTICAL);
            notice.setBackground(Ui.card());
            notice.setPadding(dp(16), dp(16), dp(16), dp(16));
            notice.addView(tv("Not on your services", 16, Ui.TEXT, true),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            TextView note = tv("This title is not on the services you selected. "
                            + "Change your services on the Services tab.",
                    13, Ui.MUTED, false);
            note.setLineSpacing(0, 1.15f);
            add(notice, note, MATCH, WRAP, 0, 5, 0, 0);

            TextView showAll = Ui.button(this, "Show all services", 12.5f, Ui.BTN_PRIMARY);
            showAll.setOnClickListener(v -> {
                myServices.clear();
                saveMyServices();
                openDetail(title);
            });
            add(notice, showAll, MATCH, dp(Ui.BTN_HEIGHT), 0, 12, 0, 0);
            add(body, notice, MATCH, WRAP, 0, 14, 0, 0);
        } else {
            int[] ranks = {
                    JustWatchClient.CAT_CINEMA, JustWatchClient.CAT_FREE, JustWatchClient.CAT_SUB,
                    JustWatchClient.CAT_RENT, JustWatchClient.CAT_BUY
            };
            for (int rank : ranks) {
                List<JustWatchClient.Offer> group = new ArrayList<>();
                for (JustWatchClient.Offer offer : offers) {
                    if (offer.rank == rank) {
                        group.add(offer);
                    }
                }
                if (group.isEmpty()) {
                    continue;
                }
                if (rank == JustWatchClient.CAT_CINEMA) {
                    final List<Favorites.Theater> favoriteTheaters = Favorites.loadTheaters(prefs);
                    if (!favoriteTheaters.isEmpty()) {
                        Collections.sort(group, new Comparator<JustWatchClient.Offer>() {
                            @Override
                            public int compare(JustWatchClient.Offer a, JustWatchClient.Offer b) {
                                boolean aFav = isFavoriteTheater(favoriteTheaters, a);
                                boolean bFav = isFavoriteTheater(favoriteTheaters, b);
                                if (aFav != bFav) {
                                    return aFav ? -1 : 1;
                                }
                                return a.service.compareToIgnoreCase(b.service);
                            }
                        });
                    }
                }

                int color = categoryColor(rank);
                LinearLayout sectionHeader = new LinearLayout(this);
                sectionHeader.setOrientation(LinearLayout.HORIZONTAL);
                sectionHeader.setGravity(Gravity.CENTER_VERTICAL);

                View dot = new View(this);
                GradientDrawable dotBackground = new GradientDrawable();
                dotBackground.setShape(GradientDrawable.OVAL);
                dotBackground.setColor(color);
                dot.setBackground(dotBackground);
                LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(8), dp(8));
                dotParams.rightMargin = dp(7);
                sectionHeader.addView(dot, dotParams);
                sectionHeader.addView(tv(sectionTitle(rank), 13, color, true),
                        new LinearLayout.LayoutParams(WRAP, WRAP));
                add(body, sectionHeader, MATCH, WRAP, 0, 16, 0, 0);

                for (JustWatchClient.Offer offer : group) {
                    add(body, buildOfferRow(offer), MATCH, WRAP, 0, 8, 0, 0);
                }
            }

            TextView more = Ui.button(this, "More options on JustWatch", 12.5f, Ui.BTN_SECONDARY);
            more.setOnClickListener(v -> openExternal(title.justWatchUrl, "Could not open JustWatch."));
            add(body, more, MATCH, dp(Ui.BTN_HEIGHT), 0, 20, 0, 0);
        }

        boolean hasCinemaOffer = false;
        for (JustWatchClient.Offer offer : offers) {
            if (offer.isInTheaters()) {
                hasCinemaOffer = true;
                break;
            }
        }
        if (!title.isShow() && !hasCinemaOffer) {
            add(body, buildShowtimeFallback(title), MATCH, WRAP, 0, 20, 0, 0);
        }

        if (!title.isShow()) {
            List<Favorites.Theater> linkedTheaters = new ArrayList<>();
            for (Favorites.Theater theater : Favorites.loadTheaters(prefs)) {
                if (!theater.url.isEmpty()) {
                    linkedTheaters.add(theater);
                }
            }
            if (!linkedTheaters.isEmpty()) {
                add(body, buildYourTheaters(linkedTheaters), MATCH, WRAP, 0, 20, 0, 0);
            }
        }

        // More like this: JustWatch similar titles, loaded after the main screen shows.
        final LinearLayout similarBox = new LinearLayout(this);
        similarBox.setOrientation(LinearLayout.VERTICAL);
        add(body, similarBox, MATCH, WRAP, 0, 0, 0, 0);
        try {
            netPool.execute(() -> {
                List<JustWatchClient.Title> more = null;
                boolean failed = false;
                try {
                    more = JustWatchClient.similar(title.title, title.type, country, language, 8);
                } catch (Exception e) {
                    failed = true;
                }
                final List<JustWatchClient.Title> found = more;
                final boolean error = failed;
                main.post(() -> {
                    if (mySeq != detailSeq || !showingDetail || error || found == null) {
                        return;
                    }
                    renderSimilar(similarBox, title, found);
                });
            });
        } catch (Exception ignored) {
            // The title screen still works without suggestions.
        }

        TextView footnote = tv("Availability data from JustWatch. Some links may be affiliate links.",
                11, Ui.DIM, false);
        footnote.setGravity(Gravity.CENTER);
        footnote.setLineSpacing(0, 1.18f);
        add(body, footnote, MATCH, WRAP, 0, 12, 0, 0);

        detailHost.addView(wrapper, new FrameLayout.LayoutParams(MATCH, MATCH));
        detailHost.setVisibility(View.VISIBLE);
        detailHost.bringToFront();
        // Hide the screen underneath from drawing and from screen readers.
        searchScreen.setVisibility(View.INVISIBLE);
        sportsScreen.setVisibility(View.INVISIBLE);
        favoritesScreen.setVisibility(View.INVISIBLE);
        plexScreen.setVisibility(View.INVISIBLE);
        servicesScreen.setVisibility(View.INVISIBLE);
    }

    /** Loads TVmaze episodes for a show title screen in the background. */
    private void loadShowEpisodes(final JustWatchClient.Title title, final LinearLayout box, final int mySeq) {
        if (title.id == null || title.id.isEmpty()) {
            return;
        }
        try {
            netPool.execute(() -> {
                List<TvMaze.Episode> episodes = null;
                boolean failed = false;
                try {
                    TvMaze.Show show = TvMaze.findShow(prefs, title.title, title.year);
                    episodes = TvMaze.episodes(prefs, show.id);
                } catch (Exception e) {
                    failed = true;
                }
                final List<TvMaze.Episode> found = episodes;
                final boolean error = failed;
                main.post(() -> {
                    if (mySeq != detailSeq || !showingDetail || error
                            || found == null || found.isEmpty()) {
                        return;
                    }
                    renderShowEpisodes(title, box, found);
                });
            });
        } catch (Exception ignored) {
            // The title screen still works without episode tracking.
        }
    }

    /** Adds Next up and Mark as watched for the show on a title screen. */
    private void renderShowEpisodes(final JustWatchClient.Title title, final LinearLayout box,
                                    final List<TvMaze.Episode> episodes) {
        box.removeAllViews();
        int lastSeason = -1;
        int lastNumber = -1;
        boolean hasWatched = false;
        for (History.Entry entry : History.load(prefs)) {
            if (entry == null || !entry.isEpisode() || entry.isPlex()) {
                continue;
            }
            boolean sameShow = (entry.id != null && !entry.id.isEmpty() && entry.id.equals(title.id))
                    || (entry.show != null && entry.show.equalsIgnoreCase(title.title));
            if (!sameShow) {
                continue;
            }
            if (!hasWatched || entry.season > lastSeason
                    || (entry.season == lastSeason && entry.episode > lastNumber)) {
                lastSeason = entry.season;
                lastNumber = entry.episode;
                hasWatched = true;
            }
        }
        add(box, Ui.eyebrow(this, "YOUR EPISODES"), MATCH, WRAP, 0, 14, 0, 0);
        final TvMaze.Episode next = TvMaze.nextEpisode(episodes, lastSeason, lastNumber, hasWatched);
        if (next == null) {
            TextView done = tv("All caught up. Every episode of " + title.title
                            + " is in your watched history.", 12.5f, Ui.MUTED, false);
            done.setLineSpacing(0, 1.15f);
            add(box, done, MATCH, WRAP, 0, 6, 0, 0);
            return;
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.card());
        card.setPadding(dp(14), dp(12), dp(14), dp(12));

        String nextLine = "Next up: " + next.code()
                + (next.title == null || next.title.isEmpty() ? "" : " \u00B7 " + next.title);
        TextView nextView = tv(nextLine, 14.5f, Ui.TEXT, true);
        nextView.setLineSpacing(0, 1.12f);
        card.addView(nextView, new LinearLayout.LayoutParams(MATCH, WRAP));
        if (hasWatched) {
            add(card, tv(String.format(Locale.US, "Last watched: S%02dE%02d",
                            Math.max(lastSeason, 0), Math.max(lastNumber, 0)),
                    11.5f, Ui.MUTED, false), MATCH, WRAP, 0, 3, 0, 0);
        }
        if (next.airdate != null && !next.airdate.isEmpty()) {
            add(card, tv("Air date: " + next.airdate, 11.5f, Ui.MUTED, false),
                    MATCH, WRAP, 0, 3, 0, 0);
        }
        TextView mark = Ui.button(this, "Mark " + next.code() + " as watched", 12, Ui.BTN_SECONDARY);
        mark.setContentDescription("Mark " + next.code() + " of " + title.title + " as watched");
        mark.setOnClickListener(v -> {
            History.Entry entry = History.fromEpisode(title, next);
            if (History.markWatched(prefs, entry)) {
                Toast.makeText(this, "Marked " + next.code()
                                + " as watched. It is in History on the Favorites tab.",
                        Toast.LENGTH_SHORT).show();
            }
            WidgetProvider.refresh(this);
            if (favoritesPane != null) {
                favoritesPane.notifyFavoritesChanged();
            }
            openDetail(title);
        });
        add(card, mark, WRAP, dp(36), 0, 10, 0, 0);
        add(box, card, MATCH, WRAP, 0, 8, 0, 0);
    }

    /** Adds a More like this row to a title screen. */
    private void renderSimilar(LinearLayout box, JustWatchClient.Title title,
                               List<JustWatchClient.Title> found) {
        List<JustWatchClient.Title> list = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JustWatchClient.Title item : found) {
            if (item == null || item.title == null || item.title.isEmpty()) {
                continue;
            }
            if (title.id != null && !title.id.isEmpty() && title.id.equals(item.id)) {
                continue;
            }
            String key = item.id != null && !item.id.isEmpty()
                    ? item.id : (item.title + "|" + item.year).toLowerCase(Locale.US);
            if (seen.add(key)) {
                list.add(item);
            }
            if (list.size() >= 8) {
                break;
            }
        }
        if (list.isEmpty()) {
            return;
        }
        box.removeAllViews();
        add(box, Ui.eyebrow(this, "MORE LIKE THIS"), MATCH, WRAP, 0, 22, 0, 0);
        HorizontalScrollView scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(10), 0, 0);
        for (final JustWatchClient.Title item : list) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(112), WRAP);
            params.rightMargin = dp(10);
            row.addView(buildDiscoverCard(item), params);
        }
        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        box.addView(scroller, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void closeDetail() {
        if (detailHost == null) {
            return;
        }
        detailSeq++;
        boolean wasShowing = showingDetail;
        detailHost.setVisibility(View.GONE);
        detailHost.removeAllViews();
        showingDetail = false;
        if (searchScreen != null && servicesScreen != null && sportsScreen != null
                && favoritesScreen != null && forYouScreen != null && plexScreen != null) {
            searchScreen.setVisibility(activeTab == TAB_SEARCH ? View.VISIBLE : View.GONE);
            sportsScreen.setVisibility(activeTab == TAB_SPORTS ? View.VISIBLE : View.GONE);
            favoritesScreen.setVisibility(activeTab == TAB_FAVORITES ? View.VISIBLE : View.GONE);
            forYouScreen.setVisibility(activeTab == TAB_FORYOU ? View.VISIBLE : View.GONE);
            servicesScreen.setVisibility(activeTab == TAB_SERVICES ? View.VISIBLE : View.GONE);
            plexScreen.setVisibility(plexOpen ? View.VISIBLE : View.GONE);
        }
        // A title page can change the Watch list, the favorites, or the suggestions. Show the new state.
        if (wasShowing) {
            if (activeTab == TAB_SEARCH && "WATCHLIST".equals(typeFilter) && watchListPane != null) {
                watchListPane.onShown();
            } else if (activeTab == TAB_FAVORITES && favoritesPane != null) {
                favoritesPane.onShown();
            } else if (activeTab == TAB_FORYOU && forYouPane != null) {
                forYouPane.onShown();
            }
        }
    }

    private LinearLayout buildShowtimeFallback(final JustWatchClient.Title title) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.card());
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        GradientDrawable dotBackground = new GradientDrawable();
        dotBackground.setShape(GradientDrawable.OVAL);
        dotBackground.setColor(Ui.RED);
        dot.setBackground(dotBackground);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(8), dp(8));
        dotParams.rightMargin = dp(7);
        heading.addView(dot, dotParams);
        heading.addView(tv("In theaters", 13, Ui.RED, true),
                new LinearLayout.LayoutParams(WRAP, WRAP));
        card.addView(heading, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView note = tv("JustWatch lists no theater for this movie in " + regionPhrase()
                        + ". Search showtimes for \"" + title.title + "\" on Fandango or Atom Tickets.",
                12.5f, Ui.MUTED, false);
        note.setLineSpacing(0, 1.15f);
        add(card, note, MATCH, WRAP, 0, 6, 0, 0);

        final String titleQuery = Uri.encode(title.title);
        TextView find = Ui.button(this, "Find showtimes", 12.5f, Ui.BTN_PRIMARY);
        find.setContentDescription("Find showtimes for " + title.title + " on Fandango");
        find.setOnClickListener(v -> {
            Toast.makeText(this, "Opening Fandango for showtimes.", Toast.LENGTH_SHORT).show();
            openExternal("https://www.fandango.com/search?q=" + titleQuery,
                    "Could not open Fandango.");
        });
        add(card, find, MATCH, dp(Ui.BTN_HEIGHT), 0, 12, 0, 0);

        TextView atom = Ui.button(this, "Atom Tickets", 12.5f, Ui.BTN_SECONDARY);
        atom.setContentDescription("Find showtimes for " + title.title + " on Atom Tickets");
        atom.setOnClickListener(v -> {
            Toast.makeText(this, "Opening Atom Tickets for showtimes.", Toast.LENGTH_SHORT).show();
            openExternal("https://www.atomtickets.com/search?query=" + titleQuery,
                    "Could not open Atom Tickets.");
        });
        add(card, atom, MATCH, dp(Ui.BTN_HEIGHT), 0, 8, 0, 0);

        TextView credit = tv("Showtime search opens Fandango or Atom Tickets. "
                        + "Both list theaters in the United States. Field of Streams does not sell tickets "
                        + "and is not affiliated with either site.",
                11, Ui.DIM, false);
        credit.setLineSpacing(0, 1.18f);
        add(card, credit, MATCH, WRAP, 0, 10, 0, 0);
        return card;
    }

    private LinearLayout buildOfferRow(final JustWatchClient.Offer offer) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(10), dp(10), dp(10));
        row.setBackground(Ui.cardRipple());
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(v -> openOffer(offer));

        FrameLayout iconBox = new FrameLayout(this);
        int color = ServiceCatalog.colorFor(offer.tech, offer.service);
        iconBox.setBackground(Ui.rounded(Ui.R_CONTROL, color, 0, 0));
        iconBox.setClipToOutline(true);

        String monogram = ServiceCatalog.monogramFor(offer.tech, offer.service);
        TextView mono = tv(monogram, monogram.length() > 2 ? 9f : 11f, Ui.contrastText(color), true);
        mono.setGravity(Gravity.CENTER);
        mono.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        iconBox.addView(mono, new FrameLayout.LayoutParams(MATCH, MATCH));

        ImageView icon = new ImageView(this);
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        iconBox.addView(icon, new FrameLayout.LayoutParams(MATCH, MATCH));
        row.addView(iconBox, new LinearLayout.LayoutParams(dp(42), dp(42)));
        if (!offer.iconUrl.isEmpty()) {
            images.load(offer.iconUrl, icon);
        }

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        columnParams.leftMargin = dp(11);
        row.addView(column, columnParams);

        TextView name = tv(ServiceCatalog.shortName(offer.service), 14, Ui.TEXT, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        column.addView(name, new LinearLayout.LayoutParams(MATCH, WRAP));

        if (offer.isInTheaters() && isFavoriteTheater(Favorites.loadTheaters(prefs), offer)) {
            TextView favorite = tv("\u2605 Favorite theater", 11.5f, Ui.ACCENT, true);
            add(column, favorite, MATCH, WRAP, 0, 2, 0, 0);
        }

        if (!offer.note.isEmpty()) {
            TextView note = tv(offer.note, 12, Ui.MUTED, false);
            add(column, note, MATCH, WRAP, 0, 2, 0, 0);
        }

        // When the service app is on this phone, the button opens the title inside that app.
        final boolean inApp = ServiceApps.canOpenInApp(this, offer);
        String openLabel = offer.isInTheaters() ? "Tickets" : (inApp ? "Open in app" : "Open");
        TextView open = Ui.button(this, openLabel, 12, Ui.BTN_PRIMARY);
        if (inApp) {
            open.setContentDescription("Open in the " + ServiceCatalog.shortName(offer.service) + " app");
            open.setOnClickListener(v -> openOfferInApp(offer));
        } else {
            open.setOnClickListener(v -> openOffer(offer));
        }
        LinearLayout.LayoutParams openParams = new LinearLayout.LayoutParams(WRAP, dp(38));
        openParams.leftMargin = dp(8);
        row.addView(open, openParams);
        return row;
    }

    private LinearLayout buildYourTheaters(final List<Favorites.Theater> theaters) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.card());
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.addView(Ui.eyebrow(this, "Your theaters"),
                new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView note = tv("Open a theater's own showtimes page to check this movie.",
                13, Ui.MUTED, false);
        note.setLineSpacing(0, 1.15f);
        add(card, note, MATCH, WRAP, 0, 5, 0, 0);

        for (final Favorites.Theater theater : theaters) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(10), 0, 0);
            TextView name = tv(theater.name, 14.5f, Ui.TEXT, true);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            Ui.fit(name, 8f);
            row.addView(name, new LinearLayout.LayoutParams(0, WRAP, 1f));

            TextView showtimes = Ui.button(this, "Showtimes", 12, Ui.BTN_PRIMARY);
            showtimes.setContentDescription("Open showtimes for " + theater.name);
            showtimes.setOnClickListener(v -> {
                Toast.makeText(this, "Opening " + theater.name + " showtimes.", Toast.LENGTH_SHORT).show();
                openExternal(theater.url, "Could not open " + theater.name + ".");
            });
            LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(WRAP, dp(38));
            buttonParams.leftMargin = dp(8);
            row.addView(showtimes, buttonParams);
            card.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
        }
        return card;
    }

    private static boolean isFavoriteTheater(List<Favorites.Theater> favoriteTheaters, JustWatchClient.Offer offer) {
        if (favoriteTheaters == null || favoriteTheaters.isEmpty() || offer == null) {
            return false;
        }
        String key = ServiceCatalog.theaterKey(offer.tech, offer.service);
        for (Favorites.Theater saved : favoriteTheaters) {
            if (saved.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    private void openOffer(JustWatchClient.Offer offer) {
        if (offer.url.isEmpty()) {
            return;
        }
        String message = offer.isInTheaters()
                ? "Opening " + offer.service + " for showtimes and tickets."
                : "Opening " + offer.service + ". Sign in there to watch.";
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        openExternal(offer.url, "Could not open " + offer.service + ".");
    }

    /** Opens the title in the service app on this phone. Uses the web link if the app fails. */
    private void openOfferInApp(JustWatchClient.Offer offer) {
        String name = ServiceCatalog.shortName(offer.service);
        Toast.makeText(this, "Opening " + name + " app. Sign in there to watch.",
                Toast.LENGTH_SHORT).show();
        if (!ServiceApps.openInApp(this, offer)) {
            openOffer(offer);
        }
    }

    /** Opens the Android share sheet with the title name and its JustWatch page. */
    private void shareTitle(final JustWatchClient.Title title) {
        String name = title.title == null ? "" : title.title.trim();
        if (name.isEmpty()) {
            Toast.makeText(this, "There is nothing to share.", Toast.LENGTH_SHORT).show();
            return;
        }
        StringBuilder text = new StringBuilder(name);
        if (title.year > 0) {
            text.append(" (").append(title.year).append(")");
        }
        if (title.justWatchUrl != null && !title.justWatchUrl.isEmpty()) {
            text.append("\n").append(title.justWatchUrl);
        }
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, name);
            send.putExtra(Intent.EXTRA_TEXT, text.toString());
            startActivity(Intent.createChooser(send, "Share " + name));
        } catch (Exception e) {
            Toast.makeText(this, "Could not share this title.", Toast.LENGTH_SHORT).show();
        }
    }

    private int categoryColor(int rank) {
        switch (rank) {
            case JustWatchClient.CAT_FREE:
                return Ui.GREEN;
            case JustWatchClient.CAT_SUB:
                return Ui.BLUE;
            case JustWatchClient.CAT_RENT:
                return Ui.ACCENT;
            case JustWatchClient.CAT_BUY:
                return Ui.PURPLE;
            case JustWatchClient.CAT_CINEMA:
                return Ui.RED;
            default:
                return Ui.PURPLE;
        }
    }

    private String sectionTitle(int rank) {
        switch (rank) {
            case JustWatchClient.CAT_FREE:
                return "Free";
            case JustWatchClient.CAT_SUB:
                return "Subscription";
            case JustWatchClient.CAT_RENT:
                return "Rent";
            case JustWatchClient.CAT_BUY:
                return "Buy";
            case JustWatchClient.CAT_CINEMA:
                return "In theaters";
            default:
                return "Buy";
        }
    }

    // ---------------------------------------------------------------------
    // Services screen
    // ---------------------------------------------------------------------

    private LinearLayout buildServicesScreen() {
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(Ui.BG);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(10), dp(14), dp(6));
        header.addView(Ui.headerTitle(this, "Services"), new LinearLayout.LayoutParams(0, WRAP, 1f));

        TextView refresh = Ui.button(this, "Refresh", 12, Ui.BTN_SECONDARY);
        refresh.setContentDescription("Refresh services");
        refresh.setOnClickListener(v -> renderServices());
        header.addView(refresh, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));

        TextView info = Ui.infoButton(this, v -> showAboutDialog());
        LinearLayout.LayoutParams infoParams = new LinearLayout.LayoutParams(dp(Ui.BTN_HEIGHT), dp(Ui.BTN_HEIGHT));
        infoParams.leftMargin = dp(8);
        header.addView(info, infoParams);
        screen.addView(header, new LinearLayout.LayoutParams(MATCH, WRAP));

        servicesScroll = new ScrollView(this);
        servicesScroll.setFillViewport(true);
        servicesScroll.setVerticalScrollBarEnabled(false);
        servicesScroll.setClipToPadding(false);

        servicesBody = new LinearLayout(this);
        servicesBody.setOrientation(LinearLayout.VERTICAL);
        servicesBody.setPadding(dp(20), dp(8), dp(20), dp(28));
        servicesScroll.addView(servicesBody, new FrameLayout.LayoutParams(MATCH, WRAP));
        screen.addView(servicesScroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        return screen;
    }

    private void renderServices() {
        if (servicesBody == null) {
            return;
        }
        servicesBody.removeAllViews();

        TextView intro = tv("Tap a service to open or install it, open its website, or mark it in your plan. "
                        + "Marked services are the only ones Search shows. With none marked, all show.",
                13f, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        servicesBody.addView(intro, new LinearLayout.LayoutParams(MATCH, WRAP));

        add(servicesBody, buildServiceSortChips(), MATCH, WRAP, 0, 12, 0, 0);

        int installedCount = 0;
        for (ServiceCatalog.Service service : ServiceCatalog.SERVICES) {
            if (isServiceInstalled(service.pkg)) {
                installedCount++;
            }
        }
        TextView count = tv(installedCount + " of " + ServiceCatalog.SERVICES.size()
                + " installed on this phone", 11.5f, Ui.DIM, false);
        count.setLetterSpacing(0.02f);
        add(servicesBody, count, MATCH, WRAP, 2, 12, 0, 4);

        TextView useInstalled = Ui.button(this, "Use installed apps", 11.5f, Ui.BTN_SECONDARY);
        useInstalled.setContentDescription("Mark the services installed on this phone");
        useInstalled.setOnClickListener(v -> {
            int installed = installedServiceCount();
            int added = markInstalledServices();
            String message;
            if (installed == 0) {
                message = "No service apps found on this phone.";
            } else if (added == 0) {
                message = "All " + installed + " installed services are already marked.";
            } else {
                message = "Marked " + added + " installed " + (added == 1 ? "service" : "services") + ".";
            }
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            if (added > 0) {
                int scrollY = servicesScroll != null ? servicesScroll.getScrollY() : 0;
                renderServices();
                if (servicesScroll != null) {
                    servicesScroll.post(() -> servicesScroll.scrollTo(0, scrollY));
                }
            }
        });
        add(servicesBody, useInstalled, WRAP, dp(Ui.BTN_HEIGHT), 0, 6, 0, 4);

        add(servicesBody, buildServiceGrid(), MATCH, WRAP, 0, 4, 0, 0);

        LinearLayout banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.VERTICAL);
        banner.setBackground(Ui.rounded(Ui.R_CARD, Ui.SURFACE, 0, 0));
        banner.setPadding(dp(14), dp(12), dp(14), dp(12));
        TextView bannerText = tv("Sign in inside the official app or on its website. "
                        + "Field of Streams never sees or stores your passwords.",
                12f, Ui.MUTED, false);
        bannerText.setLineSpacing(0, 1.15f);
        banner.addView(bannerText, new LinearLayout.LayoutParams(MATCH, WRAP));
        add(servicesBody, banner, MATCH, WRAP, 0, 16, 0, 0);

        if (plexPane != null) {
            add(servicesBody, Ui.eyebrow(this, "PLEX"), MATCH, WRAP, 0, 20, 0, 0);
            TextView plexIntro = tv("Connect your Plex account or a Plex server here. Then tap the Plex tile above, then Plex library, to browse, search, and play your libraries.",
                    12.5f, Ui.MUTED, false);
            plexIntro.setLineSpacing(0, 1.15f);
            add(servicesBody, plexIntro, MATCH, WRAP, 0, 6, 0, 0);
            View setup = plexPane.getSetupView();
            if (setup.getParent() instanceof ViewGroup) {
                ((ViewGroup) setup.getParent()).removeView(setup);
            }
            add(servicesBody, setup, MATCH, WRAP, 0, 10, 0, 0);
        }

        TextView footer = tv("Service names and logos are trademarks of their owners.", 11, Ui.DIM, false);
        footer.setGravity(Gravity.CENTER);
        add(servicesBody, footer, MATCH, WRAP, 0, 18, 0, 0);
    }

    private boolean isServiceInstalled(String pkg) {
        try {
            return getPackageManager().getLaunchIntentForPackage(pkg) != null;
        } catch (Exception e) {
            return false;
        }
    }

    private int installedServiceCount() {
        int count = 0;
        for (ServiceCatalog.Service service : ServiceCatalog.SERVICES) {
            if (isServiceInstalled(service.pkg)) {
                count++;
            }
        }
        return count;
    }

    /** Marks every service whose app is on this phone. Returns how many were added. */
    private int markInstalledServices() {
        int added = 0;
        for (ServiceCatalog.Service service : ServiceCatalog.SERVICES) {
            if (!isServiceInstalled(service.pkg)) {
                continue;
            }
            if (myServices.add(ServiceCatalog.keyFor(null, service.name))) {
                added++;
            }
        }
        if (added > 0) {
            saveMyServices();
        }
        return added;
    }

    /** Moves the 1.22.0 sort setting to the new direction and modifier keys. */
    private void loadServiceSort() {
        if (!prefs.contains(PREF_SERVICE_SORT_DIR) && prefs.contains(PREF_SERVICE_SORT)) {
            String old = prefs.getString(PREF_SERVICE_SORT, "az");
            serviceSortDir = "za".equals(old) ? "za" : "az";
            serviceSortInstalled = "installed".equals(old);
            serviceSortPlan = "plan".equals(old);
            prefs.edit()
                    .putString(PREF_SERVICE_SORT_DIR, serviceSortDir)
                    .putBoolean(PREF_SERVICE_SORT_INSTALLED, serviceSortInstalled)
                    .putBoolean(PREF_SERVICE_SORT_PLAN, serviceSortPlan)
                    .remove(PREF_SERVICE_SORT)
                    .apply();
            return;
        }
        serviceSortDir = "za".equals(prefs.getString(PREF_SERVICE_SORT_DIR, "az")) ? "za" : "az";
        serviceSortInstalled = prefs.getBoolean(PREF_SERVICE_SORT_INSTALLED, false);
        serviceSortPlan = prefs.getBoolean(PREF_SERVICE_SORT_PLAN, false);
        // Installed first and My plan first cannot both be on. Keep Installed first.
        if (serviceSortInstalled && serviceSortPlan) {
            serviceSortPlan = false;
            prefs.edit().putBoolean(PREF_SERVICE_SORT_PLAN, false).apply();
        }
    }

    /** Sort chips above the service list: A to Z or Z to A, then Installed first and My plan first. */
    private View buildServiceSortChips() {
        HorizontalScrollView scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        TextView az = sortChip("A to Z", "az".equals(serviceSortDir),
                () -> setServiceSortDir("az"));
        row.addView(az, new LinearLayout.LayoutParams(WRAP, dp(38)));

        TextView za = sortChip("Z to A", "za".equals(serviceSortDir),
                () -> setServiceSortDir("za"));
        LinearLayout.LayoutParams zaParams = new LinearLayout.LayoutParams(WRAP, dp(38));
        zaParams.leftMargin = dp(8);
        row.addView(za, zaParams);

        // Modifiers that sort on top of A to Z or Z to A.
        TextView installed = sortChip("Installed first", serviceSortInstalled,
                () -> setServiceSortInstalled(!serviceSortInstalled));
        LinearLayout.LayoutParams installedParams = new LinearLayout.LayoutParams(WRAP, dp(Ui.CHIP_HEIGHT));
        installedParams.leftMargin = dp(8);
        row.addView(installed, installedParams);

        TextView plan = sortChip("My plan first", serviceSortPlan,
                () -> setServiceSortPlan(!serviceSortPlan));
        LinearLayout.LayoutParams planParams = new LinearLayout.LayoutParams(WRAP, dp(38));
        planParams.leftMargin = dp(8);
        row.addView(plan, planParams);

        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        return scroller;
    }

    private TextView sortChip(String label, boolean selected, final Runnable onClick) {
        TextView chip = Ui.button(this, label, 12,
                selected ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        chip.setContentDescription(label + (selected ? ", selected" : ""));
        chip.setOnClickListener(v -> onClick.run());
        return chip;
    }

    private void setServiceSortDir(String dir) {
        if (dir == null || dir.equals(serviceSortDir)) {
            return;
        }
        serviceSortDir = "za".equals(dir) ? "za" : "az";
        prefs.edit().putString(PREF_SERVICE_SORT_DIR, serviceSortDir).apply();
        renderServices();
    }

    private void setServiceSortInstalled(boolean value) {
        if (serviceSortInstalled == value) {
            return;
        }
        serviceSortInstalled = value;
        if (value) {
            // Installed first and My plan first cannot both be on.
            serviceSortPlan = false;
            prefs.edit()
                    .putBoolean(PREF_SERVICE_SORT_INSTALLED, true)
                    .putBoolean(PREF_SERVICE_SORT_PLAN, false)
                    .apply();
        } else {
            prefs.edit().putBoolean(PREF_SERVICE_SORT_INSTALLED, false).apply();
        }
        renderServices();
    }

    private void setServiceSortPlan(boolean value) {
        if (serviceSortPlan == value) {
            return;
        }
        serviceSortPlan = value;
        if (value) {
            // Installed first and My plan first cannot both be on.
            serviceSortInstalled = false;
            prefs.edit()
                    .putBoolean(PREF_SERVICE_SORT_PLAN, true)
                    .putBoolean(PREF_SERVICE_SORT_INSTALLED, false)
                    .apply();
        } else {
            prefs.edit().putBoolean(PREF_SERVICE_SORT_PLAN, false).apply();
        }
        renderServices();
    }

    /**
     * Services sorted A to Z or Z to A. With Installed first or My plan first on
     * (only one can be on), those services move to the top, in the same letter order.
     */
    private List<ServiceCatalog.Service> sortedServices() {
        final boolean za = "za".equals(serviceSortDir);
        List<ServiceCatalog.Service> list = new ArrayList<>(ServiceCatalog.SERVICES);
        Collections.sort(list, (a, b) -> za
                ? b.name.compareToIgnoreCase(a.name)
                : a.name.compareToIgnoreCase(b.name));
        if (!serviceSortInstalled && !serviceSortPlan) {
            return list;
        }
        List<ServiceCatalog.Service> both = new ArrayList<>();
        List<ServiceCatalog.Service> one = new ArrayList<>();
        List<ServiceCatalog.Service> rest = new ArrayList<>();
        for (ServiceCatalog.Service service : list) {
            boolean installed = serviceSortInstalled && isServiceInstalled(service.pkg);
            boolean mine = serviceSortPlan
                    && myServices.contains(ServiceCatalog.keyFor(null, service.name));
            if (installed && mine) {
                both.add(service);
            } else if (installed || mine) {
                one.add(service);
            } else {
                rest.add(service);
            }
        }
        list.clear();
        list.addAll(both);
        list.addAll(one);
        list.addAll(rest);
        return list;
    }

    /** Small tiles for every service, 4 to a row, in the current sort order. */
    private View buildServiceGrid() {
        final int cols = 4;
        List<ServiceCatalog.Service> list = sortedServices();
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = null;
        for (int i = 0; i < list.size(); i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(MATCH, WRAP);
                if (i > 0) {
                    rowParams.topMargin = dp(8);
                }
                grid.addView(row, rowParams);
            }
            final ServiceCatalog.Service service = list.get(i);
            boolean installed = isServiceInstalled(service.pkg);
            LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
            if (i % cols > 0) {
                tileParams.leftMargin = dp(8);
            }
            row.addView(buildServiceTile(service, installed), tileParams);
        }
        // Keep the columns the same width when the last row is not full.
        int remaining = list.size() % cols;
        if (row != null && remaining != 0) {
            for (int i = remaining; i < cols; i++) {
                View spacer = new View(this);
                LinearLayout.LayoutParams spacerParams = new LinearLayout.LayoutParams(0, 1, 1f);
                spacerParams.leftMargin = dp(8);
                row.addView(spacer, spacerParams);
            }
        }
        return grid;
    }

    /** A short label for a tile, where the full service name is too long. */
    private static String tileName(String name) {
        String text = name == null ? "" : name.trim();
        if (text.equalsIgnoreCase("Fandango at Home")) {
            return "Fandango";
        }
        return text;
    }

    private LinearLayout buildServiceTile(final ServiceCatalog.Service service, final boolean installed) {
        final String key = ServiceCatalog.keyFor(null, service.name);
        final boolean mine = myServices.contains(key);

        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER_HORIZONTAL);
        tile.setBackground(mine
                ? Ui.rounded(Ui.R_CARD, Ui.withAlpha(Ui.ACCENT, 0.18f), 0, 0)
                : Ui.card());
        tile.setPadding(dp(5), dp(9), dp(5), dp(8));
        tile.setClickable(true);
        tile.setFocusable(true);
        tile.setContentDescription(service.name
                + (installed ? ", installed" : ", not installed")
                + (mine ? ", in your plan" : ""));
        tile.setOnClickListener(v -> showServiceDialog(service, installed));

        TextView icon = tv(service.monogram, service.monogram.length() > 2 ? 9.5f : 12.5f,
                service.monogramColor, true);
        icon.setGravity(Gravity.CENTER);
        icon.setLetterSpacing(-0.02f);
        icon.setBackground(Ui.rounded(Ui.R_CONTROL, service.color, 0, 0));
        tile.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));

        TextView name = tv(tileName(service.name), 9.5f, Ui.TEXT, true);
        name.setGravity(Gravity.CENTER);
        name.setLineSpacing(0, 0.95f);
        if (Ui.largeText(this)) {
            // One line at large text, shrunk to fit, so a long name does not break mid-word.
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            Ui.fit(name, 5.5f);
        } else {
            name.setMaxLines(2);
            name.setMinLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
        }
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        nameParams.topMargin = dp(5);
        tile.addView(name, nameParams);

        TextView status = tv(installed ? "Installed" : (mine ? "In plan" : "Not installed"),
                8.5f, installed ? Ui.GREEN : (mine ? Ui.ACCENT : Ui.DIM), true);
        status.setGravity(Gravity.CENTER);
        status.setMaxLines(1);
        status.setEllipsize(TextUtils.TruncateAt.END);
        Ui.fit(status, 6f);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        statusParams.topMargin = dp(1);
        tile.addView(status, statusParams);
        return tile;
    }

    /** Card with the service buttons, shown when a service tile is tapped. */
    private void showServiceDialog(final ServiceCatalog.Service service, boolean installed) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(4), dp(20), dp(4));

        TextView tagline = tv(service.tagline, 13.5f, Ui.MUTED, false);
        tagline.setLineSpacing(0, 1.15f);
        box.addView(tagline, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView statusLine = tv(installed ? "Installed on this phone" : "Not installed on this phone",
                12, installed ? Ui.GREEN : Ui.DIM, true);
        add(box, statusLine, MATCH, WRAP, 0, 8, 0, 0);

        // Plex has its own library screen inside the app, so the Plex tile opens it here.
        final AlertDialog[] dialogHolder = new AlertDialog[1];
        final boolean plexService = "Plex".equals(service.name);
        if (plexService) {
            TextView library = Ui.button(this, "Plex library", 12, Ui.BTN_PRIMARY);
            library.setContentDescription("Open your Plex library in Field of Streams");
            library.setOnClickListener(v -> {
                if (dialogHolder[0] != null) {
                    dialogHolder[0].dismiss();
                }
                openPlex();
            });
            add(box, library, MATCH, dp(Ui.BTN_HEIGHT), 0, 14, 0, 0);
        }

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);

        TextView primary = Ui.button(this, installed ? "Open app" : "Install", 12, Ui.BTN_PRIMARY);
        primary.setOnClickListener(v -> openServicePrimary(service));
        actions.addView(primary, new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f));

        TextView web = Ui.button(this, "Website", 12, Ui.BTN_SECONDARY);
        web.setOnClickListener(v -> openExternal(service.webUrl,
                "Could not open the website for " + service.name + "."));
        LinearLayout.LayoutParams webParams = new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f);
        webParams.leftMargin = dp(8);
        actions.addView(web, webParams);
        add(box, actions, MATCH, WRAP, 0, plexService ? 8 : 14, 0, 0);

        final String key = ServiceCatalog.keyFor(null, service.name);
        final boolean mine = myServices.contains(key);
        final TextView plan = Ui.button(this, mine ? "\u2713 In my plan" : "Add to my plan", 12,
                mine ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        plan.setContentDescription(mine
                ? "Remove " + service.name + " from my services"
                : "Add " + service.name + " to my services");
        plan.setOnClickListener(v -> {
            toggleMyService(key);
            boolean now = myServices.contains(key);
            Ui.styleButton(plan, now ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
            plan.setText(now ? "\u2713 In my plan" : "Add to my plan");
            plan.setContentDescription(now
                    ? "Remove " + service.name + " from my services"
                    : "Add " + service.name + " to my services");
        });
        add(box, plan, MATCH, dp(Ui.BTN_HEIGHT), 0, 8, 0, 0);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(service.name)
                .setView(box)
                .setNegativeButton("Close", null)
                .create();
        dialogHolder[0] = dialog;
        dialog.show();
    }

    private void openServicePrimary(ServiceCatalog.Service service) {
        Intent launch = null;
        try {
            launch = getPackageManager().getLaunchIntentForPackage(service.pkg);
        } catch (Exception ignored) {
            // Treated as not installed below.
        }
        if (launch != null) {
            try {
                startActivity(launch);
                return;
            } catch (Exception ignored) {
                // Fall through to the store page.
            }
        }
        openExternal(service.playUrl, "Could not open Google Play.");
    }

    // ---------------------------------------------------------------------
    // Region and about dialogs
    // ---------------------------------------------------------------------

    private void showRegionDialog() {
        String[] labels = new String[REGIONS.length];
        int current = 0;
        for (int i = 0; i < REGIONS.length; i++) {
            labels[i] = REGIONS[i][1] + "  (" + REGIONS[i][0] + ")";
            if (REGIONS[i][0].equals(country)) {
                current = i;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("Availability region")
                .setSingleChoiceItems(labels, current, (dialog, which) -> {
                    dialog.dismiss();
                    setRegion(REGIONS[which][0], REGIONS[which][2]);
                })
                .setNegativeButton("Cancel", null)
                .setOnDismissListener(dialog -> {
                    if (firstRunRegionButton != null) {
                        firstRunRegionButton.setText("Region: " + regionName());
                    }
                })
                .show();
    }

    // ---------------------------------------------------------------------
    // First-run setup, backup, and restore
    // ---------------------------------------------------------------------

    private void showFirstRunDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(4), dp(20), dp(4));

        TextView intro = tv("Choose your region and mark the services you use. Search then shows where to watch titles in your region and on your services. You can change both later on the Services tab and in the info (i) button.",
                13, Ui.MUTED, false);
        intro.setLineSpacing(0, 1.15f);
        box.addView(intro, new LinearLayout.LayoutParams(MATCH, WRAP));

        firstRunRegionButton = Ui.button(this, "Region: " + regionName(), 12, Ui.BTN_SECONDARY);
        firstRunRegionButton.setContentDescription("Choose availability region");
        firstRunRegionButton.setOnClickListener(v -> showRegionDialog());
        add(box, firstRunRegionButton, MATCH, dp(Ui.BTN_HEIGHT), 0, 14, 0, 0);

        int installed = installedServiceCount();
        TextView mark = Ui.button(this, "Mark services on this phone (" + installed + ")", 12,
                installed > 0 ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        mark.setContentDescription("Mark the services installed on this phone");
        TextView note = tv(installed > 0
                        ? "This marks the " + installed + " streaming " + (installed == 1 ? "app" : "apps")
                                + " found on this phone. You can add or remove services on the Services tab."
                        : "No service apps found on this phone. You can mark services on the Services tab.",
                12, Ui.DIM, false);
        note.setLineSpacing(0, 1.15f);
        mark.setOnClickListener(v -> {
            int count = installedServiceCount();
            int added = markInstalledServices();
            String message;
            if (count == 0) {
                message = "No service apps found on this phone. You can mark services on the Services tab.";
            } else if (added == 0) {
                message = "All " + count + " installed services are already marked.";
            } else {
                message = "Marked " + added + " installed " + (added == 1 ? "service" : "services") + ".";
            }
            note.setText(message);
        });
        add(box, mark, MATCH, dp(Ui.BTN_HEIGHT), 0, 8, 0, 0);
        add(box, note, MATCH, WRAP, 0, 6, 0, 0);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("Welcome to Field of Streams")
                .setView(scroll)
                .setPositiveButton("Start", (dialog, which) -> {
                    prefs.edit().putBoolean(PREF_SETUP_DONE, true).apply();
                    renderServices();
                })
                .show();
    }

    private void startBackupPicks() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, "field-of-streams-picks.json");
        try {
            startActivityForResult(intent, REQ_BACKUP);
        } catch (Exception e) {
            Toast.makeText(this, "No file manager found to save the backup.", Toast.LENGTH_SHORT).show();
        }
    }

    private void startRestorePicks() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQ_RESTORE);
        } catch (Exception e) {
            Toast.makeText(this, "No file manager found to open the backup.", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        if (requestCode != REQ_BACKUP && requestCode != REQ_RESTORE) {
            return;
        }
        final Uri uri = data.getData();
        if (requestCode == REQ_BACKUP) {
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) {
                    throw new Exception("No output stream");
                }
                out.write(PicksBackup.exportJson(prefs).getBytes(StandardCharsets.UTF_8));
                Toast.makeText(this, "Picks saved to the file.", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Couldn't save the backup file.", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        String text;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                getContentResolver().openInputStream(uri), StandardCharsets.UTF_8))) {
            StringBuilder builder = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                builder.append(line).append('\n');
            }
            text = builder.toString();
        } catch (Exception e) {
            Toast.makeText(this, "Couldn't read the file.", Toast.LENGTH_SHORT).show();
            return;
        }
        final String json = text;
        new AlertDialog.Builder(this)
                .setTitle("Restore picks?")
                .setMessage("This replaces your teams, favorites and theaters, Watch list, marked services, region, list sorts, and reminders on this phone with the ones in the file. Plex sign-in stays as it is.")
                .setPositiveButton("Restore", (dialog, which) -> doRestorePicks(json))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void doRestorePicks(String json) {
        try {
            int count = PicksBackup.restore(prefs, json);
            if (count == 0) {
                Toast.makeText(this, "The file has no picks to restore.", Toast.LENGTH_SHORT).show();
                return;
            }
            applyRestoredPicks();
            Toast.makeText(this, "Restored your picks from the file.", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Couldn't restore this file. Pick a Field of Streams backup file.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Reads the restored picks again and draws every tab with them. */
    private void applyRestoredPicks() {
        country = prefs.getString(PREF_COUNTRY, defaultCountry());
        language = languageFor(country);
        loadServiceSort();
        loadMyServices();
        refreshRegionTexts();
        GameReminders.rescheduleAll(this);
        WatchAlerts.setRegion(this, country, language);
        WatchAlerts.ensureScheduled(this);
        TeamAlerts.ensureScheduled(this);
        ShowAlerts.sync(this);
        WidgetProvider.refresh(this);
        SportsWidgetProvider.refresh(this);
        SportsWidgetProvider.requestRefresh(this);
        if (plexPane != null) {
            plexPane.setRegion(country, language, regionPhrase());
        }
        if (favoritesPane != null) {
            favoritesPane.setRegion(country, language, regionPhrase());
        }
        if (watchListPane != null) {
            watchListPane.setRegion(country, language, regionPhrase());
        }
        if (forYouPane != null) {
            forYouPane.setRegion(country, language);
        }
        renderServices();
        showTab(activeTab);
    }

    private void setRegion(String code, String newLanguage) {
        if (code.equals(country)) {
            return;
        }
        country = code;
        language = newLanguage;
        prefs.edit().putString(PREF_COUNTRY, country).apply();
        refreshRegionTexts();
        if (plexPane != null) {
            plexPane.setRegion(country, language, regionPhrase());
        }
        if (favoritesPane != null) {
            favoritesPane.setRegion(country, language, regionPhrase());
        }
        if (watchListPane != null) {
            watchListPane.setRegion(country, language, regionPhrase());
        }
        if (forYouPane != null) {
            forYouPane.setRegion(country, language);
            if (activeTab == TAB_FORYOU) {
                forYouPane.onShown();
            }
        }
        if ("WATCHLIST".equals(typeFilter)) {
            showWatchListMode();
            return;
        }

        if (searchLoading) {
            searchSeq++;
            searchLoading = false;
        }
        String query = normalizedInput();
        if (query.isEmpty()) {
            currentQuery = "";
            if ("CINEMA".equals(typeFilter)) {
                loadTheaters();
            } else {
                renderDiscover();
            }
            updateFilterStyles();
            return;
        }
        performSearch(query, false);
    }

    private void showAboutDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(4), dp(20), dp(4));

        TextView message = tv("Field of Streams finds movies and shows, shows where to watch them, and plays videos from your Plex server. It also shows sports scores and where games air.\n\n"
                        + "\u2022 Paid streaming services play in their official app or website. Sign in there. "
                        + "Field of Streams does not bypass DRM.\n"
                        + "\u2022 Plex uses your own Plex sign-in. The Plex token stays on this phone. "
                        + "Local videos play in the app with direct play.\n"
                        + "\u2022 Sports data comes from ESPN, and TV listings for some soccer games come from LiveSoccerTV. Availability data comes from JustWatch. Some links may be affiliate links.\n"
                        + "\u2022 When JustWatch lists no theater for a movie, Find showtimes opens the Fandango or Atom Tickets search page. Field of Streams is not affiliated with either site.\n"
                        + "\u2022 Field of Streams is not affiliated with any streaming service.",
                13, Ui.MUTED, false);
        message.setLineSpacing(0, 1.15f);
        box.addView(message, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView region = Ui.button(this, "Region (" + country + ")", 12, Ui.BTN_SECONDARY);
        region.setOnClickListener(v -> showRegionDialog());
        add(box, region, MATCH, dp(Ui.BTN_HEIGHT), 0, 14, 0, 0);

        TextView backup = Ui.button(this, "Back up my picks", 12, Ui.BTN_SECONDARY);
        backup.setContentDescription("Save your picks to a file");
        backup.setOnClickListener(v -> startBackupPicks());
        add(box, backup, MATCH, dp(Ui.BTN_HEIGHT), 0, 8, 0, 0);

        TextView restore = Ui.button(this, "Restore my picks", 12, Ui.BTN_SECONDARY);
        restore.setContentDescription("Restore your picks from a file");
        restore.setOnClickListener(v -> startRestorePicks());
        add(box, restore, MATCH, dp(Ui.BTN_HEIGHT), 0, 8, 0, 0);

        TextView backupNote = tv("Back up saves your teams, favorites and theaters, Watch list, marked services, region, and reminders to one file. Plex sign-in is not in the file.",
                12, Ui.DIM, false);
        backupNote.setLineSpacing(0, 1.15f);
        add(box, backupNote, MATCH, WRAP, 0, 8, 0, 0);

        TextView updates = Ui.button(this, "Check for updates", 12, Ui.BTN_SECONDARY);
        updates.setContentDescription("Check GitHub for a newer version of Field of Streams");
        updates.setOnClickListener(v -> checkForUpdates());
        add(box, updates, MATCH, dp(Ui.BTN_HEIGHT), 0, 14, 0, 0);

        String currentVersion = AppUpdater.currentVersion(this);
        TextView updateNote = tv("Version " + (currentVersion.isEmpty() ? "unknown" : currentVersion)
                        + ". Updates come from the Field of Streams releases page on GitHub.",
                12, Ui.DIM, false);
        updateNote.setLineSpacing(0, 1.15f);
        add(box, updateNote, MATCH, WRAP, 0, 6, 0, 0);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("About Field of Streams")
                .setView(scroll)
                .setPositiveButton("Close", null)
                .show();
    }

    /** Reads the latest GitHub release and shows the result in a dialog. */
    private void checkForUpdates() {
        if (updateChecking) {
            return;
        }
        updateChecking = true;
        Toast.makeText(this, "Checking GitHub for updates\u2026", Toast.LENGTH_SHORT).show();
        try {
            netPool.execute(() -> {
                AppUpdater.Update found = null;
                boolean failed = false;
                try {
                    found = AppUpdater.checkForUpdate(this);
                } catch (Exception e) {
                    failed = true;
                }
                final AppUpdater.Update result = found;
                final boolean error = failed;
                main.post(() -> {
                    updateChecking = false;
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    showUpdateResult(result, error);
                });
            });
        } catch (Exception e) {
            updateChecking = false;
            showUpdateResult(null, true);
        }
    }

    private void showUpdateResult(final AppUpdater.Update update, boolean error) {
        if (error || update == null) {
            new AlertDialog.Builder(this)
                    .setTitle("Couldn't check for updates")
                    .setMessage("Check your internet connection and try again.")
                    .setPositiveButton("Close", null)
                    .show();
            return;
        }
        String current = update.currentVersion == null || update.currentVersion.isEmpty()
                ? "unknown" : update.currentVersion;
        if (!update.newer) {
            new AlertDialog.Builder(this)
                    .setTitle("Field of Streams is up to date")
                    .setMessage("You have version " + current + ". The latest release on GitHub is "
                            + update.version + ".")
                    .setPositiveButton("Close", null)
                    .show();
            return;
        }
        StringBuilder message = new StringBuilder();
        message.append("Version ").append(update.version)
                .append(" is available on GitHub. You have version ").append(current).append(".");
        if (update.notes != null && !update.notes.isEmpty()) {
            message.append("\n\n").append(update.notes);
        }
        new AlertDialog.Builder(this)
                .setTitle("Update available")
                .setMessage(message.toString())
                .setPositiveButton("Update", (dialog, which) ->
                        AppUpdater.downloadAndInstall(this, update))
                .setNeutralButton("GitHub page", (dialog, which) ->
                        AppUpdater.openReleasePage(this, update))
                .setNegativeButton("Close", null)
                .show();
    }

    private void refreshRegionTexts() {
        if (searchSubtitle != null) {
            searchSubtitle.setText("Search movies and shows. See where to stream, rent, buy, or see it in theaters in "
                    + regionPhrase() + ".");
        }
    }

    private static String defaultCountry() {
        String deviceCountry = Locale.getDefault().getCountry().toUpperCase(Locale.US);
        for (String[] region : REGIONS) {
            if (region[0].equals(deviceCountry)) {
                return deviceCountry;
            }
        }
        return "US";
    }

    private static String languageFor(String code) {
        for (String[] region : REGIONS) {
            if (region[0].equals(code)) {
                return region[2];
            }
        }
        return "en";
    }

    private String regionName() {
        return regionNameFor(country);
    }

    private String regionPhrase() {
        return regionPhraseFor(country);
    }

    /** Adds "the" where a sentence needs it, for example "in the United States". */
    private static String regionPhraseFor(String code) {
        if ("US".equals(code)) {
            return "the United States";
        }
        if ("GB".equals(code)) {
            return "the United Kingdom";
        }
        return regionNameFor(code);
    }

    private static String regionNameFor(String code) {
        for (String[] region : REGIONS) {
            if (region[0].equals(code)) {
                return region[1];
            }
        }
        return code;
    }
}
