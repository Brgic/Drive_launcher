package ch.lumen.drive;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Lumen-Logo „Lichtspalt“: eine Kachel, die einen keilförmigen Spalt Licht freigibt.
 * Als Vektor gezeichnet, damit der Spalt immer die aktuelle Akzentfarbe trägt.
 * Masse aus der Vorlage (184er-Raster): Ecken r 40, Spalt links bei x 107,
 * rechte Kante von x 128 (oben) schräg nach aussen, rechtes Feld endet unten bei y 168.
 */
final class Logo extends View {
    private static final float S = 184f;
    private final Paint tile = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final Path right = new Path();
    private final RectF r = new RectF();

    Logo(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_SOFTWARE, null); // saubere Kanten beim Zuschneiden auf alten GPUs
    }

    @Override
    protected void onDraw(Canvas c) {
        float size = Math.min(getWidth() - getPaddingLeft() - getPaddingRight(),
                getHeight() - getPaddingTop() - getPaddingBottom());
        if (size <= 0) return;
        float k = size / S;
        float ox = getPaddingLeft() + (getWidth() - getPaddingLeft() - getPaddingRight() - size) / 2f;
        float oy = getPaddingTop() + (getHeight() - getPaddingTop() - getPaddingBottom() - size) / 2f;

        // Kachel hell auf dunklem Grund, dunkel auf hellem Grund
        tile.setColor(Ui.night ? 0xFFEDEBE7 : 0xFF15181D);
        light.setColor(Ui.seed); // Spalt in der gewählten Akzentfarbe selbst

        c.save();
        c.translate(ox, oy);
        c.scale(k, k);
        r.set(0, 0, S, S);
        clip.reset();
        clip.addRoundRect(r, 40, 40, Path.Direction.CW);
        c.clipPath(clip);

        c.drawRect(0, 0, S, S, light);          // Licht
        c.drawRect(0, 0, 107, S, tile);         // linkes Feld
        right.reset();                          // rechtes Feld mit schräger Kante
        right.moveTo(128, 0);
        right.lineTo(S, 0);
        right.lineTo(S, 168);
        right.lineTo(128 + 0.2667f * 168, 168);
        right.close();
        c.drawPath(right, tile);
        c.restore();
    }
}
