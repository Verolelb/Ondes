package com.ondes.radio;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Lecture du flux radio en arrière-plan avec ExoPlayer.
 * Démarrage rapide (petite réserve audio), délai maximum de 20 secondes,
 * essai du deuxième lien de la radio en cas d'échec.
 */
public class PlayerService extends Service {

    public static final String ACTION_PLAY = "com.ondes.radio.action.PLAY";
    public static final String ACTION_TOGGLE = "com.ondes.radio.action.TOGGLE";
    public static final String ACTION_STOP = "com.ondes.radio.action.STOP";
    public static final String ACTION_STATE = "com.ondes.radio.action.STATE";
    public static final String EXTRA_STATION = "station";

    public static final String STATE_IDLE = "idle";
    public static final String STATE_CONNECTING = "connecting";
    public static final String STATE_PLAYING = "playing";
    public static final String STATE_PAUSED = "paused";
    public static final String STATE_ERROR = "error";

    /** Délai maximum pour obtenir le son, en millisecondes. */
    private static final long CONNECT_TIMEOUT_MS = 20000L;

    /** Essai rapide des liens : un lien muet ne doit pas retarder les autres. */
    private static final int PROBE_CONNECT_MS = 4000;
    private static final int PROBE_READ_MS = 6000;
    private static final long RACE_TIMEOUT_MS = 9000L;

    private static final String CHANNEL = "lecture";
    private static final int NOTIF_ID = 42;

    private static final String TAG = "Ondes";

    private static volatile String state = STATE_IDLE;
    private static volatile Station current = null;
    private static volatile String error = "";
    private static volatile long lastStartMs = 0;

    public static String getState() { return state; }
    public static Station getCurrent() { return current; }
    public static String getError() { return error; }
    /** Temps entre le démarrage de la connexion et le début du son, en ms. */
    public static long getLastStartMs() { return lastStartMs; }

    public static void play(Context c, Station s) {
        Intent i = new Intent(c, PlayerService.class).setAction(ACTION_PLAY).putExtra(EXTRA_STATION, s);
        start(c, i);
    }

    public static void toggle(Context c) {
        if (getCurrent() == null) return;
        start(c, new Intent(c, PlayerService.class).setAction(ACTION_TOGGLE));
    }

    public static void stop(Context c) {
        start(c, new Intent(c, PlayerService.class).setAction(ACTION_STOP));
    }

