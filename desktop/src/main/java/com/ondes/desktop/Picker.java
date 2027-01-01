package com.ondes.desktop;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Fenetre de choix (style, pays, langue, codec...). Un clic choisit et ferme. */
public class Picker {

    private static class Entry {
        final String label;
        final String value;
        Entry(String label, String value) { this.label = label; this.value = value; }
    }

    public static void show(Window owner, String title, String allLabel, List<String> labels, List<String> values,
                            String current, Consumer<String> onPick) {
        Stage st = new Stage();
        if (owner != null) st.initOwner(owner);
        st.initModality(Modality.WINDOW_MODAL);
        st.setTitle(title);
        st.setWidth(400);
        st.setHeight(580);
        st.setResizable(false);

        List<Entry> all = new ArrayList<>();
        if (allLabel != null) all.add(new Entry(allLabel, ""));
        for (int i = 0; i < labels.size(); i++) {
            String v = i < values.size() ? values.get(i) : "";
            all.add(new Entry(labels.get(i), v));
        }

        TextField filter = new TextField();
        filter.setPromptText("Filtrer…");
        filter.setStyle("-fx-background-color: #161927; -fx-text-fill: #F4F5FB; -fx-prompt-text-fill: #6B7089;"
                + " -fx-background-radius: 14px; -fx-border-color: #232840; -fx-border-radius: 14px;"
                + " -fx-padding: 10px 14px 10px 14px; -fx-font-size: 14px;");

        ObservableList<Entry> shown = FXCollections.observableArrayList();
        ListView<Entry> list = new ListView<>(shown);
        list.setStyle("-fx-background-color: transparent; -fx-border-width: 0; -fx-padding: 0;");
        list.setFocusTraversable(false);
        final int[] selectedRow = {-1};
        final Runnable[] refill = new Runnable[1];
        refill[0] = () -> {
            String f = filter.getText() == null ? "" : filter.getText().trim().toLowerCase();
            shown.clear();
            selectedRow[0] = -1;
            int idx = 0;
            for (Entry e : all) {
                if (f.isEmpty() || e.label.toLowerCase().contains(f)) {
                    shown.add(e);
                    if (e.value.equals(current == null ? "" : current)) selectedRow[0] = idx;
                    idx++;
                }
            }
        };
        list.setCellFactory(lv -> new ListCell<Entry>() {
            @Override protected void updateItem(Entry e, boolean empty) {
                super.updateItem(e, empty);
                if (empty || e == null) {
                    setText(null);
                    setStyle("-fx-background-color: transparent;");
                    return;
                }
                setText(e.label);
                boolean sel = e.value.equals(current == null ? "" : current);
                setStyle("-fx-background-color: " + (sel ? "#2A2350" : "transparent") + ";"
                        + " -fx-text-fill: " + (sel ? "#F4F5FB" : "#C9CCE0") + ";"
                        + " -fx-font-weight: " + (sel ? "bold" : "normal") + ";"
                        + " -fx-padding: 9px 12px 9px 12px; -fx-font-size: 13px; -fx-background-radius: 8px;");
            }
        });
        refill[0].run();
        filter.textProperty().addListener((o, a, b) -> refill[0].run());
        filter.setOnAction(e -> {
            if (!shown.isEmpty()) {
                onPick.accept(shown.get(0).value);
                st.close();
            }
        });
        list.setOnMouseClicked(e -> {
            Entry s = list.getSelectionModel().getSelectedItem();
            if (s != null) {
                onPick.accept(s.value);
                st.close();
            }
        });
        list.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                Entry s = list.getSelectionModel().getSelectedItem();
                if (s != null) {
                    onPick.accept(s.value);
                    st.close();
                }
            }
        });

        Label head = new Label(title);
        head.setStyle("-fx-text-fill: #F4F5FB; -fx-font-size: 16px; -fx-font-weight: bold;");
        VBox root = new VBox(10, head, filter, list);
        VBox.setVgrow(list, javafx.scene.layout.Priority.ALWAYS);
        root.setPadding(new Insets(16));
        root.setStyle("-fx-background-color: #0F1119;");

        Scene scene = new Scene(root);
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) st.close();
        });
        st.setScene(scene);
        st.show();
        if (selectedRow[0] >= 0) {
            list.getSelectionModel().select(selectedRow[0]);
            list.scrollTo(selectedRow[0]);
        }
        filter.requestFocus();
    }
}
