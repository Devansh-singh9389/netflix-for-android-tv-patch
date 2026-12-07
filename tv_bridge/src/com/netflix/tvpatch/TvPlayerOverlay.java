package com.netflix.tvpatch;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import com.netflix.mediaclient.media.TrackEntry;
import com.netflix.mediaclient.ui.player.PlayerActivity;
import io.reactivex.Single;
import io.reactivex.functions.Consumer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.WeakHashMap;
import o.jOA;
import o.jOD;
import o.jOF;
import o.jOK;
import o.jOL;
import o.jOO;
import o.jOP;
import o.jOt;
import o.jOx;
import o.jYU;
import o.jYV;
import o.jZm;
import o.kXt;
import o.kto;
import o.laM;
import o.lae;
import o.olA;
import o.olv;
import o.oma;
import o.ozr;
import o.pAo;
import o.pzV;
import o.pzY;

public final class TvPlayerOverlay extends FrameLayout {
    private static final String TAG = "TvPatch";
    private static final int ID_PLAYER_ROOT = 0x7f0b00a8;
    private static final int ID_VIDEO_VIEW = 0x7f0b05e4;
    private static final int ID_CONTROLS_COMPOSE = 0x7f0b0407;
    private static final int ID_ROOT_COMPOSE = 0x7f0b05e5;
    private static final int ID_AUX_COMPOSE = 0x7f0b05e7;
    private static final int ID_EP_UP_BTN = 0x7f0b0290;
    private static final int ID_EP_SEASON_BTN = 0x7f0b0694;
    private static final int ID_EP_DOWNLOAD_BTN = 0x7f0b0285;

    private static final long OSD_AUTO_HIDE_MS = 4200L;
    private static final long SEEK_COMMIT_DELAY_MS = 340L;
    private static final long OSD_TICK_MS = 250L;
    private static final long SKIP_CHECK_MS = 1000L;
    private static final long POSTPLAY_COUNTDOWN_MS = 6000L;

    private static final float[] SPEED_STEPS = {0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f};
    private static final WeakHashMap<PlayerActivity, TvPlayerOverlay> OVERLAYS = new WeakHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final PlayerActivity activity;
    private final float density;
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("h:mm a", Locale.getDefault());

    // Visual containers
    private final View topScrim;
    private final View bottomScrim;
    private final LinearLayout topBar;
    private final TextView titleView;
    private final TextView subtitleView;
    private final TextView metaChipsView;
    private final TextView clockView;
    private final TextView endsAtView;

    private final LinearLayout bottomDock;
    private final TimelineView timelineView;
    private final TextView elapsedView;
    private final TextView durationView;
    private final LinearLayout actionRow;

    // Action buttons
    private final TextView btnPlayPause;
    private final TextView btnAudioSub;
    private final TextView btnEpisodes;
    private final TextView btnNextEp;
    private final TextView btnSpeed;
    private final TextView btnZoom;
    private final TextView btnExit;
    private final List<TextView> actionButtons = new ArrayList<>();

    // Floating Skip Intro / Skip Recap pill
    private final TextView skipPill;
    private int skipTargetMs = -1;
    private boolean skipIsIntro = true;
    private int dismissedSkipEndMs = -1;

    // Buffering indicator
    private final LinearLayout bufferingBox;
    private final TextView bufferingLabel;

    // Speed bar popup
    private final LinearLayout speedBar;
    private final List<TextView> speedButtons = new ArrayList<>();

    // Audio & Subtitles two-column drawer
    private final FrameLayout langScrim;
    private final LinearLayout langCard;
    private final LinearLayout audioListLayout;
    private final LinearLayout subListLayout;
    private final List<TextView> audioItemViews = new ArrayList<>();
    private final List<TextView> subItemViews = new ArrayList<>();
    private int langCol = 0; // 0 = audio, 1 = subtitle
    private int audioFocusIdx = 0;
    private int subFocusIdx = 0;

    // PostPlay / Up Next card
    private final LinearLayout postPlayCard;
    private final TextView postPlayTitle;
    private final TextView postPlaySubtitle;
    private final ProgressBar postPlayProgress;
    private final TextView btnPostPlayNow;
    private final TextView btnPostPlayEpisodes;
    private final TextView btnPostPlayExit;
    private final List<TextView> postPlayButtons = new ArrayList<>();
    private int postPlayFocusIdx = 0;
    private olv cachedNextEpisode = null;
    private long postPlayStartMs = 0L;
    private boolean postPlayHasNext = false;

    // OSD / Focus state
    private boolean osdVisible = false;
    private int focusZone = 0; // 0 = timeline, 1 = actionRow, 2 = speedBar
    private int actionFocusIdx = 0;
    private int speedFocusIdx = 1;

    // Seek scrubbing state
    private boolean scrubbing = false;
    private long scrubTargetMs = 0L;
    private long scrubAnchorPosMs = 0L;
    private int scrubRepeatCount = 0;
    private long lastScrubKeyMs = 0L;

    private boolean tickRunning = false;
    private boolean skipLoopRunning = false;
    private boolean postPlayTickRunning = false;
    private String lastStateName = "";
    private String lastPlayableId = "";
    private boolean nextEpisodeChecked = false;
    private boolean hasNextEpisode = false;

