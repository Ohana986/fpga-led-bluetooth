package de.kai_morich.simple_bluetooth_le_terminal;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * HSV 取色圆盘：色相沿角度、饱和度沿半径，明度固定为最大。
 * 手指按下/移动会即时回调 {@link OnColorChangeListener}，用于实时把颜色发给 FPGA。
 */
public class ColorWheelView extends View {

    public interface OnColorChangeListener {
        /** @param color ARGB 颜色  @param fromUser 是否用户触摸触发  @param finished 是否抬手 */
        void onColorChange(int color, boolean fromUser, boolean finished);
    }

    private Paint huePaint;
    private Paint satPaint;
    private Paint ringPaint;
    private Paint selStroke;
    private Paint selFill;

    private float cx, cy, radius;
    private float selX, selY;          // 选择点位置
    private int currentColor = Color.RED;
    private OnColorChangeListener listener;

    public ColorWheelView(Context c) { super(c); init(); }
    public ColorWheelView(Context c, AttributeSet a) { super(c, a); init(); }
    public ColorWheelView(Context c, AttributeSet a, int s) { super(c, a, s); init(); }

    private void init() {
        huePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        satPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setColor(0x33FFFFFF);
        selStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        selStroke.setStyle(Paint.Style.STROKE);
        selStroke.setColor(Color.WHITE);
        selFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        selFill.setStyle(Paint.Style.FILL);
    }

    public void setOnColorChangeListener(OnColorChangeListener l) { this.listener = l; }

    public int getColor() { return currentColor; }

    /** 外部设置颜色（不触发回调），把选择点移到对应位置 */
    public void setColor(int color) {
        currentColor = color;
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        float sat = Math.min(1f, hsv[1]);
        double ang = Math.toRadians(hsv[0]);
        if (radius > 0) {
            selX = cx + (float)(Math.cos(ang) * sat * radius);
            selY = cy + (float)(Math.sin(ang) * sat * radius);
        }
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        cx = w / 2f;
        cy = h / 2f;
        radius = Math.min(w, h) / 2f - dp(6);
        ringPaint.setStrokeWidth(dp(2));
        selStroke.setStrokeWidth(dp(3));

        // 色相环：绕一圈的彩虹
        int[] hueColors = buildHueColors();
        SweepGradient sweep = new SweepGradient(cx, cy, hueColors, null);
        huePaint.setShader(sweep);

        // 饱和度：中心白色向边缘透明
        RadialGradient radial = new RadialGradient(cx, cy, radius,
                Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP);
        satPaint.setShader(radial);

        setColor(currentColor);
    }

    private int[] buildHueColors() {
        int n = 13;
        int[] colors = new int[n];
        for (int i = 0; i < n; i++) {
            float hue = (i % (n - 1)) * 360f / (n - 1);
            colors[i] = Color.HSVToColor(new float[]{hue, 1f, 1f});
        }
        return colors;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawCircle(cx, cy, radius, huePaint);
        canvas.drawCircle(cx, cy, radius, satPaint);
        canvas.drawCircle(cx, cy, radius, ringPaint);
        // 选择点
        selFill.setColor(currentColor);
        canvas.drawCircle(selX, selY, dp(11), selFill);
        canvas.drawCircle(selX, selY, dp(11), selStroke);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                getParent().requestDisallowInterceptTouchEvent(true); // 圆盘内禁止外层滚动抢手势
                handleTouch(e.getX(), e.getY(), false);
                return true;
            case MotionEvent.ACTION_UP:
                handleTouch(e.getX(), e.getY(), true);
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
        }
        return super.onTouchEvent(e);
    }

    private void handleTouch(float x, float y, boolean finished) {
        float dx = x - cx, dy = y - cy;
        float dist = (float)Math.sqrt(dx*dx + dy*dy);
        float sat = Math.min(1f, dist / radius);
        // 限制选择点在圆内
        if (dist > radius) { dx = dx / dist * radius; dy = dy / dist * radius; }
        selX = cx + dx;
        selY = cy + dy;
        float hue = (float)Math.toDegrees(Math.atan2(dy, dx));
        if (hue < 0) hue += 360f;
        currentColor = Color.HSVToColor(new float[]{hue, sat, 1f});
        invalidate();
        if (listener != null) listener.onColorChange(currentColor, true, finished);
    }

    private float dp(float d) { return getResources().getDisplayMetrics().density * d; }
}
