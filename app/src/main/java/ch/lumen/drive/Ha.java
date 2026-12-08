package ch.lumen.drive;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Knöpfe für Home Assistant (z. B. Garagentor, Licht). Spricht die REST-API mit einem
 * langlebigen Zugriffstoken an. Unterwegs braucht es eine von aussen erreichbare HA-Adresse
 * (z. B. Nabu Casa) und Internet über den Handy-Hotspot.
 */
final class Ha {
    static final class Btn {
        String name, entity;

        Btn(String name, String entity) {
            this.name = name;
            this.entity = entity;
        }
    }

    static final class Entity {
        final String id, name;

        Entity(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    static final int MAX = 6;
    private static final String[] DOMAINS = {"script", "scene", "cover", "button", "switch", "light",
            "input_boolean", "lock", "automation", "input_button", "fan"};

    private final SharedPreferences sp;

    Ha(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("ha", Context.MODE_PRIVATE);
    }

    String url() {
        return sp.getString("url", "");
    }

    String token() {
        return sp.getString("token", "");
    }

    void setAccess(String url, String token) {
        String u = url == null ? "" : url.trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        if (!u.isEmpty() && !u.startsWith("http")) u = "https://" + u;
        sp.edit().putString("url", u).putString("token", token == null ? "" : token.trim()).apply();
    }

    boolean configured() {
        return !url().isEmpty() && !token().isEmpty();
    }

    List<Btn> buttons() {
        List<Btn> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString("buttons", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Btn(o.getString("name"), o.getString("entity")));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    void saveButtons(List<Btn> list) {
        JSONArray a = new JSONArray();
        try {
            for (Btn b : list) a.put(new JSONObject().put("name", b.name).put("entity", b.entity));
        } catch (Exception ignored) {
        }
        sp.edit().putString("buttons", a.toString()).apply();
    }

    /** Hintergrund-Thread. null = Fehler, sonst passende Entitäten (Skripte, Szenen, Tore, Schalter …). */
    List<Entity> entities() {
        String body = request("GET", "/api/states", null);
        if (body == null) return null;
        List<Entity> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(body);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String id = o.getString("entity_id");
                String dom = id.substring(0, id.indexOf('.'));
                boolean ok = false;
                for (String d : DOMAINS) if (d.equals(dom)) ok = true;
                if (!ok) continue;
                JSONObject attr = o.optJSONObject("attributes");
                String name = attr != null ? attr.optString("friendly_name", id) : id;
                out.add(new Entity(id, name));
            }
        } catch (Exception e) {
            return null;
        }
        Collections.sort(out, new Comparator<Entity>() {
            @Override
            public int compare(Entity x, Entity y) {
                return x.name.compareToIgnoreCase(y.name);
            }
        });
        return out;
    }

    /** Hintergrund-Thread. Löst die passende Aktion für die Entität aus. */
    boolean press(Btn b) {
        String id = b.entity;
        int dot = id.indexOf('.');
        if (dot < 0) return false;
        String dom = id.substring(0, dot);
        String service;
        switch (dom) {
            case "script":
            case "scene":
                service = "turn_on";
                break;
            case "button":
            case "input_button":
                service = "press";
                break;
            case "automation":
                service = "trigger";
                break;
            case "lock":
                service = "open";
                break;
            default:
                service = "toggle"; // cover, switch, light, input_boolean, fan
        }
        String body;
        try {
            body = new JSONObject().put("entity_id", id).toString();
        } catch (Exception e) {
            return false;
        }
        return request("POST", "/api/services/" + dom + "/" + service, body) != null;
    }

    /** Hintergrund-Thread. true = Adresse und Token funktionieren. */
    boolean test() {
        return request("GET", "/api/", null) != null;
    }

    private String request(String method, String path, String json) {
        if (!configured()) return null;
        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) new URL(url() + path).openConnection();
            con.setConnectTimeout(6000);
            con.setReadTimeout(10000);
            con.setRequestMethod(method);
            con.setRequestProperty("Authorization", "Bearer " + token());
            con.setRequestProperty("Content-Type", "application/json");
            if (json != null) {
                con.setDoOutput(true);
                try (OutputStream os = con.getOutputStream()) {
                    os.write(json.getBytes("UTF-8"));
                }
            }
            int code = con.getResponseCode();
            if (code < 200 || code >= 300) return null;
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
}
