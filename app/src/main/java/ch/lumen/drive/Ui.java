package ch.lumen.drive;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import java.util.HashMap;

/**
 * Material 3 Expressive: aus einer frei wählbaren Akzentfarbe (Seed) wird eine ganze Palette
 * berechnet – Primär, Tertiär (Farbton +60°) und leicht eingefärbte Flächen – für Nacht und Tag.
 * Dazu Roboto Flex als variable Schrift (breite, kräftige Ziffern).
 */
final class Ui {
    static boolean night = true;
    static int seed = 0xFF4CC3E0;
    static int accent;                 // = primary (Kompatibilität)
    static float density = 1f;
    static float scale = 1f;

    // Rollen
    static int primary, onPrimary, primaryC, onPrimaryC;
    static int tertiary, onTertiary, tertiaryC, onTertiaryC;
    static int bg, card, cardHi, cardHighest, text, textDim, textFaint, line;

    static final Typeface LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);
    static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static final Typeface THIN = Typeface.create("sans-serif-thin", Typeface.NORMAL);

    private static Context app;
    private static final HashMap<String, Typeface> flexCache = new HashMap<>();

    private Ui() {
    }

    static void setup(Context c, boolean isNight, int seedColor, int scalePercent) {
        app = c.getApplicationContext();
        night = isNight;
        seed = seedColor | 0xFF000000;
        density = c.getResources().getDisplayMetrics().density;
        float hDp = Math.min(c.getResources().getDisplayMetrics().heightPixels,
                c.getResources().getDisplayMetrics().widthPixels) / density;
        float auto = Math.max(0.75f, Math.min(1.4f, hDp / 600f));
        scale = auto * scalePercent / 100f;

        double[] lch = lch(seed);
        double h = lch[2], c0 = lch[1];
        boolean neutral = c0 < 10;
        double pc = neutral ? 6 : Math.max(32, Math.min(c0, 64));
        double tc = neutral ? 8 : 26;
        double th = (h + 60) % 360;
        double nc = neutral ? 2 : 4, nvc = neutral ? 3 : 7;

        if (night) {
            primary = tone(h, pc, 80);
            onPrimary = tone(h, pc, 20);
            primaryC = tone(h, pc, 30);
            onPrimaryC = tone(h, pc, 92);
            tertiary = tone(th, tc, 82);
            onTertiary = tone(th, tc, 20);
            tertiaryC = tone(th, tc, 30);
            onTertiaryC = tone(th, tc, 92);
            bg = tone(h, nc, 5);
            card = tone(h, nc, 11);
            cardHi = tone(h, nc, 17);
            cardHighest = tone(h, nc, 23);
            text = tone(h, nc, 92);
            textDim = tone(h, nvc, 78);
            textFaint = tone(h, nvc, 58);
            line = 0x22FFFFFF;
        } else {
            primary = tone(h, pc, 40);
            onPrimary = 0xFFFFFFFF;
            primaryC = tone(h, pc, 90);
            onPrimaryC = tone(h, pc, 12);
            tertiary = tone(th, tc, 40);
            onTertiary = 0xFFFFFFFF;
            tertiaryC = tone(th, tc, 90);
            onTertiaryC = tone(th, tc, 12);
            bg = tone(h, nc, 97);
            card = tone(h, nc, 93);
            cardHi = tone(h, nc, 89);
            cardHighest = tone(h, nc, 85);
            text = tone(h, nc, 10);
            textDim = tone(h, nvc, 30);
            textFaint = tone(h, nvc, 48);
            line = 0x1A000000;
        }
        accent = primary;
    }

    // ------------------------------------------------------------ Farbrechnung (CIE L*C*h)

    /** Farbe mit Farbton h, Buntheit c und Helligkeit (Ton) L; Buntheit wird bis in den sRGB-Raum reduziert. */
    static int tone(double h, double c, double l) {
        double hr = Math.toRadians(h);
        for (double cc = c; cc >= 0; cc -= 1) {
            int col = lab(l, cc * Math.cos(hr), cc * Math.sin(hr));
            if (col != 0) return col;
        }
        return lab(l, 0, 0) | 0xFF000000;
    }

    static double[] lch(int argb) {
        double r = lin(((argb >> 16) & 0xFF) / 255.0), g = lin(((argb >> 8) & 0xFF) / 255.0), b = lin((argb & 0xFF) / 255.0);
        double x = (0.4124 * r + 0.3576 * g + 0.1805 * b) / 0.95047;
        double y = 0.2126 * r + 0.7152 * g + 0.0722 * b;
        double z = (0.0193 * r + 0.1192 * g + 0.9505 * b) / 1.08883;
        double fx = f(x), fy = f(y), fz = f(z);
        double L = 116 * fy - 16, A = 500 * (fx - fy), B = 200 * (fy - fz);
        double h = Math.toDegrees(Math.atan2(B, A));
        if (h < 0) h += 360;
        return new double[]{L, Math.hypot(A, B), h};
    }

    /** 0 = ausserhalb des Farbraums. */
    private static int lab(double L, double A, double B) {
        double fy = (L + 16) / 116, fx = fy + A / 500, fz = fy - B / 200;
        double x = 0.95047 * finv(fx), y = finv(fy), z = 1.08883 * finv(fz);
        double r = 3.2406 * x - 1.5372 * y - 0.4986 * z;
        double g = -0.9689 * x + 1.8758 * y + 0.0415 * z;
        double b = 0.0557 * x - 0.2040 * y + 1.0570 * z;
        double e = 0.0005;
        if (r < -e || g < -e || b < -e || r > 1 + e || g > 1 + e || b > 1 + e) return 0;
        return 0xFF000000 | (gam(r) << 16) | (gam(g) << 8) | gam(b);
    }

    private static double lin(double v) {
        return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    private static int gam(double v) {
        v = Math.max(0, Math.min(1, v));
        double s = v <= 0.0031308 ? 12.92 * v : 1.055 * Math.pow(v, 1 / 2.4) - 0.055;
        return (int) Math.round(s * 255);
    }

    private static double f(double t) {
        return t > 216.0 / 24389 ? Math.cbrt(t) : (24389.0 / 27 * t + 16) / 116;
    }

    private static double finv(double t) {
        return t * t * t > 216.0 / 24389 ? t * t * t : (116 * t - 16) / (24389.0 / 27);
    }

    // ------------------------------------------------------------ Schrift

    /** Roboto Flex mit Gewicht und Breite (z. B. 700, 125 für breite, kräftige Ziffern). */
    static Typeface flex(int weight, int width) {
        String key = weight + "/" + width;
        Typeface t = flexCache.get(key);
        if (t != null) return t;
        t = weight >= 600 ? MEDIUM : REGULAR;
        if (Build.VERSION.SDK_INT >= 26 && app != null) {
            try {
                t = new Typeface.Builder(app.getAssets(), "fonts/RobotoFlex.ttf")
                        .setFontVariationSettings("'wght' " + weight + ", 'wdth' " + width)
                        .build();
            } catch (Throwable ignored) {
            }
        }
        flexCache.put(key, t);
        return t;
    }

    // ------------------------------------------------------------ Bausteine

    static int dp(float v) {
        return Math.round(v * density * scale);
    }

    static float sp(float v) {
        return v * scale;
    }

    static GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    /** Ecken einzeln (oben links, oben rechts, unten rechts, unten links) – für Knopfgruppen. */
    static GradientDrawable corners(int color, float tl, float tr, float br, float bl) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        float a = dp(tl), b = dp(tr), c = dp(br), d = dp(bl);
        g.setCornerRadii(new float[]{a, a, b, b, c, c, d, d});
        return g;
    }

    static Drawable cardBg() {
        return round(card, 30);
    }

    static Drawable pressable(int color, float radiusDp) {
        return ripple(round(color, radiusDp), radiusDp);
    }

    static Drawable ripple(GradientDrawable base, float radiusDp) {
        GradientDrawable mask = round(Color.WHITE, radiusDp);
        int r = night ? 0x33FFFFFF : 0x22000000;
        return new RippleDrawable(ColorStateList.valueOf(r), base, mask);
    }

    static TextView text(Context c, float sizeSp, int color, Typeface tf) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sp(sizeSp));
        t.setTextColor(color);
        t.setTypeface(tf);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }

    /** Abschnitts-Titel in Satzschreibung (Expressive: keine Versalien). */
    static TextView label(Context c, String s) {
        TextView t = text(c, 14, textDim, flex(600, 100));
        t.setText(s);
        return t;
    }

    static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    static void fade(View v, boolean show) {
        v.setVisibility(show ? View.VISIBLE : View.GONE);
    }
}
