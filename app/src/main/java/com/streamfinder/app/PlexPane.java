package com.streamfinder.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/**
 * Plex screen: library browsing, search, show episodes, and direct-play launch.
 * It opens from the Plex library button in the Plex tile dialog on the Services tab.
 * Plex account sign-in, server setup, and
 * sign-out are on the Services tab. The Plex token is kept in app-private
 * preferences and sent only to Plex hosts in headers.
 */
final class PlexPane {
    /** Calls back into the main screen for navigation and shared events. */
    interface Listener {
        /** Back: returns to the tab that opened Plex. */
        void onBack();

        void onAbout();

        /** A Plex item was added to or removed from the Watch list. */
        void onWatchChanged();

        /** Plex setup state changed; the Services screen should redraw. */
        void onSetupChanged();

        /** Opens the Services tab. */
        void onOpenServices();

        /** Opens the Plex library screen. */
        void onOpenPlex();
    }

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int PAGE_SIZE = 60;
    private static final long PIN_TIMEOUT_MS = 10 * 60 * 1000L;

    private static final String PREF_ACCOUNT_TOKEN = "plex_account_token";
    private static final String PREF_SERVER_TOKEN = "plex_server_token";
    private static final String PREF_SERVER_URL = "plex_server_url";
    private static final String PREF_SERVER_NAME = "plex_server_name";
    private static final String PREF_SERVER_LABEL = "plex_server_label";
    private static final String PREF_SERVER_ID = "plex_server_id";
    private static final String PREF_MANUAL = "plex_manual";
    private static final String PREF_CLIENT_ID = "plex_client_id";
    private static final String PREF_CONTINUE = "plex_continue";
    private static final String PREF_LIB_SORT = "plex_lib_sort";
    private static final String SORT_AZ = "titleSort:asc";
    private static final String SORT_RECENT = "addedAt:desc";
    private static final String PLAYBACK_PREFS = "plex_playback";
    private static final int MAX_CONTINUE = 10;

    private static final int[] POSTER_COLORS = {
            0xFF23395B, 0xFF3A2E5C, 0xFF1F4A4A, 0xFF5A2E3D, 0xFF2F4858, 0xFF4B3F2A
    };

    private final Activity activity;
    /** Picks on this phone: Watch list, favorites. */
    private final SharedPreferences prefs;
    /** Plex sign-in, saved positions, and Plex-only settings. Not part of Android backup. */
    private final SharedPreferences authPrefs;
    private final ExecutorService pool;
    private final Handler main;
    private final Listener listener;
    private final ImageLoader images = ImageLoader.get();
    private final FrameLayout root;
    private final LinearLayout mainLayout;
    private final ScrollView scroll;
    private final LinearLayout content;
    private final LinearLayout setupView;
    private final LinearLayout setupContent;
    private final FrameLayout detailHost;
    private final TextView headerAction;
    private final String clientId;
    private final Handler pinHandler = new Handler(Looper.getMainLooper());

    private String accountToken = "";
    private String serverToken = "";
    private String serverUrl = "";
    private String serverName = "";
    private String serverLabel = "";
    private String serverId = "";
    private boolean manualMode = false;

    private boolean awaitingPin = false;
    private boolean startingPin = false;
    private boolean pollingPin = false;
    private long pinId = 0;
    private String pinAuthUrl = "";
    private long pinStartedAt = 0;

    private boolean loading = false;
    private String loadingText = "Loading\u2026";
    private String error = "";
    private boolean offline = false;
    private boolean selectingServer = false;
    private List<PlexClient.Server> servers = new ArrayList<>();

    private List<PlexClient.Library> libraries = null;
    private String selectedLibraryKey = "";
    private final List<PlexClient.Item> items = new ArrayList<>();
    private int totalSize = 0;
    private boolean itemsLoading = false;
    private String itemsError = "";
    private boolean searchActive = false;
    private String searchQuery = "";
    private PlexClient.Item currentShow = null;
    private final List<PlexClient.Item> episodes = new ArrayList<>();
    private boolean episodesLoading = false;
    private String episodesError = "";
    /** Selected season on the open show screen, or empty for all seasons. */
    private String episodesSeason = "";
    /** Plex sort for library items: A to Z or Recently added. */
    private String librarySort = SORT_AZ;
    /** Items the Plex server reports as in progress, newest first. */
    private final List<PlexClient.Item> onDeck = new ArrayList<>();
    private boolean onDeckLoaded = false;

    private boolean overlayShowing = false;
    private PlexClient.Item detailItem = null;
    private int detailSeq = 0;

    private String country = "US";
    private String language = "en";
    private String regionPhrase = "the United States";
    private final Map<String, OfferLookup> offerLookups = new HashMap<>();
    private int seq = 0;
    private PlexClient.Item pendingOpenItem = null;

    private final Runnable pinPoller = new Runnable() {
        @Override
        public void run() {
            if (!awaitingPin) {
                return;
            }
            if (System.currentTimeMillis() - pinStartedAt > PIN_TIMEOUT_MS) {
                awaitingPin = false;
                pollingPin = false;
                error = "Plex sign-in timed out. Try again.";
                render();
                return;
            }
            pollPinNow();
        }
    };

    PlexPane(Activity activity, SharedPreferences prefs, SharedPreferences authPrefs,
             ExecutorService pool, Handler main, Listener listener) {
        this.activity = activity;
        this.prefs = prefs;
        this.authPrefs = authPrefs;
        this.pool = pool;
        this.main = main;
        this.listener = listener;

        String storedClientId = authPrefs.getString(PREF_CLIENT_ID, "");
        if (storedClientId.isEmpty()) {
            storedClientId = PlexClient.newClientId();
            authPrefs.edit().putString(PREF_CLIENT_ID, storedClientId).apply();
        }
        clientId = storedClientId;

        accountToken = authPrefs.getString(PREF_ACCOUNT_TOKEN, "");
        serverToken = authPrefs.getString(PREF_SERVER_TOKEN, "");
        if (serverToken.isEmpty()) {
            serverToken = accountToken;
        }
        serverUrl = authPrefs.getString(PREF_SERVER_URL, "");
        serverName = authPrefs.getString(PREF_SERVER_NAME, "");
        serverLabel = authPrefs.getString(PREF_SERVER_LABEL, "");
        serverId = authPrefs.getString(PREF_SERVER_ID, "");
        manualMode = authPrefs.getBoolean(PREF_MANUAL, false);
        if (manualMode) {
            accountToken = "";
        }
        librarySort = SORT_RECENT.equals(authPrefs.getString(PREF_LIB_SORT, SORT_AZ))
                ? SORT_RECENT : SORT_AZ;

        root = new FrameLayout(activity);
        root.setBackgroundColor(Ui.BG);

        mainLayout = new LinearLayout(activity);
        mainLayout.setOrientation(LinearLayout.VERTICAL);
        mainLayout.setBackgroundColor(Ui.BG);

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(6), dp(14), dp(4));

