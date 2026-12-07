package ch.lumen.drive;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;

/**
 * GPS-Daten für Tacho, Höhe, Kompass und Tripzähler.
 * Der Trip läuft weiter, solange der Launcher läuft, und wird gespeichert.
 */
final class Gps implements LocationListener {
    interface Listener {
        void onGps(Gps g);
    }

    private final Context ctx;
    private final Prefs prefs;
    private final SharedPreferences sp;
    private final LocationManager lm;
    private Listener listener;
    private boolean running;

    Location last;          // letzte gültige Position
    float speedKmh;         // korrigiert
    double altitude = Double.NaN;
    float bearing = Float.NaN;
    long lastFixAt;         // elapsedRealtime

    // Trip
    double tripMeters;
    long tripMillis;        // Fahrzeit (nur in Bewegung)
    private long lastMoveTick;

    // 0–100
    static final int SPRINT_IDLE = 0, SPRINT_ARMED = 1, SPRINT_RUNNING = 2;
    int sprintState = SPRINT_IDLE;
    private long sprintStart;
    float sprintLast = -1;  // Sekunden der letzten Messung
    float sprintBest = -1;

    Gps(Context c, Prefs prefs) {
        ctx = c.getApplicationContext();
        this.prefs = prefs;
        sp = ctx.getSharedPreferences("trip", Context.MODE_PRIVATE);
        lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        tripMeters = Double.longBitsToDouble(sp.getLong("m", 0));
        tripMillis = sp.getLong("t", 0);
        sprintBest = sp.getFloat("best", -1);
    }

    void setListener(Listener l) {
        listener = l;
    }

    boolean hasFix() {
        return last != null && SystemClock.elapsedRealtime() - lastFixAt < 10_000;
    }

    @SuppressLint("MissingPermission")
    void start() {
        if (running || lm == null) return;
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this, Looper.getMainLooper());
            }
            running = true;
            Location l = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (l == null && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                l = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            }
            if (l != null && last == null) {
                last = l;
                if (l.hasAltitude()) altitude = l.getAltitude();
            }
        } catch (SecurityException | IllegalArgumentException e) {
            running = false;
        }
    }

    void stop() {
        if (!running) return;
        try {
            lm.removeUpdates(this);
        } catch (Exception ignored) {
        }
        running = false;
        save();
    }

    void resetTrip() {
        tripMeters = 0;
        tripMillis = 0;
        sprintLast = -1;
        save();
        if (listener != null) listener.onGps(this);
    }

    void resetBest() {
        sprintBest = -1;
        save();
    }

    private void save() {
        sp.edit().putLong("m", Double.doubleToLongBits(tripMeters)).putLong("t", tripMillis)
                .putFloat("best", sprintBest).apply();
    }

    @Override
    public void onLocationChanged(Location l) {
        long now = SystemClock.elapsedRealtime();
        float raw = l.hasSpeed() ? l.getSpeed() * 3.6f : 0f;
        if (!l.hasSpeed() && last != null && lastFixAt > 0) {
            float dt = (now - lastFixAt) / 1000f;
            if (dt > 0.3f && dt < 5f) raw = last.distanceTo(l) / dt * 3.6f;
        }
        float kmh = raw * (1f + prefs.speedOffset() / 100f);
        if (kmh < 2f) kmh = 0f; // GPS-Zittern im Stand ausblenden

        boolean accurate = !l.hasAccuracy() || l.getAccuracy() < 30f;
        if (last != null && accurate && kmh >= 3f) {
            float d = last.distanceTo(l);
            if (d < 200f) tripMeters += d; // Sprünge verwerfen
        }
        if (kmh >= 3f) {
            if (lastMoveTick > 0) tripMillis += Math.min(5000, now - lastMoveTick);
            lastMoveTick = now;
        } else {
            lastMoveTick = 0;
        }

        updateSprint(kmh, now);

        speedKmh = kmh;
        if (l.hasAltitude()) altitude = l.getAltitude();
        if (l.hasBearing() && kmh >= 5f) bearing = l.getBearing();
        last = l;
        lastFixAt = now;
        if (Math.random() < 0.05) {
            save();
            prefs.lastPos(l.getLatitude(), l.getLongitude());
        }
        if (listener != null) listener.onGps(this);
    }

    private void updateSprint(float kmh, long now) {
        switch (sprintState) {
            case SPRINT_IDLE:
                if (kmh < 1f) sprintState = SPRINT_ARMED;
                break;
            case SPRINT_ARMED:
                if (kmh >= 3f) {
                    sprintState = SPRINT_RUNNING;
                    sprintStart = now;
                }
                break;
            case SPRINT_RUNNING:
                float t = (now - sprintStart) / 1000f;
                if (kmh >= 100f) {
                    sprintLast = t;
                    if (sprintBest < 0 || t < sprintBest) sprintBest = t;
                    sprintState = SPRINT_IDLE;
                    save();
                } else if (kmh < 1f) {
                    sprintState = SPRINT_ARMED;   // abgebrochen, neuer Versuch ab Stillstand
                } else if (t > 40f) {
                    sprintState = SPRINT_IDLE;    // zu langsam – keine Messung
                }
                break;
        }
    }

    float sprintRunning() {
        return sprintState == SPRINT_RUNNING ? (SystemClock.elapsedRealtime() - sprintStart) / 1000f : -1;
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {
    }

    @Override
    public void onProviderEnabled(String provider) {
    }

    @Override
    public void onProviderDisabled(String provider) {
    }

    static String compass(float deg) {
        if (Float.isNaN(deg)) return "–";
        String[] d = {"N", "NO", "O", "SO", "S", "SW", "W", "NW"};
        return d[Math.round(((deg % 360) + 360) % 360 / 45f) % 8];
    }
}
