package com.zhijing.remote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * 电池电压条（自绘 View）。
 * 电芯数由本次会话观测到的最高电压自动推断（4S~6S），按单芯电压分段着色：
 * 低于 {@link BatteryMath#CELL_CRITICAL} 红、低于 {@link BatteryMath#CELL_WARN} 橙、其余绿。
 */
public class BatteryView extends View {

    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float voltage = -1f; // <=0 表示无数据
    /** 本次会话观测到的最高电压，用于推断电芯数 */
    private float maxVoltage = 0f;
    private int cellCount = 0;

    public BatteryView(Context context) {
        super(context);
        init();
    }

    public BatteryView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        borderPaint.setColor(0xFF9E9E9E);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(dp(2));
        fillPaint.setStyle(Paint.Style.FILL);
        textPaint.setColor(0xFF37474F);
        textPaint.setTextSize(sp(13));
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setVoltage(float v) {
        voltage = v;
        if (v > maxVoltage) {
            maxVoltage = v;
        }
        cellCount = BatteryMath.inferCellCount(maxVoltage);
        invalidate();
    }

    public float getVoltage() {
        return voltage;
    }

    public int getCellCount() {
        return cellCount;
    }

    public BatteryMath.Level getLevel() {
        return BatteryMath.level(voltage, cellCount);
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
        float pad = dp(4);
        float barH = h * 0.6f;
        float barY = (h - barH) / 2f;
        RectF outer = new RectF(pad, barY, w - pad, barY + barH);
        canvas.drawRoundRect(outer, dp(6), dp(6), borderPaint);

        float baseline = h / 2f - (textPaint.ascent() + textPaint.descent()) / 2f;
        if (voltage <= 0 || cellCount <= 0) {
            canvas.drawText(getContext().getString(R.string.battery_na), w / 2f, baseline, textPaint);
            return;
        }

        BatteryMath.Level level = getLevel();
        switch (level) {
            case CRITICAL:
                fillPaint.setColor(0xFFE53935);
                break;
            case WARN:
                fillPaint.setColor(0xFFFB8C00);
                break;
            default:
                fillPaint.setColor(0xFF43A047);
                break;
        }
        float frac = BatteryMath.fillFraction(voltage, cellCount);
        float innerW = (w - 2 * pad - 4) * frac;
        RectF inner = new RectF(pad + 2, barY + 2, pad + 2 + innerW, barY + barH - 2);
        canvas.drawRoundRect(inner, dp(4), dp(4), fillPaint);

        canvas.drawText(getContext().getString(R.string.fmt_battery,
                voltage / cellCount, cellCount), w / 2f, baseline, textPaint);
    }
}
