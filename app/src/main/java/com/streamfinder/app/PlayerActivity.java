package com.streamfinder.app;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.PorterDuff;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Rational;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Full-screen direct-play player for videos from the user's Plex server. */
public class PlayerActivity extends Activity {
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_SUBTITLE = "subtitle";
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_TOKEN = "token";
    public static final String EXTRA_KEY = "playback_key";
    public static final String EXTRA_NEXT_KEYS = "next_keys";
    public static final String EXTRA_NEXT_TITLES = "next_titles";
    public static final String EXTRA_NEXT_SUBTITLES = "next_subtitles";
    public static final String EXTRA_NEXT_URLS = "next_urls";
    public static final String EXTRA_RESUME_NOW = "resume_now";
    public static final String EXTRA_SERVER_URL = "server_url";
    public static final String EXTRA_CLIENT_ID = "client_id";

    private static final String PLEX_PACKAGE = "com.plexapp.android";
    private static final String PREF_PLAYBACK = "plex_playback";
    private static final long MIN_RESUME_MS = 5000L;
    private static final long END_MARGIN_MS = 15000L;
    private static final long SAVE_EVERY_MS = 2000L;
    /** How often the player tells the Plex server where playback is. */
    private static final long PLEX_REPORT_EVERY_MS = 10000L;
    // Seconds before the next episode starts by itself after an episode ends.
    private static final int NEXT_COUNTDOWN_SECONDS = 5;
    private static final long COUNTDOWN_STEP_MS = 1000L;
    private static final int MATCH = FrameLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = FrameLayout.LayoutParams.WRAP_CONTENT;

    private TextureView textureView;
    private ProgressBar loading;
    private LinearLayout errorPanel;
    private TextView errorText;
    private LinearLayout topBar;
    private LinearLayout bottomBar;
    private ImageButton playPause;
    private SeekBar seekBar;
    private TextView timeText;
    private TextView durationText;
    private TextView titleView;
    private TextView subView;
    private LinearLayout resumePanel;
    private TextView resumeLabel;
    private LinearLayout endPanel;
    private TextView endLabel;
    private TextView endCountdown;
    private TextView endCancel;
    private LinearLayout tracksPanel;
    private LinearLayout tracksList;
    private TextView captionView;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaPlayer mediaPlayer;
    private String sourceUrl = "";
    private Map<String, String> streamHeaders = new HashMap<>();
    private boolean prepared = false;
    private boolean completed = false;
    private boolean countdownActive = false;
    private int countdownLeft = 0;
    private boolean scrubbing = false;
    private int videoWidth = 0;
    private int videoHeight = 0;
    private String tokenValue = "";
    private String videoKey = "";
    private String videoTitle = "";
    private String videoSubtitle = "";
    private String[] queueKeys = new String[0];
    private String[] queueTitles = new String[0];
    private String[] queueSubtitles = new String[0];
    private String[] queueUrls = new String[0];
    private long resumePositionMs = 0;
    private boolean resumePromptShowing = false;
    private boolean resumeNow = false;
    private long lastSavedAt = 0;
    private long lastPlexReportAt = 0;
    private boolean inPipMode = false;
    private boolean enteringPip = false;
    private boolean skipAutoPip = false;
    private PictureInPictureParams pipParams;

    // Audio and subtitle tracks for a Plex video.
    private String serverUrl = "";
    private String clientId = "";
    private final List<PlexClient.Stream> audioStreams = new ArrayList<>();
    private final List<PlexClient.Stream> subtitleStreams = new ArrayList<>();
    private int selectedAudio = -1;
    /** Subtitle position in subtitleStreams, or -1 for Off. */
    private int selectedSubtitle = -1;
    private boolean tracksLoading = false;
    private boolean tracksError = false;
    /** Where the audio and subtitle choice is saved: one key for a show, one for a movie. */
    private String trackKey = "";
    /** True while Plex defaults are applied, so they are not saved as a user choice. */
    private boolean autoChoosingTrack = false;
    private List<Cue> cues = null;
    private String cueText = "";
    private String subtitleError = "";
    private int subtitleRequestSeq = 0;
    private final Map<String, List<Cue>> subtitleCache = new HashMap<>();

    /** One line of subtitle text with its start and end time. */
    private static final class Cue {
        long startMs;
        long endMs;
        String text;
    }

    private final Runnable progressUpdater = new Runnable() {
        @Override
        public void run() {
            MediaPlayer player = mediaPlayer;
            if (player != null && prepared) {
                if (!scrubbing && !resumePromptShowing) {
                    int duration = player.getDuration();
                    int position = completed ? Math.max(duration, 0) : player.getCurrentPosition();
                    if (duration > 0) {
                        if (seekBar.getMax() != duration) {
                            seekBar.setMax(duration);
                            durationText.setText(formatTime(duration));
                        }
                        seekBar.setProgress(Math.min(Math.max(position, 0), duration));
                    }
                    timeText.setText(formatTime(Math.max(position, 0)));
                }
                updateCaption(completed ? -1 : currentPosition());
                if (player.isPlaying() && !resumePromptShowing
                        && SystemClock.uptimeMillis() - lastSavedAt >= SAVE_EVERY_MS) {
                    lastSavedAt = SystemClock.uptimeMillis();
                    savePosition();
                    if (SystemClock.uptimeMillis() - lastPlexReportAt >= PLEX_REPORT_EVERY_MS) {
                        reportToPlex("playing");
                    }
                }
                updatePlayPauseIcon();
            }
            handler.postDelayed(this, 500);
        }
    };

    /** Counts down to the next episode, then starts it with the queue as it is now. */
    private final Runnable nextCountdown = new Runnable() {
        @Override
        public void run() {
            if (!countdownActive) {
                return;
            }
            if (queueKeys.length == 0 || inPipMode || isFinishing() || isDestroyed()) {
                stopNextCountdown();
                return;
            }
            countdownLeft--;
            if (countdownLeft <= 0) {
                stopNextCountdown();
                playNextEpisode();
                return;
            }
            updateCountdownText();
            handler.postDelayed(this, COUNTDOWN_STEP_MS);
        }
    };

    private final TextureView.SurfaceTextureListener surfaceListener = new TextureView.SurfaceTextureListener() {
        @Override
        public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
            startPlayback(surface);
        }

