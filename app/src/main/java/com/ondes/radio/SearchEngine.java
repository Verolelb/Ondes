package com.ondes.radio;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Recherche souple dans l'annuaire radio-browser.
 * Le texte tapé est comparé aux styles (tags), au nom, au pays et à la langue.
 * Les synonymes (dnb, drum & bass, rap/hip hop, etc.) sont reconnus.
 */
public class SearchEngine {

    public static class Query {
        public String text = "";
        public String tag = "";
        public String country = "";
        public String countryCode = "";
        public String language = "";
        public String codec = "";
        public int bitrateMin = 0;
        public String order = "clicktrend";
        public boolean hideBroken = true;
        public boolean favoritesOnly = false;

        public boolean hasFilters() {
            return !tag.isEmpty() || !countryCode.isEmpty() || !language.isEmpty()
                    || !codec.isEmpty() || bitrateMin > 0 || favoritesOnly;
        }

        public boolean isEmpty() {
            return text.trim().isEmpty() && !hasFilters();
        }
    }

    /** Groupes de synonymes : le premier mot est la forme canonique. */
    private static final String[][] GROUPS = {
            {"drum and bass", "dnb", "drum n bass", "drumnbass", "d and b"},
            {"dubstep", "dub step", "brostep"},
            {"hip hop", "hiphop", "rap"},
            {"rnb", "r and b", "r n b", "rhythm and blues"},
            {"electro", "electronic", "electronica", "edm"},
            {"classical", "classique", "musique classique"},
            {"chillout", "chill out", "chill", "lounge"},
            {"lofi", "lo fi", "lo fi hip hop"},
            {"kpop", "k pop", "korean pop"},
            {"world music", "world", "musique du monde"},
            {"latin", "latino", "latin music", "musica latina"},
            {"80s", "80 s", "eighties", "annees 80", "annee 80"},
            {"90s", "90 s", "nineties", "annees 90"},
            {"psytrance", "psy trance"},
            {"variete", "varietes", "variete francaise", "chanson francaise", "french pop"},
            {"arabic", "arabe", "oriental", "orientale", "arabic music"},
            {"reggaeton", "reggaeton latino"},
            {"funk", "funk music"},
            {"soul", "soul music", "motown"},
            {"reggae", "roots reggae"}
    };

    private static final Map<String, String> CANON = new HashMap<>();
    private static final Map<String, List<String>> ALIASES = new HashMap<>();

    static {
        for (String[] g : GROUPS) {
            List<String> list = new ArrayList<>(Arrays.asList(g));
            ALIASES.put(g[0], list);
            for (String a : g) CANON.put(a, g[0]);
        }
    }

    /** Minuscules, sans accents ni ponctuation, "&" devient "and". */
    public static String norm(String s) {
        if (s == null) return "";
        String t = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        t = t.replace("&", " and ").replace("'", " ").replace("\u2019", " ");
        t = t.replaceAll("[^a-z0-9]+", " ").trim();
        return t;
    }

    static String canonical(String nq) {
        String c = CANON.get(nq);
        return c != null ? c : nq;
    }

