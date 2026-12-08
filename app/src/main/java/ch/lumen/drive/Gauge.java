package ch.lumen.drive;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Runder Tacho im Stil eines Kombiinstruments: Skala, Tempo-Bogen in Akzentfarbe, grosse Zahl. */
final class Gauge extends View {
    private static final float START = 135f, SWEEP = 270f;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint value = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();

    private int max = 200;
    private float shown = 0f, target = 0f;
    private boolean fix;

    Gauge(Context c) {
        super(c);
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeCap(Paint.Cap.ROUND);
        value.setStyle(Paint.Style.STROKE);
        value.setStrokeCap(Paint.Cap.ROUND);
        tick.setStrokeCap(Paint.Cap.ROUND);
        label.setTextAlign(Paint.Align.CENTER);
        label.setTypeface(Ui.MEDIUM);
        big.setTextAlign(Paint.Align.CENTER);
        big.setTypeface(Ui.THIN);
        unit.setTextAlign(Paint.Align.CENTER);
        unit.setTypeface(Ui.MEDIUM);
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
        float size = Math.min(w, h * 1.12f);
        float stroke = size * 0.045f;
        float r = size / 2f - stroke;
        float cx = w / 2f, cy = h / 2f + size * 0.05f;
        oval.set(cx - r, cy - r, cx + r, cy + r);

        track.setColor(Ui.night ? 0x1FFFFFFF : 0x14000000);
        track.setStrokeWidth(stroke);
        c.drawArc(oval, START, SWEEP, false, track);

        // weich nachführen, damit die Anzeige nicht springt
        shown += (target - shown) * 0.35f;
        if (Math.abs(target - shown) > 0.3f) postInvalidateOnAnimation();
        else shown = target;
        float frac = Math.min(1f, shown / max);
        if (frac > 0.002f) {
            value.setColor(Ui.accent);
            value.setStrokeWidth(stroke);
            c.drawArc(oval, START, SWEEP * frac, false, value);
        }

        // Skala: kleine Striche alle 10, Zahlen alle 20/40
        int step = max <= 160 ? 20 : 40;
        label.setTextSize(size * 0.06f);
        label.setColor(Ui.textFaint);
        float tIn = r - stroke * 1.4f;
        for (int v = 0; v <= max; v += 10) {
            double a = Math.toRadians(START + SWEEP * v / (float) max);
            boolean major = v % step == 0;
            float len = major ? stroke * 0.9f : stroke * 0.45f;
            tick.setStrokeWidth(major ? size * 0.008f : size * 0.005f);
            tick.setColor(v <= shown ? Ui.withAlpha(Ui.accent, 0xCC) : (Ui.night ? 0x55FFFFFF : 0x44000000));
            float x1 = cx + (float) Math.cos(a) * tIn, y1 = cy + (float) Math.sin(a) * tIn;
            float x2 = cx + (float) Math.cos(a) * (tIn - len), y2 = cy + (float) Math.sin(a) * (tIn - len);
            c.drawLine(x1, y1, x2, y2, tick);
            if (major) {
                float lr = tIn - len - size * 0.06f;
                c.drawText(String.valueOf(v), cx + (float) Math.cos(a) * lr,
                        cy + (float) Math.sin(a) * lr + label.getTextSize() * 0.35f, label);
            }
        }

        big.setTextSize(size * 0.26f);
        big.setColor(fix ? Ui.text : Ui.textFaint);
        c.drawText(fix ? String.valueOf(Math.round(target)) : "–", cx, cy + size * 0.08f, big);
        unit.setTextSize(size * 0.055f);
        unit.setColor(Ui.textDim);
        c.drawText("km/h", cx, cy + size * 0.18f, unit);
    }

    /** Kompassrose: dreht sich mit der Fahrtrichtung, Spitze oben = Fahrtrichtung. */
    static final class Compass extends View {
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint north = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tri = new Path();
        private float bearing = Float.NaN, shown = 0f;

        Compass(Context c) {
            super(c);
            ring.setStyle(Paint.Style.STROKE);
            txt.setTextAlign(Paint.Align.CENTER);
            txt.setTypeface(Ui.MEDIUM);
            north.setTextAlign(Paint.Align.CENTER);
            north.setTypeface(Ui.MEDIUM);
        }

        void setBearing(float b) {
            bearing = b;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = s / 2f - s * 0.06f;
            ring.setStrokeWidth(s * 0.012f);
            ring.setColor(Ui.night ? 0x33FFFFFF : 0x26000000);
            c.drawCircle(cx, cy, r, ring);

            if (!Float.isNaN(bearing)) {
                float diff = ((bearing - shown + 540f) % 360f) - 180f;
                shown = (shown + diff * 0.3f + 360f) % 360f;
                if (Math.abs(diff) > 0.5f) postInvalidateOnAnimation();
            }
            c.save();
            c.rotate(-shown, cx, cy);
            String[] d = {"N", "O", "S", "W"};
            for (int i = 0; i < 360; i += 30) {
                double a = Math.toRadians(i - 90);
                float in = r - s * (i % 90 == 0 ? 0.1f : 0.06f);
                ring.setColor(Ui.night ? 0x55FFFFFF : 0x44000000);
                c.drawLine(cx + (float) Math.cos(a) * r, cy + (float) Math.sin(a) * r,
                        cx + (float) Math.cos(a) * in, cy + (float) Math.sin(a) * in, ring);
            }
            for (int i = 0; i < 4; i++) {
                double a = Math.toRadians(i * 90 - 90);
                float tr = r - s * 0.2f;
                Paint p = i == 0 ? north : txt;
                p.setTextSize(s * (i == 0 ? 0.15f : 0.12f));
                p.setColor(i == 0 ? Ui.accent : Ui.textDim);
                c.save();
                float x = cx + (float) Math.cos(a) * tr, y = cy + (float) Math.sin(a) * tr;
                c.rotate(shown, x, y); // Buchstaben bleiben aufrecht
                c.drawText(d[i], x, y + p.getTextSize() * 0.36f, p);
                c.restore();
            }
            c.restore();

            // feste Markierung oben = Fahrtrichtung
            marker.setColor(Ui.accent);
            tri.reset();
            tri.moveTo(cx, cy - r - s * 0.02f);
            tri.lineTo(cx - s * 0.05f, cy - r + s * 0.08f);
            tri.lineTo(cx + s * 0.05f, cy - r + s * 0.08f);
            tri.close();
            c.drawPath(tri, marker);
            txt.setTextSize(s * 0.13f);
            txt.setColor(Ui.text);
            c.drawText(Float.isNaN(bearing) ? "–" : Math.round(bearing) + "°", cx, cy + s * 0.05f, txt);
        }
    }
}
