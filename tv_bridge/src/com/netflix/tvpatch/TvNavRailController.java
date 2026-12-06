package com.netflix.tvpatch;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.netflix.android.widgetry.widget.tabs.BottomTab;
import java.util.ArrayList;
import java.util.List;
import o.hAz;
import o.i;
import o.lcZ;

public final class TvNavRailController {
    public static final String RAIL_TAG = "tv_nav_rail_view";
    public static final String SCRIM_TAG = "tv_nav_rail_scrim";

    private static final int ID_ROOT_COORDINATOR = 0x7f0b0190;
    private static final int ID_CONTENT_CONTAINER = 0x7f0b07b7;
    private static final int ID_TOP_TOOLBAR_CONTAINER = 0x7f0b0040;
    private static final int ID_BOTTOM_SCRIM = 0x7f0b0054;
    private static final int ID_BOTTOM_TABS = 0x7f0b0055;
    private static final int ID_DOWNLOADS_BTN = 0x7f0b0010;
    private static final int ID_NAVIGATE_UP = 0x7f0b04a9;

    private final hAz activity;
    private final LinearLayout railLayout;
    private final View scrimView;
    private final TextView brandHeader;
    private final List<TextView> itemViews = new ArrayList<>();
    private final List<String> itemLabels = new ArrayList<>();
    private final int collapsedWidthPx;
    private final int expandedWidthPx;
    private TextView activeItemView;
    private boolean railOpen = false;

    private TvNavRailController(
            hAz activity,
            LinearLayout railLayout,
            View scrimView,
            TextView brandHeader,
            int collapsedPx,
            int expandedPx) {
        this.activity = activity;
        this.railLayout = railLayout;
        this.scrimView = scrimView;
        this.brandHeader = brandHeader;
        this.collapsedWidthPx = collapsedPx;
        this.expandedWidthPx = expandedPx;
    }

