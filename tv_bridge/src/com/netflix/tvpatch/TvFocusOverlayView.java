package com.netflix.tvpatch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

public final class TvFocusOverlayView extends View {
    private final Paint outerGlowPaint;
    private final Paint innerStrokePaint;
    private final Paint hudBgPaint;
    private final Paint hudBorderPaint;
    private final Paint hudDotPaint;
    private final TextPaint hudTitlePaint;
    private final TextPaint hudHintPaint;

    private final RectF targetRect = new RectF();
    private final RectF hudRect = new RectF();

    private final float density;
    private final float cornerRadius;
    private final float focusExpandPx;
    private final float leftSafeMarginPx;
    private final float hintWidthPx;
    private final float titleBaselineOffset;
    private boolean visible = false;
    private String focusLabel = "";
    private String cachedTitle = "";
    private float cachedTitleWidth = 0f;
    private int cachedViewWidth = -1;

    public TvFocusOverlayView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        cornerRadius = 10f * density;
        focusExpandPx = 3f * density;
        leftSafeMarginPx = 80f * density;

        outerGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        outerGlowPaint.setStyle(Paint.Style.STROKE);
        outerGlowPaint.setStrokeWidth(4.5f * density);
        outerGlowPaint.setColor(Color.argb(200, 229, 9, 20)); // Netflix Red outer halo

        innerStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        innerStrokePaint.setStyle(Paint.Style.STROKE);
        innerStrokePaint.setStrokeWidth(2.4f * density);
        innerStrokePaint.setColor(Color.WHITE);

        hudBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        hudBgPaint.setStyle(Paint.Style.FILL);
        hudBgPaint.setColor(Color.argb(230, 14, 14, 18));

        hudBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        hudBorderPaint.setStyle(Paint.Style.STROKE);
        hudBorderPaint.setStrokeWidth(1.2f * density);
        hudBorderPaint.setColor(Color.argb(72, 255, 255, 255));

        hudDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        hudDotPaint.setStyle(Paint.Style.FILL);
        hudDotPaint.setColor(Color.rgb(229, 9, 20));

        hudTitlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        hudTitlePaint.setColor(Color.WHITE);
        hudTitlePaint.setTextSize(14f * density);
        hudTitlePaint.setTypeface(Typeface.DEFAULT_BOLD);

        hudHintPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        hudHintPaint.setColor(Color.argb(180, 205, 208, 215));
        hudHintPaint.setTextSize(12f * density);

        hintWidthPx = hudHintPaint.measureText("  •  OK");
        Paint.FontMetrics fm = hudTitlePaint.getFontMetrics();
        titleBaselineOffset = -(fm.ascent + fm.descent) * 0.5f;

        setOutlineProvider(null);
        setFocusable(false);
        setFocusableInTouchMode(false);
        setClickable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setTargetBounds(Rect screenRect, View hostDecor) {
        setTargetBounds(screenRect, hostDecor, null);
    }

    public void setTargetBounds(Rect screenRect, View hostDecor, String label) {
        if (screenRect == null || screenRect.isEmpty() || hostDecor == null) {
            clearTarget();
            return;
        }
        int[] decorLoc = new int[2];
        hostDecor.getLocationOnScreen(decorLoc);

        float l = screenRect.left - decorLoc[0] - focusExpandPx;
        float t = screenRect.top - decorLoc[1] - focusExpandPx;
        float r = screenRect.right - decorLoc[0] + focusExpandPx;
        float b = screenRect.bottom - decorLoc[1] + focusExpandPx;

        if (r <= l || b <= t) {
            clearTarget();
            return;
        }
        String cleaned = cleanLabel(label);
        if (visible && Math.abs(targetRect.left - l) < 0.5f && Math.abs(targetRect.top - t) < 0.5f
                && Math.abs(targetRect.right - r) < 0.5f && Math.abs(targetRect.bottom - b) < 0.5f
                && cleaned.equals(focusLabel)) {
            return;
        }
        targetRect.set(l, t, r, b);
        if (!cleaned.equals(focusLabel)) {
            focusLabel = cleaned;
            cachedViewWidth = -1;
        }
        visible = true;
        invalidate();
    }

    public void clearTarget() {
        if (visible || !focusLabel.isEmpty()) {
            visible = false;
            focusLabel = "";
            cachedTitle = "";
            cachedTitleWidth = 0f;
            cachedViewWidth = -1;
            invalidate();
        }
    }

    private static String cleanLabel(String raw) {
        if (raw == null) return "";
        String s = raw.replace('\n', ' ').replace('\r', ' ').trim();
        while (s.contains("  ")) {
            s = s.replace("  ", " ");
        }
        if (s.length() > 64) {
            s = s.substring(0, 61) + "...";
        }
        return s;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!visible || targetRect.isEmpty()) {
            return;
        }
        canvas.drawRoundRect(targetRect, cornerRadius, cornerRadius, outerGlowPaint);
        canvas.drawRoundRect(targetRect, cornerRadius, cornerRadius, innerStrokePaint);

        if (!focusLabel.isEmpty() && getWidth() > leftSafeMarginPx + 180f * density) {
            drawFocusHudPill(canvas);
        }
    }

    private void drawFocusHudPill(Canvas canvas) {
        int vw = getWidth();
        if (cachedViewWidth != vw) {
            float maxTextW = Math.max(120f * density, vw - leftSafeMarginPx - 96f * density);
            cachedTitle = TextUtils.ellipsize(focusLabel, hudTitlePaint, maxTextW, TextUtils.TruncateAt.END).toString();
            cachedTitleWidth = hudTitlePaint.measureText(cachedTitle);
            cachedViewWidth = vw;
        }

        float padH = 14f * density;
        float dotArea = 18f * density;
        float pillH = 34f * density;
        float pillW = padH + dotArea + cachedTitleWidth + hintWidthPx + padH;

        float left = leftSafeMarginPx;
        float bottom = getHeight() - 16f * density;
        // If focused card overlaps bottom-left pill zone, nudge pill to bottom-right
        if (targetRect.bottom > bottom - pillH - 10f * density && targetRect.left < left + pillW + 12f * density) {
            left = Math.max(leftSafeMarginPx, vw - pillW - 24f * density);
        }
        float top = bottom - pillH;
        hudRect.set(left, top, left + pillW, bottom);

        float pillRadius = pillH * 0.5f;
        canvas.drawRoundRect(hudRect, pillRadius, pillRadius, hudBgPaint);
        canvas.drawRoundRect(hudRect, pillRadius, pillRadius, hudBorderPaint);

        float cy = (top + bottom) * 0.5f;
        canvas.drawCircle(left + padH + 4f * density, cy, 4.2f * density, hudDotPaint);

        float baseline = cy + titleBaselineOffset;
        float textX = left + padH + dotArea;
        canvas.drawText(cachedTitle, textX, baseline, hudTitlePaint);
        canvas.drawText("  •  OK", textX + cachedTitleWidth, baseline, hudHintPaint);
    }
}
