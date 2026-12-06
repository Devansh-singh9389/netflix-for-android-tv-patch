package com.netflix.tvpatch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;

public final class TvFocusOverlayView extends View {
    private final Paint outerGlowPaint;
    private final Paint innerStrokePaint;
    private final RectF targetRect = new RectF();

    private final float density;
    private final float cornerRadius;
    private final float focusExpandPx;
    private boolean visible = false;

    public TvFocusOverlayView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        cornerRadius = 10f * density;
        focusExpandPx = 3f * density;

        outerGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        outerGlowPaint.setStyle(Paint.Style.STROKE);
        outerGlowPaint.setStrokeWidth(4.5f * density);
        outerGlowPaint.setColor(Color.argb(200, 229, 9, 20)); // Netflix Red outer halo

        innerStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        innerStrokePaint.setStyle(Paint.Style.STROKE);
        innerStrokePaint.setStrokeWidth(2.4f * density);
        innerStrokePaint.setColor(Color.WHITE);

        setOutlineProvider(null);
        setFocusable(false);
        setFocusableInTouchMode(false);
        setClickable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setTargetBounds(Rect screenRect, View hostDecor) {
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
        if (visible && Math.abs(targetRect.left - l) < 0.5f && Math.abs(targetRect.top - t) < 0.5f
                && Math.abs(targetRect.right - r) < 0.5f && Math.abs(targetRect.bottom - b) < 0.5f) {
            return;
        }
        targetRect.set(l, t, r, b);
        visible = true;
        invalidate();
    }

    public void setTargetBounds(Rect screenRect, View hostDecor, String label) {
        setTargetBounds(screenRect, hostDecor);
    }

    public void clearTarget() {
        if (visible) {
            visible = false;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!visible || targetRect.isEmpty()) {
            return;
        }
        canvas.drawRoundRect(targetRect, cornerRadius, cornerRadius, outerGlowPaint);
        canvas.drawRoundRect(targetRect, cornerRadius, cornerRadius, innerStrokePaint);
    }
}
