package de.kai_morich.simple_bluetooth_le_terminal;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * 8 颗 WS2812 的实时模拟显示，带多层辉光、颜色缓动、高光与倒影氛围。
 * 物理排布（与实际灯板一致）：
 *   上排 左→右： 5 6 7 8   （链路索引 4 5 6 7）
 *   下排 左→右： 4 3 2 1   （链路索引 3 2 1 0）
 * 通过 {@link #setColors(int[])} 传入链路顺序 LED0..LED7 的颜色。
 */
public class LedStripView extends View {

    private static final int[] TOP_CHAIN = {4, 5, 6, 7};
    private static final int[] TOP_LABEL = {5, 6, 7, 8};
    private static final int[] BOT_CHAIN = {3, 2, 1, 0};
    private static final int[] BOT_LABEL = {4, 3, 2, 1};

    private final int[] target = new int[8];          // 目标颜色
    private final float[][] cur = new float[8][3];     // 当前缓动颜色 r,g,b

    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private static final float EASE = 0.30f;           // 颜色缓动系数

    public LedStripView(Context c) { super(c); init(); }
    public LedStripView(Context c, AttributeSet a) { super(c, a); init(); }
    public LedStripView(Context c, AttributeSet a, int s) { super(c, a, s); init(); }

    private void init() {
        for (int i = 0; i < 8; i++) target[i] = 0xFF000000;
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setColor(0x40FFFFFF);
        labelPaint.setColor(0xFF8FA3BC);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    /** 传入链路顺序 LED0..LED7 的 ARGB 颜色 */
    public void setColors(int[] chainColors) {
        if (chainColors == null) return;
        for (int i = 0; i < 8 && i < chainColors.length; i++)
            target[i] = chainColors[i] | 0xFF000000;
        invalidate();
    }

    /** Return chain index LED0..LED7 for a touch point, or -1 outside the lamp hit area. */
    public int hitTestLed(float x, float y) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || x < 0 || x > w || y < 0 || y > h) return -1;
        float r = (float) Math.min(w / 10.0, h * 0.155);
        float colW = w / 4f;
        int col = (int)(x / colW);
        if (col < 0) col = 0;
        if (col > 3) col = 3;

        float topY = h * 0.36f;
        float botY = h * 0.72f;
        float cx = colW * (col + 0.5f);
        boolean top = Math.abs(y - topY) <= Math.abs(y - botY);
        float cy = top ? topY : botY;
        float dx = x - cx, dy = y - cy;
        float hitR = Math.max(r * 1.85f, colW * 0.42f);
        if (dx * dx + dy * dy > hitR * hitR) return -1;
        return top ? TOP_CHAIN[col] : BOT_CHAIN[col];
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        // 颜色缓动 → 更灵动顺滑
        boolean settled = true;
        for (int i = 0; i < 8; i++) {
            float tr = Color.red(target[i]), tg = Color.green(target[i]), tb = Color.blue(target[i]);
            cur[i][0] += (tr - cur[i][0]) * EASE;
            cur[i][1] += (tg - cur[i][1]) * EASE;
            cur[i][2] += (tb - cur[i][2]) * EASE;
            if (Math.abs(tr-cur[i][0])>1 || Math.abs(tg-cur[i][1])>1 || Math.abs(tb-cur[i][2])>1) settled = false;
        }

        float w = getWidth(), h = getHeight();
        float r = (float) Math.min(w / 10.0, h * 0.155);
        ringPaint.setStrokeWidth(Math.max(2f, r * 0.08f));
        labelPaint.setTextSize(r * 0.78f);

        float colW = w / 4f;
        float topY = h * 0.36f;
        float botY = h * 0.72f;

        // 呼吸式微脉动，让光晕“活”起来
        float pulse = 0.93f + 0.07f * (float) Math.sin(SystemClock.uptimeMillis() / 420.0);

        // 1) 辉光（含倒影）
        drawRow(canvas, TOP_CHAIN, topY, colW, r, pulse, true);
        drawRow(canvas, BOT_CHAIN, botY, colW, r, pulse, true);
        // 2) 灯芯
        drawRow(canvas, TOP_CHAIN, topY, colW, r, pulse, false);
        drawRow(canvas, BOT_CHAIN, botY, colW, r, pulse, false);
        // 3) 编号
        for (int col = 0; col < 4; col++) {
            float cx = colW * (col + 0.5f);
            canvas.drawText(String.valueOf(TOP_LABEL[col]), cx, topY - r - r * 0.55f, labelPaint);
            canvas.drawText(String.valueOf(BOT_LABEL[col]), cx, botY + r + r * 1.15f, labelPaint);
        }

        if (!settled) postInvalidateOnAnimation();   // 自驱动缓动至稳定
    }

    private void drawRow(Canvas canvas, int[] chain, float cy, float colW, float r, float pulse, boolean glow) {
        for (int col = 0; col < 4; col++) {
            float cx = colW * (col + 0.5f);
            int idx = chain[col];
            int cr = clamp(cur[idx][0]), cg = clamp(cur[idx][1]), cb = clamp(cur[idx][2]);
            int color = 0xFF000000 | (cr<<16) | (cg<<8) | cb;
            int lum = (cr*30 + cg*59 + cb*11) / 100;

            if (glow) {
                if (lum < 4) continue;
                int rgb = color & 0x00FFFFFF;
                // 外层大柔光
                float gR = r * 3.1f * pulse;
                glowPaint.setShader(new RadialGradient(cx, cy, gR,
                        new int[]{ rgb | 0x90000000, rgb | 0x30000000, rgb }, new float[]{0f, 0.4f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, cy, gR, glowPaint);
                // 内层亮核光
                float gR2 = r * 1.7f;
                glowPaint.setShader(new RadialGradient(cx, cy, gR2,
                        new int[]{ whiteHot(cr,cg,cb), rgb | 0x90000000, rgb }, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, cy, gR2, glowPaint);
                // 倒影（向另一行方向的淡光）
                float refY = cy + (chain==TOP_CHAIN ? 1 : -1) * r * 2.6f;
                glowPaint.setShader(new RadialGradient(cx, refY, r * 1.6f,
                        new int[]{ rgb | 0x33000000, rgb }, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, refY, r * 1.6f, glowPaint);
            } else {
                // 玻璃灯芯：白热中心 → 颜色边缘
                corePaint.setShader(new RadialGradient(cx - r*0.18f, cy - r*0.18f, r*1.25f,
                        new int[]{ whiteHot(cr,cg,cb), color, dim(color) }, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                canvas.drawCircle(cx, cy, r, corePaint);
                corePaint.setShader(null);
                canvas.drawCircle(cx, cy, r, ringPaint);
            }
        }
    }

    // 颜色与白色混合，做白热中心高光（亮度越高越白）
    private int whiteHot(int r, int g, int b) {
        int lum = (r*30 + g*59 + b*11) / 100;
        float k = 0.35f + 0.45f * (lum / 255f);   // 越亮中心越白
        int wr = (int)(r + (255 - r) * k);
        int wg = (int)(g + (255 - g) * k);
        int wb = (int)(b + (255 - b) * k);
        return 0xFF000000 | (clamp(wr)<<16) | (clamp(wg)<<8) | clamp(wb);
    }

    private int dim(int color) {
        int r = (int)(Color.red(color) * 0.6f), g = (int)(Color.green(color) * 0.6f), b = (int)(Color.blue(color) * 0.6f);
        return 0xFF000000 | (r<<16) | (g<<8) | b;
    }

    private int clamp(float v) { int i = Math.round(v); return i<0?0:(i>255?255:i); }
}
