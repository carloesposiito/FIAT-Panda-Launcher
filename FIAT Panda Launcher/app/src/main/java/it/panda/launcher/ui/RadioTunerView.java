package it.panda.launcher.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import java.util.Locale;

import it.panda.launcher.R;

/**
 * Sintonizzatore della Home con l'OBD spento, disegnato come uno strumento del quadro: frequenza grande con
 * banda e unità ai lati, poi un filo d'onda sottile e sotto una scala a nastro che scorre sotto una lancetta rossa
 * ferma al centro (le tacche sfumano verso i bordi). L'onda è simulata (non legge
 * l'audio) e si muove solo quando la radio trasmette una frequenza.
 */
public class RadioTunerView extends View {

    private static final float BAND_MIN = 87.5f;
    private static final float BAND_MAX = 108f;
    /** MHz visibili nella larghezza della vista. */
    private static final float SPAN_MHZ = 9f;
    private static final float IDLE_CENTER = 98f;
    private static final long FRAME_MS = 33;

    private final Paint number = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint side = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Maschera dell'alone: lo dissolve in alto, dove il cerchio uscirebbe dalla vista con un taglio netto. */
    private final Paint haloFade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scaleLabel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint baseLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint needle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint needleGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path triangle = new Path();
    private final float density;
    private final Wave wave;
    private final int text, muted, lineStrong, racing, accent;

    /** Testo grande, banda ("FM"/"AM") e unità; banda e unità vuote se la radio è spenta. */
    private String bigText, bandText = "", unitText = "";
    /** Frequenza FM su cui centrare la scala, null se non c'è. */
    private Float targetMhz;
    private float shownMhz = IDLE_CENTER;
    private boolean playing;
    private float downX, downY;
    /** Il dito è sceso sulla frequenza e non si è ancora mosso: al rilascio è un tocco. */
    private boolean tapCandidate;

    public RadioTunerView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        text = context.getColor(R.color.text);
        muted = context.getColor(R.color.muted);
        lineStrong = context.getColor(R.color.line_strong);
        racing = context.getColor(R.color.racing);
        accent = context.getColor(R.color.accent);

