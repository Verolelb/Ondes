package com.ondes.radio;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements StationAdapter.Listener {

    private static final String P_TAGS = "cache_tags";
    private static final String P_COUNTRIES = "cache_countries";
    private static final String P_LANGS = "cache_langs";
    private static final String KOFI_URL = "https://ko-fi.com/Y1S32DARR7";

    private EditText search;
    private ImageButton clear;
    private TextView chipTag, chipCountry, chipLang, chipCodec, chipBitrate, chipSort, chipFav, reset, count, emptyTitle, emptySub;
    private ProgressBar progress;
    private ListView list;
    private View empty;
    private LinearLayout player;
    private EqView pEq;
    private TextView pTitle, pSub;
    private ImageButton pToggle, pClose;
    private TextView kofi;

    private StationAdapter adapter;
    private final SearchEngine.Query query = new SearchEngine.Query();
    private List<Station> stations = new ArrayList<>();
    private List<Station> favorites = new ArrayList<>();
    private final List<RadioApi.Tag> tags = new ArrayList<>();
    private final List<String[]> countries = new ArrayList<>();
    private final List<String> languages = new ArrayList<>();
    private boolean listsFetched = false;
    private Runnable pendingPicker;

    private SharedPreferences prefs;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService listsIo = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private int searchGen = 0;
    private Runnable pendingSearch;

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            updatePlayer();
        }
    };
    private boolean receiverOn = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences("ondes", MODE_PRIVATE);

        search = findViewById(R.id.search);
        clear = findViewById(R.id.clear);
        chipTag = findViewById(R.id.chip_tag);
        chipCountry = findViewById(R.id.chip_country);
        chipLang = findViewById(R.id.chip_lang);
        chipCodec = findViewById(R.id.chip_codec);
        chipBitrate = findViewById(R.id.chip_bitrate);
        chipSort = findViewById(R.id.chip_sort);
        chipFav = findViewById(R.id.chip_fav);
        kofi = findViewById(R.id.kofi);
        reset = findViewById(R.id.reset);
        count = findViewById(R.id.count);
        emptyTitle = findViewById(R.id.empty_title);
        emptySub = findViewById(R.id.empty_sub);
        progress = findViewById(R.id.progress);
        list = findViewById(R.id.list);
        empty = findViewById(R.id.empty);
        player = findViewById(R.id.player);
        pEq = findViewById(R.id.p_eq);
        pTitle = findViewById(R.id.p_title);
        pSub = findViewById(R.id.p_sub);
        pToggle = findViewById(R.id.p_toggle);
        pClose = findViewById(R.id.p_close);

        favorites = Favorites.load(this);
        adapter = new StationAdapter(this, this);
        adapter.setFavorites(favorites);
        list.setAdapter(adapter);

        loadCaches();
        setupListeners();
        refreshChips();
        updatePlayer();
        requestNotifPermission();
        scheduleSearch(true);
        refreshLists();
    }

    @Override
    protected void onStart() {
        super.onStart();
        IntentFilter f = new IntentFilter(PlayerService.ACTION_STATE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(stateReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(stateReceiver, f);
        receiverOn = true;
        updatePlayer();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (receiverOn) {
            try { unregisterReceiver(stateReceiver); } catch (Exception ignored) {}
            receiverOn = false;
        }
    }

    @Override
    protected void onDestroy() {
        if (pendingSearch != null) main.removeCallbacks(pendingSearch);
        main.removeCallbacksAndMessages(null);
        io.shutdownNow();
        listsIo.shutdownNow();
        super.onDestroy();
    }

    private void requestNotifPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            try {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
            } catch (Exception ignored) {
            }
        }
    }

    private void setupListeners() {
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                query.text = s.toString();
                clear.setVisibility(query.text.isEmpty() ? View.GONE : View.VISIBLE);
                updateReset();
                scheduleSearch(false);
            }
        });
        search.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    hideKeyboard();
                    scheduleSearch(true);
                    return true;
                }
                return false;
            }
        });
        clear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                search.setText("");
            }
        });
        chipTag.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openTagPicker(); }
        });
        chipCountry.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openCountryPicker(); }
        });
        chipLang.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openLangPicker(); }
        });
        chipCodec.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openCodecPicker(); }
        });
        chipBitrate.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openBitratePicker(); }
        });
        chipSort.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openSortPicker(); }
        });
        chipFav.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                query.favoritesOnly = !query.favoritesOnly;
                refreshChips();
                scheduleSearch(true);
            }
        });
        reset.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { resetAll(); }
        });
        kofi.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(KOFI_URL)));
                } catch (Exception e) {
                    toast("Impossible d'ouvrir le navigateur");
                }
            }
        });
        pToggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { PlayerService.toggle(MainActivity.this); }
        });
        pClose.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { PlayerService.stop(MainActivity.this); }
        });
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < stations.size()) playStation(stations.get(position));
            }
        });
    }

    private void hideKeyboard() {
        try {
            InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.hideSoftInputFromWindow(search.getWindowToken(), 0);
            search.clearFocus();
        } catch (Exception ignored) {
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- listes

    private void loadCaches() {
        try {
            JSONArray a = new JSONArray(prefs.getString(P_TAGS, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) tags.add(new RadioApi.Tag(o.optString("name"), o.optInt("count")));
            }
            JSONArray c = new JSONArray(prefs.getString(P_COUNTRIES, "[]"));
            for (int i = 0; i < c.length(); i++) {
                JSONObject o = c.optJSONObject(i);
                if (o != null) countries.add(new String[]{o.optString("name"), o.optString("code")});
            }
            JSONArray l = new JSONArray(prefs.getString(P_LANGS, "[]"));
            for (int i = 0; i < l.length(); i++) languages.add(l.optString(i));
        } catch (Exception ignored) {
        }
    }

    private void saveCaches() {
        try {
            JSONArray a = new JSONArray();
            for (RadioApi.Tag t : tags) {
                JSONObject o = new JSONObject();
                o.put("name", t.name);
                o.put("count", t.count);
                a.put(o);
            }
            JSONArray c = new JSONArray();
            for (String[] p : countries) {
                JSONObject o = new JSONObject();
                o.put("name", p[0]);
                o.put("code", p[1]);
                c.put(o);
            }
            JSONArray l = new JSONArray();
            for (String s : languages) l.put(s);
            prefs.edit().putString(P_TAGS, a.toString()).putString(P_COUNTRIES, c.toString())
                    .putString(P_LANGS, l.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private void refreshLists() {
        listsIo.execute(new Runnable() {
            @Override public void run() {
                boolean changed = false;
                try {
                    List<RadioApi.Tag> t = RadioApi.topTags();
                    if (!t.isEmpty()) {
                        synchronized (tags) { tags.clear(); tags.addAll(t); }
                        changed = true;
                    }
                } catch (Exception ignored) {
                }
                try {
                    List<String[]> c = RadioApi.countries();
                    if (!c.isEmpty()) {
                        synchronized (countries) { countries.clear(); countries.addAll(c); }
                        changed = true;
                    }
                } catch (Exception ignored) {
                }
                try {
                    List<String> l = RadioApi.languages();
                    if (!l.isEmpty()) {
                        synchronized (languages) { languages.clear(); languages.addAll(l); }
                        changed = true;
                    }
                } catch (Exception ignored) {
                }
                if (changed) saveCaches();
                final boolean ok;
                synchronized (tags) { ok = !tags.isEmpty() && !countries.isEmpty() && !languages.isEmpty(); }
                main.post(new Runnable() {
                    @Override public void run() {
                        if (ok) listsFetched = true;
                        if (pendingPicker != null && ok) {
                            Runnable r = pendingPicker;
                            pendingPicker = null;
                            r.run();
                        }
                    }
                });
            }
        });
    }

    private boolean needList(boolean empty, String what, Runnable then) {
        if (!empty) return false;
        if (listsFetched) {
            toast("Liste " + what + " indisponible. Vérifiez votre connexion.");
            return true;
        }
        toast("Chargement de la liste…");
        pendingPicker = then;
        return true;
    }

    // -------------------------------------------------------------- filtres

    private void openTagPicker() {
        if (needList(tags.isEmpty(), "des styles", new Runnable() {
            @Override public void run() { openTagPicker(); }
        })) return;
        List<String> labels = new ArrayList<>();
        List<String> values = new ArrayList<>();
        synchronized (tags) {
            for (RadioApi.Tag t : tags) {
                labels.add(t.name + "   ·   " + t.count);
                values.add(t.name);
            }
        }
        PickerDialog.show(this, "Style de musique", "Tous les styles", labels, values, query.tag,
                new PickerDialog.Listener() {
                    @Override public void onPick(String value) {
                        query.tag = value;
                        refreshChips();
                        scheduleSearch(true);
                    }
                });
    }

    private void openCountryPicker() {
        if (needList(countries.isEmpty(), "des pays", new Runnable() {
            @Override public void run() { openCountryPicker(); }
        })) return;
        List<String> labels = new ArrayList<>();
        List<String> values = new ArrayList<>();
        synchronized (countries) {
            for (String[] c : countries) {
                labels.add(c[0]);
                values.add(c[1]);
            }
        }
        PickerDialog.show(this, "Pays", "Tous les pays", labels, values, query.countryCode,
                new PickerDialog.Listener() {
                    @Override public void onPick(String value) {
                        query.countryCode = value;
                        query.country = "";
                        if (!value.isEmpty()) {
                            synchronized (countries) {
                                for (String[] c : countries) {
                                    if (c[1].equals(value)) { query.country = c[0]; break; }
                                }
                            }
                        }
                        refreshChips();
                        scheduleSearch(true);
                    }
                });
    }

    private void openLangPicker() {
        if (needList(languages.isEmpty(), "des langues", new Runnable() {
            @Override public void run() { openLangPicker(); }
        })) return;
        List<String> labels = new ArrayList<>();
        List<String> values = new ArrayList<>();
        synchronized (languages) {
            for (String l : languages) {
                labels.add(cap(l));
                values.add(l);
            }
        }
        PickerDialog.show(this, "Langue", "Toutes les langues", labels, values, query.language,
                new PickerDialog.Listener() {
                    @Override public void onPick(String value) {
                        query.language = value;
                        refreshChips();
                        scheduleSearch(true);
                    }
                });
    }

    private void openCodecPicker() {
        List<String> labels = Arrays.asList("MP3", "AAC", "AAC+", "OGG", "FLAC", "HLS (flux adaptatif)");
        List<String> values = Arrays.asList("MP3", "AAC", "AAC+", "OGG", "FLAC", "HLS");
        PickerDialog.show(this, "Format audio", "Tous les formats", labels, values, query.codec,
                new PickerDialog.Listener() {
                    @Override public void onPick(String value) {
                        query.codec = value;
                        refreshChips();
                        scheduleSearch(true);
                    }
                });
    }

    private void openBitratePicker() {
        List<String> labels = Arrays.asList("≥ 64 kbps", "≥ 128 kbps", "≥ 192 kbps", "≥ 256 kbps", "≥ 320 kbps");
        List<String> values = Arrays.asList("64", "128", "192", "256", "320");
        String cur = query.bitrateMin > 0 ? String.valueOf(query.bitrateMin) : "";
        PickerDialog.show(this, "Débit minimum", "Tous les débits", labels, values, cur,
                new PickerDialog.Listener() {
                    @Override public void onPick(String value) {
                        try {
                            query.bitrateMin = value.isEmpty() ? 0 : Integer.parseInt(value);
                        } catch (Exception e) {
                            query.bitrateMin = 0;
                        }
                        refreshChips();
                        scheduleSearch(true);
                    }
                });
    }

    private void openSortPicker() {
        if (!query.text.trim().isEmpty()) {
            toast("Pendant une recherche, les radios sont triées par pertinence.");
            return;
        }
        List<String> labels = Arrays.asList("Tendance", "Plus écoutées", "Mieux notées", "Meilleur débit", "Nom (A → Z)");
        List<String> values = Arrays.asList("clicktrend", "clickcount", "votes", "bitrate", "name");
        PickerDialog.show(this, "Trier par", null, labels, values, query.order,
                new PickerDialog.Listener() {
                    @Override public void onPick(String value) {
                        query.order = value.isEmpty() ? "clicktrend" : value;
                        refreshChips();
                        scheduleSearch(true);
                    }
                });
    }

    private static String sortLabel(String order) {
        if ("clickcount".equals(order)) return "Écoutes";
        if ("votes".equals(order)) return "Votes";
        if ("bitrate".equals(order)) return "Débit";
        if ("name".equals(order)) return "Nom";
        return "Tendance";
    }

    private void setChip(TextView v, String label, String value) {
        if (value == null || value.isEmpty()) {
            v.setText(label);
            v.setSelected(false);
        } else {
            v.setText(label + " : " + value);
            v.setSelected(true);
        }
    }

    private void refreshChips() {
        setChip(chipTag, "Style", query.tag);
        setChip(chipCountry, "Pays", shortText(query.country));
        setChip(chipLang, "Langue", query.language.isEmpty() ? "" : cap(query.language));
        setChip(chipCodec, "Codec", query.codec);
        setChip(chipBitrate, "Débit", query.bitrateMin > 0 ? "≥ " + query.bitrateMin + " kbps" : "");
        if (query.text.trim().isEmpty()) setChip(chipSort, "Tri", sortLabel(query.order));
        else setChip(chipSort, "Tri", "Pertinence");
        chipFav.setText("★ Favoris");
        chipFav.setSelected(query.favoritesOnly);
        updateReset();
    }

    private void updateReset() {
        boolean show = !query.text.trim().isEmpty() || query.hasFilters();
        reset.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void resetAll() {
        query.text = "";
        query.tag = "";
        query.country = "";
        query.countryCode = "";
        query.language = "";
        query.codec = "";
        query.bitrateMin = 0;
        query.order = "clicktrend";
        query.favoritesOnly = false;
        search.setText("");
        hideKeyboard();
        refreshChips();
        scheduleSearch(true);
    }

    private static String cap(String s) {
        if (s == null || s.isEmpty()) return "";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String shortText(String s) {
        if (s == null) return "";
        if (s.length() <= 22) return s;
        return s.substring(0, 21) + "…";
    }

    // ------------------------------------------------------------- recherche

    private void scheduleSearch(boolean immediate) {
        if (pendingSearch != null) main.removeCallbacks(pendingSearch);
        pendingSearch = new Runnable() {
            @Override public void run() { runSearch(); }
        };
        main.postDelayed(pendingSearch, immediate ? 0 : 350);
    }

    private void runSearch() {
        final SearchEngine.Query q = new SearchEngine.Query();
        q.text = query.text;
        q.tag = query.tag;
        q.country = query.country;
        q.countryCode = query.countryCode;
        q.language = query.language;
        q.codec = query.codec;
        q.bitrateMin = query.bitrateMin;
        q.order = query.order;
        q.hideBroken = query.hideBroken;
        q.favoritesOnly = query.favoritesOnly;
        final int gen = ++searchGen;
        final List<Station> favCopy = new ArrayList<>(favorites);
        progress.setVisibility(View.VISIBLE);
        count.setText("Recherche…");
        io.execute(new Runnable() {
            @Override public void run() {
                try {
                    final List<Station> res = SearchEngine.run(q, favCopy);
                    main.post(new Runnable() {
                        @Override public void run() {
                            if (gen != searchGen) return;
                            applyResults(res, null);
                        }
                    });
                } catch (final Exception e) {
                    main.post(new Runnable() {
                        @Override public void run() {
                            if (gen != searchGen) return;
                            applyResults(null, "Vérifiez votre connexion Internet et réessayez.");
                        }
                    });
                }
            }
        });
    }

    private void applyResults(List<Station> res, String err) {
        progress.setVisibility(View.GONE);
        if (err != null) {
            stations = new ArrayList<>();
            adapter.setData(stations);
            count.setText("Hors ligne");
            empty.setVisibility(View.VISIBLE);
            emptyTitle.setText("Connexion impossible");
            emptySub.setText(err);
            updateReset();
            return;
        }
        stations = res == null ? new ArrayList<Station>() : res;
        adapter.setData(stations);
        String t = query.text.trim();
        String suffix = !t.isEmpty() ? " · par pertinence" : " · " + sortLabel(query.order);
        String word = stations.size() > 1 ? " radios" : " radio";
        count.setText(stations.size() + word + suffix);
        if (stations.isEmpty()) {
            empty.setVisibility(View.VISIBLE);
            if (query.favoritesOnly && favorites.isEmpty()) {
                emptyTitle.setText("Aucun favori");
                emptySub.setText("Touchez l'étoile d'une radio pour l'ajouter à vos favoris.");
            } else if (query.favoritesOnly) {
                emptyTitle.setText("Aucun favori trouvé");
                emptySub.setText("Essayez un autre mot ou retirez un filtre.");
            } else {
                emptyTitle.setText("Aucune radio trouvée");
                emptySub.setText(query.hasFilters()
                        ? "Essayez un autre mot ou retirez un filtre."
                        : "Essayez un autre mot.");
            }
        } else {
            empty.setVisibility(View.GONE);
        }
        updateReset();
    }

    // -------------------------------------------------------------- lecture

    @Override
    public void onPlay(Station s) {
        playStation(s);
    }

    private void playStation(final Station s) {
        PlayerService.play(this, s);
        final String uuid = s.uuid;
        io.execute(new Runnable() {
            @Override public void run() {
                RadioApi.click(uuid);
            }
        });
        main.postDelayed(new Runnable() {
            @Override public void run() { updatePlayer(); }
        }, 80);
    }

    @Override
    public void onFav(Station s) {
        toggleFavorite(s);
    }

    private void toggleFavorite(Station s) {
        if (s.uuid == null || s.uuid.isEmpty()) return;
        boolean exists = Favorites.contains(favorites, s.uuid);
        if (exists) {
            List<Station> next = new ArrayList<>();
            for (Station x : favorites) if (!x.uuid.equals(s.uuid)) next.add(x);
            favorites = next;
        } else {
            List<Station> next = new ArrayList<>();
            next.add(s);
            next.addAll(favorites);
            favorites = next;
        }
        Favorites.save(this, favorites);
        adapter.setFavorites(favorites);
        toast(exists ? "Retiré des favoris" : "Ajouté aux favoris");
        if (query.favoritesOnly) scheduleSearch(true);
    }

    @Override
    public void onLong(Station s) {
        final Station st = s;
        final boolean fav = Favorites.contains(favorites, st.uuid);
        final String[] opts = new String[]{
                "Écouter",
                fav ? "Retirer des favoris" : "Ajouter aux favoris",
                "Copier le lien du flux",
                "Ouvrir le site web"
        };
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(st.name)
                .setItems(opts, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        if (which == 0) {
                            playStation(st);
                        } else if (which == 1) {
                            toggleFavorite(st);
                        } else if (which == 2) {
                            try {
                                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                                if (cm != null) {
                                    cm.setPrimaryClip(ClipData.newPlainText("flux", st.streamUrl()));
                                    toast("Lien du flux copié");
                                }
                            } catch (Exception ignored) {
                            }
                        } else if (which == 3) {
                            if (st.homepage != null && !st.homepage.isEmpty()) {
                                try {
                                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(st.homepage)));
                                } catch (Exception e) {
                                    toast("Impossible d'ouvrir le site");
                                }
                            } else {
                                toast("Pas de site web pour cette radio");
                            }
                        }
                    }
                })
                .show();
    }

    private void updatePlayer() {
        final Station cur = PlayerService.getCurrent();
        final String st = PlayerService.getState();
        if (cur == null || PlayerService.STATE_IDLE.equals(st)) {
            player.setVisibility(View.GONE);
            adapter.setPlaying(null);
            return;
        }
        player.setVisibility(View.VISIBLE);
        pTitle.setText(cur.name.isEmpty() ? "Radio" : cur.name);
        boolean active = PlayerService.STATE_PLAYING.equals(st) || PlayerService.STATE_CONNECTING.equals(st);
        if (PlayerService.STATE_CONNECTING.equals(st)) {
            pSub.setText("Connexion au flux…");
        } else {
            if (PlayerService.STATE_PLAYING.equals(st)) {
                String sub = "En direct";
                if (!cur.country.isEmpty()) sub += " · " + cur.country;
                if (!cur.codec.isEmpty()) sub += " · " + cur.codec.toUpperCase(Locale.ROOT);
                pSub.setText(sub);
            } else if (PlayerService.STATE_ERROR.equals(st)) {
                String err = PlayerService.getError();
                if (err == null || err.isEmpty()) err = "Flux indisponible";
                pSub.setText(err + ". Touchez ▶ pour réessayer.");
            } else {
                pSub.setText("En pause");
            }
        }
        pEq.setPlaying(PlayerService.STATE_PLAYING.equals(st));
        pToggle.setImageResource(active ? R.drawable.ic_stop : R.drawable.ic_play);
        adapter.setPlaying(cur.uuid);
    }
}
