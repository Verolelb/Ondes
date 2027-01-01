package com.ondes.radio;

import org.json.JSONObject;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Une station de radio (données de l'annuaire radio-browser). */
public class Station implements Serializable {
    private static final long serialVersionUID = 1L;

    public String uuid = "";
    public String name = "";
    public String url = "";
    public String urlResolved = "";
    public String homepage = "";
    public String favicon = "";
    public String tags = "";
    public String country = "";
    public String countryCode = "";
    public String state = "";
    public String language = "";
    public String codec = "";
    public int bitrate = 0;
    public int votes = 0;
    public int clickcount = 0;
    public int clicktrend = 0;
    public boolean hls = false;
    public boolean lastCheckOk = true;

    public static Station fromJson(JSONObject o) {
        Station s = new Station();
        if (o == null) return s;
        s.uuid = o.optString("stationuuid", "");
        s.name = clean(o.optString("name", ""));
        s.url = o.optString("url", "").trim();
        s.urlResolved = o.optString("url_resolved", "").trim();
        s.homepage = o.optString("homepage", "").trim();
        s.favicon = o.optString("favicon", "").trim();
        s.tags = o.optString("tags", "").trim();
        s.country = o.optString("country", "").trim();
        s.countryCode = o.optString("countrycode", "").trim();
        s.state = o.optString("state", "").trim();
        s.language = o.optString("language", "").trim();
        s.codec = o.optString("codec", "").trim();
        s.bitrate = o.optInt("bitrate", 0);
        s.votes = o.optInt("votes", 0);
        s.clickcount = o.optInt("clickcount", 0);
        s.clicktrend = o.optInt("clicktrend", 0);
        s.hls = o.optBoolean("hls", false);
        s.lastCheckOk = o.optInt("lastcheckok", 1) == 1;
        return s;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("stationuuid", uuid);
            o.put("name", name);
            o.put("url", url);
            o.put("url_resolved", urlResolved);
            o.put("homepage", homepage);
            o.put("favicon", favicon);
            o.put("tags", tags);
            o.put("country", country);
            o.put("countrycode", countryCode);
            o.put("state", state);
            o.put("language", language);
            o.put("codec", codec);
            o.put("bitrate", bitrate);
            o.put("votes", votes);
            o.put("clickcount", clickcount);
            o.put("clicktrend", clicktrend);
            o.put("hls", hls);
            o.put("lastcheckok", lastCheckOk ? 1 : 0);
        } catch (Exception ignored) {
        }
        return o;
    }

    public String streamUrl() {
        if (urlResolved != null && !urlResolved.isEmpty()) return urlResolved;
        return url == null ? "" : url;
    }

    public List<String> tagList() {
        List<String> out = new ArrayList<>();
        if (tags == null) return out;
        for (String t : tags.split(",")) {
            String v = t.trim();
            if (!v.isEmpty()) out.add(v);
        }
        return out;
    }

    public String initial() {
        String n = name == null ? "" : name.trim();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (Character.isLetterOrDigit(c)) return String.valueOf(Character.toUpperCase(c));
        }
        return "R";
    }

    private static String clean(String s) {
        if (s == null) return "";
        String t = s.replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
        return t;
    }

    public String languageList() {
        return language == null ? "" : language.toLowerCase(Locale.ROOT);
    }
}
