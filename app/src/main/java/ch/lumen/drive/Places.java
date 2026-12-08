package ch.lumen.drive;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Gespeicherte Navi-Ziele. Ein Tipp startet die Route direkt in CoMaps (bzw. der gewählten Navi-App). */
final class Places {
    static final class Place {
        String name;
        double lat, lon;

        Place(String name, double lat, double lon) {
            this.name = name;
            this.lat = lat;
            this.lon = lon;
        }
    }

    static final int MAX = 6;
    private final SharedPreferences sp;

    Places(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("places", Context.MODE_PRIVATE);
    }

    List<Place> load() {
        List<Place> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString("list", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Place(o.getString("name"), o.getDouble("lat"), o.getDouble("lon")));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    void save(List<Place> list) {
        JSONArray a = new JSONArray();
        try {
            for (Place p : list) a.put(new JSONObject().put("name", p.name).put("lat", p.lat).put("lon", p.lon));
        } catch (Exception ignored) {
        }
        sp.edit().putString("list", a.toString()).apply();
    }

    /**
     * Route starten. CoMaps (Fork von Organic Maps) versteht die Routen-Adresse
     * "om://route?sll=…&saddr=…&dll=…&daddr=…&type=vehicle" (Reihenfolge fest) und öffnet
     * direkt die Routenplanung vom aktuellen Standort zum Ziel. Ohne Standort oder bei anderen
     * Navi-Apps: geo:-Adresse (Ort anzeigen bzw. Navigation).
     */
    static boolean navigate(Context c, String pkg, Place p, double fromLat, double fromLon, boolean hasFrom) {
        java.util.List<Intent> tries = new java.util.ArrayList<>();
        if (hasFrom) {
            String q = String.format(Locale.US, "route?sll=%.6f,%.6f&saddr=%s&dll=%.6f,%.6f&daddr=%s&type=vehicle",
                    fromLat, fromLon, Uri.encode("Mein Standort"), p.lat, p.lon, Uri.encode(p.name));
            for (String scheme : new String[]{"om://", "cm://", "mapsme://"}) {
                tries.add(new Intent(Intent.ACTION_VIEW, Uri.parse(scheme + q)));
            }
        }
        String coords = String.format(Locale.US, "%.6f,%.6f", p.lat, p.lon);
        Uri geo = Uri.parse("geo:" + coords + "?q=" + coords + "(" + Uri.encode(p.name) + ")");
        tries.add(new Intent("android.intent.action.NAVIGATE", Uri.parse("geo:" + coords)));
        tries.add(new Intent(Intent.ACTION_VIEW, geo));
        for (Intent i : tries) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (pkg != null) i.setPackage(pkg);
            try {
                c.startActivity(i);
                return true;
            } catch (Exception ignored) {
            }
        }
        // ohne feste App: Auswahl des Systems
        try {
            c.startActivity(new Intent(Intent.ACTION_VIEW, geo).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Koordinaten aus Text lesen: "47.37, 8.54", geo:-Link, Google-/OSM-/CoMaps-Link. */
    static double[] parseCoords(String s) {
        if (s == null) return null;
        Matcher m = Pattern.compile("(-?\\d{1,2}\\.\\d{3,})\\s*[,/ ]\\s*(-?\\d{1,3}\\.\\d{3,})").matcher(s);
        if (m.find()) {
            double lat = Double.parseDouble(m.group(1)), lon = Double.parseDouble(m.group(2));
            if (Math.abs(lat) <= 90 && Math.abs(lon) <= 180) return new double[]{lat, lon};
        }
        return null;
    }

    /** Adresse suchen (braucht Internet). Hintergrund-Thread. */
    static List<Place> search(String query) {
        List<Place> out = new ArrayList<>();
        HttpURLConnection con = null;
        try {
            URL u = new URL("https://nominatim.openstreetmap.org/search?format=json&limit=6&accept-language=de&q="
                    + URLEncoder.encode(query, "UTF-8"));
            con = (HttpURLConnection) u.openConnection();
            con.setConnectTimeout(6000);
            con.setReadTimeout(8000);
            con.setRequestProperty("User-Agent", "LumenDrive/1.3 (private Android head unit launcher)");
            if (con.getResponseCode() != 200) return out;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(con.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            JSONArray a = new JSONArray(sb.toString());
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Place(o.optString("display_name"), o.getDouble("lat"), o.getDouble("lon")));
            }
        } catch (Throwable ignored) {
        } finally {
            if (con != null) con.disconnect();
        }
        return out;
    }
}
