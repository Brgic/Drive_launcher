package ch.lumen.drive;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** Installierte Apps laden, starten und passende Apps für Karte/Musik/Radio/CarPlay finden. */
final class Apps {
    static final class App {
        final String pkg;
        final String label;
        final Intent launch;
        final boolean hidden; // hat kein normales Launcher-Symbol (z. B. versteckter CarPlay-Empfänger)
        Drawable icon;

        App(String pkg, String label, Intent launch, boolean hidden) {
            this.pkg = pkg;
            this.label = label;
            this.launch = launch;
            this.hidden = hidden;
        }
    }

    static final String ROLE_MAP = "map", ROLE_MUSIC = "music", ROLE_RADIO = "radio", ROLE_CAR = "car",
            ROLE_BT = "bluetooth", ROLE_PHONE = "phone";

    // CoMaps zuerst, danach weitere Navi-Apps
    private static final String[] MAP_PKGS = {"app.comaps.fdroid", "app.comaps.google", "app.comaps",
            "app.organicmaps", "net.osmand.plus", "net.osmand", "com.google.android.apps.maps", "com.waze",
            "com.sygic.aura", "com.here.app.maps"};
    private static final String[] MUSIC_PKGS = {"com.spotify.music", "deezer.android.app",
            "com.google.android.apps.youtube.music", "com.apple.android.music", "com.aspiro.tidal",
            "com.amazon.mp3", "com.android.music", "com.android.bluetooth"};
    private static final String[] CAR_HINTS = {"carplay", "zlink", "autokit", "carlink", "androidauto",
            "android.projection", "com.zjinnova", "com.suding", "tlink", "easyconn", "phonelink"};

    private final Context ctx;
    private final PackageManager pm;

    Apps(Context c) {
        ctx = c.getApplicationContext();
        pm = ctx.getPackageManager();
    }

