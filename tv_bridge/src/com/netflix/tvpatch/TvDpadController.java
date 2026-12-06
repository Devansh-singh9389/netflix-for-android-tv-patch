package com.netflix.tvpatch;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.TextView;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import kotlin.jvm.functions.Function2;
import o.aIc;
import o.aSX;
import o.aXC;
import o.aXE;
import o.aXG;
import o.aXI;
import o.aXL;
import o.aXQ;
import o.aXU;
import o.aXk;

public final class TvDpadController {
    private static final int ID_CONTENT_CONTAINER = 0x7f0b07b7;
    private static final int ID_BOTTOM_TABS = 0x7f0b0055;
    private static final WeakHashMap<Activity, Session> SESSIONS = new WeakHashMap<>();
    private static Method rvSmoothScrollMethod;
    private static Class<?> rvClass;

    private static final class Candidate {
        final Rect bounds = new Rect();
        View view;
        aSX composeHost;
        aXL composeNode;
        boolean isTextInput;
        String label = "";
    }

    private static final class ComposeScrollTarget {
        final aSX host;
        final aXL node;
        final Rect bounds = new Rect();
        final boolean horizontal;
        final boolean vertical;
        final boolean canScrollNegative;
        final boolean canScrollPositive;

        ComposeScrollTarget(
                aSX host,
                aXL node,
                Rect bounds,
                boolean horizontal,
                boolean vertical,
                boolean canScrollNegative,
                boolean canScrollPositive) {
            this.host = host;
            this.node = node;
            this.bounds.set(bounds);
            this.horizontal = horizontal;
            this.vertical = vertical;
            this.canScrollNegative = canScrollNegative;
            this.canScrollPositive = canScrollPositive;
        }
    }

