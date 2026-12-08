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

public final class MainActivity extends Activity implements Gps.Listener, Music.Listener, MapView.Callbacks {
    private static final int REQ_LOCATION = 1;
    private static final int MAX_FAVS = 7;
    private static final long WEATHER_EVERY = 20 * 60_000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Prefs prefs;
    private Apps apps;
    private Gps gps;
    private Music music;
    private Vitals vitals;
    private MapView map;

    private List<Apps.App> allApps = new ArrayList<>();
    private Weather weather;
    private long weatherAt;
    private boolean nightNow;
    private boolean resumed;

    // Ansichten (werden bei jedem Neuaufbau neu gesetzt)
    private FrameLayout root;
    private TextView clock, date, weatherTemp, weatherText, vitalsText;
    private View weatherBox, vitalsBox;
    private TextView speedValue, compassText, altitudeText;
    private TextView tripDist, tripTime, sprintText;
    private TextView musicTitle, musicArtist, musicSource;
    private ImageView musicArt, playBtn;
    private ProgressLine musicProgress;
    private ImageView followBtn;
    private TextView prefetchChip;
    private ImageView btBtn;
    private String prefetchText;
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
        map = new MapView(this);
        map.setCallbacks(this);
        map.setStart(prefs.lastLat(), prefs.lastLon(), prefs.hasLastPos());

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
        map.shutdown();
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home-Taste: App-Liste schliessen und Karte wieder auf die Position setzen
        if (appsOverlay != null && appsOverlay.getVisibility() == View.VISIBLE) showApps(false);
        else map.setFollow(true);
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
        map.configure(nightNow, prefs.accent(), prefs.headingUp(), prefs.autoZoom(), map.zoom(), prefs.mapSource());
        if (map.getParent() != null) ((ViewGroup) map.getParent()).removeView(map);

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
            LinearLayout.LayoutParams sideLp = new LinearLayout.LayoutParams(Ui.dp(88), ViewGroup.LayoutParams.MATCH_PARENT);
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