        wave = new Wave(accent, density);
        number.setTypeface(Fonts.bold(context));
        number.setTextAlign(Paint.Align.CENTER);
        number.setFontFeatureSettings("tnum");
        side.setTypeface(Fonts.bold(context));
        side.setLetterSpacing(0.08f);
        scaleLabel.setTypeface(Fonts.bold(context));
        scaleLabel.setTextAlign(Paint.Align.CENTER);
        scaleLabel.setFontFeatureSettings("tnum");
        tick.setStrokeCap(Paint.Cap.ROUND);
        baseLine.setStrokeWidth(1.2f * density);
        needle.setColor(racing);
        needle.setStrokeCap(Paint.Cap.ROUND);
        needleGlow.setColor(racing);
        needleGlow.setStrokeCap(Paint.Cap.ROUND);
        bigText = context.getString(R.string.radio_idle);
    }

    /** @param frequency testo letto dalla radio (es. "98.5 MHz" o "1008 kHz"), null se non c'è nulla da mostrare */
    public void setFrequency(String frequency) {
        Float mhz = null;
        String big = getContext().getString(R.string.radio_idle), band = "", unit = "";
        if (frequency != null) {
            boolean khz = frequency.toLowerCase(Locale.ROOT).contains("khz");
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+(?:[.,]\\d+)?").matcher(frequency);
            if (m.find()) {
                float v = Float.parseFloat(m.group().replace(',', '.'));
                if (!khz && v >= BAND_MIN - 0.5f && v <= BAND_MAX + 0.5f) {
                    mhz = Math.max(BAND_MIN, Math.min(BAND_MAX, v));
                    boolean oneDecimal = Math.abs(v * 10 - Math.round(v * 10)) < 0.01f;
                    big = String.format(Locale.ITALIAN, oneDecimal ? "%.1f" : "%.2f", v);
                    band = "FM";
                    unit = "MHz";
                } else {
                    big = m.group();
                    band = khz ? "AM" : "";
                    unit = khz ? "kHz" : "";
                }
            } else {
                big = frequency;
            }
        }
        bigText = big;
        bandText = band;
        unitText = unit;
        targetMhz = mhz;
        playing = frequency != null;
        invalidate();
    }

    /** Margine della scala (e del filo d'onda) su ciascun lato. */
    private float edgeZone() {
        return 68 * density;
    }

    /** Solo la zona della frequenza (in alto) apre l'app radio; il resto non reagisce al dito. */
    private boolean inFrequency(float y) {
        return y <= getHeight() * 0.48f;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent e) {
        float slop = 12 * density;
        boolean moved = Math.abs(e.getX() - downX) > slop || Math.abs(e.getY() - downY) > slop;
        switch (e.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                tapCandidate = inFrequency(e.getY());
                return tapCandidate;
            case android.view.MotionEvent.ACTION_MOVE:
                if (moved) {
                    tapCandidate = false; // un trascinamento non è un tocco
                }
                return true;
            case android.view.MotionEvent.ACTION_UP:
                if (tapCandidate) {
                    performClick();
                }
                tapCandidate = false;
                return true;
            case android.view.MotionEvent.ACTION_CANCEL:
                tapCandidate = false;
                return true;
            default:
                return true;
        }
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (isVisible) {
            invalidate(); // l'animazione vive in onDraw: da nascosta si ferma da sola, qui riparte
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        int rgb = racing & 0x00FFFFFF;
        halo.setShader(new RadialGradient(w / 2f, h * 0.24f, Math.max(1f, w * 0.46f),
                new int[]{0x30000000 | rgb, 0x12000000 | rgb, rgb}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        haloFade.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN));
        haloFade.setShader(new LinearGradient(0, 0, 0, h * 0.34f, 0x00000000, 0xFF000000, Shader.TileMode.CLAMP));
        wave.setBounds(edgeZone(), w - edgeZone()); // larga quanto la scala
        int l = lineStrong & 0x00FFFFFF;
        baseLine.setShader(new LinearGradient(0, 0, w, 0,
                new int[]{l, 0xFF000000 | l, 0xFF000000 | l, l}, new float[]{0f, 0.3f, 0.7f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight(), cx = w / 2f;
        boolean tuned = targetMhz != null;
        boolean animating = false;

        // ---------------------------------------------------------------- frequenza
        // alone rosso, come dietro al tachimetro, che sfuma anche verso l'alto
        int layer = canvas.saveLayer(0, 0, w, h, null);
        canvas.drawCircle(cx, h * 0.24f, w * 0.46f, halo);
        canvas.drawRect(0, 0, w, h * 0.34f, haloFade);
        canvas.restoreToCount(layer);
        float numSize = Math.min(h * 0.34f, w * 0.30f);
        if (bandText.isEmpty() && unitText.isEmpty()) {
            numSize *= 0.62f; // "Radio": scritta più discreta
        }
        number.setTextSize(numSize);
        float maxNum = w * 0.62f;
        float numW = number.measureText(bigText);
        if (numW > maxNum) {
            number.setTextSize(numSize * maxNum / numW);
            numW = maxNum;
        }
        number.setColor(playing ? text : muted);
        float baseY = h * 0.34f;
        canvas.drawText(bigText, cx, baseY, number);
        side.setTextSize(numSize * 0.2f);
        float gap = numSize * 0.14f;
        side.setTextAlign(Paint.Align.RIGHT);
        side.setColor(racing);
        canvas.drawText(bandText, cx - numW / 2f - gap, baseY, side);
        side.setTextAlign(Paint.Align.LEFT);
        side.setColor(muted);
        canvas.drawText(unitText, cx + numW / 2f + gap, baseY, side);

        // ---------------------------------------------------------------- scala a nastro
        float goal = tuned ? targetMhz : IDLE_CENTER;
        shownMhz += (goal - shownMhz) * 0.18f;
        if (Math.abs(goal - shownMhz) > 0.005f) {
            animating = true;
        } else {
            shownMhz = goal;
        }
        float px = w / SPAN_MHZ;
        float lineY = h * 0.83f;
        float dim = tuned ? 1f : 0.45f;
        float sl = edgeZone();
        float sr = w - sl;
        float scaleHalf = (sr - sl) / 2f;
        float left = Math.max(sl, cx + (BAND_MIN - shownMhz) * px);
        float right = Math.min(sr, cx + (BAND_MAX - shownMhz) * px);
        baseLine.setAlpha(Math.round(255 * dim));
        canvas.drawLine(left, lineY, right, lineY, baseLine);
        scaleLabel.setTextSize(h * 0.07f);
        for (int t = 876; t <= 1080; t += 2) { // decimi di MHz: una tacca ogni 0,2
            float x = cx + (t / 10f - shownMhz) * px;
            if (x < sl || x > sr) {
                continue;
            }
            float edge = Math.abs(x - cx) / scaleHalf;
            float alpha = (1f - edge * edge) * dim;
            boolean whole = t % 10 == 0, numbered = t % 20 == 0;
            boolean near = tuned && Math.abs(x - cx) < px * 0.55f;
            tick.setColor(near ? text : (whole ? muted : lineStrong));
            tick.setAlpha(Math.round(255 * alpha));
            tick.setStrokeWidth((numbered ? 2.6f : whole ? 1.9f : 1.3f) * density);
            float len = h * (numbered ? 0.14f : whole ? 0.095f : 0.05f);
            canvas.drawLine(x, lineY, x, lineY - len, tick);
            if (numbered) {
                scaleLabel.setColor(near ? text : muted);
                scaleLabel.setAlpha(Math.round(255 * alpha));
                canvas.drawText(String.valueOf(t / 10), x, lineY + scaleLabel.getTextSize() * 1.35f, scaleLabel);
            }
        }
        // lancetta ferma al centro: rossa con alone se sintonizzata, spenta altrimenti
        float top = lineY - h * 0.21f, bottom = lineY + 3 * density;
        if (tuned) {
            needleGlow.setAlpha(50);
            needleGlow.setStrokeWidth(9 * density);
            canvas.drawLine(cx, top, cx, bottom, needleGlow);
            needleGlow.setAlpha(70);
            needleGlow.setStrokeWidth(5 * density);
            canvas.drawLine(cx, top, cx, bottom, needleGlow);
        }
        needle.setColor(tuned ? racing : lineStrong);
        needle.setStrokeWidth(2.4f * density);
        canvas.drawLine(cx, top, cx, bottom, needle);
        float tri = 6 * density;
        triangle.rewind();
        triangle.moveTo(cx - tri, top - tri * 1.5f);
        triangle.lineTo(cx + tri, top - tri * 1.5f);
        triangle.lineTo(cx, top);
        triangle.close();
        canvas.drawPath(triangle, needle);

        // ---------------------------------------------------------------- filo d'onda, tra frequenza e scala
        if (wave.draw(canvas, h * 0.48f, h * 0.035f, playing)) {
            animating = true;
        }

        if (animating) {
            postInvalidateDelayed(FRAME_MS);
        }
    }
}