    private final Runnable autoHideRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isDestroyed() && osdVisible && !scrubbing && !isSubPanelOpen() && isPlaying()) {
                hideOsd();
            }
        }
    };

    private final Runnable commitSeekRunnable = new Runnable() {
        @Override
        public void run() {
            commitScrubSeek();
        }
    };

    private final Runnable osdTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (isDestroyed() || !osdVisible) {
                tickRunning = false;
                return;
            }
            refreshOsdState();
            MAIN.postDelayed(this, OSD_TICK_MS);
        }
    };

    private final Runnable skipCheckRunnable = new Runnable() {
        @Override
        public void run() {
            if (isDestroyed()) {
                skipLoopRunning = false;
                return;
            }
            updateSkipPillVisibility();
            if (hasCreditMarks()) {
                MAIN.postDelayed(this, SKIP_CHECK_MS);
            } else {
                skipLoopRunning = false;
            }
        }
    };

    private final Runnable postPlayTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (isDestroyed() || postPlayCard.getVisibility() != View.VISIBLE) {
                postPlayTickRunning = false;
                return;
            }
            long elapsed = SystemClock.uptimeMillis() - postPlayStartMs;
            int pct = (int) Math.min(1000L, (elapsed * 1000L) / POSTPLAY_COUNTDOWN_MS);
            postPlayProgress.setProgress(pct);
            if (elapsed >= POSTPLAY_COUNTDOWN_MS && cachedNextEpisode != null) {
                postPlayTickRunning = false;
                playNextEpisodeNow();
                return;
            }
            MAIN.postDelayed(this, 80L);
        }
    };

    private TvPlayerOverlay(PlayerActivity activity) {
        super(activity);
        this.activity = activity;
        this.density = activity.getResources().getDisplayMetrics().density;

        setOutlineProvider(null);
        setElevation(0f);
        setFocusable(false);
        setFocusableInTouchMode(false);
        setClickable(false);
        setClipChildren(false);
        setClipToPadding(false);

        // 1. Top & Bottom gradient scrims (only shown when OSD is visible)
        topScrim = new View(activity);
        topScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(218, 8, 8, 12), Color.argb(120, 8, 8, 12), Color.TRANSPARENT}));
        topScrim.setVisibility(View.GONE);
        addView(topScrim, new LayoutParams(LayoutParams.MATCH_PARENT, dp(148), Gravity.TOP));

        bottomScrim = new View(activity);
        bottomScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{Color.argb(238, 8, 8, 12), Color.argb(180, 8, 8, 12), Color.TRANSPARENT}));
        bottomScrim.setVisibility(View.GONE);
        addView(bottomScrim, new LayoutParams(LayoutParams.MATCH_PARENT, dp(220), Gravity.BOTTOM));

        // 2. Top Info Bar
        topBar = new LinearLayout(activity);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.TOP);
        topBar.setPadding(dp(36), dp(24), dp(36), dp(12));
        topBar.setVisibility(View.GONE);

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        titleView = makeText(22f, Color.WHITE, true);
        titleView.setMaxLines(1);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(titleView);

        subtitleView = makeText(14f, Color.rgb(212, 216, 224), false);
        subtitleView.setMaxLines(1);
        subtitleView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(3);
        titleCol.addView(subtitleView, subLp);

        metaChipsView = makeText(12f, Color.rgb(172, 178, 190), true);
        metaChipsView.setMaxLines(1);
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        chipLp.topMargin = dp(5);
        titleCol.addView(metaChipsView, chipLp);

        topBar.addView(titleCol, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout clockCol = new LinearLayout(activity);
        clockCol.setOrientation(LinearLayout.VERTICAL);
        clockCol.setGravity(Gravity.END);
        clockView = makeText(16f, Color.WHITE, true);
        clockCol.addView(clockView);
        endsAtView = makeText(13f, Color.rgb(180, 186, 198), false);
        LinearLayout.LayoutParams endLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        endLp.topMargin = dp(2);
        clockCol.addView(endsAtView, endLp);
        topBar.addView(clockCol, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        addView(topBar, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // 3. Bottom Control Dock (Timeline + Action Row)
        bottomDock = new LinearLayout(activity);
        bottomDock.setOrientation(LinearLayout.VERTICAL);
        bottomDock.setPadding(dp(36), dp(8), dp(36), dp(24));
        bottomDock.setVisibility(View.GONE);
        bottomDock.setClipChildren(false);
        bottomDock.setClipToPadding(false);

        timelineView = new TimelineView(activity, density);
        LinearLayout.LayoutParams tlLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(52));
        bottomDock.addView(timelineView, tlLp);

        LinearLayout timeRow = new LinearLayout(activity);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeRow.setPadding(dp(2), 0, dp(2), dp(12));
        elapsedView = makeText(13f, Color.WHITE, true);
        elapsedView.setFontFeatureSettings("tnum");
        durationView = makeText(13f, Color.rgb(195, 200, 210), false);
        durationView.setFontFeatureSettings("tnum");
        timeRow.addView(elapsedView, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        timeRow.addView(durationView, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        bottomDock.addView(timeRow);

        // Speed selector bar (appears above actionRow when Speed is opened)
        speedBar = new LinearLayout(activity);
        speedBar.setOrientation(LinearLayout.HORIZONTAL);
        speedBar.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        speedBar.setPadding(0, 0, 0, dp(10));
        speedBar.setVisibility(View.GONE);
        for (int i = 0; i < SPEED_STEPS.length; i++) {
            final int idx = i;
            String lbl = formatSpeed(SPEED_STEPS[i]);
            TextView sp = makePillButton(lbl);
            sp.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    applySpeed(idx);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, dp(36));
            if (i > 0) lp.leftMargin = dp(8);
            speedBar.addView(sp, lp);
            speedButtons.add(sp);
        }
        bottomDock.addView(speedBar);

        actionRow = new LinearLayout(activity);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        actionRow.setClipChildren(false);
        actionRow.setClipToPadding(false);

        btnPlayPause = makeActionPill("Pause", new OnClickListener() {
            @Override public void onClick(View v) { togglePlayPause(); }
        });
        btnAudioSub = makeActionPill("Audio & Subtitles", new OnClickListener() {
            @Override public void onClick(View v) { openLangDrawer(); }
        });
        btnEpisodes = makeActionPill("Episodes", new OnClickListener() {
            @Override public void onClick(View v) { openEpisodesPicker(); }
        });
        btnNextEp = makeActionPill("Next Episode", new OnClickListener() {
            @Override public void onClick(View v) { playNextEpisodeNow(); }
        });
        btnSpeed = makeActionPill("Speed 1.0x", new OnClickListener() {
            @Override public void onClick(View v) { toggleSpeedBar(); }
        });
        btnZoom = makeActionPill("Zoom: Fit", new OnClickListener() {
            @Override public void onClick(View v) { toggleZoom(); }
        });
        btnExit = makeActionPill("Exit", new OnClickListener() {
            @Override public void onClick(View v) { exitPlayer(); }
        });

        addActionButton(btnPlayPause, false);
        addActionButton(btnAudioSub, true);
        addActionButton(btnEpisodes, true);
        addActionButton(btnNextEp, true);
        addActionButton(btnSpeed, true);
        addActionButton(btnZoom, true);
        addActionButton(btnExit, true);

        bottomDock.addView(actionRow);
        addView(bottomDock, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        // 4. Floating Skip Intro / Skip Recap Pill
        skipPill = makeText(14f, Color.WHITE, true);
        skipPill.setPadding(dp(18), dp(10), dp(18), dp(10));
        skipPill.setBackground(makeBorderedPill(
                Color.argb(236, 16, 16, 22), Color.WHITE, dp(22), dp(2)));
        skipPill.setVisibility(View.GONE);
        skipPill.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { performSkipSegment(); }
        });
        LayoutParams skipLp = new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        skipLp.rightMargin = dp(36);
        skipLp.bottomMargin = dp(44);
        addView(skipPill, skipLp);

        // 5. Buffering Spinner
        bufferingBox = new LinearLayout(activity);
        bufferingBox.setOrientation(LinearLayout.HORIZONTAL);
        bufferingBox.setGravity(Gravity.CENTER_VERTICAL);
        bufferingBox.setPadding(dp(18), dp(12), dp(20), dp(12));
        bufferingBox.setBackground(makeBorderedPill(
                Color.argb(220, 12, 12, 16), Color.argb(64, 255, 255, 255), dp(26), dp(1)));
        ProgressBar spinner = new ProgressBar(activity);
        spinner.setIndeterminate(true);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(dp(24), dp(24));
        spLp.rightMargin = dp(12);
        bufferingBox.addView(spinner, spLp);
        bufferingLabel = makeText(14f, Color.WHITE, true);
        bufferingLabel.setText("Loading...");
        bufferingBox.addView(bufferingLabel);
        bufferingBox.setVisibility(View.GONE);
        addView(bufferingBox, new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // 6. Audio & Subtitles Two-Column Drawer
        langScrim = new FrameLayout(activity);
        langScrim.setBackgroundColor(Color.argb(175, 0, 0, 0));
        langScrim.setVisibility(View.GONE);

        langCard = new LinearLayout(activity);
        langCard.setOrientation(LinearLayout.VERTICAL);
        langCard.setPadding(dp(24), dp(20), dp(24), dp(20));
        langCard.setBackground(makeBorderedPill(
                Color.argb(246, 16, 16, 22), Color.argb(72, 255, 255, 255), dp(14), dp(1)));

        TextView langHeader = makeText(18f, Color.WHITE, true);
        langHeader.setText("Audio & Subtitles");
        langCard.addView(langHeader);

        TextView langHint = makeText(12f, Color.rgb(172, 178, 190), false);
        langHint.setText("LEFT / RIGHT switch column   \u2022   UP / DOWN choose   \u2022   OK apply   \u2022   BACK close");
        LinearLayout.LayoutParams lhLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lhLp.topMargin = dp(4);
        lhLp.bottomMargin = dp(14);
        langCard.addView(langHint, lhLp);

        LinearLayout columns = new LinearLayout(activity);
        columns.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout audioColWrap = new LinearLayout(activity);
        audioColWrap.setOrientation(LinearLayout.VERTICAL);
        TextView audioHdr = makeText(13f, Color.rgb(229, 9, 20), true);
        audioHdr.setText("AUDIO");
        audioHdr.setPadding(dp(4), 0, 0, dp(8));
        audioColWrap.addView(audioHdr);
        ScrollView audioScroll = new ScrollView(activity);
        audioScroll.setVerticalScrollBarEnabled(false);
        audioListLayout = new LinearLayout(activity);
        audioListLayout.setOrientation(LinearLayout.VERTICAL);
        audioScroll.addView(audioListLayout);
        audioColWrap.addView(audioScroll, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout subColWrap = new LinearLayout(activity);
        subColWrap.setOrientation(LinearLayout.VERTICAL);
        TextView subHdr = makeText(13f, Color.rgb(229, 9, 20), true);
        subHdr.setText("SUBTITLES");
        subHdr.setPadding(dp(4), 0, 0, dp(8));
        subColWrap.addView(subHdr);
        ScrollView subScroll = new ScrollView(activity);
        subScroll.setVerticalScrollBarEnabled(false);
        subListLayout = new LinearLayout(activity);
        subListLayout.setOrientation(LinearLayout.VERTICAL);
        subScroll.addView(subListLayout);
        subColWrap.addView(subScroll, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams colA = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
        colA.rightMargin = dp(14);
        columns.addView(audioColWrap, colA);
        LinearLayout.LayoutParams colB = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
        colB.leftMargin = dp(14);
        columns.addView(subColWrap, colB);

        langCard.addView(columns, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(320)));
        langScrim.addView(langCard, new LayoutParams(dp(600), LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        addView(langScrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 7. PostPlay / Up Next Card
        postPlayCard = new LinearLayout(activity);
        postPlayCard.setOrientation(LinearLayout.VERTICAL);
        postPlayCard.setPadding(dp(24), dp(20), dp(24), dp(20));
        postPlayCard.setBackground(makeBorderedPill(
                Color.argb(242, 14, 14, 20), Color.argb(88, 255, 255, 255), dp(14), dp(1)));
        postPlayCard.setVisibility(View.GONE);

        TextView upNextBadge = makeText(12f, Color.rgb(229, 9, 20), true);
        upNextBadge.setText("UP NEXT");
        postPlayCard.addView(upNextBadge);

        postPlayTitle = makeText(19f, Color.WHITE, true);
        LinearLayout.LayoutParams ptLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        ptLp.topMargin = dp(4);
        postPlayCard.addView(postPlayTitle, ptLp);

        postPlaySubtitle = makeText(14f, Color.rgb(196, 202, 212), false);
        LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        psLp.topMargin = dp(2);
        psLp.bottomMargin = dp(12);
        postPlayCard.addView(postPlaySubtitle, psLp);

        postPlayProgress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        postPlayProgress.setMax(1000);
        postPlayProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(Color.rgb(229, 9, 20)));
        postPlayProgress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.argb(70, 255, 255, 255)));
        LinearLayout.LayoutParams ppLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(4));
        ppLp.bottomMargin = dp(14);
        postPlayCard.addView(postPlayProgress, ppLp);

        LinearLayout ppBtns = new LinearLayout(activity);
        ppBtns.setOrientation(LinearLayout.HORIZONTAL);
        btnPostPlayNow = makePillButton("Play Now");
        btnPostPlayEpisodes = makePillButton("Episodes");
        btnPostPlayExit = makePillButton("Exit");
        btnPostPlayNow.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (postPlayHasNext) {
                    playNextEpisodeNow();
                } else {
                    replayCurrentVideo();
                }
            }
        });
        btnPostPlayEpisodes.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                hidePostPlay();
                openEpisodesPicker();
            }
        });
        btnPostPlayExit.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { exitPlayer(); }
        });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(40));
        b1.rightMargin = dp(10);
        ppBtns.addView(btnPostPlayNow, b1);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(40));
        b2.rightMargin = dp(10);
        ppBtns.addView(btnPostPlayEpisodes, b2);
        ppBtns.addView(btnPostPlayExit, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(40)));
        postPlayButtons.add(btnPostPlayNow);
        postPlayButtons.add(btnPostPlayEpisodes);
        postPlayButtons.add(btnPostPlayExit);
        postPlayCard.addView(ppBtns);

        LayoutParams cardLp = new LayoutParams(dp(440), LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        cardLp.rightMargin = dp(36);
        cardLp.bottomMargin = dp(36);
        addView(postPlayCard, cardLp);
    }

    // -------------------------------------------------------------------------
    // Public Static Hooks (Called from Smali)
    // -------------------------------------------------------------------------

    public static void attach(final PlayerActivity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        Window window = activity.getWindow();
        if (window == null || !(window.getDecorView() instanceof ViewGroup)) {
            return;
        }
        if (OVERLAYS.containsKey(activity)) {
            return;
        }
        TvPlayerOverlay overlay = new TvPlayerOverlay(activity);
        ViewGroup decor = (ViewGroup) window.getDecorView();
        decor.addView(overlay, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        OVERLAYS.put(activity, overlay);
        suppressStockComposeLayers(activity);
        Log.i(TAG, "TvPlayerOverlay attached");
    }

    public static void detach(PlayerActivity activity) {
        if (activity == null) return;
        TvPlayerOverlay overlay = OVERLAYS.remove(activity);
        if (overlay != null) {
            overlay.cleanup();
        }
    }

    public static void onPlaybackStateChanged(final oma playerFrag, final jZm state) {
        if (playerFrag == null || state == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                TvPlayerOverlay overlay = findByFragment(playerFrag);
                if (overlay != null && !overlay.isDestroyed()) {
                    overlay.handleStateChanged(state);
                }
            }
        });
    }

    public static boolean onDispatchKeyEvent(PlayerActivity activity, KeyEvent event) {
        if (activity == null || event == null) {
            return false;
        }
        TvPlayerOverlay overlay = OVERLAYS.get(activity);
        if (overlay == null) {
            attach(activity);
            overlay = OVERLAYS.get(activity);
            if (overlay == null) {
                return false;
            }
        }
        return overlay.handleKeyEvent(event);
    }

    public static void attachEpisodesDialog(final Dialog dialog, final View rootView) {
        if (dialog == null || rootView == null) return;
        final Window window = dialog.getWindow();
        if (window == null) return;
        window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        View decorRaw = window.getDecorView();
        if (!(decorRaw instanceof ViewGroup)) return;
        final ViewGroup decor = (ViewGroup) decorRaw;

        final TvFocusOverlayView focusRing = new TvFocusOverlayView(dialog.getContext());
        decor.addView(focusRing, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final DialogDpadHelper helper = new DialogDpadHelper(dialog, decor, rootView, focusRing);
        decor.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                helper.syncFocus();
            }
        });
        decor.getViewTreeObserver().addOnScrollChangedListener(new ViewTreeObserver.OnScrollChangedListener() {
            @Override
            public void onScrollChanged() {
                helper.refreshOverlay();
            }
        });
        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
                helper.syncFocus();
            }
        }, 120L);

        final Window.Callback orig = window.getCallback();
        if (orig != null) {
            window.setCallback(new WindowCallbackProxy(orig) {
                @Override
                public boolean dispatchKeyEvent(KeyEvent event) {
                    if (helper.onKey(event)) {
                        return true;
                    }
                    return orig.dispatchKeyEvent(event);
                }
            });
        }
    }

    // -------------------------------------------------------------------------
    // Core Event & Playback State Handling
    // -------------------------------------------------------------------------

    private void cleanup() {
        MAIN.removeCallbacks(autoHideRunnable);
        MAIN.removeCallbacks(commitSeekRunnable);
        MAIN.removeCallbacks(osdTickRunnable);
        MAIN.removeCallbacks(skipCheckRunnable);
        MAIN.removeCallbacks(postPlayTickRunnable);
        tickRunning = false;
        skipLoopRunning = false;
        postPlayTickRunning = false;
    }

    private static TvPlayerOverlay findByFragment(oma frag) {
        for (TvPlayerOverlay ov : OVERLAYS.values()) {
            if (ov != null && ov.activity != null && ov.activity.I == frag) {
                return ov;
            }
        }
        return null;
    }

    public static boolean shouldSuppressCompletionExit(oma playerFrag) {
        if (playerFrag == null || playerFrag.ba()) return false;
        TvPlayerOverlay overlay = findByFragment(playerFrag);
        if (overlay == null || overlay.isDestroyed()) return false;
        return android.os.Build.VERSION.SDK_INT < 24 || !overlay.activity.isInPictureInPictureMode();
    }

    private static void suppressStockComposeLayers(Activity act) {
        int[] ids = {ID_CONTROLS_COMPOSE, ID_ROOT_COMPOSE, ID_AUX_COMPOSE};
        for (int id : ids) {
            View v = act.findViewById(id);
            if (v != null && v.getVisibility() != View.GONE) {
                v.setVisibility(View.GONE);
            }
        }
    }

    private boolean isDestroyed() {
        return activity == null || activity.isFinishing() || activity.isDestroyed();
    }

    private oma getFragment() {
        return activity != null ? activity.I : null;
    }

    private jYU getVideoView() {
        oma f = getFragment();
        return f != null ? f.br : null;
    }

    private boolean isPlaying() {
        jYU v = getVideoView();
        return v != null && v.j();
    }

    private void handleStateChanged(jZm state) {
        suppressStockComposeLayers(activity);
        String name = state.name();
        lastStateName = name;

        oma frag = getFragment();
        lae playable = frag != null ? frag.aQ() : null;
        String pid = playable != null ? safe(playable.n()) : "";
        if (!pid.isEmpty() && !pid.equals(lastPlayableId)) {
            lastPlayableId = pid;
            dismissedSkipEndMs = -1;
            nextEpisodeChecked = false;
            hasNextEpisode = false;
            cachedNextEpisode = null;
            hidePostPlay();
            probeNextEpisode();
        }

        if ("Buffering".equals(name) || "Prepared".equals(name) || "Idle".equals(name)) {
            if (!"Idle".equals(name) || playable != null) {
                bufferingLabel.setText("Buffering".equals(name) ? "Buffering..." : "Loading...");
                bufferingBox.setVisibility(View.VISIBLE);
            }
            updateSkipLoop();
        } else if ("Started".equals(name)) {
            bufferingBox.setVisibility(View.GONE);
            hidePostPlay();
            updatePlayPauseLabel();
            if (osdVisible) {
                refreshOsdState();
                scheduleAutoHide();
            }
            updateSkipLoop();
        } else if ("Paused".equals(name)) {
            bufferingBox.setVisibility(View.GONE);
            updatePlayPauseLabel();
            if (osdVisible) {
                MAIN.removeCallbacks(autoHideRunnable);
                refreshOsdState();
            }
        } else if ("Completed".equals(name)) {
            bufferingBox.setVisibility(View.GONE);
            hideOsd();
            skipPill.setVisibility(View.GONE);
            showPostPlayCard();
        } else if ("Error".equals(name)) {
            bufferingBox.setVisibility(View.GONE);
        }
    }

    // -------------------------------------------------------------------------
    // Remote Key Handling
    // -------------------------------------------------------------------------

    private boolean handleKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        int action = event.getAction();

        // Always allow hardware volume & power/mute keys to pass directly to system
        if (code == KeyEvent.KEYCODE_VOLUME_UP
                || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE
                || code == KeyEvent.KEYCODE_MUTE) {
            return false;
        }

        if (action == KeyEvent.ACTION_UP) {
            // Consume key-up for remote navigation keys we handle on ACTION_DOWN
            return isHandledRemoteKey(code);
        }
        if (action != KeyEvent.ACTION_DOWN) {
            return false;
        }

        // 1. Audio & Subtitles drawer active
        if (langScrim.getVisibility() == View.VISIBLE) {
            return handleLangDrawerKey(code);
        }

        // 2. PostPlay Up-Next card active
        if (postPlayCard.getVisibility() == View.VISIBLE) {
            return handlePostPlayKey(code);
        }

        // 3. Dedicated Media transport keys work regardless of OSD visibility
        if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_MEDIA_PLAY || code == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            togglePlayPause();
            showOsd(1, 0);
            return true;
        }
        if (code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
            startOrStepScrub(1);
            return true;
        }
        if (code == KeyEvent.KEYCODE_MEDIA_REWIND) {
            startOrStepScrub(-1);
            return true;
        }

        // 4. OSD Hidden State
        if (!osdVisible) {
            if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_SPACE) {
                if (skipPill.getVisibility() == View.VISIBLE && skipTargetMs > 0) {
                    performSkipSegment();
                    return true;
                }
                togglePlayPause();
                showOsd(1, 0);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                startOrStepScrub(-1);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                startOrStepScrub(1);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_INFO) {
                showOsd(code == KeyEvent.KEYCODE_DPAD_UP ? 0 : 1, 0);
                return true;
            }
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
                if (skipPill.getVisibility() == View.VISIBLE) {
                    dismissCurrentSkipPill();
                    return true;
                }
                exitPlayer();
                return true;
            }
            return false;
        }

        // 5. OSD Visible State
        scheduleAutoHide();

        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            if (focusZone == 2) {
                closeSpeedBar();
                return true;
            }
            if (scrubbing) {
                cancelScrub();
            }
            hideOsd();
            return true;
        }

        if (focusZone == 2) {
            return handleSpeedBarKey(code);
        }

        if (focusZone == 0) {
            // Focused on Timeline Scrubber
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                startOrStepScrub(-1);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                startOrStepScrub(1);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (scrubbing) {
                    commitScrubSeek();
                }
                focusZone = 1;
                updateOsdFocusVisuals();
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_SPACE) {
                if (scrubbing) {
                    commitScrubSeek();
                } else {
                    togglePlayPause();
                }
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_UP) {
                if (skipPill.getVisibility() == View.VISIBLE && skipTargetMs > 0) {
                    performSkipSegment();
                }
                return true;
            }
            return true;
        }

        // focusZone == 1 (Action Pill Row)
        List<TextView> visibleBtns = getVisibleActionButtons();
        if (visibleBtns.isEmpty()) {
            focusZone = 0;
            updateOsdFocusVisuals();
            return true;
        }
        if (actionFocusIdx >= visibleBtns.size()) {
            actionFocusIdx = visibleBtns.size() - 1;
        }
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (actionFocusIdx > 0) {
                actionFocusIdx--;
                updateOsdFocusVisuals();
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (actionFocusIdx < visibleBtns.size() - 1) {
                actionFocusIdx++;
                updateOsdFocusVisuals();
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_UP) {
            focusZone = 0;
            updateOsdFocusVisuals();
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (skipPill.getVisibility() == View.VISIBLE && skipTargetMs > 0) {
                performSkipSegment();
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_SPACE) {
            visibleBtns.get(actionFocusIdx).performClick();
            return true;
        }
        return true;
    }

    private static boolean isHandledRemoteKey(int code) {
        return code == KeyEvent.KEYCODE_DPAD_CENTER
                || code == KeyEvent.KEYCODE_ENTER
                || code == KeyEvent.KEYCODE_SPACE
                || code == KeyEvent.KEYCODE_DPAD_LEFT
                || code == KeyEvent.KEYCODE_DPAD_RIGHT
                || code == KeyEvent.KEYCODE_DPAD_UP
                || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_BACK
                || code == KeyEvent.KEYCODE_ESCAPE
                || code == KeyEvent.KEYCODE_MENU
                || code == KeyEvent.KEYCODE_INFO
                || code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || code == KeyEvent.KEYCODE_MEDIA_PLAY
                || code == KeyEvent.KEYCODE_MEDIA_PAUSE
                || code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                || code == KeyEvent.KEYCODE_MEDIA_REWIND;
    }

    // -------------------------------------------------------------------------
    // OSD Visibility, Refresh & Subtitle Safe Padding
    // -------------------------------------------------------------------------

    private void showOsd(int zone, int btnIndex) {
        suppressStockComposeLayers(activity);
        osdVisible = true;
        focusZone = zone;
        if (btnIndex >= 0) {
            actionFocusIdx = btnIndex;
        }
        topScrim.setVisibility(View.VISIBLE);
        bottomScrim.setVisibility(View.VISIBLE);
        topBar.setVisibility(View.VISIBLE);
        bottomDock.setVisibility(View.VISIBLE);
        updateSkipPillPlacement();
        updateSubtitleSafeArea(true);
        refreshOsdState();
        updateOsdFocusVisuals();
        startOsdTick();
        scheduleAutoHide();
    }

    private void hideOsd() {
        osdVisible = false;
        speedBar.setVisibility(View.GONE);
        if (focusZone == 2) focusZone = 1;
        topScrim.setVisibility(View.GONE);
        bottomScrim.setVisibility(View.GONE);
        topBar.setVisibility(View.GONE);
        bottomDock.setVisibility(View.GONE);
        MAIN.removeCallbacks(autoHideRunnable);
        MAIN.removeCallbacks(osdTickRunnable);
        tickRunning = false;
        updateSkipPillPlacement();
        updateSubtitleSafeArea(false);
    }

    private void scheduleAutoHide() {
        MAIN.removeCallbacks(autoHideRunnable);
        if (isPlaying() && !scrubbing && !isSubPanelOpen()) {
            MAIN.postDelayed(autoHideRunnable, OSD_AUTO_HIDE_MS);
        }
    }

    private void startOsdTick() {
        if (!tickRunning) {
            tickRunning = true;
            MAIN.removeCallbacks(osdTickRunnable);
            MAIN.postDelayed(osdTickRunnable, OSD_TICK_MS);
        }
    }

    private void updateSubtitleSafeArea(boolean up) {
        jYU jyu = getVideoView();
        if (jyu != null) {
            try {
                jyu.setSubtitlePadding(null, null, null, Integer.valueOf(up ? dp(170) : dp(28)));
            } catch (Throwable ignored) {}
        }
    }

    private void updateSkipPillPlacement() {
        LayoutParams lp = (LayoutParams) skipPill.getLayoutParams();
        int desiredBottom = osdVisible ? dp(200) : dp(44);
        if (lp.bottomMargin != desiredBottom) {
            lp.bottomMargin = desiredBottom;
            skipPill.setLayoutParams(lp);
        }
    }

    private void refreshOsdState() {
        oma frag = getFragment();
        jYU jyu = getVideoView();
        if (frag == null || jyu == null) return;

        // Title & Episode subtitle
        lae playable = frag.aQ();
        boolean isSeries = false;
        if (playable != null) {
            isSeries = playable.cE_();
            String mainTitle = safe(playable.cm_());
            if (isSeries) {
                String show = safe(playable.ck_());
                String seasonAbbr = safe(playable.cp_());
                int epNum = playable.aM_();
                titleView.setText(show.isEmpty() ? mainTitle : show);
                if (!playable.ap() && !seasonAbbr.isEmpty() && epNum > 0) {
                    subtitleView.setText(seasonAbbr + ":E" + epNum + "  \u2022  " + mainTitle);
                } else {
                    subtitleView.setText(mainTitle);
                }
                subtitleView.setVisibility(View.VISIBLE);
            } else {
                titleView.setText(mainTitle);
                subtitleView.setVisibility(View.GONE);
            }
        }

        // Dynamic button visibility
        btnEpisodes.setVisibility(isSeries ? View.VISIBLE : View.GONE);
        boolean showNext = hasNextEpisode || frag.aW();
        btnNextEp.setVisibility(showNext ? View.VISIBLE : View.GONE);

        // Speed & Zoom labels
        float speed = frag.ag();
        btnSpeed.setText("Speed " + formatSpeed(speed));
        btnZoom.setText(frag.bc ? "Zoom: Fill" : "Zoom: Fit");
        updatePlayPauseLabel();

        // Audio / Subtitle summary chip
        metaChipsView.setText(buildAudioSubSummary(jyu, speed));

        // Position, Duration & Clock
        long durMs = resolveDurationMs(frag, jyu);
        long rawPosMs = Math.max(0L, jyu.c());
        long displayPosMs = scrubbing ? scrubTargetMs : rawPosMs;
        if (durMs > 0 && displayPosMs > durMs) {
            displayPosMs = durMs;
        }

        elapsedView.setText(formatTime(displayPosMs));
        if (durMs > 0) {
            long remMs = Math.max(0L, durMs - displayPosMs);
            durationView.setText("-" + formatTime(remMs) + "  /  " + formatTime(durMs));
            long endsMillis = System.currentTimeMillis() + Math.round(remMs / Math.max(0.5f, speed));
            endsAtView.setText("Ends " + clockFmt.format(new Date(endsMillis)));
            endsAtView.setVisibility(View.VISIBLE);
        } else {
            durationView.setText("");
            endsAtView.setVisibility(View.GONE);
        }
        clockView.setText(clockFmt.format(new Date()));

        // Timeline drawing data
        long[] skipWin = resolveSkipWindowMs(frag);
        timelineView.setState(
                rawPosMs,
                durMs,
                scrubbing,
                scrubTargetMs,
                scrubbing ? (scrubTargetMs - scrubAnchorPosMs) : 0L,
                skipWin[0],
                skipWin[1],
                focusZone == 0);

        updateSkipPillVisibility();
    }

    private void updatePlayPauseLabel() {
        btnPlayPause.setText(isPlaying() ? "Pause" : "Play");
    }

    private void updateOsdFocusVisuals() {
        timelineView.setTimelineFocused(focusZone == 0);
        timelineView.invalidate();
        List<TextView> visible = getVisibleActionButtons();
        for (int i = 0; i < visible.size(); i++) {
            boolean focused = (focusZone == 1 && i == actionFocusIdx);
            stylePillFocused(visible.get(i), focused, false);
        }
        if (focusZone == 2) {
            for (int i = 0; i < speedButtons.size(); i++) {
                stylePillFocused(speedButtons.get(i), i == speedFocusIdx, false);
            }
        }
    }

    private List<TextView> getVisibleActionButtons() {
        List<TextView> out = new ArrayList<>();
        for (TextView tv : actionButtons) {
            if (tv.getVisibility() == View.VISIBLE) {
                out.add(tv);
            }
        }
        return out;
    }

    // -------------------------------------------------------------------------
    // Playback Actions & Accelerated Debounced Scrubbing
    // -------------------------------------------------------------------------

    private void togglePlayPause() {
        oma frag = getFragment();
        if (frag == null) return;
        if (frag.aX()) {
            frag.h(false);
        } else {
            frag.aH();
        }
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                updatePlayPauseLabel();
                if (osdVisible) {
                    scheduleAutoHide();
                }
            }
        });
    }

    private void startOrStepScrub(int dir) {
        oma frag = getFragment();
        jYU jyu = getVideoView();
        if (frag == null || jyu == null) return;

        long now = SystemClock.uptimeMillis();
        long durMs = resolveDurationMs(frag, jyu);
        if (!scrubbing) {
            scrubbing = true;
            scrubAnchorPosMs = Math.max(0L, jyu.c());
            scrubTargetMs = scrubAnchorPosMs;
            scrubRepeatCount = 0;
        } else if (now - lastScrubKeyMs < 420L) {
            scrubRepeatCount++;
        } else {
            scrubRepeatCount = 0;
        }
        lastScrubKeyMs = now;

        long stepMs;
        if (scrubRepeatCount < 4) {
            stepMs = 10_000L;
        } else if (scrubRepeatCount < 10) {
            stepMs = 20_000L;
        } else if (scrubRepeatCount < 18) {
            stepMs = 30_000L;
        } else {
            stepMs = 60_000L;
        }

        scrubTargetMs += dir * stepMs;
        if (scrubTargetMs < 0L) scrubTargetMs = 0L;
        if (durMs > 0L && scrubTargetMs > durMs) scrubTargetMs = durMs;

        if (!osdVisible) {
            showOsd(0, 0);
        } else {
            focusZone = 0;
            refreshOsdState();
            updateOsdFocusVisuals();
        }
        MAIN.removeCallbacks(autoHideRunnable);
        MAIN.removeCallbacks(commitSeekRunnable);
        MAIN.postDelayed(commitSeekRunnable, SEEK_COMMIT_DELAY_MS);
    }

    private void commitScrubSeek() {
        MAIN.removeCallbacks(commitSeekRunnable);
        if (!scrubbing) return;
        long target = scrubTargetMs;
        scrubbing = false;
        scrubRepeatCount = 0;
        oma frag = getFragment();
        if (frag != null) {
            frag.d(target, false);
        }
        if (osdVisible) {
            refreshOsdState();
            scheduleAutoHide();
        }
    }

    private void cancelScrub() {
        MAIN.removeCallbacks(commitSeekRunnable);
        scrubbing = false;
        scrubRepeatCount = 0;
    }

    private void toggleSpeedBar() {
        if (speedBar.getVisibility() == View.VISIBLE) {
            closeSpeedBar();
            return;
        }
        oma frag = getFragment();
        float cur = frag != null ? frag.ag() : 1.0f;
        speedFocusIdx = 1;
        for (int i = 0; i < SPEED_STEPS.length; i++) {
            if (Math.abs(SPEED_STEPS[i] - cur) < 0.05f) {
                speedFocusIdx = i;
                break;
            }
        }
        speedBar.setVisibility(View.VISIBLE);
        focusZone = 2;
        updateOsdFocusVisuals();
    }

    private void closeSpeedBar() {
        speedBar.setVisibility(View.GONE);
        focusZone = 1;
        updateOsdFocusVisuals();
    }

    private boolean handleSpeedBarKey(int code) {
        if (code == KeyEvent.KEYCODE_DPAD_LEFT && speedFocusIdx > 0) {
            speedFocusIdx--;
            updateOsdFocusVisuals();
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT && speedFocusIdx < speedButtons.size() - 1) {
            speedFocusIdx++;
            updateOsdFocusVisuals();
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
            closeSpeedBar();
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_SPACE) {
            applySpeed(speedFocusIdx);
            return true;
        }
        return true;
    }

    private void applySpeed(int idx) {
        oma frag = getFragment();
        if (frag != null && idx >= 0 && idx < SPEED_STEPS.length) {
            frag.b(SPEED_STEPS[idx]);
        }
        closeSpeedBar();
        refreshOsdState();
        scheduleAutoHide();
    }

    private void toggleZoom() {
        oma frag = getFragment();
        if (frag == null) return;
        frag.i(!frag.bc);
        refreshOsdState();
        scheduleAutoHide();
    }

    private void openEpisodesPicker() {
        oma frag = getFragment();
        if (frag == null) return;
        hideOsd();
        frag.aB();
    }

    private void exitPlayer() {
        cleanup();
        oma frag = getFragment();
        if (frag != null) {
            frag.U();
        }
        if (activity != null && !activity.isFinishing()) {
            activity.finish();
        }
    }

    // -------------------------------------------------------------------------
    // Skip Intro / Skip Recap Logic
    // -------------------------------------------------------------------------

    private boolean hasCreditMarks() {
        oma frag = getFragment();
        if (frag == null) return false;
        long[] win = resolveSkipWindowMs(frag);
        return win[0] >= 0 && win[1] > win[0];
    }

    private void updateSkipLoop() {
        if (hasCreditMarks()) {
            if (!skipLoopRunning) {
                skipLoopRunning = true;
                MAIN.removeCallbacks(skipCheckRunnable);
                MAIN.postDelayed(skipCheckRunnable, 400L);
            }
            updateSkipPillVisibility();
        } else {
            skipPill.setVisibility(View.GONE);
            skipTargetMs = -1;
        }
    }

    private void updateSkipPillVisibility() {
        oma frag = getFragment();
        jYU jyu = getVideoView();
        if (frag == null || jyu == null || langScrim.getVisibility() == View.VISIBLE || postPlayCard.getVisibility() == View.VISIBLE) {
            skipPill.setVisibility(View.GONE);
            return;
        }
        long posMs = Math.max(0L, jyu.c());
        pAo marks = resolveCreditMarks(frag);
        if (marks != null) {
            if (marks.startRecap >= 0 && marks.endRecap > marks.startRecap
                    && posMs >= marks.startRecap && posMs < marks.endRecap - 1000
                    && dismissedSkipEndMs != marks.endRecap) {
                skipTargetMs = marks.endRecap;
                skipIsIntro = false;
                skipPill.setText("Skip Recap  \u2022  OK");
                skipPill.setVisibility(View.VISIBLE);
                updateSkipPillPlacement();
                return;
            }
            if (marks.startCredit >= 0 && marks.endCredit > marks.startCredit
                    && posMs >= marks.startCredit && posMs < marks.endCredit - 1000
                    && dismissedSkipEndMs != marks.endCredit) {
                skipTargetMs = marks.endCredit;
                skipIsIntro = true;
                skipPill.setText("Skip Intro  \u2022  OK");
                skipPill.setVisibility(View.VISIBLE);
                updateSkipPillPlacement();
                return;
            }
        }
        long[] win = resolveSkipWindowMs(frag);
        if (win[0] >= 0 && win[1] > win[0] && posMs >= win[0] && posMs < win[1] - 1000 && dismissedSkipEndMs != (int) win[1]) {
            skipTargetMs = (int) win[1];
            skipIsIntro = true;
            skipPill.setText("Skip Intro  \u2022  OK");
            skipPill.setVisibility(View.VISIBLE);
            updateSkipPillPlacement();
            return;
        }
        skipPill.setVisibility(View.GONE);
        skipTargetMs = -1;
    }

    private void performSkipSegment() {
        oma frag = getFragment();
        if (frag == null || skipTargetMs <= 0) return;
        int target = skipTargetMs;
        skipTargetMs = -1;
        skipPill.setVisibility(View.GONE);
        frag.d(target, false);
        if (osdVisible) {
            refreshOsdState();
            scheduleAutoHide();
        }
    }

    private void dismissCurrentSkipPill() {
        dismissedSkipEndMs = skipTargetMs;
        skipTargetMs = -1;
        skipPill.setVisibility(View.GONE);
    }

    // -------------------------------------------------------------------------
    // Native Two-Column Audio & Subtitles Drawer
    // -------------------------------------------------------------------------

    private boolean isSubPanelOpen() {
        return langScrim.getVisibility() == View.VISIBLE || postPlayCard.getVisibility() == View.VISIBLE;
    }

    private void openLangDrawer() {
        oma frag = getFragment();
        jYU jyu = getVideoView();
        if (frag == null || jyu == null || jyu.m == null) return;
        jOx langObj = jyu.m.h();
        if (langObj == null) return;

        hideOsd();
        skipPill.setVisibility(View.GONE);
        rebuildLangColumns(langObj);
        langCol = 0;
        langScrim.setVisibility(View.VISIBLE);
        updateLangFocusVisuals();
    }

    private void closeLangDrawer() {
        langScrim.setVisibility(View.GONE);
        showOsd(1, 1);
    }

    private void rebuildLangColumns(final jOx langObj) {
        audioListLayout.removeAllViews();
        subListLayout.removeAllViews();
        audioItemViews.clear();
        subItemViews.clear();

        if (langObj instanceof jOF) {
            final jOF v2 = (jOF) langObj;
            List audios = v2.h != null && !v2.h.isEmpty() ? v2.h : v2.c;
            if (audios != null) {
                for (int i = 0; i < audios.size(); i++) {
                    final TrackEntry t = (TrackEntry) audios.get(i);
                    boolean active = v2.n != null && safe(t.id).equals(safe(v2.n.id));
                    if (active) audioFocusIdx = i;
                    String label = formatTrackEntryAudio(t);
                    TextView item = makeDrawerItem(label, active, new OnClickListener() {
                        @Override public void onClick(View v) {
                            v2.c(t);
                            applyLanguageSelection(v2);
                            rebuildLangColumns(v2);
                            updateLangFocusVisuals();
                        }
                    });
                    audioListLayout.addView(item);
                    audioItemViews.add(item);
                }
            }
            List subs = v2.i != null && !v2.i.isEmpty() ? v2.i : v2.l;
            if (subs != null) {
                for (int i = 0; i < subs.size(); i++) {
                    final TrackEntry t = (TrackEntry) subs.get(i);
                    boolean active = v2.k != null && safe(t.id).equals(safe(v2.k.id));
                    if (active) subFocusIdx = i;
                    String label = formatTrackEntrySub(t);
                    TextView item = makeDrawerItem(label, active, new OnClickListener() {
                        @Override public void onClick(View v) {
                            v2.b(t);
                            applyLanguageSelection(v2);
                            rebuildLangColumns(v2);
                            updateLangFocusVisuals();
                        }
                    });
                    subListLayout.addView(item);
                    subItemViews.add(item);
                }
            }
        } else if (langObj instanceof jOA) {
            final jOA v1 = (jOA) langObj;
            if (v1.g != null) {
                for (int i = 0; i < v1.g.size(); i++) {
                    final jOK a = (jOK) v1.g.get(i);
                    boolean active = v1.h instanceof jOK && safe(a.h).equals(safe(((jOK) v1.h).h));
                    if (active) audioFocusIdx = i;
                    String label = safe(a.e());
                    TextView item = makeDrawerItem(label, active, new OnClickListener() {
                        @Override public void onClick(View v) {
                            v1.b(a);
                            applyLanguageSelection(v1);
                            rebuildLangColumns(v1);
                            updateLangFocusVisuals();
                        }
                    });
                    audioListLayout.addView(item);
                    audioItemViews.add(item);
                }
            }
            if (v1.f != null) {
                for (int i = 0; i < v1.f.size(); i++) {
                    final kto s = (kto) v1.f.get(i);
                    boolean active = v1.k != null && safe(s.a()).equals(safe(v1.k.a()));
                    if (active) subFocusIdx = i;
                    String label = safe(s.b());
                    TextView item = makeDrawerItem(label, active, new OnClickListener() {
                        @Override public void onClick(View v) {
                            v1.c(s);
                            applyLanguageSelection(v1);
                            rebuildLangColumns(v1);
                            updateLangFocusVisuals();
                        }
                    });
                    subListLayout.addView(item);
                    subItemViews.add(item);
                }
            }
        }
        if (audioFocusIdx >= audioItemViews.size()) audioFocusIdx = 0;
        if (subFocusIdx >= subItemViews.size()) subFocusIdx = 0;
    }

    private void applyLanguageSelection(jOx langObj) {
        oma frag = getFragment();
        if (frag != null && frag.aU != null && langObj != null) {
            frag.aU.a(langObj);
        }
    }

    private boolean handleLangDrawerKey(int code) {
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            closeLangDrawer();
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
            langCol = 0;
            updateLangFocusVisuals();
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            langCol = 1;
            updateLangFocusVisuals();
            return true;
        }
        List<TextView> colList = (langCol == 0) ? audioItemViews : subItemViews;
        if (colList.isEmpty()) return true;
        int cur = (langCol == 0) ? audioFocusIdx : subFocusIdx;
        if (code == KeyEvent.KEYCODE_DPAD_UP && cur > 0) {
            cur--;
        } else if (code == KeyEvent.KEYCODE_DPAD_DOWN && cur < colList.size() - 1) {
            cur++;
        } else if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_SPACE) {
            colList.get(cur).performClick();
            return true;
        }
        if (langCol == 0) audioFocusIdx = cur;
        else subFocusIdx = cur;
        updateLangFocusVisuals();
        return true;
    }

    private void updateLangFocusVisuals() {
        for (int i = 0; i < audioItemViews.size(); i++) {
            stylePillFocused(audioItemViews.get(i), langCol == 0 && i == audioFocusIdx, true);
        }
        for (int i = 0; i < subItemViews.size(); i++) {
            stylePillFocused(subItemViews.get(i), langCol == 1 && i == subFocusIdx, true);
        }
        List<TextView> active = (langCol == 0) ? audioItemViews : subItemViews;
        int idx = (langCol == 0) ? audioFocusIdx : subFocusIdx;
        if (idx >= 0 && idx < active.size()) {
            final View target = active.get(idx);
            target.post(new Runnable() {
                @Override public void run() {
                    if (target.getParent() instanceof View && target.getParent().getParent() instanceof ScrollView) {
                        ScrollView sv = (ScrollView) target.getParent().getParent();
                        int top = target.getTop();
                        int bot = target.getBottom();
                        int sy = sv.getScrollY();
                        int h = sv.getHeight();
                        if (top < sy) sv.smoothScrollTo(0, top);
                        else if (bot > sy + h) sv.smoothScrollTo(0, bot - h);
                    }
                }
            });
        }
    }

    // -------------------------------------------------------------------------
    // Native PostPlay / Next Episode
    // -------------------------------------------------------------------------

    private void probeNextEpisode() {
        oma frag = getFragment();
        if (frag == null || nextEpisodeChecked) return;
        nextEpisodeChecked = true;
        try {
            Single<Optional<olv>> s = frag.ah();
            if (s != null) {
                s.subscribe(new Consumer<Optional<olv>>() {
                    @Override
                    public void d(Object obj) {
                        if (obj instanceof Optional && ((Optional<?>) obj).isPresent()) {
                            final Object inner = ((Optional<?>) obj).get();
                            if (inner instanceof olv) {
                                MAIN.post(new Runnable() {
                                    @Override public void run() {
                                        if (!isDestroyed()) {
                                            cachedNextEpisode = (olv) inner;
                                            hasNextEpisode = true;
                                        }
                                    }
                                });
                            }
                        }
                    }
                }, new Consumer<Throwable>() {
                    @Override public void d(Object err) {}
                });
            }
        } catch (Throwable ignored) {}
    }

    private void showPostPlayCard() {
        oma frag = getFragment();
        if (frag == null) return;
        if (cachedNextEpisode != null && cachedNextEpisode.d != null && cachedNextEpisode.d.L() != null) {
            postPlayHasNext = true;
            lae next = cachedNextEpisode.d.L();
            String sAbbr = safe(next.cp_());
            int ep = next.aM_();
            String epTitle = safe(next.cm_());
            postPlayTitle.setText(sAbbr.isEmpty() ? epTitle : (sAbbr + ":E" + ep + "  \u2022  " + epTitle));
            postPlaySubtitle.setText("Playing next episode automatically...");
            btnPostPlayNow.setText("Play Now");
            btnPostPlayNow.setVisibility(View.VISIBLE);
            postPlayProgress.setVisibility(View.VISIBLE);
            postPlayStartMs = SystemClock.uptimeMillis();
            if (!postPlayTickRunning) {
                postPlayTickRunning = true;
                MAIN.post(postPlayTickRunnable);
            }
        } else {
            postPlayHasNext = false;
            postPlayTitle.setText("Playback Finished");
            postPlaySubtitle.setText("Select an option below");
            btnPostPlayNow.setText("Replay");
            btnPostPlayNow.setVisibility(View.VISIBLE);
            postPlayProgress.setVisibility(View.GONE);
        }
        lae cur = frag.aQ();
        btnPostPlayEpisodes.setVisibility(cur != null && cur.cE_() ? View.VISIBLE : View.GONE);
        postPlayFocusIdx = 0;
        postPlayCard.setVisibility(View.VISIBLE);
        updatePostPlayFocusVisuals();
    }

    private void hidePostPlay() {
        MAIN.removeCallbacks(postPlayTickRunnable);
        postPlayTickRunning = false;
        postPlayCard.setVisibility(View.GONE);
    }

    private boolean handlePostPlayKey(int code) {
        List<TextView> btns = new ArrayList<>();
        for (TextView b : postPlayButtons) {
            if (b.getVisibility() == View.VISIBLE) btns.add(b);
        }
        if (btns.isEmpty()) return true;
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            hidePostPlay();
            showOsd(1, 0);
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_LEFT && postPlayFocusIdx > 0) {
            postPlayFocusIdx--;
            updatePostPlayFocusVisuals();
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT && postPlayFocusIdx < btns.size() - 1) {
            postPlayFocusIdx++;
            updatePostPlayFocusVisuals();
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_SPACE) {
            btns.get(postPlayFocusIdx).performClick();
            return true;
        }
        return true;
    }

    private void updatePostPlayFocusVisuals() {
        List<TextView> btns = new ArrayList<>();
        for (TextView b : postPlayButtons) {
            if (b.getVisibility() == View.VISIBLE) btns.add(b);
        }
        if (postPlayFocusIdx >= btns.size()) postPlayFocusIdx = 0;
        for (int i = 0; i < btns.size(); i++) {
            stylePillFocused(btns.get(i), i == postPlayFocusIdx, false);
        }
    }

    private void replayCurrentVideo() {
        hidePostPlay();
        final oma frag = getFragment();
        if (frag == null) return;
        frag.d(0L, false);
        frag.aH();
    }

    private void playNextEpisodeNow() {
        hidePostPlay();
        final oma frag = getFragment();
        if (frag == null) return;
        if (cachedNextEpisode != null) {
            olv next = cachedNextEpisode;
            cachedNextEpisode = null;
            hasNextEpisode = false;
            frag.b(next);
            return;
        }
        if (frag.aW() && frag.f(true)) {
            return;
        }
        Single<Optional<olv>> s = frag.ah();
        if (s != null) {
            s.subscribe(new Consumer<Optional<olv>>() {
                @Override public void d(final Object obj) {
                    MAIN.post(new Runnable() {
                        @Override public void run() {
                            if (isDestroyed()) return;
                            if (obj instanceof Optional && ((Optional<?>) obj).isPresent()) {
                                Object inner = ((Optional<?>) obj).get();
                                if (inner instanceof olv) {
                                    frag.b((olv) inner);
                                    return;
                                }
                            }
                            frag.d(0L, false);
                            frag.aH();
                        }
                    });
                }
            }, new Consumer<Throwable>() {
                @Override public void d(Object err) {
                    MAIN.post(new Runnable() {
                        @Override public void run() {
                            if (!isDestroyed()) {
                                frag.d(0L, false);
                                frag.aH();
                            }
                        }
                    });
                }
            });
        } else {
            frag.d(0L, false);
            frag.aH();
        }
    }

    // -------------------------------------------------------------------------
    // Metadata & Track Formatting Helpers
    // -------------------------------------------------------------------------

    private long resolveDurationMs(oma frag, jYU jyu) {
        if (jyu != null && jyu.m != null) {
            long c = jyu.m.C();
            if (c > 0) return c;
        }
        if (frag != null) {
            jOL jol = frag.aI();
            if (jol != null && jol.c > 0) return jol.c;
            olv item = frag.aK();
            if (item != null && item.b != null && item.b.a > 0) return item.b.a;
            lae p = frag.aQ();
            if (p != null && p.co_() > 0) return ((long) p.co_()) * 1000L;
        }
        return 0L;
    }

    private pAo resolveCreditMarks(oma frag) {
        lae p = frag.af();
        if (p == null) p = frag.aQ();
        if (p == null) return null;
        try {
            pzY.e x = p.X();
            if (x != null) {
                pzV v = x.c();
                if (v != null && v.creditMarks != null) {
                    return v.creditMarks;
                }
            }
        } catch (Throwable ignored) {}
        try {
            return p.cb_();
        } catch (Throwable ignored) {}
        return null;
    }

    private long[] resolveSkipWindowMs(oma frag) {
        pAo marks = resolveCreditMarks(frag);
        if (marks != null) {
            if (marks.startCredit >= 0 && marks.endCredit > marks.startCredit) {
                return new long[]{marks.startCredit, marks.endCredit};
            }
            if (marks.startRecap >= 0 && marks.endRecap > marks.startRecap) {
                return new long[]{marks.startRecap, marks.endRecap};
            }
        }
        jOL jol = frag.aI();
        if (jol != null && jol.j != null) {
            jOO oo = jol.j;
            if (oo.h != null) {
                long s = decodeKtDurationMs(oo.h.e);
                long e = decodeKtDurationMs(oo.h.a);
                if (s >= 0 && e > s) return new long[]{s, e};
            }
            if (oo.c != null) {
                long s = decodeKtDurationMs(oo.c.a);
                long e = decodeKtDurationMs(oo.c.d);
                if (s >= 0 && e > s) return new long[]{s, e};
            }
        }
        return new long[]{-1L, -1L};
    }

    private static long decodeKtDurationMs(long raw) {
        if (raw <= 0L) return 0L;
        return (raw & 1L) == 1L ? (raw >> 1) : ((raw >> 1) / 1_000_000L);
    }

    private String buildAudioSubSummary(jYU jyu, float speed) {
        String audio = "";
        String sub = "";
        if (jyu != null && jyu.m != null) {
            jOx ox = jyu.m.h();
            if (ox instanceof jOF) {
                jOF v2 = (jOF) ox;
                if (v2.n != null) audio = formatTrackEntryAudio(v2.n);
                if (v2.k != null) sub = formatTrackEntrySub(v2.k);
            } else if (ox instanceof jOA) {
                jOA v1 = (jOA) ox;
                if (v1.h != null) audio = safe(v1.h.e());
                if (v1.k != null) sub = safe(v1.k.b());
            }
        }
        StringBuilder sb = new StringBuilder();
        if (!audio.isEmpty()) sb.append("Audio: ").append(audio);
        if (!sub.isEmpty()) {
            if (sb.length() > 0) sb.append("   \u2022   ");
            sb.append("CC: ").append(sub);
        }
        if (Math.abs(speed - 1.0f) >= 0.05f) {
            if (sb.length() > 0) sb.append("   \u2022   ");
            sb.append(formatSpeed(speed));
        }
        return sb.toString();
    }

    private static String formatTrackEntryAudio(TrackEntry t) {
        String desc = safe(t.languageDescription);
        if (t.numChannels == 6 && !desc.contains("5.1")) {
            desc = desc + " (5.1)";
        }
        return desc;
    }

    private static String formatTrackEntrySub(TrackEntry t) {
        if (t.isNone || "Off".equalsIgnoreCase(t.languageDescription)) return "Off";
        String desc = safe(t.languageDescription);
        if (t.isForcedNarrative && !desc.contains("Forced")) {
            desc = desc + " [Forced]";
        }
        return desc;
    }

    private static String formatSpeed(float speed) {
        if (Math.abs(speed - Math.round(speed)) < 0.01f) {
            return Math.round(speed) + ".0x";
        }
        return String.format(Locale.US, "%.2fx", speed).replaceAll("0+$", "");
    }

    private static String formatTime(long ms) {
        if (ms < 0L) ms = 0L;
        long totalSec = ms / 1000L;
        long h = totalSec / 3600L;
        long m = (totalSec % 3600L) / 60L;
        long s = totalSec % 60L;
        if (h > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    // -------------------------------------------------------------------------
    // UI Widget Builders (0dp Elevation, Crisp 2-Stroke Focus Styling)
    // -------------------------------------------------------------------------

    private int dp(float v) {
        return Math.round(v * density);
    }

    private TextView makeText(float sp, int color, boolean bold) {
        TextView tv = new TextView(activity);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setIncludeFontPadding(false);
        return tv;
    }

    private TextView makeActionPill(String label, OnClickListener listener) {
        TextView tv = makePillButton(label);
        tv.setOnClickListener(listener);
        return tv;
    }

    private void addActionButton(TextView tv, boolean marginStart) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, dp(42));
        if (marginStart) lp.leftMargin = dp(10);
        actionRow.addView(tv, lp);
        actionButtons.add(tv);
    }

    private TextView makePillButton(String label) {
        TextView tv = makeText(14f, Color.rgb(235, 238, 245), true);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setPadding(dp(16), 0, dp(16), 0);
        tv.setOutlineProvider(null);
        tv.setBackground(makeBorderedPill(
                Color.argb(180, 32, 34, 42), Color.argb(64, 255, 255, 255), dp(21), dp(1)));
        return tv;
    }

    private TextView makeDrawerItem(String label, boolean active, OnClickListener listener) {
        TextView tv = makeText(14f, active ? Color.WHITE : Color.rgb(212, 216, 224), active);
        tv.setText((active ? "\u2713  " : "     ") + label);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        tv.setPadding(dp(12), dp(10), dp(12), dp(10));
        tv.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        tv.setLayoutParams(lp);
        stylePillFocused(tv, false, true);
        return tv;
    }

    private void stylePillFocused(TextView tv, boolean focused, boolean listStyle) {
        if (focused) {
            tv.setTextColor(Color.WHITE);
            tv.setBackground(makeBorderedPill(
                    Color.rgb(229, 9, 20), Color.WHITE, dp(listStyle ? 8 : 21), dp(2)));
        } else {
            tv.setTextColor(Color.rgb(225, 229, 236));
            tv.setBackground(makeBorderedPill(
                    Color.argb(listStyle ? 110 : 185, 32, 34, 44),
                    Color.argb(listStyle ? 36 : 64, 255, 255, 255),
                    dp(listStyle ? 8 : 21),
                    dp(1)));
        }
    }

    private static Drawable makeBorderedPill(int fill, int stroke, int radiusPx, int strokePx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fill);
        gd.setCornerRadius(radiusPx);
        gd.setStroke(strokePx, stroke);
        return gd;
    }

    // -------------------------------------------------------------------------
    // Custom Canvas Cinema Timeline Scrubber (0 Overdraw, 60fps Preview)
    // -------------------------------------------------------------------------

    private static final class TimelineView extends View {
        private final float density;
        private final Paint trackBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint introPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint previewLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bubbleBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bubbleTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF barRect = new RectF();
        private final RectF bubbleRect = new RectF();

        private long posMs = 0L;
        private long durMs = 0L;
        private boolean scrubbing = false;
        private long scrubMs = 0L;
        private long scrubDeltaMs = 0L;
        private long skipStartMs = -1L;
        private long skipEndMs = -1L;
        private boolean focused = false;

        TimelineView(Context ctx, float density) {
            super(ctx);
            this.density = density;
            setOutlineProvider(null);
            trackBgPaint.setColor(Color.argb(95, 255, 255, 255));
            introPaint.setColor(Color.argb(180, 255, 196, 64));
            progressPaint.setColor(Color.rgb(229, 9, 20));
            previewLinePaint.setColor(Color.argb(210, 255, 255, 255));
            thumbHaloPaint.setColor(Color.argb(190, 229, 9, 20));
            thumbCorePaint.setColor(Color.WHITE);
            bubbleBgPaint.setColor(Color.argb(235, 18, 18, 24));
            bubbleTextPaint.setColor(Color.WHITE);
            bubbleTextPaint.setTextSize(12f * density);
            bubbleTextPaint.setTypeface(Typeface.DEFAULT_BOLD);
        }

        void setTimelineFocused(boolean focused) {
            this.focused = focused;
        }

        void setState(long posMs, long durMs, boolean scrubbing, long scrubMs,
                      long scrubDeltaMs, long skipStartMs, long skipEndMs, boolean focused) {
            this.posMs = posMs;
            this.durMs = durMs;
            this.scrubbing = scrubbing;
            this.scrubMs = scrubMs;
            this.scrubDeltaMs = scrubDeltaMs;
            this.skipStartMs = skipStartMs;
            this.skipEndMs = skipEndMs;
            this.focused = focused;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float barH = (focused ? 7f : 4f) * density;
            float cy = h - 14f * density;
            float left = 4f * density;
            float right = w - 4f * density;
            float span = Math.max(1f, right - left);

            barRect.set(left, cy - barH * 0.5f, right, cy + barH * 0.5f);
            float r = barH * 0.5f;
            canvas.drawRoundRect(barRect, r, r, trackBgPaint);

            if (durMs > 0L) {
                if (skipStartMs >= 0L && skipEndMs > skipStartMs && skipEndMs <= durMs) {
                    float sx = left + span * ((float) skipStartMs / durMs);
                    float ex = left + span * ((float) skipEndMs / durMs);
                    barRect.set(sx, cy - barH * 0.5f, ex, cy + barH * 0.5f);
                    canvas.drawRoundRect(barRect, r, r, introPaint);
                }
                long shown = scrubbing ? scrubMs : posMs;
                float frac = Math.max(0f, Math.min(1f, (float) shown / durMs));
                float thumbX = left + span * frac;

                if (scrubbing) {
                    float curFrac = Math.max(0f, Math.min(1f, (float) posMs / durMs));
                    float curX = left + span * curFrac;
                    barRect.set(left, cy - barH * 0.5f, curX, cy + barH * 0.5f);
                    canvas.drawRoundRect(barRect, r, r, progressPaint);

                    float lo = Math.min(curX, thumbX);
                    float hi = Math.max(curX, thumbX);
                    barRect.set(lo, cy - barH * 0.5f, hi, cy + barH * 0.5f);
                    canvas.drawRoundRect(barRect, r, r, previewLinePaint);
                } else {
                    barRect.set(left, cy - barH * 0.5f, thumbX, cy + barH * 0.5f);
                    canvas.drawRoundRect(barRect, r, r, progressPaint);
                }

                float thumbR = (focused || scrubbing) ? 9f * density : 5.5f * density;
                if (focused || scrubbing) {
                    canvas.drawCircle(thumbX, cy, thumbR + 3.5f * density, thumbHaloPaint);
                }
                canvas.drawCircle(thumbX, cy, thumbR, thumbCorePaint);

                if (scrubbing) {
                    String sign = scrubDeltaMs >= 0 ? "+" : "-";
                    String deltaStr = sign + formatTime(Math.abs(scrubDeltaMs));
                    String text = deltaStr + "  \u2022  " + formatTime(scrubMs);
                    float tw = bubbleTextPaint.measureText(text);
                    float padH = 10f * density;
                    float bw = tw + padH * 2f;
                    float bh = 22f * density;
                    float bx = Math.max(left, Math.min(right - bw, thumbX - bw * 0.5f));
                    float by = cy - thumbR - 8f * density - bh;
                    if (by < 0f) by = 0f;
                    bubbleRect.set(bx, by, bx + bw, by + bh);
                    canvas.drawRoundRect(bubbleRect, bh * 0.5f, bh * 0.5f, bubbleBgPaint);
                    Paint.FontMetrics fm = bubbleTextPaint.getFontMetrics();
                    float base = bubbleRect.centerY() - (fm.ascent + fm.descent) * 0.5f;
                    canvas.drawText(text, bx + padH, base, bubbleTextPaint);
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Isolated D-Pad Helper for Legacy Episodes Dialog (C26442lUe)
    // -------------------------------------------------------------------------

    private static final class DialogDpadHelper {
        private final Dialog dialog;
        private final ViewGroup decor;
        private final View rootView;
        private final TvFocusOverlayView overlay;
        private View currentTarget;
        private boolean initialEpisodeFocused = false;
        private boolean userMovedToHeader = false;

        DialogDpadHelper(Dialog dialog, ViewGroup decor, View rootView, TvFocusOverlayView overlay) {
            this.dialog = dialog;
            this.decor = decor;
            this.rootView = rootView;
            this.overlay = overlay;
        }

        private ViewGroup findListView() {
            View v = rootView.findViewById(android.R.id.list);
            if (v == null) {
                v = decor.findViewById(android.R.id.list);
            }
            return (v instanceof ViewGroup) ? (ViewGroup) v : null;
        }

        private static boolean isDescendant(View v, View ancestor) {
            if (v == null || ancestor == null) return false;
            View cur = v;
            while (cur != null) {
                if (cur == ancestor) return true;
                if (!(cur.getParent() instanceof View)) break;
                cur = (View) cur.getParent();
            }
            return false;
        }

        void syncFocus() {
            ViewGroup list = findListView();
            List<View> listItems = list != null ? collectClickable(list) : Collections.<View>emptyList();
            if (!initialEpisodeFocused && !userMovedToHeader && !listItems.isEmpty()) {
                initialEpisodeFocused = true;
                setTarget(listItems.get(0));
                return;
            }
            if (currentTarget != null && currentTarget.isShown() && currentTarget.isAttachedToWindow()) {
                refreshOverlay();
                return;
            }
            if (!listItems.isEmpty()) {
                initialEpisodeFocused = true;
                setTarget(listItems.get(0));
                return;
            }
            List<View> candidates = collectClickable(rootView);
            if (!candidates.isEmpty()) {
                setTarget(candidates.get(0));
            }
        }

        void refreshOverlay() {
            if (currentTarget == null || !currentTarget.isShown()) {
                overlay.clearTarget();
                return;
            }
            Rect r = new Rect();
            if (currentTarget.getGlobalVisibleRect(r)) {
                overlay.setTargetBounds(r, decor, "");
            } else {
                overlay.clearTarget();
            }
        }

        private void setTarget(View v) {
            currentTarget = v;
            refreshOverlay();
        }

        boolean onKey(KeyEvent event) {
            int code = event.getKeyCode();
            if (event.getAction() == KeyEvent.ACTION_UP) {
                return code == KeyEvent.KEYCODE_DPAD_UP
                        || code == KeyEvent.KEYCODE_DPAD_DOWN
                        || code == KeyEvent.KEYCODE_DPAD_LEFT
                        || code == KeyEvent.KEYCODE_DPAD_RIGHT
                        || code == KeyEvent.KEYCODE_DPAD_CENTER
                        || code == KeyEvent.KEYCODE_ENTER;
            }
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;

            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
                dialog.dismiss();
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
                if (currentTarget != null && currentTarget.isShown()) {
                    currentTarget.performClick();
                    return true;
                }
                return false;
            }
            if (code == KeyEvent.KEYCODE_DPAD_UP
                    || code == KeyEvent.KEYCODE_DPAD_DOWN
                    || code == KeyEvent.KEYCODE_DPAD_LEFT
                    || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (currentTarget == null || !currentTarget.isShown()) {
                    syncFocus();
                    return true;
                }
                Rect curR = new Rect();
                if (!currentTarget.getGlobalVisibleRect(curR)) {
                    syncFocus();
                    return true;
                }

                ViewGroup list = findListView();
                List<View> listItems = list != null ? collectClickable(list) : Collections.<View>emptyList();
                boolean inList = list != null && isDescendant(currentTarget, list);

                if (inList) {
                    if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                        View best = findDirectional(curR, currentTarget, listItems, code);
                        if (best != null) {
                            setTarget(best);
                            ensureVisibleInList(list, best);
                            MAIN.postDelayed(new Runnable() {
                                @Override public void run() { refreshOverlay(); }
                            }, 60L);
                        } else {
                            final int dirSign = (code == KeyEvent.KEYCODE_DPAD_RIGHT) ? 1 : -1;
                            if (list.canScrollHorizontally(dirSign)) {
                                final View oldTarget = currentTarget;
                                int step = Math.max(curR.width() + 36, 320);
                                list.scrollBy(dirSign * step, 0);
                                pickNextAfterHorizontalScroll(list, oldTarget, code);
                                MAIN.postDelayed(new Runnable() {
                                    @Override public void run() {
                                        if (currentTarget == oldTarget || currentTarget == null || !currentTarget.isShown()) {
                                            pickNextAfterHorizontalScroll(list, oldTarget, code);
                                        }
                                        refreshOverlay();
                                    }
                                }, 70L);
                            }
                        }
                        return true;
                    }
                    if (code == KeyEvent.KEYCODE_DPAD_UP) {
                        View inListUp = findDirectional(curR, currentTarget, listItems, code);
                        if (inListUp != null) {
                            setTarget(inListUp);
                            ensureVisibleInList(list, inListUp);
                        } else {
                            List<View> headerItems = collectHeaderOnly(rootView, list);
                            View headerPick = findDirectional(curR, currentTarget, headerItems, code);
                            if (headerPick == null && !headerItems.isEmpty()) {
                                headerPick = closestByX(curR.centerX(), headerItems);
                            }
                            if (headerPick != null) {
                                userMovedToHeader = true;
                                setTarget(headerPick);
                            }
                        }
                        return true;
                    }
                    // DPAD_DOWN while in list
                    View inListDown = findDirectional(curR, currentTarget, listItems, code);
                    if (inListDown != null) {
                        setTarget(inListDown);
                        ensureVisibleInList(list, inListDown);
                    }
                    return true;
                }

                // Focus is in Top Header (Navigate up / Season selector)
                List<View> headerItems = collectHeaderOnly(rootView, list);
                if (code == KeyEvent.KEYCODE_DPAD_DOWN && !listItems.isEmpty()) {
                    userMovedToHeader = false;
                    View listPick = closestByX(curR.centerX(), listItems);
                    if (listPick != null) {
                        setTarget(listPick);
                        ensureVisibleInList(list, listPick);
                    }
                    return true;
                }
                View bestHeader = findDirectional(curR, currentTarget, headerItems, code);
                if (bestHeader != null) {
                    setTarget(bestHeader);
                }
                return true;
            }
            return false;
        }

        private void pickNextAfterHorizontalScroll(ViewGroup list, View oldTarget, int dir) {
            List<View> after = collectClickable(list);
            if (after.isEmpty()) return;
            Rect newOldR = new Rect();
            if (oldTarget != null && oldTarget.isAttachedToWindow() && oldTarget.getGlobalVisibleRect(newOldR)) {
                View next = findDirectional(newOldR, oldTarget, after, dir);
                if (next != null) {
                    setTarget(next);
                    ensureVisibleInList(list, next);
                    return;
                }
            }
            View edge = null;
            int edgePos = (dir == KeyEvent.KEYCODE_DPAD_RIGHT) ? Integer.MIN_VALUE : Integer.MAX_VALUE;
            Rect r = new Rect();
            for (View v : after) {
                if (v == oldTarget || !v.getGlobalVisibleRect(r)) continue;
                if (dir == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (r.centerX() > edgePos) {
                        edgePos = r.centerX();
                        edge = v;
                    }
                } else {
                    if (r.centerX() < edgePos) {
                        edgePos = r.centerX();
                        edge = v;
                    }
                }
            }
            if (edge != null) {
                setTarget(edge);
                ensureVisibleInList(list, edge);
            }
        }

        private static List<View> collectHeaderOnly(View root, ViewGroup excludeList) {
            List<View> all = collectClickable(root);
            if (excludeList == null) return all;
            List<View> out = new ArrayList<>();
            for (View v : all) {
                if (!isDescendant(v, excludeList)) {
                    out.add(v);
                }
            }
            return out;
        }

        private static View closestByX(int targetCx, List<View> candidates) {
            View best = null;
            int bestDx = Integer.MAX_VALUE;
            Rect r = new Rect();
            for (View v : candidates) {
                if (!v.getGlobalVisibleRect(r)) continue;
                int dx = Math.abs(r.centerX() - targetCx);
                if (dx < bestDx) {
                    bestDx = dx;
                    best = v;
                }
            }
            return best;
        }

        private void ensureVisibleInList(ViewGroup list, View v) {
            if (list == null || v == null) return;
            Rect listR = new Rect();
            Rect vR = new Rect();
            if (!list.getGlobalVisibleRect(listR) || !v.getGlobalVisibleRect(vR)) {
                ensureVisible(v);
                return;
            }
            int fullW = v.getWidth();
            int pad = 24;
            if (vR.right >= listR.right - pad || (fullW > 0 && vR.width() < fullW - 12 && vR.centerX() > listR.centerX())) {
                int needed = Math.max(vR.right - listR.right + 40, (fullW - vR.width()) + 40);
                if (list.canScrollHorizontally(1)) {
                    list.scrollBy(needed, 0);
                }
            } else if (vR.left <= listR.left + pad || (fullW > 0 && vR.width() < fullW - 12 && vR.centerX() < listR.centerX())) {
                int needed = Math.max(listR.left - vR.left + 40, (fullW - vR.width()) + 40);
                if (list.canScrollHorizontally(-1)) {
                    list.scrollBy(-needed, 0);
                }
            }
        }

        private static List<View> collectClickable(View root) {
            List<View> out = new ArrayList<>();
            collectRec(root, out);
            return out;
        }

        private static void collectRec(View v, List<View> out) {
            if (v == null || v.getVisibility() != View.VISIBLE) return;
            if (v.getId() == ID_EP_DOWNLOAD_BTN) return;
            Rect r = new Rect();
            if (!v.getGlobalVisibleRect(r) || r.width() < 12 || r.height() < 12) return;
            if (v.isClickable() && !(v instanceof ViewGroup && hasClickableChild((ViewGroup) v))) {
                out.add(v);
                return;
            }
            if (v instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) v;
                for (int i = 0; i < vg.getChildCount(); i++) {
                    collectRec(vg.getChildAt(i), out);
                }
            }
        }

        private static boolean hasClickableChild(ViewGroup vg) {
            for (int i = 0; i < vg.getChildCount(); i++) {
                View c = vg.getChildAt(i);
                if (c.getVisibility() == View.VISIBLE && c.getId() != ID_EP_DOWNLOAD_BTN) {
                    if (c.isClickable()) return true;
                    if (c instanceof ViewGroup && hasClickableChild((ViewGroup) c)) return true;
                }
            }
            return false;
        }

        private static View findDirectional(Rect cur, View curView, List<View> all, int dir) {
            View best = null;
            double bestScore = Double.MAX_VALUE;
            int cx = cur.centerX();
            int cy = cur.centerY();
            Rect r = new Rect();
            for (View v : all) {
                if (v == curView || !v.getGlobalVisibleRect(r)) continue;
                int vx = r.centerX();
                int vy = r.centerY();
                int dx = vx - cx;
                int dy = vy - cy;
                boolean match = false;
                if (dir == KeyEvent.KEYCODE_DPAD_LEFT) match = dx < -12;
                else if (dir == KeyEvent.KEYCODE_DPAD_RIGHT) match = dx > 12;
                else if (dir == KeyEvent.KEYCODE_DPAD_UP) match = dy < -12;
                else if (dir == KeyEvent.KEYCODE_DPAD_DOWN) match = dy > 12;
                if (!match) continue;
                double primary = (dir == KeyEvent.KEYCODE_DPAD_LEFT || dir == KeyEvent.KEYCODE_DPAD_RIGHT)
                        ? Math.abs(dx) : Math.abs(dy);
                double secondary = (dir == KeyEvent.KEYCODE_DPAD_LEFT || dir == KeyEvent.KEYCODE_DPAD_RIGHT)
                        ? Math.abs(dy) * 2.2 : Math.abs(dx) * 1.6;
                double score = primary + secondary;
                if (score < bestScore) {
                    bestScore = score;
                    best = v;
                }
            }
            return best;
        }

        private static void ensureVisible(View v) {
            Rect rect = new Rect(0, 0, v.getWidth(), v.getHeight());
            v.requestRectangleOnScreen(rect, false);
        }
    }

    private static class WindowCallbackProxy implements Window.Callback {
        private final Window.Callback base;
        WindowCallbackProxy(Window.Callback base) { this.base = base; }
        @Override public boolean dispatchKeyEvent(KeyEvent e) { return base.dispatchKeyEvent(e); }
        @Override public boolean dispatchKeyShortcutEvent(KeyEvent e) { return base.dispatchKeyShortcutEvent(e); }
        @Override public boolean dispatchTouchEvent(MotionEvent e) { return base.dispatchTouchEvent(e); }
        @Override public boolean dispatchTrackballEvent(MotionEvent e) { return base.dispatchTrackballEvent(e); }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent e) { return base.dispatchGenericMotionEvent(e); }
        @Override public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent e) { return base.dispatchPopulateAccessibilityEvent(e); }
        @Override public View onCreatePanelView(int f) { return base.onCreatePanelView(f); }
        @Override public boolean onCreatePanelMenu(int f, Menu m) { return base.onCreatePanelMenu(f, m); }
        @Override public boolean onPreparePanel(int f, View v, Menu m) { return base.onPreparePanel(f, v, m); }
        @Override public boolean onMenuOpened(int f, Menu m) { return base.onMenuOpened(f, m); }
        @Override public boolean onMenuItemSelected(int f, MenuItem i) { return base.onMenuItemSelected(f, i); }
        @Override public void onWindowAttributesChanged(WindowManager.LayoutParams a) { base.onWindowAttributesChanged(a); }
        @Override public void onContentChanged() { base.onContentChanged(); }
        @Override public void onWindowFocusChanged(boolean h) { base.onWindowFocusChanged(h); }
        @Override public void onAttachedToWindow() { base.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() { base.onDetachedFromWindow(); }
        @Override public void onPanelClosed(int f, Menu m) { base.onPanelClosed(f, m); }
        @Override public boolean onSearchRequested() { return base.onSearchRequested(); }
        @Override public boolean onSearchRequested(SearchEvent e) { return base.onSearchRequested(e); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback c) { return base.onWindowStartingActionMode(c); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback c, int t) { return base.onWindowStartingActionMode(c, t); }
        @Override public void onActionModeStarted(ActionMode m) { base.onActionModeStarted(m); }
        @Override public void onActionModeFinished(ActionMode m) { base.onActionModeFinished(m); }
    }
}