    private static final long DPAD_REPEAT_THROTTLE_MS = 45L;
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private static final class Session {
        final Activity activity;
        final TvFocusOverlayView overlay;
        final TvNavRailController rail;
        final Handler handler = MAIN_HANDLER;
        Candidate currentComposeTarget;
        Candidate savedRailComposeTarget;
        View currentViewTarget;
        View lastContentFocus;
        int preferredColumnX = -1;
        boolean layoutScanScheduled = false;
        long lastDpadEventMs = 0L;
        long lastScrollOverlayMs = 0L;
        boolean scrollOverlayScheduled = false;
        long scrollInFlightUntilMs = 0L;
        boolean hasNavigated = false;
        Runnable pendingSnapRunnable = null;
        Runnable cwLongPressRunnable = null;
        boolean cwLongPressHandled = false;

        Session(Activity activity, TvFocusOverlayView overlay, TvNavRailController rail) {
            this.activity = activity;
            this.overlay = overlay;
            this.rail = rail;
        }

        void scheduleFocusSync() {
            if (layoutScanScheduled) return;
            layoutScanScheduled = true;
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    layoutScanScheduled = false;
                    if (!activity.isFinishing() && !activity.isDestroyed()) {
                        if (rail != null) {
                            rail.ensureInsets();
                            View bt = activity.findViewById(ID_BOTTOM_TABS);
                            if (bt != null && bt.getVisibility() != View.GONE) {
                                bt.setVisibility(View.GONE);
                            }
                        }
                        View decor = activity.getWindow().getDecorView();
                        refreshOverlay(Session.this);
                        boolean activeNav = (SystemClock.uptimeMillis() - lastDpadEventMs) < 1200L;
                        boolean hasValidFocus = (currentComposeTarget != null && currentComposeTarget.composeHost.isShown())
                                || (currentViewTarget != null && currentViewTarget.isShown());
                        if (!activeNav && !hasValidFocus) {
                            patchViewFocusability(decor);
                            ensureInitialFocusIfLost(Session.this, decor);
                        }
                    }
                }
            }, 80L);
        }
    }

    public static void onActivityPostCreate(final Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        String name = activity.getClass().getName();
        if (name.endsWith("PlayerActivity") || name.endsWith(".olm")) {
            return;
        }
        Window window = activity.getWindow();
        if (window == null || !(window.getDecorView() instanceof ViewGroup)) {
            return;
        }
        ViewGroup decor = (ViewGroup) window.getDecorView();
        if (SESSIONS.containsKey(activity)) {
            return;
        }

        TvNavRailController rail = TvNavRailController.attach(activity);
        TvFocusOverlayView overlay = new TvFocusOverlayView(activity);
        decor.addView(overlay, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final Session session = new Session(activity, overlay, rail);
        SESSIONS.put(activity, session);

        ViewTreeObserver vto = decor.getViewTreeObserver();
        vto.addOnGlobalFocusChangeListener(new ViewTreeObserver.OnGlobalFocusChangeListener() {
            @Override
            public void onGlobalFocusChanged(View oldFocus, View newFocus) {
                if (newFocus != null) {
                    if (isInsideRail(newFocus)) {
                        overlay.clearTarget();
                        return;
                    }
                    if (session.currentComposeTarget == null && session.currentViewTarget == null) {
                        if (!(newFocus instanceof aSX)) {
                            session.lastContentFocus = newFocus;
                        }
                        View decorView = activity.getWindow().getDecorView();
                        if (isGoodFocusTarget(newFocus, decorView)) {
                            Rect r = new Rect();
                            if (newFocus.getGlobalVisibleRect(r)) {
                                overlay.setTargetBounds(r, decorView, extractViewLabel(newFocus));
                            }
                        }
                    }
                }
            }
        });
        vto.addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                session.scheduleFocusSync();
            }
        });
        vto.addOnScrollChangedListener(new ViewTreeObserver.OnScrollChangedListener() {
            @Override
            public void onScrollChanged() {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                long now = SystemClock.uptimeMillis();
                if (now - session.lastScrollOverlayMs >= 48L) {
                    session.lastScrollOverlayMs = now;
                    refreshOverlay(session);
                }
                if (!session.scrollOverlayScheduled) {
                    session.scrollOverlayScheduled = true;
                    session.handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            session.scrollOverlayScheduled = false;
                            if (!activity.isFinishing() && !activity.isDestroyed()) {
                                refreshOverlay(session);
                            }
                        }
                    }, 64L);
                }
            }
        });
        session.scheduleFocusSync();
    }

    public static boolean onDispatchKeyEvent(Activity activity, KeyEvent event) {
        if (activity == null || event == null) {
            return false;
        }
        String name = activity.getClass().getName();
        if (name.endsWith("PlayerActivity") || name.endsWith(".olm")) {
            return false;
        }
        Session session = SESSIONS.get(activity);
        if (session == null) {
            onActivityPostCreate(activity);
            session = SESSIONS.get(activity);
            if (session == null) {
                return false;
            }
        }

        int code = event.getKeyCode();

        // Optional remote shortcut: MENU / GUIDE toggles the Left Navigation Rail
        if ((code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_GUIDE) && session.rail != null) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (session.rail.isRailFocused()) {
                    View contentRoot = getContentRoot(activity);
                    return moveFromRailToContent(session, contentRoot != null ? contentRoot : activity.getWindow().getDecorView());
                } else {
                    enterRail(session, activity);
                    return true;
                }
            }
            return true;
        }

        // BACK while inside the Left Rail returns cleanly to content instead of exiting
        if (code == KeyEvent.KEYCODE_BACK && session.rail != null && session.rail.isRailFocused()) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                View contentRoot = getContentRoot(activity);
                moveFromRailToContent(session, contentRoot != null ? contentRoot : activity.getWindow().getDecorView());
            }
            return true;
        }

        if (code != KeyEvent.KEYCODE_DPAD_UP
                && code != KeyEvent.KEYCODE_DPAD_DOWN
                && code != KeyEvent.KEYCODE_DPAD_LEFT
                && code != KeyEvent.KEYCODE_DPAD_RIGHT
                && code != KeyEvent.KEYCODE_DPAD_CENTER
                && code != KeyEvent.KEYCODE_ENTER) {
            return false;
        }

        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            if (event.getAction() == KeyEvent.ACTION_UP
                    && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)
                    && session.cwLongPressRunnable != null) {
                session.handler.removeCallbacks(session.cwLongPressRunnable);
                session.cwLongPressRunnable = null;
                if (!session.cwLongPressHandled) {
                    View cf = (session.currentViewTarget != null && session.currentViewTarget.isShown())
                            ? session.currentViewTarget
                            : activity.getCurrentFocus();
                    if (cf != null && cf.getId() == 0x7f0b01b7) {
                        cf.performClick();
                    }
                }
                session.cwLongPressHandled = false;
                return true;
            }
            if (session.rail != null && session.rail.isRailFocused()) {
                return false;
            }
            View cf = activity.getCurrentFocus();
            if ((cf instanceof android.webkit.WebView || cf instanceof EditText)
                    && session.currentComposeTarget == null) {
                return false;
            }
            return true;
        }

        if (code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER) {
            long nowMs = SystemClock.uptimeMillis();
            if (nowMs < session.scrollInFlightUntilMs) {
                return true;
            }
            if (event.getRepeatCount() > 0 && (nowMs - session.lastDpadEventMs) < DPAD_REPEAT_THROTTLE_MS) {
                return true;
            }
            session.lastDpadEventMs = nowMs;
            session.hasNavigated = true;
            if (session.pendingSnapRunnable != null) {
                session.handler.removeCallbacks(session.pendingSnapRunnable);
                session.pendingSnapRunnable = null;
            }
        }

        View decor = activity.getWindow().getDecorView();
        View contentRoot = getContentRoot(activity);
        if (contentRoot == null) {
            contentRoot = decor;
        }

        // 1. Left Navigation Rail handling
        if (session.rail != null && session.rail.isRailFocused()) {
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                return moveFromRailToContent(session, contentRoot);
            }
            return false;
        }

        View currentFocus = activity.getCurrentFocus();

        // 2. Keep natural navigation inside WebView / EditText (Login, Search input)
        if (currentFocus instanceof android.webkit.WebView && session.currentComposeTarget == null) {
            return false;
        }
        if (currentFocus instanceof EditText && session.currentComposeTarget == null) {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                    || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
                return false;
            }
        }

        // 3. Handle CENTER / ENTER activation
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            if (session.currentComposeTarget != null) {
                activateComposeTarget(activity, session.currentComposeTarget);
                return true;
            }
            View effectiveFocus = (session.currentViewTarget != null && session.currentViewTarget.isShown())
                    ? session.currentViewTarget
                    : currentFocus;
            if (effectiveFocus != null && isGoodFocusTarget(effectiveFocus, decor)) {
                if (effectiveFocus instanceof EditText) {
                    InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        imm.showSoftInput(effectiveFocus, 0);
                    }
                    return true;
                }
                if (effectiveFocus.getId() == 0x7f0b01b7) {
                    if (event.getRepeatCount() == 0) {
                        if (session.cwLongPressRunnable != null) {
                            session.handler.removeCallbacks(session.cwLongPressRunnable);
                        }
                        session.cwLongPressHandled = false;
                        final View cwCard = effectiveFocus;
                        final Session activeSession = session;
                        session.cwLongPressRunnable = new Runnable() {
                            @Override
                            public void run() {
                                activeSession.cwLongPressRunnable = null;
                                activeSession.cwLongPressHandled = true;
                                ViewParent p = cwCard.getParent();
                                if (p instanceof View) {
                                    View menuBtn = ((View) p).findViewById(0x7f0b01ba);
                                    if (menuBtn != null) {
                                        menuBtn.performClick();
                                        return;
                                    }
                                }
                                cwCard.performClick();
                            }
                        };
                        session.handler.postDelayed(session.cwLongPressRunnable, 450L);
                    }
                    return true;
                }
                effectiveFocus.performClick();
                return true;
            }
            return false;
        }

        // 4. Unified candidate collection across content AND top toolbar/chips (0x7f0b0040)
        List<Candidate> candidates = new ArrayList<>();
        collectCandidates(activity, decor, decor, candidates);

        Rect curRect = resolveCurrentRect(session, currentFocus, decor);
        if (curRect == null) {
            Candidate first = pickInitialCandidate(candidates);
            if (first != null) {
                applyCandidateFocus(session, decor, first);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_LEFT && session.rail != null) {
                return enterRail(session, activity);
            }
            return false;
        }

        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            session.preferredColumnX = -1;
        } else if (session.preferredColumnX < 0) {
            session.preferredColumnX = curRect.centerX();
        }

        View activeCurView = session.currentViewTarget != null ? session.currentViewTarget : currentFocus;
        Candidate next = findBestCandidate(
                curRect, code, candidates, activeCurView, session.currentComposeTarget, session.preferredColumnX, activity);
        if (code == KeyEvent.KEYCODE_DPAD_UP && next != null) {
            if (isPinnedHeaderCandidate(activity, next) && canScrollVerticallyUp(decor, curRect)) {
                if (tryScrollInDirection(session, decor, curRect, code)) {
                    return true;
                }
            }
        }
        if (next != null) {
            applyCandidateFocus(session, decor, next);
            ensureCandidateVisible(session, decor, next, code);
            return true;
        }

        // If already at the leftmost edge next to the rail, enter the rail directly
        if (code == KeyEvent.KEYCODE_DPAD_LEFT && session.rail != null) {
            float density = activity.getResources().getDisplayMetrics().density;
            if (curRect.left <= Math.round(90f * density)) {
                return enterRail(session, activity);
            }
        }

        // 5. No on-screen candidate in that direction: scroll ONLY if container can actually scroll in dir
        if (tryScrollInDirection(session, decor, curRect, code)) {
            return true;
        }

        // 6. On LEFT when at leftmost edge (cannot scroll further left) -> enter Left TV Rail!
        if (code == KeyEvent.KEYCODE_DPAD_LEFT && session.rail != null) {
            return enterRail(session, activity);
        }

        return true; // Swallow unroutable edge DPAD press cleanly
    }

    private static boolean isPinnedHeaderCandidate(Activity activity, Candidate c) {
        if (c == null) return false;
        if (c.view != null) {
            int id = c.view.getId();
            if (id == 0x7f0b04a9 || id == 0x7f0b0010 || id == 0x7f0b0053 || isInsideViewId(c.view, 0x7f0b0040)) {
                return true;
            }
        }
        if (c.composeNode != null) {
            float density = activity.getResources().getDisplayMetrics().density;
            if (c.bounds.top <= Math.round(115f * density)) {
                if (c.label == null || c.label.isEmpty()) {
                    c.label = extractComposeLabel(c.composeNode, 0);
                }
                String lbl = c.label.toLowerCase();
                if ("shows".equals(lbl) || "movies".equals(lbl) || "new & hot".equals(lbl)
                        || "categories".equals(lbl) || "placeholder".equals(lbl)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean enterRail(Session session, Activity activity) {
        if (session.rail == null) return false;
        if (session.currentComposeTarget != null) {
            session.savedRailComposeTarget = session.currentComposeTarget;
        }
        if (session.currentViewTarget != null && session.currentViewTarget.isShown()
                && !isInsideRail(session.currentViewTarget)) {
            session.lastContentFocus = session.currentViewTarget;
        } else {
            View cur = activity.getCurrentFocus();
            if (cur != null && cur.isShown() && !isInsideRail(cur) && !(cur instanceof aSX)) {
                session.lastContentFocus = cur;
            }
        }
        session.currentComposeTarget = null;
        session.currentViewTarget = null;
        session.overlay.clearTarget();
        return session.rail.focusRail();
    }

    private static boolean moveFromRailToContent(Session session, View contentRoot) {
        if (session.rail != null) {
            session.rail.collapseRail();
        }
        View decor = session.activity.getWindow().getDecorView();
        if (session.savedRailComposeTarget != null && session.savedRailComposeTarget.composeHost.isShown()) {
            Candidate restored = session.savedRailComposeTarget;
            session.savedRailComposeTarget = null;
            applyCandidateFocus(session, decor, restored);
            return true;
        }
        if (session.currentComposeTarget != null && session.currentComposeTarget.composeHost.isShown()) {
            session.currentComposeTarget.composeHost.setFocusable(true);
            session.currentComposeTarget.composeHost.requestFocus();
            refreshOverlay(session);
            return true;
        }
        if (session.lastContentFocus != null && session.lastContentFocus.isShown()
                && !isInsideRail(session.lastContentFocus)
                && isGoodFocusTarget(session.lastContentFocus, decor)) {
            Candidate restored = new Candidate();
            restored.view = session.lastContentFocus;
            restored.bounds.set(getScreenRect(session.lastContentFocus));
            restored.isTextInput = session.lastContentFocus instanceof EditText;
            restored.label = extractViewLabel(session.lastContentFocus);
            applyCandidateFocus(session, decor, restored);
            return true;
        }
        List<Candidate> candidates = new ArrayList<>();
        collectCandidates(session.activity, contentRoot, decor, candidates);
        if (candidates.isEmpty()) {
            collectCandidates(session.activity, decor, decor, candidates);
        }
        Candidate first = pickInitialCandidate(candidates);
        if (first != null) {
            applyCandidateFocus(session, decor, first);
            return true;
        }
        return false;
    }

    private static Rect resolveCurrentRect(Session session, View currentFocus, View decor) {
        if (session.currentComposeTarget != null && session.currentComposeTarget.composeHost.isShown()) {
            Rect fresh = getComposeNodeScreenRect(
                    session.currentComposeTarget.composeHost, session.currentComposeTarget.composeNode);
            if (fresh != null && !fresh.isEmpty()) {
                session.currentComposeTarget.bounds.set(fresh);
                return new Rect(fresh);
            }
            return new Rect(session.currentComposeTarget.bounds);
        }
        session.currentComposeTarget = null;
        if (session.currentViewTarget != null && session.currentViewTarget.isShown()
                && isGoodFocusTarget(session.currentViewTarget, decor)) {
            return getScreenRect(session.currentViewTarget);
        }
        session.currentViewTarget = null;
        if (currentFocus != null && currentFocus.isShown() && isGoodFocusTarget(currentFocus, decor)) {
            session.currentViewTarget = currentFocus;
            return getScreenRect(currentFocus);
        }
        return null;
    }

    private static void applyCandidateFocus(Session session, View decor, Candidate c) {
        if (c.composeHost != null && c.composeNode != null) {
            View oldFocus = session.activity.getCurrentFocus();
            if (oldFocus != null && oldFocus != c.composeHost && !(oldFocus instanceof aSX)) {
                oldFocus.clearFocus();
            }
            session.currentComposeTarget = c;
            session.currentViewTarget = null;
            if (c.isTextInput) {
                c.composeHost.setFocusable(true);
                if (!c.composeHost.hasFocus()) {
                    c.composeHost.requestFocus();
                }
                tryInvokeComposeRequestFocus(c.composeNode);
            }
            if (c.label == null || c.label.isEmpty()) {
                c.label = extractComposeLabel(c.composeNode, 0);
            }
            session.overlay.setTargetBounds(c.bounds, decor, c.label);
        } else if (c.view != null) {
            session.currentComposeTarget = null;
            session.currentViewTarget = c.view;
            session.lastContentFocus = c.view;
            if (c.view instanceof EditText) {
                c.view.setFocusable(true);
                c.view.requestFocus();
            }
            if (c.label == null || c.label.isEmpty()) {
                c.label = extractViewLabel(c.view);
            }
            session.overlay.setTargetBounds(c.bounds, decor, c.label);
        }
    }

    private static Rect getUnclippedBounds(Candidate c) {
        if (c.composeHost != null && c.composeNode != null) {
            try {
                aIc b = c.composeNode.b();
                if (b != null) {
                    int[] hostLoc = new int[2];
                    c.composeHost.getLocationOnScreen(hostLoc);
                    int l = hostLoc[0] + Math.round(b.c);
                    int t = hostLoc[1] + Math.round(b.b);
                    int r = hostLoc[0] + Math.round(b.d);
                    int bot = hostLoc[1] + Math.round(b.e);
                    if (r > l && bot > t) {
                        return new Rect(l, t, r, bot);
                    }
                }
            } catch (Throwable ignored) {}
        } else if (c.view != null) {
            int[] loc = new int[2];
            c.view.getLocationOnScreen(loc);
            if (c.view.getWidth() > 0 && c.view.getHeight() > 0) {
                return new Rect(loc[0], loc[1], loc[0] + c.view.getWidth(), loc[1] + c.view.getHeight());
            }
        }
        return new Rect(c.bounds);
    }

    private static void ensureCandidateVisible(
            final Session session, final View decor, final Candidate c, final int keyCode) {
        float density = session.activity.getResources().getDisplayMetrics().density;
        int sw = session.activity.getResources().getDisplayMetrics().widthPixels;
        int sh = session.activity.getResources().getDisplayMetrics().heightPixels;
        int railLeft = Math.round(72f * density);
        int rightSafe = sw - Math.round(32f * density);
        int topClear = Math.round(112f * density);
        int bottomSafe = sh - Math.round(48f * density);

        Rect fullBounds = getUnclippedBounds(c);
        int dx = 0;
        int dy = 0;
        boolean horizMove = (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT);
        boolean vertMove = (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN);

        if (horizMove || fullBounds.right > rightSafe || fullBounds.left < railLeft) {
            if (fullBounds.right > rightSafe && fullBounds.left > railLeft + 24) {
                dx = Math.min(fullBounds.right - rightSafe + Math.round(36f * density), fullBounds.left - railLeft);
            } else if (fullBounds.left < railLeft && fullBounds.right < rightSafe - 24) {
                dx = fullBounds.left - railLeft - Math.round(24f * density);
            }
        }

        if (vertMove) {
            if (fullBounds.bottom > bottomSafe && fullBounds.top > topClear) {
                int targetBottom = sh - Math.round(80f * density);
                dy = Math.min(fullBounds.bottom - targetBottom, fullBounds.top - topClear);
            } else if (fullBounds.top < topClear) {
                boolean canScrollUp = findEnclosingScrollableView(decor, c.bounds, false, -1) != null;
                if (!canScrollUp) {
                    ComposeScrollTarget vCst = findEnclosingComposeScroller(decor, c.bounds, false, -1);
                    canScrollUp = (vCst != null && vCst.canScrollNegative);
                }
                if (canScrollUp) {
                    int targetTop = Math.round(sh * 0.24f);
                    dy = fullBounds.top - targetTop;
                }
            }
        }

        if (dx == 0 && dy == 0) {
            return;
        }

        boolean scrolled = false;
        if (dx != 0) {
            int dir = dx > 0 ? 1 : -1;
            View sv = findEnclosingScrollableView(decor, c.bounds, true, dir);
            if (sv != null) {
                scrollViewBy(sv, dx, 0);
                scrolled = true;
            } else {
                ComposeScrollTarget cst = findEnclosingComposeScroller(decor, c.bounds, true, dir);
                if (cst != null) {
                    scrolled = scrollComposeTarget(cst, dx, 0);
                }
            }
        }
        if (dy != 0) {
            int dir = dy > 0 ? 1 : -1;
            View sv = findEnclosingScrollableView(decor, c.bounds, false, dir);
            if (sv != null) {
                scrollViewBy(sv, 0, dy);
                scrolled = true;
            } else {
                ComposeScrollTarget cst = findEnclosingComposeScroller(decor, c.bounds, false, dir);
                if (cst != null) {
                    scrolled = scrollComposeTarget(cst, 0, dy);
                }
            }
        }
        if (scrolled) {
            Runnable syncOverlay = new Runnable() {
                @Override
                public void run() {
                    if (!session.activity.isFinishing() && !session.activity.isDestroyed()) {
                        refreshOverlay(session);
                    }
                }
            };
            session.handler.postDelayed(syncOverlay, 90L);
        }
    }

    private static void refreshOverlay(Session session) {
        View decor = session.activity.getWindow().getDecorView();
        if (session.currentComposeTarget != null) {
            if (session.currentComposeTarget.composeHost.isShown()) {
                Rect updated = getComposeNodeScreenRect(
                        session.currentComposeTarget.composeHost,
                        session.currentComposeTarget.composeNode);
                if (updated != null && !updated.isEmpty()) {
                    session.currentComposeTarget.bounds.set(updated);
                    session.overlay.setTargetBounds(updated, decor, session.currentComposeTarget.label);
                }
                return;
            }
            session.currentComposeTarget = null;
        }
        View f = session.currentViewTarget;
        if (f == null || !f.isShown()) {
            f = session.activity.getCurrentFocus();
        }
        if (f != null && f.isShown() && !isInsideRail(f) && !(f instanceof aSX)) {
            session.overlay.setTargetBounds(getScreenRect(f), decor, extractViewLabel(f));
        } else if (f != null && isInsideRail(f)) {
            session.overlay.clearTarget();
        }
    }

    private static void activateComposeTarget(Activity activity, Candidate c) {
        try {
            aXG cfg = c.composeNode.e();
            if (cfg != null) {
                Object onClick = aXE.e(cfg, aXI.n);
                if (onClick instanceof aXk) {
                    Object fn = ((aXk) onClick).b;
                    if (fn instanceof o.qtD) {
                        Object res = ((o.qtD) fn).c();
                        if (Boolean.TRUE.equals(res)) {
                            if (c.isTextInput) showIme(activity, c.composeHost);
                            return;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}

        int[] hostLoc = new int[2];
        c.composeHost.getLocationOnScreen(hostLoc);
        float lx = c.bounds.centerX() - hostLoc[0];
        float ly = c.bounds.centerY() - hostLoc[1];
        long now = SystemClock.uptimeMillis();

        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, lx, ly, 0);
        down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        MotionEvent up = MotionEvent.obtain(now, now + 15L, MotionEvent.ACTION_UP, lx, ly, 0);
        up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        c.composeHost.dispatchTouchEvent(down);
        c.composeHost.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();

        if (c.isTextInput) {
            showIme(activity, c.composeHost);
        }
    }

    private static void showIme(Activity activity, View v) {
        InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(v, 0);
        }
    }

    private static void tryInvokeComposeRequestFocus(aXL node) {
        try {
            aXG cfg = node.e();
            if (cfg == null) return;
            Object reqFocus = aXE.e(cfg, aXI.w);
            if (reqFocus instanceof aXk) {
                Object fn = ((aXk) reqFocus).b;
                if (fn instanceof o.qtD) {
                    ((o.qtD) fn).c();
                }
            }
        } catch (Throwable ignored) {}
    }

    private static Candidate findBestCandidate(
            Rect cur,
            int keyCode,
            List<Candidate> candidates,
            View curView,
            Candidate curCompose,
            int preferredColumnX,
            Activity activity) {
        int curCx = cur.centerX();
        int curCy = cur.centerY();
        float density = activity.getResources().getDisplayMetrics().density;
        int topHeaderBoundary = Math.round(135f * density);
        boolean inTopHeader = curCy < topHeaderBoundary;

        Candidate best = null;
        double bestScore = Double.MAX_VALUE;
        boolean horizontal = (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT);

        // Pass 1: Strict row/column alignment; Pass 2 (for UP/DOWN only): nearest adjacent band
        int maxPass = horizontal ? 1 : 2;
        for (int pass = 0; pass < maxPass && best == null; pass++) {
            for (Candidate c : candidates) {
                if (curView != null && c.view == curView && curCompose == null) continue;
                if (curCompose != null && (c.composeNode == curCompose.composeNode
                        || isSameComposeRect(c.bounds, curCompose.bounds))) continue;

                Rect r = c.bounds;
                if (r.isEmpty()) continue;

                int rCx = r.centerX();
                int rCy = r.centerY();

                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (rCx >= curCx - 4) continue;
                    int vOverlap = Math.min(r.bottom, cur.bottom) - Math.max(r.top, cur.top);
                    int dy = Math.abs(rCy - curCy);
                    if (inTopHeader) {
                        if (rCy >= topHeaderBoundary || dy > Math.round(48f * density)) continue;
                    } else if (vOverlap < Math.min(r.height(), cur.height()) / 3) {
                        continue; // Stay strictly on same row!
                    }
                    int gap = Math.max(0, cur.left - r.right);
                    if (!inTopHeader && cur.width() > 0 && gap > Math.round(cur.width() * 1.2f)) {
                        continue; // Middle card is still loading semantics; scroll instead of leaping
                    }
                    double score = gap + dy * 4.5 + (curCx - rCx) * 0.25;
                    if (score < bestScore) {
                        bestScore = score;
                        best = c;
                    }
                } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (rCx <= curCx + 4) continue;
                    int vOverlap = Math.min(r.bottom, cur.bottom) - Math.max(r.top, cur.top);
                    int dy = Math.abs(rCy - curCy);
                    if (inTopHeader) {
                        if (rCy >= topHeaderBoundary || dy > Math.round(48f * density)) continue;
                    } else if (vOverlap < Math.min(r.height(), cur.height()) / 3) {
                        continue; // Stay strictly on same row!
                    }
                    int gap = Math.max(0, r.left - cur.right);
                    if (!inTopHeader && cur.width() > 0 && gap > Math.round(cur.width() * 1.2f)) {
                        continue; // Middle card is still loading semantics; scroll instead of leaping
                    }
                    double score = gap + dy * 4.5 + (rCx - curCx) * 0.25;
                    if (score < bestScore) {
                        bestScore = score;
                        best = c;
                    }
                } else if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    if (rCy >= curCy - 6 || r.bottom > cur.bottom - 4) continue;
                    int vGap = Math.max(0, cur.top - r.bottom);
                    int targetX = preferredColumnX >= 0 ? preferredColumnX : curCx;
                    int hOverlap = Math.min(r.right, cur.right) - Math.max(r.left, cur.left);
                    if (pass == 0 && hOverlap < -cur.width() && Math.abs(rCx - targetX) > cur.width() * 2.2) {
                        continue;
                    }
                    if (pass == 1 && !inTopHeader && Math.abs(rCx - targetX) > Math.max(cur.width() * 3.5, 500)) {
                        continue;
                    }
                    int dx = hOverlap > 0 ? Math.abs(rCx - targetX) / 4 : Math.abs(rCx - targetX);
                    double score = vGap * 14.0 + (curCy - rCy) * 2.2 + dx * (pass == 0 ? 0.55 : 1.6);
                    if (score < bestScore) {
                        bestScore = score;
                        best = c;
                    }
                } else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (rCy <= curCy + 6 || r.top < cur.top + 4) continue;
                    int vGap = Math.max(0, r.top - cur.bottom);
                    int targetX = preferredColumnX >= 0 ? preferredColumnX : curCx;
                    int hOverlap = Math.min(r.right, cur.right) - Math.max(r.left, cur.left);
                    if (pass == 0 && hOverlap < -cur.width() && Math.abs(rCx - targetX) > cur.width() * 2.2) {
                        continue;
                    }
                    if (pass == 1 && !inTopHeader && Math.abs(rCx - targetX) > Math.max(cur.width() * 3.5, 500)) {
                        continue;
                    }
                    int dx = hOverlap > 0 ? Math.abs(rCx - targetX) / 4 : Math.abs(rCx - targetX);
                    double score = vGap * 14.0 + (rCy - curCy) * 2.2 + dx * (pass == 0 ? 0.55 : 1.6);
                    if (score < bestScore) {
                        bestScore = score;
                        best = c;
                    }
                }
            }
        }
        return best;
    }

    private static boolean isSameComposeRect(Rect a, Rect b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) return false;
        return Math.abs(a.left - b.left) <= 6 && Math.abs(a.top - b.top) <= 6
                && Math.abs(a.right - b.right) <= 6 && Math.abs(a.bottom - b.bottom) <= 6;
    }

    private static Candidate pickInitialCandidate(List<Candidate> candidates) {
        Candidate best = null;
        int bestMetric = Integer.MAX_VALUE;
        for (Candidate c : candidates) {
            int metric = c.bounds.top * 2 + c.bounds.left;
            if (metric < bestMetric) {
                bestMetric = metric;
                best = c;
            }
        }
        return best;
    }

    private static boolean canScrollVerticallyUp(View decor, Rect curRect) {
        if (findEnclosingScrollableView(decor, curRect, false, -1) != null) {
            return true;
        }
        return findEnclosingComposeScroller(decor, curRect, false, -1) != null;
    }

    private static boolean tryScrollInDirection(final Session session, final View decor,
                                                final Rect curRect, final int keyCode) {
        final int dir = (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) ? 1 : -1;
        final boolean horiz = (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT);

        // 1. Native Android scrollable containers (RecyclerView, ScrollView, HorizontalScrollView)
        View scrollableView = findEnclosingScrollableView(decor, curRect, horiz, dir);
        if (scrollableView != null) {
            int step = horiz
                    ? Math.min(280, Math.max(180, Math.round(curRect.width() * 1.1f)))
                    : Math.min(280, Math.max(180, Math.round(curRect.height() * 1.1f)));
            int delta = step * dir;
            if (horiz) {
                scrollViewBy(scrollableView, delta, 0);
                schedulePostScrollSnap(session, decor, curRect, keyCode, delta, 0, scrollableView, 0);
            } else {
                scrollViewBy(scrollableView, 0, delta);
                schedulePostScrollSnap(session, decor, curRect, keyCode, 0, delta, scrollableView, 0);
            }
            return true;
        }

        // 2. Compose scrollable nodes — ONLY if ScrollAxisRange allows movement in `dir`!
        ComposeScrollTarget cst = findEnclosingComposeScroller(decor, curRect, horiz, dir);
        if (cst != null) {
            float step = horiz
                    ? Math.min(280f, Math.max(180f, curRect.width() * 1.1f))
                    : Math.min(280f, Math.max(180f, curRect.height() * 1.1f));
            float delta = step * dir;
            int sdx = horiz ? Math.round(delta) : 0;
            int sdy = horiz ? 0 : Math.round(delta);
            if (scrollComposeTarget(cst, horiz ? delta : 0f, horiz ? 0f : delta)) {
                session.scrollInFlightUntilMs = SystemClock.uptimeMillis() + 45L;
                schedulePostScrollSnap(session, decor, curRect, keyCode, sdx, sdy, null, 0);
                return true;
            }
        }
        return false;
    }

    private static boolean scrollComposeTarget(ComposeScrollTarget cst, float dx, float dy) {
        try {
            aXG cfg = cst.node.e();
            if (cfg != null) {
                Object sbObj = aXE.e(cfg, aXI.v);
                if (sbObj instanceof aXk) {
                    Object fn = ((aXk) sbObj).b;
                    if (fn instanceof Function2) {
                        Object res = ((Function2) fn).a(Float.valueOf(dx), Float.valueOf(dy));
                        if (Boolean.TRUE.equals(res)) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}

        // Fallback: touch drag with proper SOURCE_TOUCHSCREEN
        dispatchComposeGentleDrag(cst.host, cst.bounds, Math.abs(dx) > Math.abs(dy), dx != 0 ? dx : dy);
        return true;
    }

    private static boolean isRecyclerViewScrolling(View v) {
        if (v == null) return false;
        try {
            if (rvClass != null && rvClass.isInstance(v)) {
                int state = ((Number) rvClass.getMethod("getScrollState").invoke(v)).intValue();
                return state != 0;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static void schedulePostScrollSnap(final Session session, final View decor,
                                               final Rect prevRect, final int keyCode,
                                               final int scrollDx, final int scrollDy,
                                               final View scrollView, final int retry) {
        if (session.pendingSnapRunnable != null) {
            session.handler.removeCallbacks(session.pendingSnapRunnable);
        }
        Runnable snap = new Runnable() {
            @Override
            public void run() {
                session.pendingSnapRunnable = null;
                if (session.activity.isFinishing() || session.activity.isDestroyed()) return;
                if (scrollView != null && retry < 6 && isRecyclerViewScrolling(scrollView)) {
                    schedulePostScrollSnap(session, decor, prevRect, keyCode, scrollDx, scrollDy, scrollView, retry + 1);
                    return;
                }
                List<Candidate> after = new ArrayList<>();
                collectCandidates(session.activity, decor, decor, after);
                Rect adjustedPrev = new Rect(prevRect);
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    adjustedPrev.offset(0, -scrollDy);
                } else if (scrollDx > 0 || prevRect.left > Math.round(90f * session.activity.getResources().getDisplayMetrics().density)) {
                    adjustedPrev.offset(-scrollDx, 0);
                }
                View activeCurView = session.currentViewTarget != null ? session.currentViewTarget : session.activity.getCurrentFocus();
                Candidate next = findBestCandidate(
                        adjustedPrev, keyCode, after, activeCurView,
                        session.currentComposeTarget, session.preferredColumnX, session.activity);
                if (next != null) {
                    applyCandidateFocus(session, decor, next);
                    ensureCandidateVisible(session, decor, next, keyCode);
                } else {
                    refreshOverlay(session);
                }
            }
        };
        session.pendingSnapRunnable = snap;
        session.handler.postDelayed(snap, retry == 0 ? 60L : 40L);
    }

    private static void dispatchComposeGentleDrag(final aSX host, Rect bounds, boolean horiz, float signedDist) {
        int[] hostLoc = new int[2];
        host.getLocationOnScreen(hostLoc);
        final float startX = bounds.centerX() - hostLoc[0];
        final float startY = bounds.centerY() - hostLoc[1];
        final float dx = horiz ? -signedDist : 0f;
        final float dy = horiz ? 0f : -signedDist;

        final long t0 = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, startX, startY, 0);
        down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        host.dispatchTouchEvent(down);
        down.recycle();

        final int steps = 2;
        for (int i = 1; i <= steps; i++) {
            final int step = i;
            MAIN_HANDLER.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!host.isShown()) return;
                    float frac = (float) step / (float) steps;
                    long now = SystemClock.uptimeMillis();
                    MotionEvent move = MotionEvent.obtain(t0, now, MotionEvent.ACTION_MOVE,
                            startX + dx * frac, startY + dy * frac, 0);
                    move.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                    host.dispatchTouchEvent(move);
                    move.recycle();
                    if (step == steps) {
                        MotionEvent up = MotionEvent.obtain(t0, now + 4L, MotionEvent.ACTION_UP,
                                startX + dx, startY + dy, 0);
                        up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                        host.dispatchTouchEvent(up);
                        up.recycle();
                    }
                }
            }, i * 12L);
        }
    }

    private static View findEnclosingScrollableView(View root, Rect curRect, boolean horiz, int dir) {
        if (root == null || !root.isShown() || isSkippedRoot(root)) return null;
        View best = null;
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View hit = findEnclosingScrollableView(vg.getChildAt(i), curRect, horiz, dir);
                if (hit != null) {
                    best = hit;
                }
            }
        }
        if (best != null) return best;

        if (root instanceof aSX) return null; // Compose handled via Semantics scrollers
        Rect r = getScreenRect(root);
        if (!Rect.intersects(r, curRect) && !r.contains(curRect.centerX(), curRect.centerY())) {
            return null;
        }
        if (horiz && root.canScrollHorizontally(dir)) {
            return root;
        }
        if (!horiz && root.canScrollVertically(dir)) {
            return root;
        }
        return null;
    }

    private static void scrollViewBy(View v, int dx, int dy) {
        try {
            if (rvClass == null) {
                rvClass = Class.forName("androidx.recyclerview.widget.RecyclerView");
                rvSmoothScrollMethod = rvClass.getMethod("smoothScrollBy", int.class, int.class);
            }
            if (rvClass.isInstance(v)) {
                rvSmoothScrollMethod.invoke(v, dx, dy);
                return;
            }
        } catch (Throwable ignored) {}
        if (v instanceof ScrollView) {
            ((ScrollView) v).smoothScrollBy(dx, dy);
        } else if (v instanceof HorizontalScrollView) {
            ((HorizontalScrollView) v).smoothScrollBy(dx, dy);
        } else {
            v.scrollBy(dx, dy);
        }
    }

    private static ComposeScrollTarget findEnclosingComposeScroller(
            View root, Rect curRect, boolean horiz, int dir) {
        List<ComposeScrollTarget> list = new ArrayList<>();
        collectComposeScrollers(root, curRect, horiz, list);
        ComposeScrollTarget best = null;
        int bestArea = Integer.MAX_VALUE;
        for (ComposeScrollTarget t : list) {
            boolean allowed = (dir < 0 && t.canScrollNegative) || (dir > 0 && t.canScrollPositive);
            if (!allowed) continue;
            int area = t.bounds.width() * t.bounds.height();
            if (area < bestArea) {
                bestArea = area;
                best = t;
            }
        }
        return best;
    }

    private static void collectComposeScrollers(View v, Rect curRect, boolean horiz, List<ComposeScrollTarget> out) {
        if (v == null || !v.isShown() || isSkippedRoot(v)) return;
        if (v instanceof aSX) {
            aSX host = (aSX) v;
            try {
                aXQ owner = host.ah;
                if (owner != null) {
                    collectComposeScrollersRec(host, owner.d(), curRect, horiz, out, 0);
                }
            } catch (Throwable ignored) {}
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                collectComposeScrollers(vg.getChildAt(i), curRect, horiz, out);
            }
        }
    }

    private static void collectComposeScrollersRec(
            aSX host, aXL node, Rect curRect, boolean horiz, List<ComposeScrollTarget> out, int depth) {
        if (node == null || depth > 40) return;
        try {
            aXG cfg = node.e();
            if (cfg != null) {
                Object hObj = aXE.e(cfg, aXU.n);
                Object vObj = aXE.e(cfg, aXU.S);
                Object targetObj = horiz ? hObj : vObj;
                if (targetObj instanceof aXC) {
                    aXC range = (aXC) targetObj;
                    boolean canNeg = true;
                    boolean canPos = true;
                    try {
                        float curVal = ((Number) range.e.c()).floatValue();
                        float maxVal = ((Number) range.d.c()).floatValue();
                        canNeg = curVal > 2.0f;
                        canPos = maxVal > 2.0f && curVal < maxVal - 2.0f;
                    } catch (Throwable ignored) {}

                    Rect r = getComposeNodeScreenRect(host, node);
                    if (r != null && !r.isEmpty() && r.contains(curRect.centerX(), curRect.centerY())) {
                        out.add(new ComposeScrollTarget(
                                host, node, r, hObj != null, vObj != null, canNeg, canPos));
                    }
                }
            }
            List children = node.d(false, false);
            if (children != null) {
                for (Object ch : children) {
                    if (ch instanceof aXL) {
                        collectComposeScrollersRec(host, (aXL) ch, curRect, horiz, out, depth + 1);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void collectCandidates(Activity activity, View v, View decor, List<Candidate> out) {
        if (v == null || !v.isShown() || v.getWidth() <= 0 || v.getHeight() <= 0 || isSkippedRoot(v)) {
            return;
        }
        if (v instanceof aSX) {
            collectComposeCandidates(activity, (aSX) v, out);
        } else if (isGoodFocusTarget(v, decor)) {
            Rect r = getScreenRect(v);
            if (!r.isEmpty() && !isFullScreenBackdrop(activity, r)) {
                Candidate c = new Candidate();
                c.view = v;
                c.bounds.set(r);
                c.isTextInput = v instanceof EditText;
                out.add(c);
            }
        }

        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                collectCandidates(activity, vg.getChildAt(i), decor, out);
            }
        }
    }

    private static void collectComposeCandidates(Activity activity, aSX host, List<Candidate> out) {
        try {
            aXQ owner = host.ah;
            if (owner == null) return;
            aXL root = owner.d();
            android.util.DisplayMetrics dm = activity.getResources().getDisplayMetrics();
            collectComposeNodesRec(activity, host, root, out, 0, dm.widthPixels, dm.heightPixels);
        } catch (Throwable ignored) {}
    }

    private static void collectComposeNodesRec(
            Activity activity, aSX host, aXL node, List<Candidate> out, int depth, int sw, int sh) {
        if (node == null || depth > 45 || out.size() > 260) return;
        try {
            aXG cfg = node.e();
            boolean disabled = cfg != null && aXE.e(cfg, aXU.h) != null;
            if (!disabled && cfg != null) {
                boolean clickable = aXE.e(cfg, aXI.n) != null;
                boolean editable = aXE.e(cfg, aXU.f) != null;
                if (clickable || editable) {
                    Rect r = getComposeNodeScreenRect(host, node);
                    if (r != null && r.width() > 8 && r.height() > 8 && !isFullScreenBackdrop(activity, r)) {
                        boolean isHeroWrapper = r.width() > sw * 0.68f && r.height() > sh * 0.45f
                                && hasClickableDescendant(node, 0);
                        boolean isLogoNode = !hasClickableDescendant(node, 0)
                                && isNetflixLogoText(extractComposeLabel(node, 0));
                        if (!isHeroWrapper && !isLogoNode) {
                            Candidate c = new Candidate();
                            c.composeHost = host;
                            c.composeNode = node;
                            c.bounds.set(r);
                            c.isTextInput = editable;
                            out.add(c);
                        }
                    }
                }
            }
            List children = node.d(false, false);
            if (children != null) {
                for (Object ch : children) {
                    if (ch instanceof aXL) {
                        collectComposeNodesRec(activity, host, (aXL) ch, out, depth + 1, sw, sh);
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static boolean hasClickableDescendant(aXL node, int depth) {
        if (node == null || depth > 8) return false;
        try {
            List children = node.d(false, false);
            if (children != null) {
                for (Object ch : children) {
                    if (ch instanceof aXL) {
                        aXL child = (aXL) ch;
                        aXG cfg = child.e();
                        if (cfg != null && aXE.e(cfg, aXI.n) != null) {
                            return true;
                        }
                        if (hasClickableDescendant(child, depth + 1)) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static String extractComposeLabel(aXL node, int depth) {
        if (node == null || depth > 3) return "";
        try {
            aXG cfg = node.e();
            if (cfg != null) {
                Object cdObj = aXE.e(cfg, aXU.d);
                if (cdObj instanceof List && !((List) cdObj).isEmpty()) {
                    Object first = ((List) cdObj).get(0);
                    if (first != null && !first.toString().isEmpty()) {
                        return first.toString();
                    }
                }
                Object txtObj = aXE.e(cfg, aXU.K);
                if (txtObj instanceof List && !((List) txtObj).isEmpty()) {
                    Object first = ((List) txtObj).get(0);
                    if (first != null && !first.toString().isEmpty()) {
                        return first.toString();
                    }
                }
            }
            List children = node.d(false, false);
            if (children != null) {
                for (Object ch : children) {
                    if (ch instanceof aXL) {
                        String sub = extractComposeLabel((aXL) ch, depth + 1);
                        if (!sub.isEmpty()) return sub;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return "";
    }

    private static String extractViewLabel(View v) {
        if (v == null) return "";
        CharSequence cd = v.getContentDescription();
        if (cd != null && cd.length() > 0) return cd.toString();
        if (v instanceof TextView) {
            CharSequence t = ((TextView) v).getText();
            if (t != null && t.length() > 0) return t.toString();
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                String sub = extractViewLabel(vg.getChildAt(i));
                if (!sub.isEmpty()) return sub;
            }
        }
        return "";
    }

    private static Rect getComposeNodeScreenRect(aSX host, aXL node) {
        aIc b = node.b();
        if (b == null) return null;
        int[] hostLoc = new int[2];
        host.getLocationOnScreen(hostLoc);
        int l = hostLoc[0] + Math.round(b.c);
        int t = hostLoc[1] + Math.round(b.b);
        int r = hostLoc[0] + Math.round(b.d);
        int bot = hostLoc[1] + Math.round(b.e);
        if (r <= l || bot <= t) return null;
        Rect screen = new Rect(l, t, r, bot);
        Rect hostVis = new Rect();
        if (!host.getGlobalVisibleRect(hostVis) || !screen.intersect(hostVis)) {
            return null;
        }
        return screen;
    }

    private static void ensureInitialFocusIfLost(Session session, View decor) {
        if (session.rail != null && session.rail.isRailFocused()) return;
        if (session.currentComposeTarget != null && session.currentComposeTarget.composeHost.isShown()) return;
        View f = session.activity.getCurrentFocus();
        if (f != null && f.getId() == 0x7f0b04a9 && !session.hasNavigated
                && session.activity.findViewById(0x7f0b05d9) != null) {
            f = null;
        }
        if (f != null && f.isShown() && !isInsideRail(f) && !(f instanceof aSX) && isGoodFocusTarget(f, decor)) {
            return;
        }
        if (session.hasNavigated && session.activity.findViewById(0x7f0b01f0) == null) {
            return;
        }
        // On Home (lolomo_scrollable_column), do not hijack focus during scroll/recycle unless nothing has focus at all
        if (f instanceof aSX && (SystemClock.uptimeMillis() - session.lastDpadEventMs) < 3000L) {
            return;
        }
        List<Candidate> candidates = new ArrayList<>();
        collectCandidates(session.activity, decor, decor, candidates);
        if (candidates.isEmpty()) return;
        Candidate preferred = null;
        for (Candidate c : candidates) {
            if (c.view != null && c.view.getId() == 0x7f0b05d9) {
                preferred = c;
                break;
            }
        }
        if (preferred == null) {
            preferred = pickInitialCandidate(candidates);
        }
        if (preferred != null) {
            applyCandidateFocus(session, decor, preferred);
        }
    }

    private static void patchViewFocusability(View v) {
        if (v == null || !v.isShown() || isSkippedRoot(v)) {
            return;
        }
        if (v instanceof aSX) {
            ViewGroup vg = (ViewGroup) v;
            vg.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            for (int i = 0; i < vg.getChildCount(); i++) {
                patchViewFocusability(vg.getChildAt(i));
            }
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            vg.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            if (isBlockedDetailsTarget(vg)) {
                if (vg.isFocusable()) {
                    vg.setFocusable(false);
                }
            } else if (vg.isClickable() && vg.hasOnClickListeners() && vg.getWidth() > 0 && vg.getHeight() > 0) {
                if (!vg.isFocusable()) {
                    vg.setFocusable(true);
                }
            } else {
                if (vg.isFocusable()) {
                    vg.setFocusable(false);
                }
            }
            for (int i = 0; i < vg.getChildCount(); i++) {
                patchViewFocusability(vg.getChildAt(i));
            }
        } else if (isBlockedDetailsTarget(v)) {
            if (v.isFocusable()) {
                v.setFocusable(false);
            }
        } else if (v.isClickable() && v.hasOnClickListeners() && v.getWidth() > 0 && v.getHeight() > 0) {
            if (!v.isFocusable()) {
                v.setFocusable(true);
            }
        }
    }

    private static boolean isInsideViewId(View v, int targetId) {
        View cur = v;
        while (cur != null) {
            if (cur.getId() == targetId) return true;
            ViewParent p = cur.getParent();
            cur = (p instanceof View) ? (View) p : null;
        }
        return false;
    }

    private static boolean isNetflixLogoText(CharSequence raw) {
        if (raw == null) return false;
        String s = raw.toString().trim().toLowerCase(java.util.Locale.ROOT);
        if (s.isEmpty()) return false;
        return "netflix".equals(s)
                || "netflix logo".equals(s)
                || s.startsWith("please wait while we start the netflix");
    }

    private static boolean isBlockedDetailsTarget(View v) {
        int id = v.getId();
        if (id == 0x7f0b0776
                || id == 0x7f0b0242
                || id == 0x7f0b0404
                || id == 0x7f0b080f
                || id == 0x7f0b0249
                || id == 0x7f0b01b5
                || id == 0x7f0b01ba
                || id == 0x7f0b0140
                || id == 0x7f0b03d9
                || id == 0x7f0b045f
                || id == 0x7f0b0706
                || id == 0x7f0b0708
                || id == 0x7f0b0709) {
            return true;
        }
        if (v instanceof android.widget.VideoView) {
            return true;
        }
        if (isNetflixLogoText(v.getContentDescription())) {
            return true;
        }
        if (v instanceof TextView
                && !(v instanceof android.widget.Button)
                && !(v instanceof EditText)) {
            return isInsideViewId(v, 0x7f0b01f0);
        }
        return false;
    }

    private static boolean isGoodFocusTarget(View v, View decor) {
        if (!v.isShown() || v.getWidth() <= 8 || v.getHeight() <= 8) return false;
        if (v == decor || isSkippedRoot(v) || isInsideRail(v)) return false;
        Rect vis = new Rect();
        if (!v.getGlobalVisibleRect(vis) || vis.width() <= 8 || vis.height() <= 8) return false;
        int id = v.getId();
        if (id == ID_CONTENT_CONTAINER || id == 0x7f0b0190 || id == 0x7f0b034a || id == 0x7f0b05f4 || id == 0x7f0b0714) {
            return false;
        }
        if (isBlockedDetailsTarget(v)) return false;
        if (v instanceof EditText) return true;
        if (v.isClickable() && v.hasOnClickListeners()) return true;
        return v.isFocusable() && !(v instanceof ViewGroup);
    }

    private static boolean isFullScreenBackdrop(Activity activity, Rect r) {
        int sw = activity.getResources().getDisplayMetrics().widthPixels;
        int sh = activity.getResources().getDisplayMetrics().heightPixels;
        return r.width() > sw * 0.88f && r.height() > sh * 0.80f;
    }

    private static Rect getScreenRect(View v) {
        Rect vis = new Rect();
        if (v.getGlobalVisibleRect(vis) && !vis.isEmpty()) {
            return vis;
        }
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        return new Rect(loc[0], loc[1], loc[0] + v.getWidth(), loc[1] + v.getHeight());
    }

    private static View getContentRoot(Activity activity) {
        View v = activity.findViewById(ID_CONTENT_CONTAINER);
        return v != null ? v : activity.findViewById(android.R.id.content);
    }

    private static boolean isSkippedRoot(View v) {
        if (v == null) return true;
        if (v instanceof TvFocusOverlayView) return true;
        if (v.getId() == ID_BOTTOM_TABS) return true;
        Object tag = v.getTag();
        return TvNavRailController.RAIL_TAG.equals(tag) || TvNavRailController.SCRIM_TAG.equals(tag);
    }

    private static boolean isInsideRail(View v) {
        if (v == null) return false;
        if (TvNavRailController.RAIL_TAG.equals(v.getTag())) {
            return true;
        }
        ViewParent p = v.getParent();
        while (p instanceof View) {
            if (TvNavRailController.RAIL_TAG.equals(((View) p).getTag())) {
                return true;
            }
            p = p.getParent();
        }
        return false;
    }

    public static void logKillBlocked() {
        Log.e("TvPatch", "Blocked AppProcessUtils.killProcess on thread " + Thread.currentThread().getName(),
                new Throwable("killProcess caller"));
    }

    public static void logBgStatus(Object status) {
        Log.e("TvPatch", "NetflixService bg Status: " + String.valueOf(status));
    }

    private static boolean sNativeLoaded = false;

    public static Context applyTvDensity(Context base) {
        if (base == null) return null;
        try {
            android.content.res.Resources res = base.getResources();
            android.util.DisplayMetrics dm = res.getDisplayMetrics();
            if (dm.densityDpi <= 180 && Math.max(dm.widthPixels, dm.heightPixels) >= 1200) {
                android.content.res.Configuration cfg = new android.content.res.Configuration(res.getConfiguration());
                cfg.densityDpi = 240;
                return base.createConfigurationContext(cfg);
            }
        } catch (Throwable ignored) {}
        return base;
    }

    public static void initNative() {
        if (sNativeLoaded) return;
        sNativeLoaded = true;
        try {
            System.loadLibrary("tvpatch");
            Log.i("TvPatch", "libtvpatch.so loaded OK");
        } catch (Throwable t) {
            Log.e("TvPatch", "libtvpatch.so load failed", t);
        }
    }
}
