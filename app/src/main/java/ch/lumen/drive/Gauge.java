package ch.lumen.drive;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Tacho im Stil von Material 3 Expressive: gewellter Tempo-Bogen in der Primärfarbe,
 * ruhige Restspur mit Abstand, Skala und eine grosse, breite Zahl (Roboto Flex).
 */
final class Gauge extends View {
    private static final float START = 135f, SWEEP = 270f;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint value = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final Path wave = new Path();

    private int max = 200;
    private float shown = 0f, target = 0f, phase = 0f;
    private boolean fix;

    Gauge(Context c) {
        super(c);
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeCap(Paint.Cap.ROUND);
        value.setStyle(Paint.Style.STROKE);
        value.setStrokeCap(Paint.Cap.ROUND);
        value.setStrokeJoin(Paint.Join.ROUND);
        tick.setStrokeCap(Paint.Cap.ROUND);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTypeface(Ui.flex(600, 100));
        big.setTextAlign(Paint.Align.CENTER);
        big.setTypeface(Ui.flex(720, 130));
        unit.setTextAlign(Paint.Align.CENTER);
        unit.setTypeface(Ui.flex(550, 100));
    }

    void setMax(int m) {
        max = Math.max(60, m);
        invalidate();
    }

    void setSpeed(float kmh, boolean hasFix) {
        target = Math.max(0, kmh);
        fix = hasFix;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float size = Math.min(w, h * 1.1f);
        float stroke = size * 0.042f;
        float r = size / 2f - stroke * 1.6f;
        float cx = w / 2f, cy = h / 2f + size * 0.04f;
        oval.set(cx - r, cy - r, cx + r, cy + r);

        shown += (target - shown) * 0.3f;
        boolean animating = Math.abs(target - shown) > 0.3f;
        if (!animating) shown = target;
        float frac = Math.min(1f, shown / max);
        float valSweep = SWEEP * frac;
        float gapDeg = (float) Math.toDegrees(stroke * 2.2f / r);

        // Restspur mit Abstand zum Wert
        track.setColor(Ui.cardHighest);
        track.setStrokeWidth(stroke);
        float tStart = frac > 0.004f ? START + valSweep + gapDeg : START;
        float tSweep = START + SWEEP - tStart;
        if (tSweep > 0.5f) c.drawArc(oval, tStart, tSweep, false, track);

        // gewellter Wert
        if (frac > 0.004f) {
            value.setColor(Ui.primary);
            value.setStrokeWidth(stroke);
            float amp = stroke * 0.42f;
            int n = Math.max(1, Math.round(valSweep / 16f));
            wave.reset();
            int steps = Math.max(12, (int) (valSweep * 1.5f));
            for (int i = 0; i <= steps; i++) {
                float t = i / (float) steps;
                double a = Math.toRadians(START + valSweep * t);
                double rr = r + amp * Math.sin(t * n * 2 * Math.PI - phase);
                float x = cx + (float) (rr * Math.cos(a)), y = cy + (float) (rr * Math.sin(a));
                if (i == 0) wave.moveTo(x, y);
                else wave.lineTo(x, y);
            }
            c.drawPath(wave, value);
        }

        // Skala
        int step = max <= 160 ? 20 : 40;
        label.setTextSize(size * 0.058f);
        label.setColor(Ui.textFaint);
        float tIn = r - stroke * 1.5f;
        for (int v = 0; v <= max; v += 10) {
            double a = Math.toRadians(START + SWEEP * v / (float) max);
            boolean major = v % step == 0;
            float len = major ? stroke * 0.7f : stroke * 0.35f;
            tick.setStrokeWidth(major ? size * 0.009f : size * 0.006f);
            tick.setColor(v <= shown && fix ? Ui.primary : Ui.withAlpha(Ui.textFaint, 0x99));
            c.drawLine(cx + (float) Math.cos(a) * tIn, cy + (float) Math.sin(a) * tIn,
                    cx + (float) Math.cos(a) * (tIn - len), cy + (float) Math.sin(a) * (tIn - len), tick);
            if (major) {
                float lr = tIn - len - size * 0.065f;
                c.drawText(String.valueOf(v), cx + (float) Math.cos(a) * lr,
                        cy + (float) Math.sin(a) * lr + label.getTextSize() * 0.36f, label);
            }
        }

        big.setTextSize(size * 0.3f);
        big.setColor(fix ? Ui.text : Ui.textFaint);
        c.drawText(fix ? String.valueOf(Math.round(target)) : "–", cx, cy + size * 0.1f, big);
        unit.setTextSize(size * 0.056f);
        unit.setColor(Ui.textDim);
        c.drawText("km/h", cx, cy + size * 0.2f, unit);

        if (animating) postInvalidateOnAnimation();
        else if (fix && target > 3f) {
            phase += 0.25f; // die Welle läuft langsam, solange man fährt
            postInvalidateDelayed(50);
        }
    }

