package top.niunaijun.blackbox.core.system;

import android.app.Service;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.IBinder;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import top.niunaijun.blackbox.R;
import top.niunaijun.blackbox.utils.compat.BuildCompat;


/**
 * Patch 106 (P106-1): main-process keep-alive.
 *
 * Diagnostics #31: the MAIN process died 3 times ("previous session
 * ended WITHOUT clean shutdown", mains 8369 -> 12272 -> 14621,
 * ~2.5 min apart) with NO Java crash (FATAL real = 0) — system
 * kills under severe memory pressure (CloneLab TOTAL 903.6 MB;
 * 7+ other apps LMK-killed; :black pruned 6x at oom_adj 200).
 * While a guest (Mako) is foreground, main is background/cached
 * (mylog: am_app_frozen [0,10843,com.clonelab.app,from fast_freezer]),
 * so the pruner / LMK / PEM kill it first — cached processes die
 * before perceptible ones.
 *
 * The DaemonService foreground service protects only :black
 * (manifest android:process=":black", started only when
 * isServerProcess()). The main process ran NO foreground service at
 * all: the only startForeground() calls are DaemonService (:black)
 * and ProxyService (:pN); ProxyVpnService (main process) runs only
 * when the user enables the per-clone proxy VPN (Proxy: (none) in
 * #31, so it was not running). This service fills that gap: a
 * lightweight foreground service that runs in the MAIN process
 * (deliberately NO android:process attribute — the default process
 * is the main one), started at app startup, always-on while
 * CloneLab is alive, so main stays at perceptible adj (~200)
 * instead of cached (~900).
 *
 * Honest limit (see NOT_DONE.md): a foreground service is
 * probabilistic protection, not a guarantee — the pruner killed
 * :black at adj 200 six times in #31 EVEN with its foreground
 * service running. What this changes is the ORDER: cached
 * processes are killed first, and main is no longer cached.
 * It does nothing against a PEM force-stop or a user swipe-away.
 *
 * Mirrors DaemonService: same ".blackbox_core" channel (created by
 * BlackBoxCore.initNotificationManager before startup), same
 * launcher icon, title + text, ongoing. Notification id 0xDAE002:
 * deliberately different from DaemonService's 0xDAE001 and from
 * ProxyService's host-pkg hashCode, so no service cancels or
 * replaces another's notification. START_STICKY, like the daemon.
 *
 * Patch 107 (Rank 2 — mediaPlayback): the service now runs as a
 * mediaPlayback foreground service (type declared in the app
 * module's manifest — Bcore compiles against SDK 28, which
 * predates the android:foregroundServiceType attribute) and plays
 * a 1-second near-silent audio loop (res/raw/silence_loop.wav:
 * 8 kHz mono, all-zero samples, so inaudible at any volume;
 * volume is set to 0.1 as well). vivo's own doc exempts
 * "background music playback" from restriction, and the power
 * manager classifies a process as "actively playing media" only
 * when audio is actually playing — a declared type with no
 * playback behind it is just a label. No audio focus is
 * requested on purpose: taking focus would duck or pause the
 * clone's own audio (Mako is a video-call app). No wake lock is
 * acquired (the FGS itself keeps the process alive; a wake lock
 * would itself be PEM-visible power consumption). The loop is
 * best-effort: if the player cannot start, the service still
 * runs as a mediaPlayback foreground service. Honest limit (see
 * NOT_DONE.md): mediaPlayback against vivo PEM specifically is
 * UNPROVEN — the phone test decides.
 */
public class MainKeepAliveService extends Service {
    public static final String TAG = "MainKeepAliveService";
    // Fixed id, deliberately NOT DaemonService's 0xDAE001 and NOT
    // BlackBoxCore.getHostPkg().hashCode() (ProxyService's id): a
    // shared id would let the services cancel / replace each
    // other's notification. A fixed constant distinct from both can
    // never collide with either by construction.
    private static final int NOTIFY_ID = 0xDAE002;

    // Patch 107 (Rank 2): the near-silent audio loop player. Null
    // when the loop never started (best-effort — the service runs
    // without it). Created once, restarted on a later
    // onStartCommand only if it stopped; released in onDestroy.
    private MediaPlayer audioLoopPlayer;

