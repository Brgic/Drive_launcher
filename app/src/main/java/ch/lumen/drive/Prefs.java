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

    /** Vorschläge für die Akzentfarbe; daraus wird die ganze Palette berechnet. Eigene Farben sind auch möglich. */
    static final int[] ACCENTS = {
            0xFF4CC3E0, 0xFF1E88E5, 0xFF3F51B5, 0xFF7E57C2, 0xFFAB47BC, 0xFFEC407A,
            0xFFE53935, 0xFFFF7043, 0xFFFB8C00, 0xFFF2A93B, 0xFFFDD835, 0xFFC0CA33,
            0xFF7CB342, 0xFF43A047, 0xFF26A69A, 0xFF00897B, 0xFF8D6E63, 0xFF90A4AE};
    static final String[] ACCENT_NAMES = {
            "Lumen-Türkis", "Blau", "Indigo", "Violett", "Lila", "Pink",
            "Rot", "Koralle", "Orange", "Bernstein", "Gelb", "Limette",
            "Hellgrün", "Grün", "Mint", "Petrol", "Braun", "Schiefer"};
    private static final int[] OLD_ACCENTS = {0xFF4FA3FF, 0xFF34C759, 0xFFFF9F0A, 0xFFFF453A, 0xFFBF5AF2,
            0xFF64D2FF, 0xFFE5E5EA, 0xFF4CC3E0};

    static final int[] SCALES = {85, 100, 115, 130};

    final SharedPreferences sp;

    Prefs(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("drive", Context.MODE_PRIVATE);
    }

    int theme() { return sp.getInt("theme", THEME_SUNSET); }
    void theme(int v) { sp.edit().putInt("theme", v).apply(); }

    int bar() { return sp.getInt("bar", BAR_LEFT); }
    void bar(int v) { sp.edit().putInt("bar", v).apply(); }

    /** Akzentfarbe (Seed). Übernimmt die Wahl aus Versionen vor 2.1. */
    int accent() {
        if (sp.contains("accent_color")) return sp.getInt("accent_color", ACCENTS[0]);
        if (sp.contains("accent")) {
            int i = sp.getInt("accent", 0);
            return i >= 0 && i < OLD_ACCENTS.length ? OLD_ACCENTS[i] : ACCENTS[0];
        }
        return ACCENTS[0];
    }
    void accent(int color) { sp.edit().putInt("accent_color", color | 0xFF000000).apply(); }

    String accentName() {
        int c = accent();
        for (int i = 0; i < ACCENTS.length; i++) if (ACCENTS[i] == c) return ACCENT_NAMES[i];
        return String.format("Eigene (#%06X)", c & 0xFFFFFF);
    }

    static final int ICON_MONO = 0, ICON_ACCENT = 1, ICON_COLOR = 2;
    static final String[] ICON_NAMES = {"Einfarbig", "Akzentfarbe", "Original"};

    int iconStyle() {
        int v = sp.getInt("icon_style", ICON_MONO);
        return v < 0 || v > 2 ? ICON_MONO : v;
    }
    void iconStyle(int v) { sp.edit().putInt("icon_style", v).apply(); }

    int scale() { return sp.getInt("scale", 100); }
    void scale(int v) { sp.edit().putInt("scale", v).apply(); }





    int gaugeMax() { return sp.getInt("gauge_max", 200); }
    void gaugeMax(int v) { sp.edit().putInt("gauge_max", v).apply(); }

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
