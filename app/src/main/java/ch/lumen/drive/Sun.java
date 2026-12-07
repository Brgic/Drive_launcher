package ch.lumen.drive;

import java.util.Calendar;
import java.util.TimeZone;

/** Sonnenauf-/-untergang offline berechnen (NOAA-Näherung, genau auf wenige Minuten). */
final class Sun {
    private Sun() {
    }

    /** true = es ist gerade Nacht am Ort. */
    static boolean isNight(double lat, double lon, long nowMillis) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(nowMillis);
        int doy = c.get(Calendar.DAY_OF_YEAR);
        double minutesUtc = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);

        double g = 2 * Math.PI / 365.0 * (doy - 1 + (minutesUtc / 60.0 - 12) / 24.0);
        double eqTime = 229.18 * (0.000075 + 0.001868 * Math.cos(g) - 0.032077 * Math.sin(g)
                - 0.014615 * Math.cos(2 * g) - 0.040849 * Math.sin(2 * g));
        double decl = 0.006918 - 0.399912 * Math.cos(g) + 0.070257 * Math.sin(g)
                - 0.006758 * Math.cos(2 * g) + 0.000907 * Math.sin(2 * g)
                - 0.002697 * Math.cos(3 * g) + 0.00148 * Math.sin(3 * g);
        double latR = Math.toRadians(lat);
        double cosHa = Math.cos(Math.toRadians(90.833)) / (Math.cos(latR) * Math.cos(decl))
                - Math.tan(latR) * Math.tan(decl);
        if (cosHa > 1) return true;    // Polarnacht
        if (cosHa < -1) return false;  // Mitternachtssonne
        double ha = Math.toDegrees(Math.acos(cosHa));
        double sunrise = 720 - 4 * (lon + ha) - eqTime;  // Minuten UTC
        double sunset = 720 - 4 * (lon - ha) - eqTime;
        double m = minutesUtc;
        sunrise = (sunrise + 1440) % 1440;
        sunset = (sunset + 1440) % 1440;
        if (sunrise < sunset) return m < sunrise || m > sunset;
        return m > sunset && m < sunrise;
    }
}
