package com.ondes.desktop;

import com.ondes.radio.RadioApi;
import com.ondes.radio.Station;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.util.Duration;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

import java.io.File;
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
 * Lecture d'un flux radio sur Windows.
 * Le decodage audio est fait par ffmpeg (MP3, AAC, AAC+, OGG, FLAC, HLS...), livre avec l'application.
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

    /** Sortie PCM de ffmpeg : 44,1 kHz, 16 bits signes, stereo. */
    private static final AudioFormat PCM = new AudioFormat(44100f, 16, 2, true, false);

    public interface Listener {
        void onPlayerState();
    }

    private final Listener listener;
    private final String ffmpegPath;
    private Process proc;
    private SourceDataLine line;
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
        this.ffmpegPath = findFfmpeg();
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
        closeEngine();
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
        closeEngine();
        current = null;
        error = "";
        setState(IDLE);
    }

    private void prepareCandidate(int index) {
        candidateIndex = index;
        final String url = candidates.get(index);
        final int my = session;
        closeEngine();
        armWatchdog(my);
        if (ffmpegPath == null) {
            fail("Moteur audio introuvable");
            return;
        }
        try {
            ProcessBuilder pb = new ProcessBuilder(
                    ffmpegPath,
                    "-hide_banner", "-loglevel", "error", "-nostdin",
                    "-user_agent", RadioApi.UA,
                    "-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "2",
                    "-i", url,
                    "-vn", "-f", "s16le", "-ac", "2", "-ar", "44100",
                    "pipe:1");
            pb.redirectErrorStream(false);
            final Process p = pb.start();
            proc = p;
            // Vide le flux d'erreur pour que ffmpeg ne reste jamais bloque.
            Thread err = new Thread(() -> {
                try (InputStream es = p.getErrorStream()) {
                    byte[] b = new byte[1024];
                    while (es.read(b) >= 0) { /* ignore */ }
                } catch (Exception ignored) {
                }
            }, "ondes-ffmpeg-err");
            err.setDaemon(true);
            err.start();
            Thread t = new Thread(() -> pump(my, p), "ondes-ffmpeg");
            t.setDaemon(true);
            t.start();
        } catch (Exception e) {
            nextOrFail();
        }
    }

    /** Lit le son PCM donne par ffmpeg et l'envoie a la sortie audio de Windows. */
    private void pump(final int my, final Process p) {
        boolean started = false;
        SourceDataLine l = null;
        try {
            l = AudioSystem.getSourceDataLine(PCM);
            l.open(PCM);
            l.start();
            synchronized (this) {
                if (p == proc) line = l;
            }
            try (InputStream in = p.getInputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (p != proc) break;
                    if (!started) {
                        started = true;
                        Platform.runLater(() -> {
                            if (p == proc && my == session && !PLAYING.equals(state)) {
                                cancelWatchdog();
                                error = "";
                                setState(PLAYING);
                            }
                        });
                    }
                    l.write(buf, 0, n);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (l != null) {
                try { l.stop(); } catch (Exception ignored) {}
                try { l.close(); } catch (Exception ignored) {}
            }
            Platform.runLater(() -> onEngineEnded(my, p));
        }
    }

    private void onEngineEnded(int my, Process p) {
        if (p != proc || my != session) return;
        proc = null;
        synchronized (this) {
            line = null;
        }
        if (ERROR.equals(state) || IDLE.equals(state)) return;
        // Le flux s'est arrete tout seul : on essaie le lien suivant.
        nextOrFail();
    }

    private void nextOrFail() {
        if (candidateIndex + 1 < candidates.size()) prepareCandidate(candidateIndex + 1);
        else fail("Flux indisponible");
    }

    private void fail(String msg) {
        cancelWatchdog();
        closeEngine();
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

    /** Arrete ffmpeg et libere la sortie audio. */
    private void closeEngine() {
        Process p = proc;
        proc = null;
        SourceDataLine l;
        synchronized (this) {
            l = line;
            line = null;
        }
        if (l != null) {
            try { l.stop(); } catch (Exception ignored) {}
            try { l.flush(); } catch (Exception ignored) {}
            try { l.close(); } catch (Exception ignored) {}
        }
        if (p != null) {
            try { p.destroy(); } catch (Exception ignored) {}
            try {
                if (!p.waitFor(300, TimeUnit.MILLISECONDS)) p.destroyForcibly();
            } catch (InterruptedException ignored) {
                p.destroyForcibly();
            }
        }
    }

    private void setState(String s) {
        state = s;
        if (listener != null) listener.onPlayerState();
    }

    /** Cherche ffmpeg.exe : option -Dondes.ffmpeg, dossier de l'appli, dossier du jar, puis PATH. */
    private static String findFfmpeg() {
        try {
            String prop = System.getProperty("ondes.ffmpeg");
            if (prop != null && new File(prop).isFile()) return prop;
        } catch (Exception ignored) {
        }
        try {
            String appPath = System.getProperty("jpackage.app-path");
            if (appPath != null && !appPath.isEmpty()) {
                File dir = new File(appPath).getParentFile();
                File f = new File(new File(dir, "app"), "ffmpeg.exe");
                if (f.isFile()) return f.getAbsolutePath();
            }
        } catch (Exception ignored) {
        }
        try {
            File jar = new File(DesktopPlayer.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            File dir = jar.isDirectory() ? jar : jar.getParentFile();
            File f = new File(dir, "ffmpeg.exe");
            if (f.isFile()) return f.getAbsolutePath();
        } catch (Exception ignored) {
        }
        String path = System.getenv("PATH");
        if (path != null) {
            for (String d : path.split(File.pathSeparator)) {
                File f = new File(d, "ffmpeg.exe");
                if (f.isFile()) return f.getAbsolutePath();
            }
        }
        return null;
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
