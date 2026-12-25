package com.manvajar.lostinthecloudalram.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.PathInterpolator;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.manvajar.lostinthecloudalram.R;
import com.manvajar.lostinthecloudalram.ble.MemberState;

/**
 * Optical liquid-glass concentric signal dial for the Hot & Cold Finder screen.
 * Displays qualitative proximity (Near / Far / Lost) and smoothed RSSI trend (Warmer / Cooler /
 * Holding) with zero misleading metre estimates.
 */
public class SignalDialView extends View {

    private static final float MIN_RSSI = -98f;
    private static final float MAX_RSSI = -48f;
    private static final PathInterpolator EASE_OUT = new PathInterpolator(0.22f, 1f, 0.36f, 1f);

    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glassDiscPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specularPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint activeArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subtitlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();

    private float targetFraction = 0f;
    private float animatedFraction = 0f;
    private int accentColor;
    private String centerTitle = "No signal";
    private String centerSubtitle = "Waiting";
    private ValueAnimator animator;

    public SignalDialView(Context context) {
        this(context, null);
    }

    public SignalDialView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public SignalDialView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        float density = context.getResources().getDisplayMetrics().density;

        accentColor = ContextCompat.getColor(context, R.color.accent);

        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(1.2f * density);
        ringPaint.setColor(ContextCompat.getColor(context, R.color.dial_ring_base));

        glassDiscPaint.setStyle(Paint.Style.FILL);
        glassDiscPaint.setColor(ContextCompat.getColor(context, R.color.glass_fill));

        specularPaint.setStyle(Paint.Style.STROKE);
        specularPaint.setStrokeWidth(1.5f * density);
        specularPaint.setColor(ContextCompat.getColor(context, R.color.glass_specular_top));

        activeArcPaint.setStyle(Paint.Style.STROKE);
        activeArcPaint.setStrokeWidth(7f * density);
        activeArcPaint.setStrokeCap(Paint.Cap.ROUND);
        activeArcPaint.setColor(accentColor);

        corePaint.setStyle(Paint.Style.FILL);
        corePaint.setColor(accentColor);

        titlePaint.setColor(ContextCompat.getColor(context, R.color.text_primary));
        titlePaint.setTextAlign(Paint.Align.CENTER);
        titlePaint.setTextSize(26f * density);
        titlePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        subtitlePaint.setColor(ContextCompat.getColor(context, R.color.text_secondary));
        subtitlePaint.setTextAlign(Paint.Align.CENTER);
        subtitlePaint.setTextSize(13f * density);
        subtitlePaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
    }

    public void updateSignal(
            @Nullable MemberState state,
            double filteredRssiDbm,
            double trendDbm,
            String title,
            String subtitle) {
        this.centerTitle = title;
        this.centerSubtitle = subtitle;

        float nextFraction;
        if (state == null) {
            nextFraction = 0f;
            accentColor = ContextCompat.getColor(getContext(), R.color.text_muted);
        } else if (state == MemberState.LOST || Double.isNaN(filteredRssiDbm)) {
            nextFraction = 0.08f;
            accentColor = ContextCompat.getColor(getContext(), R.color.state_lost);
        } else {
            nextFraction = Math.max(
                    0.12f,
                    Math.min(1f, ((float) filteredRssiDbm - MIN_RSSI) / (MAX_RSSI - MIN_RSSI)));
            if (trendDbm > 1.5) {
                accentColor = ContextCompat.getColor(getContext(), R.color.dial_warmer);
            } else if (trendDbm < -1.5) {
                accentColor = ContextCompat.getColor(getContext(), R.color.dial_cooler);
            } else if (state == MemberState.FAR) {
                accentColor = ContextCompat.getColor(getContext(), R.color.state_far);
            } else {
                accentColor = ContextCompat.getColor(getContext(), R.color.dial_holding);
            }
        }

        if (Math.abs(nextFraction - targetFraction) > 0.005f) {
            targetFraction = nextFraction;
            if (animator != null) {
                animator.cancel();
            }
            animator = ValueAnimator.ofFloat(animatedFraction, targetFraction);
            animator.setDuration(350L);
            animator.setInterpolator(EASE_OUT);
            animator.addUpdateListener(a -> {
                animatedFraction = (float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        } else {
            invalidate();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float cx = w / 2f;
        float cy = h / 2f;
        float maxRadius = Math.min(w, h) * 0.45f;
        if (maxRadius <= 0f) {
            return;
        }

        // Translucent frosted optical disc
        canvas.drawCircle(cx, cy, maxRadius, glassDiscPaint);

        // Specular top rim arc (liquid glass cue, zero colored glow)
        arcBounds.set(cx - maxRadius + 2f, cy - maxRadius + 2f, cx + maxRadius - 2f, cy + maxRadius - 2f);
        canvas.drawArc(arcBounds, 200f, 140f, false, specularPaint);

        // 4 concentric neutral range rings
        for (int i = 1; i <= 4; i++) {
            float r = maxRadius * (i / 4f);
            canvas.drawCircle(cx, cy, r, ringPaint);
        }

        // Quiet crosshair lines
        canvas.drawLine(cx - maxRadius, cy, cx + maxRadius, cy, ringPaint);
        canvas.drawLine(cx, cy - maxRadius, cx, cy + maxRadius, ringPaint);

        // Dynamic translucent signal fill circle (hidden when idle)
        if (animatedFraction > 0.01f) {
            float fillRadius = maxRadius * (0.34f + 0.62f * animatedFraction);
            corePaint.setColor(accentColor);
            corePaint.setAlpha(28);
            canvas.drawCircle(cx, cy, fillRadius, corePaint);

            // Primary swept optical arc (strength band)
            float arcRadius = maxRadius * 0.88f;
            arcBounds.set(cx - arcRadius, cy - arcRadius, cx + arcRadius, cy + arcRadius);
            activeArcPaint.setColor(accentColor);
            activeArcPaint.setAlpha(235);
            canvas.drawArc(arcBounds, -90f, 360f * animatedFraction, false, activeArcPaint);
        }

        // Center calm disc backing the text for guaranteed 4.5:1+ contrast
        float innerDisc = maxRadius * 0.56f;
        canvas.drawCircle(cx, cy, innerDisc, glassDiscPaint);
        canvas.drawCircle(cx, cy, innerDisc, ringPaint);

        // Fit center title & trend subtitle cleanly inside inner disc
        float density = getResources().getDisplayMetrics().density;
        float maxTextWidth = innerDisc * 1.72f;
        float titleSize = 24f * density;
        titlePaint.setTextSize(titleSize);
        float titleWidth = titlePaint.measureText(centerTitle);
        if (titleWidth > maxTextWidth && titleWidth > 0f) {
            titlePaint.setTextSize(Math.max(14f * density, titleSize * (maxTextWidth / titleWidth)));
        }
        float subSize = 13f * density;
        subtitlePaint.setTextSize(subSize);
        float subWidth = subtitlePaint.measureText(centerSubtitle);
        if (subWidth > maxTextWidth && subWidth > 0f) {
            subtitlePaint.setTextSize(Math.max(11f * density, subSize * (maxTextWidth / subWidth)));
        }

        float titleBaseline = cy - (titlePaint.ascent() + titlePaint.descent()) * 0.15f;
        canvas.drawText(centerTitle, cx, titleBaseline, titlePaint);
        canvas.drawText(centerSubtitle, cx, titleBaseline + subtitlePaint.getTextSize() * 1.65f, subtitlePaint);
    }
}
