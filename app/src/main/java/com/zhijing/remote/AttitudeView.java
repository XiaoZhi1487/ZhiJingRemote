package com.zhijing.remote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * 简易姿态指示器（人工地平仪，自绘 View）。
 * 蓝 = 天空，棕 = 地面；地平线随 roll 旋转、随 pitch 平移；中央为固定飞机符号。
 */
public class AttitudeView extends View {

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint skyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint groundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint horizonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint craftPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float rollDeg = 0f;
    private float pitchDeg = 0f;
    private boolean hasData = false;

    public AttitudeView(Context context) {
        super(context);
        init();
    }

    public AttitudeView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        bgPaint.setColor(0xFF263238);
        bgPaint.setStyle(Paint.Style.FILL);
        skyPaint.setColor(0xFF42A5F5);
        groundPaint.setColor(0xFF8D6E63);
        horizonPaint.setColor(0xFFFFFFFF);
        horizonPaint.setStrokeWidth(dp(2));
        craftPaint.setColor(0xFFFFEB3B);
        craftPaint.setStrokeWidth(dp(3));
        craftPaint.setStyle(Paint.Style.STROKE);
        textPaint.setColor(0xFFB0BEC5);
        textPaint.setTextSize(sp(12));
    }

    public void setRollPitch(float roll, float pitch) {
        rollDeg = roll;
        pitchDeg = pitch;
        invalidate();
    }

    public void setHasData(boolean h) {
        hasData = h;
        invalidate();
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private float sp(float v) {
        return v * getResources().getDisplayMetrics().scaledDensity;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float cx = w / 2f;
        float cy = h / 2f;
        float radius = Math.min(w, h) / 2f - dp(6);
        RectF clip = new RectF(cx - radius, cy - radius, cx + radius, cy + radius);
        canvas.drawRoundRect(clip, dp(12), dp(12), bgPaint);

        if (!hasData) {
            String tip = getContext().getString(R.string.attitude_no_data);
            canvas.drawText(tip, cx - textPaint.measureText(tip) / 2f, cy, textPaint);
            return;
        }

        int save = canvas.save();
        canvas.clipRect(clip);
        canvas.translate(cx, cy);
        // 横滚：机体右倾(roll>0) → 地平线反向旋转
        canvas.rotate(-rollDeg);
        // 俯仰：抬头(pitch>0) → 地平线下移，天空占比增大
        float pitch = Math.max(-45f, Math.min(45f, pitchDeg));
        float offset = pitch / 45f * radius * 0.9f;
        float big = radius * 2.2f;
        canvas.drawRect(-big, -big, big, offset, skyPaint);
        canvas.drawRect(-big, offset, big, big, groundPaint);
        canvas.drawLine(-big, offset, big, offset, horizonPaint);
        canvas.restoreToCount(save);

        // 中央飞机符号（固定，不随姿态旋转）
        canvas.drawCircle(cx, cy, dp(4), craftPaint);
        canvas.drawLine(cx - radius * 0.55f, cy, cx - dp(8), cy, craftPaint);
        canvas.drawLine(cx + dp(8), cy, cx + radius * 0.55f, cy, craftPaint);
        canvas.drawLine(cx, cy - dp(12), cx, cy + dp(12), craftPaint);
    }
}
