package it.panda.launcher.ui;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.SystemClock;

/**
 * Filo d'onda sottile che sfuma alle estremità, usato dalla scala della radio. È simulato (non legge l'audio): si muove
 * solo mentre si ascolta e passa con dolcezza da fermo a in movimento.
 */
final class Wave {

    /** Punti con cui è disegnato il filo. */
    private static final int POINTS = 120;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line = new Path();
    private final int rgb;
    private float left, span;
    /** 0 = fermo, 1 = in movimento. */
    private float energy;

    Wave(int color, float density) {
        rgb = color & 0x00FFFFFF;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(1.2f * density);
    }

    void setBounds(float left, float right) {
        this.left = left;
        this.span = right - left;
        paint.setShader(new LinearGradient(left, 0, right, 0,
                new int[]{rgb, 0xFF000000 | rgb, 0xFF000000 | rgb, rgb}, new float[]{0f, 0.28f, 0.72f, 1f},
                Shader.TileMode.CLAMP));
    }

    /** @return true se serve un altro fotogramma */
    boolean draw(Canvas canvas, float y, float maxAmplitude, boolean playing) {
        energy += ((playing ? 1f : 0f) - energy) * 0.08f;
        boolean animating = playing || energy > 0.01f;
        if (!animating) {
            energy = 0f;
        }
        float amplitude = energy * maxAmplitude;
        float time = (SystemClock.uptimeMillis() % 3_600_000L) / 1000f;
        line.rewind();
        for (int i = 0; i <= POINTS; i++) {
            float t = i / (float) POINTS;
            float envelope = (float) Math.sin(Math.PI * t);
            float v = 0.6f * (float) Math.sin(t * 38f - time * 4.2f) + 0.4f * (float) Math.sin(t * 67f + time * 2.9f);
            float py = y + amplitude * envelope * v;
            if (i == 0) {
                line.moveTo(left + t * span, py);
            } else {
                line.lineTo(left + t * span, py);
            }
        }
        canvas.drawPath(line, paint);
        return animating;
    }
}
