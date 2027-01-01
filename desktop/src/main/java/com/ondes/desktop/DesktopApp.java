package com.ondes.desktop;

import com.ondes.radio.RadioApi;
import com.ondes.radio.SearchEngine;
import com.ondes.radio.Station;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.HostServices;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.TextAlignment;
import javafx.stage.Stage;
import javafx.util.Duration;

import org.json.JSONArray;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Application Windows d'Ondes (JavaFX). Meme interface et meme recherche que la version Android. */
public class DesktopApp extends Application {

    private static final String KOFI_URL = "https://ko-fi.com/Y1S32DARR7";
    private static final String[] CODEC_LABELS = {"MP3", "AAC", "AAC+", "OGG", "FLAC", "HLS (flux adaptatif)"};
    private static final String[] CODEC_VALUES = {"MP3", "AAC", "AAC+", "OGG", "FLAC", "HLS"};
    private static final String[] BITRATE_LABELS = {"≥ 64 kbps", "≥ 128 kbps", "≥ 192 kbps", "≥ 256 kbps", "≥ 320 kbps"};
    private static final String[] BITRATE_VALUES = {"64", "128", "192", "256", "320"};
    private static final String[] SORT_LABELS = {"Tendance", "Plus écoutées", "Mieux notées", "Meilleur débit", "Nom (A → Z)"};
    private static final String[] SORT_VALUES = {"clicktrend", "clickcount", "votes", "bitrate", "name"};

