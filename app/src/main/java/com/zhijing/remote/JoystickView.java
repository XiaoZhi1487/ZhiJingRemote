package com.zhijing.remote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;

/**
 * 简易虚拟摇杆（传统 View 自绘）。
 * 输出 dx ∈ [-1, 1]（右为正）、dy ∈ [-1, 1]（上为正）。
 * 松手自动回中（dx=dy=0），满足「松手回中」的安全要求。
 * 支持锁定单轴，方便用两个摇杆分别控制转向与油门。
 */
public class JoystickView extends View {

    public static final int AXIS_BOTH = 0;
    public static final int AXIS_HORIZONTAL = 1;
    public static final int AXIS_VERTICAL = 2;

    /** 摇杆变化回调 */
    public interface JoystickListener {
        void onJoystick(float dx, float dy);
    }

    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint crossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float centerX, centerY, radius;
    private float knobX, knobY;
    private int axisMode = AXIS_BOTH;
    private JoystickListener listener;

    public JoystickView(Context context) {
        super(context);
        init();
    }

    public JoystickView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        basePaint.setColor(0xFFDDDDDD);
        basePaint.setStyle(Paint.Style.FILL);
        knobPaint.setColor(0xFF1E88E5);
        knobPaint.setStyle(Paint.Style.FILL);
        crossPaint.setColor(0xFF9E9E9E);
        crossPaint.setStyle(Paint.Style.STROKE);
        crossPaint.setStrokeWidth(2f);
    }

    public void setJoystickListener(JoystickListener l) {
        this.listener = l;
    }

    /** 锁定摇杆方向：{@link #AXIS_BOTH} / {@link #AXIS_HORIZONTAL} / {@link #AXIS_VERTICAL} */
    public void setAxisMode(int mode) {
        this.axisMode = mode;
    }

    /** 外部复位：把手柄拉回中心（断线/上锁/切后台时使用） */
    public void reset() {
        knobX = centerX;
        knobY = centerY;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        centerX = w / 2f;
        centerY = h / 2f;
        radius = Math.min(w, h) / 2f - 32f; // 四周留边
        knobX = centerX;
        knobY = centerY;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        // 底座圆
        canvas.drawCircle(centerX, centerY, radius, basePaint);
        // 十字参考线
        canvas.drawLine(centerX - radius, centerY, centerX + radius, centerY, crossPaint);
        canvas.drawLine(centerX, centerY - radius, centerX, centerY + radius, crossPaint);
        // 手柄（未启用时置灰）
        knobPaint.setColor(isEnabled() ? 0xFF1E88E5 : 0xFFBDBDBD);
        canvas.drawCircle(knobX, knobY, radius * 0.25f, knobPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        // 未连接时禁用摇杆
        if (!isEnabled()) {
            return false;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // 阻止外层 ScrollView 抢走手势，否则竖直拖动会变成滚页面
                disallowParentIntercept(true);
                updateKnob(e.getX(), e.getY());
                return true;
            case MotionEvent.ACTION_MOVE:
                updateKnob(e.getX(), e.getY());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                // 松手回中
                resetsToCenter();
                disallowParentIntercept(false);
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    private void resetsToCenter() {
        knobX = centerX;
        knobY = centerY;
        invalidate();
        if (listener != null) {
            listener.onJoystick(0f, 0f);
        }
    }

    private void disallowParentIntercept(boolean disallow) {
        ViewParent parent = getParent();
        if (parent != null) {
            parent.requestDisallowInterceptTouchEvent(disallow);
        }
    }

    private void updateKnob(float x, float y) {
        float dx = x - centerX;
        float dy = y - centerY;
        if (axisMode == AXIS_HORIZONTAL) {
            dy = 0f;
        } else if (axisMode == AXIS_VERTICAL) {
            dx = 0f;
        }
        float dist = (float) Math.sqrt(dx * dx + dy * dy);
        if (dist > radius) {
            dx = dx / dist * radius;
            dy = dy / dist * radius;
        }
        knobX = centerX + dx;
        knobY = centerY + dy;
        invalidate();
        if (listener != null) {
            // 屏幕 y 轴向下，取反后 dy 向上为正
            listener.onJoystick(dx / radius, -dy / radius);
        }
    }
}
