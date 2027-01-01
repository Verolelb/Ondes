package com.ondes.radio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Boîte de dialogue de choix : liste filtrable avec coche sur la valeur active. */
public class PickerDialog {

    public interface Listener {
        void onPick(String value);
    }

    public static void show(final Activity a, String title, String allLabel,
                            List<String> labels, List<String> values,
                            String currentValue, final Listener listener) {
        final int n = labels.size() + (allLabel != null ? 1 : 0);
        final String[] allLabels = new String[n];
        final String[] allValues = new String[n];
        final Map<String, String> valByLabel = new HashMap<>();
        int k = 0;
        if (allLabel != null) {
            allLabels[k] = allLabel;
            allValues[k] = "";
            valByLabel.put(allLabel, "");
            k++;
        }
        for (int i = 0; i < labels.size(); i++) {
            allLabels[k] = labels.get(i);
            allValues[k] = values.get(i);
            valByLabel.put(labels.get(i), values.get(i));
            k++;
        }

        int pad = dp(a, 18);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, dp(a, 6), pad, dp(a, 4));

        final EditText filter = new EditText(a);
        if (n > 10) {
            filter.setHint("Filtrer…");
            filter.setHintTextColor(0xFF6B7089);
            filter.setTextColor(0xFFF4F5FB);
            filter.setTextSize(15);
            filter.setSingleLine(true);
            filter.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF12141D);
            bg.setCornerRadius(dp(a, 12));
            bg.setStroke(dp(a, 1), 0xFF262A3D);
            filter.setBackground(bg);
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            flp.bottomMargin = dp(a, 8);
            box.addView(filter, flp);
        }

        final ArrayAdapter<String> ad = new ArrayAdapter<String>(a, android.R.layout.simple_list_item_1, allLabels) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                String label = getItem(position);
                String val = valByLabel.get(label);
                boolean active = val != null && val.equals(currentValue);
                tv.setTextColor(active ? 0xFFA99BFF : 0xFFE6E8F2);
                tv.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
                tv.setTextSize(15);
                tv.setPadding(dp(getContext(), 4), dp(getContext(), 12), dp(getContext(), 4), dp(getContext(), 12));
                return tv;
            }
        };

        final ListView lv = new ListView(a);
        lv.setAdapter(ad);
        lv.setDivider(null);
        lv.setDividerHeight(0);
        lv.setChoiceMode(AbsListView.CHOICE_MODE_NONE);
        int lh = n > 8 ? dp(a, 400) : ViewGroup.LayoutParams.WRAP_CONTENT;
        box.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, lh));

        final AlertDialog d = new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(title)
                .setView(box)
                .setNegativeButton("Annuler", null)
                .create();

        if (n > 10) {
            filter.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    ad.getFilter().filter(s);
                }
                @Override public void afterTextChanged(Editable s) {}
            });
        }

        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                String label = ad.getItem(position);
                String val = valByLabel.get(label);
                if (val == null) val = "";
                d.dismiss();
                listener.onPick(val);
            }
        });

        d.show();
        try {
            if (d.getWindow() != null) {
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(0xFF161927);
                bg.setCornerRadius(dp(a, 24));
                bg.setStroke(dp(a, 1), 0xFF262A3D);
                d.getWindow().setBackgroundDrawable(bg);
            }
            if (d.getButton(AlertDialog.BUTTON_NEGATIVE) != null) {
                d.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(0xFFA99BFF);
            }
        } catch (Throwable ignored) {
        }
    }

    static int dp(Context a, int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }
}
