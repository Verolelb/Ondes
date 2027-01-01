package com.ondes.radio;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Liste des stations. */
public class StationAdapter extends BaseAdapter {

    public interface Listener {
        void onPlay(Station s);
        void onFav(Station s);
        void onLong(Station s);
    }

    private final Context ctx;
    private final LayoutInflater inf;
    private final Listener listener;
    private final List<Station> data = new ArrayList<>();
    private final Set<String> favorites = new HashSet<>();
    private String playingUuid = null;

    public StationAdapter(Context ctx, Listener l) {
        this.ctx = ctx;
        this.inf = LayoutInflater.from(ctx);
        this.listener = l;
    }

    public void setData(List<Station> list) {
        data.clear();
        if (list != null) data.addAll(list);
        notifyDataSetChanged();
    }

    public void setFavorites(List<Station> favs) {
        favorites.clear();
        if (favs != null) for (Station s : favs) favorites.add(s.uuid);
        notifyDataSetChanged();
    }

    public void setPlaying(String uuid) {
        if (uuid == null ? playingUuid == null : uuid.equals(playingUuid)) return;
        playingUuid = uuid;
        notifyDataSetChanged();
    }

    @Override public int getCount() { return data.size(); }
    @Override public Station getItem(int position) { return data.get(position); }
    @Override public long getItemId(int position) { return position; }

    static class Holder {
        LinearLayout card;
        ImageView logo;
        TextView initial, name, tags, meta;
        ImageButton fav;
    }

    @Override
    public View getView(final int position, View convertView, ViewGroup parent) {
        Holder h;
        if (convertView == null) {
            convertView = inf.inflate(R.layout.item_station, parent, false);
            h = new Holder();
            h.card = convertView.findViewById(R.id.card);
            h.logo = convertView.findViewById(R.id.logo);
            h.initial = convertView.findViewById(R.id.initial);
            h.name = convertView.findViewById(R.id.name);
            h.tags = convertView.findViewById(R.id.tags);
            h.meta = convertView.findViewById(R.id.meta);
            h.fav = convertView.findViewById(R.id.fav);
            convertView.setTag(h);
        } else {
            h = (Holder) convertView.getTag();
        }

        final Station s = data.get(position);
        h.name.setText(s.name.isEmpty() ? "Radio" : s.name);

        String t = s.tags == null ? "" : s.tags.replace(",", "  ·  ").trim();
        if (t.isEmpty()) t = s.country.isEmpty() ? "Radio en ligne" : s.country;
        h.tags.setText(t);

        StringBuilder mb = new StringBuilder();
        if (!s.country.isEmpty()) mb.append(s.country);
        if (!s.codec.isEmpty()) {
            if (mb.length() > 0) mb.append("  ·  ");
            mb.append(s.codec.toUpperCase(Locale.ROOT));
            if (s.bitrate > 0) mb.append(' ').append(s.bitrate).append(" kbps");
        } else if (s.bitrate > 0) {
            if (mb.length() > 0) mb.append("  ·  ");
            mb.append(s.bitrate).append(" kbps");
        }
        if (mb.length() == 0) mb.append("Flux audio");
        h.meta.setText(mb.toString());

        h.initial.setText(s.initial());
        ImageLoader.load(ctx, s.favicon, h.logo);

        boolean fav = favorites.contains(s.uuid);
        h.fav.setImageResource(fav ? R.drawable.ic_star : R.drawable.ic_star_border);
        h.fav.setColorFilter(fav ? 0xFFFFC857 : 0xFF6B7089);

        boolean isPlaying = playingUuid != null && playingUuid.equals(s.uuid);
        h.card.setBackgroundResource(isPlaying ? R.drawable.row_bg_playing : R.drawable.row_bg);

        h.card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { listener.onPlay(s); }
        });
        h.card.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) { listener.onLong(s); return true; }
        });
        h.fav.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { listener.onFav(s); }
        });
        return convertView;
    }
}
