package ch.lumen.drive;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * Wetter von Open-Meteo (kein Konto nötig). Bei jedem Abruf wird die Stundenvorhersage für 7 Tage
 * gespeichert. Ohne Internet zeigt der Launcher den Wert der aktuellen Stunde aus dieser Vorhersage.
 */
final class Weather {
    final int tempC;
    final int code;
    final boolean day;
    final boolean offline;     // aus gespeicherter Vorhersage
    final long forecastAge;    // ms seit dem Abruf

    private Weather(int t, int code, boolean day, boolean offline, long age) {
        this.tempC = t;
        this.code = code;
        this.day = day;
        this.offline = offline;
        this.forecastAge = age;
    }

    private static final long MAX_AGE = 7L * 86400_000L;

    /** Hintergrund-Thread. Erst online, sonst gespeicherte Vorhersage, sonst null. */
    static Weather get(Context c, double lat, double lon) {
        SharedPreferences sp = c.getSharedPreferences("weather", Context.MODE_PRIVATE);
        String json = download(lat, lon);
        if (json != null) {
            Weather w = parseCurrent(json);
            if (w != null) {
                sp.edit().putString("json", json).putLong("at", System.currentTimeMillis()).apply();
                return w;
            }
        }
        String cached = sp.getString("json", null);
        long at = sp.getLong("at", 0);
        if (cached == null || System.currentTimeMillis() - at > MAX_AGE) return null;
        return fromForecast(cached, System.currentTimeMillis() - at);
    }

    private static String download(double lat, double lon) {
        HttpURLConnection con = null;
        try {
            URL u = new URL(String.format(Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f"
                            + "&current=temperature_2m,weather_code,is_day"
                            + "&hourly=temperature_2m,weather_code,is_day&forecast_days=7&timeformat=unixtime",
                    lat, lon));
            con = (HttpURLConnection) u.openConnection();
            con.setConnectTimeout(6000);
            con.setReadTimeout(8000);
            if (con.getResponseCode() != 200) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(con.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            return sb.toString();
        } catch (Throwable t) {
            return null;
        } finally {
            if (con != null) con.disconnect();
        }
    }

    private static Weather parseCurrent(String json) {
        try {
            JSONObject cur = new JSONObject(json).getJSONObject("current");
            return new Weather((int) Math.round(cur.getDouble("temperature_2m")),
                    cur.getInt("weather_code"), cur.optInt("is_day", 1) == 1, false, 0);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Stunde aus der gespeicherten Vorhersage, die zur aktuellen Uhrzeit passt. */
    private static Weather fromForecast(String json, long age) {
        try {
            JSONObject h = new JSONObject(json).getJSONObject("hourly");
            JSONArray time = h.getJSONArray("time");
            JSONArray temp = h.getJSONArray("temperature_2m");
            JSONArray code = h.getJSONArray("weather_code");
            JSONArray day = h.optJSONArray("is_day");
            long now = System.currentTimeMillis() / 1000;
            int best = -1;
            for (int i = 0; i < time.length(); i++) {
                if (time.getLong(i) <= now) best = i;
                else break;
            }
            if (best < 0 || temp.isNull(best)) return null;
            return new Weather((int) Math.round(temp.getDouble(best)), code.optInt(best, -1),
                    day == null || day.optInt(best, 1) == 1, true, age);
        } catch (Throwable t) {
            return null;
        }
    }

    String text() {
        int c = code;
        if (c == 0) return day ? "Sonnig" : "Klar";
        if (c == 1 || c == 2) return "Leicht bewölkt";
        if (c == 3) return "Bewölkt";
        if (c == 45 || c == 48) return "Nebel";
        if (c >= 51 && c <= 57) return "Niesel";
        if (c >= 61 && c <= 67) return "Regen";
        if (c >= 71 && c <= 77) return "Schnee";
        if (c >= 80 && c <= 82) return "Schauer";
        if (c == 85 || c == 86) return "Schneeschauer";
        if (c >= 95) return "Gewitter";
        return "";
    }

    /** Glatteis-Hinweis wie im Auto. */
    boolean frost() {
        return tempC <= 3;
    }
}