    private static void start(Context c, Intent i) {
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    private ExoPlayer player;
    private Handler main;
    private ExecutorService io;
    private Runnable watchdog;
    private List<String> candidates = new ArrayList<>();
    private int candidateIndex = 0;
    private int session = 0;
    private long startedAt = 0;

    private final Player.Listener listener = new Player.Listener() {
        @Override
        public void onPlaybackStateChanged(int playbackState) {
            ExoPlayer p = player;
            if (p == null) return;
            if (playbackState == Player.STATE_BUFFERING) {
                // Un blocage (au démarrage ou en cours de lecture) ne doit pas durer plus de 20 s.
                armWatchdog(session);
                if (!STATE_CONNECTING.equals(state)) {
                    setState(STATE_CONNECTING);
                    updateNotification();
                }
            } else if (playbackState == Player.STATE_READY) {
                cancelWatchdog();
                if (lastStartMs == 0 && startedAt > 0) {
                    lastStartMs = SystemClock.elapsedRealtime() - startedAt;
                    Log.i(TAG, "Son prêt après " + lastStartMs + " ms (" + candidates.get(candidateIndex) + ")");
                }
                setState(p.getPlayWhenReady() ? STATE_PLAYING : STATE_PAUSED);
                updateNotification();
            } else if (playbackState == Player.STATE_ENDED) {
                // Un flux live ne devrait pas se terminer : on relance.
                if (current != null) startStation(current);
            }
        }

        @Override
        public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
            ExoPlayer p = player;
            if (p == null || p.getPlaybackState() != Player.STATE_READY) return;
            setState(playWhenReady ? STATE_PLAYING : STATE_PAUSED);
            updateNotification();
        }

        @Override public void onPlayerError(PlaybackException e) {
            ExoPlayer p = player;
            if (p == null) return;
            Log.w(TAG, "Erreur du flux après " + (SystemClock.elapsedRealtime() - startedAt) + " ms : "
                    + e.getErrorCodeName() + " (" + candidates.get(candidateIndex) + ")");
            if (candidateIndex + 1 < candidates.size()) {
                // Deuxième lien de la radio.
                prepareCandidate(candidateIndex + 1);
            } else {
                cancelWatchdog();
                releasePlayer();
                error = "Flux indisponible";
                setState(STATE_ERROR);
                updateNotification();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        main = new Handler(Looper.getMainLooper());
        io = Executors.newSingleThreadExecutor();
        createChannel();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_PLAY.equals(action)) {
            Station s = null;
            try {
                s = (Station) intent.getSerializableExtra(EXTRA_STATION);
            } catch (Exception ignored) {
            }
            if (s != null) startStation(s);
            else stopAll();
        } else if (ACTION_TOGGLE.equals(action)) {
            if (isActive()) pausePlayback();
            else if (current != null) startStation(current);
            else stopAll();
        } else if (ACTION_STOP.equals(action)) {
            stopAll();
        } else if (current == null) {
            stopAll();
        }
        return START_NOT_STICKY;
    }

    private boolean isActive() {
        return STATE_PLAYING.equals(state) || STATE_CONNECTING.equals(state);
    }

    private void startStation(final Station s) {
        final int my = ++session;
        current = s;
        error = "";
        lastStartMs = 0;
        startedAt = SystemClock.elapsedRealtime();
        Log.i(TAG, "Démarrage de " + s.name + " -> " + s.streamUrl());
        releasePlayer();
        setState(STATE_CONNECTING);
        ensureForeground();
        armWatchdog(my);
        Log.i(TAG, "Service prêt (+" + (SystemClock.elapsedRealtime() - startedAt) + " ms)");
        io.execute(new Runnable() {
            @Override public void run() {
                Log.i(TAG, "Analyse des liens (+ " + (SystemClock.elapsedRealtime() - startedAt) + " ms)");
                // Tous les liens possibles sont essayés en même temps : le premier qui donne du son gagne.
                final List<String> urls = findWorkingUrls(my);
                Log.i(TAG, "Liens prêts (+ " + (SystemClock.elapsedRealtime() - startedAt) + " ms) : " + urls);
                main.post(new Runnable() {
                    @Override public void run() {
                        if (my != session) return;
                        if (urls.isEmpty()) {
                            cancelWatchdog();
                            error = "Flux indisponible";
                            setState(STATE_ERROR);
                            updateNotification();
                            return;
                        }
                        candidates = urls;
                        candidateIndex = 0;
                        prepareCandidate(0);
                    }
                });
            }
        });
    }

    /**
     * Essaie en parallèle le lien résolu et le lien brut de la radio.
     * Retourne les liens utilisables en premier (le plus rapide d'abord), puis les autres en secours.
     */
    private List<String> findWorkingUrls(final int my) {
        final List<String> out = new ArrayList<>();
        final List<String> seeds = new ArrayList<>();
        Station s = current;
        if (s == null) return out;
        String first = s.streamUrl();
        if (first != null && !first.isEmpty()) seeds.add(first);
        String raw = s.url == null ? "" : s.url.trim();
        if (!raw.isEmpty() && !seeds.contains(raw)) seeds.add(raw);
        if (seeds.isEmpty()) return out;

        final long t0 = SystemClock.elapsedRealtime();
        final List<String> known = Collections.synchronizedList(new ArrayList<String>());
        ExecutorService pool = Executors.newFixedThreadPool(seeds.size());
        CompletionService<String> cs = new ExecutorCompletionService<>(pool);
        int left = seeds.size();
        for (final String seed : seeds) {
            cs.submit(new Callable<String>() {
                @Override public String call() {
                    String direct = RadioApi.resolveStreamQuick(seed, PROBE_CONNECT_MS, PROBE_READ_MS);
                    if (direct == null || direct.isEmpty()) direct = seed;
                    synchronized (known) {
                        if (!known.contains(direct)) known.add(direct);
                    }
                    if (my != session) return null;
                    String ok = probeUrl(direct, t0, PROBE_CONNECT_MS, PROBE_READ_MS);
                    if (ok != null) return ok;
                    synchronized (known) {
                        if (!known.contains(seed)) known.add(seed);
                    }
                    return null;
                }
            });
        }
        try {
            while (left > 0) {
                long remain = RACE_TIMEOUT_MS - (SystemClock.elapsedRealtime() - t0);
                if (remain <= 0) break;
                Future<String> f = cs.poll(remain, TimeUnit.MILLISECONDS);
                if (f == null) break;
                left--;
                try {
                    String ok = f.get();
                    if (ok != null) {
                        out.add(ok);
                        Log.i(TAG, "Meilleur lien (+" + (SystemClock.elapsedRealtime() - t0) + " ms) : " + ok);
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
        return out;
    }

    /** Ouvre un lien et lit le premier morceau de son. Log le détail des temps. */
    private static String probeUrl(String url, long t0, int connectMs, int readMs) {
        HttpURLConnection c = null;
        try {
            long a = SystemClock.elapsedRealtime();
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setRequestProperty("User-Agent", RadioApi.UA);
            c.setRequestProperty("Icy-MetaData", "1");
            c.setInstanceFollowRedirects(true);
            int code = c.getResponseCode();
            long b = SystemClock.elapsedRealtime();
            if (code < 200 || code >= 300) {
                Log.w(TAG, "Essai " + url + " : HTTP " + code + " après " + (b - a) + " ms");
                return null;
            }
            InputStream in = c.getInputStream();
            byte[] buf = new byte[1024];
            int n = in.read(buf);
            long d = SystemClock.elapsedRealtime();
            if (n <= 0) {
                Log.w(TAG, "Essai " + url + " : aucun son (réponse " + (b - a) + " ms)");
                return null;
            }
            String ct = "";
            try { ct = c.getContentType(); } catch (Exception ignored) {}
            Log.i(TAG, "Essai OK (+" + (d - t0) + " ms) " + url
                    + " : réponse " + (b - a) + " ms, 1er son " + (d - b) + " ms, " + ct);
            return url;
        } catch (Throwable e) {
            Log.w(TAG, "Essai " + url + " : échec après " + (SystemClock.elapsedRealtime() - t0)
                    + " ms : " + e.getClass().getSimpleName() + " " + e.getMessage());
            return null;
        } finally {
            if (c != null) {
                try { c.disconnect(); } catch (Exception ignored) {}
            }
        }
    }

    private void prepareCandidate(int index) {
        candidateIndex = index;
        String url = candidates.get(index);
        Log.i(TAG, "Préparation du flux " + (index + 1) + "/" + candidates.size() + " : " + url);
        releasePlayer();
        armWatchdog(session);
        try {
            // Petite réserve de départ : le son arrive plus vite.
            DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                    .setBufferDurationsMs(5000, 20000, 1000, 1500)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build();
            DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                    .setUserAgent(RadioApi.UA)
                    .setConnectTimeoutMs(5000)
                    .setReadTimeoutMs(10000);
            DefaultMediaSourceFactory sources = new DefaultMediaSourceFactory(this)
                    .setDataSourceFactory(http);
            ExoPlayer p = new ExoPlayer.Builder(this)
                    .setLoadControl(loadControl)
                    .setMediaSourceFactory(sources)
                    .build();
            player = p;
            p.addListener(listener);
            p.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(), true);
            p.setHandleAudioBecomingNoisy(true);
            p.setWakeMode(C.WAKE_MODE_NETWORK);
            p.setMediaItem(MediaItem.fromUri(Uri.parse(url)));
            p.setPlayWhenReady(true);
            p.prepare();
        } catch (Exception e) {
            if (candidateIndex + 1 < candidates.size()) {
                prepareCandidate(candidateIndex + 1);
            } else {
                cancelWatchdog();
                releasePlayer();
                error = "Flux indisponible";
                setState(STATE_ERROR);
                updateNotification();
            }
        }
    }

    private void armWatchdog(final int my) {
        cancelWatchdog();
        // Un seul plafond de 20 s pour toute la connexion, essais compris.
        // En cours de lecture (coupure), on redonne 20 s pour reprendre.
        long left;
        if (lastStartMs > 0) left = CONNECT_TIMEOUT_MS;
        else left = CONNECT_TIMEOUT_MS - (SystemClock.elapsedRealtime() - startedAt);
        if (left < 0) left = 0;
        watchdog = new Runnable() {
            @Override public void run() {
                if (my != session) return;
                if (STATE_PLAYING.equals(state) || STATE_PAUSED.equals(state)) return;
                Log.w(TAG, "Délai de 20 s dépassé, flux : " + (candidateIndex < candidates.size() ? candidates.get(candidateIndex) : "?"));
                releasePlayer();
                error = "Délai dépassé";
                setState(STATE_ERROR);
                updateNotification();
            }
        };
        main.postDelayed(watchdog, left);
    }

    private void cancelWatchdog() {
        if (watchdog != null) {
            main.removeCallbacks(watchdog);
            watchdog = null;
        }
    }

    private void pausePlayback() {
        session++;
        cancelWatchdog();
        releasePlayer();
        if (current == null) {
            stopAll();
            return;
        }
        setState(STATE_PAUSED);
        updateNotification();
    }

    private void stopAll() {
        session++;
        cancelWatchdog();
        releasePlayer();
        current = null;
        error = "";
        setState(STATE_IDLE);
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
            else stopForeground(true);
        } catch (Exception ignored) {
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(NOTIF_ID);
        stopSelf();
    }

    private void releasePlayer() {
        ExoPlayer p = player;
        player = null;
        if (p != null) {
            try {
                p.removeListener(listener);
            } catch (Exception ignored) {
            }
            try {
                p.release();
            } catch (Exception ignored) {
            }
        }
    }

    private void setState(String s) {
        state = s;
        notifyStateOnly();
    }

    private void notifyStateOnly() {
        try {
            sendBroadcast(new Intent(ACTION_STATE).setPackage(getPackageName()));
        } catch (Exception ignored) {
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Lecture radio", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Contrôles de la radio en cours de lecture");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    private void ensureForeground() {
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private void updateNotification() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && current != null) nm.notify(NOTIF_ID, buildNotification());
        } catch (Exception ignored) {
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        PendingIntent tpi = PendingIntent.getService(this, 1,
                new Intent(this, PlayerService.class).setAction(ACTION_TOGGLE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent spi = PendingIntent.getService(this, 2,
                new Intent(this, PlayerService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        boolean active = isActive();
        String sub;
        String toggleLabel;
        int toggleIcon;
        if (STATE_CONNECTING.equals(state)) {
            sub = "Connexion au flux…";
            toggleLabel = "Arrêter";
            toggleIcon = R.drawable.ic_stop;
        } else if (STATE_PLAYING.equals(state)) {
            sub = (current != null && !current.country.isEmpty()) ? "En direct · " + current.country : "En direct";
            toggleLabel = "Arrêter";
            toggleIcon = R.drawable.ic_stop;
        } else if (STATE_ERROR.equals(state)) {
            sub = "Flux indisponible. Touchez pour réessayer.";
            toggleLabel = "Réessayer";
            toggleIcon = R.drawable.ic_play;
        } else {
            sub = "En pause";
            toggleLabel = "Écouter";
            toggleIcon = R.drawable.ic_play;
        }

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL);
        else b = new Notification.Builder(this);

        b.setSmallIcon(R.drawable.ic_radio)
                .setContentTitle(current != null && !current.name.isEmpty() ? current.name : "Ondes")
                .setContentText(sub)
                .setContentIntent(pi)
                .setOngoing(active)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, toggleIcon), toggleLabel, tpi).build())
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_close), "Fermer", spi).build())
                .setStyle(new Notification.MediaStyle().setShowActionsInCompactView(0));
        return b.build();
    }

    @Override
    public void onDestroy() {
        session++;
        cancelWatchdog();
        releasePlayer();
        io.shutdownNow();
        state = STATE_IDLE;
        current = null;
        notifyStateOnly();
        super.onDestroy();
    }
}
