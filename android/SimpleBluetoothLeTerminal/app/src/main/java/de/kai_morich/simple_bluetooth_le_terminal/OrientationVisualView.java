package de.kai_morich.simple_bluetooth_le_terminal;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

public class OrientationVisualView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float azimuth;
    private float pitch;
    private float roll;

    public OrientationVisualView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setOrientation(float azimuth, float pitch, float roll) {
        this.azimuth = azimuth;
        this.pitch = pitch;
        this.roll = roll;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float width = getWidth();
        float height = getHeight();
        float cx = width / 2f;
        float compassCy = height * 0.34f;
        float bubbleCy = height * 0.74f;
        float radius = Math.min(width * 0.36f, height * 0.25f);

        drawBackground(canvas, width, height);
        drawCompass(canvas, cx, compassCy, radius);
        drawHorizon(canvas, cx, compassCy, radius * 0.82f);
        drawBubbleLevel(canvas, cx, bubbleCy, radius * 0.78f);
    }

    private void drawBackground(Canvas canvas, float width, float height) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(18, 24, 35));
        rect.set(0, 0, width, height);
        canvas.drawRoundRect(rect, dp(18), dp(18), paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(Color.rgb(54, 66, 88));
        rect.set(dp(1), dp(1), width - dp(1), height - dp(1));
        canvas.drawRoundRect(rect, dp(18), dp(18), paint);
    }

    private void drawCompass(Canvas canvas, float cx, float cy, float radius) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(Color.rgb(72, 92, 120));
        canvas.drawCircle(cx, cy, radius, paint);
        canvas.drawCircle(cx, cy, radius * 0.64f, paint);

        canvas.save();
        canvas.rotate(-azimuth, cx, cy);
        for(int i = 0; i < 24; i++) {
            float angle = (float)Math.toRadians(i * 15);
            float outerX = cx + (float)Math.sin(angle) * radius;
            float outerY = cy - (float)Math.cos(angle) * radius;
            float inner = i % 6 == 0 ? radius - dp(18) : radius - dp(10);
            float innerX = cx + (float)Math.sin(angle) * inner;
            float innerY = cy - (float)Math.cos(angle) * inner;
            paint.setStrokeWidth(i % 6 == 0 ? dp(2) : dp(1));
            paint.setColor(i % 6 == 0 ? Color.rgb(245, 247, 251) : Color.rgb(97, 111, 138));
            canvas.drawLine(innerX, innerY, outerX, outerY, paint);
        }
        canvas.restore();

        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(dp(15));
        paint.setColor(Color.rgb(245, 247, 251));
        canvas.drawText("N", cx, cy - radius + dp(34), paint);
        canvas.drawText("S", cx, cy + radius - dp(22), paint);
        canvas.drawText("E", cx + radius - dp(24), cy + dp(5), paint);
        canvas.drawText("W", cx - radius + dp(24), cy + dp(5), paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(25, 200, 210));
        canvas.save();
        canvas.rotate(azimuth, cx, cy);
        float[] needle = {
                cx, cy - radius * 0.74f,
                cx - dp(8), cy + dp(8),
                cx + dp(8), cy + dp(8)
        };
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, needle.length, needle, 0, null, 0, null, 0, null, 0, 0, paint);
        canvas.restore();

        paint.setColor(Color.rgb(245, 247, 251));
        canvas.drawCircle(cx, cy, dp(5), paint);
    }

    private void drawHorizon(Canvas canvas, float cx, float cy, float radius) {
        float pitchOffset = clamp(pitch, -45f, 45f) / 45f * radius * 0.62f;
        canvas.save();
        canvas.clipRect(cx - radius, cy - radius, cx + radius, cy + radius);
        canvas.rotate(-roll, cx, cy);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(31, 61, 96));
        rect.set(cx - radius * 1.4f, cy - radius * 1.4f + pitchOffset, cx + radius * 1.4f, cy + pitchOffset);
        canvas.drawRect(rect, paint);

        paint.setColor(Color.rgb(74, 89, 68));
        rect.set(cx - radius * 1.4f, cy + pitchOffset, cx + radius * 1.4f, cy + radius * 1.4f + pitchOffset);
        canvas.drawRect(rect, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(3));
        paint.setColor(Color.rgb(255, 159, 67));
        canvas.drawLine(cx - radius * 0.88f, cy + pitchOffset, cx + radius * 0.88f, cy + pitchOffset, paint);
        canvas.restore();

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(Color.rgb(245, 247, 251));
        canvas.drawLine(cx - dp(34), cy, cx - dp(10), cy, paint);
        canvas.drawLine(cx + dp(10), cy, cx + dp(34), cy, paint);
        canvas.drawCircle(cx, cy, dp(3), paint);
    }

    private void drawBubbleLevel(Canvas canvas, float cx, float cy, float radius) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(Color.rgb(72, 92, 120));
        canvas.drawCircle(cx, cy, radius, paint);
        canvas.drawCircle(cx, cy, radius * 0.52f, paint);
        canvas.drawLine(cx - radius, cy, cx + radius, cy, paint);
        canvas.drawLine(cx, cy - radius, cx, cy + radius, paint);

        float bubbleX = cx + clamp(roll, -45f, 45f) / 45f * radius * 0.76f;
        float bubbleY = cy - clamp(pitch, -45f, 45f) / 45f * radius * 0.76f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(69, 192, 118));
        canvas.drawCircle(bubbleX, bubbleY, dp(13), paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        paint.setColor(Color.rgb(245, 247, 251));
        canvas.drawCircle(bubbleX, bubbleY, dp(13), paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(dp(13));
        paint.setColor(Color.rgb(170, 180, 196));
        canvas.drawText("tilt", cx, cy + radius + dp(28), paint);
    }

    private float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
