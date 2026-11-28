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
    private final Paint darkContrastPaint;
    private final Paint innerStrokePaint;
    private final Paint hudBgPaint;
    private final Paint hudBorderPaint;
    private final Paint hudDotPaint;
    private final TextPaint hudTitlePaint;
    private final TextPaint hudHintPaint;

    private final RectF targetRect = new RectF();
    private final RectF drawRect = new RectF();
    private final RectF hudRect = new RectF();

    private final float density;
    private final float cornerRadius;
    private final float focusExpandPx;
    private final float leftSafeMarginPx;
    private boolean visible = false;
    private String focusLabel = "";

    public TvFocusOverlayView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        cornerRadius = 10f * density;
        focusExpandPx = 3f * density;
        leftSafeMarginPx = 80f * density;

        outerGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        outerGlowPaint.setStyle(Paint.Style.STROKE);
        outerGlowPaint.setStrokeWidth(5.5f * density);
        outerGlowPaint.setColor(Color.argb(175, 229, 9, 20)); // Netflix Red outer halo

        darkContrastPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        darkContrastPaint.setStyle(Paint.Style.STROKE);
        darkContrastPaint.setStrokeWidth(3.8f * density);
        darkContrastPaint.setColor(Color.argb(185, 0, 0, 0));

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
        targetRect.set(l, t, r, b);
        focusLabel = cleanLabel(label);
        if (!visible) {
            drawRect.set(targetRect);
            visible = true;
        }
        postInvalidateOnAnimation();
    }

    public void clearTarget() {
        if (visible || !focusLabel.isEmpty()) {
            visible = false;
            focusLabel = "";
            postInvalidateOnAnimation();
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
        super.onDraw(canvas);
        if (!visible || drawRect.isEmpty()) {
            return;
        }
        float dx = targetRect.left - drawRect.left;
        float dy = targetRect.top - drawRect.top;
        float dw = targetRect.right - drawRect.right;
        float dh = targetRect.bottom - drawRect.bottom;
        if (Math.abs(dx) < 1.5f && Math.abs(dy) < 1.5f && Math.abs(dw) < 1.5f && Math.abs(dh) < 1.5f) {
            drawRect.set(targetRect);
        } else {
            drawRect.left += dx * 0.45f;
            drawRect.top += dy * 0.45f;
            drawRect.right += dw * 0.45f;
            drawRect.bottom += dh * 0.45f;
            postInvalidateOnAnimation();
        }
        canvas.drawRoundRect(drawRect, cornerRadius, cornerRadius, outerGlowPaint);
        canvas.drawRoundRect(drawRect, cornerRadius, cornerRadius, darkContrastPaint);
        canvas.drawRoundRect(drawRect, cornerRadius, cornerRadius, innerStrokePaint);

        if (!focusLabel.isEmpty() && getWidth() > leftSafeMarginPx + 180f * density) {
            drawFocusHudPill(canvas);
        }
    }

    private void drawFocusHudPill(Canvas canvas) {
        String hint = "  •  OK";
        float maxTextW = Math.max(120f * density, getWidth() - leftSafeMarginPx - 96f * density);
        CharSequence ellipsized = TextUtils.ellipsize(focusLabel, hudTitlePaint, maxTextW, TextUtils.TruncateAt.END);
        String title = ellipsized.toString();

        float titleW = hudTitlePaint.measureText(title);
        float hintW = hudHintPaint.measureText(hint);
        float padH = 14f * density;
        float dotArea = 18f * density;
        float pillH = 34f * density;
        float pillW = padH + dotArea + titleW + hintW + padH;

        float left = leftSafeMarginPx;
        float bottom = getHeight() - 16f * density;
        // If focused card overlaps bottom-left pill zone, nudge pill to bottom-right
        if (drawRect.bottom > bottom - pillH - 10f * density && drawRect.left < left + pillW + 12f * density) {
            left = Math.max(leftSafeMarginPx, getWidth() - pillW - 24f * density);
        }
        float top = bottom - pillH;
        hudRect.set(left, top, left + pillW, bottom);

        float pillRadius = pillH * 0.5f;
        canvas.drawRoundRect(hudRect, pillRadius, pillRadius, hudBgPaint);
        canvas.drawRoundRect(hudRect, pillRadius, pillRadius, hudBorderPaint);

        float cy = (top + bottom) * 0.5f;
        canvas.drawCircle(left + padH + 4f * density, cy, 4.2f * density, hudDotPaint);

        Paint.FontMetrics fm = hudTitlePaint.getFontMetrics();
        float baseline = cy - (fm.ascent + fm.descent) * 0.5f;
        float textX = left + padH + dotArea;
        canvas.drawText(title, textX, baseline, hudTitlePaint);
        canvas.drawText(hint, textX + titleW, baseline, hudHintPaint);
    }
}
