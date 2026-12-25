package com.manvajar.lostinthecloudalram.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.manvajar.lostinthecloudalram.R;
import com.manvajar.lostinthecloudalram.ble.MemberState;

/**
 * Compact 4-bar qualitative signal indicator for member list rows (no metres shown).
 */
public class SignalBarsView extends View {

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private int activeBars = 0;
    private int activeColor;
    private int inactiveColor;

    public SignalBarsView(Context context) {
        this(context, null);
    }

    public SignalBarsView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        activeColor = ContextCompat.getColor(context, R.color.state_near);
        inactiveColor = ContextCompat.getColor(context, R.color.dial_ring_base);
    }

    public void setSignal(MemberState state, double filteredRssiDbm) {
        if (state == MemberState.LOST || Double.isNaN(filteredRssiDbm)) {
            activeBars = 0;
            activeColor = ContextCompat.getColor(getContext(), R.color.state_lost);
        } else if (filteredRssiDbm >= -62.0) {
            activeBars = 4;
            activeColor = ContextCompat.getColor(getContext(), R.color.state_near);
        } else if (filteredRssiDbm >= -72.0) {
            activeBars = 3;
            activeColor = ContextCompat.getColor(getContext(), R.color.state_near);
        } else if (filteredRssiDbm >= -82.0) {
            activeBars = 2;
            activeColor = ContextCompat.getColor(getContext(), R.color.state_far);
        } else {
            activeBars = 1;
            activeColor = ContextCompat.getColor(getContext(), R.color.state_far);
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        int count = 4;
        float gap = w * 0.14f;
        float barW = (w - gap * (count - 1)) / count;
        float radius = barW / 2f;

        for (int i = 0; i < count; i++) {
            float heightFraction = 0.35f + 0.65f * ((i + 1) / (float) count);
            float top = h * (1f - heightFraction);
            float left = i * (barW + gap);
            rect.set(left, top, left + barW, h);
            barPaint.setColor(i < activeBars ? activeColor : inactiveColor);
            canvas.drawRoundRect(rect, radius, radius, barPaint);
        }
    }
}