        TextView back = pillButton("\u2190  Back", false);
        back.setContentDescription("Back to the screen that opened Plex");
        back.setOnClickListener(v -> {
            if (listener != null) {
                listener.onBack();
            }
        });
        header.addView(back, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));

        TextView title = Ui.headerTitle(activity, "Plex");
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        titleParams.leftMargin = dp(10);
        header.addView(title, titleParams);

        headerAction = pillButton("Refresh", false);
        headerAction.setContentDescription("Refresh Plex");
        headerAction.setOnClickListener(v -> refreshCurrent());
        header.addView(headerAction, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));

        TextView about = Ui.infoButton(activity, v -> {
            if (listener != null) {
                listener.onAbout();
            }
        });
        LinearLayout.LayoutParams aboutParams = new LinearLayout.LayoutParams(dp(Ui.BTN_HEIGHT), dp(Ui.BTN_HEIGHT));
        aboutParams.leftMargin = dp(8);
        header.addView(about, aboutParams);
        mainLayout.addView(header, new LinearLayout.LayoutParams(MATCH, WRAP));

        scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(8), dp(20), dp(28));
        scroll.addView(content, new FrameLayout.LayoutParams(MATCH, WRAP));
        mainLayout.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        root.addView(mainLayout, new FrameLayout.LayoutParams(MATCH, MATCH));

        detailHost = new FrameLayout(activity);
        detailHost.setBackgroundColor(Ui.BG);
        detailHost.setClickable(true);
        detailHost.setVisibility(View.GONE);
        root.addView(detailHost, new FrameLayout.LayoutParams(MATCH, MATCH));

        setupView = new LinearLayout(activity);
        setupView.setOrientation(LinearLayout.VERTICAL);
        setupContent = new LinearLayout(activity);
        setupContent.setOrientation(LinearLayout.VERTICAL);
        setupView.addView(setupContent, new LinearLayout.LayoutParams(MATCH, WRAP));

        render();
    }

    View getView() {
        return root;
    }

    /** Plex sign-in and server setup section, shown at the top of the Services tab. */
    View getSetupView() {
        return setupView;
    }

    /** True when a Plex server address and token are saved on this phone. */
    boolean isConnected() {
        return !serverUrl.isEmpty() && !serverToken.isEmpty();
    }

    String serverDisplayName() {
        return serverName;
    }

    interface SearchCallback {
        void onResult(List<PlexClient.Item> items, String error);
    }

    /** Searches the saved Plex server without changing the Plex tab. */
    void searchLibrary(final String query, final SearchCallback callback) {
        if (callback == null) {
            return;
        }
        if (!isConnected() || query == null || query.trim().isEmpty()) {
            callback.onResult(new ArrayList<PlexClient.Item>(), "");
            return;
        }
        final String url = serverUrl;
        final String token = serverToken;
        final String text = query.trim();
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    List<PlexClient.Item> found = null;
                    String message = "";
                    try {
                        found = PlexClient.search(url, token, clientId, text);
                    } catch (Exception e) {
                        message = "Couldn't search your Plex server. Check that it is still online.";
                    }
                    final List<PlexClient.Item> items = found;
                    final String error = message;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onResult(items, error);
                        }
                    });
                }
            });
        } catch (Exception e) {
            callback.onResult(null, "Couldn't search your Plex server. Try again.");
        }
    }

    /** Loads a Plex poster into a search result row, with the token in a header. */
    void loadItemImage(PlexClient.Item item, ImageView target) {
        if (item == null || target == null) {
            return;
        }
        String url = PlexClient.imageUrl(serverUrl, item.thumb);
        images.load(url, serverToken, target);
    }

    /** Opens a Plex search result in the Plex tab, loading the tab first if needed. */
    void openFromSearch(PlexClient.Item item) {
        if (item == null) {
            return;
        }
        if (libraries != null && !loading && !awaitingPin) {
            onItemTap(item);
        } else {
            pendingOpenItem = item;
        }
    }

    /** Plays a Plex search result in the app player. Loads the file first if the result has no part. */
    void playFromSearch(PlexClient.Item item) {
        playItem(item);
    }

    private boolean hasAccount() {
        return !manualMode && !accountToken.isEmpty();
    }

    void onShown() {
        if (awaitingPin) {
            pollPinNow();
            return;
        }
        if (!manualMode && accountToken.isEmpty()) {
            if (content.getChildCount() == 0) {
                render();
            }
            return;
        }
        if (serverUrl.isEmpty()) {
            if (hasAccount() && !loading && !startingPin && !selectingServer) {
                discoverServers();
            }
            return;
        }
        if (libraries == null && !loading && !selectingServer && error.isEmpty()) {
            loadLibrariesAndItems(selectedLibraryKey);
            return;
        }
        if (content.getChildCount() == 0) {
            render();
        }
    }

    void onResume() {
        if (awaitingPin) {
            pollPinNow();
            return;
        }
        if (hasAccount() && !loading && !startingPin && serverUrl.isEmpty()
                && !selectingServer && servers.isEmpty()) {
            discoverServers();
            return;
        }
        // Redraw so the Continue watching row shows the latest saved positions.
        if (libraries != null && !loading && !awaitingPin && !serverUrl.isEmpty()) {
            render(true);
        }
    }

    void shutdown() {
        seq++;
        detailSeq++;
        pinHandler.removeCallbacks(pinPoller);
    }

    boolean handleBack() {
        if (overlayShowing) {
            closeOverlay();
            return true;
        }
        if (currentShow != null) {
            currentShow = null;
            episodesSeason = "";
            episodesLoading = false;
            episodesError = "";
            episodes.clear();
            render();
            return true;
        }
        if (awaitingPin) {
            cancelSignIn();
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------------
    // Plex sign-in and server discovery
    // ---------------------------------------------------------------------

    private void startPlexSignIn() {
        if (startingPin || awaitingPin || loading) {
            return;
        }
        startingPin = true;
        loading = true;
        loadingText = "Starting Plex sign-in\u2026";
        error = "";
        render();
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    PlexClient.Pin pin = null;
                    Exception failure = null;
                    try {
                        pin = PlexClient.createPin(clientId);
                    } catch (Exception e) {
                        failure = e;
                    }
                    final PlexClient.Pin result = pin;
                    final Exception failed = failure;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            startingPin = false;
                            loading = false;
                            if (failed != null || result == null) {
                                awaitingPin = false;
                                error = "Could not start Plex sign-in. Check your internet connection and try again.";
                                render();
                                return;
                            }
                            awaitingPin = true;
                            pollingPin = false;
                            pinId = result.id;
                            pinAuthUrl = result.authUrl;
                            pinStartedAt = System.currentTimeMillis();
                            render();
                            openExternal(pinAuthUrl);
                            schedulePinPoll(3000);
                        }
                    });
                }
            });
        } catch (Exception e) {
            startingPin = false;
            loading = false;
            error = "Could not start Plex sign-in. Try again.";
            render();
        }
    }

    private void schedulePinPoll(long delayMs) {
        pinHandler.removeCallbacks(pinPoller);
        pinHandler.postDelayed(pinPoller, delayMs);
    }

    private void pollPinNow() {
        if (!awaitingPin || pollingPin) {
            return;
        }
        pollingPin = true;
        final long id = pinId;
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    String found = null;
                    Exception failure = null;
                    try {
                        found = PlexClient.pollPin(clientId, id);
                    } catch (Exception e) {
                        failure = e;
                    }
                    final String token = found;
                    final Exception failed = failure;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            pollingPin = false;
                            if (!awaitingPin || pinId != id) {
                                return;
                            }
                            if (token != null && !token.isEmpty()) {
                                awaitingPin = false;
                                pinHandler.removeCallbacks(pinPoller);
                                pinAuthUrl = "";
                                accountToken = token;
                                serverToken = "";
                                serverUrl = "";
                                serverName = "";
                                serverLabel = "";
                                libraries = null;
                                authPrefs.edit().putString(PREF_ACCOUNT_TOKEN, token).apply();
                                discoverServers();
                            } else if (failed != null) {
                                schedulePinPoll(4000);
                            } else {
                                schedulePinPoll(2500);
                            }
                        }
                    });
                }
            });
        } catch (Exception e) {
            pollingPin = false;
            schedulePinPoll(4000);
        }
    }

    private void cancelSignIn() {
        awaitingPin = false;
        startingPin = false;
        pollingPin = false;
        pinHandler.removeCallbacks(pinPoller);
        pinId = 0;
        pinAuthUrl = "";
        error = "";
        render();
    }

    private void discoverServers() {
        if (!hasAccount()) {
            render();
            return;
        }
        final int mySeq = ++seq;
        loading = true;
        loadingText = "Finding your Plex servers\u2026";
        error = "";
        selectingServer = true;
        servers = new ArrayList<>();
        libraries = null;
        items.clear();
        totalSize = 0;
        currentShow = null;
        episodes.clear();
        render();
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    List<PlexClient.Server> found = null;
                    Exception failure = null;
                    try {
                        found = PlexClient.getServers(clientId, accountToken);
                    } catch (Exception e) {
                        failure = e;
                    }
                    final List<PlexClient.Server> result = found;
                    final Exception failed = failure;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mySeq != seq) {
                                return;
                            }
                            loading = false;
                            selectingServer = true;
                            if (failed != null || result == null) {
                                error = "Couldn't get your Plex servers. Check your internet connection and try again.";
                                render();
                                return;
                            }
                            servers = result;
                            if (servers.isEmpty()) {
                                error = "No Plex Media Server was found on this Plex account. Make sure your server is signed in and available.";
                                render();
                            } else if (servers.size() == 1) {
                                chooseServer(servers.get(0));
                            } else {
                                error = "";
                                render();
                            }
                        }
                    });
                }
            });
        } catch (Exception e) {
            loading = false;
            error = "Couldn't get your Plex servers. Try again.";
            render();
        }
    }

    private void showServersAgain() {
        if (manualMode) {
            showManualDialog();
            return;
        }
        if (!hasAccount()) {
            signOut();
            return;
        }
        discoverServers();
    }

    private void chooseServer(final PlexClient.Server server) {
        if (server == null) {
            return;
        }
        final int mySeq = ++seq;
        loading = true;
        loadingText = "Connecting to " + server.name + "\u2026";
        error = "";
        selectingServer = false;
        render();

        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    final PlexClient.Connected connected =
                            PlexClient.connect(server, accountToken, clientId);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mySeq != seq) {
                                return;
                            }
                            loading = false;
                            if (connected == null) {
                                selectingServer = true;
                                error = "This Plex server is not reachable now. It may be local only. Connect this phone to your home Wi-Fi, or try again.";
                                render();
                                return;
                            }
                            if (connected.libraries.isEmpty()) {
                                selectingServer = true;
                                error = "Connected to \"" + server.name
                                        + "\", but it has no movie or TV libraries.";
                                render();
                                return;
                            }
                            manualMode = false;
                            accountToken = authPrefs.getString(PREF_ACCOUNT_TOKEN, accountToken);
                            serverToken = connected.server.accessToken;
                            serverUrl = connected.connection.uri;
                            serverName = connected.server.name;
                            serverLabel = connected.connection.label;
                            serverId = connected.server.clientIdentifier;
                            saveConnection();
                            error = "";
                            selectingServer = false;
                            libraries = connected.libraries;
                            PlexCache.saveLibraries(activity, serverKey(), connected.libraries);
                            selectedLibraryKey = libraries.get(0).key;
                            currentShow = null;
                            episodes.clear();
                            searchActive = false;
                            searchQuery = "";
                            items.clear();
                            totalSize = 0;
                            loadLibraryItems(selectedLibraryKey, true);
                        }
                    });
                }
            });
        } catch (Exception e) {
            loading = false;
            selectingServer = true;
            error = "Could not connect to that Plex server. Try again.";
            render();
        }
    }

    private void saveConnection() {
        authPrefs.edit()
                .putString(PREF_ACCOUNT_TOKEN, accountToken)
                .putString(PREF_SERVER_TOKEN, serverToken)
                .putString(PREF_SERVER_URL, serverUrl)
                .putString(PREF_SERVER_NAME, serverName)
                .putString(PREF_SERVER_LABEL, serverLabel)
                .putString(PREF_SERVER_ID, serverId)
                .putBoolean(PREF_MANUAL, manualMode)
                .apply();
    }

    private void showManualDialog() {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(6), dp(20), dp(4));

        TextView urlLabel = tv("Server URL", 12.5f, Ui.MUTED, true);
        box.addView(urlLabel, new LinearLayout.LayoutParams(MATCH, WRAP));

        final EditText urlInput = new EditText(activity);
        urlInput.setHint("http://192.168.1.50:32400");
        urlInput.setHintTextColor(Ui.DIM);
        urlInput.setTextColor(Ui.TEXT);
        urlInput.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
        urlInput.setSingleLine(true);
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setBackground(Ui.field());
        urlInput.setPadding(dp(12), 0, dp(12), 0);
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(MATCH, dp(48));
        inputParams.topMargin = dp(5);
        box.addView(urlInput, inputParams);

        TextView tokenLabel = tv("Plex token", 12.5f, Ui.MUTED, true);
        add(box, tokenLabel, MATCH, WRAP, 0, 14, 0, 0);

        final EditText tokenInput = new EditText(activity);
        tokenInput.setHint("X-Plex-Token");
        tokenInput.setHintTextColor(Ui.DIM);
        tokenInput.setTextColor(Ui.TEXT);
        tokenInput.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
        tokenInput.setSingleLine(true);
        tokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        tokenInput.setBackground(Ui.field());
        tokenInput.setPadding(dp(12), 0, dp(12), 0);
        LinearLayout.LayoutParams tokenParams = new LinearLayout.LayoutParams(MATCH, dp(48));
        tokenParams.topMargin = dp(5);
        box.addView(tokenInput, tokenParams);

        TextView note = tv("Use your Plex server address. A local address such as http://192.168.1.50:32400 works at home only. The token stays on this phone.",
                11.5f, Ui.DIM, false);
        note.setLineSpacing(0, 1.15f);
        add(box, note, MATCH, WRAP, 0, 10, 0, 0);

        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Use server URL and token")
                .setView(box)
                .setPositiveButton("Connect", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String url = PlexClient.normalizeServerUrl(urlInput.getText().toString());
            String token = tokenInput.getText().toString().trim();
            if (url.isEmpty() || token.isEmpty()) {
                Toast.makeText(activity, "Enter the server URL and token.", Toast.LENGTH_SHORT).show();
                return;
            }
            hideKeyboard(urlInput);
            dialog.dismiss();
            connectManual(url, token);
        }));
        dialog.show();
    }

    private void connectManual(final String url, final String token) {
        final int mySeq = ++seq;
        loading = true;
        loadingText = "Connecting to your Plex server\u2026";
        error = "";
        selectingServer = false;
        awaitingPin = false;
        libraries = null;
        items.clear();
        totalSize = 0;
        currentShow = null;
        episodes.clear();
        searchActive = false;
        searchQuery = "";
        render();
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    List<PlexClient.Library> found = null;
                    Exception failure = null;
                    try {
                        found = PlexClient.fetchLibraries(url, token, clientId);
                    } catch (Exception e) {
                        failure = e;
                    }
                    final List<PlexClient.Library> libs = found;
                    final Exception failed = failure;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mySeq != seq) {
                                return;
                            }
                            loading = false;
                            if (failed != null || libs == null) {
                                if (manualMode && !serverUrl.isEmpty()) {
                                    error = "Could not connect to the new Plex address. Your saved server is still set.";
                                } else {
                                    serverToken = "";
                                    serverUrl = "";
                                    error = "Could not connect to Plex at that URL with that token. Check the address and token. A local-only server works only on your home Wi-Fi.";
                                }
                                render();
                                return;
                            }
                            if (libs.isEmpty()) {
                                serverToken = "";
                                serverUrl = "";
                                error = "Connected, but this Plex server has no movie or TV libraries.";
                                render();
                                return;
                            }
                            manualMode = true;
                            accountToken = "";
                            serverId = "";
                            serverToken = token;
                            serverUrl = url;
                            serverName = "Plex Server";
                            serverLabel = "Manual server";
                            saveConnection();
                            error = "";
                            libraries = libs;
                            PlexCache.saveLibraries(activity, serverKey(), libs);
                            selectedLibraryKey = libs.get(0).key;
                            loadLibraryItems(selectedLibraryKey, true);
                        }
                    });
                }
            });
        } catch (Exception e) {
            loading = false;
            error = "Could not connect to that Plex server. Try again.";
            render();
        }
    }

    private void signOut() {
        seq++;
        detailSeq++;
        pinHandler.removeCallbacks(pinPoller);
        awaitingPin = false;
        startingPin = false;
        pollingPin = false;
        loading = false;
        selectingServer = false;
        accountToken = "";
        serverToken = "";
        serverUrl = "";
        serverName = "";
        serverLabel = "";
        serverId = "";
        manualMode = false;
        offline = false;
        PlexCache.clear(activity);
        servers = new ArrayList<>();
        libraries = null;
        selectedLibraryKey = "";
        items.clear();
        totalSize = 0;
        itemsLoading = false;
        itemsError = "";
        searchActive = false;
        searchQuery = "";
        currentShow = null;
        episodes.clear();
        episodesLoading = false;
        episodesError = "";
        overlayShowing = false;
        detailItem = null;
        offerLookups.clear();
        pendingOpenItem = null;
        error = "";
        detailHost.setVisibility(View.GONE);
        detailHost.removeAllViews();
        mainLayout.setVisibility(View.VISIBLE);
        authPrefs.edit()
                .remove(PREF_ACCOUNT_TOKEN)
                .remove(PREF_SERVER_TOKEN)
                .remove(PREF_SERVER_URL)
                .remove(PREF_SERVER_NAME)
                .remove(PREF_SERVER_LABEL)
                .remove(PREF_SERVER_ID)
                .remove(PREF_MANUAL)
                .apply();
        render();
    }

    // ---------------------------------------------------------------------
    // Server data loading
    // ---------------------------------------------------------------------

    private void refreshCurrent() {
        if (serverUrl.isEmpty() || serverToken.isEmpty()) {
            return;
        }
        if (currentShow != null) {
            loadEpisodes(currentShow);
        } else if (searchActive && !searchQuery.isEmpty()) {
            searchPlex(searchQuery);
        } else {
            loadLibrariesAndItems(selectedLibraryKey);
        }
    }

    private void loadLibrariesAndItems(final String preferredKey) {
        if (serverUrl.isEmpty() || serverToken.isEmpty()) {
            render();
            return;
        }
        final int mySeq = ++seq;
        final String cacheKey = serverKey();
        final String sort = librarySort;
        loading = true;

        loadingText = "Connecting to " + (serverName.isEmpty() ? "your Plex server" : serverName) + "\u2026";
        error = "";
        libraries = null;
        items.clear();
        totalSize = 0;
        itemsLoading = false;
        itemsError = "";
        currentShow = null;
        episodes.clear();
        episodesLoading = false;
        episodesError = "";
        episodesSeason = "";
        searchActive = false;
        searchQuery = "";
        onDeck.clear();
        onDeckLoaded = false;
        render();
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    List<PlexClient.Library> found = null;
                    Exception failure = null;
                    try {
                        found = PlexClient.fetchLibraries(serverUrl, serverToken, clientId);
                    } catch (Exception e) {
                        failure = e;
                    }
                    PlexClient.Connected again = null;
                    if ((found == null || found.isEmpty()) && hasAccount()) {
                        // The saved address may be local only. Find the server on the
                        // Plex account again and try its remote and relay addresses.
                        again = PlexClient.reconnect(accountToken, clientId, serverId, serverName);
                        if (again != null) {
                            found = again.libraries;
                            failure = null;
                        }
                    }
                    boolean fromCache = false;
                    PlexClient.Page savedPage = null;
                    String savedKey = "";
                    if (again == null && found == null) {
                        List<PlexClient.Library> saved = PlexCache.loadLibraries(activity, cacheKey);
                        if (!saved.isEmpty()) {
                            found = saved;
                            fromCache = true;
                            savedKey = preferredKey;
                            if (savedKey == null || !containsLibrary(saved, savedKey)) {
                                savedKey = saved.get(0).key;
                            }
                            savedPage = PlexCache.loadSection(activity, cacheKey,
                                    sectionCacheKey(savedKey, sort));
                        }
                    } else if (found != null && !found.isEmpty()) {
                        PlexCache.saveLibraries(activity, cacheKey, found);
                    }
                    final List<PlexClient.Library> libs = found;
                    final Exception failed = failure;
                    final PlexClient.Connected reconnected = again;
                    final boolean usedCache = fromCache;
                    final PlexClient.Page cachedPage = savedPage;
                    final String cachedKey = savedKey;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mySeq != seq) {
                                return;
                            }
                            loading = false;
                            if (reconnected != null) {
                                serverToken = reconnected.server.accessToken;
                                serverUrl = reconnected.connection.uri;
                                serverName = reconnected.server.name;
                                serverLabel = reconnected.connection.label;
                                saveConnection();
                            }
                            if (usedCache) {
                                offline = true;
                                error = "";
                                libraries = libs;
                                selectedLibraryKey = cachedKey;
                                items.clear();
                                totalSize = 0;
                                if (cachedPage != null) {
                                    totalSize = cachedPage.totalSize;
                                    items.addAll(cachedPage.items);
                                }
                                render();
                                return;
                            }
                            if (failed != null || libs == null) {
                                offline = false;
                                libraries = null;
                                pendingOpenItem = null;
                                error = connectErrorText(failed, isLocalServer());
                                render();
                                return;
                            }
                            if (libs.isEmpty()) {
                                libraries = null;
                                pendingOpenItem = null;
                                error = "Connected, but this Plex server has no movie or TV libraries.";
                                render();
                                return;
                            }
                            error = "";
                            offline = false;
                            libraries = libs;
                            String key = preferredKey;
                            if (key == null || !containsLibrary(libs, key)) {
                                key = libs.get(0).key;
                            }
                            selectedLibraryKey = key;
                            loadLibraryItems(key, true);
                            loadOnDeck();
                            if (pendingOpenItem != null) {
                                PlexClient.Item pending = pendingOpenItem;
                                pendingOpenItem = null;
                                onItemTap(pending);
                            }
                        }
                    });
                }
            });
        } catch (Exception e) {
            loading = false;
            error = "Couldn't connect to your Plex server. Try again.";
            render();
        }
    }

    private boolean containsLibrary(List<PlexClient.Library> libs, String key) {
        if (key == null) {
            return false;
        }
        for (PlexClient.Library library : libs) {
            if (key.equals(library.key)) {
                return true;
            }
        }
        return false;
    }

    private String connectErrorText(Exception failure, boolean localOnly) {
        String message = failure == null ? "" : failure.getMessage();
        if (message != null && (message.contains("401") || message.contains("403"))) {
            return "Plex refused the sign-in token. Sign in again or update the server token.";
        }
        if (localOnly) {
            return "This Plex server is local only. Connect this phone to your home Wi-Fi, then try again.";
        }
        return "Could not reach your Plex server. Make sure it is online and try again.";
    }

    /** True when the saved server address is a home-network address or a local connection. */
    private boolean isLocalServer() {
        if (serverLabel != null && serverLabel.startsWith("Local")) {
            return true;
        }
        String host = "";
        try {
            host = Uri.parse(PlexClient.normalizeServerUrl(serverUrl)).getHost();
        } catch (Exception ignored) {
            // Treated as not local below.
        }
        if (host == null || host.isEmpty()) {
            return false;
        }
        host = host.toLowerCase(Locale.US);
        if (host.equals("localhost") || host.endsWith(".local") || host.startsWith("127.")) {
            return true;
        }
        String[] parts = host.split("\\.");
        if (parts.length != 4) {
            return false;
        }
        try {
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            Integer.parseInt(parts[2]);
            Integer.parseInt(parts[3]);
            return a == 10
                    || (a == 192 && b == 168)
                    || (a == 172 && b >= 16 && b <= 31)
                    || (a == 169 && b == 254);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private void loadLibraryItems(final String sectionKey, final boolean replace) {
        if (sectionKey.isEmpty()) {
            render();
            return;
        }
        final int mySeq = ++seq;
        final String cacheKey = serverKey();
        final String sort = librarySort;
        final String sectionCacheKey = sectionCacheKey(sectionKey, sort);
        final int start = replace ? 0 : items.size();
        itemsLoading = true;
        if (replace) {
            items.clear();
            totalSize = 0;
            itemsError = "";
        }
        render(!replace);
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    PlexClient.Page page = null;
                    Exception failure = null;
                    try {
                        page = PlexClient.fetchSectionItems(serverUrl, serverToken, clientId,
                                sectionKey, start, PAGE_SIZE, sort);
                    } catch (Exception e) {
                        failure = e;
                    }
                    boolean fromCache = false;
                    if (page == null && replace) {
                        page = PlexCache.loadSection(activity, cacheKey, sectionCacheKey);
                        fromCache = page != null;
                        if (fromCache) {
                            failure = null;
                        }
                    } else if (page != null && replace) {
                        PlexCache.saveSection(activity, cacheKey, sectionCacheKey, page.items);
                    }
                    final PlexClient.Page result = page;
                    final Exception failed = failure;
                    final boolean usedCache = fromCache;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mySeq != seq) {
                                return;
                            }
                            itemsLoading = false;
                            if (failed != null || result == null) {
                                if (replace) {
                                    itemsError = offline
                                            ? "Your Plex server is offline. No items for this library were saved on this phone."
                                            : "Couldn't load items from this library. Check that your Plex server is still online.";
                                } else {
                                    Toast.makeText(activity, "Couldn't load more items.", Toast.LENGTH_SHORT).show();
                                }
                                render(!replace);
                                return;
                            }
                            offline = usedCache;
                            if (replace) {
                                items.clear();
                            }
                            totalSize = result.totalSize;
                            items.addAll(result.items);
                            render(!replace);
                        }
                    });
                }
            });
        } catch (Exception e) {
            itemsLoading = false;
            if (replace) {
                itemsError = "Couldn't load items from this library. Try again.";
            }
            render(!replace);
        }
    }

    private void loadEpisodes(final PlexClient.Item show) {
        if (show == null) {
            return;
        }
        final int mySeq = ++seq;
        final String cacheKey = serverKey();
        currentShow = show;
        episodes.clear();
        episodesSeason = "";
        episodesLoading = true;
        episodesError = "";
        searchActive = false;
        render();
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    List<PlexClient.Item> found = null;
                    Exception failure = null;
                    try {
                        found = PlexClient.fetchShowEpisodes(serverUrl, serverToken, clientId,
                                show.ratingKey);
                    } catch (Exception e) {
                        failure = e;
                    }
                    boolean fromCache = false;
                    if (found == null) {
                        List<PlexClient.Item> saved = PlexCache.loadEpisodes(activity, cacheKey,
                                show.ratingKey);
                        if (!saved.isEmpty()) {
                            found = saved;
                            failure = null;
                            fromCache = true;
                        }
                    } else {
                        PlexCache.saveEpisodes(activity, cacheKey, show.ratingKey, found);
                    }
                    final List<PlexClient.Item> result = found;
                    final Exception failed = failure;
                    final boolean usedCache = fromCache;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mySeq != seq) {
                                return;
                            }
                            episodesLoading = false;
                            if (failed != null || result == null) {
                                episodesError = offline
                                        ? "Your Plex server is offline. No episodes for this show were saved on this phone."
                                        : "Couldn't load episodes. Check that your Plex server is still online.";
                                render();
                                return;
                            }
                            offline = usedCache;
                            episodes.clear();
                            episodes.addAll(result);
                            render();
                        }
                    });
                }
            });
        } catch (Exception e) {
            episodesLoading = false;
            episodesError = "Couldn't load episodes. Try again.";
            render();
        }
    }

    private void searchPlex(final String query) {
        final int mySeq = ++seq;
        searchActive = true;
        searchQuery = query;
        currentShow = null;
        items.clear();
        totalSize = 0;
        itemsLoading = true;
        itemsError = "";
        render();
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    List<PlexClient.Item> found = null;
                    Exception failure = null;
                    try {
                        found = PlexClient.search(serverUrl, serverToken, clientId, query);
                    } catch (Exception e) {
                        failure = e;
                    }
                    final List<PlexClient.Item> result = found;
                    final Exception failed = failure;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (mySeq != seq) {
                                return;
                            }
                            itemsLoading = false;
                            if (failed != null || result == null) {
                                itemsError = offline
                                        ? "Your Plex server is offline. Search needs the server. Your saved items are still here."
                                        : "Couldn't search your Plex server. Check that it is still online.";
                                render();
                                return;
                            }
                            items.clear();
                            items.addAll(result);
                            totalSize = result.size();
                            render();
                        }
                    });
                }
            });
        } catch (Exception e) {
            itemsLoading = false;
            itemsError = "Couldn't search your Plex server. Try again.";
            render();
        }
    }

    // ---------------------------------------------------------------------
    // Rendering
    // ---------------------------------------------------------------------

    private void render() {
        render(false);
    }

    private void render(boolean keepScroll) {
        if (mainLayout == null || content == null) {
            return;
        }
        renderSetup();
        final int oldScrollY = scroll.getScrollY();
        content.removeAllViews();

        if (awaitingPin || (!manualMode && accountToken.isEmpty())
                || (!manualMode && (selectingServer || serverUrl.isEmpty()))) {
            addNotSetUp(content);
        } else if (loading) {
            content.addView(buildLoadingRow(loadingText), new LinearLayout.LayoutParams(MATCH, WRAP));
        } else if (libraries == null) {
            if (error.isEmpty()) {
                content.addView(buildLoadingRow("Connecting to your Plex server\u2026"),
                        new LinearLayout.LayoutParams(MATCH, WRAP));
            } else {
                addConnectError(content);
            }
        } else {
            addLibraryScreen(content);
        }

        final boolean keep = keepScroll;
        scroll.post(() -> scroll.scrollTo(0, keep ? oldScrollY : 0));
    }

    /** Draws the Plex setup section that the Services tab shows at the top. */
    private void renderSetup() {
        if (setupContent == null) {
            return;
        }
        setupContent.removeAllViews();
        if (awaitingPin) {
            addPinPending(setupContent);
        } else if (loading || startingPin) {
            setupContent.addView(buildLoadingRow(loadingText), new LinearLayout.LayoutParams(MATCH, WRAP));
        } else if (!manualMode && accountToken.isEmpty()) {
            addSignedOut(setupContent);
        } else if (!manualMode && (selectingServer || serverUrl.isEmpty())) {
            addServerPicker(setupContent);
        } else {
            addConnectedSetup(setupContent);
        }
        if (listener != null) {
            listener.onSetupChanged();
        }
    }

    /** Setup card for a Plex server that is ready: open Plex, change server, or sign out. */
    private void addConnectedSetup(LinearLayout parent) {
        LinearLayout card = cardBox();
        card.setPadding(dp(14), dp(12), dp(14), dp(12));

        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(activity);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(Ui.GREEN);
        dot.setBackground(dotBg);
        top.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));

        TextView name = tv(serverName.isEmpty() ? "Plex server" : serverName, 15, Ui.TEXT, true);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        Ui.fit(name, 8f);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        nameParams.leftMargin = dp(8);
        top.addView(name, nameParams);
        card.addView(top, new LinearLayout.LayoutParams(MATCH, WRAP));

        String status = serverLabel.isEmpty() ? "Connected" : serverLabel + " \u00B7 Connected";
        TextView label = tv(status, 11.5f, Ui.MUTED, false);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        Ui.fit(label, 8f);
        add(card, label, MATCH, WRAP, 16, 4, 0, 0);

        TextView open = pillButton("Open Plex", true);
        open.setContentDescription("Open your Plex library");
        open.setOnClickListener(v -> {
            if (listener != null) {
                listener.onOpenPlex();
            }
        });
        add(card, open, MATCH, dp(Ui.BTN_HEIGHT), 0, 10, 0, 0);
        add(parent, card, MATCH, WRAP, 0, 0, 0, 0);

        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        TextView change = pillButton("Change server", false);
        change.setContentDescription("Change Plex server");
        change.setOnClickListener(v -> showServersAgain());
        actions.addView(change, new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f));
        TextView out = pillButton("Sign out", false);
        out.setContentDescription("Sign out of Plex");
        out.setOnClickListener(v -> signOut());
        LinearLayout.LayoutParams outParams = new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f);
        outParams.leftMargin = dp(8);
        actions.addView(out, outParams);
        add(parent, actions, MATCH, WRAP, 0, 9, 0, 0);

        TextView manual = pillButton("Use server URL and token", false);
        manual.setOnClickListener(v -> showManualDialog());
        add(parent, manual, MATCH, dp(Ui.BTN_HEIGHT), 0, 9, 0, 0);
    }

    /** Browse screen when Plex is not set up yet: point to the Services tab. */
    private void addNotSetUp(LinearLayout parent) {
        String title = awaitingPin ? "Plex sign-in is waiting" : "Plex is not set up yet";
        String body = awaitingPin
                ? "Approve the Plex sign-in on the Services tab, then come back here."
                : "Connect your Plex account or server on the Services tab. Then your Plex libraries show here and in Search.";
        LinearLayout card = messageCard(title, body, "Open Services", () -> {
            if (listener != null) {
                listener.onOpenServices();
            }
        });
        add(parent, card, MATCH, WRAP, 0, 12, 0, 0);
    }

    private void addSignedOut(LinearLayout parent) {
        if (!error.isEmpty()) {
            add(parent, banner(error, Ui.RED), MATCH, WRAP, 0, 10, 0, 0);
        }

        LinearLayout card = cardBox();
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        TextView title = tv("Your Plex library, in one place", 21, Ui.TEXT, true);
        add(card, title, MATCH, WRAP, 0, 6, 0, 0);

        TextView body = tv("Sign in with your Plex account. Field of Streams finds your Plex Media Server, shows your libraries, and plays your movies and shows here.",
                13.5f, Ui.MUTED, false);
        body.setLineSpacing(0, 1.15f);
        add(card, body, MATCH, WRAP, 0, 8, 0, 0);

        addBullet(card, "Browse your movie and TV libraries.");
        addBullet(card, "Search your Plex server.");
        addBullet(card, "Play direct-play videos inside the app.");

        TextView note = tv("Plex sign-in happens on plex.tv. Field of Streams never sees your Plex password. Your Plex token stays on this phone.",
                11.5f, Ui.DIM, false);
        note.setLineSpacing(0, 1.15f);
        add(card, note, MATCH, WRAP, 0, 12, 0, 0);
        add(parent, card, MATCH, WRAP, 0, 12, 0, 0);

        TextView signIn = pillButton("Sign in with Plex", true);
        signIn.setOnClickListener(v -> startPlexSignIn());
        add(parent, signIn, MATCH, dp(Ui.BTN_HEIGHT), 0, 14, 0, 0);

        TextView manual = pillButton("Use server URL and token", false);
        manual.setOnClickListener(v -> showManualDialog());
        add(parent, manual, MATCH, dp(Ui.BTN_HEIGHT), 0, 9, 0, 0);

        TextView footer = tv("Plex is a trademark of Plex, Inc. Field of Streams is not affiliated with Plex.",
                11, Ui.DIM, false);
        footer.setGravity(Gravity.CENTER);
        footer.setLineSpacing(0, 1.18f);
        add(parent, footer, MATCH, WRAP, 0, 18, 0, 0);
    }

    private void addBullet(LinearLayout parent, String text) {
        TextView bullet = tv("\u2022  " + text, 13, Ui.MUTED, false);
        bullet.setLineSpacing(0, 1.12f);
        add(parent, bullet, MATCH, WRAP, 0, 6, 0, 0);
    }

    private void addPinPending(LinearLayout parent) {
        LinearLayout card = cardBox();
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.addView(Ui.eyebrow(activity, "PLEX SIGN-IN"), new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView title = tv("Approve sign-in in your browser", 20, Ui.TEXT, true);
        add(card, title, MATCH, WRAP, 0, 6, 0, 0);

        TextView body = tv("A Plex sign-in page should open in your browser. Approve Field of Streams there. This screen updates when you finish.",
                13.5f, Ui.MUTED, false);
        body.setLineSpacing(0, 1.15f);
        add(card, body, MATCH, WRAP, 0, 8, 0, 0);

        LinearLayout waiting = new LinearLayout(activity);
        waiting.setOrientation(LinearLayout.HORIZONTAL);
        waiting.setGravity(Gravity.CENTER_VERTICAL);
        ProgressBar progress = new ProgressBar(activity);
        progress.setIndeterminate(true);
        if (progress.getIndeterminateDrawable() != null) {
            progress.getIndeterminateDrawable().setColorFilter(Ui.ACCENT, PorterDuff.Mode.SRC_IN);
        }
        waiting.addView(progress, new LinearLayout.LayoutParams(dp(22), dp(22)));
        TextView waitingText = tv("Waiting for approval\u2026", 13, Ui.ACCENT, true);
        LinearLayout.LayoutParams waitingParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        waitingParams.leftMargin = dp(10);
        waiting.addView(waitingText, waitingParams);
        add(card, waiting, MATCH, WRAP, 0, 14, 0, 0);

        TextView note = tv("Sign-in happens on plex.tv. Field of Streams never sees your Plex password.",
                11.5f, Ui.DIM, false);
        note.setLineSpacing(0, 1.15f);
        add(card, note, MATCH, WRAP, 0, 12, 0, 0);
        add(parent, card, MATCH, WRAP, 0, 12, 0, 0);

        TextView open = pillButton("Open Plex sign-in", true);
        open.setOnClickListener(v -> openExternal(pinAuthUrl));
        add(parent, open, MATCH, dp(Ui.BTN_HEIGHT), 0, 14, 0, 0);

        LinearLayout buttons = new LinearLayout(activity);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        TextView check = pillButton("Check now", false);
        check.setOnClickListener(v -> pollPinNow());
        buttons.addView(check, new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f));
        TextView cancel = pillButton("Cancel", false);
        cancel.setOnClickListener(v -> cancelSignIn());
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f);
        cancelParams.leftMargin = dp(8);
        buttons.addView(cancel, cancelParams);
        add(parent, buttons, MATCH, WRAP, 0, 9, 0, 0);
    }

    private void addServerPicker(LinearLayout parent) {
        if (!error.isEmpty()) {
            add(parent, banner(error, Ui.RED), MATCH, WRAP, 0, 10, 0, 0);
        }
        if (servers.isEmpty()) {
            LinearLayout card = messageCard("No Plex servers found",
                    "Make sure your Plex Media Server is signed in and online, then refresh. You can also enter a server URL and token directly.",
                    "Find servers again", () -> discoverServers());
            add(parent, card, MATCH, WRAP, 0, 12, 0, 0);
        } else {
            TextView title = tv("Choose your Plex server", 20, Ui.TEXT, true);
            add(parent, title, MATCH, WRAP, 0, 14, 0, 0);
            TextView body = tv("Pick the server that holds your movies and shows.", 13, Ui.MUTED, false);
            add(parent, body, MATCH, WRAP, 0, 4, 0, 0);

            for (final PlexClient.Server server : servers) {
                LinearLayout card = new LinearLayout(activity);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(Ui.cardRipple());
                card.setPadding(dp(14), dp(12), dp(14), dp(12));
                card.setClickable(true);
                card.setFocusable(true);
                card.setOnClickListener(v -> chooseServer(server));

                card.addView(tv(server.name, 15.5f, Ui.TEXT, true),
                        new LinearLayout.LayoutParams(MATCH, WRAP));
                int count = server.connections.size();
                String sub = (server.owned ? "Owned by you" : "Shared with you") + " \u00B7 "
                        + count + (count == 1 ? " connection" : " connections");
                TextView subView = tv(sub, 11.5f, Ui.MUTED, false);
                add(card, subView, MATCH, WRAP, 0, 4, 0, 0);
                add(parent, card, MATCH, WRAP, 0, 10, 0, 0);
            }
        }

        if (!servers.isEmpty()) {
            LinearLayout buttons = new LinearLayout(activity);
            buttons.setOrientation(LinearLayout.HORIZONTAL);
            TextView refresh = pillButton("Refresh servers", false);
            refresh.setOnClickListener(v -> discoverServers());
            buttons.addView(refresh, new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f));
            TextView out = pillButton("Sign out", false);
            out.setOnClickListener(v -> signOut());
            LinearLayout.LayoutParams outParams = new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f);
            outParams.leftMargin = dp(8);
            buttons.addView(out, outParams);
            add(parent, buttons, MATCH, WRAP, 0, 14, 0, 0);
        } else {
            TextView out = pillButton("Sign out", false);
            out.setOnClickListener(v -> signOut());
            add(parent, out, MATCH, dp(Ui.BTN_HEIGHT), 0, 9, 0, 0);
        }

        TextView manual = pillButton("Use server URL and token", false);
        manual.setOnClickListener(v -> showManualDialog());
        add(parent, manual, MATCH, dp(Ui.BTN_HEIGHT), 0, 9, 0, 0);
    }

    private void addConnectError(LinearLayout parent) {
        LinearLayout card = messageCard("Could not load your Plex server",
                error.isEmpty() ? "Make sure your Plex server is online and this phone is on the same network." : error,
                "Try again", () -> loadLibrariesAndItems(selectedLibraryKey));
        add(parent, card, MATCH, WRAP, 0, 12, 0, 0);
        TextView note = tv("Change server or sign out on the Services tab.", 11.5f, Ui.DIM, false);
        add(parent, note, MATCH, WRAP, 0, 10, 0, 0);
    }

    private void addLibraryScreen(LinearLayout parent) {
        addServerCard(parent);

        if (offline && currentShow == null && !searchActive && !items.isEmpty()) {
            add(parent, banner("Your Plex server is offline. Showing the items saved from your last visit.", Ui.ACCENT),
                    MATCH, WRAP, 0, 0, 0, 0);
        }

        if (currentShow != null) {
            addShowSection(parent);
            return;
        }

        if (!searchActive) {
            addContinueRow(parent);
        }
        addSearchRow(parent);
        addLibraryChips(parent);
        if (!searchActive) {
            addSortChips(parent);
        }

        if (searchActive) {
            addSearchSummary(parent);
            if (itemsLoading) {
                parent.addView(buildLoadingRow("Searching your Plex server\u2026"),
                        marginParams(12));
            } else if (!itemsError.isEmpty()) {
                add(parent, messageCard("Plex search failed", itemsError, "Try again",
                        () -> searchPlex(searchQuery)), MATCH, WRAP, 0, 12, 0, 0);
            } else if (items.isEmpty()) {
                add(parent, messageCard("No Plex matches",
                        "No movies, shows, or episodes on your Plex server match \u201C" + searchQuery + "\u201D.",
                        "Clear search", () -> clearSearch()), MATCH, WRAP, 0, 12, 0, 0);
            } else {
                addSearchList(parent, items);
            }
            return;
        }

        if (itemsLoading && items.isEmpty()) {
            parent.addView(buildLoadingRow("Loading items from this library\u2026"), marginParams(12));
            return;
        }
        if (!itemsError.isEmpty() && items.isEmpty()) {
            add(parent, messageCard("Couldn't load this library", itemsError, "Try again",
                    () -> loadLibraryItems(selectedLibraryKey, true)), MATCH, WRAP, 0, 12, 0, 0);
            return;
        }
        if (items.isEmpty()) {
            if (offline) {
                add(parent, messageCard("No saved items",
                        "Your Plex server is offline. This library was not saved on this phone.",
                        "Try again", () -> loadLibraryItems(selectedLibraryKey, true)),
                        MATCH, WRAP, 0, 12, 0, 0);
            } else {
                add(parent, messageCard("This library is empty",
                        "No movies or shows were found in this Plex library.", null, null),
                        MATCH, WRAP, 0, 12, 0, 0);
            }
            return;
        }

        TextView count = tv("Showing " + items.size()
                        + (totalSize > items.size() ? " of " + totalSize : "") + " items",
                11.5f, Ui.DIM, false);
        add(parent, count, MATCH, WRAP, 2, 12, 0, 0);
        addPosterGrid(parent, items);

        if (items.size() < totalSize) {
            TextView more = pillButton(itemsLoading ? "Loading\u2026" : "Load more", false);
            more.setEnabled(!itemsLoading);
            more.setOnClickListener(v -> loadLibraryItems(selectedLibraryKey, false));
            add(parent, more, MATCH, dp(Ui.BTN_HEIGHT), 0, 14, 0, 0);
        }
    }

    private void addServerCard(LinearLayout parent) {
        LinearLayout card = cardBox();
        card.setPadding(dp(12), dp(12), dp(12), dp(12));

        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(activity);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(offline ? Ui.ACCENT : Ui.GREEN);
        dot.setBackground(dotBg);
        top.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));

        TextView name = tv(serverName.isEmpty() ? "Plex server" : serverName, 15, Ui.TEXT, true);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        Ui.fit(name, 8f);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        nameParams.leftMargin = dp(8);
        top.addView(name, nameParams);
        card.addView(top, new LinearLayout.LayoutParams(MATCH, WRAP));

        String status = offline ? "Offline \u00B7 Saved items"
                : serverLabel.isEmpty() ? "Connected" : serverLabel + " \u00B7 Connected";
        TextView label = tv(status, 11.5f, Ui.MUTED, false);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        Ui.fit(label, 8f);
        add(card, label, MATCH, WRAP, 16, 4, 0, 0);
        add(parent, card, MATCH, WRAP, 0, 10, 0, 0);
    }

    private void addSearchRow(LinearLayout parent) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        final EditText input = new EditText(activity);
        Ui.hint(input, "Search your Plex");
        input.setHintTextColor(Ui.DIM);
        input.setTextColor(Ui.TEXT);
        input.setText(searchQuery);
        input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setBackground(Ui.field());
        input.setPadding(dp(12), 0, dp(10), 0);
        input.setContentDescription("Search your Plex");
        input.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                runSearchFromInput(input);
                return true;
            }
            return false;
        });
        row.addView(input, new LinearLayout.LayoutParams(0, dp(48), 1f));

        TextView search = pillButton("Search", true);
        search.setOnClickListener(v -> runSearchFromInput(input));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(WRAP, dp(48));
        searchParams.leftMargin = dp(8);
        row.addView(search, searchParams);
        add(parent, row, MATCH, WRAP, 0, 12, 0, 0);
    }

    private void runSearchFromInput(EditText input) {
        String query = input.getText() == null ? "" : input.getText().toString().trim();
        hideKeyboard(input);
        if (query.length() > 100) {
            query = query.substring(0, 100).trim();
        }
        if (query.isEmpty()) {
            clearSearch();
            return;
        }
        currentShow = null;
        searchPlex(query);
    }

    private void clearSearch() {
        searchActive = false;
        searchQuery = "";
        itemsError = "";
        currentShow = null;
        if (!selectedLibraryKey.isEmpty()) {
            loadLibraryItems(selectedLibraryKey, true);
        } else {
            render();
        }
    }

    private void addLibraryChips(LinearLayout parent) {
        if (libraries == null || libraries.isEmpty()) {
            return;
        }
        final HorizontalScrollView scroller = new HorizontalScrollView(activity);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(12), 0, dp(2));

        for (final PlexClient.Library library : libraries) {
            final boolean selected = library.key.equals(selectedLibraryKey) && !searchActive;
            TextView chip = Ui.button(activity, library.title, 12,
                    selected ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
            chip.setContentDescription(library.title + (selected ? ", selected" : ""));
            chip.setOnClickListener(v -> {
                if (!library.key.equals(selectedLibraryKey) || searchActive || currentShow != null) {
                    selectedLibraryKey = library.key;
                    searchActive = false;
                    searchQuery = "";
                    currentShow = null;
                    episodesSeason = "";
                    episodes.clear();
                    loadLibraryItems(library.key, true);
                }
            });
            if (selected) {
                chip.post(() -> scroller.scrollTo(Math.max(0, chip.getLeft() - dp(16)), 0));
            }
            LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(WRAP, dp(Ui.CHIP_HEIGHT));
            chipParams.rightMargin = dp(8);
            row.addView(chip, chipParams);
        }
        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        parent.addView(scroller, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    /** Sort chips for library items: A to Z or Recently added. */
    private void addSortChips(LinearLayout parent) {
        HorizontalScrollView scroller = new HorizontalScrollView(activity);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(10), 0, dp(2));
        addSortChip(row, "A to Z", SORT_AZ);
        addSortChip(row, "Recently added", SORT_RECENT);
        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        parent.addView(scroller, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void addSortChip(LinearLayout row, String label, final String sort) {
        final boolean selected = sort.equals(librarySort);
        TextView chip = Ui.button(activity, label, 12,
                selected ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        chip.setContentDescription(label + (selected ? ", selected" : ""));
        chip.setOnClickListener(v -> {
            if (sort.equals(librarySort)) {
                return;
            }
            librarySort = sort;
            authPrefs.edit().putString(PREF_LIB_SORT, sort).apply();
            if (!selectedLibraryKey.isEmpty()) {
                loadLibraryItems(selectedLibraryKey, true);
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP, dp(Ui.CHIP_HEIGHT));
        params.rightMargin = dp(8);
        row.addView(chip, params);
    }

    /** Saved library cache name. A to Z keeps the old name, so saved lists still work. */
    private static String sectionCacheKey(String sectionKey, String sort) {
        return SORT_RECENT.equals(sort) ? sectionKey + "|recent" : sectionKey;
    }

    private void addSearchSummary(LinearLayout parent) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        add(parent, row, MATCH, WRAP, 0, 12, 0, 0);

        TextView label = tv("Plex results for \u201C" + searchQuery + "\u201D", 12.5f, Ui.MUTED, false);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        Ui.fit(label, 8f);
        row.addView(label, new LinearLayout.LayoutParams(0, WRAP, 1f));

        TextView clear = pillButton("Clear", false);
        clear.setOnClickListener(v -> clearSearch());
        row.addView(clear, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_SMALL)));
    }

    private void addPosterGrid(LinearLayout parent, List<PlexClient.Item> list) {
        LinearLayout row = null;
        for (int i = 0; i < list.size(); i++) {
            int column = i % 3;
            if (column == 0) {
                row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(MATCH, WRAP);
                rowParams.topMargin = dp(8);
                parent.addView(row, rowParams);
            }
            LinearLayout.LayoutParams cellParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
            if (column != 0) {
                cellParams.leftMargin = dp(7);
            }
            row.addView(buildPosterCell(list.get(i)), cellParams);
        }
        if (row != null) {
            int remainder = list.size() % 3;
            for (int i = remainder; i != 0 && i < 3; i++) {
                View spacer = new View(activity);
                LinearLayout.LayoutParams spacerParams = new LinearLayout.LayoutParams(0, 1, 1f);
                spacerParams.leftMargin = dp(7);
                row.addView(spacer, spacerParams);
            }
        }
    }

    private LinearLayout buildPosterCell(final PlexClient.Item item) {
        LinearLayout cell = new LinearLayout(activity);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setPadding(dp(3), dp(3), dp(3), dp(5));
        cell.setBackground(Ui.ripple(Ui.rounded(Ui.R_CONTROL, Color.TRANSPARENT, 0, 0), 0x22FFFFFF));
        cell.setClickable(true);
        cell.setFocusable(true);
        cell.setOnClickListener(v -> onItemTap(item));

        cell.addView(imageBox(item), new LinearLayout.LayoutParams(MATCH, dp(156)));
        TextView title = tv(item.title, 12.5f, Ui.TEXT, true);
        title.setLineSpacing(0, 1.05f);
        int titleHeight = Ui.fitLines(title, 12.5f, 2, 7f);
        add(cell, title, MATCH, titleHeight, 0, 6, 0, 0);

        TextView meta = tv(itemMeta(item), 11, Ui.MUTED, false);
        add(cell, meta, MATCH, WRAP, 0, 2, 0, 0);
        return cell;
    }

    private FrameLayout imageBox(PlexClient.Item item) {
        return imageBox(item.title.isEmpty() ? item.showTitle : item.title, item.thumb);
    }

    private FrameLayout imageBox(String name, String thumb) {
        FrameLayout box = new FrameLayout(activity);
        int color = POSTER_COLORS[(name.hashCode() & 0x7fffffff) % POSTER_COLORS.length];
        box.setBackground(Ui.rounded(Ui.R_CONTROL, color, 0, 0));
        box.setClipToOutline(true);

        TextView placeholder = tv(initials(name), 17, 0x99FFFFFF, true);
        placeholder.setGravity(Gravity.CENTER);
        placeholder.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.addView(placeholder, new FrameLayout.LayoutParams(MATCH, MATCH));

        ImageView image = new ImageView(activity);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        box.addView(image, new FrameLayout.LayoutParams(MATCH, MATCH));
        String url = PlexClient.imageUrl(serverUrl, thumb);
        images.load(url, serverToken, image);
        return box;
    }

    private void onItemTap(PlexClient.Item item) {
        if (item.isShow()) {
            loadEpisodes(item);
        } else {
            openMovieDetail(item);
        }
    }

    private void addSearchList(LinearLayout parent, List<PlexClient.Item> list) {
        for (final PlexClient.Item item : list) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Ui.cardRipple());
            row.setPadding(dp(10), dp(10), dp(10), dp(10));
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> onItemTap(item));

            row.addView(imageBox(item), new LinearLayout.LayoutParams(dp(64), dp(88)));

            LinearLayout column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
            columnParams.leftMargin = dp(12);
            row.addView(column, columnParams);

            TextView title = tv(item.title, 14.5f, Ui.TEXT, true);
            int titleHeight = Ui.fitLines(title, 14.5f, 2, 8f);
            column.addView(title, new LinearLayout.LayoutParams(MATCH, titleHeight));

            TextView meta = tv(itemMeta(item), 11.5f, Ui.MUTED, false);
            add(column, meta, MATCH, WRAP, 0, 3, 0, 0);

            String summary = cleanSummary(item.summary);
            if (!summary.isEmpty()) {
                TextView overview = tv(summary, 12, Ui.MUTED, false);
                overview.setMaxLines(2);
                overview.setEllipsize(TextUtils.TruncateAt.END);
                overview.setLineSpacing(0, 1.12f);
                add(column, overview, MATCH, WRAP, 0, 5, 0, 0);
            }

            if (item.isEpisode()) {
                TextView play = pillButton("Play", true);
                play.setOnClickListener(v -> playItem(item));
                LinearLayout.LayoutParams playParams = new LinearLayout.LayoutParams(WRAP, dp(34));
                playParams.leftMargin = dp(8);
                row.addView(play, playParams);
            }
            add(parent, row, MATCH, WRAP, 0, 9, 0, 0);
        }
    }

    private void addShowSection(LinearLayout parent) {
        final PlexClient.Item show = currentShow;
        if (show == null) {
            return;
        }
        TextView back = pillButton("\u2190  Back", false);
        back.setOnClickListener(v -> {
            currentShow = null;
            episodesSeason = "";
            episodesLoading = false;
            episodesError = "";
            episodes.clear();
            render();
        });
        add(parent, back, WRAP, dp(38), 0, 12, 0, 0);

        TextView heading = tv(show.title, 21, Ui.TEXT, true);
        add(parent, heading, MATCH, WRAP, 0, 12, 0, 0);

        String metaText = show.year.isEmpty() ? "Episodes" : show.year + " \u00B7 Episodes";
        add(parent, tv(metaText, 12, Ui.MUTED, false), MATCH, WRAP, 0, 4, 0, 0);

        addOffersSection(parent, show, true);

        if (offline && !episodesLoading && !episodes.isEmpty()) {
            add(parent, banner("Your Plex server is offline. These episodes are saved from your last visit.", Ui.ACCENT),
                    MATCH, WRAP, 0, 10, 0, 0);
        }

        if (episodesLoading) {
            parent.addView(buildLoadingRow("Loading episodes\u2026"), marginParams(14));
            return;
        }
        if (!episodesError.isEmpty()) {
            add(parent, messageCard("Couldn't load episodes", episodesError, "Try again",
                    () -> loadEpisodes(show)), MATCH, WRAP, 0, 14, 0, 0);
            return;
        }
        if (episodes.isEmpty()) {
            if (offline) {
                add(parent, messageCard("No saved episodes",
                        "Your Plex server is offline. No episodes for this show were saved on this phone.", null, null),
                        MATCH, WRAP, 0, 14, 0, 0);
            } else {
                add(parent, messageCard("No episodes found",
                        "This show has no playable episodes on your Plex server.", null, null),
                        MATCH, WRAP, 0, 14, 0, 0);
            }
            return;
        }
        addSeasonChips(parent);
        for (final PlexClient.Item episode : visibleEpisodes()) {
            add(parent, buildEpisodeCard(episode), MATCH, WRAP, 0, 9, 0, 0);
        }
    }

    /** Season chips on a show screen. Shown only when the show has more than one season. */
    private void addSeasonChips(LinearLayout parent) {
        final List<Integer> seasons = episodeSeasons();
        if (seasons.size() < 2) {
            episodesSeason = "";
            return;
        }
        boolean found = episodesSeason.isEmpty();
        for (Integer season : seasons) {
            if (String.valueOf(season).equals(episodesSeason)) {
                found = true;
                break;
            }
        }
        if (!found) {
            episodesSeason = "";
        }
        HorizontalScrollView scroller = new HorizontalScrollView(activity);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(10), 0, dp(2));
        addSeasonChip(row, "All", episodesSeason.isEmpty(), () -> {
            if (!episodesSeason.isEmpty()) {
                episodesSeason = "";
                render(true);
            }
        });
        for (final Integer season : seasons) {
            final String value = String.valueOf(season);
            addSeasonChip(row, seasonLabel(season), value.equals(episodesSeason), () -> {
                if (!value.equals(episodesSeason)) {
                    episodesSeason = value;
                    render(true);
                }
            });
        }
        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        add(parent, scroller, MATCH, WRAP, 0, 2, 0, 0);
    }

    private void addSeasonChip(LinearLayout row, String label, boolean selected, Runnable onTap) {
        TextView chip = Ui.button(activity, label, 12,
                selected ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        chip.setContentDescription(label + (selected ? ", selected" : ""));
        chip.setOnClickListener(v -> onTap.run());
        LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(WRAP, dp(Ui.CHIP_HEIGHT));
        chipParams.rightMargin = dp(8);
        row.addView(chip, chipParams);
    }

    /** Distinct season numbers in the loaded episode list, lowest first. */
    private List<Integer> episodeSeasons() {
        Set<Integer> found = new LinkedHashSet<>();
        for (PlexClient.Item episode : episodes) {
            if (episode != null && episode.seasonIndex >= 0) {
                found.add(episode.seasonIndex);
            }
        }
        List<Integer> seasons = new ArrayList<>(found);
        Collections.sort(seasons);
        return seasons;
    }

    private static String seasonLabel(int season) {
        return season == 0 ? "Specials" : "Season " + season;
    }

    /** Episodes for the chosen season chip, or every episode for All. */
    private List<PlexClient.Item> visibleEpisodes() {
        if (episodesSeason.isEmpty()) {
            return episodes;
        }
        List<PlexClient.Item> list = new ArrayList<>();
        for (PlexClient.Item episode : episodes) {
            if (episode != null && String.valueOf(episode.seasonIndex).equals(episodesSeason)) {
                list.add(episode);
            }
        }
        return list;
    }

    private LinearLayout buildEpisodeCard(final PlexClient.Item episode) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Ui.cardRipple());
        card.setPadding(dp(10), dp(10), dp(10), dp(10));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> playItem(episode));

        card.addView(imageBox(episode), new LinearLayout.LayoutParams(dp(104), dp(62)));

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        columnParams.leftMargin = dp(11);
        card.addView(column, columnParams);

        String code = episode.episodeCode();
        String titleText = code.isEmpty()
                ? (episode.title.isEmpty() ? "Episode" : episode.title)
                : (episode.title.isEmpty() ? code : code + " \u00B7 " + episode.title);
        TextView title = tv(titleText, 14, Ui.TEXT, true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        column.addView(title, new LinearLayout.LayoutParams(MATCH, WRAP));

        String meta = episode.durationMs > 0 ? formatDuration(episode.durationMs) : "Episode";
        if (episode.isWatched()) {
            meta = meta + " \u00B7 Watched";
        }
        add(column, tv(meta, 11.5f, Ui.MUTED, false), MATCH, WRAP, 0, 2, 0, 0);

        String summary = cleanSummary(episode.summary);
        if (!summary.isEmpty()) {
            TextView overview = tv(summary, 11.5f, Ui.MUTED, false);
            overview.setMaxLines(2);
            overview.setEllipsize(TextUtils.TruncateAt.END);
            overview.setLineSpacing(0, 1.1f);
            add(column, overview, MATCH, WRAP, 0, 4, 0, 0);
        }

        TextView play = pillButton("Play", true);
        play.setOnClickListener(v -> playItem(episode));
        LinearLayout.LayoutParams playParams = new LinearLayout.LayoutParams(WRAP, dp(34));
        playParams.leftMargin = dp(8);
        card.addView(play, playParams);
        return card;
    }

    private String itemMeta(PlexClient.Item item) {
        if (item.isShow()) {
            return item.year.isEmpty() ? "TV show" : item.year + " \u00B7 TV show";
        }
        String text;
        if (item.isEpisode()) {
            String code = item.episodeCode();
            String show = item.showTitle;
            if (!code.isEmpty() && !show.isEmpty()) {
                text = code + " \u00B7 " + show;
            } else {
                text = !show.isEmpty() ? show : "Episode";
            }
        } else {
            text = item.year.isEmpty() ? "Movie" : item.year + " \u00B7 Movie";
        }
        return item.isWatched() ? text + " \u00B7 Watched" : text;
    }

    private static String cleanSummary(String summary) {
        if (summary == null) {
            return "";
        }
        return summary.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim();
    }

    private static String formatDuration(long millis) {
        long minutes = Math.max(1, Math.round(millis / 60000.0));
        if (minutes < 60) {
            return minutes + "m";
        }
        long hours = minutes / 60;
        long rest = minutes % 60;
        return rest == 0 ? hours + "h" : hours + "h " + rest + "m";
    }

    // ---------------------------------------------------------------------
    // Plex item details and playback
    // ---------------------------------------------------------------------

    private void openMovieDetail(final PlexClient.Item item) {
        overlayShowing = true;
        detailSeq++;
        detailItem = item;
        final int myDetail = detailSeq;
        buildDetailOverlay(true);
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    PlexClient.Item full = null;
                    try {
                        full = PlexClient.fetchItem(serverUrl, serverToken, clientId, item.ratingKey);
                    } catch (Exception ignored) {
                        // Fall back to the list item below.
                    }
                    final PlexClient.Item result = full != null ? full : item;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!overlayShowing || myDetail != detailSeq) {
                                return;
                            }
                            detailItem = result;
                            buildDetailOverlay(false);
                        }
                    });
                }
            });
        } catch (Exception e) {
            buildDetailOverlay(false);
        }
    }

    private void closeOverlay() {
        overlayShowing = false;
        detailSeq++;
        detailHost.setVisibility(View.GONE);
        detailHost.removeAllViews();
        mainLayout.setVisibility(View.VISIBLE);
    }

    private void buildDetailOverlay(boolean loadingDetails) {
        detailHost.removeAllViews();
        mainLayout.setVisibility(View.INVISIBLE);
        detailHost.setVisibility(View.VISIBLE);
        detailHost.bringToFront();

        LinearLayout wrapper = new LinearLayout(activity);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setBackgroundColor(Ui.BG);

        LinearLayout topBar = new LinearLayout(activity);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(12), dp(6), dp(18), dp(4));

        TextView back = Ui.button(activity, "\u2190  Back", 12, Ui.BTN_SECONDARY);
        back.setOnClickListener(v -> closeOverlay());
        topBar.addView(back, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));

        wrapper.addView(topBar, new LinearLayout.LayoutParams(MATCH, WRAP));

        ScrollView detailScroll = new ScrollView(activity);
        detailScroll.setFillViewport(true);
        detailScroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(6), dp(20), dp(28));
        detailScroll.addView(body, new FrameLayout.LayoutParams(MATCH, WRAP));
        wrapper.addView(detailScroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        if (loadingDetails || detailItem == null) {
            body.addView(buildLoadingRow("Loading details\u2026"), new LinearLayout.LayoutParams(MATCH, WRAP));
            detailHost.addView(wrapper, new FrameLayout.LayoutParams(MATCH, MATCH));
            return;
        }

        final PlexClient.Item item = detailItem;
        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);

        FrameLayout poster = imageBox(item);
        top.addView(poster, new LinearLayout.LayoutParams(dp(116), dp(174)));

        LinearLayout info = new LinearLayout(activity);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infoParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        infoParams.leftMargin = dp(14);
        top.addView(info, infoParams);

        info.addView(Ui.eyebrow(activity, item.isEpisode() ? "EPISODE" : item.isShow() ? "TV SHOW" : "MOVIE"),
                new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView title = tv(item.title, 23, Ui.TEXT, true);
        title.setLineSpacing(0, 1.05f);
        add(info, title, MATCH, WRAP, 0, 4, 0, 0);

        StringBuilder metaBuilder = new StringBuilder();
        if (item.isEpisode() && !item.showTitle.isEmpty()) {
            metaBuilder.append(item.showTitle);
            String code = item.episodeCode();
            if (!code.isEmpty()) {
                metaBuilder.append(" \u00B7 ").append(code);
            }
        } else if (!item.year.isEmpty()) {
            metaBuilder.append(item.year).append(" \u00B7 ");
            metaBuilder.append(item.isShow() ? "TV show" : "Movie");
        }
        if (item.durationMs > 0) {
            if (metaBuilder.length() > 0) {
                metaBuilder.append(" \u00B7 ");
            }
            metaBuilder.append(formatDuration(item.durationMs));
        }
        if (metaBuilder.length() > 0) {
            TextView meta = tv(metaBuilder.toString(), 12.5f, Ui.MUTED, false);
            meta.setLineSpacing(0, 1.12f);
            add(info, meta, MATCH, WRAP, 0, 6, 0, 0);
        }

        String serverLine = "From " + (serverName.isEmpty() ? "your Plex server" : serverName)
                + (serverLabel.isEmpty() ? "" : " \u00B7 " + serverLabel);
        TextView serverView = tv(serverLine, 11.5f, Ui.DIM, false);
        add(info, serverView, MATCH, WRAP, 0, 8, 0, 0);
        body.addView(top, new LinearLayout.LayoutParams(MATCH, WRAP));

        String summary = cleanSummary(item.summary);
        if (!summary.isEmpty()) {
            TextView overview = tv(summary, 14.5f, Ui.MUTED, false);
            overview.setLineSpacing(0, 1.2f);
            add(body, overview, MATCH, WRAP, 0, 16, 0, 0);
        }

        View divider = new View(activity);
        divider.setBackgroundColor(Ui.OUTLINE);
        add(body, divider, MATCH, dp(1), 0, 18, 0, 0);

        if (firstPart(item) != null) {
            TextView playNow = pillButton("Play", true);
            playNow.setOnClickListener(v -> playItem(item));
            add(body, playNow, MATCH, dp(Ui.BTN_HEIGHT), 0, 18, 0, 0);
        } else {
            LinearLayout notice = banner("No direct-play file was found for this item. Open it in Plex instead.", Ui.ACCENT);
            add(body, notice, MATCH, WRAP, 0, 18, 0, 0);
        }

        if (!item.isShow()) {
            final boolean watched = item.isWatched();
            TextView watchedButton = pillButton(watched ? "Mark as unwatched" : "Mark as watched", false);
            watchedButton.setContentDescription(watched
                    ? "Mark " + item.title + " as unwatched on your Plex server"
                    : "Mark " + item.title + " as watched on your Plex server");
            watchedButton.setOnClickListener(v -> toggleWatched(item));
            add(body, watchedButton, MATCH, dp(Ui.BTN_HEIGHT), 0, 9, 0, 0);
        }

        final boolean inWatchList = Favorites.isPlexOnWatchList(prefs, item);
        TextView watchButton = pillButton(
                inWatchList ? "\u2605 In Watch list" : "\u2606 Add to Watch list", inWatchList);
        watchButton.setContentDescription(inWatchList
                ? "Remove from your Watch list" : "Add to your Watch list");
        watchButton.setOnClickListener(v -> {
            Favorites.togglePlexWatchTitle(prefs, item);
            WidgetProvider.refresh(activity);
            if (listener != null) {
                listener.onWatchChanged();
            }
            buildDetailOverlay(false);
        });
        add(body, watchButton, MATCH, dp(Ui.BTN_HEIGHT), 0, 9, 0, 0);

        TextView openPlex = pillButton("Open in Plex", false);
        openPlex.setOnClickListener(v -> openPlexApp());
        add(body, openPlex, MATCH, dp(Ui.BTN_HEIGHT), 0, 9, 0, 0);

        TextView note = tv("Plays directly from your Plex server. Direct play needs a video and audio format this phone can decode. If it cannot play, open the item in Plex.",
                11.5f, Ui.DIM, false);
        note.setLineSpacing(0, 1.18f);
        add(body, note, MATCH, WRAP, 0, 12, 0, 0);

        if (!offerQuery(item).isEmpty()) {
            View offersDivider = new View(activity);
            offersDivider.setBackgroundColor(Ui.OUTLINE);
            add(body, offersDivider, MATCH, dp(1), 0, 18, 0, 0);
            addOffersSection(body, item, false);
        }

        detailHost.addView(wrapper, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    /** Marks an item watched or unwatched on the Plex server. */
    private void toggleWatched(final PlexClient.Item item) {
        if (item == null || item.ratingKey.isEmpty()) {
            return;
        }
        final boolean target = item.viewCount <= 0;
        Toast.makeText(activity, target ? "Marking as watched\u2026" : "Marking as unwatched\u2026",
                Toast.LENGTH_SHORT).show();
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    boolean ok = false;
                    try {
                        ok = PlexClient.markWatched(serverUrl, serverToken, clientId,
                                item.ratingKey, target);
                    } catch (Exception ignored) {
                        // Reported below.
                    }
                    final boolean done = ok;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!done) {
                                Toast.makeText(activity,
                                        "Couldn't update watched state on your Plex server.",
                                        Toast.LENGTH_LONG).show();
                                return;
                            }
                            applyWatched(item.ratingKey, target);
                            History.Entry entry = History.fromPlex(item);
                            if (entry != null) {
                                entry.server = serverKey();
                                if (target) {
                                    History.markWatched(prefs, entry);
                                } else {
                                    History.remove(prefs, entry.key());
                                }
                            }
                            WidgetProvider.refresh(activity);
                            Toast.makeText(activity,
                                    target ? "Marked as watched on Plex and added to History."
                                            : "Marked as unwatched on Plex and removed from History.",
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            });
        } catch (Exception e) {
            Toast.makeText(activity, "Couldn't update watched state on your Plex server.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Updates the watched state of matching items already on screen. */
    private void applyWatched(String ratingKey, boolean watched) {
        if (ratingKey == null || ratingKey.isEmpty()) {
            return;
        }
        for (PlexClient.Item entry : items) {
            updateWatched(entry, ratingKey, watched);
        }
        for (PlexClient.Item entry : episodes) {
            updateWatched(entry, ratingKey, watched);
        }
        updateWatched(detailItem, ratingKey, watched);
        render(true);
        if (overlayShowing && detailItem != null) {
            buildDetailOverlay(false);
        }
    }

    private static void updateWatched(PlexClient.Item item, String ratingKey, boolean watched) {
        if (item == null || !ratingKey.equals(item.ratingKey)) {
            return;
        }
        item.viewCount = watched ? Math.max(1, item.viewCount) : 0;
        if (watched) {
            item.viewOffsetMs = 0L;
        }
    }

    private PlexClient.Part firstPart(PlexClient.Item item) {
        if (item == null) {
            return null;
        }
        for (PlexClient.Part part : item.parts) {
            if (part.key != null && !part.key.isEmpty()) {
                return part;
            }
        }
        return null;
    }

    private void playItem(final PlexClient.Item item) {
        if (item == null) {
            return;
        }
        PlexClient.Part part = firstPart(item);
        if (part != null) {
            launchPlayer(item, part);
            return;
        }
        Toast.makeText(activity, "Loading video\u2026", Toast.LENGTH_SHORT).show();
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    PlexClient.Item full = null;
                    try {
                        full = PlexClient.fetchItem(serverUrl, serverToken, clientId, item.ratingKey);
                    } catch (Exception ignored) {
                        // Reported below.
                    }
                    final PlexClient.Item result = full;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (result == null || firstPart(result) == null) {
                                Toast.makeText(activity,
                                        "No playable file was found for this item. Open it in Plex instead.",
                                        Toast.LENGTH_LONG).show();
                                return;
                            }
                            launchPlayer(result, firstPart(result));
                        }
                    });
                }
            });
        } catch (Exception e) {
            Toast.makeText(activity, "Could not load this video.", Toast.LENGTH_SHORT).show();
        }
    }

    private void launchPlayer(PlexClient.Item item, PlexClient.Part part) {
        String url = PlexClient.playUrl(serverUrl, part);
        if (url.isEmpty()) {
            Toast.makeText(activity, "No playable file was found for this item.", Toast.LENGTH_SHORT).show();
            return;
        }
        String subtitle;
        if (item.isEpisode()) {
            subtitle = episodeSubtitle(item);
        } else {
            StringBuilder builder = new StringBuilder();
            if (!item.year.isEmpty()) {
                builder.append(item.year);
            }
            if (item.durationMs > 0) {
                if (builder.length() > 0) {
                    builder.append(" \u00B7 ");
                }
                builder.append(formatDuration(item.durationMs));
            }
            subtitle = builder.toString();
        }
        if (!serverName.isEmpty()) {
            subtitle = subtitle.isEmpty() ? serverName : subtitle + " \u00B7 " + serverName;
        }

        String key = playbackKey(item);
        List<QueuedEpisode> queue = episodeQueue(item);
        if (!item.ratingKey.isEmpty() && !serverKey().isEmpty()) {
            ContinueItem record = new ContinueItem();
            record.key = key;
            record.title = item.playableTitle();
            record.subtitle = subtitle;
            record.thumb = item.thumb;
            record.url = url;
            record.partKey = part.key;
            record.durationMs = item.durationMs;
            record.playedAt = System.currentTimeMillis();
            record.next = queue;
            saveContinue(record);
        }
        startPlayer(item.playableTitle(), subtitle, url, key, queue, false);
    }

    /** A stable name for the connected server, used in playback keys. */
    private String serverKey() {
        return serverId.isEmpty() ? serverUrl : serverId;
    }

    /** A stable key for saving the playback position of an item on this server. */
    private String playbackKey(PlexClient.Item item) {
        return serverKey() + "|" + (item == null ? "" : item.ratingKey);
    }

    /** One episode that plays after the current one, kept so Resume still offers Next episode. */
    private static final class QueuedEpisode {
        String key = "";
        String title = "";
        String subtitle = "";
        String partKey = "";
        String url = "";
    }

    /** Episodes after the given episode in the open show list, ready for the player queue. */
    private List<QueuedEpisode> episodeQueue(PlexClient.Item item) {
        List<QueuedEpisode> queue = new ArrayList<>();
        for (PlexClient.Item next : episodesAfter(item)) {
            PlexClient.Part part = firstPart(next);
            String nextUrl = PlexClient.playUrl(serverUrl, part);
            if (nextUrl.isEmpty()) {
                continue;
            }
            String line = episodeSubtitle(next);
            if (!serverName.isEmpty()) {
                line = line.isEmpty() ? serverName : line + " \u00B7 " + serverName;
            }
            QueuedEpisode entry = new QueuedEpisode();
            entry.key = playbackKey(next);
            entry.title = next.playableTitle();
            entry.subtitle = line;
            entry.partKey = part.key;
            entry.url = nextUrl;
            queue.add(entry);
        }
        return queue;
    }

    /** Starts the player, with the queue shown as Next episode when an episode finishes. */
    private void startPlayer(String title, String subtitle, String url, String key,
                             List<QueuedEpisode> queue, boolean resumeNow) {
        int size = queue.size();
        String[] keys = new String[size];
        String[] titles = new String[size];
        String[] subtitles = new String[size];
        String[] urls = new String[size];
        for (int i = 0; i < size; i++) {
            QueuedEpisode entry = queue.get(i);
            keys[i] = entry.key;
            titles[i] = entry.title;
            subtitles[i] = entry.subtitle;
            urls[i] = playUrlFor(entry.partKey, entry.url);
        }
        if (resumeNow) {
            PlayerActivity.launchResume(activity, title, subtitle, url, serverToken, key,
                    keys, titles, subtitles, urls, serverUrl, clientId);
        } else {
            PlayerActivity.launch(activity, title, subtitle, url, serverToken, key,
                    keys, titles, subtitles, urls, serverUrl, clientId);
        }
    }

    /** Play address for a file key on the current server address, or the stored address. */
    private String playUrlFor(String partKey, String storedUrl) {
        if (partKey != null && !partKey.isEmpty() && !serverUrl.isEmpty()) {
            PlexClient.Part part = new PlexClient.Part();
            part.key = partKey;
            String fresh = PlexClient.playUrl(serverUrl, part);
            if (!fresh.isEmpty()) {
                return fresh;
            }
        }
        return storedUrl == null ? "" : storedUrl;
    }

    /** Episodes that come after the given episode in the show list on screen. */
    private List<PlexClient.Item> episodesAfter(PlexClient.Item item) {
        List<PlexClient.Item> upcoming = new ArrayList<>();
        if (item == null || !item.isEpisode() || currentShow == null || episodes.isEmpty()) {
            return upcoming;
        }
        int index = -1;
        for (int i = 0; i < episodes.size(); i++) {
            PlexClient.Item episode = episodes.get(i);
            if (episode != null && episode.ratingKey.equals(item.ratingKey)) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            return upcoming;
        }
        for (int i = index + 1; i < episodes.size(); i++) {
            upcoming.add(episodes.get(i));
        }
        return upcoming;
    }

    private String episodeSubtitle(PlexClient.Item episode) {
        String code = episode.episodeCode();
        if (episode.durationMs > 0) {
            return code.isEmpty() ? formatDuration(episode.durationMs)
                    : code + " \u00B7 " + formatDuration(episode.durationMs);
        }
        return code;
    }

    private void openPlexApp() {
        try {
            Intent launch = activity.getPackageManager().getLaunchIntentForPackage("com.plexapp.android");
            if (launch != null) {
                activity.startActivity(launch);
                return;
            }
        } catch (Exception ignored) {
            // Fall through to the store page.
        }
        openExternal("https://play.google.com/store/apps/details?id=com.plexapp.android");
    }

        // ---------------------------------------------------------------------
    // Continue watching (saved playback positions)
    // ---------------------------------------------------------------------

    /** One item with a saved playback position, kept so Plex can offer Resume. */
    private static final class ContinueItem {
        String key = "";
        String title = "";
        String subtitle = "";
        String thumb = "";
        String url = "";
        String partKey = "";
        long durationMs;
        long playedAt;
        /** Position the Plex server saved, for items started on another Plex app. */
        long serverPositionMs;
        boolean fromServer;
        List<QueuedEpisode> next = new ArrayList<>();
    }

    /**
     * Fetches items the Plex server says are in progress, such as shows started on
     * a TV. When the server cannot be reached, the row keeps this phone's records.
     */
    private void loadOnDeck() {
        if (serverUrl.isEmpty() || serverToken.isEmpty()) {
            return;
        }
        final String url = serverUrl;
        final String token = serverToken;
        final String cid = clientId;
        try {
            pool.execute(new Runnable() {
                @Override
                public void run() {
                    List<PlexClient.Item> found = null;
                    try {
                        found = PlexClient.fetchOnDeck(url, token, cid);
                    } catch (Exception ignored) {
                        // Offline: the row keeps this phone's records.
                    }
                    final List<PlexClient.Item> result = found;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            onDeck.clear();
                            onDeckLoaded = true;
                            if (result != null) {
                                for (PlexClient.Item entry : result) {
                                    if (entry.ratingKey.isEmpty()) {
                                        continue;
                                    }
                                    onDeck.add(entry);
                                    if (onDeck.size() >= MAX_CONTINUE) {
                                        break;
                                    }
                                }
                            }
                            if (currentShow == null && !searchActive && !loading && !overlayShowing) {
                                render(true);
                            }
                        }
                    });
                }
            });
        } catch (Exception ignored) {
            // The row keeps this phone's records.
        }
    }

    /** Continue watching cards: this phone's records first, then Plex server on-deck items. */
    private List<ContinueItem> continueItems() {
        List<ContinueItem> merged = new ArrayList<>(loadContinue());
        Set<String> seen = new LinkedHashSet<>();
        for (ContinueItem entry : merged) {
            seen.add(entry.key);
        }
        for (PlexClient.Item serverItem : onDeck) {
            ContinueItem card = continueFromServer(serverItem);
            if (card == null || !seen.add(card.key)) {
                continue;
            }
            adoptServerProgress(card);
            merged.add(card);
            if (merged.size() >= MAX_CONTINUE) {
                break;
            }
        }
        return merged;
    }

    /** Turns a Plex server on-deck item into a Continue watching card. */
    private ContinueItem continueFromServer(PlexClient.Item serverItem) {
        if (serverItem == null) {
            return null;
        }
        PlexClient.Part part = firstPart(serverItem);
        String url = part == null ? "" : PlexClient.playUrl(serverUrl, part);
        ContinueItem card = new ContinueItem();
        card.key = playbackKey(serverItem);
        card.title = serverItem.playableTitle();
        String line;
        if (serverItem.isEpisode()) {
            line = episodeSubtitle(serverItem);
        } else {
            StringBuilder builder = new StringBuilder();
            if (!serverItem.year.isEmpty()) {
                builder.append(serverItem.year);
            }
            if (serverItem.durationMs > 0) {
                if (builder.length() > 0) {
                    builder.append(" \u00B7 ");
                }
                builder.append(formatDuration(serverItem.durationMs));
            }
            line = builder.toString();
        }
        if (!serverName.isEmpty()) {
            line = line.isEmpty() ? serverName : line + " \u00B7 " + serverName;
        }
        card.subtitle = line;
        card.thumb = serverItem.thumb;
        card.url = url;
        card.partKey = part == null ? "" : part.key;
        card.durationMs = serverItem.durationMs > 0 ? serverItem.durationMs
                : (part == null ? 0L : part.durationMs);
        card.playedAt = serverItem.lastViewedAt > 0 ? serverItem.lastViewedAt * 1000L
                : System.currentTimeMillis();
        card.serverPositionMs = serverItem.viewOffsetMs;
        card.fromServer = true;
        return card;
    }

    /**
     * Copies a server playback position into this phone's saved positions, so the
     * player offers to resume where the TV stopped. Local progress wins when it exists.
     */
    private void adoptServerProgress(ContinueItem item) {
        if (item == null || !item.fromServer || item.serverPositionMs <= 0L || item.key.isEmpty()) {
            return;
        }
        if (PlayerActivity.savedPositionFor(activity, item.key) > 0L) {
            return;
        }
        if (item.durationMs > 0L && item.serverPositionMs >= item.durationMs) {
            return;
        }
        activity.getSharedPreferences(PLAYBACK_PREFS, Activity.MODE_PRIVATE).edit()
                .putLong("pos_" + item.key, item.serverPositionMs).apply();
    }

    private ContinueItem parseContinue(JSONObject object) {
        if (object == null) {
            return null;
        }
        ContinueItem item = new ContinueItem();
        item.key = object.optString("key", "");
        item.title = object.optString("title", "");
        item.subtitle = object.optString("subtitle", "");
        item.thumb = object.optString("thumb", "");
        item.url = object.optString("url", "");
        item.partKey = object.optString("partKey", "");
        item.durationMs = object.optLong("durationMs", 0L);
        item.playedAt = object.optLong("playedAt", 0L);
        item.next = decodeQueue(object.optString("next", ""));
        return item.key.isEmpty() || item.title.isEmpty() ? null : item;
    }

    private static String encodeQueue(List<QueuedEpisode> queue) {
        JSONArray array = new JSONArray();
        for (QueuedEpisode entry : queue) {
            JSONObject object = new JSONObject();
            try {
                object.put("key", entry.key);
                object.put("title", entry.title);
                object.put("subtitle", entry.subtitle);
                object.put("partKey", entry.partKey);
                object.put("url", entry.url);
            } catch (Exception ignored) {
                // Skip a field that cannot be written.
            }
            array.put(object);
        }
        return array.toString();
    }

    private static List<QueuedEpisode> decodeQueue(String raw) {
        List<QueuedEpisode> queue = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return queue;
        }
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) {
                    continue;
                }
                QueuedEpisode entry = new QueuedEpisode();
                entry.key = object.optString("key", "");
                entry.title = object.optString("title", "");
                entry.subtitle = object.optString("subtitle", "");
                entry.partKey = object.optString("partKey", "");
                entry.url = object.optString("url", "");
                if (!entry.title.isEmpty() && (!entry.partKey.isEmpty() || !entry.url.isEmpty())) {
                    queue.add(entry);
                }
            }
        } catch (Exception ignored) {
            // A broken queue just means Resume has no Next episode button.
        }
        return queue;
    }

    /** Remembers an item that was just started, and drops finished items on this server. */
    private void saveContinue(ContinueItem fresh) {
        String server = serverKey();
        String prefix = server + "|";
        List<ContinueItem> kept = new ArrayList<>();
        kept.add(fresh);
        for (ContinueItem other : storedContinue()) {
            if (other.key.equals(fresh.key)) {
                continue;
            }
            boolean onThisServer = !server.isEmpty() && other.key.startsWith(prefix);
            if (onThisServer && PlayerActivity.savedPositionFor(activity, other.key) <= 0L) {
                continue;
            }
            kept.add(other);
        }
        if (kept.size() > MAX_CONTINUE) {
            kept = new ArrayList<>(kept.subList(0, MAX_CONTINUE));
        }
        saveContinueList(kept);
    }

    private void saveContinueList(List<ContinueItem> list) {
        JSONArray array = new JSONArray();
        for (ContinueItem item : list) {
            JSONObject object = new JSONObject();
            try {
                object.put("key", item.key);
                object.put("title", item.title);
                object.put("subtitle", item.subtitle);
                object.put("thumb", item.thumb);
                object.put("url", item.url);
                object.put("partKey", item.partKey);
                object.put("durationMs", item.durationMs);
                object.put("playedAt", item.playedAt);
                object.put("next", encodeQueue(item.next));
            } catch (Exception ignored) {
                // Skip a field that cannot be written.
            }
            array.put(object);
        }
        authPrefs.edit().putString(PREF_CONTINUE, array.toString()).apply();
    }

    /** Every saved record, newest first. */
    private List<ContinueItem> storedContinue() {
        List<ContinueItem> result = new ArrayList<>();
        String raw = authPrefs.getString(PREF_CONTINUE, "");
        if (raw == null || raw.isEmpty()) {
            return result;
        }
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                ContinueItem item = parseContinue(array.optJSONObject(i));
                if (item != null) {
                    result.add(item);
                }
            }
        } catch (Exception ignored) {
            // A broken record just means no Continue watching row.
        }
        result.sort((a, b) -> Long.compare(b.playedAt, a.playedAt));
        return result;
    }

    /** Items with a saved position on this server, newest first. */
    private List<ContinueItem> loadContinue() {
        List<ContinueItem> result = new ArrayList<>();
        String server = serverKey();
        if (server.isEmpty()) {
            return result;
        }
        String prefix = server + "|";
        for (ContinueItem item : storedContinue()) {
            if (item.key.startsWith(prefix)
                    && PlayerActivity.savedPositionFor(activity, item.key) > 0L) {
                result.add(item);
            }
        }
        return result;
    }

    private void addContinueRow(LinearLayout parent) {
        final List<ContinueItem> list = continueItems();
        if (list.isEmpty()) {
            return;
        }
        add(parent, Ui.eyebrow(activity, "CONTINUE WATCHING"), MATCH, WRAP, 0, 14, 0, 0);

        final HorizontalScrollView scroller = new HorizontalScrollView(activity);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, dp(2));
        for (ContinueItem item : list) {
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(dp(160), WRAP);
            cardParams.rightMargin = dp(9);
            row.addView(buildContinueCard(item), cardParams);
        }
        scroller.addView(row, new FrameLayout.LayoutParams(WRAP, WRAP));
        add(parent, scroller, MATCH, WRAP, 0, 0, 0, 4);
    }

    private LinearLayout buildContinueCard(final ContinueItem item) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.card());
        card.setPadding(dp(8), dp(8), dp(8), dp(8));

        card.addView(imageBox(item.title, item.thumb), new LinearLayout.LayoutParams(MATCH, dp(90)));

        TextView title = tv(item.title, 12.5f, Ui.TEXT, true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setLineSpacing(0, 1.05f);
        add(card, title, MATCH, WRAP, 0, 6, 0, 0);

        long pos = PlayerActivity.savedPositionFor(activity, item.key);
        if (pos <= 0L && item.serverPositionMs > 0L) {
            pos = item.serverPositionMs;
        }
        String clock = PlayerActivity.formatTime((int) pos);
        String metaText = "Resume at " + clock;
        if (item.durationMs > 0L) {
            int pct = (int) Math.max(1, Math.min(99, Math.round(pos * 100.0 / item.durationMs)));
            metaText = metaText + " \u00B7 " + pct + "%";
        }
        add(card, tv(metaText, 11, Ui.MUTED, false), MATCH, WRAP, 0, 2, 0, 0);

        if (item.durationMs > 0L) {
            ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);
            bar.setProgress((int) Math.max(0, Math.min(1000, Math.round(pos * 1000.0 / item.durationMs))));
            bar.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.OUTLINE));
            bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(MATCH, dp(4));
            barParams.topMargin = dp(5);
            card.addView(bar, barParams);
        }

        TextView resume = pillButton("Resume", true);
        resume.setContentDescription("Resume " + item.title + " at " + clock);
        resume.setOnClickListener(v -> resumeContinue(item));
        add(card, resume, MATCH, dp(Ui.BTN_SMALL), 0, 7, 0, 0);
        return card;
    }

    private void resumeContinue(ContinueItem item) {
        String url = playUrlFor(item.partKey, item.url);
        if (url.isEmpty()) {
            // A server on-deck item may arrive without a file link. Load it fresh.
            int sep = item.key.lastIndexOf('|');
            String ratingKey = sep >= 0 ? item.key.substring(sep + 1) : "";
            if (!ratingKey.isEmpty()) {
                PlexClient.Item fetched = new PlexClient.Item();
                fetched.ratingKey = ratingKey;
                fetched.title = item.title;
                playItem(fetched);
                return;
            }
            Toast.makeText(activity, "No playable file was found for this item.", Toast.LENGTH_SHORT).show();
            return;
        }
        item.playedAt = System.currentTimeMillis();
        saveContinue(item);
        startPlayer(item.title, item.subtitle, url, item.key, item.next, true);
    }

    // ---------------------------------------------------------------------
    // Where to watch (JustWatch offers for Plex titles)
    // ---------------------------------------------------------------------

    /** Cached streaming offers for one Plex title in the current region. */
    private static final class OfferLookup {
        JustWatchClient.Title match = null;
        List<JustWatchClient.Offer> offers = new ArrayList<>();
        boolean loading = false;
        boolean error = false;
    }

    /** Sets the availability region used for streaming offers. */
    void setRegion(String newCountry, String newLanguage, String newRegionPhrase) {
        if (newCountry == null || newCountry.isEmpty()) {
            newCountry = "US";
        }
        if (newLanguage == null || newLanguage.isEmpty()) {
            newLanguage = "en";
        }
        if (newRegionPhrase == null || newRegionPhrase.isEmpty()) {
            newRegionPhrase = newCountry;
        }
        boolean changed = !newCountry.equals(country) || !newLanguage.equals(language);
        country = newCountry;
        language = newLanguage;
        regionPhrase = newRegionPhrase;
        if (!changed) {
            return;
        }
        offerLookups.clear();
        if (overlayShowing && detailItem != null) {
            requestOffers(detailItem, false);
            redrawOffers(offerKey(detailItem));
        } else if (currentShow != null) {
            requestOffers(currentShow, false);
            redrawOffers(offerKey(currentShow));
        }
    }

    /** Title to search on JustWatch. Episodes use their show title. */
    private static String offerQuery(PlexClient.Item item) {
        if (item == null) {
            return "";
        }
        String title = item.title == null ? "" : item.title.trim();
        if (item.isEpisode()) {
            if (item.showTitle != null && !item.showTitle.isEmpty()) {
                return item.showTitle.trim();
            }
            // An episode rebuilt from the Watch list keeps "Show \u00B7 S01E01 \u00B7 Title".
            int sep = title.indexOf(" \u00B7 ");
            if (sep > 0) {
                return title.substring(0, sep).trim();
            }
        }
        return title;
    }

    private static String offerType(PlexClient.Item item) {
        return item != null && (item.isEpisode() || item.isShow()) ? "SHOW" : "MOVIE";
    }

    private static int offerYear(PlexClient.Item item) {
        if (item == null || item.isEpisode() || item.year == null) {
            return 0;
        }
        try {
            return Integer.parseInt(item.year.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private String offerKey(PlexClient.Item item) {
        return normalizeOfferTitle(offerQuery(item)) + "|" + offerType(item) + "|" + country;
    }

    private static String normalizeOfferTitle(String value) {
        return value == null ? "" : value.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
    }

    private static JustWatchClient.Title bestOfferMatch(List<JustWatchClient.Title> results,
                                                        String wantedTitle, int year) {
        if (results == null) {
            return null;
        }
        String wanted = normalizeOfferTitle(wantedTitle);
        JustWatchClient.Title loose = null;
        for (JustWatchClient.Title item : results) {
            if (item == null || !normalizeOfferTitle(item.title).equals(wanted)) {
                continue;
            }
            if (year == 0 || item.year == 0 || item.year == year) {
                return item;
            }
            if (loose == null) {
                loose = item;
            }
        }
        return loose;
    }

    /** One offer per service, best first. */
    private static List<JustWatchClient.Offer> selectOffers(List<JustWatchClient.Offer> raw) {
        List<JustWatchClient.Offer> sorted = new ArrayList<>();
        if (raw != null) {
            for (JustWatchClient.Offer offer : raw) {
                if (offer != null && !offer.url.isEmpty()) {
                    sorted.add(offer);
                }
            }
        }
        Collections.sort(sorted, (a, b) -> a.rank != b.rank
                ? Integer.compare(a.rank, b.rank)
                : a.service.compareToIgnoreCase(b.service));
        Set<String> seen = new LinkedHashSet<>();
        List<JustWatchClient.Offer> choices = new ArrayList<>();
        for (JustWatchClient.Offer offer : sorted) {
            if (seen.add(ServiceCatalog.brandFor(offer.service))) {
                choices.add(offer);
            }
        }
        return choices;
    }

    /** Starts a JustWatch lookup for the item when it is not in the cache yet. */
    private void requestOffers(final PlexClient.Item item, boolean force) {
        final String query = offerQuery(item);
        if (query.isEmpty()) {
            return;
        }
        final String type = offerType(item);
        final int year = offerYear(item);
        final String key = offerKey(item);
        final String usedCountry = country;
        final String usedLanguage = language;
        if (!force && offerLookups.containsKey(key)) {
            return;
        }
        final OfferLookup lookup = new OfferLookup();
        lookup.loading = true;
        offerLookups.put(key, lookup);
        try {
            pool.execute(() -> {
                List<JustWatchClient.Title> results = null;
                boolean failed = false;
                try {
                    results = JustWatchClient.search(query, usedCountry, usedLanguage, type);
                } catch (Exception e) {
                    failed = true;
                }
                final JustWatchClient.Title match =
                        failed ? null : bestOfferMatch(results, query, year);
                final boolean error = failed;
                main.post(() -> {
                    if (offerLookups.get(key) != lookup) {
                        return; // The region changed, or a retry replaced this lookup.
                    }
                    lookup.loading = false;
                    lookup.error = error;
                    if (match != null) {
                        lookup.match = match;
                        lookup.offers = selectOffers(match.offers);
                    }
                    redrawOffers(key);
                });
            });
        } catch (Exception e) {
            lookup.loading = false;
            lookup.error = true;
        }
    }

    /** Redraws the open Plex item or show screen when its offers change. */
    private void redrawOffers(String key) {
        if (overlayShowing && detailItem != null && offerKey(detailItem).equals(key)) {
            buildDetailOverlay(false);
        } else if (!overlayShowing && currentShow != null && offerKey(currentShow).equals(key)) {
            render(true);
        }
    }

    /**
     * Adds the "Where to watch" block for a Plex item. The compact form (show
     * screen) shows up to two service buttons; the full form (item screen)
     * lists every service with its offer type.
     */
    private void addOffersSection(LinearLayout parent, final PlexClient.Item item, boolean compact) {
        final String query = offerQuery(item);
        if (query.isEmpty()) {
            return;
        }
        add(parent, Ui.eyebrow(activity, "WHERE TO WATCH"), MATCH, WRAP, 0, 20, 0, 0);
        if (!compact) {
            TextView explain = tv("Streaming options in " + regionPhrase
                            + ". Buttons open the official app or website.",
                    12, Ui.MUTED, false);
            explain.setLineSpacing(0, 1.15f);
            add(parent, explain, MATCH, WRAP, 0, 4, 0, 0);
        }

        final String key = offerKey(item);
        OfferLookup lookup = offerLookups.get(key);
        if (lookup == null) {
            requestOffers(item, false);
            lookup = offerLookups.get(key);
        }
        if (lookup == null) {
            return;
        }
        if (lookup.loading) {
            if (compact) {
                add(parent, offerNote("Checking where to watch\u2026"), MATCH, WRAP, 0, 8, 0, 0);
            } else {
                add(parent, buildLoadingRow("Checking where to watch\u2026"), MATCH, WRAP, 0, 2, 0, 0);
            }
            return;
        }
        if (lookup.error) {
            add(parent, offerRetryRow(item), MATCH, WRAP, 0, 8, 0, 0);
            return;
        }
        if (lookup.match == null) {
            add(parent, offerNote("Not found on JustWatch in " + regionPhrase + "."),
                    MATCH, WRAP, 0, 8, 0, 0);
            return;
        }
        if (lookup.offers.isEmpty()) {
            add(parent, offerNote("Not streaming or in theaters in " + regionPhrase + " right now."),
                    MATCH, WRAP, 0, 8, 0, 0);
            return;
        }
        if (compact) {
            LinearLayout buttons = new LinearLayout(activity);
            buttons.setOrientation(LinearLayout.HORIZONTAL);
            int shown = Math.min(2, lookup.offers.size());
            for (int i = 0; i < shown; i++) {
                final JustWatchClient.Offer offer = lookup.offers.get(i);
                TextView button = pillButton(offerLabel(offer), i == 0);
                button.setContentDescription("Watch " + query + " on "
                        + ServiceCatalog.shortName(offer.service));
                button.setOnClickListener(v -> openOffer(offer));
                LinearLayout.LayoutParams buttonParams =
                        new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_SMALL));
                buttonParams.rightMargin = dp(6);
                buttons.addView(button, buttonParams);
            }
            if (lookup.offers.size() > shown) {
                buttons.addView(tv("+" + (lookup.offers.size() - shown), 11, Ui.DIM, true),
                        new LinearLayout.LayoutParams(WRAP, WRAP));
            }
            add(parent, buttons, MATCH, WRAP, 0, 8, 0, 0);
            return;
        }
        for (JustWatchClient.Offer offer : lookup.offers) {
            add(parent, buildOfferRow(offer, query), MATCH, WRAP, 0, 8, 0, 0);
        }
        if (!lookup.match.justWatchUrl.isEmpty()) {
            final String justWatchUrl = lookup.match.justWatchUrl;
            TextView more = pillButton("More options on JustWatch", false);
            more.setOnClickListener(v -> openExternal(justWatchUrl));
            add(parent, more, MATCH, dp(Ui.BTN_HEIGHT), 0, 10, 0, 0);
        }
    }

    private TextView offerNote(String text) {
        return tv(text, 12.5f, Ui.MUTED, false);
    }

    private LinearLayout offerRetryRow(final PlexClient.Item item) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(offerNote("Couldn't check where to watch."),
                new LinearLayout.LayoutParams(0, WRAP, 1f));
        TextView retry = pillButton("Try again", false);
        retry.setContentDescription("Check where to watch again");
        retry.setOnClickListener(v -> {
            requestOffers(item, true);
            redrawOffers(offerKey(item));
        });
        LinearLayout.LayoutParams retryParams =
                new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_SMALL));
        retryParams.leftMargin = dp(8);
        row.addView(retry, retryParams);
        return row;
    }

    private LinearLayout buildOfferRow(final JustWatchClient.Offer offer, String titleText) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(10), dp(10), dp(10));
        row.setBackground(Ui.cardRipple());
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(v -> openOffer(offer));

        FrameLayout iconBox = new FrameLayout(activity);
        int color = ServiceCatalog.colorFor(offer.tech, offer.service);
        iconBox.setBackground(Ui.rounded(Ui.R_CONTROL, color, 0, 0));
        iconBox.setClipToOutline(true);

        String monogram = ServiceCatalog.monogramFor(offer.tech, offer.service);
        TextView mono = tv(monogram, monogram.length() > 2 ? 9f : 11f, Ui.contrastText(color), true);
        mono.setGravity(Gravity.CENTER);
        mono.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        iconBox.addView(mono, new FrameLayout.LayoutParams(MATCH, MATCH));

        ImageView icon = new ImageView(activity);
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        iconBox.addView(icon, new FrameLayout.LayoutParams(MATCH, MATCH));
        row.addView(iconBox, new LinearLayout.LayoutParams(dp(42), dp(42)));
        if (!offer.iconUrl.isEmpty()) {
            images.load(offer.iconUrl, icon);
        }

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        columnParams.leftMargin = dp(11);
        row.addView(column, columnParams);

        TextView name = tv(ServiceCatalog.shortName(offer.service), 14, Ui.TEXT, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        column.addView(name, new LinearLayout.LayoutParams(MATCH, WRAP));

        String detail = sectionTitle(offer.rank);
        if (!offer.note.isEmpty()) {
            detail = detail + " \u00B7 " + offer.note;
        }
        TextView note = tv(detail, 12, categoryColor(offer.rank), false);
        note.setMaxLines(2);
        note.setEllipsize(TextUtils.TruncateAt.END);
        add(column, note, MATCH, WRAP, 0, 2, 0, 0);

        TextView open = pillButton(offer.isInTheaters() ? "Tickets" : "Open", true);
        open.setContentDescription("Watch " + titleText + " on "
                + ServiceCatalog.shortName(offer.service));
        open.setOnClickListener(v -> openOffer(offer));
        LinearLayout.LayoutParams openParams = new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_SMALL));
        openParams.leftMargin = dp(8);
        row.addView(open, openParams);
        return row;
    }

    private static String offerLabel(JustWatchClient.Offer offer) {
        if (offer.isInTheaters()) {
            return "Tickets";
        }
        String name = ServiceCatalog.shortName(offer.service);
        return offer.isPaid() ? "$ " + name : name;
    }

    private void openOffer(JustWatchClient.Offer offer) {
        if (offer == null || offer.url.isEmpty()) {
            return;
        }
        String message = offer.isInTheaters()
                ? "Opening " + offer.service + " for showtimes and tickets."
                : "Opening " + ServiceCatalog.shortName(offer.service) + ". Sign in there to watch.";
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
        // Open the title inside the service app when that app is on the phone.
        if (ServiceApps.openInApp(activity, offer)) {
            return;
        }
        openExternal(offer.url);
    }

    private static int categoryColor(int rank) {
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

    private static String sectionTitle(int rank) {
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
    // Small UI helpers
    // ---------------------------------------------------------------------
    private void openExternal(String url) {
        if (url == null || url.isEmpty()) {
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            activity.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(activity, "Could not open the browser.", Toast.LENGTH_SHORT).show();
        }
    }

    private LinearLayout cardBox() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.card());
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        return card;
    }

    private LinearLayout messageCard(String titleText, String bodyText, String actionLabel,
                                     final Runnable action) {
        LinearLayout card = cardBox();
        card.addView(tv(titleText, 16, Ui.TEXT, true), new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView body = tv(bodyText, 13, Ui.MUTED, false);
        body.setLineSpacing(0, 1.15f);
        add(card, body, MATCH, WRAP, 0, 6, 0, 0);
        if (actionLabel != null && action != null) {
            TextView button = pillButton(actionLabel, true);
            button.setOnClickListener(v -> action.run());
            add(card, button, WRAP, dp(Ui.BTN_HEIGHT), 0, 14, 0, 0);
        }
        return card;
    }

    private LinearLayout banner(String message, int color) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.rounded(Ui.R_CARD, Ui.withAlpha(color, 0.14f), 0, 0));
        box.setPadding(dp(13), dp(11), dp(13), dp(11));
        TextView text = tv(message, 12.5f, color == Ui.RED ? 0xFFFFB3B3 : Ui.MUTED, false);
        text.setLineSpacing(0, 1.15f);
        box.addView(text, new LinearLayout.LayoutParams(MATCH, WRAP));
        return box;
    }

    private LinearLayout buildLoadingRow(String message) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(20), 0, dp(20));

        ProgressBar progress = new ProgressBar(activity);
        progress.setIndeterminate(true);
        if (progress.getIndeterminateDrawable() != null) {
            progress.getIndeterminateDrawable().setColorFilter(Ui.ACCENT, PorterDuff.Mode.SRC_IN);
        }
        row.addView(progress, new LinearLayout.LayoutParams(dp(24), dp(24)));

        TextView text = tv(message, 13.5f, Ui.MUTED, false);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        textParams.leftMargin = dp(12);
        row.addView(text, textParams);
        return row;
    }

    private LinearLayout.LayoutParams marginParams(int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(topDp);
        return params;
    }

    private TextView pillButton(String label, boolean primary) {
        return Ui.button(activity, label, 12, primary ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
    }

    private void hideKeyboard(View view) {
        if (view == null) {
            return;
        }
        InputMethodManager imm = (InputMethodManager) activity.getSystemService(Activity.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
        view.clearFocus();
    }

    private static String initials(String value) {
        String text = value == null ? "" : value.trim();
        String[] words = text.split("\\s+");
        StringBuilder builder = new StringBuilder();
        for (String word : words) {
            if (!word.isEmpty()) {
                builder.append(Character.toUpperCase(word.charAt(0)));
                if (builder.length() == 2) {
                    break;
                }
            }
        }
        return builder.length() == 0 ? "?" : builder.toString();
    }

    private TextView tv(CharSequence value, float sizeSp, int color, boolean bold) {
        return Ui.text(activity, value, sizeSp, color, bold);
    }

    private void add(LinearLayout parent, View child, int width, int height,
                     int leftDp, int topDp, int rightDp, int bottomDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.setMargins(dp(leftDp), dp(topDp), dp(rightDp), dp(bottomDp));
        parent.addView(child, params);
    }

    private static int dp(float value) {
        return Ui.dp(value);
    }
}
