package ch.lumen.drive;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity implements Gps.Listener, Music.Listener {
    private static final int REQ_LOCATION = 1;
    private static final int MAX_FAVS = 7;
    private static final long WEATHER_EVERY = 20 * 60_000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Prefs prefs;
    private Apps apps;
    private Gps gps;
    private Music music;
    private Vitals vitals;
    private Places places;
    private Ha ha;
    private Tiles tiles;

    private List<Apps.App> allApps = new ArrayList<>();
    private Weather weather;
    private long weatherAt;
    private boolean nightNow;
    private boolean resumed;

    // Ansichten (werden bei jedem Neuaufbau neu gesetzt)
    private FrameLayout root;
    private TextView clock, date, weatherTemp, weatherText, vitalsText;
    private View weatherBox, vitalsBox;
    private Gauge gauge;
    private Gauge.Compass compass;
    private TextView headingText, altitudeText;
    private LinearLayout placesRow, haRow;
    private TextView tripDist, tripTime, sprintText;
    private TextView musicTitle, musicArtist, musicSource;
    private Shapes.CookieImage musicArt;
    private ImageView playBtn;
    private GradientDrawable playShape;
    private boolean playShown;
    private Shapes.Wave musicProgress;

    private ImageView btBtn;
    private FrameLayout appsOverlay;
    private GridView appsGrid;
    private TextView appsSysChip;

    // ================================================================= Lebenszyklus

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        prefs = new Prefs(this);
        apps = new Apps(this);
        gps = new Gps(this, prefs);
        music = new Music(this);
        vitals = new Vitals(this);
        gps.setListener(this);
        music.setListener(this);

        Ui.setup(this, true, prefs.accent(), prefs.scale());
        places = new Places(this);
        ha = new Ha(this);
        tiles = new Tiles(this);

        nightNow = computeNight();
        rebuild();
        loadApps();
        android.content.IntentFilter f = new android.content.IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packageReceiver, f);
        if (!prefs.onboarded()) main.postDelayed(new Runnable() {
            @Override
            public void run() {
                onboarding();
            }
        }, 600);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        hideSystemBars();
        if (hasLocation()) gps.start();
        music.start();
        boolean n = computeNight();
        if (n != nightNow) {
            nightNow = n;
            rebuild();
        }
        main.removeCallbacks(tick);
        main.post(tick);
        main.removeCallbacks(slowTick);
        main.post(slowTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        main.removeCallbacks(tick);
        main.removeCallbacks(slowTick);
        // GPS läuft bewusst weiter, damit der Tripzähler auch während Navi/CarPlay zählt
    }

    private final android.content.BroadcastReceiver packageReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            loadApps();
            main.removeCallbacks(rebuildLater);
            main.postDelayed(rebuildLater, 1500);
        }
    };

    private final Runnable rebuildLater = new Runnable() {
        @Override
        public void run() {
            boolean open = appsOverlay != null && appsOverlay.getVisibility() == View.VISIBLE;
            rebuild();
            if (open) showApps(true);
        }
    };

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(packageReceiver);
        } catch (Exception ignored) {
        }
        gps.stop();
        music.stop();
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home-Taste: App-Liste schliessen und Karte wieder auf die Position setzen
        if (appsOverlay != null && appsOverlay.getVisibility() == View.VISIBLE) showApps(false);
    }

    @Override
    public void onBackPressed() {
        if (appsOverlay != null && appsOverlay.getVisibility() == View.VISIBLE) showApps(false);
        // sonst nichts: ein Launcher wird nicht geschlossen
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        nightNow = computeNight();
        rebuild();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    private void hideSystemBars() {
        // Statusleiste ausblenden, Navigationsleiste der Head Unit bleibt (viele Geräte brauchen sie)
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_FULLSCREEN);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            updateMusicProgress();
            updateTrip();
            main.postDelayed(this, 1000);
        }
    };

    private final Runnable slowTick = new Runnable() {
        @Override
        public void run() {
            boolean n = computeNight();
            if (n != nightNow) {
                nightNow = n;
                rebuild();
            }
            updateBluetooth();
            if (prefs.vitals()) sampleVitals();
            if (prefs.weather() && System.currentTimeMillis() - weatherAt > WEATHER_EVERY) fetchWeather();
            main.postDelayed(this, 3000);
        }
    };

    // ================================================================= Tag/Nacht

    private boolean computeNight() {
        switch (prefs.theme()) {
            case Prefs.THEME_DARK:
                return true;
            case Prefs.THEME_LIGHT:
                return false;
            case Prefs.THEME_SYSTEM:
                return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                        == Configuration.UI_MODE_NIGHT_YES;
            default:
                double lat = gps != null && gps.last != null ? gps.last.getLatitude() : prefs.lastLat();
                double lon = gps != null && gps.last != null ? gps.last.getLongitude() : prefs.lastLon();
                return Sun.isNight(lat, lon, System.currentTimeMillis());
        }
    }

    // ================================================================= Aufbau

    private void rebuild() {
        Ui.setup(this, nightNow, prefs.accent(), prefs.scale());

        // Verweise auf alte Ansichten lösen (ausgeblendete Kacheln werden nicht mehr aktualisiert)
        gauge = null;
        compass = null;
        placesRow = null;
        haRow = null;
        musicTitle = null;
        musicProgress = null;
        tripDist = null;

        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.bg);

        int bar = prefs.bar();
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(bar == Prefs.BAR_BOTTOM ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        View sidebar = buildSidebar(bar == Prefs.BAR_BOTTOM);
        View dash = buildDashboard();
        LinearLayout.LayoutParams dashLp = new LinearLayout.LayoutParams(0, 0, 1f);
        if (bar == Prefs.BAR_BOTTOM) {
            dashLp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            content.addView(dash, dashLp);
            content.addView(sidebar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(84)));
        } else {
            dashLp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            LinearLayout.LayoutParams sideLp = new LinearLayout.LayoutParams(Ui.dp(96), ViewGroup.LayoutParams.MATCH_PARENT);
            if (bar == Prefs.BAR_LEFT) {
                content.addView(sidebar, sideLp);
                content.addView(dash, dashLp);
            } else {
                content.addView(dash, dashLp);
                content.addView(sidebar, sideLp);
            }
        }
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        root.addView(buildAppsOverlay(), new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);

        updateClock();
        onGps(gps);
        onMusic(music);
        showWeather();
        showVitals();
        updateTrip();
    }

    // ----------------------------------------------------------------- Seitenleiste

    /** Navigationsleiste: App-Symbole in Pillen mit Namen darunter, unten der grosse Knopf für alle Apps. */
    private View buildSidebar(boolean horizontal) {
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        side.setGravity(Gravity.CENTER_HORIZONTAL | (horizontal ? Gravity.CENTER_VERTICAL : Gravity.TOP));
        side.setPadding(Ui.dp(8), Ui.dp(horizontal ? 8 : 22), Ui.dp(8), Ui.dp(horizontal ? 8 : 18));

        List<String> favs = favorites();
        for (int i = 0; i < favs.size(); i++) {
            final int idx = i;
            final String pkg = favs.get(i);
            Drawable ic = apps.icon(pkg);
            if (ic != null) {
                ic = ic.mutate();
                ic.setColorFilter(iconFilter());
            }
            View item = railItem(ic, shortLabel(apps.label(pkg)), false);
            item.setContentDescription(apps.label(pkg));
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!apps.launch(pkg)) toast("App nicht gefunden");
                }
            });
            item.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    favoriteMenu(idx);
                    return true;
                }
            });
            side.addView(item, railLp(horizontal));
        }
        if (favs.size() < MAX_FAVS) {
            View add = railItem(new Icon(Icon.PLUS, Ui.textDim), null, true);
            add.setContentDescription("App zur Leiste hinzufügen");
            add.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pickApp("Zur Leiste hinzufügen", false, new AppPicked() {
                        @Override
                        public void picked(String pkg) {
                            List<String> f = favorites();
                            if (!f.contains(pkg)) f.add(pkg);
                            prefs.favorites(f);
                            rebuild();
                        }
                    });
                }
            });
            side.addView(add, railLp(horizontal));
        }

        View spacer = new View(this);
        side.addView(spacer, horizontal ? new LinearLayout.LayoutParams(0, 1, 1f) : new LinearLayout.LayoutParams(1, 0, 1f));

        // grosser, eckig-runder Knopf (wie ein FAB) für alle Apps
        int fab = Ui.dp(64);
        ImageView all = new ImageView(this);
        all.setImageDrawable(new Icon(Icon.APPS, Ui.onPrimaryC));
        int fp = Ui.dp(19);
        all.setPadding(fp, fp, fp, fp);
        all.setBackground(Ui.pressable(Ui.primaryC, 20));
        all.setClickable(true);
        all.setContentDescription("Alle Apps");
        all.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showApps(true);
            }
        });
        side.addView(all, new LinearLayout.LayoutParams(fab, fab));
        return side;
    }

    /** Ein Eintrag der Leiste: Symbol in einer Pille, Name darunter (nur senkrecht). */
    private View railItem(Drawable icon, String label, boolean outlined) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.setClickable(true);
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(icon);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int ph = Ui.dp(7);
        iv.setPadding(ph, ph, ph, ph);
        GradientDrawable bg = Ui.round(outlined ? 0x00000000 : Ui.cardHi, 20);
        if (outlined) bg.setStroke(Math.max(1, Ui.dp(1.2f)), Ui.withAlpha(Ui.textFaint, 0x90));
        iv.setBackground(Ui.ripple(bg, 20));
        iv.setDuplicateParentStateEnabled(true);
        l.addView(iv, new LinearLayout.LayoutParams(Ui.dp(60), Ui.dp(40)));
        if (label != null && prefs.bar() != Prefs.BAR_BOTTOM) {
            TextView t = Ui.text(this, 11.5f, Ui.textDim, Ui.flex(550, 100));
            t.setText(label);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(4), 0, 0);
            l.addView(t, new LinearLayout.LayoutParams(Ui.dp(76), -2));
        }
        return l;
    }

    private LinearLayout.LayoutParams railLp(boolean horizontal) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        if (horizontal) lp.setMargins(Ui.dp(4), 0, Ui.dp(4), 0);
        else lp.setMargins(0, 0, 0, Ui.dp(12));
        return lp;
    }

    /**
     * Ruhigere Leiste: App-Symbole in Graustufen (bzw. in der Akzentfarbe) mit etwas weniger Kontrast,
     * damit sie zum dunklen Armaturenbrett passen.
     */
    private android.graphics.ColorFilter iconFilter() {
        int style = prefs.iconStyle();
        if (style == Prefs.ICON_COLOR) return null;
        android.graphics.ColorMatrix m = new android.graphics.ColorMatrix();
        m.setSaturation(0f);
        // Kontrast etwas zurücknehmen und an Tag/Nacht anpassen
        float k = 0.72f, off = Ui.night ? 70f : 20f;
        android.graphics.ColorMatrix contrast = new android.graphics.ColorMatrix(new float[]{
                k, 0, 0, 0, off,
                0, k, 0, 0, off,
                0, 0, k, 0, off,
                0, 0, 0, 1, 0});
        m.postConcat(contrast);
        if (style == Prefs.ICON_ACCENT) {
            int a = Ui.primary;
            float r = ((a >> 16) & 0xFF) / 255f, g = ((a >> 8) & 0xFF) / 255f, b = (a & 0xFF) / 255f;
            android.graphics.ColorMatrix tint = new android.graphics.ColorMatrix();
            tint.setScale(0.35f + 0.65f * r, 0.35f + 0.65f * g, 0.35f + 0.65f * b, 1f);
            m.postConcat(tint);
        }
        return new android.graphics.ColorMatrixColorFilter(m);
    }

    private LinearLayout.LayoutParams sideLp(boolean horizontal, int size) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        int m = Ui.dp(5);
        if (horizontal) lp.setMargins(m, 0, m, 0);
        else lp.setMargins(0, m, 0, m);
        return lp;
    }

    /** Favoriten der Leiste; beim ersten Start sinnvoll vorbelegt. */
    private List<String> favorites() {
        List<String> f = prefs.favorites();
        if (f != null) {
            List<String> ok = new ArrayList<>();
            for (String p : f) if (apps.installed(p)) ok.add(p);
            return ok;
        }
        List<String> def = new ArrayList<>();
        for (String role : new String[]{Apps.ROLE_MAP, Apps.ROLE_MUSIC, Apps.ROLE_RADIO, Apps.ROLE_CAR}) {
            String p = apps.forRole(prefs, role);
            if (p != null && !def.contains(p)) def.add(p);
        }
        prefs.favorites(def);
        return def;
    }

    private void favoriteMenu(final int idx) {
        final List<String> f = favorites();
        if (idx >= f.size()) return;
        String[] items = {"Andere App wählen", "Nach oben / links", "Nach unten / rechts", "Aus der Leiste entfernen"};
        dialog().setTitle(apps.label(f.get(idx))).setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                if (which == 0) {
                    pickApp("App für diesen Platz", false, new AppPicked() {
                        @Override
                        public void picked(String pkg) {
                            f.set(idx, pkg);
                            prefs.favorites(f);
                            rebuild();
                        }
                    });
                    return;
                }
                if (which == 1 && idx > 0) {
                    f.add(idx - 1, f.remove(idx));
                } else if (which == 2 && idx < f.size() - 1) {
                    f.add(idx + 1, f.remove(idx));
                } else if (which == 3) {
                    f.remove(idx);
                }
                prefs.favorites(f);
                rebuild();
            }
        }).show();
    }

    // ----------------------------------------------------------------- Armaturenbrett

    private View buildDashboard() {
        LinearLayout dash = new LinearLayout(this);
        dash.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(12);
        boolean left = prefs.bar() == Prefs.BAR_LEFT;
        dash.setPadding(left ? 0 : p, p, left ? p : (prefs.bar() == Prefs.BAR_RIGHT ? 0 : p), prefs.bar() == Prefs.BAR_BOTTOM ? 0 : p);

        dash.addView(buildStatusRow(), new LinearLayout.LayoutParams(-1, Ui.dp(64)));

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        gridLp.topMargin = Ui.dp(10);
        dash.addView(grid, gridLp);

        // Kacheln nach Einstellung in zwei Spalten verteilen
        List<Tiles.Tile> list = tiles.load();
        LinearLayout leftCol = column(), rightCol = column();
        for (Tiles.Tile t : list) {
            if (!t.on) continue;
            LinearLayout col = t.left ? leftCol : rightCol;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, Tiles.SIZE_WEIGHT[t.size]);
            if (col.getChildCount() > 0) lp.topMargin = Ui.dp(10);
            col.addView(buildTile(t.id), lp);
        }
        boolean hasL = leftCol.getChildCount() > 0, hasR = rightCol.getChildCount() > 0;
        if (hasL) grid.addView(leftCol, new LinearLayout.LayoutParams(0, -1, hasR ? Tiles.SPLIT[tiles.split()] : 1f));
        if (hasR) {
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, -1, 1f);
            if (hasL) rlp.leftMargin = Ui.dp(10);
            grid.addView(rightCol, rlp);
        }
        if (!hasL && !hasR) {
            TextView empty = Ui.text(this, 16, Ui.textDim, Ui.REGULAR);
            empty.setText("Alle Kacheln ausgeblendet – Einstellungen > Kacheln bearbeiten");
            empty.setGravity(Gravity.CENTER);
            grid.addView(empty, new LinearLayout.LayoutParams(0, -1, 1f));
        }
        return dash;
    }

    private LinearLayout column() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        return c;
    }

    private View buildTile(String id) {
        switch (id) {
            case Tiles.COCKPIT:
                return buildCockpitCard();
            case Tiles.PLACES:
                placesRow = chipCard("Ziele");
                fillPlaces();
                return (View) placesRow.getParent().getParent();
            case Tiles.HA:
                haRow = chipCard("Home Assistant");
                fillHa();
                return (View) haRow.getParent().getParent();
            case Tiles.MUSIC:
                return buildMusicCard();
            default:
                return buildTripCard();
        }
    }

    /** Karte mit Titel und einer waagrecht scrollbaren Knopfreihe. Gibt die Reihe zurück. */
    private LinearLayout chipCard(String title) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Ui.cardBg());
        int p = Ui.dp(16);
        card.setPadding(p, Ui.dp(4), p, Ui.dp(10));
        card.addView(sectionLabel(title));
        return chipRow(card);
    }

    private View buildStatusRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(6), 0, Ui.dp(4), 0);

        clock = Ui.text(this, 46, Ui.text, Ui.flex(650, 125));
        clock.setLetterSpacing(-0.02f);
        row.addView(clock);
        LinearLayout dcol = new LinearLayout(this);
        dcol.setOrientation(LinearLayout.VERTICAL);
        dcol.setPadding(Ui.dp(14), 0, 0, 0);
        date = Ui.text(this, 16, Ui.textDim, Ui.flex(450, 100));
        dcol.addView(date);
        row.addView(dcol);

        row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        // Bluetooth und Telefon (App in den Einstellungen wählbar, lange drücken = ändern)
        btBtn = statusButton(Icon.BLUETOOTH, Apps.ROLE_BT);
        row.addView(btBtn, statusLp());
        row.addView(statusButton(Icon.CALL, Apps.ROLE_PHONE), statusLp());
        updateBluetooth();

        // Systemwerte
        LinearLayout vb = chip();
        vitalsText = Ui.text(this, 14.5f, Ui.textDim, Ui.flex(550, 100));
        vb.addView(vitalsText);
        vitalsBox = vb;
        row.addView(vb, chipLp());

        // Wetter
        LinearLayout wb = chip();
        wb.setBackground(Ui.round(Ui.tertiaryC, 24));
        weatherTemp = Ui.text(this, 23, Ui.onTertiaryC, Ui.flex(650, 115));
        weatherText = Ui.text(this, 14.5f, Ui.onTertiaryC, Ui.flex(450, 100));
        weatherText.setPadding(Ui.dp(8), 0, 0, 0);
        wb.addView(weatherTemp);
        wb.addView(weatherText);
        weatherBox = wb;
        row.addView(wb, chipLp());

        // Lumen-Logo ganz rechts; Spalt in Akzentfarbe, Tipp öffnet die Einstellungen
        Logo logo = new Logo(this);
        logo.setContentDescription("Lumen Drive – Einstellungen");
        logo.setClickable(true);
        logo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                settings();
            }
        });
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44));
        llp.leftMargin = Ui.dp(14);
        row.addView(logo, llp);
        return row;
    }

    private ImageView statusButton(int icon, final String role) {
        ImageView b = glyph(icon, Ui.dp(48), Ui.cardHi, Ui.text, icon == Icon.BLUETOOTH ? 0.5f : 0.46f);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openRole(role);
            }
        });
        b.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                pickRole(role);
                return true;
            }
        });
        return b;
    }

    private LinearLayout.LayoutParams statusLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48));
        lp.leftMargin = Ui.dp(10);
        return lp;
    }

    /** Gewählte App öffnen; ohne App: Bluetooth-Einstellungen bzw. Wähltastatur. */
    private void openRole(String role) {
        String pkg = apps.forRole(prefs, role);
        if (apps.launch(pkg)) return;
        try {
            if (Apps.ROLE_BT.equals(role)) {
                startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            }
            if (Apps.ROLE_PHONE.equals(role)) {
                startActivity(new Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            }
        } catch (Throwable ignored) {
        }
        pickRole(role);
    }

    /** Bluetooth-Symbol in Akzentfarbe, wenn Bluetooth eingeschaltet ist. */
    private void updateBluetooth() {
        if (btBtn == null) return;
        boolean on = false;
        try {
            android.bluetooth.BluetoothAdapter a = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            on = a != null && a.isEnabled();
        } catch (Throwable ignored) {
        }
        btBtn.setImageDrawable(new Icon(Icon.BLUETOOTH, on ? Ui.onPrimaryC : Ui.textDim));
        btBtn.setBackground(Ui.pressable(on ? Ui.primaryC : Ui.cardHi, 24));
    }

    private LinearLayout chip() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(Ui.dp(18), 0, Ui.dp(18), 0);
        l.setBackground(Ui.round(Ui.cardHi, 24));
        return l;
    }

    private LinearLayout.LayoutParams chipLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.dp(48));
        lp.leftMargin = Ui.dp(10);
        return lp;
    }

    // ----------------------------------------------------------------- Cockpit: Tacho, Ziele, Home Assistant

    private View buildCockpitCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Ui.cardBg());
        card.setPadding(Ui.dp(8), Ui.dp(8), Ui.dp(20), Ui.dp(8));

        gauge = new Gauge(this);
        gauge.setMax(prefs.gaugeMax());
        card.addView(gauge, new LinearLayout.LayoutParams(0, -1, 1.3f));

        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setGravity(Gravity.CENTER);
        card.addView(side, new LinearLayout.LayoutParams(0, -1, 0.7f));
        compass = new Gauge.Compass(this);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, 0, 1f);
        clp.setMargins(Ui.dp(8), Ui.dp(10), Ui.dp(8), Ui.dp(10));
        side.addView(compass, clp);

        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER);
        altitudeText = infoChip(Ui.cardHi, Ui.textDim);
        headingText = infoChip(Ui.cardHi, Ui.textDim);
        chips.addView(altitudeText);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-2, -2);
        hl.leftMargin = Ui.dp(8);
        chips.addView(headingText, hl);
        LinearLayout.LayoutParams chl = new LinearLayout.LayoutParams(-1, -2);
        chl.bottomMargin = Ui.dp(8);
        side.addView(chips, chl);
        return card;
    }

    private TextView infoChip(int bg, int fg) {
        TextView t = Ui.text(this, 14, fg, Ui.flex(550, 100));
        t.setPadding(Ui.dp(14), Ui.dp(8), Ui.dp(14), Ui.dp(8));
        t.setBackground(Ui.round(bg, 16));
        return t;
    }

    private TextView sectionLabel(String s) {
        TextView t = Ui.label(this, s);
        t.setPadding(Ui.dp(6), Ui.dp(10), 0, Ui.dp(8));
        return t;
    }

    private LinearLayout chipRow(LinearLayout parent) {
        android.widget.HorizontalScrollView sv = new android.widget.HorizontalScrollView(this);
        sv.setHorizontalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        sv.addView(row);
        parent.addView(sv, new LinearLayout.LayoutParams(-1, Ui.dp(56)));
        return row;
    }

    /**
     * Knopf einer verbundenen Knopfgruppe: aussen voll gerundet, innen fast eckig.
     * pos: 0 = einzeln, 1 = erster, 2 = mittlerer, 3 = letzter. Die Form liegt im Tag (fürs Morphing).
     */
    private LinearLayout groupBtn(int icon, String text, int bg, int fg, int pos) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER);
        boolean iconOnly = text == null;
        l.setPadding(Ui.dp(iconOnly ? 20 : 18), 0, Ui.dp(iconOnly ? 20 : 22), 0);
        float o = 28, i = 8;
        GradientDrawable shape;
        switch (pos) {
            case 1: shape = Ui.corners(bg, o, i, i, o); break;
            case 2: shape = Ui.corners(bg, i, i, i, i); break;
            case 3: shape = Ui.corners(bg, i, o, o, i); break;
            default: shape = Ui.corners(bg, o, o, o, o);
        }
        l.setBackground(Ui.ripple(shape, 28));
        l.setTag(shape);
        l.setClickable(true);
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(new Icon(icon, fg));
        l.addView(iv, new LinearLayout.LayoutParams(Ui.dp(22), Ui.dp(22)));
        if (!iconOnly) {
            TextView t = Ui.text(this, 16.5f, fg, Ui.flex(620, 100));
            t.setText(text);
            t.setPadding(Ui.dp(10), 0, 0, 0);
            l.addView(t);
        }
        return l;
    }

    private static int groupPos(int i, int n) {
        if (n == 1) return 0;
        if (i == 0) return 1;
        return i == n - 1 ? 3 : 2;
    }

    private void addChip(LinearLayout row, View chip) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -1);
        lp.rightMargin = Ui.dp(row == placesRow ? 3 : 8);
        row.addView(chip, lp);
    }

    // ----------------------------------------------------------------- Navi-Ziele

    private void fillPlaces() {
        if (placesRow == null) return;
        placesRow.removeAllViews();
        final List<Places.Place> list = places.load();
        boolean canAdd = list.size() < Places.MAX;
        int n = list.size() + (canAdd ? 1 : 0);
        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            final Places.Place pl = list.get(i);
            String low = pl.name.toLowerCase(Locale.ROOT);
            boolean home = low.contains("hause") || low.contains("home") || low.contains("heim");
            boolean first = i == 0;
            LinearLayout chip = groupBtn(home ? Icon.HOME : Icon.PIN, pl.name,
                    first ? Ui.primary : Ui.cardHi, first ? Ui.onPrimary : Ui.text, groupPos(i, n));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean has = gps.last != null || prefs.hasLastPos();
                    double fLat = gps.last != null ? gps.last.getLatitude() : prefs.lastLat();
                    double fLon = gps.last != null ? gps.last.getLongitude() : prefs.lastLon();
                    if (!Places.navigate(MainActivity.this, apps.forRole(prefs, Apps.ROLE_MAP), pl, fLat, fLon, has)) {
                        toast("Keine Navi-App gefunden");
                    }
                }
            });
            chip.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    placeMenu(idx);
                    return true;
                }
            });
            addChip(placesRow, chip);
        }
        if (canAdd) {
            LinearLayout add = groupBtn(Icon.PLUS, list.isEmpty() ? "Ziel hinzufügen" : null, Ui.cardHi, Ui.text,
                    groupPos(n - 1, n));
            add.setContentDescription("Ziel hinzufügen");
            add.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    addPlaceDialog(-1);
                }
            });
            addChip(placesRow, add);
        }
    }

    private void placeMenu(final int idx) {
        final List<Places.Place> list = places.load();
        if (idx >= list.size()) return;
        final Places.Place pl = list.get(idx);
        String[] items = {"Umbenennen", "Ort neu festlegen", "Nach links", "Entfernen"};
        dialog().setTitle(pl.name).setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                if (which == 0) {
                    askText("Ziel umbenennen", pl.name, new TextEntered() {
                        @Override
                        public void entered(String s) {
                            pl.name = s;
                            places.save(list);
                            fillPlaces();
                        }
                    });
                } else if (which == 1) {
                    addPlaceDialog(idx);
                } else if (which == 2 && idx > 0) {
                    list.add(idx - 1, list.remove(idx));
                    places.save(list);
                    fillPlaces();
                } else if (which == 3) {
                    confirm("„" + pl.name + "“ entfernen?", new Runnable() {
                        @Override
                        public void run() {
                            list.remove(idx);
                            places.save(list);
                            fillPlaces();
                        }
                    });
                }
            }
        }).show();
    }

    /** Neues Ziel (replaceIdx = -1) oder Ort eines bestehenden Ziels neu setzen. */
    private void addPlaceDialog(final int replaceIdx) {
        final List<Places.Place> list = places.load();
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(20);
        form.setPadding(p, Ui.dp(8), p, 0);
        final android.widget.EditText name = new android.widget.EditText(this);
        name.setHint("Name, z. B. Zuhause");
        name.setSingleLine(true);
        if (replaceIdx >= 0) name.setText(list.get(replaceIdx).name);
        form.addView(name);
        final android.widget.EditText where = new android.widget.EditText(this);
        where.setHint("Adresse, Koordinaten oder Karten-Link");
        where.setSingleLine(true);
        form.addView(where);
        TextView hint = Ui.text(this, 13, Ui.textDim, Ui.REGULAR);
        hint.setSingleLine(false);
        hint.setText("Adressen suchen braucht Internet. Ohne Internet: „Aktuelle Position“ nehmen "
                + "oder Koordinaten eingeben (z. B. 47.3769, 8.5417).");
        hint.setPadding(0, Ui.dp(8), 0, 0);
        form.addView(hint);

        final AlertDialog dlg = dialog().setTitle(replaceIdx >= 0 ? "Ort neu festlegen" : "Neues Ziel")
                .setView(form)
                .setPositiveButton("Suchen / Speichern", null)
                .setNeutralButton("Aktuelle Position", null)
                .setNegativeButton("Abbrechen", null).create();
        dlg.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface di) {
                dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (gps.last == null) {
                            toast("Noch keine GPS-Position");
                            return;
                        }
                        storePlace(list, replaceIdx, name.getText().toString(), "Mein Ort",
                                gps.last.getLatitude(), gps.last.getLongitude());
                        dlg.dismiss();
                    }
                });
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        final String q = where.getText().toString().trim();
                        final String n = name.getText().toString();
                        double[] c = Places.parseCoords(q);
                        if (c != null) {
                            storePlace(list, replaceIdx, n, q, c[0], c[1]);
                            dlg.dismiss();
                            return;
                        }
                        if (q.isEmpty()) {
                            toast("Adresse oder Koordinaten eingeben");
                            return;
                        }
                        toast("Suche …");
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                final List<Places.Place> res = Places.search(q);
                                main.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (res.isEmpty()) {
                                            toast("Nichts gefunden (oder kein Internet)");
                                            return;
                                        }
                                        dlg.dismiss();
                                        pickSearchResult(res, list, replaceIdx, n);
                                    }
                                });
                            }
                        }, "geocode").start();
                    }
                });
            }
        });
        dlg.show();
    }

    private void pickSearchResult(final List<Places.Place> res, final List<Places.Place> list,
                                  final int replaceIdx, final String name) {
        String[] items = new String[res.size()];
        for (int i = 0; i < res.size(); i++) items[i] = res.get(i).name;
        dialog().setTitle("Welcher Ort?").setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                Places.Place r = res.get(which);
                String fallback = r.name.split(",")[0].trim();
                storePlace(list, replaceIdx, name, fallback, r.lat, r.lon);
            }
        }).setNegativeButton("Abbrechen", null).show();
    }

    private void storePlace(List<Places.Place> list, int replaceIdx, String name, String fallback,
                            double lat, double lon) {
        String n = name == null || name.trim().isEmpty() ? fallback : name.trim();
        if (replaceIdx >= 0 && replaceIdx < list.size()) {
            Places.Place pl = list.get(replaceIdx);
            pl.name = n;
            pl.lat = lat;
            pl.lon = lon;
        } else {
            list.add(new Places.Place(n, lat, lon));
        }
        places.save(list);
        fillPlaces();
        toast("Gespeichert: " + n);
    }

    // ----------------------------------------------------------------- Home Assistant

    private void fillHa() {
        if (haRow == null) return;
        haRow.removeAllViews();
        if (!ha.configured()) {
            LinearLayout c = groupBtn(Icon.HOME, "Home Assistant verbinden", Ui.cardHi, Ui.text, 0);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    haSetupDialog();
                }
            });
            addChip(haRow, c);
            return;
        }
        final List<Ha.Btn> list = ha.buttons();
        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            final Ha.Btn b = list.get(i);
            final LinearLayout chip = groupBtn(Icon.HOME, b.name, Ui.cardHi, Ui.text, 0);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pressHa(chip, b);
                }
            });
            chip.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    haMenu(idx);
                    return true;
                }
            });
            addChip(haRow, chip);
        }
        if (list.size() < Ha.MAX) {
            LinearLayout add = groupBtn(Icon.PLUS, list.isEmpty() ? "Knopf hinzufügen" : null, Ui.cardHi, Ui.textDim, 0);
            add.setContentDescription("Knopf hinzufügen");
            add.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    addHaButton();
                }
            });
            addChip(haRow, add);
        }
    }

    /** Drücken: Knopf federt von der Pille zum abgerundeten Quadrat und färbt sich (Expressive-Morphing). */
    private void pressHa(final LinearLayout chip, final Ha.Btn b) {
        final GradientDrawable shape = (GradientDrawable) chip.getTag();
        shape.setColor(Ui.primaryC);
        tintChip(chip, Ui.onPrimaryC);
        Shapes.morph(shape, chip, 28, 14);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ok = ha.press(b);
                main.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        shape.setColor(Ui.cardHi);
                        tintChip(chip, Ui.text);
                        Shapes.morph(shape, chip, 14, 28);
                        if (!ok) toast("Home Assistant nicht erreichbar");
                    }
                }, ok ? 1400 : 200);
            }
        }, "ha-press").start();
    }

    private void tintChip(LinearLayout chip, int color) {
        for (int i = 0; i < chip.getChildCount(); i++) {
            View v = chip.getChildAt(i);
            if (v instanceof TextView) ((TextView) v).setTextColor(color);
            else if (v instanceof ImageView) {
                android.graphics.drawable.Drawable d = ((ImageView) v).getDrawable();
                if (d instanceof Icon) ((ImageView) v).setImageDrawable(new Icon(((Icon) d).type(), color));
            }
        }
    }

    private void haMenu(final int idx) {
        final List<Ha.Btn> list = ha.buttons();
        if (idx >= list.size()) return;
        final Ha.Btn b = list.get(idx);
        String[] items = {"Umbenennen", "Nach links", "Entfernen"};
        dialog().setTitle(b.name + "  (" + b.entity + ")").setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                if (which == 0) {
                    askText("Knopf umbenennen", b.name, new TextEntered() {
                        @Override
                        public void entered(String s) {
                            b.name = s;
                            ha.saveButtons(list);
                            fillHa();
                        }
                    });
                } else if (which == 1 && idx > 0) {
                    list.add(idx - 1, list.remove(idx));
                    ha.saveButtons(list);
                    fillHa();
                } else if (which == 2) {
                    confirm("Knopf „" + b.name + "“ entfernen?", new Runnable() {
                        @Override
                        public void run() {
                            list.remove(idx);
                            ha.saveButtons(list);
                            fillHa();
                        }
                    });
                }
            }
        }).show();
    }

    private void haSetupDialog() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(20);
        form.setPadding(p, Ui.dp(8), p, 0);
        final android.widget.EditText url = new android.widget.EditText(this);
        url.setHint("Adresse, z. B. https://xxxx.ui.nabu.casa");
        url.setSingleLine(true);
        url.setText(ha.url());
        form.addView(url);
        final android.widget.EditText token = new android.widget.EditText(this);
        token.setHint("Langlebiges Zugriffstoken");
        token.setSingleLine(true);
        token.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setText(ha.token());
        form.addView(token);
        TextView hint = Ui.text(this, 13, Ui.textDim, Ui.REGULAR);
        hint.setSingleLine(false);
        hint.setText("Token erstellen: Home Assistant > Profil > Sicherheit > Langlebige Zugriffstoken. "
                + "Unterwegs braucht es eine von aussen erreichbare Adresse und Internet (Hotspot).");
        hint.setPadding(0, Ui.dp(8), 0, 0);
        form.addView(hint);
        dialog().setTitle("Home Assistant verbinden").setView(form)
                .setPositiveButton("Testen & speichern", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        ha.setAccess(url.getText().toString(), token.getText().toString());
                        fillHa();
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                final boolean ok = ha.test();
                                main.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        toast(ok ? "Verbunden mit Home Assistant" : "Keine Verbindung – Adresse/Token prüfen");
                                    }
                                });
                            }
                        }, "ha-test").start();
                    }
                }).setNegativeButton("Abbrechen", null).show();
    }

    private void addHaButton() {
        toast("Lade Geräte aus Home Assistant …");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<Ha.Entity> ents = ha.entities();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (ents == null) {
                            toast("Home Assistant nicht erreichbar");
                            return;
                        }
                        pickHaEntity(ents);
                    }
                });
            }
        }, "ha-states").start();
    }

    /** Liste mit Suchfeld: Skripte, Szenen, Tore, Schalter, Lichter … */
    private void pickHaEntity(final List<Ha.Entity> all) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        final android.widget.EditText filter = new android.widget.EditText(this);
        filter.setHint("Suchen, z. B. Garage");
        filter.setSingleLine(true);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.setMargins(Ui.dp(20), 0, Ui.dp(20), 0);
        box.addView(filter, flp);
        final ListView lv = new ListView(this);
        box.addView(lv, new LinearLayout.LayoutParams(-1, Ui.dp(320)));
        final List<Ha.Entity> shown = new ArrayList<>(all);
        final android.widget.ArrayAdapter<String> ad = new android.widget.ArrayAdapter<String>(this,
                android.R.layout.simple_list_item_2, android.R.id.text1, new ArrayList<String>()) {
            @Override
            public View getView(int pos, View v, ViewGroup parent) {
                View row = super.getView(pos, v, parent);
                ((TextView) row.findViewById(android.R.id.text1)).setText(shown.get(pos).name);
                ((TextView) row.findViewById(android.R.id.text2)).setText(shown.get(pos).id);
                return row;
            }
        };
        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                String f = filter.getText().toString().toLowerCase(Locale.ROOT).trim();
                shown.clear();
                ad.clear();
                for (Ha.Entity e : all) {
                    if (f.isEmpty() || e.name.toLowerCase(Locale.ROOT).contains(f) || e.id.contains(f)) {
                        shown.add(e);
                        ad.add(e.name);
                    }
                }
                ad.notifyDataSetChanged();
            }
        };
        lv.setAdapter(ad);
        refresh.run();
        filter.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                refresh.run();
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
            }
        });
        final AlertDialog dlg = dialog().setTitle("Knopf hinzufügen").setView(box)
                .setNegativeButton("Abbrechen", null).create();
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                Ha.Entity e = shown.get(pos);
                List<Ha.Btn> list = ha.buttons();
                list.add(new Ha.Btn(e.name, e.id));
                ha.saveButtons(list);
                dlg.dismiss();
                fillHa();
            }
        });
        dlg.show();
    }

    // ----------------------------------------------------------------- kleine Dialoge

    private interface TextEntered {
        void entered(String s);
    }

    private void askText(String title, String value, final TextEntered cb) {
        final android.widget.EditText e = new android.widget.EditText(this);
        e.setSingleLine(true);
        e.setText(value);
        e.setSelectAllOnFocus(true);
        FrameLayout wrap = new FrameLayout(this);
        int p = Ui.dp(20);
        wrap.setPadding(p, Ui.dp(8), p, 0);
        wrap.addView(e);
        dialog().setTitle(title).setView(wrap).setPositiveButton("OK", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int w) {
                String s = e.getText().toString().trim();
                if (!s.isEmpty()) cb.entered(s);
            }
        }).setNegativeButton("Abbrechen", null).show();
    }

    private void confirm(String question, final Runnable yes) {
        dialog().setMessage(question).setPositiveButton("Ja", new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int w) {
                yes.run();
            }
        }).setNegativeButton("Nein", null).show();
    }

    /** Musik in der Tertiärfarbe: Cover in Keks-Form, Wellen-Fortschritt, verbundene Wiedergabe-Gruppe. */
    private View buildMusicCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(Ui.tertiaryC, 34));
        int p = Ui.dp(20);
        card.setPadding(p, Ui.dp(16), p, Ui.dp(18));

        // Kopfzeile: Quelle + Radio/CarPlay
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        musicSource = Ui.text(this, 14, Ui.withAlpha(Ui.onTertiaryC, 0xCC), Ui.flex(600, 100));
        musicSource.setText("Musik");
        head.addView(musicSource, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(smallChip(Icon.RADIO, "Radio", Apps.ROLE_RADIO));
        String car = apps.forRole(prefs, Apps.ROLE_CAR);
        if (car != null) {
            View cc = smallChip(Icon.CAR, shortLabel(apps.label(car)), Apps.ROLE_CAR);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = Ui.dp(8);
            head.addView(cc, lp);
        }
        card.addView(head);

        // Mitte: Cover + Titel
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1f));
        musicArt = new Shapes.CookieImage(this, 9);
        musicArt.setColor(Ui.tertiary);
        int art = Ui.dp(104);
        mid.addView(musicArt, new LinearLayout.LayoutParams(art, art));
        LinearLayout tcol = new LinearLayout(this);
        tcol.setOrientation(LinearLayout.VERTICAL);
        tcol.setPadding(Ui.dp(16), 0, 0, 0);
        musicTitle = Ui.text(this, 22, Ui.onTertiaryC, Ui.flex(700, 112));
        musicArtist = Ui.text(this, 16, Ui.withAlpha(Ui.onTertiaryC, 0xBB), Ui.flex(450, 100));
        musicArtist.setPadding(0, Ui.dp(6), 0, 0);
        tcol.addView(musicTitle);
        tcol.addView(musicArtist);
        mid.addView(tcol, new LinearLayout.LayoutParams(0, -2, 1f));
        mid.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!music.hasAccess()) {
                    askMusicAccess();
                    return;
                }
                String pkg = music.pkg != null ? music.pkg : apps.forRole(prefs, Apps.ROLE_MUSIC);
                if (!apps.launch(pkg)) pickRole(Apps.ROLE_MUSIC);
            }
        });

        musicProgress = new Shapes.Wave(this);
        musicProgress.setColors(Ui.tertiary, Ui.withAlpha(Ui.onTertiaryC, 0x40));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, Ui.dp(12));
        plp.setMargins(0, Ui.dp(6), 0, Ui.dp(12));
        card.addView(musicProgress, plp);

        // Wiedergabe: verbundene Gruppe, Play gross in der Mitte (Form wechselt mit dem Zustand)
        LinearLayout ctl = new LinearLayout(this);
        ctl.setOrientation(LinearLayout.HORIZONTAL);
        ctl.setGravity(Gravity.CENTER);
        int side = Ui.withAlpha(Ui.onTertiaryC, 0x24);
        ImageView prev = ctlBtn(Icon.PREV, Ui.corners(side, 30, 10, 10, 30), Ui.onTertiaryC);
        ImageView next = ctlBtn(Icon.NEXT, Ui.corners(side, 10, 30, 30, 10), Ui.onTertiaryC);
        playShape = Ui.round(Ui.tertiary, 34);
        playShown = false;
        playBtn = ctlBtn(Icon.PLAY, playShape, Ui.onTertiary);
        prev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                music.prev();
            }
        });
        playBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                music.playPause();
            }
        });
        next.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                music.next();
            }
        });
        LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(Ui.dp(68), Ui.dp(60));
        LinearLayout.LayoutParams b = new LinearLayout.LayoutParams(Ui.dp(100), Ui.dp(68));
        b.setMargins(Ui.dp(4), 0, Ui.dp(4), 0);
        ctl.addView(prev, a);
        ctl.addView(playBtn, b);
        ctl.addView(next, new LinearLayout.LayoutParams(Ui.dp(68), Ui.dp(60)));
        card.addView(ctl);
        return card;
    }

    private ImageView ctlBtn(int icon, GradientDrawable shape, int fg) {
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(new Icon(icon, fg));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pv = Ui.dp(19);
        iv.setPadding(0, pv, 0, pv);
        iv.setBackground(Ui.ripple(shape, 30));
        iv.setClickable(true);
        return iv;
    }

    private static String shortLabel(String s) {
        return s.length() > 12 ? s.substring(0, 11) + "…" : s;
    }

    private View smallChip(int icon, String text, final String role) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(Ui.dp(10), Ui.dp(7), Ui.dp(14), Ui.dp(7));
        GradientDrawable sb = Ui.round(0x00000000, 18);
        sb.setStroke(Math.max(1, Ui.dp(1)), Ui.withAlpha(Ui.onTertiaryC, 0x80));
        l.setBackground(Ui.ripple(sb, 18));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(new Icon(icon, Ui.onTertiaryC));
        l.addView(iv, new LinearLayout.LayoutParams(Ui.dp(18), Ui.dp(18)));
        TextView t = Ui.text(this, 13.5f, Ui.onTertiaryC, Ui.flex(550, 100));
        t.setText(text);
        t.setPadding(Ui.dp(6), 0, 0, 0);
        l.addView(t);
        l.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String pkg = apps.forRole(prefs, role);
                if (!apps.launch(pkg)) pickRole(role);
            }
        });
        l.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                pickRole(role);
                return true;
            }
        });
        return l;
    }

    private View buildTripCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.pressable(Ui.card, 30));
        int p = Ui.dp(20);
        card.setPadding(p, Ui.dp(16), p, Ui.dp(16));
        TextView lab = Ui.label(this, "Trip");
        card.addView(lab);

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        card.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1f));
        tripDist = Ui.text(this, 52, Ui.text, Ui.flex(700, 130));
        tripDist.setLetterSpacing(-0.02f);
        mid.addView(tripDist);
        TextView unit = Ui.text(this, 17, Ui.textDim, Ui.flex(550, 100));
        unit.setText("km");
        unit.setPadding(Ui.dp(8), Ui.dp(12), 0, 0);
        mid.addView(unit);

        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        tripTime = infoChip(Ui.cardHi, Ui.textDim);
        sprintText = infoChip(Ui.primaryC, Ui.onPrimaryC);
        chips.addView(tripTime);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2);
        sl.leftMargin = Ui.dp(8);
        chips.addView(sprintText, sl);
        card.addView(chips);
        card.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                tripMenu();
                return true;
            }
        });
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toast("Lange drücken zum Zurücksetzen");
            }
        });
        return card;
    }

    private void tripMenu() {
        dialog().setTitle("Trip").setItems(new String[]{"Trip zurücksetzen", "0–100-Bestzeit löschen"},
                new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) gps.resetTrip();
                        else gps.resetBest();
                        updateTrip();
                    }
                }).show();
    }

    // ----------------------------------------------------------------- App-Liste

    private View buildAppsOverlay() {
        appsOverlay = new FrameLayout(this);
        appsOverlay.setBackgroundColor(Ui.withAlpha(Ui.bg, 0xF5));
        appsOverlay.setVisibility(View.GONE);
        appsOverlay.setClickable(true);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(20);
        col.setPadding(p, p, p, 0);
        appsOverlay.addView(col, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.text(this, 28, Ui.text, Ui.LIGHT);
        title.setText("Alle Apps");
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        appsSysChip = Ui.text(this, 14, Ui.text, Ui.MEDIUM);
        appsSysChip.setPadding(Ui.dp(16), Ui.dp(10), Ui.dp(16), Ui.dp(10));
        appsSysChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.showSystemApps(!prefs.showSystemApps());
                styleSysChip();
                loadApps();
            }
        });
        styleSysChip();
        head.addView(appsSysChip);
        TextView close = Ui.text(this, 14, Ui.text, Ui.MEDIUM);
        close.setText("Schliessen");
        close.setPadding(Ui.dp(16), Ui.dp(10), Ui.dp(16), Ui.dp(10));
        close.setBackground(Ui.pressable(Ui.cardHi, 20));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showApps(false);
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = Ui.dp(10);
        head.addView(close, clp);
        col.addView(head);

        appsGrid = new GridView(this);
        appsGrid.setNumColumns(GridView.AUTO_FIT);
        appsGrid.setColumnWidth(Ui.dp(118));
        appsGrid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        appsGrid.setVerticalSpacing(Ui.dp(8));
        appsGrid.setSelector(new android.graphics.drawable.ColorDrawable(0));
        appsGrid.setPadding(0, Ui.dp(16), 0, Ui.dp(20));
        appsGrid.setClipToPadding(false);
        appsGrid.setAdapter(new AppAdapter(false));
        appsGrid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                Apps.App a = allApps.get(pos);
                try {
                    startActivity(a.launch);
                    showApps(false);
                } catch (Throwable t) {
                    toast("Lässt sich nicht starten");
                }
            }
        });
        appsGrid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int pos, long id) {
                appMenu(allApps.get(pos));
                return true;
            }
        });
        col.addView(appsGrid, new LinearLayout.LayoutParams(-1, 0, 1f));
        return appsOverlay;
    }

    private void styleSysChip() {
        boolean on = prefs.showSystemApps();
        appsSysChip.setText(on ? "Systemapps: an" : "Systemapps: aus");
        appsSysChip.setBackground(Ui.pressable(on ? Ui.primaryC : Ui.cardHi, 20));
        appsSysChip.setTextColor(on ? Ui.onPrimaryC : Ui.text);
    }

    private void showApps(boolean show) {
        appsOverlay.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) appsGrid.setSelection(0);
    }

    private void appMenu(final Apps.App a) {
        final String[] items = {"Zur Leiste hinzufügen", "Als Navigations-App", "Als Musik-App", "Als Radio-App",
                "Als CarPlay-/Android-Auto-App", "Als Bluetooth-App", "Als Telefon-App", "App-Info"};
        dialog().setTitle(a.label).setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                switch (which) {
                    case 0: {
                        List<String> f = favorites();
                        if (f.contains(a.pkg)) {
                            toast("Ist schon in der Leiste");
                            return;
                        }
                        if (f.size() >= MAX_FAVS) {
                            toast("Leiste ist voll (max. " + MAX_FAVS + ")");
                            return;
                        }
                        f.add(a.pkg);
                        prefs.favorites(f);
                        rebuild();
                        showApps(true);
                        return;
                    }
                    case 1:
                        prefs.app(Apps.ROLE_MAP, a.pkg);
                        break;
                    case 2:
                        prefs.app(Apps.ROLE_MUSIC, a.pkg);
                        break;
                    case 3:
                        prefs.app(Apps.ROLE_RADIO, a.pkg);
                        break;
                    case 4:
                        prefs.app(Apps.ROLE_CAR, a.pkg);
                        break;
                    case 5:
                        prefs.app(Apps.ROLE_BT, a.pkg);
                        break;
                    case 6:
                        prefs.app(Apps.ROLE_PHONE, a.pkg);
                        break;
                    case 7:
                        try {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + a.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        } catch (Throwable t) {
                            toast("Nicht verfügbar");
                        }
                        return;
                }
                toast("Gespeichert");
                rebuild();
                showApps(true);
            }
        }).show();
    }

    private void loadApps() {
        final boolean sys = prefs.showSystemApps();
        new Thread(new Runnable() {
            @Override
            public void run() {
                apps.invalidate();
                for (String r : new String[]{Apps.ROLE_MAP, Apps.ROLE_MUSIC, Apps.ROLE_RADIO, Apps.ROLE_CAR}) {
                    apps.forRole(prefs, r);
                }
                final List<Apps.App> list = apps.loadAll(sys);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        allApps = list;
                        if (appsGrid != null) ((BaseAdapter) appsGrid.getAdapter()).notifyDataSetChanged();
                    }
                });
            }
        }, "apps").start();
    }

    /** Raster-Kachel (Liste=false) oder Zeile im Auswahl-Dialog (Liste=true). */
    private final class AppAdapter extends BaseAdapter {
        private final boolean row;
        private final boolean withAuto;

        AppAdapter(boolean row) {
            this(row, false);
        }

        AppAdapter(boolean row, boolean withAuto) {
            this.row = row;
            this.withAuto = withAuto;
        }

        @Override
        public int getCount() {
            return allApps.size() + (withAuto ? 1 : 0);
        }

        @Override
        public Object getItem(int i) {
            return withAuto ? (i == 0 ? null : allApps.get(i - 1)) : allApps.get(i);
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int i, View v, ViewGroup parent) {
            Apps.App a = (Apps.App) getItem(i);
            LinearLayout l;
            ImageView iv;
            TextView t;
            if (v == null) {
                l = new LinearLayout(MainActivity.this);
                iv = new ImageView(MainActivity.this);
                t = Ui.text(MainActivity.this, row ? 17 : 13, Ui.text, Ui.REGULAR);
                if (row) {
                    l.setOrientation(LinearLayout.HORIZONTAL);
                    l.setGravity(Gravity.CENTER_VERTICAL);
                    l.setPadding(Ui.dp(18), Ui.dp(10), Ui.dp(18), Ui.dp(10));
                    l.addView(iv, new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(40)));
                    t.setPadding(Ui.dp(16), 0, 0, 0);
                    l.addView(t);
                } else {
                    l.setOrientation(LinearLayout.VERTICAL);
                    l.setGravity(Gravity.CENTER_HORIZONTAL);
                    l.setPadding(Ui.dp(6), Ui.dp(12), Ui.dp(6), Ui.dp(12));
                    l.setBackground(Ui.pressable(Ui.withAlpha(Ui.card, 0x00), 18));
                    l.addView(iv, new LinearLayout.LayoutParams(Ui.dp(64), Ui.dp(64)));
                    t.setGravity(Gravity.CENTER);
                    t.setPadding(0, Ui.dp(8), 0, 0);
                    l.addView(t, new LinearLayout.LayoutParams(-1, -2));
                }
                l.setTag(new Object[]{iv, t});
            } else {
                l = (LinearLayout) v;
                Object[] tag = (Object[]) l.getTag();
                iv = (ImageView) tag[0];
                t = (TextView) tag[1];
            }
            if (a == null) {
                iv.setImageDrawable(new Icon(Icon.SETTINGS, Ui.primary));
                t.setText("Automatisch wählen");
                t.setTextColor(Ui.text);
            } else {
                iv.setImageDrawable(a.icon);
                t.setText(a.label);
                t.setTextColor(a.hidden ? Ui.textDim : Ui.text);
            }
            return l;
        }
    }

    // ================================================================= Daten -> Anzeige

    private void updateClock() {
        if (clock == null) return;
        Date now = new Date();
        boolean h24 = DateFormat.is24HourFormat(this);
        clock.setText(new SimpleDateFormat(h24 ? "HH:mm" : "h:mm", Locale.getDefault()).format(now));
        date.setText(new SimpleDateFormat("EEEE, d. MMMM", Locale.GERMAN).format(now));
    }

    @Override
    public void onGps(Gps g) {
        if (gauge == null) return;
        boolean fix = g.hasFix();
        gauge.setSpeed(g.speedKmh, fix);
        compass.setBearing(fix ? g.bearing : Float.NaN);
        headingText.setText(fix ? "GPS fix" : (hasLocation() ? "Suche GPS …" : "Kein Standort"));
        altitudeText.setText(Double.isNaN(g.altitude) ? "Höhe –" : Math.round(g.altitude) + " m ü. M.");
        updateTrip();
    }

    private void updateTrip() {
        if (tripDist == null) return;
        double km = gps.tripMeters / 1000.0;
        tripDist.setText(km < 100 ? String.format(Locale.US, "%.1f", km) : String.valueOf(Math.round(km)));
        long s = gps.tripMillis / 1000;
        tripTime.setText(String.format(Locale.US, "Fahrzeit %d:%02d", s / 3600, (s / 60) % 60));
        float run = gps.sprintRunning();
        String sp;
        if (run >= 0) sp = String.format(Locale.US, "0–100 läuft %.1f s", run);
        else if (gps.sprintLast > 0) sp = String.format(Locale.US, "0–100 %.1f s", gps.sprintLast);
        else sp = "0–100 bereit";
        if (gps.sprintBest > 0 && run < 0) sp += String.format(Locale.US, " · Best %.1f", gps.sprintBest);
        sprintText.setText(sp);
    }

    @Override
    public void onMusic(Music m) {
        if (musicTitle == null) return;
        if (!m.hasAccess()) {
            musicSource.setText("Musik");
            musicTitle.setText("Musikanzeige freischalten");
            musicArtist.setText("Antippen – Tasten funktionieren schon");
            musicArt.setIcon(new Icon(Icon.MUSIC, Ui.onTertiary));
            setPlaying(false);
            musicProgress.set(-1, false);
            return;
        }
        String src = m.pkg != null ? apps.label(m.pkg) : null;
        musicSource.setText("Musik" + (src != null ? " · " + src : ""));
        if (m.hasSession() && (m.title != null || m.artist != null)) {
            musicTitle.setText(m.title != null ? m.title : "Unbekannter Titel");
            musicArtist.setText(m.artist != null ? m.artist : "");
        } else {
            String def = apps.forRole(prefs, Apps.ROLE_MUSIC);
            musicTitle.setText("Keine Wiedergabe");
            musicArtist.setText(def != null ? "Antippen öffnet " + apps.label(def) : "Antippen, um eine Musik-App zu wählen");
        }
        if (m.art != null) {
            musicArt.setBitmap(m.art);
        } else {
            musicArt.setIcon(new Icon(Icon.MUSIC, Ui.onTertiary));
        }
        setPlaying(m.playing);
        updateMusicProgress();
    }

    /** Play rund (Pille), Pause eckiger – die Form federt beim Wechsel. */
    private void setPlaying(boolean playing) {
        if (playBtn == null) return;
        playBtn.setImageDrawable(new Icon(playing ? Icon.PAUSE : Icon.PLAY, Ui.onTertiary));
        if (playing != playShown) {
            Shapes.morph(playShape, playBtn, playing ? 34 : 18, playing ? 18 : 34);
            playShown = playing;
        }
    }

    private void updateMusicProgress() {
        if (musicProgress == null) return;
        long pos = music.position();
        musicProgress.set(music.duration > 0 && pos >= 0 ? (float) pos / music.duration : -1, music.playing);
    }

    private void sampleVitals() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                vitals.sample();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        showVitals();
                    }
                });
            }
        }, "vitals").start();
    }

    private void showVitals() {
        if (vitalsBox == null) return;
        if (!prefs.vitals() || (vitals.cpu < 0 && vitals.ram < 0 && vitals.tempC < 0)) {
            vitalsBox.setVisibility(View.GONE);
            return;
        }
        vitalsBox.setVisibility(View.VISIBLE);
        StringBuilder sb = new StringBuilder();
        if (vitals.cpu >= 0) sb.append("CPU ").append(vitals.cpu).append('%');
        if (vitals.ram >= 0) sb.append(sb.length() > 0 ? "   " : "").append("RAM ").append(vitals.ram).append('%');
        if (vitals.tempC >= 0) sb.append(sb.length() > 0 ? "   " : "").append(vitals.tempC).append("°C");
        vitalsText.setText(sb);
        vitalsText.setTextColor(vitals.tempC >= 75 ? 0xFFFF6B5A : Ui.textDim);
    }

    private void fetchWeather() {
        weatherAt = System.currentTimeMillis();
        final double lat = gps.last != null ? gps.last.getLatitude() : prefs.lastLat();
        final double lon = gps.last != null ? gps.last.getLongitude() : prefs.lastLon();
        if (gps.last == null && !prefs.hasLastPos()) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Weather w = Weather.get(getApplicationContext(), lat, lon);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        weather = w;
                        // ohne Netz in 2 Minuten nochmals versuchen
                        if (w == null || w.offline) weatherAt = System.currentTimeMillis() - WEATHER_EVERY + 120_000;
                        showWeather();
                    }
                });
            }
        }, "weather").start();
    }

    private void showWeather() {
        if (weatherBox == null) return;
        if (!prefs.weather() || weather == null) {
            weatherBox.setVisibility(View.GONE);
            return;
        }
        weatherBox.setVisibility(View.VISIBLE);
        weatherTemp.setText(weather.tempC + "°");
        String t = weather.text() + (weather.frost() ? "  ·  Glättegefahr" : "");
        if (weather.offline) t += "  ·  Vorhersage";
        weatherText.setText(t);
        weatherText.setTextColor(weather.frost() ? 0xFF64D2FF : Ui.textDim);
    }

    // ================================================================= Einstellungen

    private java.io.File oldTiles() {
        return new java.io.File(getCacheDir(), "tiles");
    }

    private void settings() {
        final boolean hasOldTiles = oldTiles().exists();
        List<String> items = new ArrayList<>(java.util.Arrays.asList(
                "Design: " + Prefs.THEME_NAMES[prefs.theme()],
                "Akzentfarbe: " + prefs.accentName() + " …",
                "Kacheln bearbeiten …",
                "Leiste: " + Prefs.BAR_NAMES[prefs.bar()],
                "Symbole in der Leiste: " + Prefs.ICON_NAMES[prefs.iconStyle()],
                "Grösse: " + prefs.scale() + " %",
                "Tacho-Skala: bis " + prefs.gaugeMax() + " km/h",
                "Tacho-Korrektur: " + (prefs.speedOffset() > 0 ? "+" : "") + prefs.speedOffset() + " %",
                "Navigations-App: " + roleName(Apps.ROLE_MAP),
                "Musik-App: " + roleName(Apps.ROLE_MUSIC),
                "Radio-App: " + roleName(Apps.ROLE_RADIO),
                "CarPlay-/Android-Auto-App: " + roleName(Apps.ROLE_CAR),
                "Bluetooth-App: " + roleName(Apps.ROLE_BT, "Android-Einstellungen"),
                "Telefon-App: " + roleName(Apps.ROLE_PHONE, "Wähltastatur"),
                "Home Assistant: " + (ha.configured() ? "verbunden – ändern" : "verbinden"),
                "Wetter: " + (prefs.weather() ? "an" : "aus"),
                "Systemwerte: " + (prefs.vitals() ? "an" : "aus"),
                "Berechtigungen prüfen",
                "Als Startbildschirm festlegen",
                "Android-Einstellungen"));
        if (hasOldTiles) items.add("Alten Karten-Speicher löschen");
        dialog().setTitle("Lumen Drive").setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                switch (which) {
                    case 0:
                        prefs.theme((prefs.theme() + 1) % Prefs.THEME_NAMES.length);
                        nightNow = computeNight();
                        break;
                    case 1:
                        accentPicker();
                        return;
                    case 2:
                        editTiles();
                        return;
                    case 3:
                        prefs.bar((prefs.bar() + 1) % Prefs.BAR_NAMES.length);
                        break;
                    case 4:
                        prefs.iconStyle((prefs.iconStyle() + 1) % Prefs.ICON_NAMES.length);
                        break;
                    case 5: {
                        int i = 0;
                        for (int k = 0; k < Prefs.SCALES.length; k++) if (Prefs.SCALES[k] == prefs.scale()) i = k;
                        prefs.scale(Prefs.SCALES[(i + 1) % Prefs.SCALES.length]);
                        break;
                    }
                    case 6: {
                        int m = prefs.gaugeMax();
                        prefs.gaugeMax(m == 160 ? 200 : m == 200 ? 240 : 160);
                        break;
                    }
                    case 7: {
                        int v = prefs.speedOffset() + 1;
                        if (v > 10) v = -10;
                        prefs.speedOffset(v);
                        break;
                    }
                    case 8:
                        pickRole(Apps.ROLE_MAP);
                        return;
                    case 9:
                        pickRole(Apps.ROLE_MUSIC);
                        return;
                    case 10:
                        pickRole(Apps.ROLE_RADIO);
                        return;
                    case 11:
                        pickRole(Apps.ROLE_CAR);
                        return;
                    case 12:
                        pickRole(Apps.ROLE_BT);
                        return;
                    case 13:
                        pickRole(Apps.ROLE_PHONE);
                        return;
                    case 14:
                        haSetupDialog();
                        return;
                    case 15:
                        prefs.weather(!prefs.weather());
                        if (prefs.weather()) weatherAt = 0;
                        break;
                    case 16:
                        prefs.vitals(!prefs.vitals());
                        break;
                    case 17:
                        onboarding();
                        return;
                    case 18:
                        openHomeSettings();
                        return;
                    case 19:
                        try {
                            startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        } catch (Throwable t) {
                            toast("Nicht verfügbar");
                        }
                        return;
                    case 20:
                        confirm("Die gespeicherten Kartenteile der alten Kartenansicht löschen? "
                                + "Sie werden nicht mehr gebraucht.", new Runnable() {
                            @Override
                            public void run() {
                                new Thread(new Runnable() {
                                    @Override
                                    public void run() {
                                        deleteTree(oldTiles());
                                    }
                                }, "tiles-delete").start();
                                toast("Karten-Speicher wird gelöscht");
                            }
                        });
                        return;
                }
                rebuild();
                settings();
            }
        }).setNegativeButton("Fertig", null).show();
    }

    // ----------------------------------------------------------------- Kacheln bearbeiten

    /** Liste aller Kacheln: ein/aus, Spalte, Grösse, Reihenfolge. Änderungen sieht man sofort dahinter. */
    private void editTiles() {
        final List<Tiles.Tile> list = tiles.load();
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(16), Ui.dp(4), Ui.dp(16), 0);
        final Runnable[] render = new Runnable[1];
        render[0] = new Runnable() {
            @Override
            public void run() {
                box.removeAllViews();
                for (int i = 0; i < list.size(); i++) {
                    final int idx = i;
                    final Tiles.Tile t = list.get(i);
                    LinearLayout row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(0, Ui.dp(6), 0, Ui.dp(6));

                    android.widget.CheckBox cb = new android.widget.CheckBox(MainActivity.this);
                    cb.setChecked(t.on);
                    cb.setText(t.title());
                    cb.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 16);
                    cb.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                        @Override
                        public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                            t.on = on;
                            apply(list);
                            render[0].run();
                        }
                    });
                    row.addView(cb, new LinearLayout.LayoutParams(0, -2, 1f));

                    row.addView(editBtn(t.left ? "Links" : "Rechts", t.on, new Runnable() {
                        @Override
                        public void run() {
                            t.left = !t.left;
                            apply(list);
                            render[0].run();
                        }
                    }));
                    row.addView(editBtn(Tiles.SIZE_NAMES[t.size], t.on, new Runnable() {
                        @Override
                        public void run() {
                            t.size = (t.size + 1) % 3;
                            apply(list);
                            render[0].run();
                        }
                    }));
                    row.addView(editBtn("▲", idx > 0, new Runnable() {
                        @Override
                        public void run() {
                            if (idx == 0) return;
                            list.add(idx - 1, list.remove(idx));
                            apply(list);
                            render[0].run();
                        }
                    }));
                    row.addView(editBtn("▼", idx < list.size() - 1, new Runnable() {
                        @Override
                        public void run() {
                            if (idx >= list.size() - 1) return;
                            list.add(idx + 1, list.remove(idx));
                            apply(list);
                            render[0].run();
                        }
                    }));
                    box.addView(row);
                }
                LinearLayout split = new LinearLayout(MainActivity.this);
                split.setOrientation(LinearLayout.HORIZONTAL);
                split.setGravity(Gravity.CENTER_VERTICAL);
                split.setPadding(0, Ui.dp(10), 0, Ui.dp(6));
                TextView l = new TextView(MainActivity.this);
                l.setText("Spaltenbreite");
                l.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 16);
                split.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
                split.addView(editBtn(Tiles.SPLIT_NAMES[tiles.split()], true, new Runnable() {
                    @Override
                    public void run() {
                        tiles.split((tiles.split() + 1) % Tiles.SPLIT.length);
                        apply(list);
                        render[0].run();
                    }
                }));
                box.addView(split);
            }
        };
        render[0].run();
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        dialog().setTitle("Kacheln bearbeiten").setView(sv)
                .setPositiveButton("Fertig", null)
                .setNeutralButton("Standard", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        tiles.reset();
                        tiles.split(1);
                        rebuild();
                    }
                }).show();
    }

    private void apply(List<Tiles.Tile> list) {
        tiles.save(list);
        rebuild();
    }

    private TextView editBtn(String text, boolean enabled, final Runnable action) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setGravity(Gravity.CENTER);
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 14);
        b.setTextColor(Ui.night ? 0xFFFFFFFF : 0xFF111418);
        b.setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(12), Ui.dp(8));
        b.setBackground(Ui.pressable(Ui.night ? 0x22FFFFFF : 0x14000000, 14));
        b.setAlpha(enabled ? 1f : 0.35f);
        b.setEnabled(enabled);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Ui.dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    // ----------------------------------------------------------------- Akzentfarbe

    /**
     * Farbwahl: 18 Vorschläge als Kreise, die gewählte Farbe als Keks-Form mit Haken,
     * dazu eigene Farbe per Hex-Code. Jede Wahl wirkt sofort im Hintergrund.
     */
    private void accentPicker() {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(20), Ui.dp(6), Ui.dp(20), Ui.dp(4));
        final Runnable[] render = new Runnable[1];
        render[0] = new Runnable() {
            @Override
            public void run() {
                box.removeAllViews();
                TextView name = new TextView(MainActivity.this);
                name.setText(prefs.accentName());
                name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 16);
                name.setPadding(0, 0, 0, Ui.dp(10));
                box.addView(name);
                android.widget.GridLayout grid = new android.widget.GridLayout(MainActivity.this);
                grid.setColumnCount(6);
                int cur = prefs.accent();
                int sz = Math.round(52 * Ui.density);
                for (int i = 0; i < Prefs.ACCENTS.length; i++) {
                    final int col = Prefs.ACCENTS[i];
                    View sw;
                    if (col == cur) {
                        Shapes.CookieImage ci = new Shapes.CookieImage(MainActivity.this, 9);
                        ci.setColor(col);
                        ci.setIcon(new Icon(Icon.CHECK, Ui.lch(col)[0] > 60 ? 0xFF1A1C1E : 0xFFFFFFFF));
                        sw = ci;
                    } else {
                        sw = new View(MainActivity.this);
                        GradientDrawable g = new GradientDrawable();
                        g.setShape(GradientDrawable.OVAL);
                        g.setColor(col);
                        sw.setBackground(g);
                    }
                    sw.setContentDescription(Prefs.ACCENT_NAMES[i]);
                    sw.setClickable(true);
                    sw.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            prefs.accent(col);
                            rebuild();
                            render[0].run();
                        }
                    });
                    android.widget.GridLayout.LayoutParams lp = new android.widget.GridLayout.LayoutParams();
                    lp.width = sz;
                    lp.height = sz;
                    int m = Math.round(5 * Ui.density);
                    lp.setMargins(m, m, m, m);
                    grid.addView(sw, lp);
                }
                box.addView(grid);
            }
        };
        render[0].run();
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        dialog().setTitle("Akzentfarbe").setView(sv)
                .setPositiveButton("Fertig", null)
                .setNeutralButton("Eigene Farbe", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        askText("Eigene Farbe (Hex, z. B. #4CC3E0)",
                                String.format("#%06X", prefs.accent() & 0xFFFFFF), new TextEntered() {
                                    @Override
                                    public void entered(String t) {
                                        try {
                                            String h = t.trim();
                                            if (!h.startsWith("#")) h = "#" + h;
                                            prefs.accent(android.graphics.Color.parseColor(h));
                                            rebuild();
                                        } catch (Exception e) {
                                            toast("Ungültiger Farbcode");
                                        }
                                        accentPicker();
                                    }
                                });
                    }
                }).show();
    }

    private static void deleteTree(java.io.File f) {
        java.io.File[] l = f.listFiles();
        if (l != null) for (java.io.File c : l) deleteTree(c);
        f.delete();
    }

    private String roleName(String role) {
        return roleName(role, "keine gefunden");
    }

    private String roleName(String role, String fallback) {
        String chosen = prefs.app(role);
        String pkg = apps.forRole(prefs, role);
        if (pkg == null) return fallback;
        return apps.label(pkg) + (chosen == null ? " (auto)" : "");
    }

    private void pickRole(final String role) {
        String title;
        if (Apps.ROLE_MAP.equals(role)) title = "Navigations-App";
        else if (Apps.ROLE_MUSIC.equals(role)) title = "Musik-App";
        else if (Apps.ROLE_RADIO.equals(role)) title = "Radio-App";
        else if (Apps.ROLE_BT.equals(role)) title = "Bluetooth-App";
        else if (Apps.ROLE_PHONE.equals(role)) title = "Telefon-App";
        else title = "CarPlay-/Android-Auto-App";
        pickApp(title, true, new AppPicked() {
            @Override
            public void picked(String pkg) {
                prefs.app(role, pkg);
                rebuild();
            }
        });
    }

    private interface AppPicked {
        void picked(String pkg);   // null = automatisch
    }

    private void pickApp(String title, final boolean withAuto, final AppPicked cb) {
        if (allApps.isEmpty()) {
            toast("Apps werden noch geladen …");
            loadApps();
            return;
        }
        ListView lv = new ListView(this);
        final AppAdapter ad = new AppAdapter(true, withAuto);
        lv.setAdapter(ad);
        lv.setDivider(null);
        final AlertDialog dlg = dialog().setTitle(title).setView(lv).setNegativeButton("Abbrechen", null).create();
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                Apps.App a = (Apps.App) ad.getItem(pos);
                dlg.dismiss();
                cb.picked(a == null ? null : a.pkg);
            }
        });
        dlg.show();
    }

    private void openHomeSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            // Fallback: Auswahl über die Home-Taste erzwingen
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            try {
                startActivity(Intent.createChooser(i, "Startbildschirm wählen"));
            } catch (Throwable ignored) {
                toast("Bitte in den Android-Einstellungen unter Apps > Standard-Apps wählen");
            }
        }
    }

    // ================================================================= Berechtigungen / Ersteinrichtung

    private boolean hasLocation() {
        return Build.VERSION.SDK_INT < 23
                || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void onboarding() {
        String msg = "Lumen Drive braucht zwei Freigaben:\n\n"
                + "• Standort – für Live-Karte, Tacho, Höhe, Kompass, Tripzähler, Wetter und den automatischen "
                + "Tag/Nacht-Wechsel. Alles bleibt auf dem Gerät.\n\n"
                + "• Benachrichtigungszugriff – nur damit die Musikkarte Titel, Cover und Status der laufenden "
                + "App zeigen kann. Benachrichtigungen werden nicht gelesen oder gespeichert.";
        dialog().setTitle("Willkommen").setMessage(msg).setCancelable(false)
                .setPositiveButton("Weiter", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        prefs.onboarded(true);
                        if (!hasLocation() && Build.VERSION.SDK_INT >= 23) {
                            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
                        } else {
                            askMusicAccess();
                        }
                    }
                }).show();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_LOCATION) {
            if (hasLocation()) {
                gps.start();
                weatherAt = 0;
            }
            if (!music.hasAccess()) askMusicAccess();
            else askHome();
        }
    }

    private void askMusicAccess() {
        if (music.hasAccess()) {
            askHome();
            return;
        }
        dialog().setTitle("Musikanzeige")
                .setMessage("Erlaube Lumen Drive im nächsten Bildschirm den Benachrichtigungszugriff.\n\n"
                        + "Falls deine Head Unit diese Einstellung versteckt, geht es per ADB:\n"
                        + "adb shell cmd notification allow_listener ch.lumen.drive/ch.lumen.drive.MediaListener")
                .setPositiveButton("Öffnen", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        try {
                            startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        } catch (Throwable t) {
                            toast("Diese Einstellung fehlt auf dem Gerät – bitte per ADB freischalten");
                        }
                    }
                })
                .setNegativeButton("Später", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        askHome();
                    }
                }).show();
    }

    private void askHome() {
        if (isDefaultHome()) return;
        dialog().setTitle("Als Startbildschirm?")
                .setMessage("Damit die Home-Taste immer Lumen Drive öffnet, wähle es als Standard-Startbildschirm.")
                .setPositiveButton("Festlegen", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        openHomeSettings();
                    }
                }).setNegativeButton("Später", null).show();
    }

    private boolean isDefaultHome() {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo ri = getPackageManager().resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName);
        } catch (Throwable t) {
            return false;
        }
    }

    // ================================================================= Helfer

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, Ui.night
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
    }

    private ImageView glyph(int type, int sizePx, int bg, int fg, float iconRatio) {
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(new Icon(type, fg));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = Math.round(sizePx * (1f - iconRatio) / 2f);
        iv.setPadding(pad, pad, pad, pad);
        iv.setBackground(Ui.pressable(bg, sizePx / 2f / Ui.density / Ui.scale));
        iv.setClickable(true);
        return iv;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
