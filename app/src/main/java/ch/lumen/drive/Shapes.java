package ch.lumen.drive;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.animation.OvershootInterpolator;

/** Formen und Bausteine im Stil von Material 3 Expressive. */
final class Shapes {
    private Shapes() {
    }

    /** „Keks“: Kreis mit n weichen Wellen am Rand (wie die M3-Formen Cookie 9 / 12). */
    static Path cookie(int n, float cx, float cy, float r, float amp) {
        Path p = new Path();
        int steps = Math.max(72, n * 12);
        for (int i = 0; i <= steps; i++) {
            double a = 2 * Math.PI * i / steps;
            double rr = r - amp + amp * Math.cos(n * a);
            float x = cx + (float) (rr * Math.cos(a)), y = cy + (float) (rr * Math.sin(a));
            if (i == 0) p.moveTo(x, y);
            else p.lineTo(x, y);
        }
        p.close();
        return p;
    }

    /** Ecken einer Knopfgruppe federnd umformen (Form-Morphing beim Drücken). */
    static void morph(final GradientDrawable g, final View v, float fromDp, float toDp) {
        ValueAnimator va = ValueAnimator.ofFloat(Ui.dp(fromDp), Ui.dp(toDp));
        va.setDuration(320);
        va.setInterpolator(new OvershootInterpolator(2.2f));
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                g.setCornerRadius((float) a.getAnimatedValue());
                v.invalidate();
            }
        });
        va.start();
    }

    /** Bild (Cover) oder Symbol in Keks-Form. */
    static final class CookieImage extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint img = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Matrix m = new Matrix();
        private final int waves;
        private Bitmap bitmap;
        private Drawable icon;
        private Path path;
        private int pw, ph;

        CookieImage(Context c, int waves) {
            super(c);
            this.waves = waves;
        }

        void setColor(int color) {
            fill.setColor(color);
            invalidate();
        }

        void setBitmap(Bitmap b) {
            bitmap = b;
            icon = null;
            img.setShader(b != null ? new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) : null);
            invalidate();
        }

        void setIcon(Drawable d) {
            icon = d;
            bitmap = null;
            img.setShader(null);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            float s = Math.min(w, h);
            if (path == null || pw != w || ph != h) {
                path = cookie(waves, w / 2f, h / 2f, s / 2f, s * 0.04f);
                pw = w;
                ph = h;
            }
            if (bitmap != null) {
                float k = Math.max(w / (float) bitmap.getWidth(), h / (float) bitmap.getHeight());
                m.setScale(k, k);
                m.postTranslate((w - bitmap.getWidth() * k) / 2f, (h - bitmap.getHeight() * k) / 2f);
                img.getShader().setLocalMatrix(m);
                c.drawPath(path, img);
                return;
            }
            c.drawPath(path, fill);
            if (icon != null) {
                int is = Math.round(s * 0.42f);
                int l = (w - is) / 2, t = (h - is) / 2;
                icon.setBounds(l, t, l + is, t + is);
                icon.draw(c);
            }
        }
    }

    /** Wellen-Fortschritt: gewellt bis zum Wert, gerade danach; die Welle läuft, solange Musik spielt. */
    static final class Wave extends View {
        private final Paint on = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint off = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path p = new Path();
        private float value = -1, phase;
        private boolean moving;

        Wave(Context c) {
            super(c);
            on.setStyle(Paint.Style.STROKE);
            on.setStrokeCap(Paint.Cap.ROUND);
            off.setStyle(Paint.Style.STROKE);
            off.setStrokeCap(Paint.Cap.ROUND);
        }

        void setColors(int active, int track) {
            on.setColor(active);
            off.setColor(track);
        }

        void set(float v, boolean playing) {
            value = v;
            moving = playing;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), mid = h / 2f;
            float sw = Math.max(3f, h * 0.3f);
            on.setStrokeWidth(sw);
            off.setStrokeWidth(sw);
            float amp = (h - sw) / 2f * 0.9f, len = h * 2.6f;
            float x1 = value < 0 ? 0 : Math.max(0, Math.min(1, value)) * w;
            float gap = sw * 1.6f;
            if (x1 + gap < w - sw / 2f) c.drawLine(Math.max(sw / 2f, x1 + gap), mid, w - sw / 2f, mid, off);
            if (x1 > sw) {
                p.reset();
                for (float x = sw / 2f; x <= x1; x += 2f) {
                    float y = mid + amp * (float) Math.sin((x / len) * 2 * Math.PI - phase);
                    if (x == sw / 2f) p.moveTo(x, y);
                    else p.lineTo(x, y);
                }
                c.drawPath(p, on);
            }
            if (moving) {
                phase += 0.2f;
                postInvalidateDelayed(40); // schonend: ca. 25 Bilder/s

            }
        }
    }
}
