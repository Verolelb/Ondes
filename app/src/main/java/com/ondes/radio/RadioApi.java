package com.ondes.radio;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Accès à l'annuaire ouvert radio-browser.info (des milliers de radios du web). */
public class RadioApi {

    private static final String[] MIRRORS = {
            "https://de1.api.radio-browser.info",
            "https://de2.api.radio-browser.info",
            "https://nl1.api.radio-browser.info",
            "https://at1.api.radio-browser.info",
            "https://fi1.api.radio-browser.info"
    };
    private static volatile int mirror = 0;
    public static final String UA = "OndesRadio/1.0 (Android)";

    public static class Tag {
        public String name;
        public int count;
        public Tag(String name, int count) { this.name = name; this.count = count; }
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return s;
        }
    }

    static String http(String urlStr, String method) throws IOException {
        return http(urlStr, method, 8000, 15000);
    }

    static String http(String urlStr, String method, int connectMs, int readMs) throws IOException {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "application/json, */*");
            c.setInstanceFollowRedirects(true);
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toString("UTF-8");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    static String get(String pathAndQuery) throws IOException {
        IOException last = null;
        for (int i = 0; i < MIRRORS.length; i++) {
            int idx = (mirror + i) % MIRRORS.length;
            try {
                String r = http(MIRRORS[idx] + pathAndQuery, "GET");
                mirror = idx;
                return r;
            } catch (IOException e) {
                last = e;
            }
        }
        throw last != null ? last : new IOException("Réseau indisponible");
    }

    public static List<Station> search(Map<String, String> params) throws Exception {
        StringBuilder sb = new StringBuilder("/json/stations/search?");
        for (Map.Entry<String, String> e : params.entrySet()) {
            sb.append(enc(e.getKey())).append('=').append(enc(e.getValue())).append('&');
        }
        String body = get(sb.toString());
        JSONArray arr = new JSONArray(body);
        List<Station> out = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            out.add(Station.fromJson(arr.optJSONObject(i)));
        }
        return out;
    }

    public static List<Tag> topTags() throws Exception {
        String body = get("/json/tags?order=stationcount&reverse=true&hidebroken=true&limit=1500");
        JSONArray arr = new JSONArray(body);
        List<Tag> out = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String n = o.optString("name", "").trim();
            int c = o.optInt("stationcount", 0);
            if (!n.isEmpty() && c > 0) out.add(new Tag(n, c));
        }
        return out;
    }

    /** Retourne des paires {nom, code pays}. */
    public static List<String[]> countries() throws Exception {
        String body = get("/json/countries?order=stationcount&reverse=true&hidebroken=true&limit=260");
        JSONArray arr = new JSONArray(body);
        List<String[]> out = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String n = o.optString("name", "").trim();
            String code = o.optString("iso_3166_1", "").trim();
            if (!n.isEmpty() && !code.isEmpty()) out.add(new String[]{n, code});
        }
        return out;
    }

    public static List<String> languages() throws Exception {
        String body = get("/json/languages?order=stationcount&reverse=true&hidebroken=true&limit=160");
        JSONArray arr = new JSONArray(body);
        List<String> out = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String n = o.optString("name", "").trim();
            if (!n.isEmpty()) out.add(n);
        }
        return out;
    }

    /** Signale une écoute à l'annuaire (compteur de popularité). */
    public static void click(String uuid) {
        if (uuid == null || uuid.isEmpty()) return;
        try {
            get("/json/url/" + enc(uuid));
        } catch (Exception ignored) {
        }
    }

    /** Transforme un lien de playlist .m3u / .pls en lien de flux direct. */
    public static String resolveStream(String url) {
        return resolveStreamQuick(url, 8000, 15000);
    }

    /** Comme resolveStream, avec des délais courts pour ne pas bloquer le démarrage. */
    public static String resolveStreamQuick(String url, int connectMs, int readMs) {
        if (url == null || url.isEmpty()) return url;
        String lower = url.toLowerCase(Locale.ROOT);
        boolean pls = lower.contains(".pls");
        boolean m3u = lower.contains(".m3u") && !lower.contains(".m3u8");
        if (!pls && !m3u) return url;
        try {
            String body = http(url, "GET", connectMs, readMs);
            for (String raw : body.split("\\r?\\n")) {
                String l = raw.trim();
                if (pls) {
                    if (l.toLowerCase(Locale.ROOT).startsWith("file1=")) {
                        String v = l.substring(6).trim();
                        if (v.startsWith("http")) return v;
                    }
                } else if (l.startsWith("http")) {
                    return l;
                }
            }
        } catch (Exception ignored) {
        }
        return url;
    }
}
