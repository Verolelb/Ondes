package com.ondes.radio;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/** Favoris enregistrés sur le téléphone. */
public class Favorites {
    private static final String PREFS = "ondes";
    private static final String KEY = "favorites";

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static List<Station> load(Context c) {
        List<Station> out = new ArrayList<>();
        try {
            String raw = prefs(c).getString(KEY, "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                Station s = Station.fromJson(arr.optJSONObject(i));
                if (!s.streamUrl().isEmpty()) out.add(s);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void save(Context c, List<Station> list) {
        JSONArray arr = new JSONArray();
        for (Station s : list) arr.put(s.toJson());
        prefs(c).edit().putString(KEY, arr.toString()).apply();
    }

    public static boolean contains(List<Station> list, String uuid) {
        for (Station s : list) if (s.uuid.equals(uuid)) return true;
        return false;
    }
}