        @Override
        public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
            updateAspectRatio();
        }

        @Override
        public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
            savePosition();
            releasePlayer();
            return true;
        }

        @Override
        public void onSurfaceTextureUpdated(SurfaceTexture surface) {
        }
    };

    public static void launch(Activity from, String title, String subtitle, String url, String token,
                              String playbackKey, String[] nextKeys, String[] nextTitles,
                              String[] nextSubtitles, String[] nextUrls,
                              String serverUrl, String clientId) {
        from.startActivity(buildIntent(from, title, subtitle, url, token, playbackKey,
                nextKeys, nextTitles, nextSubtitles, nextUrls, serverUrl, clientId));
    }

    /** Opens the player and jumps straight to the saved position, without the resume question. */
    public static void launchResume(Activity from, String title, String subtitle, String url,
                                    String token, String playbackKey, String[] nextKeys,
                                    String[] nextTitles, String[] nextSubtitles, String[] nextUrls,
                                    String serverUrl, String clientId) {
        Intent intent = buildIntent(from, title, subtitle, url, token, playbackKey,
                nextKeys, nextTitles, nextSubtitles, nextUrls, serverUrl, clientId);
        intent.putExtra(EXTRA_RESUME_NOW, true);
        from.startActivity(intent);
    }

    private static Intent buildIntent(Activity from, String title, String subtitle, String url, String token,
                                      String playbackKey, String[] nextKeys, String[] nextTitles,
                                      String[] nextSubtitles, String[] nextUrls,
                                      String serverUrl, String clientId) {
        Intent intent = new Intent(from, PlayerActivity.class);
        intent.putExtra(EXTRA_TITLE, title == null ? "" : title);
        intent.putExtra(EXTRA_SUBTITLE, subtitle == null ? "" : subtitle);
        intent.putExtra(EXTRA_URL, url == null ? "" : url);
        intent.putExtra(EXTRA_TOKEN, token == null ? "" : token);
        intent.putExtra(EXTRA_KEY, playbackKey == null ? "" : playbackKey);
        intent.putExtra(EXTRA_NEXT_KEYS, nextKeys == null ? new String[0] : nextKeys);
        intent.putExtra(EXTRA_NEXT_TITLES, nextTitles == null ? new String[0] : nextTitles);
        intent.putExtra(EXTRA_NEXT_SUBTITLES, nextSubtitles == null ? new String[0] : nextSubtitles);
        intent.putExtra(EXTRA_NEXT_URLS, nextUrls == null ? new String[0] : nextUrls);
        intent.putExtra(EXTRA_SERVER_URL, serverUrl == null ? "" : serverUrl);
        intent.putExtra(EXTRA_CLIENT_ID, clientId == null ? "" : clientId);
        return intent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        Intent intent = getIntent();
        videoTitle = safe(intent.getStringExtra(EXTRA_TITLE));
        videoSubtitle = safe(intent.getStringExtra(EXTRA_SUBTITLE));
        tokenValue = safe(intent.getStringExtra(EXTRA_TOKEN));
        sourceUrl = safe(intent.getStringExtra(EXTRA_URL));
        videoKey = safe(intent.getStringExtra(EXTRA_KEY));
        queueKeys = stringArray(intent, EXTRA_NEXT_KEYS);
        queueTitles = stringArray(intent, EXTRA_NEXT_TITLES);
        queueSubtitles = stringArray(intent, EXTRA_NEXT_SUBTITLES);
        queueUrls = stringArray(intent, EXTRA_NEXT_URLS);
        resumeNow = intent.getBooleanExtra(EXTRA_RESUME_NOW, false);
        serverUrl = safe(intent.getStringExtra(EXTRA_SERVER_URL));
        clientId = safe(intent.getStringExtra(EXTRA_CLIENT_ID));

        streamHeaders = new HashMap<>();
        if (!tokenValue.isEmpty()) {
            streamHeaders.put("X-Plex-Token", tokenValue);
        }
        streamHeaders.put("X-Plex-Product", PlexClient.PRODUCT);
        streamHeaders.put("X-Plex-Version", PlexClient.VERSION);
        streamHeaders.put("User-Agent", "FieldOfStreams/" + PlexClient.VERSION + " (Android)");

        buildUi(videoTitle, videoSubtitle);
        setupFullscreen();
        handler.post(progressUpdater);

        if (sourceUrl.isEmpty()) {
            showError("No playable video was found for this item.");
        }
    }

    private void startPlayback(SurfaceTexture surfaceTexture) {
        if (sourceUrl.isEmpty()) {
            return;
        }
        releasePlayer();
        resumePromptShowing = false;
        lastSavedAt = 0;
        lastPlexReportAt = 0;
        if (resumePanel != null) {
            resumePanel.setVisibility(View.GONE);
        }
        if (endPanel != null) {
            endPanel.setVisibility(View.GONE);
        }
        if (tracksPanel != null) {
            tracksPanel.setVisibility(View.GONE);
        }
        if (captionView != null) {
            captionView.setVisibility(View.GONE);
        }
        loadTracksForCurrent();
        try {
            final MediaPlayer player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build());
            player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    if (mp != mediaPlayer) {
                        return;
                    }
                    prepared = true;
                    completed = false;
                    resumePromptShowing = false;
                    if (selectedAudio >= 0 && !audioStreams.isEmpty()) {
                        applyAudioSelection();
                    }
                    final boolean jumpToSaved = resumeNow;
                    resumeNow = false;
                    loading.setVisibility(View.GONE);
                    errorPanel.setVisibility(View.GONE);
                    if (endPanel != null) {
                        endPanel.setVisibility(View.GONE);
                    }
                    int duration = mp.getDuration();
                    if (duration > 0) {
                        seekBar.setMax(duration);
                        durationText.setText(formatTime(duration));
                    }
                    videoWidth = mp.getVideoWidth();
                    videoHeight = mp.getVideoHeight();
                    updateAspectRatio();
                    updatePipParams();

                    long saved = savedPosition(videoKey);
                    boolean canResume = saved >= MIN_RESUME_MS
                            && (duration <= 0 || duration - saved >= END_MARGIN_MS);
                    if (canResume && jumpToSaved) {
                        resumePositionMs = saved;
                        completed = false;
                        bottomBar.setVisibility(View.VISIBLE);
                        seekBar.setProgress((int) Math.min(saved, Math.max(duration, 0)));
                        timeText.setText(formatTime((int) saved));
                        try {
                            mp.seekTo((int) saved);
                            mp.start();
                        } catch (Exception e) {
                            showError("Playback stopped. Try again.");
                            return;
                        }
                        updatePlayPauseIcon();
                        reportToPlex("playing");
                        return;
                    }
                    if (canResume) {
                        resumePositionMs = saved;
                        resumePromptShowing = true;
                        bottomBar.setVisibility(View.GONE);
                        seekBar.setProgress((int) Math.min(saved, Math.max(duration, 0)));
                        timeText.setText(formatTime((int) saved));
                        showResumePrompt(saved);
                        updatePlayPauseIcon();
                        return;
                    }
                    if (saved > 0) {
                        clearSavedPosition();
                    }
                    bottomBar.setVisibility(View.VISIBLE);
                    mp.start();
                    updatePlayPauseIcon();
                    reportToPlex("playing");
                }
            });
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    if (mp != mediaPlayer) {
                        return;
                    }
                    completed = true;
                    updatePlayPauseIcon();
                    int duration = Math.max(mp.getDuration(), 0);
                    if (duration > 0) {
                        seekBar.setProgress(duration);
                        timeText.setText(formatTime(duration));
                    }
                    markWatchedOnPlex();
                    clearSavedPosition();
                    showEndPanel();
                }
            });
            player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    if (mp == mediaPlayer) {
                        if (tokenValue.isEmpty()) {
                            showError("This video could not play on this phone. Its format may not be supported, or the link may be unavailable.");
                        } else {
                            showError("This video could not play directly on this phone. Its format may need Plex to convert it, or the server may be unreachable.");
                        }
                    }
                    return true;
                }
            });
            player.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                @Override
                public boolean onInfo(MediaPlayer mp, int what, int extra) {
                    if (mp == mediaPlayer && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                        loading.setVisibility(View.GONE);
                    }
                    return false;
                }
            });
            player.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
                @Override
                public void onVideoSizeChanged(MediaPlayer mp, int width, int height) {
                    if (mp == mediaPlayer && width > 0 && height > 0) {
                        videoWidth = width;
                        videoHeight = height;
                        updateAspectRatio();
                        updatePipParams();
                    }
                }
            });
            player.setDataSource(this, Uri.parse(sourceUrl), streamHeaders);
            player.setSurface(new android.view.Surface(surfaceTexture));
            mediaPlayer = player;
            prepared = false;
            completed = false;
            seekBar.setProgress(0);
            timeText.setText("0:00");
            loading.setVisibility(View.VISIBLE);
            bottomBar.setVisibility(View.GONE);
            errorPanel.setVisibility(View.GONE);
            player.prepareAsync();
        } catch (Exception e) {
            releasePlayer();
            showError("Could not start the player.");
        }
    }

    private void releasePlayer() {
        stopNextCountdown();
        prepared = false;
        MediaPlayer player = mediaPlayer;
        mediaPlayer = null;
        if (player == null) {
            return;
        }
        try {
            player.setOnPreparedListener(null);
            player.setOnCompletionListener(null);
            player.setOnErrorListener(null);
            player.setOnInfoListener(null);
            player.setOnVideoSizeChangedListener(null);
        } catch (Exception ignored) {
            // Player already in a bad state.
        }
        try {
            if (player.isPlaying()) {
                player.stop();
            }
        } catch (Exception ignored) {
            // Player already stopped.
        }
        try {
            player.release();
        } catch (Exception ignored) {
            // Player already released.
        }
    }

    private void buildUi(String titleValue, String subtitleValue) {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        textureView = new TextureView(this);
        textureView.setSurfaceTextureListener(surfaceListener);
        root.addView(textureView, new FrameLayout.LayoutParams(MATCH, MATCH));

        loading = new ProgressBar(this);
        loading.setIndeterminate(true);
        if (loading.getIndeterminateDrawable() != null) {
            loading.getIndeterminateDrawable().setColorFilter(Ui.ACCENT, PorterDuff.Mode.SRC_IN);
        }
        root.addView(loading, new FrameLayout.LayoutParams(dp(46), dp(46), Gravity.CENTER));

        // Top bar: back, title, PiP, and Cast.
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(0x99000000);
        topBar.setPadding(dp(10), dp(8), dp(16), dp(8));

        TextView back = Ui.button(this, "\u2190  Back", 12, Ui.BTN_SECONDARY);
        back.setContentDescription("Back");
        back.setOnClickListener(v -> {
            skipAutoPip = true;
            finish();
        });
        topBar.addView(back, new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT)));

        LinearLayout titleColumn = new LinearLayout(this);
        titleColumn.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        titleParams.leftMargin = dp(10);
        topBar.addView(titleColumn, titleParams);

        titleView = uiText(titleValue, 15, Ui.TEXT, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleColumn.addView(titleView, new LinearLayout.LayoutParams(MATCH, WRAP));
        subView = uiText(subtitleValue, 11.5f, Ui.MUTED, false);
        subView.setSingleLine(true);
        subView.setEllipsize(TextUtils.TruncateAt.END);
        subView.setVisibility(subtitleValue.isEmpty() ? View.GONE : View.VISIBLE);
        titleColumn.addView(subView, new LinearLayout.LayoutParams(MATCH, WRAP));

        if (canLoadTracks()) {
            TextView tracksButton = Ui.button(this, "Tracks", 11.5f, Ui.BTN_SECONDARY);
            tracksButton.setContentDescription("Audio and subtitle tracks");
            tracksButton.setOnClickListener(v -> showTracksPanel());
            LinearLayout.LayoutParams tracksButtonParams =
                    new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT));
            tracksButtonParams.leftMargin = dp(8);
            topBar.addView(tracksButton, tracksButtonParams);
        }

        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            TextView pipButton = Ui.button(this, "PiP", 11.5f, Ui.BTN_SECONDARY);
            pipButton.setContentDescription("Play in a small window");
            pipButton.setOnClickListener(v -> enterPip());
            LinearLayout.LayoutParams pipButtonParams = new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT));
            pipButtonParams.leftMargin = dp(8);
            topBar.addView(pipButton, pipButtonParams);
        }

        TextView castButton = Ui.button(this, "Cast", 11.5f, Ui.BTN_SECONDARY);
        castButton.setContentDescription("Cast the phone screen to a TV");
        castButton.setOnClickListener(v -> openCastSettings());
        LinearLayout.LayoutParams castButtonParams = new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT));
        castButtonParams.leftMargin = dp(8);
        topBar.addView(castButton, castButtonParams);
        root.addView(topBar, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP));

        // Bottom bar: play/pause, time, seek bar.
        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER_VERTICAL);
        bottomBar.setBackgroundColor(0x99000000);
        bottomBar.setPadding(dp(14), dp(8), dp(16), dp(8));
        bottomBar.setVisibility(View.GONE);

        playPause = new ImageButton(this);
        playPause.setImageResource(R.drawable.ic_pause);
        playPause.setColorFilter(Ui.TEXT);
        playPause.setBackground(Ui.ripple(Ui.rounded(22, 0x22FFFFFF, 0, 0), 0x33FFFFFF));
        playPause.setPadding(dp(10), dp(10), dp(10), dp(10));
        playPause.setContentDescription("Pause");
        playPause.setOnClickListener(v -> togglePlayback());
        bottomBar.addView(playPause, new LinearLayout.LayoutParams(dp(44), dp(44)));

        timeText = uiText("0:00", 12, Ui.TEXT, true);
        LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        timeParams.leftMargin = dp(10);
        bottomBar.addView(timeText, timeParams);

        seekBar = new SeekBar(this);
        seekBar.setMax(1);
        seekBar.setProgress(0);
        seekBar.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        seekBar.setThumbTintList(ColorStateList.valueOf(Ui.ACCENT));
        seekBar.setProgressBackgroundTintList(ColorStateList.valueOf(0x55FFFFFF));
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) {
                    timeText.setText(formatTime(progress));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                scrubbing = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                scrubbing = false;
                MediaPlayer player = mediaPlayer;
                if (prepared && player != null) {
                    try {
                        completed = false;
                        stopNextCountdown();
                        if (endPanel != null) {
                            endPanel.setVisibility(View.GONE);
                        }
                        player.seekTo(bar.getProgress());
                    } catch (Exception ignored) {
                        // Ignore seeks while the player is shutting down.
                    }
                }
            }
        });
        LinearLayout.LayoutParams seekParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        seekParams.leftMargin = dp(6);
        seekParams.rightMargin = dp(6);
        bottomBar.addView(seekBar, seekParams);

        durationText = uiText("0:00", 12, Ui.MUTED, false);
        bottomBar.addView(durationText, new LinearLayout.LayoutParams(WRAP, WRAP));
        root.addView(bottomBar, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM));

        // Caption line for the chosen subtitle, above the bottom bar.
        captionView = uiText("", 17, Color.WHITE, false);
        captionView.setGravity(Gravity.CENTER);
        captionView.setBackground(Ui.rounded(8, 0xCC000000, 0, 0));
        captionView.setPadding(dp(12), dp(5), dp(12), dp(5));
        captionView.setLineSpacing(0, 1.12f);
        captionView.setMaxLines(4);
        captionView.setEllipsize(TextUtils.TruncateAt.END);
        captionView.setVisibility(View.GONE);
        FrameLayout.LayoutParams captionParams = new FrameLayout.LayoutParams(
                WRAP, WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        captionParams.bottomMargin = dp(86);
        captionParams.leftMargin = dp(20);
        captionParams.rightMargin = dp(20);
        root.addView(captionView, captionParams);

        // Error panel.
        errorPanel = new LinearLayout(this);
        errorPanel.setOrientation(LinearLayout.VERTICAL);
        errorPanel.setGravity(Gravity.CENTER_HORIZONTAL);
        errorPanel.setBackground(Ui.card());
        errorPanel.setPadding(dp(22), dp(20), dp(22), dp(20));
        errorPanel.setVisibility(View.GONE);

        errorText = uiText("", 14.5f, Ui.TEXT, false);
        errorText.setGravity(Gravity.CENTER);
        errorText.setLineSpacing(0, 1.15f);
        errorPanel.addView(errorText, new LinearLayout.LayoutParams(MATCH, WRAP));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        boolean fromPlex = !tokenValue.isEmpty();
        if (fromPlex) {
            TextView openPlex = Ui.button(this, "Open in Plex", 12.5f, Ui.BTN_PRIMARY);
            openPlex.setOnClickListener(v -> openInPlex());
            actions.addView(openPlex, new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f));
        }

        TextView close = Ui.button(this, "Back", 12.5f, fromPlex ? Ui.BTN_SECONDARY : Ui.BTN_PRIMARY);
        close.setOnClickListener(v -> {
            skipAutoPip = true;
            finish();
        });
                    LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f);
        closeParams.leftMargin = fromPlex ? dp(10) : 0;
        actions.addView(close, closeParams);

        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        actionsParams.topMargin = dp(16);
        errorPanel.addView(actions, actionsParams);

        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER);
        panelParams.leftMargin = dp(28);
        panelParams.rightMargin = dp(28);
        root.addView(errorPanel, panelParams);

        // Resume panel: asks whether to continue from the saved position.
        resumePanel = new LinearLayout(this);
        resumePanel.setOrientation(LinearLayout.VERTICAL);
        resumePanel.setBackground(Ui.card());
        resumePanel.setPadding(dp(22), dp(20), dp(22), dp(20));
        resumePanel.setVisibility(View.GONE);

        resumeLabel = uiText("", 15.5f, Ui.TEXT, true);
        resumeLabel.setGravity(Gravity.CENTER);
        resumeLabel.setLineSpacing(0, 1.12f);
        resumePanel.addView(resumeLabel, new LinearLayout.LayoutParams(MATCH, WRAP));

        TextView resumeNote = uiText("Saved on this phone from last time.", 12, Ui.MUTED, false);
        resumeNote.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        noteParams.topMargin = dp(6);
        resumePanel.addView(resumeNote, noteParams);

        LinearLayout resumeActions = new LinearLayout(this);
        resumeActions.setOrientation(LinearLayout.HORIZONTAL);
        TextView resumeButton = Ui.button(this, "Resume", 12.5f, Ui.BTN_PRIMARY);
        resumeButton.setOnClickListener(v -> chooseResume(true));
        resumeActions.addView(resumeButton, new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f));
        TextView startOver = Ui.button(this, "Start over", 12.5f, Ui.BTN_SECONDARY);
        startOver.setOnClickListener(v -> chooseResume(false));
        LinearLayout.LayoutParams startOverParams = new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f);
        startOverParams.leftMargin = dp(10);
        resumeActions.addView(startOver, startOverParams);
        LinearLayout.LayoutParams resumeActionsParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        resumeActionsParams.topMargin = dp(16);
        resumePanel.addView(resumeActions, resumeActionsParams);

        FrameLayout.LayoutParams resumeParams = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER);
        resumeParams.leftMargin = dp(28);
        resumeParams.rightMargin = dp(28);
        root.addView(resumePanel, resumeParams);

        // End panel: shown when an episode finishes and another one follows.
        endPanel = new LinearLayout(this);
        endPanel.setOrientation(LinearLayout.VERTICAL);
        endPanel.setGravity(Gravity.CENTER_HORIZONTAL);
        endPanel.setBackground(Ui.card());
        endPanel.setPadding(dp(22), dp(18), dp(22), dp(18));
        endPanel.setVisibility(View.GONE);

        TextView endHeading = uiText("EPISODE FINISHED", 11, Ui.ACCENT, true);
        endHeading.setLetterSpacing(0.12f);
        endPanel.addView(endHeading, new LinearLayout.LayoutParams(WRAP, WRAP));

        endLabel = uiText("", 14.5f, Ui.TEXT, true);
        endLabel.setGravity(Gravity.CENTER);
        endLabel.setMaxLines(2);
        endLabel.setEllipsize(TextUtils.TruncateAt.END);
        endLabel.setLineSpacing(0, 1.1f);
        LinearLayout.LayoutParams endLabelParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        endLabelParams.topMargin = dp(6);
        endPanel.addView(endLabel, endLabelParams);

        endCountdown = uiText("", 12.5f, Ui.ACCENT, false);
        endCountdown.setGravity(Gravity.CENTER);
        endCountdown.setLineSpacing(0, 1.1f);
        endCountdown.setVisibility(View.GONE);
        LinearLayout.LayoutParams countdownParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        countdownParams.topMargin = dp(8);
        endPanel.addView(endCountdown, countdownParams);

        LinearLayout endActions = new LinearLayout(this);
        endActions.setOrientation(LinearLayout.HORIZONTAL);
        endActions.setGravity(Gravity.CENTER_VERTICAL);

        TextView nextButton = Ui.button(this, "Next episode", 13, Ui.BTN_PRIMARY);
        nextButton.setOnClickListener(v -> playNextEpisode());
        endActions.addView(nextButton, new LinearLayout.LayoutParams(0, dp(Ui.BTN_HEIGHT), 1f));

        endCancel = Ui.button(this, "Cancel", 12.5f, Ui.BTN_SECONDARY);
        endCancel.setContentDescription("Cancel next episode");
        endCancel.setOnClickListener(v -> cancelNextCountdown());
        endCancel.setVisibility(View.GONE);
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT));
        cancelParams.leftMargin = dp(10);
        endActions.addView(endCancel, cancelParams);

        LinearLayout.LayoutParams endActionsParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        endActionsParams.topMargin = dp(14);
        endPanel.addView(endActions, endActionsParams);

        FrameLayout.LayoutParams endParams = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER);
        endParams.leftMargin = dp(28);
        endParams.rightMargin = dp(28);
        root.addView(endPanel, endParams);

        // Tracks panel: audio tracks and subtitles for a Plex video.
        tracksPanel = new LinearLayout(this);
        tracksPanel.setOrientation(LinearLayout.VERTICAL);
        tracksPanel.setBackground(Ui.card());
        tracksPanel.setPadding(dp(20), dp(16), dp(20), dp(16));
        tracksPanel.setVisibility(View.GONE);

        TextView tracksHeading = uiText("AUDIO AND SUBTITLES", 11, Ui.ACCENT, true);
        tracksHeading.setLetterSpacing(0.12f);
        tracksPanel.addView(tracksHeading, new LinearLayout.LayoutParams(WRAP, WRAP));

        ScrollView tracksScroll = new ScrollView(this);
        tracksScroll.setVerticalScrollBarEnabled(false);
        tracksList = new LinearLayout(this);
        tracksList.setOrientation(LinearLayout.VERTICAL);
        tracksScroll.addView(tracksList, new FrameLayout.LayoutParams(MATCH, WRAP));
        LinearLayout.LayoutParams tracksScrollParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        tracksScrollParams.topMargin = dp(4);
        tracksPanel.addView(tracksScroll, tracksScrollParams);

        FrameLayout.LayoutParams tracksPanelParams = new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER);
        tracksPanelParams.leftMargin = dp(48);
        tracksPanelParams.rightMargin = dp(48);
        root.addView(tracksPanel, tracksPanelParams);

        setContentView(root);
    }

    // ---------------------------------------------------------------------
    // Audio and subtitle tracks
    // ---------------------------------------------------------------------

    /** True when the player has what it needs to ask Plex for track details. */
    private boolean canLoadTracks() {
        return !serverUrl.isEmpty() && !clientId.isEmpty() && !tokenValue.isEmpty()
                && !ratingKeyFromKey(videoKey).isEmpty();
    }

    /** The Plex rating key from a playback key, which looks like server|ratingKey. */
    private static String ratingKeyFromKey(String key) {
        if (key == null) {
            return "";
        }
        int sep = key.lastIndexOf('|');
        return sep >= 0 ? key.substring(sep + 1).trim() : "";
    }

    /** The server part of a playback key, which looks like server|ratingKey. */
    private static String serverKeyFromKey(String key) {
        if (key == null) {
            return "";
        }
        int sep = key.lastIndexOf('|');
        return sep >= 0 ? key.substring(0, sep).trim() : "";
    }

    /**
     * Key for the saved audio and subtitle choice. Episodes of one show share
     * the show key, so the next episode uses the same tracks. A movie keeps its
     * own key.
     */
    private String trackScopeKey(PlexClient.Item item) {
        if (item == null) {
            return "";
        }
        String server = serverKeyFromKey(videoKey);
        if (item.isEpisode()) {
            String show = item.showKey == null ? "" : item.showKey.trim();
            if (show.isEmpty()) {
                String name = item.showTitle.isEmpty() ? item.parentTitle : item.showTitle;
                show = name == null ? "" : name.trim().toLowerCase(Locale.US);
            }
            if (show.isEmpty()) {
                show = item.ratingKey;
            }
            return server + "|show|" + show;
        }
        return server + "|item|" + item.ratingKey;
    }

    /** A short text that names the same track in another file of the same show. */
    private static String streamSignature(PlexClient.Stream stream) {
        if (stream == null) {
            return "";
        }
        String language = stream.languageCode == null ? "" : stream.languageCode.trim().toLowerCase(Locale.US);
        String name = stream.title == null ? "" : stream.title.trim().toLowerCase(Locale.US);
        if (name.isEmpty() && stream.displayTitle != null) {
            name = stream.displayTitle.trim().toLowerCase(Locale.US);
        }
        String codec = stream.codec == null ? "" : stream.codec.trim().toLowerCase(Locale.US);
        return language + "|" + name + "|" + codec + "|" + (stream.forced ? "f" : "");
    }

    /** Position of the stream that matches a saved choice, or -1. Language alone is the fallback. */
    private static int savedStreamPosition(List<PlexClient.Stream> streams, String saved, boolean subtitles) {
        if (saved == null || saved.isEmpty() || streams == null) {
            return -1;
        }
        for (int i = 0; i < streams.size(); i++) {
            PlexClient.Stream stream = streams.get(i);
            if (subtitles && stream.isImageSubtitle()) {
                continue;
            }
            if (streamSignature(stream).equals(saved)) {
                return i;
            }
        }
        int bar = saved.indexOf('|');
        String language = bar < 0 ? saved : saved.substring(0, bar);
        if (language.isEmpty()) {
            return -1;
        }
        for (int i = 0; i < streams.size(); i++) {
            PlexClient.Stream stream = streams.get(i);
            if (subtitles && stream.isImageSubtitle()) {
                continue;
            }
            String code = stream.languageCode == null ? "" : stream.languageCode.trim().toLowerCase(Locale.US);
            if (language.equals(code)) {
                return i;
            }
        }
        return -1;
    }

    /** Saves the audio or subtitle choice for this show or movie on the phone. */
    private void saveTrackChoice(String prefix, String value) {
        if (trackKey.isEmpty() || value == null || value.isEmpty()) {
            return;
        }
        playbackPrefs().edit().putString(prefix + trackKey, value).apply();
    }

    /** Reads audio and subtitle streams for the video that is playing now. */
    private void loadTracksForCurrent() {
        audioStreams.clear();
        subtitleStreams.clear();
        selectedAudio = -1;
        selectedSubtitle = -1;
        trackKey = "";
        cues = null;
        cueText = "";
        subtitleError = "";
        subtitleRequestSeq++;
        tracksLoading = false;
        tracksError = false;
        if (!canLoadTracks()) {
            return;
        }
        final String forVideo = sourceUrl;
        final String ratingKey = ratingKeyFromKey(videoKey);
        final String usedServer = serverUrl;
        final String usedToken = tokenValue;
        final String usedClient = clientId;
        tracksLoading = true;
        new Thread(() -> {
            PlexClient.Item item = null;
            boolean failed = false;
            try {
                item = PlexClient.fetchItem(usedServer, usedToken, usedClient, ratingKey);
            } catch (Exception e) {
                failed = true;
            }
            final PlexClient.Item result = item;
            final boolean error = failed;
            runOnUiThread(() -> {
                if (!forVideo.equals(sourceUrl) || !ratingKey.equals(ratingKeyFromKey(videoKey))) {
                    return;
                }
                tracksLoading = false;
                if (error || result == null || result.parts.isEmpty()) {
                    tracksError = true;
                    if (tracksPanel != null && tracksPanel.getVisibility() == View.VISIBLE) {
                        renderTracksPanel();
                    }
                    return;
                }
                PlexClient.Part part = result.parts.get(0);
                for (PlexClient.Stream stream : part.streams) {
                    if (stream.isAudio()) {
                        audioStreams.add(stream);
                    } else if (stream.isSubtitle()) {
                        subtitleStreams.add(stream);
                    }
                }
                sortByIndex(audioStreams);
                sortByIndex(subtitleStreams);
                trackKey = trackScopeKey(result);
                String savedAudio = playbackPrefs().getString("aud_" + trackKey, "");
                int savedAudioPosition = savedStreamPosition(audioStreams, savedAudio, false);
                selectedAudio = savedAudioPosition >= 0 ? savedAudioPosition : defaultAudioPosition();
                if (prepared && selectedAudio >= 0 && !applyAudioSelection() && savedAudioPosition >= 0) {
                    // The chosen audio track could not play in this file. Use the Plex default.
                    int fallback = defaultAudioPosition();
                    if (fallback >= 0 && fallback != selectedAudio) {
                        selectedAudio = fallback;
                        applyAudioSelection();
                    }
                }
                autoChoosingTrack = true;
                try {
                    String savedSubtitle = playbackPrefs().getString("sub_" + trackKey, "");
                    if ("off".equals(savedSubtitle)) {
                        selectedSubtitle = -1;
                    } else {
                        int subtitlePosition = savedStreamPosition(subtitleStreams, savedSubtitle, true);
                        if (subtitlePosition < 0) {
                            subtitlePosition = defaultSubtitlePosition();
                        }
                        if (subtitlePosition >= 0) {
                            chooseSubtitle(subtitlePosition);
                        }
                    }
                } finally {
                    autoChoosingTrack = false;
                }
                if (tracksPanel != null && tracksPanel.getVisibility() == View.VISIBLE) {
                    renderTracksPanel();
                }
                updateCaption(currentPosition());
            });
        }, "player-tracks").start();
    }

    private static void sortByIndex(List<PlexClient.Stream> streams) {
        Collections.sort(streams, new Comparator<PlexClient.Stream>() {
            @Override
            public int compare(PlexClient.Stream a, PlexClient.Stream b) {
                int left = a.index < 0 ? Integer.MAX_VALUE : a.index;
                int right = b.index < 0 ? Integer.MAX_VALUE : b.index;
                return Integer.compare(left, right);
            }
        });
    }

    /** The audio stream Plex marks as selected, or the first one. */
    private int defaultAudioPosition() {
        for (int i = 0; i < audioStreams.size(); i++) {
            if (audioStreams.get(i).selected) {
                return i;
            }
        }
        return audioStreams.isEmpty() ? -1 : 0;
    }

    /** The subtitle Plex marks as selected, when it is a text subtitle. */
    private int defaultSubtitlePosition() {
        for (int i = 0; i < subtitleStreams.size(); i++) {
            PlexClient.Stream stream = subtitleStreams.get(i);
            if (stream.selected && !stream.isImageSubtitle()) {
                return i;
            }
        }
        return -1;
    }

    private int currentPosition() {
        MediaPlayer player = mediaPlayer;
        if (player == null || !prepared) {
            return 0;
        }
        try {
            return Math.max(0, player.getCurrentPosition());
        } catch (Exception e) {
            return 0;
        }
    }

    /** Switches the audio to the chosen Plex stream, matched by track order. */
    private boolean applyAudioSelection() {
        MediaPlayer player = mediaPlayer;
        if (player == null || !prepared || selectedAudio < 0) {
            return false;
        }
        try {
            MediaPlayer.TrackInfo[] infos = player.getTrackInfo();
            List<Integer> audioTracks = new ArrayList<>();
            if (infos != null) {
                for (int i = 0; i < infos.length; i++) {
                    if (infos[i] != null && infos[i].getTrackType()
                            == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) {
                        audioTracks.add(i);
                    }
                }
            }
            if (audioTracks.isEmpty()) {
                return false;
            }
            if (selectedAudio >= audioTracks.size()) {
                return false;
            }
            player.selectTrack(audioTracks.get(selectedAudio));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void chooseAudio(int position) {
        if (position < 0 || position >= audioStreams.size()) {
            return;
        }
        int previous = selectedAudio;
        selectedAudio = position;
        if (prepared && mediaPlayer != null && !applyAudioSelection()) {
            selectedAudio = previous;
            Toast.makeText(this, "This phone could not switch the audio track.", Toast.LENGTH_SHORT).show();
        } else {
            saveTrackChoice("aud_", streamSignature(audioStreams.get(position)));
        }
        renderTracksPanel();
    }

    private void chooseSubtitle(int position) {
        if (position >= 0 && position < subtitleStreams.size()
                && subtitleStreams.get(position).isImageSubtitle()) {
            // Image subtitles cannot show here. Keep the subtitle that is on.
            Toast.makeText(this, "This subtitle is an image format. It cannot show in this player.",
                    Toast.LENGTH_LONG).show();
            renderTracksPanel();
            return;
        }
        subtitleRequestSeq++;
        subtitleError = "";
        cues = null;
        if (position < 0 || position >= subtitleStreams.size()) {
            selectedSubtitle = -1;
            if (!autoChoosingTrack) {
                saveTrackChoice("sub_", "off");
            }
            updateCaption(currentPosition());
            renderTracksPanel();
            return;
        }
        PlexClient.Stream stream = subtitleStreams.get(position);
        selectedSubtitle = position;
        if (!autoChoosingTrack) {
            saveTrackChoice("sub_", streamSignature(stream));
        }
        updateCaption(currentPosition());
        final String cacheKey = stream.id.isEmpty() ? String.valueOf(position) : stream.id;
        List<Cue> cached = subtitleCache.get(cacheKey);
        if (cached != null) {
            cues = cached;
            renderTracksPanel();
            updateCaption(currentPosition());
            return;
        }
        final String url = PlexClient.subtitleUrl(serverUrl, stream);
        if (url.isEmpty()) {
            subtitleError = "This subtitle has no download link.";
            renderTracksPanel();
            return;
        }
        final int request = subtitleRequestSeq;
        final String forVideo = sourceUrl;
        renderTracksPanel();
        new Thread(() -> {
            String text = null;
            boolean failed = false;
            try {
                text = downloadText(url, 2 * 1024 * 1024);
            } catch (Exception e) {
                failed = true;
            }
            final String body = text;
            final boolean error = failed;
            runOnUiThread(() -> {
                if (request != subtitleRequestSeq || !forVideo.equals(sourceUrl)) {
                    return;
                }
                List<Cue> parsed = error ? null : parseCues(body);
                if (error) {
                    subtitleError = "Couldn't load this subtitle from your Plex server.";
                } else if (parsed == null || parsed.isEmpty()) {
                    subtitleError = "This subtitle has no text this player can show.";
                } else {
                    subtitleCache.put(cacheKey, parsed);
                    cues = parsed;
                    subtitleError = "";
                }
                updateCaption(currentPosition());
                renderTracksPanel();
            });
        }, "player-subtitle").start();
    }

    /** Shows or hides the caption line for the current playback time. */
    private void updateCaption(int positionMs) {
        if (captionView == null) {
            return;
        }
        String text = "";
        if (positionMs >= 0 && selectedSubtitle >= 0 && cues != null && !cues.isEmpty()) {
            for (Cue cue : cues) {
                if (positionMs >= cue.startMs && positionMs < cue.endMs) {
                    text = cue.text;
                    break;
                }
                if (cue.startMs > positionMs) {
                    break;
                }
            }
        }
        if (text.equals(cueText)) {
            return;
        }
        cueText = text;
        if (text.isEmpty()) {
            captionView.setVisibility(View.GONE);
        } else {
            captionView.setText(text);
            if (!inPipMode) {
                captionView.setVisibility(View.VISIBLE);
            }
        }
    }

    private void showTracksPanel() {
        if (tracksPanel == null) {
            return;
        }
        renderTracksPanel();
        tracksPanel.setVisibility(View.VISIBLE);
        tracksPanel.bringToFront();
    }

    private void hideTracksPanel() {
        if (tracksPanel != null) {
            tracksPanel.setVisibility(View.GONE);
        }
    }

    private void renderTracksPanel() {
        if (tracksList == null) {
            return;
        }
        tracksList.removeAllViews();
        if (tracksLoading) {
            tracksList.addView(uiText("Checking audio and subtitle tracks\u2026", 12.5f, Ui.MUTED, false),
                    new LinearLayout.LayoutParams(MATCH, WRAP));
            addPanelClose();
            return;
        }
        if (tracksError) {
            TextView note = uiText("Couldn't load tracks for this video. Check that your Plex server can be reached, then try again.",
                    12.5f, Ui.MUTED, false);
            note.setLineSpacing(0, 1.15f);
            tracksList.addView(note, new LinearLayout.LayoutParams(MATCH, WRAP));
            addPanelClose();
            return;
        }
        tracksList.addView(uiText("AUDIO", 11, Ui.ACCENT, true),
                new LinearLayout.LayoutParams(MATCH, WRAP));
        if (audioStreams.isEmpty()) {
            tracksList.addView(uiText("No audio tracks were listed for this file.", 12.5f, Ui.MUTED, false),
                    panelNoteParams());
        } else {
            for (int i = 0; i < audioStreams.size(); i++) {
                final int position = i;
                String label = audioLabel(audioStreams.get(i), i);
                tracksList.addView(panelRow(label, i == selectedAudio, () -> chooseAudio(position)),
                        panelRowParams());
            }
        }
        TextView subtitleHeading = uiText("SUBTITLES", 11, Ui.ACCENT, true);
        LinearLayout.LayoutParams subtitleHeadingParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        subtitleHeadingParams.topMargin = dp(14);
        tracksList.addView(subtitleHeading, subtitleHeadingParams);
        TextView off = panelRow("Off", selectedSubtitle < 0, () -> chooseSubtitle(-1));
        off.setContentDescription("Subtitles off" + (selectedSubtitle < 0 ? ", selected" : ""));
        tracksList.addView(off, panelRowParams());
        if (subtitleStreams.isEmpty()) {
            tracksList.addView(uiText("No subtitle tracks were listed for this file.", 12.5f, Ui.MUTED, false),
                    panelNoteParams());
        } else {
            for (int i = 0; i < subtitleStreams.size(); i++) {
                final int position = i;
                String label = subtitleLabel(subtitleStreams.get(i), i);
                tracksList.addView(panelRow(label, i == selectedSubtitle, () -> chooseSubtitle(position)),
                        panelRowParams());
            }
        }
        if (selectedSubtitle >= 0 && subtitleError.isEmpty() && cues == null) {
            tracksList.addView(uiText("Loading subtitle\u2026", 12, Ui.MUTED, false), panelNoteParams());
        } else if (!subtitleError.isEmpty()) {
            tracksList.addView(uiText(subtitleError, 12, Ui.MUTED, false), panelNoteParams());
        }
        addPanelClose();
    }

    private void addPanelClose() {
        TextView close = Ui.button(this, "Close", 12, Ui.BTN_SECONDARY);
        close.setContentDescription("Close tracks");
        close.setOnClickListener(v -> hideTracksPanel());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP, dp(Ui.BTN_HEIGHT));
        params.topMargin = dp(14);
        tracksList.addView(close, params);
    }

    private TextView panelRow(String label, boolean selected, final Runnable onClick) {
        TextView row = Ui.button(this, label, 12, selected ? Ui.BTN_PRIMARY : Ui.BTN_SECONDARY);
        row.setContentDescription(label + (selected ? ", selected" : ""));
        row.setOnClickListener(v -> onClick.run());
        return row;
    }

    private LinearLayout.LayoutParams panelRowParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, dp(Ui.BTN_HEIGHT));
        params.topMargin = dp(6);
        return params;
    }

    private LinearLayout.LayoutParams panelNoteParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(6);
        return params;
    }

    private String audioLabel(PlexClient.Stream stream, int position) {
        String label = streamLabel(stream);
        return label.isEmpty() ? "Audio " + (position + 1) : label;
    }

    private String subtitleLabel(PlexClient.Stream stream, int position) {
        String label = streamLabel(stream);
        if (label.isEmpty()) {
            label = "Subtitle " + (position + 1);
        }
        if (stream.forced && !label.toLowerCase(Locale.US).contains("forced")) {
            label = label + " \u00B7 Forced";
        }
        if (stream.isImageSubtitle()) {
            label = label + " \u00B7 image, not supported";
        }
        return label;
    }

    /** Plex label when there is one, else language, codec, and channels. */
    private static String streamLabel(PlexClient.Stream stream) {
        String display = stream.displayTitle == null ? "" : stream.displayTitle.trim();
        if (!display.isEmpty()) {
            return display;
        }
        String value = stream.title == null ? "" : stream.title.trim();
        String language = stream.language == null ? "" : stream.language.trim();
        if (language.isEmpty() && stream.languageCode != null) {
            language = stream.languageCode.trim().toUpperCase(Locale.US);
        }
        if (!language.isEmpty()) {
            value = value.isEmpty() ? language : value + " \u00B7 " + language;
        }
        String codec = stream.codec == null ? "" : stream.codec.trim().toUpperCase(Locale.US);
        if (!codec.isEmpty()) {
            value = value.isEmpty() ? codec : value + " \u00B7 " + codec;
        }
        if (stream.channels > 0) {
            value = value + " " + channelLabel(stream.channels);
        }
        return value;
    }

    private static String channelLabel(int channels) {
        if (channels == 1) {
            return "Mono";
        }
        if (channels == 2) {
            return "Stereo";
        }
        if (channels == 6) {
            return "5.1";
        }
        if (channels == 8) {
            return "7.1";
        }
        return channels + " channels";
    }

    private String downloadText(String url, int maxBytes) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(12000);
            connection.setRequestProperty("Accept", "*/*");
            if (!tokenValue.isEmpty()) {
                connection.setRequestProperty("X-Plex-Token", tokenValue);
            }
            connection.setRequestProperty("X-Plex-Product", PlexClient.PRODUCT);
            connection.setRequestProperty("X-Plex-Version", PlexClient.VERSION);
            connection.setRequestProperty("X-Plex-Client-Identifier", clientId);
            connection.setRequestProperty("User-Agent", "FieldOfStreams/" + PlexClient.VERSION + " (Android)");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("Plex returned HTTP " + code);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            InputStream in = connection.getInputStream();
            try {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    out.write(buffer, 0, count);
                    if (out.size() >= maxBytes) {
                        break;
                    }
                }
            } finally {
                in.close();
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** Reads SRT or WebVTT subtitle text into timed cues. Other text gives an empty list. */
    static List<Cue> parseCues(String raw) {
        List<Cue> result = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) {
            return result;
        }
        String text = raw.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = text.split("\n", -1);
        Cue current = null;
        StringBuilder body = new StringBuilder();
        for (String line : lines) {
            int arrow = line.indexOf("-->");
            if (arrow > 0) {
                if (current != null) {
                    finishCue(current, body, result);
                }
                current = new Cue();
                current.startMs = parseCueTime(line.substring(0, arrow));
                current.endMs = parseCueTime(line.substring(arrow + 3));
                body.setLength(0);
                if (current.startMs < 0 || current.endMs <= current.startMs) {
                    current = null;
                }
                continue;
            }
            if (current == null) {
                continue;
            }
            if (line.trim().isEmpty()) {
                finishCue(current, body, result);
                current = null;
            } else {
                if (body.length() > 0) {
                    body.append('\n');
                }
                body.append(cleanCueLine(line));
            }
        }
        if (current != null) {
            finishCue(current, body, result);
        }
        Collections.sort(result, new Comparator<Cue>() {
            @Override
            public int compare(Cue a, Cue b) {
                return Long.compare(a.startMs, b.startMs);
            }
        });
        return result;
    }

    private static void finishCue(Cue cue, StringBuilder body, List<Cue> result) {
        String text = body.toString().trim();
        if (!text.isEmpty()) {
            Cue saved = new Cue();
            saved.startMs = cue.startMs;
            saved.endMs = cue.endMs;
            saved.text = text;
            result.add(saved);
        }
    }

    private static String cleanCueLine(String line) {
        String value = line.replaceAll("<[^>]*>", "");
        value = value.replaceAll("\\{\\\\[^}]*\\}", "");
        value = value.replace("\\N", "\n").replace("\\n", "\n");
        value = value.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&nbsp;", " ");
        return value.trim();
    }

    /** Reads 00:01:02,500 or 00:01:02.500 or 01:02.500 into milliseconds, or -1. */
    private static long parseCueTime(String raw) {
        if (raw == null) {
            return -1;
        }
        String value = raw.trim();
        int space = value.indexOf(' ');
        if (space > 0) {
            value = value.substring(0, space);
        }
        if (value.isEmpty()) {
            return -1;
        }
        String[] parts = value.split(":");
        if (parts.length < 2 || parts.length > 3) {
            return -1;
        }
        try {
            long hours = 0;
            int index = 0;
            if (parts.length == 3) {
                hours = Long.parseLong(parts[0].trim());
                index = 1;
            }
            long minutes = Long.parseLong(parts[index].trim());
            double seconds = Double.parseDouble(parts[index + 1].trim().replace(',', '.'));
            return hours * 3600000L + minutes * 60000L + Math.round(seconds * 1000);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void updateAspectRatio() {
        if (textureView == null || videoWidth <= 0 || videoHeight <= 0) {
            return;
        }
        int viewWidth = textureView.getWidth();
        int viewHeight = textureView.getHeight();
        if (viewWidth <= 0 || viewHeight <= 0) {
            return;
        }
        float scale = Math.min((float) viewWidth / videoWidth, (float) viewHeight / videoHeight);
        float scaledWidth = videoWidth * scale;
        float scaledHeight = videoHeight * scale;
        Matrix matrix = new Matrix();
        matrix.setScale(scaledWidth / viewWidth, scaledHeight / viewHeight,
                viewWidth / 2f, viewHeight / 2f);
        textureView.setTransform(matrix);
    }

    private void setupFullscreen() {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            window.setNavigationBarContrastEnforced(false);
            View decor = window.getDecorView();
            WindowInsetsController controller = decor == null ? null : decor.getWindowInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.systemBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            window.setStatusBarColor(Color.BLACK);
            window.setNavigationBarColor(Color.BLACK);
            window.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                    WindowManager.LayoutParams.FLAG_FULLSCREEN);
            View decor = window.getDecorView();
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(attributes);
        }
    }

    private void togglePlayback() {
        MediaPlayer player = mediaPlayer;
        if (!prepared || player == null) {
            return;
        }
        try {
            if (player.isPlaying()) {
                player.pause();
                savePosition();
                reportToPlex("paused");
                updatePlayPauseIcon();
                return;
            }
            int duration = player.getDuration();
            boolean atEnd = completed || (duration > 0 && player.getCurrentPosition() >= duration - 500);
            if (atEnd) {
                stopNextCountdown();
                if (endPanel != null) {
                    endPanel.setVisibility(View.GONE);
                }
                SurfaceTexture surface = textureView == null ? null : textureView.getSurfaceTexture();
                if (surface != null) {
                    startPlayback(surface);
                    return;
                }
                player.seekTo(0);
                completed = false;
            }
            player.start();
            reportToPlex("playing");
        } catch (Exception e) {
            showError("Playback stopped. Try again.");
            return;
        }
        updatePlayPauseIcon();
    }

    private void updatePlayPauseIcon() {
        if (playPause == null) {
            return;
        }
        boolean playing = mediaPlayer != null && mediaPlayer.isPlaying();
        playPause.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        playPause.setContentDescription(playing ? "Pause" : "Play");
    }

    private void showError(String message) {
        stopNextCountdown();
        prepared = false;
        completed = false;
        resumePromptShowing = false;
        if (loading != null) {
            loading.setVisibility(View.GONE);
        }
        if (bottomBar != null) {
            bottomBar.setVisibility(View.GONE);
        }
        if (resumePanel != null) {
            resumePanel.setVisibility(View.GONE);
        }
        if (endPanel != null) {
            endPanel.setVisibility(View.GONE);
        }
        if (tracksPanel != null) {
            tracksPanel.setVisibility(View.GONE);
        }
        if (captionView != null) {
            captionView.setVisibility(View.GONE);
        }
        releasePlayer();
        if (errorText != null) {
            errorText.setText(message);
        }
        if (errorPanel != null) {
            errorPanel.setVisibility(View.VISIBLE);
            errorPanel.bringToFront();
        }
    }

    private void openInPlex() {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(PLEX_PACKAGE);
            if (launch != null) {
                startActivity(launch);
                return;
            }
        } catch (Exception ignored) {
            // Fall through to the store page.
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=" + PLEX_PACKAGE)));
        } catch (Exception ignored) {
            // Nothing else to open.
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        skipAutoPip = false;
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopNextCountdown();
        boolean keepPlaying = inPipMode || enteringPip
                || (Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode());
        MediaPlayer player = mediaPlayer;
        if (!keepPlaying && player != null && prepared && player.isPlaying()) {
            try {
                player.pause();
            } catch (Exception ignored) {
                // Ignore pause errors while leaving the screen.
            }
            updatePlayPauseIcon();
        }
        savePosition();
        if (!keepPlaying) {
            reportToPlex("paused");
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopNextCountdown();
        // If the app went to the background without a small window, do not keep audio playing.
        if (!inPipMode && !(Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode())) {
            MediaPlayer player = mediaPlayer;
            if (player != null && prepared && player.isPlaying()) {
                try {
                    player.pause();
                } catch (Exception ignored) {
                    // Ignore pause errors while leaving the screen.
                }
                updatePlayPauseIcon();
            }
            savePosition();
        }
    }

    // ---------------------------------------------------------------------
    // Picture-in-picture and cast
    // ---------------------------------------------------------------------

    private void updatePipParams() {
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        try {
            PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder();
            if (videoWidth > 0 && videoHeight > 0) {
                builder.setAspectRatio(new Rational(videoWidth, videoHeight));
            } else {
                builder.setAspectRatio(new Rational(16, 9));
            }
            pipParams = builder.build();
        } catch (Exception ignored) {
            // Keep the last good parameters.
        }
    }

    /** Enters the small floating window when the phone can do it. */
    private boolean enterPip() {
        if (Build.VERSION.SDK_INT < 26
                || !getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            Toast.makeText(this, "This phone cannot show a small video window.", Toast.LENGTH_SHORT).show();
            return false;
        }
        MediaPlayer player = mediaPlayer;
        if (!prepared || player == null) {
            return false;
        }
        updatePipParams();
        enteringPip = true;
        boolean entered = false;
        try {
            entered = enterPictureInPictureMode(pipParams);
        } catch (Exception ignored) {
            // Reported below.
        }
        if (!entered) {
            enteringPip = false;
            Toast.makeText(this, "Could not open the small video window.", Toast.LENGTH_SHORT).show();
        }
        return entered;
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (skipAutoPip) {
            skipAutoPip = false;
            return;
        }
        MediaPlayer player = mediaPlayer;
        if (prepared && player != null && player.isPlaying() && !resumePromptShowing
                && !inPipMode) {
            enterPip();
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPip, Configuration config) {
        super.onPictureInPictureModeChanged(isInPip, config);
        inPipMode = isInPip;
        enteringPip = false;
        if (isInPip) {
            stopNextCountdown();
            if (topBar != null) {
                topBar.setVisibility(View.GONE);
            }
            if (bottomBar != null) {
                bottomBar.setVisibility(View.GONE);
            }
            if (resumePanel != null) {
                resumePanel.setVisibility(View.GONE);
            }
            if (endPanel != null) {
                endPanel.setVisibility(View.GONE);
            }
            if (tracksPanel != null) {
                tracksPanel.setVisibility(View.GONE);
            }
            if (captionView != null) {
                captionView.setVisibility(View.GONE);
            }
        } else {
            if (topBar != null) {
                topBar.setVisibility(View.VISIBLE);
            }
            if (captionView != null && !cueText.isEmpty()) {
                captionView.setVisibility(View.VISIBLE);
            }
            if (bottomBar != null) {
                bottomBar.setVisibility(prepared && mediaPlayer != null && !resumePromptShowing
                        ? View.VISIBLE : View.GONE);
            }
            if (resumePanel != null) {
                resumePanel.setVisibility(resumePromptShowing ? View.VISIBLE : View.GONE);
            }
            boolean showEnd = completed && queueKeys.length > 0;
            if (endPanel != null) {
                endPanel.setVisibility(showEnd ? View.VISIBLE : View.GONE);
            }
        }
    }

    /** Opens the phone's own cast or screen mirror settings. */
    private void openCastSettings() {
        skipAutoPip = true;
        try {
            startActivity(new Intent("android.settings.CAST_SETTINGS"));
            Toast.makeText(this, "Pick a TV in Cast settings, then return to play.", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this,
                    "This phone has no Cast settings. Use Cast or Smart View in the quick settings panel.",
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onDestroy() {
        if (!completed) {
            reportToPlex("stopped");
        }
        savePosition();
        stopNextCountdown();
        handler.removeCallbacks(progressUpdater);
        releasePlayer();
        super.onDestroy();
    }

    /**
     * Sends the current playback position to the Plex server, so Continue watching
     * and the next episode show the same place in other Plex apps.
     */
    private void reportToPlex(final String state) {
        if (!canLoadTracks()) {
            return;
        }
        MediaPlayer player = mediaPlayer;
        if (player == null || !prepared) {
            return;
        }
        final String ratingKey = ratingKeyFromKey(videoKey);
        final long positionMs;
        final long durationMs;
        try {
            durationMs = Math.max(player.getDuration(), 0);
            positionMs = completed ? durationMs : Math.max(player.getCurrentPosition(), 0);
        } catch (Exception e) {
            return;
        }
        lastPlexReportAt = SystemClock.uptimeMillis();
        final String usedServer = serverUrl;
        final String usedToken = tokenValue;
        final String usedClient = clientId;
        new Thread(() -> {
            try {
                PlexClient.reportProgress(usedServer, usedToken, usedClient,
                        ratingKey, state, positionMs, durationMs);
            } catch (Exception ignored) {
                // Progress sharing needs the server. Playback itself does not.
            }
        }).start();
    }

    /** Marks the video watched on the Plex server when it finishes. */
    private void markWatchedOnPlex() {
        if (!canLoadTracks()) {
            return;
        }
        final String ratingKey = ratingKeyFromKey(videoKey);
        final String playedServerKey = serverKeyFromKey(videoKey);
        final String usedServer = serverUrl;
        final String usedToken = tokenValue;
        final String usedClient = clientId;
        new Thread(() -> {
            try {
                PlexClient.markWatched(usedServer, usedToken, usedClient, ratingKey, true);
            } catch (Exception ignored) {
                // Finished state needs the server. Playback itself does not.
            }
            // Keep a local copy in the watched history on the phone.
            try {
                PlexClient.Item finished = PlexClient.fetchItem(usedServer, usedToken,
                        usedClient, ratingKey);
                History.Entry entry = History.fromPlex(finished);
                if (entry != null) {
                    entry.server = playedServerKey;
                    History.markWatched(getSharedPreferences(History.PREFS, MODE_PRIVATE), entry);
                    final android.content.Context appContext = getApplicationContext();
                    runOnUiThread(() -> WidgetProvider.refresh(appContext));
                }
            } catch (Exception ignored) {
                // The watched history keeps the entries already saved.
            }
        }).start();
    }

    private SharedPreferences playbackPrefs() {
        return getSharedPreferences(PREF_PLAYBACK, MODE_PRIVATE);
    }

    private long savedPosition(String key) {
        return savedPositionFor(this, key);
    }

    /** Reads the saved position for a playback key, for screens that show Continue watching. */
    static long savedPositionFor(Context context, String key) {
        if (context == null || key == null || key.isEmpty()) {
            return 0L;
        }
        return context.getSharedPreferences(PREF_PLAYBACK, MODE_PRIVATE).getLong("pos_" + key, 0L);
    }

    /** Saves the current position, or clears it when the video is near its start or its end. */
    private void savePosition() {
        if (videoKey.isEmpty() || resumePromptShowing) {
            return;
        }
        MediaPlayer player = mediaPlayer;
        if (player == null || !prepared) {
            return;
        }
        try {
            if (completed) {
                clearSavedPosition();
                return;
            }
            int position = player.getCurrentPosition();
            int duration = player.getDuration();
            if (position < MIN_RESUME_MS
                    || (duration > 0 && duration - position < END_MARGIN_MS)) {
                clearSavedPosition();
                return;
            }
            playbackPrefs().edit().putLong("pos_" + videoKey, (long) position).apply();
        } catch (Exception ignored) {
            // The player is shutting down.
        }
    }

    private void clearSavedPosition() {
        if (videoKey.isEmpty()) {
            return;
        }
        playbackPrefs().edit().remove("pos_" + videoKey).apply();
    }

    private void showResumePrompt(long savedMs) {
        if (resumeLabel != null) {
            resumeLabel.setText("Resume from " + formatTime((int) savedMs) + "?");
        }
        if (resumePanel != null) {
            resumePanel.setVisibility(View.VISIBLE);
            resumePanel.bringToFront();
        }
    }

    private void chooseResume(boolean resume) {
        MediaPlayer player = mediaPlayer;
        if (!prepared || player == null) {
            return;
        }
        stopNextCountdown();
        if (endPanel != null) {
            endPanel.setVisibility(View.GONE);
        }
        resumePromptShowing = false;
        if (resumePanel != null) {
            resumePanel.setVisibility(View.GONE);
        }
        if (bottomBar != null) {
            bottomBar.setVisibility(View.VISIBLE);
        }
        try {
            completed = false;
            if (resume && resumePositionMs > 0) {
                player.seekTo((int) resumePositionMs);
            } else {
                clearSavedPosition();
                player.seekTo(0);
                if (timeText != null) {
                    timeText.setText("0:00");
                }
            }
            player.start();
        } catch (Exception e) {
            showError("Playback stopped. Try again.");
            return;
        }
        updatePlayPauseIcon();
    }

    private void showEndPanel() {
        if (queueKeys.length == 0 || endPanel == null || inPipMode) {
            stopNextCountdown();
            return;
        }
        String nextName = queueTitles.length > 0 ? safe(queueTitles[0]) : "";
        endLabel.setText(nextName.isEmpty() ? "The next episode is ready." : "Up next: " + nextName);
        endPanel.setVisibility(View.VISIBLE);
        endPanel.bringToFront();
        startNextCountdown();
    }

    /** Starts the 5-second countdown that plays the next episode by itself. */
    private void startNextCountdown() {
        if (queueKeys.length == 0 || inPipMode || endPanel == null) {
            return;
        }
        handler.removeCallbacks(nextCountdown);
        countdownLeft = NEXT_COUNTDOWN_SECONDS;
        countdownActive = true;
        if (endCancel != null) {
            endCancel.setVisibility(View.VISIBLE);
        }
        updateCountdownText();
        handler.postDelayed(nextCountdown, COUNTDOWN_STEP_MS);
    }

    /** Stops the countdown but leaves the end panel so Next episode still works by hand. */
    private void cancelNextCountdown() {
        stopNextCountdown();
    }

    /** Stops and clears the countdown timer. Safe to call at any time. */
    private void stopNextCountdown() {
        handler.removeCallbacks(nextCountdown);
        countdownActive = false;
        countdownLeft = 0;
        if (endCountdown != null) {
            endCountdown.setVisibility(View.GONE);
        }
        if (endCancel != null) {
            endCancel.setVisibility(View.GONE);
        }
    }

    private void updateCountdownText() {
        if (endCountdown == null) {
            return;
        }
        if (!countdownActive || countdownLeft <= 0) {
            endCountdown.setVisibility(View.GONE);
            return;
        }
        endCountdown.setVisibility(View.VISIBLE);
        endCountdown.setText("Playing next episode in " + countdownLeft
                + (countdownLeft == 1 ? " second\u2026" : " seconds\u2026"));
    }

    private void playNextEpisode() {
        stopNextCountdown();
        if (queueKeys.length == 0) {
            return;
        }
        if (endPanel != null) {
            endPanel.setVisibility(View.GONE);
        }
        if (resumePanel != null) {
            resumePanel.setVisibility(View.GONE);
        }
        resumePromptShowing = false;
        resumeNow = false;
        videoKey = safe(queueKeys[0]);
        videoTitle = queueTitles.length > 0 ? safe(queueTitles[0]) : "";
        videoSubtitle = queueSubtitles.length > 0 ? safe(queueSubtitles[0]) : "";
        sourceUrl = queueUrls.length > 0 ? safe(queueUrls[0]) : "";
        queueKeys = Arrays.copyOfRange(queueKeys, 1, queueKeys.length);
        queueTitles = queueTitles.length > 1 ? Arrays.copyOfRange(queueTitles, 1, queueTitles.length) : new String[0];
        queueSubtitles = queueSubtitles.length > 1
                ? Arrays.copyOfRange(queueSubtitles, 1, queueSubtitles.length) : new String[0];
        queueUrls = queueUrls.length > 1 ? Arrays.copyOfRange(queueUrls, 1, queueUrls.length) : new String[0];
        updateHeader();
        SurfaceTexture surface = textureView == null ? null : textureView.getSurfaceTexture();
        if (surface != null && !sourceUrl.isEmpty()) {
            startPlayback(surface);
        } else {
            showError("The next episode has no playable video file.");
        }
    }

    private void updateHeader() {
        if (titleView != null) {
            titleView.setText(videoTitle);
        }
        if (subView != null) {
            subView.setText(videoSubtitle);
            subView.setVisibility(videoSubtitle.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    private TextView uiText(CharSequence value, float sizeSp, int color, boolean bold) {
        return Ui.text(this, value, sizeSp, color, bold);
    }

    private static int dp(float value) {
        return Ui.dp(value);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String[] stringArray(Intent intent, String name) {
        String[] value = intent.getStringArrayExtra(name);
        return value == null ? new String[0] : value;
    }

    static String formatTime(int milliseconds) {
        long totalSeconds = Math.max(0, milliseconds) / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%d:%02d", minutes, seconds);
    }
}
