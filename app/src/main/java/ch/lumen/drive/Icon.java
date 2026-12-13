package ch.lumen.drive;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Schlichte, selbst gezeichnete Symbole (keine Emoji-Abhängigkeit vom Head-Unit-Font). */
final class Icon extends Drawable {
    static final int PLAY = 0, PAUSE = 1, PREV = 2, NEXT = 3, APPS = 4, SETTINGS = 5, RADIO = 6,
            LOCATE = 7, PLUS = 8, MINUS = 9, NAV = 10, MUSIC = 11, PHONE = 12, CAR = 13, BLUETOOTH = 14, CALL = 15, HOME = 16, PIN = 17, CHECK = 18;

    private final int type;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path p = new Path();
    private final RectF r = new RectF();

    Icon(int type, int color) {
        this.type = type;
        fill.setColor(color);
        fill.setStyle(Paint.Style.FILL);
        stroke.setColor(color);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float s = Math.min(b.width(), b.height());
        float x0 = b.exactCenterX() - s / 2f, y0 = b.exactCenterY() - s / 2f;
        stroke.setStrokeWidth(s * 0.085f);
        p.reset();
        switch (type) {
            case PLAY:
                p.moveTo(x0 + s * 0.32f, y0 + s * 0.2f);
                p.lineTo(x0 + s * 0.82f, y0 + s * 0.5f);
                p.lineTo(x0 + s * 0.32f, y0 + s * 0.8f);
                p.close();
                c.drawPath(p, fill);
                break;
            case PAUSE:
                r.set(x0 + s * 0.26f, y0 + s * 0.2f, x0 + s * 0.42f, y0 + s * 0.8f);
                c.drawRoundRect(r, s * 0.04f, s * 0.04f, fill);
                r.offset(s * 0.32f, 0);
                c.drawRoundRect(r, s * 0.04f, s * 0.04f, fill);
                break;
            case PREV:
            case NEXT: {
                boolean next = type == NEXT;
                float dir = next ? 1 : -1, cx = x0 + s / 2f;
                p.moveTo(cx - dir * s * 0.3f, y0 + s * 0.24f);
                p.lineTo(cx + dir * s * 0.12f, y0 + s * 0.5f);
                p.lineTo(cx - dir * s * 0.3f, y0 + s * 0.76f);
                p.close();
                c.drawPath(p, fill);
                float bx = cx + dir * s * 0.2f;
                r.set(bx - s * 0.06f, y0 + s * 0.24f, bx + s * 0.06f, y0 + s * 0.76f);
                c.drawRoundRect(r, s * 0.03f, s * 0.03f, fill);
                break;
            }
            case APPS:
                for (int i = 0; i < 3; i++)
                    for (int j = 0; j < 3; j++)
                        c.drawCircle(x0 + s * (0.25f + 0.25f * i), y0 + s * (0.25f + 0.25f * j), s * 0.075f, fill);
                break;
            case SETTINGS: {
                float cx = x0 + s / 2f, cy = y0 + s / 2f;
                stroke.setStrokeWidth(s * 0.11f);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i;
                    c.drawLine(cx + (float) Math.cos(a) * s * 0.26f, cy + (float) Math.sin(a) * s * 0.26f,
                            cx + (float) Math.cos(a) * s * 0.36f, cy + (float) Math.sin(a) * s * 0.36f, stroke);
                }
                stroke.setStrokeWidth(s * 0.085f);
                c.drawCircle(cx, cy, s * 0.22f, stroke);
                c.drawCircle(cx, cy, s * 0.07f, fill);
                break;
            }
            case RADIO:
                r.set(x0 + s * 0.16f, y0 + s * 0.36f, x0 + s * 0.84f, y0 + s * 0.8f);
                c.drawRoundRect(r, s * 0.08f, s * 0.08f, stroke);
                c.drawLine(x0 + s * 0.3f, y0 + s * 0.34f, x0 + s * 0.7f, y0 + s * 0.18f, stroke);
                c.drawCircle(x0 + s * 0.62f, y0 + s * 0.58f, s * 0.09f, fill);
                c.drawLine(x0 + s * 0.28f, y0 + s * 0.52f, x0 + s * 0.44f, y0 + s * 0.52f, stroke);
                c.drawLine(x0 + s * 0.28f, y0 + s * 0.65f, x0 + s * 0.44f, y0 + s * 0.65f, stroke);
                break;
            case LOCATE:
                p.moveTo(x0 + s * 0.5f, y0 + s * 0.14f);
                p.lineTo(x0 + s * 0.8f, y0 + s * 0.84f);
                p.lineTo(x0 + s * 0.5f, y0 + s * 0.68f);
                p.lineTo(x0 + s * 0.2f, y0 + s * 0.84f);
                p.close();
                c.drawPath(p, fill);
                break;
            case PLUS:
                c.drawLine(x0 + s * 0.25f, y0 + s * 0.5f, x0 + s * 0.75f, y0 + s * 0.5f, stroke);
                c.drawLine(x0 + s * 0.5f, y0 + s * 0.25f, x0 + s * 0.5f, y0 + s * 0.75f, stroke);
                break;
            case MINUS:
                c.drawLine(x0 + s * 0.25f, y0 + s * 0.5f, x0 + s * 0.75f, y0 + s * 0.5f, stroke);
                break;
            case NAV:
                p.moveTo(x0 + s * 0.16f, y0 + s * 0.46f);
                p.lineTo(x0 + s * 0.84f, y0 + s * 0.16f);
                p.lineTo(x0 + s * 0.54f, y0 + s * 0.84f);
                p.lineTo(x0 + s * 0.46f, y0 + s * 0.54f);
                p.close();
                c.drawPath(p, fill);
                break;
            case MUSIC:
                c.drawCircle(x0 + s * 0.32f, y0 + s * 0.72f, s * 0.12f, fill);
                c.drawCircle(x0 + s * 0.72f, y0 + s * 0.64f, s * 0.12f, fill);
                c.drawLine(x0 + s * 0.42f, y0 + s * 0.72f, x0 + s * 0.42f, y0 + s * 0.24f, stroke);
                c.drawLine(x0 + s * 0.82f, y0 + s * 0.64f, x0 + s * 0.82f, y0 + s * 0.16f, stroke);
                c.drawLine(x0 + s * 0.42f, y0 + s * 0.24f, x0 + s * 0.82f, y0 + s * 0.16f, stroke);
                break;
            case PHONE:
                r.set(x0 + s * 0.3f, y0 + s * 0.12f, x0 + s * 0.7f, y0 + s * 0.88f);
                c.drawRoundRect(r, s * 0.08f, s * 0.08f, stroke);
                c.drawLine(x0 + s * 0.45f, y0 + s * 0.76f, x0 + s * 0.55f, y0 + s * 0.76f, stroke);
                break;
            case BLUETOOTH:
                p.moveTo(x0 + s * 0.3f, y0 + s * 0.32f);
                p.lineTo(x0 + s * 0.7f, y0 + s * 0.68f);
                p.lineTo(x0 + s * 0.5f, y0 + s * 0.86f);
                p.lineTo(x0 + s * 0.5f, y0 + s * 0.14f);
                p.lineTo(x0 + s * 0.7f, y0 + s * 0.32f);
                p.lineTo(x0 + s * 0.3f, y0 + s * 0.68f);
                c.drawPath(p, stroke);
                break;
            case CALL:
                // Telefonhörer
                p.moveTo(x0 + s * 0.26f, y0 + s * 0.18f);
                p.lineTo(x0 + s * 0.38f, y0 + s * 0.16f);
                p.lineTo(x0 + s * 0.46f, y0 + s * 0.34f);
                p.lineTo(x0 + s * 0.38f, y0 + s * 0.42f);
                p.quadTo(x0 + s * 0.46f, y0 + s * 0.56f, x0 + s * 0.58f, y0 + s * 0.62f);
                p.lineTo(x0 + s * 0.66f, y0 + s * 0.54f);
                p.lineTo(x0 + s * 0.84f, y0 + s * 0.62f);
                p.lineTo(x0 + s * 0.82f, y0 + s * 0.74f);
                p.quadTo(x0 + s * 0.78f, y0 + s * 0.84f, x0 + s * 0.66f, y0 + s * 0.84f);
                p.quadTo(x0 + s * 0.16f, y0 + s * 0.74f, x0 + s * 0.16f, y0 + s * 0.34f);
                p.quadTo(x0 + s * 0.16f, y0 + s * 0.22f, x0 + s * 0.26f, y0 + s * 0.18f);
                p.close();
                c.drawPath(p, fill);
                break;
            case HOME:
                p.moveTo(x0 + s * 0.18f, y0 + s * 0.48f);
                p.lineTo(x0 + s * 0.5f, y0 + s * 0.2f);
                p.lineTo(x0 + s * 0.82f, y0 + s * 0.48f);
                c.drawPath(p, stroke);
                p.reset();
                p.moveTo(x0 + s * 0.28f, y0 + s * 0.42f);
                p.lineTo(x0 + s * 0.28f, y0 + s * 0.8f);
                p.lineTo(x0 + s * 0.72f, y0 + s * 0.8f);
                p.lineTo(x0 + s * 0.72f, y0 + s * 0.42f);
                c.drawPath(p, stroke);
                break;
            case PIN:
                p.moveTo(x0 + s * 0.5f, y0 + s * 0.88f);
                p.cubicTo(x0 + s * 0.2f, y0 + s * 0.55f, x0 + s * 0.2f, y0 + s * 0.12f, x0 + s * 0.5f, y0 + s * 0.12f);
                p.cubicTo(x0 + s * 0.8f, y0 + s * 0.12f, x0 + s * 0.8f, y0 + s * 0.55f, x0 + s * 0.5f, y0 + s * 0.88f);
                p.close();
                c.drawPath(p, fill);
                break;
            case CHECK:
                stroke.setStrokeWidth(s * 0.11f);
                p.moveTo(x0 + s * 0.22f, y0 + s * 0.52f);
                p.lineTo(x0 + s * 0.42f, y0 + s * 0.72f);
                p.lineTo(x0 + s * 0.8f, y0 + s * 0.3f);
                c.drawPath(p, stroke);
                break;
            case CAR:
                r.set(x0 + s * 0.14f, y0 + s * 0.44f, x0 + s * 0.86f, y0 + s * 0.72f);
                c.drawRoundRect(r, s * 0.08f, s * 0.08f, stroke);
                p.moveTo(x0 + s * 0.24f, y0 + s * 0.44f);
                p.lineTo(x0 + s * 0.34f, y0 + s * 0.24f);
                p.lineTo(x0 + s * 0.66f, y0 + s * 0.24f);
                p.lineTo(x0 + s * 0.76f, y0 + s * 0.44f);
                c.drawPath(p, stroke);
                c.drawCircle(x0 + s * 0.3f, y0 + s * 0.8f, s * 0.07f, fill);
                c.drawCircle(x0 + s * 0.7f, y0 + s * 0.8f, s * 0.07f, fill);
                break;
        }
    }

    int type() {
        return type;
    }

    @Override
    public void setAlpha(int a) {
        fill.setAlpha(a);
        stroke.setAlpha(a);
    }

    @Override
    public void setColorFilter(ColorFilter cf) {
        fill.setColorFilter(cf);
        stroke.setColorFilter(cf);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
