package top.niunaijun.blackbox.core.system;

import android.app.Service;
import android.content.Intent;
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
 */
public class MainKeepAliveService extends Service {
    public static final String TAG = "MainKeepAliveService";
    // Fixed id, deliberately NOT DaemonService's 0xDAE001 and NOT
    // BlackBoxCore.getHostPkg().hashCode() (ProxyService's id): a
    // shared id would let the services cancel / replace each
    // other's notification. A fixed constant distinct from both can
    // never collide with either by construction.
    private static final int NOTIFY_ID = 0xDAE002;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (BuildCompat.isOreo()) {
            try {
                showNotification();
            } catch (Throwable t) {
                // Never crash the main process over a notification:
                // without startForeground() this is a plain background
                // service (no keep-alive benefit), but the app lives.
                Log.e(TAG, "MainKeepAliveService: startForeground failed", t);
            }
        }
        return START_STICKY;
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
