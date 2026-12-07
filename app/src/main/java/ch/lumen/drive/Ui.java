package ch.lumen.drive;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

/** Farben, Größen und kleine Bausteine. Ruhiger Werks-Look: dunkle Flächen, eine Akzentfarbe. */
final class Ui {
    static boolean night = true;
    static int accent = 0xFF4FA3FF;
    static float density = 1f;
    static float scale = 1f;

    static int bg, card, cardHi, text, textDim, textFaint, line;

    static final Typeface LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);
    static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static final Typeface THIN = Typeface.create("sans-serif-thin", Typeface.NORMAL);
    static final Typeface MONO = Typeface.create("sans-serif-condensed", Typeface.NORMAL);

    private Ui() {
    }

    static void setup(Context c, boolean isNight, int accentColor, int scalePercent) {
        night = isNight;
        accent = accentColor;
        density = c.getResources().getDisplayMetrics().density;
        // Auf 10"-Head-Units (oft 1024x600 bei mdpi) wirkt alles sonst winzig oder riesig:
        // Basisgröße an der kürzeren Bildschirmseite ausrichten (Referenz 600 dp).
        float hDp = Math.min(c.getResources().getDisplayMetrics().heightPixels,
                c.getResources().getDisplayMetrics().widthPixels) / density;
        float auto = Math.max(0.75f, Math.min(1.4f, hDp / 600f));
        scale = auto * scalePercent / 100f;
        if (night) {
            bg = 0xFF07090C;
            card = 0xFF13161B;
            cardHi = 0xFF1C2027;
            text = 0xFFF2F4F7;
            textDim = 0xFF9AA3AE;
            textFaint = 0xFF5D6670;
            line = 0x22FFFFFF;
        } else {
            bg = 0xFFE6E9ED;
            card = 0xFFFFFFFF;
            cardHi = 0xFFF1F3F6;
            text = 0xFF0E1114;
            textDim = 0xFF5A636D;
            textFaint = 0xFF98A1AB;
            line = 0x1A000000;
        }
    }

    /** dp inkl. Skalierung. */
    static int dp(float v) {
        return Math.round(v * density * scale);
    }

    static float sp(float v) {
        return v * scale; // als TypedValue.COMPLEX_UNIT_DIP gesetzt -> folgt nur unserer Skalierung
    }

    static GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    static Drawable cardBg() {
        GradientDrawable g = round(card, 22);
        if (!night) g.setStroke(Math.max(1, dp(1)), line);
        return g;
    }

    /** Hintergrund mit Druck-Effekt. */
    static Drawable pressable(int color, float radiusDp) {
        GradientDrawable base = round(color, radiusDp);
        GradientDrawable mask = round(Color.WHITE, radiusDp);
        int ripple = night ? 0x33FFFFFF : 0x22000000;
        return new RippleDrawable(ColorStateList.valueOf(ripple), base, mask);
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

    static TextView label(Context c, String s) {
        TextView t = text(c, 12, textFaint, MEDIUM);
        t.setText(s.toUpperCase());
        t.setLetterSpacing(0.12f);
        return t;
    }

    /** Runder Knopf mit Symbol (Unicode), z. B. für Play/Pause. */
    static TextView iconButton(Context c, String glyph, float sizeDp, boolean filled) {
        TextView t = new TextView(c);
        t.setText(glyph);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sp(sizeDp * 0.42f));
        t.setTextColor(filled ? (night ? 0xFF000000 : 0xFFFFFFFF) : text);
        t.setIncludeFontPadding(false);
        t.setBackground(pressable(filled ? (night ? 0xFFFFFFFF : 0xFF111418) : cardHi, sizeDp / 2f));
        t.setClickable(true);
        return t;
    }

    static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    static void fade(View v, boolean show) {
        v.setVisibility(show ? View.VISIBLE : View.GONE);
    }
}
