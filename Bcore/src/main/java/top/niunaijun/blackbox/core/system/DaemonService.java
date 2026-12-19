package top.niunaijun.blackbox.core.system;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import top.niunaijun.blackbox.R;
import top.niunaijun.blackbox.utils.compat.BuildCompat;


/**
 * Created by Milk on 3/2/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class DaemonService extends Service {
    public static final String TAG = "DaemonService";
    // Fixed id, deliberately NOT BlackBoxCore.getHostPkg().hashCode():
    // ProxyService.showNotification() uses that hashCode as its own
    // foreground id, so sharing it would let the two services cancel /
    // replace each other's notification. A fixed constant can never
    // collide with it by construction of this file's id choice.
    private static final int NOTIFY_ID = 0xDAE001;

    // Patch 114 (item 3): true when startForeground() failed in
    // onCreate; the service stopSelf()s and onStartCommand must
    // not retry the notification or start the inner service on
    // its way out. A startForegroundService() start that never
    // reaches startForeground() gets :black killed by the system
    // at the foreground deadline — stopping ourselves first is
    // the fail-open exit; BlackWatchdog / the AMS START_STICKY
    // path retry the daemon on their own schedules.
    private boolean foregroundFailed;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        // Patch 114 (item 3): startForeground() FIRST thing in
        // onCreate, not deferred to onStartCommand (the old code
        // also left showNotification() unguarded there, so a
        // throw crashed :black). The channel already exists:
        // BlackBoxCore.doAttachBaseContext calls
        // initNotificationManager() before starting this service.
        if (BuildCompat.isOreo()) {
            try {
                showNotification();
            } catch (Throwable t) {
                foregroundFailed = true;
                Log.e(TAG, "DaemonService: startForeground failed in onCreate; stopping self", t);
                stopSelf();
            }
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (foregroundFailed) {
            // Already stopping (onCreate). START_STICKY is
            // preserved as the return value; the explicit
            // stopSelf() wins over stickiness (sticky only
            // recreates a service the SYSTEM killed).
            stopSelf();
            return START_STICKY;
        }
        try {
            Intent innerIntent = new Intent(this, DaemonInnerService.class);
            startService(innerIntent);
        } catch (Throwable t) {
            // The inner service only starts and stops itself
            // (Patch 95); its failure must not take the daemon
            // (or its foreground notification) down with it.
            Log.e(TAG, "DaemonService: DaemonInnerService start failed", t);
        }
        if (BuildCompat.isOreo()) {
            try {
                // Idempotent re-assert (same NOTIFY_ID), as in
                // MainKeepAliveService.
                showNotification();
            } catch (Throwable t) {
                Log.e(TAG, "DaemonService: startForeground failed; stopping self", t);
                foregroundFailed = true;
                stopSelf();
            }
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        Log.d(TAG, "onDestroy");
    }

    private void showNotification() {
        // Channel "<pkg>.blackbox_core" is already created by
        // BlackBoxCore.initNotificationManager() (doAttachBaseContext,
        // runs before the daemon is started), so it is not
        // re-created here. A foreground notification MUST carry a
        // small icon, title and text: without them startForeground()
        // throws "Bad notification for startForeground" on
        // targetSdk > 22. Icon is Bcore's own launcher drawable;
        // no new resource is added.
        NotificationCompat.Builder builder = new NotificationCompat.Builder(getApplicationContext(), getPackageName() + ".blackbox_core")
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("CloneLab")
                .setContentText("Running in background")
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_MAX);
        startForeground(NOTIFY_ID, builder.build());
    }

    public static class DaemonInnerService extends Service {
        @Override
        public void onCreate() {
            Log.i(TAG, "DaemonInnerService -> onCreate");
            super.onCreate();
        }

        @Override
        public int onStartCommand(Intent intent, int flags, int startId) {
            Log.i(TAG, "DaemonInnerService -> onStartCommand");
            // Patch 95: the old hide trick (nm.cancel(NOTIFY_ID)) is
            // removed. It cancelled the daemon's own foreground
            // notification, which defeats the foreground service.
            // The inner service is kept only because it is declared
            // in AndroidManifest.xml; it now just starts and stops.
            stopSelf();
            return super.onStartCommand(intent, flags, startId);
        }

        @Override
        public IBinder onBind(Intent intent) {
            return null;
        }

        @Override
        public void onDestroy() {
            Log.i(TAG, "DaemonInnerService -> onDestroy");
            super.onDestroy();
        }
    }
}