    public static List<Station> run(Query q, List<Station> favorites) throws Exception {
        String text = q.text == null ? "" : q.text.trim();
        String nq = norm(text);
        List<Station> favs = favorites == null ? Collections.<Station>emptyList() : favorites;

        if (q.favoritesOnly) {
            return scoreAndFilter(q, nq, favs, !nq.isEmpty());
        }

        if (!nq.isEmpty()) {
            String canon = canonical(nq);
            LinkedHashSet<String> tagQueries = new LinkedHashSet<>();
            tagQueries.add(canon);
            if (ALIASES.containsKey(canon)) tagQueries.addAll(ALIASES.get(canon));
            if (!nq.equals(canon)) tagQueries.add(nq);

            List<Callable<List<Station>>> tasks = new ArrayList<>();
            for (String t : tagQueries) {
                final Map<String, String> p = baseParams(q, true);
                p.put("tag", t);
                p.put("limit", "300");
                p.put("order", "clicktrend");
                tasks.add(new Callable<List<Station>>() {
                    @Override public List<Station> call() throws Exception { return RadioApi.search(p); }
                });
            }
            final Map<String, String> byName = baseParams(q, true);
            byName.put("name", text);
            byName.put("limit", "150");
            byName.put("order", "clicktrend");
            tasks.add(new Callable<List<Station>>() {
                @Override public List<Station> call() throws Exception { return RadioApi.search(byName); }
            });

            List<Station> got = runParallel(tasks);
            Map<String, Station> merged = new LinkedHashMap<>();
            for (Station s : got) {
                String key = s.uuid.isEmpty() ? s.streamUrl() : s.uuid;
                if (!merged.containsKey(key)) merged.put(key, s);
            }
            List<Station> first = scoreAndFilter(q, nq, new ArrayList<>(merged.values()), true);
            if (!first.isEmpty() || nq.length() < 4) return first;

            // Aucun résultat : tolérance aux fautes de frappe (préfixes du mot tapé).
            LinkedHashSet<String> tries = new LinkedHashSet<>();
            tries.add(nq.substring(0, nq.length() - 1));
            tries.add(nq.substring(0, 4));
            List<Callable<List<Station>>> tasks2 = new ArrayList<>();
            for (String t : tries) {
                final Map<String, String> p = baseParams(q, true);
                p.put("tag", t);
                p.put("limit", "250");
                p.put("order", "clicktrend");
                tasks2.add(new Callable<List<Station>>() {
                    @Override public List<Station> call() throws Exception { return RadioApi.search(p); }
                });
            }
            for (String t : tries) {
                final Map<String, String> p = baseParams(q, true);
                p.put("name", t);
                p.put("limit", "100");
                p.put("order", "clicktrend");
                tasks2.add(new Callable<List<Station>>() {
                    @Override public List<Station> call() throws Exception { return RadioApi.search(p); }
                });
            }
            Map<String, Station> merged2 = new LinkedHashMap<>();
            for (Station s : runParallel(tasks2)) {
                String key = s.uuid.isEmpty() ? s.streamUrl() : s.uuid;
                if (!merged2.containsKey(key)) merged2.put(key, s);
            }
            return scoreAndFilter(q, nq, new ArrayList<>(merged2.values()), true);
        }

        // Pas de texte : filtres ou classement général.
        Map<String, String> p = baseParams(q, false);
        p.put("limit", q.hasFilters() ? "400" : "120");
        p.put("order", q.order);
        if (!"name".equals(q.order)) p.put("reverse", "true");

        List<Station> got = RadioApi.search(p);
        Set<String> seen = new HashSet<>();
        List<Station> out = new ArrayList<>();
        for (Station s : got) {
            if (s.streamUrl().isEmpty()) continue;
            if (!passes(q, s)) continue;
            String key = s.uuid.isEmpty() ? s.streamUrl() : s.uuid;
            if (!seen.add(key)) continue;
            out.add(s);
        }
        sortByOrder(out, q.order);
        return out;
    }

    static Map<String, String> baseParams(Query q, boolean forText) {
        Map<String, String> p = new LinkedHashMap<>();
        if (q.hideBroken) p.put("hidebroken", "true");
        if (!q.codec.isEmpty() && !"HLS".equals(q.codec)) p.put("codec", q.codec);
        if (q.bitrateMin > 0) p.put("bitrateMin", String.valueOf(q.bitrateMin));
        if (!q.language.isEmpty()) p.put("language", q.language);
        if (!q.countryCode.isEmpty()) p.put("countrycode", q.countryCode);
        if (!forText && !q.tag.isEmpty()) {
            p.put("tag", q.tag);
            p.put("tagExact", "true");
        }
        return p;
    }

