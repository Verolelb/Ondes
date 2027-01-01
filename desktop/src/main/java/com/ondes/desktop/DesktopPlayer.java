package com.ondes.desktop;

import com.ondes.radio.RadioApi;
import com.ondes.radio.Station;

import javafx.animation.PauseTransition;
import javafx.concurrent.Task;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.util.Duration;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Lecture d'un flux radio avec JavaFX Media.
 * Meme principe que l'appli Android : essai en parallele des liens de la radio
 * et plafond de 20 secondes pour avoir du son.
 * Les methodes publiques s'appellent depuis le thread JavaFX.
 */
public class DesktopPlayer {

    public static final String IDLE = "idle";
    public static final String CONNECTING = "connecting";
    public static final String PLAYING = "playing";
    public static final String ERROR = "error";

    private static final long CONNECT_TIMEOUT_MS = 20000L;
    private static final int PROBE_CONNECT_MS = 4000;
    private static final int PROBE_READ_MS = 6000;
    private static final long RACE_TIMEOUT_MS = 9000L;

    public interface Listener {
        void onPlayerState();
    }

    private final Listener listener;
    private MediaPlayer player;
    private Station current;
    private String state = IDLE;
    private String error = "";
    private int session = 0;
    private long startedAt = 0;
    private PauseTransition watchdog;
    private List<String> candidates = new ArrayList<>();
    private int candidateIndex = 0;

    public DesktopPlayer(Listener listener) {
        this.listener = listener;
    }

    public String getState() { return state; }
    public Station getCurrent() { return current; }
    public String getError() { return error; }
    public boolean isActive() { return PLAYING.equals(state) || CONNECTING.equals(state); }

    public void play(final Station s) {
        final int my = ++session;
        current = s;
        error = "";
        startedAt = System.currentTimeMillis();
        releasePlayer();
        setState(CONNECTING);
        armWatchdog(my);

        Task<List<String>> task = new Task<List<String>>() {
            @Override protected List<String> call() {
                return findWorkingUrls(my, s);
            }
        };
        task.setOnSucceeded(e -> {
            if (my != session) return;
            candidates = task.getValue();
            candidateIndex = 0;
            if (candidates.isEmpty()) {
                fail("Flux indisponible");
                return;
            }
            prepareCandidate(0);
        });
        task.setOnFailed(e -> {
            if (my != session) return;
            fail("Flux indisponible");
        });
        Thread t = new Thread(task, "ondes-probe");
        t.setDaemon(true);
        t.start();
    }

    public void stop() {
        session++;
        cancelWatchdog();
        releasePlayer();
        current = null;
        error = "";
        setState(IDLE);
    }

    private void prepareCandidate(int index) {
        candidateIndex = index;
        String url = candidates.get(index);
        releasePlayer();
        armWatchdog(session);
        try {
            Media media = new Media(url);
            MediaPlayer p = new MediaPlayer(media);
            player = p;
            p.setOnPlaying(() -> {
                if (p != player) return;
                cancelWatchdog();
                error = "";
                setState(PLAYING);
            });
            p.setOnError(() -> {
                if (p != player) return;
                nextOrFail();
            });
            p.setOnEndOfMedia(() -> {
                if (p != player || current == null) return;
                play(current);
            });
            p.play();
        } catch (Exception e) {
            nextOrFail();
        }
    }

    private void nextOrFail() {
        if (candidateIndex + 1 < candidates.size()) prepareCandidate(candidateIndex + 1);
        else fail("Flux indisponible");
    }

    private void fail(String msg) {
        cancelWatchdog();
        releasePlayer();
        error = msg;
        setState(ERROR);
    }

    private void armWatchdog(final int my) {
        cancelWatchdog();
        // Un seul plafond de 20 s pour toute la connexion, essais compris.
        long left = CONNECT_TIMEOUT_MS - (System.currentTimeMillis() - startedAt);
        if (left < 0) left = 0;
        PauseTransition pt = new PauseTransition(Duration.millis(left));
        pt.setOnFinished(e -> {
            if (my != session) return;
            if (PLAYING.equals(state)) return;
            fail("Délai dépassé (20 s)");
        });
        watchdog = pt;
        pt.play();
    }

    private void cancelWatchdog() {
        if (watchdog != null) {
            watchdog.stop();
            watchdog = null;
        }
    }

    private void releasePlayer() {
        MediaPlayer p = player;
        player = null;
        if (p != null) {
            try { p.stop(); } catch (Exception ignored) {}
            try { p.dispose(); } catch (Exception ignored) {}
        }
    }

    private void setState(String s) {
        state = s;
        if (listener != null) listener.onPlayerState();
    }

    // ------------------------------------------------------------ essai des liens

    /** Essaie en parallele le lien resolu et le lien brut ; le premier qui donne du son gagne. */
    private List<String> findWorkingUrls(final int my, Station s) {
        final List<String> seeds = new ArrayList<>();
        String first = s.streamUrl();
        if (first != null && !first.isEmpty()) seeds.add(first);
        String raw = s.url == null ? "" : s.url.trim();
        if (!raw.isEmpty() && !seeds.contains(raw)) seeds.add(raw);
        final List<String> known = Collections.synchronizedList(new ArrayList<String>());
        final List<String> out = new ArrayList<>();
        if (seeds.isEmpty()) return out;

        final long t0 = System.currentTimeMillis();
        ExecutorService pool = Executors.newFixedThreadPool(seeds.size());
        CompletionService<String> cs = new ExecutorCompletionService<>(pool);
        int left = seeds.size();
        for (final String seed : seeds) {
            cs.submit(() -> {
                String direct = RadioApi.resolveStreamQuick(seed, PROBE_CONNECT_MS, PROBE_READ_MS);
                if (direct == null || direct.isEmpty()) direct = seed;
                synchronized (known) {
                    if (!known.contains(direct)) known.add(direct);
                }
                if (my != session) return null;
                String ok = probeUrl(direct, PROBE_CONNECT_MS, PROBE_READ_MS);
                if (ok != null) return ok;
                synchronized (known) {
                    if (!known.contains(seed)) known.add(seed);
                }
                return null;
            });
        }
        try {
            while (left > 0) {
                long remain = RACE_TIMEOUT_MS - (System.currentTimeMillis() - t0);
                if (remain <= 0) break;
                Future<String> f = cs.poll(remain, TimeUnit.MILLISECONDS);
                if (f == null) break;
                left--;
                try {
                    String ok = f.get();
                    if (ok != null) {
                        out.add(ok);
                        break;
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (InterruptedException ignored) {
        } finally {
            pool.shutdownNow();
        }
        synchronized (known) {
            for (String u : known) if (!out.contains(u)) out.add(u);
        }
        for (String u : seeds) if (!out.contains(u)) out.add(u);
        return new ArrayList<>(out);
    }

    /** Ouvre un lien et lit le premier morceau de son. */
    private static String probeUrl(String url, int connectMs, int readMs) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setRequestProperty("User-Agent", RadioApi.UA);
            c.setRequestProperty("Icy-MetaData", "1");
            c.setInstanceFollowRedirects(true);
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) return null;
            InputStream in = c.getInputStream();
            byte[] buf = new byte[1024];
            int n = in.read(buf);
            try { in.close(); } catch (Exception ignored) {}
            return n > 0 ? url : null;
        } catch (Throwable e) {
            return null;
        } finally {
            if (c != null) {
                try { c.disconnect(); } catch (Exception ignored) {}
            }
        }
    }
}