    private View buildSidebar(boolean horizontal) {
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        side.setGravity(Gravity.CENTER);
        int pad = Ui.dp(10);
        side.setPadding(pad, pad, pad, pad);

        List<String> favs = favorites();
        int size = Ui.dp(60);
        for (int i = 0; i < favs.size(); i++) {
            final int idx = i;
            final String pkg = favs.get(i);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int ip = Ui.dp(10);
            iv.setPadding(ip, ip, ip, ip);
            iv.setBackground(Ui.pressable(Ui.card, 18));
            Drawable ic = apps.icon(pkg);
            if (ic != null) {
                ic = ic.mutate();
                ic.setColorFilter(iconFilter());
            }
            iv.setImageDrawable(ic);
            if (prefs.iconStyle() != Prefs.ICON_COLOR) iv.setImageAlpha(Ui.night ? 225 : 235);
            iv.setContentDescription(apps.label(pkg));
            iv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!apps.launch(pkg)) toast("App nicht gefunden");
                }
            });
            iv.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    favoriteMenu(idx);
                    return true;
                }
            });
            side.addView(iv, sideLp(horizontal, size));
        }
        if (favs.size() < MAX_FAVS) {
            ImageView add = glyph(Icon.PLUS, size, Ui.withAlpha(Ui.card, 0x80), Ui.textFaint, 0.42f);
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
            side.addView(add, sideLp(horizontal, size));
        }

        View spacer = new View(this);
        side.addView(spacer, horizontal ? new LinearLayout.LayoutParams(0, 1, 1f) : new LinearLayout.LayoutParams(1, 0, 1f));

        ImageView all = glyph(Icon.APPS, size, Ui.card, Ui.text, 0.46f);
        all.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showApps(true);
            }
        });
        side.addView(all, sideLp(horizontal, size));
        ImageView set = glyph(Icon.SETTINGS, size, Ui.card, Ui.text, 0.5f);
        set.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                settings();
            }
        });
        side.addView(set, sideLp(horizontal, size));
        return side;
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
            int a = Ui.accent;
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

        grid.addView(buildMapCard(), new LinearLayout.LayoutParams(0, -1, 1.3f));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, -1, 1f);
        rightLp.leftMargin = Ui.dp(10);
        grid.addView(right, rightLp);

        right.addView(buildMusicCard(), new LinearLayout.LayoutParams(-1, 0, 1.05f));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        rowLp.topMargin = Ui.dp(10);
        right.addView(row, rowLp);
        row.addView(buildSpeedCard(), new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams tripLp = new LinearLayout.LayoutParams(0, -1, 1f);
        tripLp.leftMargin = Ui.dp(10);
        row.addView(buildTripCard(), tripLp);
        return dash;
    }

    private View buildStatusRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(6), 0, Ui.dp(4), 0);

        clock = Ui.text(this, 46, Ui.text, Ui.LIGHT);
        row.addView(clock);
        LinearLayout dcol = new LinearLayout(this);
        dcol.setOrientation(LinearLayout.VERTICAL);
        dcol.setPadding(Ui.dp(14), 0, 0, 0);
        date = Ui.text(this, 15, Ui.textDim, Ui.REGULAR);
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
        vitalsText = Ui.text(this, 14, Ui.textDim, Ui.MEDIUM);
        vb.addView(vitalsText);
        vitalsBox = vb;
        row.addView(vb, chipLp());

        // Wetter
        LinearLayout wb = chip();
        weatherTemp = Ui.text(this, 22, Ui.text, Ui.LIGHT);
        weatherText = Ui.text(this, 14, Ui.textDim, Ui.REGULAR);
        weatherText.setPadding(Ui.dp(8), 0, 0, 0);
        wb.addView(weatherTemp);
        wb.addView(weatherText);
        weatherBox = wb;
        row.addView(wb, chipLp());
        return row;
    }

    private ImageView statusButton(int icon, final String role) {
        ImageView b = glyph(icon, Ui.dp(48), Ui.card, Ui.text, icon == Icon.BLUETOOTH ? 0.5f : 0.46f);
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
        btBtn.setImageDrawable(new Icon(Icon.BLUETOOTH, on ? Ui.accent : Ui.textFaint));
    }

    private LinearLayout chip() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(Ui.dp(16), 0, Ui.dp(16), 0);
        l.setBackground(Ui.round(Ui.card, 24));
        return l;
    }

    private LinearLayout.LayoutParams chipLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.dp(48));
        lp.leftMargin = Ui.dp(10);
        return lp;
    }

    private View buildMapCard() {
        FrameLayout card = new FrameLayout(this);
        card.setBackground(Ui.round(Ui.card, 22));
        card.setClipToOutline(true);
        card.addView(map, new FrameLayout.LayoutParams(-1, -1));

        // oben links: Navi-App öffnen
        LinearLayout open = new LinearLayout(this);
        open.setOrientation(LinearLayout.HORIZONTAL);
        open.setGravity(Gravity.CENTER_VERTICAL);
        open.setPadding(Ui.dp(12), 0, Ui.dp(16), 0);
        open.setBackground(Ui.pressable(Ui.withAlpha(Ui.card, 0xE6), 20));
        ImageView navIc = new ImageView(this);
        navIc.setImageDrawable(new Icon(Icon.NAV, Ui.accent));
        open.addView(navIc, new LinearLayout.LayoutParams(Ui.dp(22), Ui.dp(22)));
        String mapPkg = apps.forRole(prefs, Apps.ROLE_MAP);
        TextView ot = Ui.text(this, 15, Ui.text, Ui.MEDIUM);
        ot.setText(mapPkg != null ? apps.label(mapPkg) : "Navigation");
        ot.setPadding(Ui.dp(8), 0, 0, 0);
        open.addView(ot);
        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onMapTap();
            }
        });
        FrameLayout.LayoutParams olp = new FrameLayout.LayoutParams(-2, Ui.dp(40), Gravity.TOP | Gravity.START);
        olp.setMargins(Ui.dp(12), Ui.dp(12), 0, 0);
        card.addView(open, olp);

        // rechts: Zoom und Folgen
        LinearLayout ctl = new LinearLayout(this);
        ctl.setOrientation(LinearLayout.VERTICAL);
        int s = Ui.dp(46);
        ImageView plus = glyph(Icon.PLUS, s, Ui.withAlpha(Ui.card, 0xE6), Ui.text, 0.5f);
        ImageView minus = glyph(Icon.MINUS, s, Ui.withAlpha(Ui.card, 0xE6), Ui.text, 0.5f);
        followBtn = glyph(Icon.LOCATE, s, Ui.withAlpha(Ui.card, 0xE6), Ui.accent, 0.46f);
        plus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                map.zoomBy(1);
                prefs.mapZoom(map.zoom());
            }
        });
        minus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                map.zoomBy(-1);
                prefs.mapZoom(map.zoom());
            }
        });
        followBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                map.setFollow(true);
            }
        });
        for (ImageView b : new ImageView[]{plus, minus, followBtn}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
            lp.bottomMargin = Ui.dp(8);
            ctl.addView(b, lp);
        }
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL);
        clp.rightMargin = Ui.dp(12);
        card.addView(ctl, clp);

        // unten links: Fortschritt beim Speichern der Offline-Karte
        prefetchChip = Ui.text(this, 13, Ui.text, Ui.MEDIUM);
        prefetchChip.setPadding(Ui.dp(14), Ui.dp(8), Ui.dp(14), Ui.dp(8));
        prefetchChip.setBackground(Ui.round(Ui.withAlpha(Ui.card, 0xE6), 16));
        prefetchChip.setText(prefetchText);
        prefetchChip.setVisibility(prefetchText != null ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        plp.setMargins(Ui.dp(12), 0, 0, Ui.dp(12));
        card.addView(prefetchChip, plp);
        onFollowChanged(map.following());
        return card;
    }

    private View buildMusicCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.cardBg());
        int p = Ui.dp(16);
        card.setPadding(p, Ui.dp(14), p, Ui.dp(14));

        // Kopfzeile: Quelle + Radio/CarPlay
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        musicSource = Ui.label(this, "Musik");
        head.addView(musicSource, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(smallChip(Icon.RADIO, "Radio", Apps.ROLE_RADIO));
        String car = apps.forRole(prefs, Apps.ROLE_CAR);
        if (car != null) {
            View cc = smallChip(Icon.PHONE, shortLabel(apps.label(car)), Apps.ROLE_CAR);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = Ui.dp(8);
            head.addView(cc, lp);
        }
        card.addView(head);

        // Mitte: Cover + Titel
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        card.addView(mid, midLp);
        musicArt = new ImageView(this);
        musicArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        musicArt.setBackground(Ui.round(Ui.cardHi, 14));
        musicArt.setClipToOutline(true);
        int art = Ui.dp(84);
        mid.addView(musicArt, new LinearLayout.LayoutParams(art, art));
        LinearLayout tcol = new LinearLayout(this);
        tcol.setOrientation(LinearLayout.VERTICAL);
        tcol.setPadding(Ui.dp(14), 0, 0, 0);
        musicTitle = Ui.text(this, 20, Ui.text, Ui.MEDIUM);
        musicArtist = Ui.text(this, 15, Ui.textDim, Ui.REGULAR);
        musicArtist.setPadding(0, Ui.dp(6), 0, 0);
        tcol.addView(musicTitle);
        tcol.addView(musicArtist);
        mid.addView(tcol, new LinearLayout.LayoutParams(0, -2, 1f));
        View.OnClickListener openMusic = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!music.hasAccess()) {
                    askMusicAccess();
                    return;
                }
                String pkg = music.pkg != null ? music.pkg : apps.forRole(prefs, Apps.ROLE_MUSIC);
                if (!apps.launch(pkg)) pickRole(Apps.ROLE_MUSIC);
            }
        };
        mid.setOnClickListener(openMusic);

        musicProgress = new ProgressLine(this);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, Ui.dp(4));
        plp.bottomMargin = Ui.dp(10);
        card.addView(musicProgress, plp);

        // Steuerung
        LinearLayout ctl = new LinearLayout(this);
        ctl.setOrientation(LinearLayout.HORIZONTAL);
        ctl.setGravity(Gravity.CENTER);
        int s = Ui.dp(50);
        ImageView prev = glyph(Icon.PREV, s, Ui.cardHi, Ui.text, 0.5f);
        playBtn = glyph(Icon.PLAY, Ui.dp(58), Ui.night ? 0xFFFFFFFF : 0xFF111418,
                Ui.night ? 0xFF000000 : 0xFFFFFFFF, 0.46f);
        ImageView next = glyph(Icon.NEXT, s, Ui.cardHi, Ui.text, 0.5f);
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
        LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(s, s);
        LinearLayout.LayoutParams b = new LinearLayout.LayoutParams(Ui.dp(58), Ui.dp(58));
        b.setMargins(Ui.dp(22), 0, Ui.dp(22), 0);
        ctl.addView(prev, a);
        ctl.addView(playBtn, b);
        ctl.addView(next, new LinearLayout.LayoutParams(s, s));
        card.addView(ctl);
        return card;
    }

    private static String shortLabel(String s) {
        return s.length() > 12 ? s.substring(0, 11) + "…" : s;
    }

    private View smallChip(int icon, String text, final String role) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(12), Ui.dp(6));
        l.setBackground(Ui.pressable(Ui.cardHi, 16));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(new Icon(icon, Ui.accent));
        l.addView(iv, new LinearLayout.LayoutParams(Ui.dp(18), Ui.dp(18)));
        TextView t = Ui.text(this, 13, Ui.text, Ui.MEDIUM);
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

    private View buildSpeedCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.cardBg());
        int p = Ui.dp(16);
        card.setPadding(p, Ui.dp(14), p, Ui.dp(14));
        card.addView(Ui.label(this, "Tempo"));

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.BOTTOM | Gravity.START);
        card.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1f));
        speedValue = Ui.text(this, 70, Ui.text, Ui.THIN);
        mid.addView(speedValue);
        TextView unit = Ui.text(this, 15, Ui.textDim, Ui.MEDIUM);
        unit.setText("km/h");
        unit.setPadding(Ui.dp(6), 0, 0, Ui.dp(10));
        mid.addView(unit);

        compassText = Ui.text(this, 15, Ui.text, Ui.MEDIUM);
        altitudeText = Ui.text(this, 14, Ui.textDim, Ui.REGULAR);
        compassText.setPadding(0, Ui.dp(8), 0, Ui.dp(4));
        card.addView(compassText);
        card.addView(altitudeText);
        return card;
    }

    private View buildTripCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.pressable(Ui.card, 22));
        int p = Ui.dp(16);
        card.setPadding(p, Ui.dp(14), p, Ui.dp(14));
        card.addView(Ui.label(this, "Trip"));

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.BOTTOM | Gravity.START);
        card.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1f));
        tripDist = Ui.text(this, 46, Ui.text, Ui.LIGHT);
        mid.addView(tripDist);
        TextView unit = Ui.text(this, 15, Ui.textDim, Ui.MEDIUM);
        unit.setText("km");
        unit.setPadding(Ui.dp(6), 0, 0, Ui.dp(6));
        mid.addView(unit);

        tripTime = Ui.text(this, 15, Ui.text, Ui.MEDIUM);
        tripTime.setPadding(0, Ui.dp(8), 0, Ui.dp(4));
        sprintText = Ui.text(this, 14, Ui.textDim, Ui.REGULAR);
        card.addView(tripTime);
        card.addView(sprintText);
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
        close.setBackground(Ui.pressable(Ui.card, 20));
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
        appsSysChip.setBackground(Ui.pressable(on ? Ui.withAlpha(Ui.accent, 0x55) : Ui.card, 20));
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
                iv.setImageDrawable(new Icon(Icon.SETTINGS, Ui.accent));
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
        if (speedValue == null) return;
        boolean fix = g.hasFix();
        speedValue.setText(fix ? String.valueOf(Math.round(g.speedKmh)) : "–");
        speedValue.setTextColor(fix ? Ui.text : Ui.textFaint);
        if (fix && !Float.isNaN(g.bearing)) {
            compassText.setText(Gps.compass(g.bearing) + "  " + Math.round(g.bearing) + "°");
        } else {
            compassText.setText(fix ? "Kompass: im Stand –" : (hasLocation() ? "Suche GPS …" : "Standort nicht erlaubt"));
        }
        altitudeText.setText(Double.isNaN(g.altitude) ? "Höhe –" : "Höhe " + Math.round(g.altitude) + " m ü. M.");
        if (g.last != null) {
            map.update(g.last.getLatitude(), g.last.getLongitude(), g.bearing, g.speedKmh, fix);
        }
        updateTrip();
    }

    private void updateTrip() {
        if (tripDist == null) return;
        double km = gps.tripMeters / 1000.0;
        tripDist.setText(km < 100 ? String.format(Locale.US, "%.1f", km) : String.valueOf(Math.round(km)));
        long s = gps.tripMillis / 1000;
        tripTime.setText(String.format(Locale.US, "%d:%02d:%02d Fahrzeit", s / 3600, (s / 60) % 60, s % 60));
        float run = gps.sprintRunning();
        String sp;
        if (run >= 0) sp = String.format(Locale.US, "0–100  läuft %.1f s", run);
        else if (gps.sprintLast > 0) sp = String.format(Locale.US, "0–100  %.1f s", gps.sprintLast);
        else sp = "0–100  bereit ab Stillstand";
        if (gps.sprintBest > 0 && run < 0) sp += String.format(Locale.US, " · Best %.1f", gps.sprintBest);
        sprintText.setText(sp);
        sprintText.setTextColor(run >= 0 ? Ui.accent : Ui.textDim);
    }

    @Override
    public void onMusic(Music m) {
        if (musicTitle == null) return;
        if (!m.hasAccess()) {
            musicSource.setText("MUSIK");
            musicTitle.setText("Musikanzeige freischalten");
            musicArtist.setText("Antippen – Tasten funktionieren schon");
            musicArt.setImageDrawable(new Icon(Icon.MUSIC, Ui.textFaint));
            musicArt.setPadding(Ui.dp(22), Ui.dp(22), Ui.dp(22), Ui.dp(22));
            playBtn.setImageDrawable(new Icon(Icon.PLAY, Ui.night ? 0xFF000000 : 0xFFFFFFFF));
            musicProgress.set(-1);
            return;
        }
        String src = m.pkg != null ? apps.label(m.pkg) : null;
        musicSource.setText(("Musik" + (src != null ? "  ·  " + src : "")).toUpperCase());
        if (m.hasSession() && (m.title != null || m.artist != null)) {
            musicTitle.setText(m.title != null ? m.title : "Unbekannter Titel");
            musicArtist.setText(m.artist != null ? m.artist : "");
        } else {
            String def = apps.forRole(prefs, Apps.ROLE_MUSIC);
            musicTitle.setText("Keine Wiedergabe");
            musicArtist.setText(def != null ? "Antippen öffnet " + apps.label(def) : "Antippen, um eine Musik-App zu wählen");
        }
        if (m.art != null) {
            musicArt.setPadding(0, 0, 0, 0);
            musicArt.setImageBitmap(m.art);
        } else {
            Drawable ic = m.pkg != null ? apps.icon(m.pkg) : null;
            int ip = Ui.dp(ic != null ? 16 : 22);
            musicArt.setPadding(ip, ip, ip, ip);
            musicArt.setImageDrawable(ic != null ? ic : new Icon(Icon.MUSIC, Ui.textFaint));
        }
        playBtn.setImageDrawable(new Icon(m.playing ? Icon.PAUSE : Icon.PLAY, Ui.night ? 0xFF000000 : 0xFFFFFFFF));
        updateMusicProgress();
    }

    private void updateMusicProgress() {
        if (musicProgress == null) return;
        long pos = music.position();
        musicProgress.set(music.duration > 0 && pos >= 0 ? (float) pos / music.duration : -1);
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

    // ================================================================= Karte

    @Override
    public void onMapTap() {
        String pkg = apps.forRole(prefs, Apps.ROLE_MAP);
        if (pkg != null && apps.launch(pkg)) return;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            pickRole(Apps.ROLE_MAP);
        }
    }

    @Override
    public void onFollowChanged(boolean follow) {
        if (followBtn != null) followBtn.setAlpha(follow ? 0.45f : 1f);
    }

    // ================================================================= Einstellungen

    private void settings() {
        final String[] items = {
                "Design: " + Prefs.THEME_NAMES[prefs.theme()],
                "Akzentfarbe: " + Prefs.ACCENT_NAMES[prefs.accentIndex()],
                "Leiste: " + Prefs.BAR_NAMES[prefs.bar()],
                "Symbole in der Leiste: " + Prefs.ICON_NAMES[prefs.iconStyle()],
                "Grösse: " + prefs.scale() + " %",
                "Karte in Fahrtrichtung: " + (prefs.headingUp() ? "an" : "aus (Norden oben)"),
                "Karte zoomt mit Tempo: " + (prefs.autoZoom() ? "an" : "aus"),
                "Kartenquelle: " + MapView.SRC_NAMES[prefs.mapSource()],
                map.isPrefetching() ? "Offline-Karte: Download abbrechen" : "Karte offline speichern …",
                "Navigations-App: " + roleName(Apps.ROLE_MAP),
                "Musik-App: " + roleName(Apps.ROLE_MUSIC),
                "Radio-App: " + roleName(Apps.ROLE_RADIO),
                "CarPlay-/Android-Auto-App: " + roleName(Apps.ROLE_CAR),
                "Bluetooth-App: " + roleName(Apps.ROLE_BT, "Android-Einstellungen"),
                "Telefon-App: " + roleName(Apps.ROLE_PHONE, "Wähltastatur"),
                "Tacho-Korrektur: " + (prefs.speedOffset() > 0 ? "+" : "") + prefs.speedOffset() + " %",
                "Wetter: " + (prefs.weather() ? "an" : "aus"),
                "Systemwerte: " + (prefs.vitals() ? "an" : "aus"),
                "Berechtigungen prüfen",
                "Als Startbildschirm festlegen",
                "Android-Einstellungen",
        };
        dialog().setTitle("Lumen Drive").setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                boolean reopen = true;
                switch (which) {
                    case 0:
                        prefs.theme((prefs.theme() + 1) % Prefs.THEME_NAMES.length);
                        nightNow = computeNight();
                        break;
                    case 1:
                        prefs.accentIndex((prefs.accentIndex() + 1) % Prefs.ACCENTS.length);
                        break;
                    case 2:
                        prefs.bar((prefs.bar() + 1) % Prefs.BAR_NAMES.length);
                        break;
                    case 3:
                        prefs.iconStyle((prefs.iconStyle() + 1) % Prefs.ICON_NAMES.length);
                        break;
                    case 4: {
                        int i = 0;
                        for (int k = 0; k < Prefs.SCALES.length; k++) if (Prefs.SCALES[k] == prefs.scale()) i = k;
                        prefs.scale(Prefs.SCALES[(i + 1) % Prefs.SCALES.length]);
                        break;
                    }
                    case 5:
                        prefs.headingUp(!prefs.headingUp());
                        break;
                    case 6:
                        prefs.autoZoom(!prefs.autoZoom());
                        break;
                    case 7:
                        prefs.mapSource((prefs.mapSource() + 1) % MapView.SRC_NAMES.length);
                        break;
                    case 8:
                        if (map.isPrefetching()) map.cancelPrefetch();
                        else offlineMapDialog();
                        return;
                    case 9:
                        pickRole(Apps.ROLE_MAP);
                        return;
                    case 10:
                        pickRole(Apps.ROLE_MUSIC);
                        return;
                    case 11:
                        pickRole(Apps.ROLE_RADIO);
                        return;
                    case 12:
                        pickRole(Apps.ROLE_CAR);
                        return;
                    case 13:
                        pickRole(Apps.ROLE_BT);
                        return;
                    case 14:
                        pickRole(Apps.ROLE_PHONE);
                        return;
                    case 15: {
                        int v = prefs.speedOffset() + 1;
                        if (v > 10) v = -10;
                        prefs.speedOffset(v);
                        break;
                    }
                    case 16:
                        prefs.weather(!prefs.weather());
                        if (prefs.weather()) weatherAt = 0;
                        break;
                    case 17:
                        prefs.vitals(!prefs.vitals());
                        break;
                    case 18:
                        reopen = false;
                        onboarding();
                        break;
                    case 19:
                        reopen = false;
                        openHomeSettings();
                        break;
                    case 20:
                        reopen = false;
                        try {
                            startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        } catch (Throwable t) {
                            toast("Nicht verfügbar");
                        }
                        break;
                }
                rebuild();
                if (reopen) settings();
            }
        }).setNegativeButton("Fertig", null).show();
    }

    private void offlineMapDialog() {
        final double lat = gps.last != null ? gps.last.getLatitude() : prefs.lastLat();
        final double lon = gps.last != null ? gps.last.getLongitude() : prefs.lastLon();
        String[] items = {
                "Umgebung 25 km, detailliert (ca. 120 MB)",
                "Ganze Schweiz, Übersicht (ca. 60 MB)",
                "Ganze Schweiz, mit Strassen (ca. 250 MB)"};
        dialog().setTitle("Landeskarte offline speichern").setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                if (prefs.mapSource() != MapView.SRC_SWISS) {
                    prefs.mapSource(MapView.SRC_SWISS);
                    rebuild();
                }
                if (which == 0) {
                    double dLat = 25 / 111.0, dLon = 25 / (111.0 * Math.cos(Math.toRadians(lat)));
                    map.prefetch(lat - dLat, lon - dLon, lat + dLat, lon + dLon, 8, 15, progress);
                } else if (which == 1) {
                    map.prefetch(45.8, 5.9, 47.85, 10.55, 7, 12, progress);
                } else {
                    map.prefetch(45.8, 5.9, 47.85, 10.55, 7, 13, progress);
                }
                toast("Download läuft im Hintergrund – WLAN empfohlen");
            }
        }).setNegativeButton("Abbrechen", null).show();
    }

    private final MapView.Progress progress = new MapView.Progress() {
        @Override
        public void onProgress(int done, int total, boolean finished) {
            if (finished) {
                prefetchText = null;
                toast(total == 0 ? "Gebiet ist schon offline gespeichert" : "Offline-Karte gespeichert (" + done + " Kacheln)");
            } else {
                prefetchText = "Offline-Karte  " + (total > 0 ? done * 100 / total : 0) + " %";
            }
            if (prefetchChip != null) {
                prefetchChip.setText(prefetchText);
                prefetchChip.setVisibility(prefetchText != null ? View.VISIBLE : View.GONE);
            }
        }
    };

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

    /** Dünner Fortschrittsbalken für die Musik. */
    private static final class ProgressLine extends View {
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float value = -1;

        ProgressLine(Context c) {
            super(c);
            bg.setColor(Ui.line == 0 ? 0x22FFFFFF : Ui.withAlpha(Ui.textFaint, 0x55));
            fg.setColor(Ui.accent);
        }

        void set(float v) {
            if (Math.abs(v - value) < 0.001f) return;
            value = v;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float h = getHeight(), rad = h / 2f;
            r.set(0, 0, getWidth(), h);
            c.drawRoundRect(r, rad, rad, bg);
            if (value >= 0) {
                r.right = getWidth() * Math.max(0, Math.min(1, value));
                c.drawRoundRect(r, rad, rad, fg);
            }
        }
    }
}
