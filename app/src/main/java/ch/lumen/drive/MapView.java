package ch.lumen.drive;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Eigene, schlanke Live-Karte (OpenStreetMap-Daten über CARTO-Kacheln).
 * Folgt der Position, dreht optional in Fahrtrichtung, zoomt je nach Tempo.
 * Bereits geladene Kacheln liegen auf dem Gerät und funktionieren offline.
 */
final class MapView extends View {
    interface Callbacks {
        void onMapTap();

        void onFollowChanged(boolean follow);
    }

    private static final int MIN_Z = 3, MAX_Z = 19;
    private static final long DISK_LIMIT = 150L * 1024 * 1024;

    private final Paint tilePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint arrowFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint attrib = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();
    private final Rect dst = new Rect();
    private final RectF tmp = new RectF();

    private final LruCache<String, Bitmap> mem;
    private final HashSet<String> loading = new HashSet<>();
    private final HashSet<String> failed = new HashSet<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final File cacheDir;
    private final GestureDetector gestures;

    private Callbacks cb;
    private boolean night = true;
    private boolean headingUp = true;
    private boolean autoZoom = true;

    private int zoom = 16;
    private double centerLat, centerLon;   // Kartenmitte
    private double posLat = Double.NaN, posLon;
    private float heading = 0f;             // angezeigt (geglättet)
    private float speedKmh = 0f;
    private boolean follow = true;
    private boolean hasFix;
    private int tilePx;

