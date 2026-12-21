package com.streamfinder.app;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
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
import android.text.TextUtils;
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

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Full-screen direct-play player for videos from the user's Plex server. */
public class PlayerActivity extends Activity {
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_SUBTITLE = "subtitle";
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_TOKEN = "token";

    private static final String PLEX_PACKAGE = "com.plexapp.android";
    private static final int MATCH = FrameLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = FrameLayout.LayoutParams.WRAP_CONTENT;

    private TextureView textureView;
    private ProgressBar loading;
    private LinearLayout errorPanel;
    private TextView errorText;
    private LinearLayout bottomBar;
    private ImageButton playPause;
    private SeekBar seekBar;
    private TextView timeText;
    private TextView durationText;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaPlayer mediaPlayer;
    private String sourceUrl = "";
    private Map<String, String> streamHeaders = new HashMap<>();
    private boolean prepared = false;
    private boolean completed = false;
    private boolean scrubbing = false;
    private int videoWidth = 0;
    private int videoHeight = 0;

    private final Runnable progressUpdater = new Runnable() {
        @Override
        public void run() {
            MediaPlayer player = mediaPlayer;
            if (player != null && prepared) {
                if (!scrubbing) {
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
            releasePlayer();
            return true;
        }

        @Override
        public void onSurfaceTextureUpdated(SurfaceTexture surface) {
        }
    };

    public static void launch(Activity from, String title, String subtitle, String url, String token) {
        Intent intent = new Intent(from, PlayerActivity.class);
        intent.putExtra(EXTRA_TITLE, title == null ? "" : title);
        intent.putExtra(EXTRA_SUBTITLE, subtitle == null ? "" : subtitle);
        intent.putExtra(EXTRA_URL, url == null ? "" : url);
        intent.putExtra(EXTRA_TOKEN, token == null ? "" : token);
        from.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        Intent intent = getIntent();
        String title = safe(intent.getStringExtra(EXTRA_TITLE));
        String subtitle = safe(intent.getStringExtra(EXTRA_SUBTITLE));
        String token = safe(intent.getStringExtra(EXTRA_TOKEN));
        sourceUrl = safe(intent.getStringExtra(EXTRA_URL));

        streamHeaders = new HashMap<>();
        if (!token.isEmpty()) {
            streamHeaders.put("X-Plex-Token", token);
        }
        streamHeaders.put("X-Plex-Product", PlexClient.PRODUCT);
        streamHeaders.put("X-Plex-Version", PlexClient.VERSION);
        streamHeaders.put("User-Agent", "FieldOfStreams/" + PlexClient.VERSION + " (Android)");

        buildUi(title, subtitle);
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
                    loading.setVisibility(View.GONE);
                    errorPanel.setVisibility(View.GONE);
                    bottomBar.setVisibility(View.VISIBLE);
                    int duration = mp.getDuration();
                    if (duration > 0) {
                        seekBar.setMax(duration);
                        durationText.setText(formatTime(duration));
                    }
                    videoWidth = mp.getVideoWidth();
                    videoHeight = mp.getVideoHeight();
                    updateAspectRatio();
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
                }
            });
            player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    if (mp == mediaPlayer) {
                        showError("This video could not play directly on this phone. Its format may need Plex to convert it, or the server may be unreachable.");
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

        // Top bar: back and title.
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(0x99000000);
        topBar.setPadding(dp(10), dp(8), dp(16), dp(8));

        TextView back = uiText("\u2190  Back", 14, Ui.TEXT, true);
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(10), 0, dp(10), 0);
        back.setBackground(Ui.ripple(Ui.rounded(14, 0x22FFFFFF, 0, 0), 0x33FFFFFF));
        back.setContentDescription("Back");
        back.setOnClickListener(v -> finish());
        topBar.addView(back, new LinearLayout.LayoutParams(WRAP, dp(42)));

        LinearLayout titleColumn = new LinearLayout(this);
        titleColumn.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, WRAP, 1f);
        titleParams.leftMargin = dp(10);
        topBar.addView(titleColumn, titleParams);

        TextView titleView = uiText(titleValue, 15, Ui.TEXT, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleColumn.addView(titleView, new LinearLayout.LayoutParams(MATCH, WRAP));
        if (!subtitleValue.isEmpty()) {
            TextView subView = uiText(subtitleValue, 11.5f, Ui.MUTED, false);
            subView.setSingleLine(true);
            subView.setEllipsize(TextUtils.TruncateAt.END);
            titleColumn.addView(subView, new LinearLayout.LayoutParams(MATCH, WRAP));
        }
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
        errorPanel.setBackground(Ui.rounded(18, Ui.SURFACE, 1, Ui.OUTLINE));
        errorPanel.setPadding(dp(22), dp(20), dp(22), dp(20));
        errorPanel.setVisibility(View.GONE);

        errorText = uiText("", 14.5f, Ui.TEXT, false);
        errorText.setGravity(Gravity.CENTER);
        errorText.setLineSpacing(0, 1.15f);
        errorPanel.addView(errorText, new LinearLayout.LayoutParams(MATCH, WRAP));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        TextView openPlex = uiText("Open in Plex", 13, Ui.ON_ACCENT, true);
        openPlex.setGravity(Gravity.CENTER);
        openPlex.setBackground(Ui.ripple(Ui.rounded(12, Ui.ACCENT, 0, 0), 0x33000000));
        openPlex.setOnClickListener(v -> openInPlex());
        actions.addView(openPlex, new LinearLayout.LayoutParams(0, dp(44), 1f));

        TextView close = uiText("Back", 13, Ui.TEXT, true);
        close.setGravity(Gravity.CENTER);
        close.setBackground(Ui.ripple(Ui.rounded(12, Color.TRANSPARENT, 1, Ui.OUTLINE), 0x22FFFFFF));
        close.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
        closeParams.leftMargin = dp(10);
        actions.addView(close, closeParams);

        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        actionsParams.topMargin = dp(16);
        errorPanel.addView(actions, actionsParams);

        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER);
        panelParams.leftMargin = dp(28);
        panelParams.rightMargin = dp(28);
        root.addView(errorPanel, panelParams);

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
        if (loading != null) {
            loading.setVisibility(View.GONE);
        }
        if (bottomBar != null) {
            bottomBar.setVisibility(View.GONE);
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
    protected void onPause() {
        super.onPause();
        MediaPlayer player = mediaPlayer;
        if (player != null && prepared && player.isPlaying()) {
            try {
                player.pause();
            } catch (Exception ignored) {
                // Ignore pause errors while leaving the screen.
            }
            updatePlayPauseIcon();
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(progressUpdater);
        releasePlayer();
        super.onDestroy();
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

    private static String formatTime(int milliseconds) {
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