    /** Hintergrund-Thread. Alphabetisch sortiert. */
    List<App> loadAll(boolean includeHidden) {
        LinkedHashMap<String, App> map = new LinkedHashMap<>();
        String self = ctx.getPackageName();
        List<ResolveInfo> list = pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        for (ResolveInfo ri : list) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (self.equals(pkg) || map.containsKey(pkg)) continue;
            try {
                Intent launch = new Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_LAUNCHER)
                        .setClassName(pkg, ri.activityInfo.name)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                App a = new App(pkg, ri.loadLabel(pm).toString(), launch, false);
                a.icon = ri.activityInfo.loadIcon(pm);
                map.put(pkg, a);
            } catch (Throwable ignored) {
            }
        }
        if (includeHidden) {
            // Systemapps ohne Launcher-Symbol, die sich trotzdem starten lassen
            try {
                for (PackageInfo pi : pm.getInstalledPackages(0)) {
                    String pkg = pi.packageName;
                    if (self.equals(pkg) || map.containsKey(pkg)) continue;
                    Intent launch = pm.getLaunchIntentForPackage(pkg);
                    if (launch == null) launch = pm.getLeanbackLaunchIntentForPackage(pkg);
                    if (launch == null) launch = exportedMain(pkg);
                    if (launch == null) continue;
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ApplicationInfo ai = pi.applicationInfo;
                    String label = ai != null ? ai.loadLabel(pm).toString() : pkg;
                    App a = new App(pkg, label, launch, true);
                    a.icon = ai != null ? ai.loadIcon(pm) : null;
                    map.put(pkg, a);
                }
            } catch (Throwable ignored) {
            }
        }
        List<App> apps = new ArrayList<>(map.values());
        final Collator col = Collator.getInstance();
        Collections.sort(apps, new Comparator<App>() {
            @Override
            public int compare(App x, App y) {
                return col.compare(x.label, y.label);
            }
        });
        return apps;
    }

    /** Für versteckte CarPlay-/AA-Empfänger: erste exportierte MAIN-Activity des Pakets. */
    private Intent exportedMain(String pkg) {
        String low = pkg.toLowerCase(Locale.ROOT);
        boolean car = false;
        for (String h : CAR_HINTS) if (low.contains(h)) car = true;
        if (!car) return null;
        List<ResolveInfo> l = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).setPackage(pkg), 0);
        for (ResolveInfo ri : l) {
            if (ri.activityInfo != null && ri.activityInfo.exported) {
                return new Intent(Intent.ACTION_MAIN).setClassName(pkg, ri.activityInfo.name);
            }
        }
        return null;
    }

    boolean installed(String pkg) {
        if (pkg == null) return false;
        try {
            pm.getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    String label(String pkg) {
        try {
            return pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    Drawable icon(String pkg) {
        try {
            return pm.getApplicationIcon(pkg);
        } catch (Exception e) {
            return null;
        }
    }

    /** Startet ein Paket. true = hat geklappt. */
    boolean launch(String pkg) {
        if (pkg == null) return false;
        try {
            Intent i = pm.getLaunchIntentForPackage(pkg);
            if (i == null) i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) i = exportedMain(pkg);
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            ctx.startActivity(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private final java.util.HashMap<String, String> autoCache = new java.util.HashMap<>();
    private List<String[]> index; // {Paketname, Paket klein, Label klein}

    /** Nach Installation/Entfernen von Apps aufrufen. */
    synchronized void invalidate() {
        autoCache.clear();
        index = null;
    }

    /** Gewählte App für eine Rolle oder automatisch die beste installierte (zwischengespeichert). */
    synchronized String forRole(Prefs prefs, String role) {
        String chosen = prefs.app(role);
        if (chosen != null && installed(chosen)) return chosen;
        if (autoCache.containsKey(role)) {
            String c = autoCache.get(role);
            if (c == null || installed(c)) return c;
        }
        String found = detect(role);
        autoCache.put(role, found);
        return found;
    }

    private String detect(String role) {
        if (ROLE_MAP.equals(role)) {
            for (String p : MAP_PKGS) if (installed(p)) return p;
            return null;
        }
        if (ROLE_MUSIC.equals(role)) {
            for (String p : MUSIC_PKGS) if (installed(p) && pm.getLaunchIntentForPackage(p) != null) return p;
            return findByWords(new String[]{"music", "musik", "player", "media"}, null);
        }
        if (ROLE_RADIO.equals(role)) {
            return findByWords(new String[]{"radio", "tuner", ".fm", "fmradio"}, new String[]{"dab"});
        }
        if (ROLE_BT.equals(role)) {
            // Head Units haben meist eine eigene BT-App (Musik + Telefon); sonst Android-Einstellungen
            return findByWords(new String[]{"btphone", "bt phone", "bluetooth", "com.syu.bt", ".bt."}, null);
        }
        if (ROLE_PHONE.equals(role)) {
            String bt = findByWords(new String[]{"btphone", "bt phone", "com.syu.bt"}, null);
            if (bt != null) return bt;
            return findByWords(new String[]{"dialer", "telefon", "phone"}, new String[]{"phonelink", "carplay"});
        }
        if (ROLE_CAR.equals(role)) {
            for (String h : CAR_HINTS) {
                String p = findByWords(new String[]{h}, null);
                if (p != null) return p;
            }
            return null;
        }
        return null;
    }

    /** Sucht ein installiertes, startbares Paket, dessen Name oder Label eines der Wörter enthält. */
    private String findByWords(String[] words, String[] avoid) {
        if (index == null) {
            index = new ArrayList<>();
            try {
                for (PackageInfo pi : pm.getInstalledPackages(0)) {
                    String label = pi.applicationInfo != null
                            ? pi.applicationInfo.loadLabel(pm).toString().toLowerCase(Locale.ROOT) : "";
                    index.add(new String[]{pi.packageName, pi.packageName.toLowerCase(Locale.ROOT), label});
                }
            } catch (Throwable ignored) {
            }
        }
        String fallback = null;
        for (String[] e : index) {
            for (String w : words) {
                if (e[1].contains(w) || e[2].contains(w)) {
                    if (pm.getLaunchIntentForPackage(e[0]) == null && exportedMain(e[0]) == null) continue;
                    boolean preferred = false;
                    if (avoid != null) for (String p : avoid) if (e[1].contains(p) || e[2].contains(p)) preferred = true;
                    if (!preferred) return e[0];
                    if (fallback == null) fallback = e[0];
                }
            }
        }
        return fallback;
    }
}
