package ch.lumen.drive;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** Alle Einstellungen an einem Ort. */
final class Prefs {
    static final int THEME_SUNSET = 0, THEME_SYSTEM = 1, THEME_DARK = 2, THEME_LIGHT = 3;
    static final String[] THEME_NAMES = {"Auto (Sonnenuntergang)", "Wie System", "Immer dunkel", "Immer hell"};

    static final int BAR_LEFT = 0, BAR_RIGHT = 1, BAR_BOTTOM = 2;
    static final String[] BAR_NAMES = {"Links", "Rechts", "Unten"};

    static final int[] ACCENTS = {0xFF4FA3FF, 0xFF34C759, 0xFFFF9F0A, 0xFFFF453A, 0xFFBF5AF2, 0xFF64D2FF, 0xFFE5E5EA};
    static final String[] ACCENT_NAMES = {"Blau", "Grün", "Orange", "Rot", "Violett", "Türkis", "Silber"};

    static final int[] SCALES = {85, 100, 115, 130};

    final SharedPreferences sp;

    Prefs(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("drive", Context.MODE_PRIVATE);
    }

    int theme() { return sp.getInt("theme", THEME_SUNSET); }
    void theme(int v) { sp.edit().putInt("theme", v).apply(); }

    int bar() { return sp.getInt("bar", BAR_LEFT); }
    void bar(int v) { sp.edit().putInt("bar", v).apply(); }

    int accentIndex() {
        int i = sp.getInt("accent", 0);
        return i < 0 || i >= ACCENTS.length ? 0 : i;
    }
    void accentIndex(int v) { sp.edit().putInt("accent", v).apply(); }
    int accent() { return ACCENTS[accentIndex()]; }

    static final int ICON_MONO = 0, ICON_ACCENT = 1, ICON_COLOR = 2;
    static final String[] ICON_NAMES = {"Einfarbig", "Akzentfarbe", "Original"};

    int iconStyle() {
        int v = sp.getInt("icon_style", ICON_MONO);
        return v < 0 || v > 2 ? ICON_MONO : v;
    }
    void iconStyle(int v) { sp.edit().putInt("icon_style", v).apply(); }

    int scale() { return sp.getInt("scale", 100); }
    void scale(int v) { sp.edit().putInt("scale", v).apply(); }

    boolean headingUp() { return sp.getBoolean("heading_up", true); }
    void headingUp(boolean v) { sp.edit().putBoolean("heading_up", v).apply(); }

    boolean autoZoom() { return sp.getBoolean("auto_zoom", true); }
    void autoZoom(boolean v) { sp.edit().putBoolean("auto_zoom", v).apply(); }

    int mapZoom() { return sp.getInt("map_zoom", 16); }
    void mapZoom(int v) { sp.edit().putInt("map_zoom", v).apply(); }

    int mapSource() { return sp.getInt("map_source", MapView.SRC_SWISS); }
    void mapSource(int v) { sp.edit().putInt("map_source", v).apply(); }

    boolean weather() { return sp.getBoolean("weather", true); }
    void weather(boolean v) { sp.edit().putBoolean("weather", v).apply(); }

    boolean vitals() { return sp.getBoolean("vitals", true); }
    void vitals(boolean v) { sp.edit().putBoolean("vitals", v).apply(); }

    /** Tacho-Korrektur in Prozent, z. B. -3 = Anzeige 3 % tiefer. */
    int speedOffset() { return sp.getInt("speed_offset", 0); }
    void speedOffset(int v) { sp.edit().putInt("speed_offset", v).apply(); }

    boolean onboarded() { return sp.getBoolean("onboarded", false); }
    void onboarded(boolean v) { sp.edit().putBoolean("onboarded", v).apply(); }

    // ------------------------------------------------------------ Apps für Karte/Musik/Radio/CarPlay

    /** Paketname oder null = automatisch. */
    String app(String role) { return sp.getString("app_" + role, null); }
    void app(String role, String pkg) {
        if (pkg == null) sp.edit().remove("app_" + role).apply();
        else sp.edit().putString("app_" + role, pkg).apply();
    }

    // ------------------------------------------------------------ Favoriten der Leiste

    /** null = noch nie gespeichert. */
    List<String> favorites() {
        String s = sp.getString("favorites", null);
        if (s == null) return null;
        List<String> out = new ArrayList<>();
        for (String k : s.split("\n")) if (!k.trim().isEmpty()) out.add(k.trim());
        return out;
    }

    void favorites(List<String> keys) {
        StringBuilder sb = new StringBuilder();
        for (String k : keys) sb.append(k).append('\n');
        sp.edit().putString("favorites", sb.toString()).apply();
    }

    boolean showSystemApps() { return sp.getBoolean("system_apps", false); }
    void showSystemApps(boolean v) { sp.edit().putBoolean("system_apps", v).apply(); }

    // ------------------------------------------------------------ Letzte Position (für Start ohne GPS)

    double lastLat() { return Double.longBitsToDouble(sp.getLong("last_lat", Double.doubleToLongBits(46.8))); }
    double lastLon() { return Double.longBitsToDouble(sp.getLong("last_lon", Double.doubleToLongBits(8.23))); }
    boolean hasLastPos() { return sp.contains("last_lat"); }
    void lastPos(double lat, double lon) {
        sp.edit().putLong("last_lat", Double.doubleToLongBits(lat))
                .putLong("last_lon", Double.doubleToLongBits(lon)).apply();
    }
}