    public static TvNavRailController attach(Activity rawActivity) {
        if (!(rawActivity instanceof hAz)) {
            return null;
        }
        final hAz act = (hAz) rawActivity;
        lcZ bottomBar = act.bg;
        if (bottomBar == null) {
            return null;
        }

        // Hide mobile bottom navigation bar & scrim
        try {
            bottomBar.hide$1(false);
            if (bottomBar instanceof View) {
                View bv = (View) bottomBar;
                bv.setVisibility(View.GONE);
                ViewGroup.LayoutParams blp = bv.getLayoutParams();
                if (blp != null) {
                    blp.height = 0;
                    bv.setLayoutParams(blp);
                }
            }
        } catch (Throwable ignored) {}

        View scrim = act.findViewById(ID_BOTTOM_SCRIM);
        if (scrim != null) {
            scrim.setVisibility(View.GONE);
        }
        View btView = act.findViewById(ID_BOTTOM_TABS);
        if (btView != null) {
            btView.setVisibility(View.GONE);
        }

        View rootView = act.findViewById(ID_ROOT_COORDINATOR);
        View contentView = act.findViewById(ID_CONTENT_CONTAINER);
        if (!(rootView instanceof ViewGroup) || contentView == null) {
            return null;
        }
        ViewGroup root = (ViewGroup) rootView;
        View existing = root.findViewWithTag(RAIL_TAG);
        if (existing != null) {
            return null;
        }

        float density = act.getResources().getDisplayMetrics().density;
        boolean scaledTv = density >= 1.45f;
        int collapsedPx = Math.round((scaledTv ? 52f : 64f) * density);
        int expandedPx = Math.round((scaledTv ? 184f : 216f) * density);

        applyLeftInset(contentView, collapsedPx);
        applyLeftInset(act.findViewById(ID_TOP_TOOLBAR_CONTAINER), collapsedPx);

        // Fullscreen backdrop scrim shown when the rail expands
        View backdropScrim = new View(act);
        backdropScrim.setTag(SCRIM_TAG);
        backdropScrim.setClickable(false);
        backdropScrim.setFocusable(false);
        backdropScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.argb(225, 0, 0, 0), Color.argb(150, 0, 0, 0), Color.argb(0, 0, 0, 0)}));
        backdropScrim.setOutlineProvider(null);
        backdropScrim.setElevation(10f * density);
        backdropScrim.setVisibility(View.GONE);
        root.addView(backdropScrim, createGravityParams(root, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout rail = new LinearLayout(act);
        rail.setTag(RAIL_TAG);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setGravity(Gravity.TOP);
        rail.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        rail.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.argb(248, 10, 10, 14), Color.argb(238, 14, 14, 18)}));
        rail.setOutlineProvider(null);
        rail.setElevation(12f * density);

        int padH = Math.round(8f * density);
        int padV = Math.round(14f * density);
        rail.setPadding(padH, padV, padH, padV);

        // Top Netflix "N" brand badge
        TextView brand = new TextView(act);
        brand.setFocusable(false);
        brand.setClickable(false);
        brand.setSingleLine(true);
        brand.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        brand.setTextColor(Color.WHITE);
        brand.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        brand.setLetterSpacing(0.12f);
        int iconSize = Math.round(24f * density);
        Drawable nDrawable = new RailIconDrawable(RailIconDrawable.ICON_LOGO, Color.rgb(229, 9, 20), density);
        nDrawable.setBounds(0, 0, iconSize, iconSize);
        brand.setCompoundDrawables(nDrawable, null, null, null);
        brand.setCompoundDrawablePadding(Math.round(14f * density));
        brand.setPadding(Math.round(12f * density), Math.round(6f * density), Math.round(8f * density), Math.round(18f * density));
        brand.setText("");
        rail.addView(brand, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Flexible spacer to vertically center main nav items
        View topSpacer = new View(act);
        rail.addView(topSpacer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        ViewGroup.LayoutParams rlp = createGravityParams(root, collapsedPx, ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(rail, rlp);

        TvNavRailController controller = new TvNavRailController(act, rail, backdropScrim, brand, collapsedPx, expandedPx);
        controller.populateTabs(bottomBar);

        View bottomSpacer = new View(act);
        rail.addView(bottomSpacer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.2f));
        return controller;
    }

    public void ensureInsets() {
        applyLeftInset(activity.findViewById(ID_CONTENT_CONTAINER), collapsedWidthPx);
        applyLeftInset(activity.findViewById(ID_TOP_TOOLBAR_CONTAINER), collapsedWidthPx);
    }

    private static void applyLeftInset(View v, int insetPx) {
        if (v == null) return;
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
            if (mlp.leftMargin < insetPx) {
                mlp.leftMargin = insetPx;
                v.setLayoutParams(mlp);
            }
        }
    }

    private static ViewGroup.LayoutParams createGravityParams(ViewGroup parent, int w, int h) {
        if (parent instanceof FrameLayout) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
            lp.gravity = Gravity.START | Gravity.TOP;
            return lp;
        }
        try {
            Class<?> clpClass = Class.forName("androidx.coordinatorlayout.widget.CoordinatorLayout$LayoutParams");
            Object lp = clpClass.getConstructor(int.class, int.class).newInstance(w, h);
            clpClass.getField("gravity").setInt(lp, Gravity.START | Gravity.TOP);
            return (ViewGroup.LayoutParams) lp;
        } catch (Throwable ignored) {
            return new ViewGroup.MarginLayoutParams(w, h);
        }
    }

    private void populateTabs(lcZ bottomBar) {
        List tabs;
        try {
            tabs = bottomBar.getBottomTabs();
        } catch (Throwable t) {
            return;
        }
        if (tabs == null || tabs.isEmpty()) {
            return;
        }

        float density = activity.getResources().getDisplayMetrics().density;
        boolean addedDownloads = false;

        for (Object obj : tabs) {
            if (!(obj instanceof BottomTab)) {
                continue;
            }
            final BottomTab tab = (BottomTab) obj;
            boolean enabled = true;
            try {
                enabled = tab.b();
            } catch (Throwable ignored) {}
            if (!enabled) {
                continue;
            }

            final String rawName = tab.g() != null ? tab.g().toString() : "Tab";
            // Place direct Downloads shortcut right before MyNetflix
            if (!addedDownloads && "MyNetflix".equalsIgnoreCase(rawName)) {
                addDownloadsRailItem(density);
                addedDownloads = true;
            }

            final String label = mapLabel(rawName);
            final int iconKind = mapIconKind(rawName);
            boolean isActive = false;
            try {
                isActive = tab.d((i) activity);
            } catch (Throwable ignored) {}

            TextView btn = buildRailButton(label, iconKind, isActive, density, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    switchToTab(tab, rawName);
                }
            });
            if (isActive) {
                activeItemView = btn;
            }
            itemViews.add(btn);
            itemLabels.add(label);
            railLayout.addView(btn);
        }

        if (!addedDownloads) {
            addDownloadsRailItem(density);
        }

        // Wire explicit UP/DOWN/LEFT inside rail so focus never escapes
        for (int i = 0; i < itemViews.size(); i++) {
            itemViews.get(i).setId(View.generateViewId());
        }
        for (int i = 0; i < itemViews.size(); i++) {
            TextView tv = itemViews.get(i);
            tv.setNextFocusUpId(i > 0 ? itemViews.get(i - 1).getId() : tv.getId());
            tv.setNextFocusDownId(i < itemViews.size() - 1 ? itemViews.get(i + 1).getId() : tv.getId());
            tv.setNextFocusLeftId(tv.getId());
        }
    }

    private void addDownloadsRailItem(float density) {
        TextView dlBtn = buildRailButton("Downloads", RailIconDrawable.ICON_DOWNLOADS, false, density, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDownloads();
            }
        });
        itemViews.add(dlBtn);
        itemLabels.add("Downloads");
        railLayout.addView(dlBtn);
    }

    private TextView buildRailButton(
            String label, int iconKind, boolean isActive, float density, View.OnClickListener clickListener) {
        int itemHeight = Math.round(48f * density);
        int itemMargin = Math.round(5f * density);
        int padH = Math.round(12f * density);
        int iconSize = Math.round(22f * density);

        final TextView btn = new TextView(activity);
        btn.setFocusable(false);
        btn.setFocusableInTouchMode(false);
        btn.setClickable(true);
        btn.setSingleLine(true);
        btn.setEllipsize(TextUtils.TruncateAt.END);
        btn.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        btn.setPadding(padH, 0, padH, 0);
        btn.setCompoundDrawablePadding(Math.round(14f * density));

        Drawable icon = new RailIconDrawable(iconKind, isActive ? Color.WHITE : Color.argb(205, 212, 214, 222), density);
        icon.setBounds(0, 0, iconSize, iconSize);
        btn.setCompoundDrawables(icon, null, null, null);
        btn.setText("");
        btn.setTextColor(isActive ? Color.WHITE : Color.argb(205, 212, 214, 222));
        if (isActive) {
            btn.setTypeface(Typeface.DEFAULT_BOLD);
        }
        btn.setBackground(createRailItemBackground(isActive, density));

        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, itemHeight);
        ilp.topMargin = itemMargin;
        ilp.bottomMargin = itemMargin;
        btn.setLayoutParams(ilp);

        btn.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                updateRailExpansion();
            }
        });
        btn.setOnClickListener(clickListener);
        return btn;
    }

    private void openDownloads() {
        try {
            collapseRail();
            View dlBtn = activity.findViewById(ID_DOWNLOADS_BTN);
            if (dlBtn != null && dlBtn.isShown() && dlBtn.isClickable()) {
                dlBtn.performClick();
                return;
            }
            View toolbar = activity.findViewById(ID_TOP_TOOLBAR_CONTAINER);
            View found = findViewByDesc(toolbar, "view and manage downloads");
            if (found != null) {
                found.performClick();
                return;
            }
            // Fallback: switch to MyNetflix tab where Downloads also lives (never search content/Details!)
            lcZ bottomBar = activity.bg;
            if (bottomBar != null) {
                List tabs = bottomBar.getBottomTabs();
                if (tabs != null) {
                    for (Object obj : tabs) {
                        if (obj instanceof BottomTab) {
                            BottomTab tab = (BottomTab) obj;
                            String name = tab.g() != null ? tab.g().toString() : "";
                            if ("MyNetflix".equalsIgnoreCase(name)) {
                                switchToTab(tab, name);
                                return;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static View findViewByDesc(View v, String needle) {
        if (v == null || !v.isShown()) return null;
        Object tag = v.getTag();
        if (RAIL_TAG.equals(tag)) return null;
        if (v.isClickable() && v.getContentDescription() != null) {
            if (v.getContentDescription().toString().toLowerCase().contains(needle)) {
                return v;
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View hit = findViewByDesc(vg.getChildAt(i), needle);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    private void switchToTab(BottomTab tab, String rawName) {
        try {
            collapseRail();
            if (tab.d((i) activity)) {
                // Already on this tab's Activity (e.g. Home), but may be inside a pushed sub-screen (Downloads/Details)
                popToTabRoot(0);
                return;
            }
            Intent intent = tab.a(activity.A());
            if (intent != null) {
                intent.putExtra("bottomTab", rawName);
                intent.putExtra("fromBottomTab", true);
                intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                activity.startActivity(intent);
                activity.overridePendingTransition(0, 0);
            }
        } catch (Throwable ignored) {}
    }

    private void popToTabRoot(final int depth) {
        if (depth >= 4 || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        View navUp = activity.findViewById(ID_NAVIGATE_UP);
        if (navUp == null) {
            navUp = findViewByDesc(activity.findViewById(ID_TOP_TOOLBAR_CONTAINER), "navigate up");
        }
        if (navUp != null && navUp.isShown() && navUp.isClickable()) {
            navUp.performClick();
            activity.getWindow().getDecorView().postDelayed(new Runnable() {
                @Override
                public void run() {
                    popToTabRoot(depth + 1);
                }
            }, 120L);
        }
    }

    private void setRailButtonsFocusable(boolean focusable) {
        railLayout.setDescendantFocusability(
                focusable ? ViewGroup.FOCUS_AFTER_DESCENDANTS : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        for (int i = 0; i < itemViews.size(); i++) {
            TextView tv = itemViews.get(i);
            if (tv.isFocusable() != focusable) {
                tv.setFocusable(focusable);
            }
        }
    }

    public boolean isRailFocused() {
        return railOpen && railLayout.hasFocus();
    }

    public boolean focusRail() {
        View target = activeItemView != null ? activeItemView : (!itemViews.isEmpty() ? itemViews.get(0) : null);
        if (target != null) {
            railOpen = true;
            setRailButtonsFocusable(true);
            boolean ok = target.requestFocus();
            if (!ok) {
                for (int i = 0; i < itemViews.size(); i++) {
                    if (itemViews.get(i).requestFocus()) {
                        ok = true;
                        break;
                    }
                }
            }
            if (!ok) {
                railOpen = false;
                setRailButtonsFocusable(false);
                return false;
            }
            updateRailExpansion();
            return true;
        }
        return false;
    }

    public void collapseRail() {
        railOpen = false;
        setRailButtonsFocusable(false);
        railLayout.clearFocus();
        ViewGroup.LayoutParams lp = railLayout.getLayoutParams();
        if (lp != null && lp.width != collapsedWidthPx) {
            lp.width = collapsedWidthPx;
            railLayout.setLayoutParams(lp);
        }
        if (scrimView != null && scrimView.getVisibility() != View.GONE) {
            scrimView.setVisibility(View.GONE);
        }
        brandHeader.setText("");
        for (int i = 0; i < itemViews.size(); i++) {
            TextView tv = itemViews.get(i);
            tv.setText("");
            tv.setTextColor(tv == activeItemView ? Color.WHITE : Color.argb(195, 200, 204, 214));
            tv.setTypeface(tv == activeItemView ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    public void updateRailExpansion() {
        if (railOpen && !railLayout.hasFocus()) {
            collapseRail();
            return;
        }
        boolean expanded = railOpen && railLayout.hasFocus();
        ViewGroup.LayoutParams lp = railLayout.getLayoutParams();
        int targetW = expanded ? expandedWidthPx : collapsedWidthPx;
        if (lp != null && lp.width != targetW) {
            lp.width = targetW;
            railLayout.setLayoutParams(lp);
        }
        if (scrimView != null) {
            int vis = expanded ? View.VISIBLE : View.GONE;
            if (scrimView.getVisibility() != vis) {
                scrimView.setVisibility(vis);
            }
        }
        brandHeader.setText(expanded ? "NETFLIX" : "");
        for (int i = 0; i < itemViews.size(); i++) {
            TextView tv = itemViews.get(i);
            tv.setText(expanded ? itemLabels.get(i) : "");
            boolean focused = expanded && tv.isFocused();
            if (focused) {
                tv.setTextColor(Color.WHITE);
                tv.setTypeface(Typeface.DEFAULT_BOLD);
            } else {
                tv.setTextColor(tv == activeItemView ? Color.WHITE : Color.argb(195, 200, 204, 214));
                tv.setTypeface(tv == activeItemView ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
        }
    }

    private static Drawable createRailItemBackground(boolean isActive, float density) {
        StateListDrawable sld = new StateListDrawable();

        GradientDrawable focused = new GradientDrawable();
        focused.setCornerRadius(8f * density);
        focused.setColor(Color.rgb(229, 9, 20));
        focused.setStroke(Math.round(2f * density), Color.WHITE);

        Drawable normal;
        if (isActive) {
            GradientDrawable fill = new GradientDrawable();
            fill.setCornerRadius(8f * density);
            fill.setColor(Color.argb(55, 255, 255, 255));

            GradientDrawable bar = new GradientDrawable();
            bar.setCornerRadius(2f * density);
            bar.setColor(Color.rgb(229, 9, 20));

            LayerDrawable ld = new LayerDrawable(new Drawable[]{fill, bar});
            int barW = Math.round(3.5f * density);
            int padV = Math.round(10f * density);
            ld.setLayerInset(1, 0, padV, Math.round(200f * density), padV);
            ld.setLayerGravity(1, Gravity.START | Gravity.FILL_VERTICAL);
            ld.setLayerWidth(1, barW);
            normal = ld;
        } else {
            GradientDrawable empty = new GradientDrawable();
            empty.setCornerRadius(8f * density);
            empty.setColor(Color.TRANSPARENT);
            normal = empty;
        }

        sld.addState(new int[]{android.R.attr.state_focused}, focused);
        sld.addState(new int[]{}, normal);
        return sld;
    }

    private static String mapLabel(String raw) {
        if ("Home".equalsIgnoreCase(raw)) return "Home";
        if ("Search".equalsIgnoreCase(raw)) return "Search";
        if ("UpNext".equalsIgnoreCase(raw)) return "New & Hot";
        if ("VerticalVideoFeed".equalsIgnoreCase(raw)) return "Clips";
        if ("MyNetflix".equalsIgnoreCase(raw)) return "My Netflix";
        return raw;
    }

    private static int mapIconKind(String raw) {
        if ("Home".equalsIgnoreCase(raw)) return RailIconDrawable.ICON_HOME;
        if ("Search".equalsIgnoreCase(raw)) return RailIconDrawable.ICON_SEARCH;
        if ("UpNext".equalsIgnoreCase(raw)) return RailIconDrawable.ICON_HOT;
        if ("VerticalVideoFeed".equalsIgnoreCase(raw)) return RailIconDrawable.ICON_CLIPS;
        if ("MyNetflix".equalsIgnoreCase(raw)) return RailIconDrawable.ICON_PROFILE;
        return RailIconDrawable.ICON_HOME;
    }

    private static final class RailIconDrawable extends Drawable {
        static final int ICON_LOGO = 0;
        static final int ICON_SEARCH = 1;
        static final int ICON_HOME = 2;
        static final int ICON_HOT = 3;
        static final int ICON_CLIPS = 4;
        static final int ICON_DOWNLOADS = 5;
        static final int ICON_PROFILE = 6;

        private final int kind;
        private final float density;
        private final Paint strokePaint;
        private final Paint fillPaint;
        private final Paint darkRedPaint;

        RailIconDrawable(int kind, int color, float density) {
            this.kind = kind;
            this.density = density;

            strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
            strokePaint.setStrokeWidth(2.0f * density);
            strokePaint.setColor(color);

            fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(color);

            darkRedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            darkRedPaint.setStyle(Paint.Style.FILL);
            darkRedPaint.setColor(Color.rgb(176, 7, 16));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float s = Math.min(b.width(), b.height()) * 0.42f;

            if (kind == ICON_LOGO) {
                float w = s * 1.35f;
                float h = s * 1.95f;
                float x0 = cx - w * 0.5f;
                float y0 = cy - h * 0.5f;
                float x1 = cx + w * 0.5f;
                float y1 = cy + h * 0.5f;
                float bar = w * 0.30f;
                canvas.drawRect(x0, y0, x0 + bar, y1, darkRedPaint);
                canvas.drawRect(x1 - bar, y0, x1, y1, darkRedPaint);
                Path ribbon = new Path();
                ribbon.moveTo(x0, y0);
                ribbon.lineTo(x0 + bar, y0);
                ribbon.lineTo(x1, y1);
                ribbon.lineTo(x1 - bar, y1);
                ribbon.close();
                canvas.drawPath(ribbon, fillPaint);
            } else if (kind == ICON_SEARCH) {
                float r = s * 0.62f;
                float ox = cx - s * 0.16f;
                float oy = cy - s * 0.16f;
                canvas.drawCircle(ox, oy, r, strokePaint);
                canvas.drawLine(ox + r * 0.72f, oy + r * 0.72f, cx + s * 0.92f, cy + s * 0.92f, strokePaint);
            } else if (kind == ICON_HOME) {
                Path p = new Path();
                p.moveTo(cx, cy - s * 0.92f);
                p.lineTo(cx - s * 0.92f, cy - s * 0.08f);
                p.lineTo(cx - s * 0.65f, cy - s * 0.08f);
                p.lineTo(cx - s * 0.65f, cy + s * 0.88f);
                p.lineTo(cx + s * 0.65f, cy + s * 0.88f);
                p.lineTo(cx + s * 0.65f, cy - s * 0.08f);
                p.lineTo(cx + s * 0.92f, cy - s * 0.08f);
                p.close();
                canvas.drawPath(p, strokePaint);
            } else if (kind == ICON_HOT || kind == ICON_CLIPS) {
                canvas.drawCircle(cx, cy, s * 0.90f, strokePaint);
                Path tri = new Path();
                tri.moveTo(cx - s * 0.25f, cy - s * 0.42f);
                tri.lineTo(cx - s * 0.25f, cy + s * 0.42f);
                tri.lineTo(cx + s * 0.48f, cy);
                tri.close();
                canvas.drawPath(tri, fillPaint);
            } else if (kind == ICON_DOWNLOADS) {
                canvas.drawLine(cx, cy - s * 0.85f, cx, cy + s * 0.35f, strokePaint);
                canvas.drawLine(cx - s * 0.45f, cy - s * 0.08f, cx, cy + s * 0.40f, strokePaint);
                canvas.drawLine(cx + s * 0.45f, cy - s * 0.08f, cx, cy + s * 0.40f, strokePaint);
                canvas.drawLine(cx - s * 0.85f, cy + s * 0.85f, cx + s * 0.85f, cy + s * 0.85f, strokePaint);
            } else if (kind == ICON_PROFILE) {
                canvas.drawCircle(cx, cy - s * 0.34f, s * 0.38f, strokePaint);
                RectF arc = new RectF(cx - s * 0.78f, cy + s * 0.16f, cx + s * 0.78f, cy + s * 1.35f);
                canvas.drawArc(arc, 195f, 150f, false, strokePaint);
            }
        }

        @Override public void setAlpha(int alpha) {
            strokePaint.setAlpha(alpha);
            fillPaint.setAlpha(alpha);
        }

        @Override public void setColorFilter(ColorFilter colorFilter) {
            strokePaint.setColorFilter(colorFilter);
            fillPaint.setColorFilter(colorFilter);
        }

        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public int getIntrinsicWidth() { return Math.round(22f * density); }
        @Override public int getIntrinsicHeight() { return Math.round(22f * density); }
    }
}