    static List<Station> runParallel(List<Callable<List<Station>>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(5, Math.max(1, tasks.size())));
        List<Station> out = new ArrayList<>();
        Exception err = null;
        try {
            List<Future<List<Station>>> fs = pool.invokeAll(tasks, 25, TimeUnit.SECONDS);
            for (Future<List<Station>> f : fs) {
                try {
                    out.addAll(f.get());
                } catch (Exception e) {
                    err = e;
                }
            }
        } finally {
            pool.shutdownNow();
        }
        if (out.isEmpty() && err != null) throw err;
        return out;
    }

    static class Scored {
        Station s;
        double score;
        Scored(Station s, double score) { this.s = s; this.score = score; }
    }

    static List<Station> scoreAndFilter(Query q, String nq, List<Station> in, boolean requireMatch) {
        String canon = nq.isEmpty() ? "" : canonical(nq);
        List<String> vars;
        if (nq.isEmpty()) {
            vars = Collections.emptyList();
        } else if (ALIASES.containsKey(canon)) {
            vars = new ArrayList<>(ALIASES.get(canon));
        } else {
            vars = new ArrayList<>();
            vars.add(nq);
        }
        if (!nq.isEmpty() && !vars.contains(nq)) vars.add(nq);

        List<Scored> scored = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Station s : in) {
            if (s == null || s.streamUrl().isEmpty()) continue;
            String key = s.uuid.isEmpty() ? s.streamUrl() : s.uuid;
            if (!seen.add(key)) continue;
            if (!passes(q, s)) continue;
            double sc = nq.isEmpty() ? 0 : textScore(s, canon, vars);
            if (requireMatch && sc <= 0) continue;
            if (!nq.isEmpty()) {
                // Une radio spécialisée (peu de styles) passe avant une radio généraliste.
                int nt = s.tagList().size();
                sc += nt <= 2 ? 15 : nt <= 4 ? 9 : nt <= 8 ? 3 : nt >= 16 ? -7 : 0;
                sc += Math.min(14, Math.log10(s.clickcount + 1) * 3.5) + Math.min(5, Math.log10(s.votes + 1) * 2);
            }
            scored.add(new Scored(s, sc));
        }
        Collections.sort(scored, new Comparator<Scored>() {
            @Override public int compare(Scored a, Scored b) { return Double.compare(b.score, a.score); }
        });
        List<Station> out = new ArrayList<>(scored.size());
        for (Scored x : scored) out.add(x.s);
        return out;
    }

    static double textScore(Station s, String canon, List<String> vars) {
        double best = 0;
        if (s.tags != null && !s.tags.isEmpty()) {
            for (String rt : s.tags.toLowerCase(Locale.ROOT).split(",")) {
                String nt = norm(rt);
                if (nt.isEmpty()) continue;
                double ts = matchScore(nt, canon, vars, true);
                if (ts > best) best = ts;
            }
        }
        double ns = matchScore(norm(s.name), canon, vars, false);
        if (ns > best) best = ns;

        if (best < 38 && s.country != null && !s.country.isEmpty()) {
            String nc = norm(s.country);
            for (String v : vars) {
                if (nc.equals(v) || nc.startsWith(v + " ") || nc.contains(" " + v + " ")) {
                    best = Math.max(best, 38);
                    break;
                }
            }
        }
        if (best < 34 && s.language != null && !s.language.isEmpty()) {
            String nl = norm(s.language);
            for (String v : vars) {
                if (nl.equals(v) || nl.startsWith(v + " ") || nl.contains(" " + v + " ")) {
                    best = Math.max(best, 34);
                    break;
                }
            }
        }
        return best;
    }

    static double matchScore(String field, String canon, List<String> vars, boolean isTag) {
        if (field.isEmpty()) return 0;
        if (field.equals(canon)) return isTag ? 100 : 95;
        for (String v : vars) {
            if (field.equals(v)) return isTag ? 96 : 92;
        }
        String[] words = field.split(" ");
        for (String v : vars) {
            if (v.isEmpty()) continue;
            if (v.contains(" ") && v.length() >= 6 && Math.abs(field.length() - v.length()) <= 2
                    && lev(field, v, 2) <= 2) {
                return isTag ? 84 : 88;
            }
            if (field.contains(" " + v + " ") || field.startsWith(v + " ") || field.endsWith(" " + v)) {
                return isTag ? 66 : 76;
            }
            if (v.length() >= 4) {
                for (String w : words) {
                    if (w.startsWith(v)) return isTag ? 48 : 58;
                    if (w.length() >= 5 && v.startsWith(w) && v.length() - w.length() <= 2) {
                        return isTag ? 40 : 46;
                    }
                    if (v.length() >= 5 && w.length() >= 5 && Math.abs(w.length() - v.length()) <= 2
                            && lev(w, v, 2) == 1) {
                        return isTag ? 44 : 52;
                    }
                }
                if (field.contains(v)) return isTag ? 42 : 52;
            }
        }
        return 0;
    }

    /** Distance de Levenshtein, arrêtée dès qu'elle dépasse max. */
    static int lev(String a, String b, int max) {
        int la = a.length(), lb = b.length();
        if (Math.abs(la - lb) > max) return max + 1;
        int[] prev = new int[lb + 1];
        int[] cur = new int[lb + 1];
        for (int j = 0; j <= lb; j++) prev[j] = j;
        for (int i = 1; i <= la; i++) {
            cur[0] = i;
            int rowMin = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= lb; j++) {
                int cost = ca == b.charAt(j - 1) ? 0 : 1;
                int v = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + cost);
                cur[j] = v;
                if (v < rowMin) rowMin = v;
            }
            if (rowMin > max) return max + 1;
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[lb];
    }

    static boolean passes(Query q, Station s) {
        if (q.hideBroken && !s.lastCheckOk) return false;
        if (!q.tag.isEmpty()) {
            boolean ok = false;
            if (s.tags != null) {
                for (String t : s.tags.split(",")) {
                    if (t.trim().equalsIgnoreCase(q.tag)) { ok = true; break; }
                }
            }
            if (!ok) return false;
        }
        if (!q.countryCode.isEmpty() && !q.countryCode.equalsIgnoreCase(s.countryCode)) return false;
        if (!q.language.isEmpty()) {
            String l = s.language == null ? "" : s.language.toLowerCase(Locale.ROOT);
            if (!l.contains(q.language.toLowerCase(Locale.ROOT))) return false;
        }
        if (!q.codec.isEmpty()) {
            String c = s.codec == null ? "" : s.codec;
            if ("HLS".equals(q.codec)) {
                if (!(s.hls || c.toUpperCase(Locale.ROOT).contains("HLS"))) return false;
            } else if (!c.equalsIgnoreCase(q.codec)) {
                return false;
            }
        }
        if (q.bitrateMin > 0 && s.bitrate < q.bitrateMin) return false;
        return true;
    }

    static void sortByOrder(List<Station> list, final String order) {
        Collections.sort(list, new Comparator<Station>() {
            @Override public int compare(Station a, Station b) {
                if ("name".equals(order)) return a.name.compareToIgnoreCase(b.name);
                if ("votes".equals(order)) {
                    int c = Integer.compare(b.votes, a.votes);
                    return c != 0 ? c : Integer.compare(b.clickcount, a.clickcount);
                }
                if ("bitrate".equals(order)) {
                    int c = Integer.compare(b.bitrate, a.bitrate);
                    return c != 0 ? c : Integer.compare(b.clickcount, a.clickcount);
                }
                if ("clickcount".equals(order)) return Integer.compare(b.clickcount, a.clickcount);
                int c = Integer.compare(b.clicktrend, a.clicktrend);
                return c != 0 ? c : Integer.compare(b.clickcount, a.clickcount);
            }
        });
    }
}