    MapView(Context c) {
        super(c);
        cacheDir = new File(c.getCacheDir(), "tiles");
        int maxKb = (int) (Runtime.getRuntime().maxMemory() / 1024 / 8);
        mem = new LruCache<String, Bitmap>(maxKb) {
            @Override
            protected int sizeOf(String k, Bitmap b) {
                return b.getByteCount() / 1024;
            }
        };
        tilePx = Math.round(256 * c.getResources().getDisplayMetrics().density);
        if (tilePx < 256) tilePx = 256;
        arrowFill.setStyle(Paint.Style.FILL);
        arrowStroke.setStyle(Paint.Style.STROKE);
        arrowStroke.setColor(Color.WHITE);
        arrowStroke.setStrokeJoin(Paint.Join.ROUND);
        attrib.setTextSize(Ui.dp(9));
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (cb != null) cb.onMapTap();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                zoomBy(1);
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                pan(dx, dy);
                return true;
            }
        });
        new Thread(new Runnable() {
            @Override
            public void run() {
                trimDisk();
            }
        }, "tile-trim").start();
    }

    void setCallbacks(Callbacks c) {
        cb = c;
    }

    void configure(boolean night, int accent, boolean headingUp, boolean autoZoom, int zoom) {
        if (this.night != night) {
            mem.evictAll();
            failed.clear();
        }
        this.night = night;
        this.headingUp = headingUp;
        this.autoZoom = autoZoom;
        this.zoom = clampZ(zoom);
        arrowFill.setColor(accent);
        halo.setColor(Ui.withAlpha(accent, 0x40));
        attrib.setColor(night ? 0x99FFFFFF : 0x99000000);
        invalidate();
    }

    void setStart(double lat, double lon, boolean known) {
        centerLat = lat;
        centerLon = lon;
        if (!known) zoom = 8;
        invalidate();
    }

    int zoom() {
        return zoom;
    }

    boolean following() {
        return follow;
    }

    void setFollow(boolean f) {
        follow = f;
        if (f && !Double.isNaN(posLat)) {
            centerLat = posLat;
            centerLon = posLon;
        }
        if (cb != null) cb.onFollowChanged(f);
        invalidate();
    }

    void zoomBy(int d) {
        zoom = clampZ(zoom + d);
        invalidate();
    }

    /** Neue GPS-Position. bearing NaN = unbekannt (im Stand). */
    void update(double lat, double lon, float bearing, float kmh, boolean fix) {
        posLat = lat;
        posLon = lon;
        speedKmh = kmh;
        hasFix = fix;
        if (!Float.isNaN(bearing)) {
            float diff = ((bearing - heading + 540f) % 360f) - 180f;
            heading = (heading + diff * 0.6f + 360f) % 360f;
        }
        if (follow) {
            centerLat = lat;
            centerLon = lon;
            if (autoZoom && fix) {
                int z = kmh > 100 ? 14 : kmh > 60 ? 15 : kmh > 25 ? 16 : 17;
                if (Math.abs(z - zoom) >= 1) zoom = z;
            }
        }
        invalidate();
    }

    private void pan(float dx, float dy) {
        if (follow) setFollow(false);
        double scale = tilePx * Math.pow(2, zoom);
        double rot = useRotation() ? Math.toRadians(heading) : 0;
        double cos = Math.cos(rot), sin = Math.sin(rot);
        double wx = dx * cos - dy * sin, wy = dx * sin + dy * cos;
        double px = lonToX(centerLon) * scale + wx;
        double py = latToY(centerLat) * scale + wy;
        centerLon = xToLon(px / scale);
        centerLat = yToLat(py / scale);
        invalidate();
    }

    private boolean useRotation() {
        return headingUp && follow && hasFix;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        getParent().requestDisallowInterceptTouchEvent(true);
        return gestures.onTouchEvent(e) || super.onTouchEvent(e);
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        c.drawColor(night ? 0xFF0F1215 : 0xFFF2EFE9);
        if (w == 0 || h == 0) return;

        // Ankerpunkt: im Folgemodus mit Fahrtrichtung oben etwas unterhalb der Mitte
        float ax = w / 2f, ay = useRotation() ? h * 0.66f : h / 2f;
        double scale = tilePx * Math.pow(2, zoom);
        double cx = lonToX(centerLon) * scale, cy = latToY(centerLat) * scale;

        c.save();
        if (useRotation()) c.rotate(-heading, ax, ay);
        double radius = Math.hypot(Math.max(ax, w - ax), Math.max(ay, h - ay)) + tilePx;
        int n = 1 << zoom;
        int tx0 = (int) Math.floor((cx - radius) / tilePx), tx1 = (int) Math.floor((cx + radius) / tilePx);
        int ty0 = (int) Math.floor((cy - radius) / tilePx), ty1 = (int) Math.floor((cy + radius) / tilePx);
        for (int ty = ty0; ty <= ty1; ty++) {
            if (ty < 0 || ty >= n) continue;
            for (int tx = tx0; tx <= tx1; tx++) {
                int wx = ((tx % n) + n) % n;
                int left = (int) Math.round(tx * (double) tilePx - cx + ax);
                int top = (int) Math.round(ty * (double) tilePx - cy + ay);
                dst.set(left, top, left + tilePx, top + tilePx);
                Bitmap b = tile(zoom, wx, ty);
                if (b != null) {
                    c.drawBitmap(b, null, dst, tilePaint);
                } else {
                    drawFallback(c, zoom, wx, ty, dst);
                }
            }
        }

        // eigene Position
        if (!Double.isNaN(posLat)) {
            float px = (float) (lonToX(posLon) * scale - cx + ax);
            float py = (float) (latToY(posLat) * scale - cy + ay);
            c.save();
            c.rotate(Float.isNaN(heading) ? 0 : heading, px, py);
            drawArrow(c, px, py);
            c.restore();
        }
        c.restore();

        String a = "© OpenStreetMap © CARTO";
        c.drawText(a, w - attrib.measureText(a) - Ui.dp(10), h - Ui.dp(8), attrib);
    }

    private void drawArrow(Canvas c, float x, float y) {
        float s = Ui.dp(15);
        if (!hasFix) {
            arrowFill.setAlpha(140);
        } else {
            arrowFill.setAlpha(255);
        }
        c.drawCircle(x, y, s * 2.1f, halo);
        arrow.reset();
        arrow.moveTo(x, y - s);
        arrow.lineTo(x + s * 0.78f, y + s * 0.85f);
        arrow.lineTo(x, y + s * 0.45f);
        arrow.lineTo(x - s * 0.78f, y + s * 0.85f);
        arrow.close();
        arrowStroke.setStrokeWidth(Ui.dp(3));
        c.drawPath(arrow, arrowStroke);
        c.drawPath(arrow, arrowFill);
    }

    /** Grössere Kachel der tieferen Zoomstufe hochskaliert zeigen, solange die eigentliche lädt. */
    private void drawFallback(Canvas c, int z, int x, int y, Rect d) {
        for (int up = 1; up <= 3 && z - up >= MIN_Z; up++) {
            int f = 1 << up;
            Bitmap b = mem.get(key(z - up, x / f, y / f));
            if (b == null) continue;
            int sub = b.getWidth() / f;
            int sx = (x % f) * sub, sy = (y % f) * sub;
            Rect src = new Rect(sx, sy, sx + sub, sy + sub);
            c.drawBitmap(b, src, d, tilePaint);
            return;
        }
    }

    // ------------------------------------------------------------ Kacheln

    private String key(int z, int x, int y) {
        return (night ? "d" : "l") + "/" + z + "/" + x + "/" + y;
    }

    private Bitmap tile(final int z, final int x, final int y) {
        final String k = key(z, x, y);
        Bitmap b = mem.get(k);
        if (b != null || loading.contains(k) || failed.contains(k)) return b;
        loading.add(k);
        final boolean dark = night;
        pool.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap bm = load(dark, z, x, y);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        loading.remove(k);
                        if (bm != null) {
                            mem.put(k, bm);
                            invalidate();
                        } else {
                            failed.add(k);
                            // später erneut versuchen (z. B. wenn wieder Netz da ist)
                            main.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    failed.remove(k);
                                }
                            }, 30_000);
                        }
                    }
                });
            }
        });
        return null;
    }

    private Bitmap load(boolean dark, int z, int x, int y) {
        File f = new File(cacheDir, (dark ? "d" : "l") + "/" + z + "/" + x + "/" + y + ".png");
        if (f.isFile()) {
            Bitmap b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) {
                // alte Kacheln (> 30 Tage) im Hintergrund erneuern, aber sofort anzeigen
                if (System.currentTimeMillis() - f.lastModified() < 30L * 86400000L) return b;
                Bitmap fresh = download(dark, z, x, y, f);
                return fresh != null ? fresh : b;
            }
        }
        return download(dark, z, x, y, f);
    }

    private Bitmap download(boolean dark, int z, int x, int y, File target) {
        HttpURLConnection con = null;
        try {
            String sub = "abcd".substring((x + y) % 4, (x + y) % 4 + 1);
            String style = dark ? "dark_all" : "rastertiles/voyager";
            URL u = new URL(String.format(Locale.US, "https://%s.basemaps.cartocdn.com/%s/%d/%d/%d@2x.png",
                    sub, style, z, x, y));
            con = (HttpURLConnection) u.openConnection();
            con.setConnectTimeout(5000);
            con.setReadTimeout(8000);
            con.setRequestProperty("User-Agent", "LumenDrive/1.0 (Android head unit launcher)");
            if (con.getResponseCode() != 200) return null;
            File parent = target.getParentFile();
            if (parent != null) parent.mkdirs();
            File part = new File(target.getPath() + ".part");
            try (InputStream in = con.getInputStream(); OutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[16384];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            }
            Bitmap b = BitmapFactory.decodeFile(part.getPath());
            if (b == null) {
                part.delete();
                return null;
            }
            if (!part.renameTo(target)) part.delete();
            return b;
        } catch (Throwable t) {
            return null;
        } finally {
            if (con != null) con.disconnect();
        }
    }

    /** Kachel-Cache auf etwa 150 MB begrenzen (älteste zuerst löschen). */
    private void trimDisk() {
        try {
            java.util.ArrayList<File> all = new java.util.ArrayList<>();
            collect(cacheDir, all);
            long total = 0;
            for (File f : all) total += f.length();
            if (total < DISK_LIMIT) return;
            java.util.Collections.sort(all, new java.util.Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(a.lastModified(), b.lastModified());
                }
            });
            for (File f : all) {
                if (total < DISK_LIMIT * 0.8) break;
                total -= f.length();
                f.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void collect(File dir, java.util.List<File> out) {
        File[] l = dir.listFiles();
        if (l == null) return;
        for (File f : l) {
            if (f.isDirectory()) collect(f, out);
            else out.add(f);
        }
    }

    // ------------------------------------------------------------ Web-Mercator (0..1)

    private static double lonToX(double lon) {
        return (lon + 180.0) / 360.0;
    }

    private static double latToY(double lat) {
        double l = Math.max(-85.05, Math.min(85.05, lat));
        double r = Math.toRadians(l);
        return (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2;
    }

    private static double xToLon(double x) {
        return x * 360.0 - 180.0;
    }

    private static double yToLat(double y) {
        double n = Math.PI - 2 * Math.PI * y;
        return Math.toDegrees(Math.atan(Math.sinh(n)));
    }

    private static int clampZ(int z) {
        return Math.max(MIN_Z, Math.min(MAX_Z, z));
    }

    void shutdown() {
        pool.shutdownNow();
    }
}
