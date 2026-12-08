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

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Intent innerIntent = new Intent(this, DaemonInnerService.class);
        startService(innerIntent);
        if (BuildCompat.isOreo()) {
            showNotification();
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