    private final SearchEngine.Query query = new SearchEngine.Query();
    private final ObservableList<Station> items = FXCollections.observableArrayList();
    private final List<Station> favorites = new ArrayList<>();
    private final List<RadioApi.Tag> tags = new ArrayList<>();
    private final List<String[]> countries = new ArrayList<>();
    private final List<String> languages = new ArrayList<>();
    private boolean listsFetched = false;
    private Runnable pendingPicker;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> daemon(r, "ondes-search"));
    private final ExecutorService listsIo = Executors.newSingleThreadExecutor(r -> daemon(r, "ondes-lists"));
    private final Map<String, Image> imageCache = new HashMap<>();
    private int searchGen = 0;
    private PauseTransition debounce;

    private Stage stage;
    private Scene scene;
    private HostServices host;
    private DesktopPlayer player;
    private TextField search;
    private Button clear;
    private Button chipTag, chipCountry, chipLang, chipCodec, chipBitrate, chipSort, chipFav;
    private Label countLabel;
    private Button resetLink;
    private ListView<Station> listView;
    private VBox emptyBox;
    private Label emptyTitle, emptySub;
    private VBox playerWrap;
    private HBox playerBar;
    private Label pTitle, pSub;
    private Button pToggle, pClose;
    private final Rectangle[] eqBars = new Rectangle[3];
    private Timeline eqAnim;
    private String playingUuid = null;
    private Label toastLabel;
    private PauseTransition toastDelay;
    private boolean screenshotMode = false;

    public static void launchApp(String[] args) {
        Application.launch(DesktopApp.class, args);
    }

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    @Override
    public void start(Stage st) {
        stage = st;
        host = getHostServices();
        player = new DesktopPlayer(this::updatePlayer);
        loadFavorites();

        BorderPane main = new BorderPane();
        main.getStyleClass().add("root");
        VBox top = new VBox();
        top.getChildren().addAll(buildHeader(), buildSearch(), buildChips(), buildCountRow());
        main.setTop(top);
        main.setCenter(buildCenter());
        main.setBottom(buildPlayerBar());

        toastLabel = new Label();
        toastLabel.getStyleClass().add("toast");
        toastLabel.setVisible(false);
        toastLabel.setMouseTransparent(true);
        StackPane toastLayer = new StackPane(toastLabel);
        toastLayer.setAlignment(Pos.BOTTOM_CENTER);
        toastLayer.setPadding(new Insets(0, 0, 96, 0));
        toastLayer.setMouseTransparent(true);

        StackPane root = new StackPane(main, toastLayer);
        scene = new Scene(root, 470, 840);
        java.net.URL css = DesktopApp.class.getResource("/ondes.css");
        if (css != null) scene.getStylesheets().add(css.toExternalForm());
        st.setScene(scene);
        st.setTitle("Ondes");
        try (InputStream in = DesktopApp.class.getResourceAsStream("/icon.png")) {
            if (in != null) st.getIcons().add(new Image(in));
        } catch (Exception ignored) {
        }
        st.setMinWidth(400);
        st.setMinHeight(620);
        st.show();

        refreshChips();
        scheduleSearch(true);
        refreshLists();

        for (String a : getParameters().getRaw()) {
            if (a.startsWith("--screenshot=")) {
                screenshotMode = true;
                runScreenshot(new File(a.substring("--screenshot=".length())));
                break;
            }
        }
    }

    @Override
    public void stop() {
        try { player.stop(); } catch (Exception ignored) {}
        io.shutdownNow();
        listsIo.shutdownNow();
    }

    // ------------------------------------------------------------------ interface

    private Node buildHeader() {
        Region bar = new Region();
        bar.setMinWidth(5);
        bar.setMaxWidth(5);
        bar.setMinHeight(22);
        bar.setMaxHeight(22);
        bar.setStyle("-fx-background-color: linear-gradient(to bottom, #7C6BFF, #2DE2C8); -fx-background-radius: 3px;");
        Label title = new Label("Ondes");
        title.getStyleClass().add("title");
        Label sub = new Label("radio du web");
        sub.getStyleClass().add("subtitle");
        HBox.setMargin(title, new Insets(0, 0, 0, 10));
        HBox.setMargin(sub, new Insets(0, 0, 0, 10));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button kofi = new Button("☕ Buy me a Ko-fi");
        kofi.getStyleClass().add("kofi");
        kofi.setFocusTraversable(false);
        kofi.setOnAction(e -> openLink(KOFI_URL));
        HBox box = new HBox(bar, title, sub, spacer, kofi);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new Insets(18, 20, 6, 20));
        return box;
    }

    private void openLink(String url) {
        try {
            host.showDocument(url);
        } catch (Exception ignored) {
        }
    }

    private Node buildSearch() {
        Label icon = new Label("🔍");
        icon.getStyleClass().add("search-icon");
        search = new TextField();
        search.setPromptText("Style, radio, pays…");
        HBox.setHgrow(search, Priority.ALWAYS);
        search.textProperty().addListener((obs, o, n) -> {
            query.text = n == null ? "" : n;
            clear.setVisible(!query.text.isEmpty());
            updateReset();
            scheduleSearch(false);
        });
        search.setOnAction(e -> scheduleSearch(true));
        clear = new Button("✕");
        clear.getStyleClass().add("icon-btn");
        clear.setVisible(false);
        clear.setFocusTraversable(false);
        clear.setOnAction(e -> search.setText(""));
        HBox box = new HBox(icon, search, clear);
        box.getStyleClass().add("search-box");
        VBox wrap = new VBox(box);
        wrap.setPadding(new Insets(8, 16, 0, 16));
        return wrap;
    }

    private Button chip(String text) {
        Button b = new Button(text);
        b.getStyleClass().add("chip");
        b.setFocusTraversable(false);
        return b;
    }

    private Node buildChips() {
        chipTag = chip("Style");
        chipCountry = chip("Pays");
        chipLang = chip("Langue");
        chipCodec = chip("Codec");
        chipBitrate = chip("Débit");
        chipSort = chip("Tri");
        chipFav = chip("★ Favoris");
        chipTag.setOnAction(e -> openTagPicker());
        chipCountry.setOnAction(e -> openCountryPicker());
        chipLang.setOnAction(e -> openLangPicker());
        chipCodec.setOnAction(e -> openCodecPicker());
        chipBitrate.setOnAction(e -> openBitratePicker());
        chipSort.setOnAction(e -> openSortPicker());
        chipFav.setOnAction(e -> {
            query.favoritesOnly = !query.favoritesOnly;
            refreshChips();
            scheduleSearch(true);
        });
        javafx.scene.layout.FlowPane row = new javafx.scene.layout.FlowPane(8, 8, chipTag, chipCountry, chipLang, chipCodec, chipBitrate, chipSort, chipFav);
        row.setAlignment(Pos.CENTER_LEFT);
        VBox wrap = new VBox(row);
        wrap.setPadding(new Insets(10, 16, 0, 16));
        return wrap;
    }

    private Node buildCountRow() {
        countLabel = new Label("Chargement…");
        countLabel.getStyleClass().add("count");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        resetLink = new Button("Réinitialiser");
        resetLink.getStyleClass().add("reset");
        resetLink.setVisible(false);
        resetLink.setFocusTraversable(false);
        resetLink.setOnAction(e -> resetAll());
        HBox box = new HBox(8, countLabel, spacer, resetLink);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new Insets(12, 20, 6, 20));
        return box;
    }

    private Node buildCenter() {
        listView = new ListView<>(items);
        listView.getStyleClass().add("list");
        listView.setFocusTraversable(false);
        listView.setPlaceholder(new Label(""));
        listView.setCellFactory(lv -> new StationCell());

        emptyBox = new VBox(8);
        emptyBox.setAlignment(Pos.CENTER);
        emptyBox.setPadding(new Insets(28));
        emptyBox.setMouseTransparent(true);
        emptyTitle = new Label("Aucune radio trouvée");
        emptyTitle.getStyleClass().add("empty-title");
        emptySub = new Label("Essayez un autre mot.");
        emptySub.getStyleClass().add("empty-sub");
        emptySub.setWrapText(true);
        emptySub.setMaxWidth(300);
        emptySub.setTextAlignment(TextAlignment.CENTER);
        emptyBox.getChildren().addAll(emptyTitle, emptySub);
        emptyBox.setVisible(false);

        StackPane stack = new StackPane(listView, emptyBox);
        VBox.setVgrow(stack, Priority.ALWAYS);
        return stack;
    }

    private Node buildPlayerBar() {
        StackPane eqBox = new StackPane();
        eqBox.getStyleClass().add("eq-box");
        HBox bars = new HBox(3);
        bars.setAlignment(Pos.BOTTOM_CENTER);
        bars.setMaxWidth(24);
        bars.setMaxHeight(22);
        for (int i = 0; i < 3; i++) {
            Rectangle r = new Rectangle(4, 8);
            r.getStyleClass().add("eq-bar");
            eqBars[i] = r;
            bars.getChildren().add(r);
        }
        eqBox.getChildren().add(bars);

        pTitle = new Label();
        pTitle.getStyleClass().add("ptitle");
        pTitle.setMaxWidth(Double.MAX_VALUE);
        pSub = new Label();
        pSub.getStyleClass().add("psub");
        pSub.setMaxWidth(Double.MAX_VALUE);
        VBox texts = new VBox(2, pTitle, pSub);
        texts.setAlignment(Pos.CENTER_LEFT);
        texts.setMinWidth(0);
        HBox.setHgrow(texts, Priority.ALWAYS);

        pToggle = new Button("■");
        pToggle.getStyleClass().add("pbtn");
        pToggle.setFocusTraversable(false);
        pToggle.setOnAction(e -> {
            Station cur = player.getCurrent();
            if (cur == null) return;
            if (player.isActive()) player.stop();
            else player.play(cur);
        });
        pClose = new Button("✕");
        pClose.getStyleClass().add("pbtn");
        pClose.setStyle("-fx-font-size: 13px; -fx-text-fill: #8D93AB;");
        pClose.setFocusTraversable(false);
        pClose.setOnAction(e -> player.stop());

        playerBar = new HBox(11, eqBox, texts, pToggle, pClose);
        playerBar.getStyleClass().add("player");
        playerBar.setAlignment(Pos.CENTER_LEFT);
        playerWrap = new VBox(playerBar);
        playerWrap.setPadding(new Insets(4, 12, 12, 12));
        playerWrap.setVisible(false);
        playerWrap.setManaged(false);

        eqAnim = new Timeline(new KeyFrame(Duration.millis(170), e -> {
            for (Rectangle b : eqBars) b.setHeight(5 + Math.random() * 15);
        }));
        eqAnim.setCycleCount(Animation.INDEFINITE);
        return playerWrap;
    }

    private class StationCell extends ListCell<Station> {
        private final HBox card = new HBox(11);
        private final StackPane logoBox = new StackPane();
        private final Label initial = new Label();
        private final ImageView logo = new ImageView();
        private final Label name = new Label();
        private final Label tagsLbl = new Label();
        private final Label meta = new Label();
        private final Button star = new Button("★");
        private Station item;

        StationCell() {
            card.getStyleClass().add("card");
            card.setAlignment(Pos.CENTER_LEFT);
            logoBox.getStyleClass().add("logo");
            initial.getStyleClass().add("logo-letter");
            Rectangle clip = new Rectangle(48, 48);
            clip.setArcWidth(28);
            clip.setArcHeight(28);
            logo.setClip(clip);
            logo.setFitWidth(48);
            logo.setFitHeight(48);
            logo.setPreserveRatio(true);
            logo.setSmooth(true);
            logo.setVisible(false);
            logoBox.getChildren().addAll(initial, logo);

            name.getStyleClass().add("sname");
            tagsLbl.getStyleClass().add("stags");
            meta.getStyleClass().add("smeta");
            name.setMaxWidth(Double.MAX_VALUE);
            tagsLbl.setMaxWidth(Double.MAX_VALUE);
            meta.setMaxWidth(Double.MAX_VALUE);
            VBox texts = new VBox(2, name, tagsLbl, meta);
            HBox.setHgrow(texts, Priority.ALWAYS);
            texts.setMinWidth(0);

            star.getStyleClass().add("star");
            star.setFocusTraversable(false);
            star.setOnAction(e -> {
                if (item != null) toggleFavorite(item);
                e.consume();
            });

            card.getChildren().addAll(logoBox, texts, star);
            card.setOnMouseClicked(e -> {
                if (item != null) playStation(item);
            });
        }

        @Override
        protected void updateItem(Station s, boolean empty) {
            super.updateItem(s, empty);
            item = empty ? null : s;
            if (empty || s == null) {
                setGraphic(null);
                return;
            }
            name.setText(s.name.isEmpty() ? "Radio" : s.name);
            tagsLbl.setText(tagsText(s));
            meta.setText(metaText(s));
            initial.setText(s.initial());
            star.getStyleClass().remove("on");
            if (isFavorite(favorites, s.uuid)) star.getStyleClass().add("on");
            card.getStyleClass().remove("playing");
            if (playingUuid != null && playingUuid.equals(s.uuid)) card.getStyleClass().add("playing");
            Image img = loadImage(s.favicon);
            if (img != null) {
                logo.setImage(img);
                logo.setVisible(true);
            } else {
                logo.setVisible(false);
                logo.setImage(null);
            }
            setGraphic(card);
        }
    }

    private Image loadImage(String url) {
        if (url == null || url.isEmpty() || !url.startsWith("http")) return null;
        Image img = imageCache.get(url);
        if (img == null) {
            final Image created = new Image(url, 48, 48, true, true, true);
            imageCache.put(url, created);
            created.progressProperty().addListener((obs, o, n) -> {
                if (n.doubleValue() >= 1 || created.isError()) {
                    Platform.runLater(() -> { if (listView != null) listView.refresh(); });
                }
            });
            return null;
        }
        if (img.isError() || img.getProgress() < 1) return null;
        return img;
    }

    private static String tagsText(Station s) {
        List<String> tl = s.tagList();
        if (tl.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tl.size() && i < 4; i++) {
            if (i > 0) sb.append(", ");
            sb.append(tl.get(i));
        }
        return sb.toString();
    }

    private static String metaText(Station s) {
        List<String> parts = new ArrayList<>();
        if (!s.country.isEmpty()) parts.add(s.country);
        if (!s.language.isEmpty()) {
            String lang = s.language.split(",")[0].trim();
            if (!lang.isEmpty()) parts.add(cap(lang));
        }
        if (!s.codec.isEmpty()) parts.add(s.codec.toUpperCase(Locale.ROOT));
        if (s.bitrate > 0) parts.add(s.bitrate + " kbps");
        return String.join(" · ", parts);
    }

    // ------------------------------------------------------------------- filtres

    private void refreshLists() {
        listsIo.execute(() -> {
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
            final boolean ok;
            synchronized (tags) {
                ok = !tags.isEmpty() && !countries.isEmpty() && !languages.isEmpty() && changed;
            }
            Platform.runLater(() -> {
                if (ok) listsFetched = true;
                if (pendingPicker != null && ok) {
                    Runnable r = pendingPicker;
                    pendingPicker = null;
                    r.run();
                }
            });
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

    private void openTagPicker() {
        if (needList(tags.isEmpty(), "des styles", this::openTagPicker)) return;
        List<String> labels = new ArrayList<>();
        List<String> values = new ArrayList<>();
        synchronized (tags) {
            for (RadioApi.Tag t : tags) {
                labels.add(t.name + "   ·   " + t.count);
                values.add(t.name);
            }
        }
        Picker.show(stage, "Style de musique", "Tous les styles", labels, values, query.tag, value -> {
            query.tag = value;
            refreshChips();
            scheduleSearch(true);
        });
    }

    private void openCountryPicker() {
        if (needList(countries.isEmpty(), "des pays", this::openCountryPicker)) return;
        List<String> labels = new ArrayList<>();
        List<String> values = new ArrayList<>();
        synchronized (countries) {
            for (String[] c : countries) {
                labels.add(c[0]);
                values.add(c[1]);
            }
        }
        Picker.show(stage, "Pays", "Tous les pays", labels, values, query.countryCode, value -> {
            query.countryCode = value;
            query.country = "";
            if (!value.isEmpty()) {
                synchronized (countries) {
                    for (String[] c : countries) {
                        if (c[1].equals(value)) {
                            query.country = c[0];
                            break;
                        }
                    }
                }
            }
            refreshChips();
            scheduleSearch(true);
        });
    }

    private void openLangPicker() {
        if (needList(languages.isEmpty(), "des langues", this::openLangPicker)) return;
        List<String> labels = new ArrayList<>();
        List<String> values = new ArrayList<>();
        synchronized (languages) {
            for (String l : languages) {
                labels.add(cap(l));
                values.add(l);
            }
        }
        Picker.show(stage, "Langue", "Toutes les langues", labels, values, query.language, value -> {
            query.language = value;
            refreshChips();
            scheduleSearch(true);
        });
    }

    private void openCodecPicker() {
        Picker.show(stage, "Format audio", "Tous les formats",
                java.util.Arrays.asList(CODEC_LABELS), java.util.Arrays.asList(CODEC_VALUES), query.codec, value -> {
                    query.codec = value;
                    refreshChips();
                    scheduleSearch(true);
                });
    }

    private void openBitratePicker() {
        String cur = query.bitrateMin > 0 ? String.valueOf(query.bitrateMin) : "";
        Picker.show(stage, "Débit minimum", "Tous les débits",
                java.util.Arrays.asList(BITRATE_LABELS), java.util.Arrays.asList(BITRATE_VALUES), cur, value -> {
                    try {
                        query.bitrateMin = value.isEmpty() ? 0 : Integer.parseInt(value);
                    } catch (Exception e) {
                        query.bitrateMin = 0;
                    }
                    refreshChips();
                    scheduleSearch(true);
                });
    }

    private void openSortPicker() {
        if (!query.text.trim().isEmpty()) {
            toast("Pendant une recherche, les radios sont triées par pertinence.");
            return;
        }
        Picker.show(stage, "Trier par", null,
                java.util.Arrays.asList(SORT_LABELS), java.util.Arrays.asList(SORT_VALUES), query.order, value -> {
                    query.order = value.isEmpty() ? "clicktrend" : value;
                    refreshChips();
                    scheduleSearch(true);
                });
    }

    private static String sortLabel(String order) {
        if ("clickcount".equals(order)) return "Écoutes";
        if ("votes".equals(order)) return "Votes";
        if ("bitrate".equals(order)) return "Débit";
        if ("name".equals(order)) return "Nom";
        return "Tendance";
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
        chipFav.getStyleClass().remove("selected");
        if (query.favoritesOnly) chipFav.getStyleClass().add("selected");
        updateReset();
    }

    private void setChip(Button v, String label, String value) {
        v.getStyleClass().remove("selected");
        if (value == null || value.isEmpty()) {
            v.setText(label);
        } else {
            v.setText(label + " : " + value);
            v.getStyleClass().add("selected");
        }
    }

    private void updateReset() {
        boolean show = !query.text.trim().isEmpty() || query.hasFilters();
        if (resetLink != null) resetLink.setVisible(show);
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

    // ----------------------------------------------------------------- recherche

    private void scheduleSearch(boolean immediate) {
        if (debounce != null) debounce.stop();
        debounce = new PauseTransition(Duration.millis(immediate ? 1 : 350));
        debounce.setOnFinished(e -> runSearch());
        debounce.playFromStart();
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
        countLabel.setText("Recherche…");
        io.execute(() -> {
            try {
                final List<Station> res = SearchEngine.run(q, favCopy);
                Platform.runLater(() -> {
                    if (gen == searchGen) applyResults(res, null);
                });
            } catch (final Exception e) {
                Platform.runLater(() -> {
                    if (gen == searchGen) applyResults(null, "Vérifiez votre connexion Internet et réessayez.");
                });
            }
        });
    }

    private void applyResults(List<Station> res, String err) {
        if (err != null) {
            items.clear();
            countLabel.setText("Hors ligne");
            emptyTitle.setText("Connexion impossible");
            emptySub.setText(err);
            emptyBox.setVisible(true);
            updateReset();
            return;
        }
        items.setAll(res == null ? Collections.<Station>emptyList() : res);
        String t = query.text.trim();
        String suffix = !t.isEmpty() ? " · par pertinence" : " · " + sortLabel(query.order);
        String word = items.size() > 1 ? " radios" : " radio";
        countLabel.setText(items.size() + word + suffix);
        if (items.isEmpty()) {
            emptyBox.setVisible(true);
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
            emptyBox.setVisible(false);
        }
        updateReset();
    }

    // ------------------------------------------------------------------ favoris

    private static Path favoritesFile() {
        return Paths.get(System.getProperty("user.home"), ".ondes", "favorites.json");
    }

    private void loadFavorites() {
        try {
            Path f = favoritesFile();
            if (!Files.exists(f)) return;
            JSONArray arr = new JSONArray(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
            favorites.clear();
            for (int i = 0; i < arr.length(); i++) {
                Station s = Station.fromJson(arr.optJSONObject(i));
                if (!s.streamUrl().isEmpty()) favorites.add(s);
            }
        } catch (Exception ignored) {
        }
    }

    private void saveFavorites() {
        try {
            JSONArray arr = new JSONArray();
            for (Station s : favorites) arr.put(s.toJson());
            Path f = favoritesFile();
            Files.createDirectories(f.getParent());
            Files.write(f, arr.toString(2).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    private static boolean isFavorite(List<Station> list, String uuid) {
        if (uuid == null) return false;
        for (Station s : list) if (uuid.equals(s.uuid)) return true;
        return false;
    }

    private void toggleFavorite(Station s) {
        if (s.uuid == null || s.uuid.isEmpty()) return;
        boolean exists = isFavorite(favorites, s.uuid);
        if (exists) favorites.removeIf(x -> s.uuid.equals(x.uuid));
        else favorites.add(0, s);
        saveFavorites();
        listView.refresh();
        toast(exists ? "Retiré des favoris" : "Ajouté aux favoris");
        if (query.favoritesOnly) scheduleSearch(true);
    }

    // ------------------------------------------------------------------ lecture

    private void playStation(Station s) {
        player.play(s);
        io.execute(() -> RadioApi.click(s.uuid));
        updatePlayer();
    }

    private void setPlayingUuid(String uuid) {
        if (uuid == null ? playingUuid == null : uuid.equals(playingUuid)) return;
        playingUuid = uuid;
        if (listView != null) listView.refresh();
    }

    private void startEq() {
        if (eqAnim.getStatus() != Animation.Status.RUNNING) eqAnim.play();
    }

    private void stopEq() {
        eqAnim.stop();
        for (Rectangle b : eqBars) b.setHeight(6);
    }

    private void updatePlayer() {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(this::updatePlayer);
            return;
        }
        Station cur = player.getCurrent();
        String st = player.getState();
        if (cur == null || DesktopPlayer.IDLE.equals(st)) {
            playerWrap.setVisible(false);
            playerWrap.setManaged(false);
            setPlayingUuid(null);
            stopEq();
            return;
        }
        playerWrap.setVisible(true);
        playerWrap.setManaged(true);
        pTitle.setText(cur.name.isEmpty() ? "Radio" : cur.name);
        boolean active = DesktopPlayer.PLAYING.equals(st) || DesktopPlayer.CONNECTING.equals(st);
        if (DesktopPlayer.CONNECTING.equals(st)) {
            pSub.setText("Connexion au flux…");
        } else if (DesktopPlayer.PLAYING.equals(st)) {
            String sub = "En direct";
            if (!cur.country.isEmpty()) sub += " · " + cur.country;
            if (!cur.codec.isEmpty()) sub += " · " + cur.codec.toUpperCase(Locale.ROOT);
            pSub.setText(sub);
        } else if (DesktopPlayer.ERROR.equals(st)) {
            String err = player.getError();
            if (err == null || err.isEmpty()) err = "Flux indisponible";
            pSub.setText(err + ". Cliquez sur ▶ pour réessayer.");
        } else {
            pSub.setText("En pause");
        }
        if (DesktopPlayer.PLAYING.equals(st)) startEq();
        else stopEq();
        pToggle.setText(active ? "■" : "▶");
        setPlayingUuid(cur.uuid);
    }

    // -------------------------------------------------------------------- toast

    private void toast(String msg) {
        if (toastLabel == null) return;
        toastLabel.setText(msg);
        toastLabel.setVisible(true);
        if (toastDelay != null) toastDelay.stop();
        toastDelay = new PauseTransition(Duration.seconds(2.2));
        toastDelay.setOnFinished(e -> toastLabel.setVisible(false));
        toastDelay.playFromStart();
    }

    // ------------------------------------------------- captures (mode developpeur)

    private void runScreenshot(File dir) {
        dir.mkdirs();
        final int[] step = {0};
        final int[] tries = {0};
        final long[] t0 = {System.currentTimeMillis()};
        final long[] stepAt = {System.currentTimeMillis()};
        Timeline tl = new Timeline(new KeyFrame(Duration.millis(250), e -> {
            long t = System.currentTimeMillis() - t0[0];
            if (step[0] == 0) {
                if (!items.isEmpty() && t > 1800) {
                    snapshot(new File(dir, "1-windows-home.png"));
                    search.setText("dub");
                    stepAt[0] = System.currentTimeMillis();
                    step[0] = 1;
                } else if (t > 25000) {
                    snapshot(new File(dir, "1-windows-home.png"));
                    Platform.exit();
                }
            } else if (step[0] == 1) {
                if (System.currentTimeMillis() - stepAt[0] > 2000
                        && countLabel.getText().contains("par pertinence") && !items.isEmpty()) {
                    snapshot(new File(dir, "2-windows-search.png"));
                    playStation(items.get(0));
                    stepAt[0] = System.currentTimeMillis();
                    step[0] = 2;
                }
            } else if (step[0] == 2) {
                String st = player.getState();
                if (DesktopPlayer.PLAYING.equals(st)) {
                    if (System.currentTimeMillis() - stepAt[0] > 1500) {
                        snapshot(new File(dir, "3-windows-playing.png"));
                        Platform.exit();
                    }
                } else if (DesktopPlayer.ERROR.equals(st)) {
                    tries[0]++;
                    if (tries[0] < 5 && tries[0] < items.size()) {
                        playStation(items.get(tries[0]));
                        stepAt[0] = System.currentTimeMillis();
                    } else {
                        snapshot(new File(dir, "3-windows-playing.png"));
                        Platform.exit();
                    }
                } else if (System.currentTimeMillis() - stepAt[0] > 26000) {
                    snapshot(new File(dir, "3-windows-playing.png"));
                    Platform.exit();
                }
            }
        }));
        tl.setCycleCount(Animation.INDEFINITE);
        tl.play();
    }

    private void snapshot(File out) {
        try {
            WritableImage img = scene.snapshot(null);
            int w = (int) img.getWidth();
            int h = (int) img.getHeight();
            BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            PixelReader pr = img.getPixelReader();
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) bi.setRGB(x, y, pr.getArgb(x, y));
            ImageIO.write(bi, "png", out);
            System.out.println("Capture : " + out.getAbsolutePath());
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