    /** Kompass in Keks-Form: Rose dreht mit der Fahrtrichtung, oben fest die Markierung. */
    static final class Compass extends View {
        private final Paint shape = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint deg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sub = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tri = new Path();
        private Path cookie;
        private int cw, ch;
        private float bearing = Float.NaN, shown = 0f;

        Compass(Context c) {
            super(c);
            txt.setTextAlign(Paint.Align.CENTER);
            txt.setTypeface(Ui.flex(700, 100));
            deg.setTextAlign(Paint.Align.CENTER);
            deg.setTypeface(Ui.flex(650, 120));
            sub.setTextAlign(Paint.Align.CENTER);
            sub.setTypeface(Ui.flex(500, 100));
        }

        void setBearing(float b) {
            bearing = b;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = s / 2f;
            if (cookie == null || cw != getWidth() || ch != getHeight()) {
                cookie = Shapes.cookie(12, cx, cy, r, s * 0.03f);
                cw = getWidth();
                ch = getHeight();
            }
            shape.setColor(Ui.cardHi);
            c.drawPath(cookie, shape);

            if (!Float.isNaN(bearing)) {
                float diff = ((bearing - shown + 540f) % 360f) - 180f;
                shown = (shown + diff * 0.3f + 360f) % 360f;
                if (Math.abs(diff) > 0.5f) postInvalidateOnAnimation();
            }
            String[] d = {"N", "O", "S", "W"};
            for (int i = 0; i < 4; i++) {
                double a = Math.toRadians(i * 90 - 90 - shown);
                float tr = r * 0.68f;
                txt.setTextSize(s * (i == 0 ? 0.13f : 0.1f));
                txt.setColor(i == 0 ? Ui.primary : Ui.textFaint);
                c.drawText(d[i], cx + (float) Math.cos(a) * tr,
                        cy + (float) Math.sin(a) * tr + txt.getTextSize() * 0.36f, txt);
            }
            marker.setColor(Ui.primary);
            tri.reset();
            tri.moveTo(cx, cy - r * 0.97f);
            tri.lineTo(cx - s * 0.045f, cy - r * 0.83f);
            tri.lineTo(cx + s * 0.045f, cy - r * 0.83f);
            tri.close();
            c.drawPath(tri, marker);

            deg.setTextSize(s * 0.2f);
            deg.setColor(Ui.text);
            c.drawText(Float.isNaN(bearing) ? "–" : Math.round(bearing) + "°", cx, cy + s * 0.07f, deg);
            sub.setTextSize(s * 0.075f);
            sub.setColor(Ui.textDim);
            c.drawText(Float.isNaN(bearing) ? "im Stand" : name(bearing), cx, cy + s * 0.19f, sub);
        }

        private static String name(float b) {
            String[] n = {"Nord", "Nordost", "Ost", "Südost", "Süd", "Südwest", "West", "Nordwest"};
            return n[Math.round(((b % 360) + 360) % 360 / 45f) % 8];
        }
    }
}
