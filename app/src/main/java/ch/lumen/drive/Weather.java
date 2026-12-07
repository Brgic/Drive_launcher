package ch.lumen.drive;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/** Aktuelles Wetter von Open-Meteo (kein Konto nötig). Offline: null -> Anzeige wird ausgeblendet. */
final class Weather {
    final int tempC;
    final int code;
    final boolean day;

    private Weather(int t, int code, boolean day) {
        this.tempC = t;
        this.code = code;
        this.day = day;
    }

    /** Hintergrund-Thread. */
    static Weather fetch(double lat, double lon) {
        HttpURLConnection con = null;
        try {
            URL u = new URL(String.format(Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&current=temperature_2m,weather_code,is_day",
                    lat, lon));
            con = (HttpURLConnection) u.openConnection();
            con.setConnectTimeout(6000);
            con.setReadTimeout(6000);
            if (con.getResponseCode() != 200) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(con.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            JSONObject cur = new JSONObject(sb.toString()).getJSONObject("current");
            return new Weather((int) Math.round(cur.getDouble("temperature_2m")),
                    cur.getInt("weather_code"), cur.optInt("is_day", 1) == 1);
        } catch (Throwable t) {
            return null;
        } finally {
            if (con != null) con.disconnect();
        }
    }

    String text() {
        int c = code;
        if (c == 0) return day ? "Sonnig" : "Klar";
        if (c <= 2) return "Leicht bewölkt";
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
