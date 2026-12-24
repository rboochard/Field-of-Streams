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
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Arrays;
import java.util.HashMap;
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

    private static final String PLEX_PACKAGE = "com.plexapp.android";
    private static final String PREF_PLAYBACK = "plex_playback";
    private static final long MIN_RESUME_MS = 5000L;
    private static final long END_MARGIN_MS = 15000L;
    private static final long SAVE_EVERY_MS = 2000L;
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

    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaPlayer mediaPlayer;
    private String sourceUrl = "";
    private Map<String, String> streamHeaders = new HashMap<>();
    private boolean prepared = false;
    private boolean completed = false;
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
    private boolean inPipMode = false;
    private boolean enteringPip = false;
    private boolean skipAutoPip = false;
    private PictureInPictureParams pipParams;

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
                if (player.isPlaying() && !resumePromptShowing
                        && SystemClock.uptimeMillis() - lastSavedAt >= SAVE_EVERY_MS) {
                    lastSavedAt = SystemClock.uptimeMillis();
                    savePosition();
                }
                updatePlayPauseIcon();
            }
            handler.postDelayed(this, 500);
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
                              String[] nextSubtitles, String[] nextUrls) {
        from.startActivity(buildIntent(from, title, subtitle, url, token, playbackKey,
                nextKeys, nextTitles, nextSubtitles, nextUrls));
    }

    /** Opens the player and jumps straight to the saved position, without the resume question. */
    public static void launchResume(Activity from, String title, String subtitle, String url,
                                    String token, String playbackKey, String[] nextKeys,
                                    String[] nextTitles, String[] nextSubtitles, String[] nextUrls) {
        Intent intent = buildIntent(from, title, subtitle, url, token, playbackKey,
                nextKeys, nextTitles, nextSubtitles, nextUrls);
        intent.putExtra(EXTRA_RESUME_NOW, true);
        from.startActivity(intent);
    }

    private static Intent buildIntent(Activity from, String title, String subtitle, String url, String token,
                                      String playbackKey, String[] nextKeys, String[] nextTitles,
                                      String[] nextSubtitles, String[] nextUrls) {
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
        if (resumePanel != null) {
            resumePanel.setVisibility(View.GONE);
        }
        if (endPanel != null) {
            endPanel.setVisibility(View.GONE);
        }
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

        TextView nextButton = Ui.button(this, "Next episode", 13, Ui.BTN_PRIMARY);
        nextButton.setOnClickListener(v -> playNextEpisode());
        LinearLayout.LayoutParams nextParams = new LinearLayout.LayoutParams(MATCH, dp(Ui.BTN_HEIGHT));
        nextParams.topMargin = dp(14);
        endPanel.addView(nextButton, nextParams);

        FrameLayout.LayoutParams endParams = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER);
        endParams.leftMargin = dp(28);
        endParams.rightMargin = dp(28);
        root.addView(endPanel, endParams);

        setContentView(root);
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
                updatePlayPauseIcon();
                return;
            }
            int duration = player.getDuration();
            boolean atEnd = completed || (duration > 0 && player.getCurrentPosition() >= duration - 500);
            if (atEnd) {
                SurfaceTexture surface = textureView == null ? null : textureView.getSurfaceTexture();
                if (surface != null) {
                    startPlayback(surface);
                    return;
                }
                player.seekTo(0);
                completed = false;
            }
            player.start();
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
    }

    @Override
    protected void onStop() {
        super.onStop();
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
        } else {
            if (topBar != null) {
                topBar.setVisibility(View.VISIBLE);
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
        savePosition();
        handler.removeCallbacks(progressUpdater);
        releasePlayer();
        super.onDestroy();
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
            return;
        }
        String nextName = queueTitles.length > 0 ? safe(queueTitles[0]) : "";
        endLabel.setText(nextName.isEmpty() ? "The next episode is ready." : "Up next: " + nextName);
        endPanel.setVisibility(View.VISIBLE);
        endPanel.bringToFront();
    }

    private void playNextEpisode() {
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