    // Patch 114 (item 3): true when startForeground() failed in
    // onCreate. The service then stopSelf()s and must not start
    // the audio loop or retry the notification in onStartCommand:
    // a service started via startForegroundService() that never
    // calls startForeground() gets the whole process killed by
    // the system (ForegroundServiceDidNotStartInTime) once the
    // grace window expires — stopping ourselves first is the
    // fail-open exit. Pre-Oreo there is no foreground contract,
    // so this stays false and the service runs as before.
    private boolean foregroundFailed;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        // Patch 114 (item 3): startForeground() FIRST thing in
        // onCreate, not deferred to onStartCommand. The channel
        // already exists (BlackBoxCore.initNotificationManager in
        // doAttachBaseContext, before App.onCreate starts this
        // service), so nothing this call needs is missing here.
        // On failure stopSelf() at once (see foregroundFailed):
        // lingering as a background service after a
        // startForegroundService() start risks the system killing
        // the main process for missing the foreground deadline,
        // which is strictly worse than no keep-alive this launch.
        // The next app launch / START_STICKY restart retries.
        if (BuildCompat.isOreo()) {
            try {
                showNotification();
            } catch (Throwable t) {
                foregroundFailed = true;
                Log.e(TAG, "MainKeepAliveService: startForeground failed in onCreate; stopping self", t);
                stopSelf();
            }
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (foregroundFailed) {
            // Already stopping (onCreate). Do not start the audio
            // loop — background media with no foreground service
            // is exactly the PEM-visible activity Patch 107
            // avoids — and do not retry the notification on a
            // service that is on its way out. START_STICKY is
            // preserved as the return value; the explicit
            // stopSelf() wins over stickiness (sticky only
            // recreates a service the SYSTEM killed).
            stopSelf();
            return START_STICKY;
        }
        if (BuildCompat.isOreo()) {
            try {
                // Idempotent re-assert (same NOTIFY_ID): covers a
                // START_STICKY restart path where onStartCommand
                // is the first callback the system delivers.
                showNotification();
            } catch (Throwable t) {
                Log.e(TAG, "MainKeepAliveService: startForeground failed; stopping self", t);
                foregroundFailed = true;
                stopSelf();
                return START_STICKY;
            }
        }
        // Patch 107: start (or restart) the silent audio loop
        // after the foreground notification is up. Never throws.
        startAudioLoop();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        // Patch 107: stop the audio loop with the service. A leaked
        // looping player would keep the process's audio session
        // alive after the service is gone.
        try {
            if (audioLoopPlayer != null) {
                try {
                    audioLoopPlayer.stop();
                } catch (Throwable ignored) {
                    // stop() throws when the player never started;
                    // release() below is still required.
                }
                audioLoopPlayer.release();
            }
        } catch (Throwable ignored) {
        }
        audioLoopPlayer = null;
        super.onDestroy();
    }

    /**
     * Patch 107 (Rank 2): start the 1-second silent audio loop.
     * Idempotent: a later onStartCommand (START_STICKY restart)
     * only restarts a stopped player, never creates a second one.
     * The asset (res/raw/silence_loop.wav) is 1 s of digital
     * silence — all-zero samples at 8 kHz mono — so it is
     * inaudible at any volume; the volume is set to 0.1 as well.
     * AudioAttributes are USAGE_MEDIA / CONTENT_TYPE_MUSIC (API
     * 21+, minSdk 21). No audio focus is requested: taking focus
     * would duck or pause the clone's own audio. Never throws: a
     * failed start only logs, and the service keeps running as a
     * mediaPlayback foreground service without the loop.
     */
    private void startAudioLoop() {
        if (audioLoopPlayer != null) {
            try {
                if (!audioLoopPlayer.isPlaying()) {
                    audioLoopPlayer.start();
                }
            } catch (Throwable t) {
                Log.e(TAG, "MainKeepAliveService: audio loop restart failed", t);
            }
            return;
        }
        MediaPlayer player = null;
        try {
            AssetFileDescriptor fd = getResources().openRawResourceFd(R.raw.silence_loop);
            if (fd == null) {
                Log.e(TAG, "MainKeepAliveService: silence_loop raw resource not found; audio loop disabled");
                return;
            }
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            player.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getDeclaredLength());
            try {
                fd.close();
            } catch (Throwable ignored) {
            }
            player.setLooping(true);
            player.setVolume(0.1f, 0.1f);
            player.prepare();
            player.start();
            audioLoopPlayer = player;
            Log.i(TAG, "Patch107 mediaPlayback audio loop started (1 s silent loop, volume 0.1, no audio focus)");
        } catch (Throwable t) {
            // Best-effort only: the service keeps running as a
            // mediaPlayback foreground service without the loop.
            Log.e(TAG, "MainKeepAliveService: audio loop failed to start; continuing without it", t);
            if (player != null) {
                try {
                    player.release();
                } catch (Throwable ignored) {
                }
            }
            audioLoopPlayer = null;
        }
    }

    private void showNotification() {
        // Channel "<pkg>.blackbox_core" is already created by
        // BlackBoxCore.initNotificationManager() (doAttachBaseContext,
        // runs before App.onCreate starts this service), so it is not
        // re-created here. A foreground notification MUST carry a
        // small icon, title and text: without them startForeground()
        // throws "Bad notification for startForeground" on
        // targetSdk > 22. Icon is Bcore's own launcher drawable;
        // no new resource is added. The text says "(main process)"
        // so the user can tell this notification apart from the
        // daemon's identical-looking one.
        NotificationCompat.Builder builder = new NotificationCompat.Builder(getApplicationContext(), getPackageName() + ".blackbox_core")
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("CloneLab")
                .setContentText("Running in background (main process)")
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_MAX);
        startForeground(NOTIFY_ID, builder.build());
    }
}
