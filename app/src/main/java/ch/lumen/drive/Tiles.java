package ch.lumen.drive;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Welche Kacheln sichtbar sind, in welcher Spalte, in welcher Reihenfolge und wie gross. */
final class Tiles {
    static final String COCKPIT = "cockpit", PLACES = "places", HA = "ha", MUSIC = "music", TRIP = "trip";
    static final String[] SIZE_NAMES = {"Klein", "Mittel", "Gross"};
    static final float[] SIZE_WEIGHT = {1f, 2f, 3f};
    static final float[] SPLIT = {1f, 1.3f, 1.7f};
    static final String[] SPLIT_NAMES = {"Halb / halb", "Links breiter", "Links viel breiter"};

    static final class Tile {
        final String id;
        boolean on;
        boolean left;
        int size; // 0..2

        Tile(String id, boolean on, boolean left, int size) {
            this.id = id;
            this.on = on;
            this.left = left;
            this.size = size;
        }

        String title() {
            switch (id) {
                case COCKPIT: return "Tacho & Kompass";
                case PLACES: return "Navi-Ziele";
                case HA: return "Home Assistant";
                case MUSIC: return "Musik";
                default: return "Trip";
            }
        }
    }

    private final SharedPreferences sp;

    Tiles(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("drive", Context.MODE_PRIVATE);
    }

    static List<Tile> defaults() {
        List<Tile> l = new ArrayList<>();
        l.add(new Tile(COCKPIT, true, true, 2));
        l.add(new Tile(PLACES, true, true, 0));
        l.add(new Tile(HA, true, true, 0));
        l.add(new Tile(MUSIC, true, false, 2));
        l.add(new Tile(TRIP, true, false, 1));
        return l;
    }

    List<Tile> load() {
        List<Tile> def = defaults();
        String s = sp.getString("tiles", null);
        if (s == null) return def;
        List<Tile> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(s);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Tile(o.getString("id"), o.optBoolean("on", true), o.optBoolean("left", true),
                        Math.max(0, Math.min(2, o.optInt("size", 1)))));
            }
        } catch (Exception e) {
            return def;
        }
        // neue Kacheln aus späteren Versionen ergänzen
        for (Tile d : def) {
            boolean found = false;
            for (Tile t : out) if (t.id.equals(d.id)) found = true;
            if (!found) out.add(d);
        }
        return out;
    }

    void save(List<Tile> list) {
        JSONArray a = new JSONArray();
        try {
            for (Tile t : list) {
                a.put(new JSONObject().put("id", t.id).put("on", t.on).put("left", t.left).put("size", t.size));
            }
        } catch (Exception ignored) {
        }
        sp.edit().putString("tiles", a.toString()).apply();
    }

    void reset() {
        sp.edit().remove("tiles").apply();
    }

    int split() {
        int v = sp.getInt("split", 1);
        return v < 0 || v > 2 ? 1 : v;
    }

    void split(int v) {
        sp.edit().putInt("split", v).apply();
    }
}
