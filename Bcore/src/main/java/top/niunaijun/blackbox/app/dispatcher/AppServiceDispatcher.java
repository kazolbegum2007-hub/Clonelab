package top.niunaijun.blackbox.app.dispatcher;

import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.IBinder;
import android.util.Log;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.entity.ServiceRecord;
import top.niunaijun.blackbox.entity.UnbindRecord;
import top.niunaijun.blackbox.proxy.record.ProxyServiceRecord;

import static android.app.Service.START_NOT_STICKY;


/**
 * Created by Milk on 4/1/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class AppServiceDispatcher {
    public static final String TAG = "AppServiceDispatcher";

    private static final AppServiceDispatcher sServiceDispatcher = new AppServiceDispatcher();

    private Map<Intent.FilterComparison, ServiceRecord> mService = new HashMap<>();

    public static AppServiceDispatcher get() {
        return sServiceDispatcher;
    }

    private final Handler mHandler = BlackBoxCore.get().getHandler();

    // Patch 99 (c): set once, when the WebView LibraryProcessType
    // collision below has been logged, so the warning is not spammed
    // on every renderer-service bind (the collision is a per-process
    // fact — the Chromium static is set once per process).
    private static volatile boolean sLibraryProcessTypeCollisionLogged;

    public IBinder onBind(Intent proxyIntent) {
        ProxyServiceRecord serviceRecord = ProxyServiceRecord.create(proxyIntent);
        Intent intent = serviceRecord.mServiceIntent;
        ServiceInfo serviceInfo = serviceRecord.mServiceInfo;

        if (intent == null || serviceInfo == null)
            return null;

//        Log.d(TAG, "onBind: " + component.toString());

        // Patch 98 (O1): getOrCreateService used to run outside the
        // try below — a service-creation failure threw the same
        // "Unable to start service" FATAL family. Now it logs and
        // returns null, like a failed bind.
        Service service = null;
        try {
            service = getOrCreateService(serviceRecord);
        } catch (Throwable e) {
            e.printStackTrace();
        }
        if (service == null)
            return null;
        intent.setExtrasClassLoader(service.getClassLoader());

        ServiceRecord record = findRecord(intent);
        record.incrementAndGetBindCount(intent);
        if (record.hasBinder(intent)) {
            if (record.isRebind()) {
                service.onRebind(intent);
                record.setRebind(false);
            }
            return record.getBinder(intent);
        }

        // Patch 101 (onBind collision, second layer): if this stub
        // process already initialised the WebView provider as a
        // browser (LibraryProcessType 3) — e.g. the step-1 UA read
        // ran here before the Patch 101 gate, or the guest
        // Application initialised WebView in this process — the
        // child-service onBind below throws "Trying to change the
        // LibraryProcessType from 3 to 4" and returns null (P99
        // guard). Try to unset the static first (best effort):
        // Chromium's LibraryLoader keeps the type in a static int
        // (sLibraryProcessType, PROCESS_UNSPECIFIED = 0); setting it
        // back to 0 lets onBind's setter put 4 in. The class name
        // cannot be obfuscated (native code looks it up by name),
        // but the private field name can differ per WebView build,
        // so a miss only logs and onBind proceeds exactly as
        // before (P99 guard). Bounded downside: the alternative to
        // this attempt is a guaranteed null binder; a reset that
        // lands can only turn a certain failure into a working
        // binder (phone proof: F1 bind lines + onServiceConnected
        // + a rendered page). It runs only for WebView child
        // services, never for other services.
        if (isWebViewChildService(service)) {
            resetLibraryProcessType(service);
        }

        try {
            IBinder iBinder = service.onBind(intent);
            record.addBinder(intent, iBinder);
            return iBinder;
        } catch (IllegalStateException e) {
            // Patch 99 (c): WebView 158's ChildProcessService.onBind
            // calls Chromium's LibraryLoader.setLibraryProcessType()
            // (obfuscated WV.j71.h) with PROCESS_WEBVIEW_CHILD (4),
            // but this stub process already set PROCESS_WEBVIEW (3)
            // when the WebView provider initialised here as a virtual
            // app (mylog #3, file A:16688, 22:31:37.620, pid 4780:
            // "Trying to change the LibraryProcessType from 3 to 4",
            // via ProxyService.onBind:30 <- this method:79). On stock
            // Android the provider init and the child service live in
            // two OS processes, so the static is set once per process;
            // BlackBox hosts BOTH in one stub process (:p1 here), so
            // the second set throws. The transition is set by
            // Chromium-internal code BlackBox cannot intercept or
            // pre-set (LibraryLoader/LibraryProcessType live inside
            // the provider APK, obfuscated per version, and there is
            // no BlackBox API for it), the child-service binder is
            // created inside that same onBind AFTER the setter, so it
            // cannot be fabricated here, and retrying onBind is
            // useless — the setter throws BEFORE assigning, the static
            // stays 3, a second call throws again. So the owned guard
            // is this one: recognise the collision, log it once with
            // the from->to values and the service class (instead of a
            // bare stack trace on every bind), and return null exactly
            // as the generic catch below did before. The bind failing
            // is unchanged behaviour; what changes is that the cause
            // is now named in the log instead of looking like an
            // unknown crash.
            if (isLibraryProcessTypeCollision(e)) {
                if (!sLibraryProcessTypeCollisionLogged) {
                    sLibraryProcessTypeCollisionLogged = true;
                    Log.w(TAG, "onBind: LibraryProcessType collision for "
                            + service.getClass().getName() + " — "
                            + e.getMessage() + " (WebView provider init "
                            + "and its child service share this stub "
                            + "process; Chromium's setter is internal and "
                            + "cannot be pre-set from here, and the "
                            + "child-service binder cannot be fabricated — "
                            + "the bind returns null, as before)");
                }
            } else {
                e.printStackTrace();
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return null;
    }

    /**
     * Patch 99 (c): true when the throwable is Chromium's
     * LibraryLoader "Trying to change the LibraryProcessType from X
     * to Y" — the BlackBox stub-process collision above — as opposed
     * to any other IllegalStateException from a service's onBind.
     */
    private static boolean isLibraryProcessTypeCollision(Throwable e) {
        String msg = e.getMessage();
        return msg != null
                && msg.startsWith("Trying to change the LibraryProcessType");
    }

    /**
     * Patch 101: true when the service just created in this stub
     * process is a WebView renderer (child) service — the only
     * services whose onBind calls LibraryLoader
     * .setLibraryProcessType(PROCESS_WEBVIEW_CHILD).
     */
    private static boolean isWebViewChildService(Service service) {
        if (service == null) {
            return false;
        }
        String name = service.getClass().getName();
        return name != null
                && name.startsWith("org.chromium.content.app.SandboxedProcessService");
    }

    /**
     * Patch 101 (best effort, never throws): reset Chromium's
     * LibraryLoader static process-type to PROCESS_UNSPECIFIED (0)
     * so the child-service onBind can set PROCESS_WEBVIEW_CHILD
     * (4). No-op (logged) when the type is already unset. When the
     * class or field is absent on this WebView build, logs once
     * and returns — onBind then proceeds exactly as before, and
     * the P99 guard still names the collision if it throws.
     * Runs on the stub-process thread that called onBind; the
     * field is a static int on a provider class loaded in this
     * process, so no cross-process effect.
     */
    private static void resetLibraryProcessType(Service service) {
        try {
            Class<?> loaderClass = Class.forName(
                    "org.chromium.base.library_loader.LibraryLoader",
                    true, service.getClass().getClassLoader());
            Field field = loaderClass.getDeclaredField("sLibraryProcessType");
            field.setAccessible(true);
            int current = field.getInt(null);
            if (current == 0) {
                Log.d(TAG, "Patch101: LibraryProcessType already unset (0) before "
                        + service.getClass().getName() + ".onBind — child-service setter can run");
            } else {
                field.setInt(null, 0);
                Log.w(TAG, "Patch101: reset LibraryLoader.sLibraryProcessType "
                        + current + " -> 0 (PROCESS_UNSPECIFIED) before "
                        + service.getClass().getName()
                        + ".onBind — if onBind now returns a binder, the collision is cleared");
            }
        } catch (Throwable e) {
            Log.w(TAG, "Patch101: could not reset LibraryProcessType (class/field absent on this WebView build?)"
                    + " — onBind proceeds; P99 guard still applies: " + e);
        }
    }

    public int onStartCommand(Intent proxyIntent, int flags, int startId) {
        // Patch 98: START_STICKY restart after a :pN kill re-delivers a
        // null intent. Never let it reach create() — log and take the
        // existing no-service path. (create() is also null-safe now;
        // this is the explicit guard at the crash site.)
        if (proxyIntent == null) {
            Log.w(TAG, "onStartCommand: null intent (sticky restart after kill), ignoring");
            return START_NOT_STICKY;
        }
        ProxyServiceRecord stubRecord = ProxyServiceRecord.create(proxyIntent);
        if (stubRecord.mServiceIntent == null || stubRecord.mServiceInfo == null) {
            return START_NOT_STICKY;
        }

//        Log.d(TAG, "onStartCommand: " + component.toString());
        // Patch 98 (O1): getOrCreateService used to run outside the
        // try below — a service-creation failure threw the same
        // "Unable to start service" FATAL family. It now runs inside
        // the try, so a failure logs and returns START_NOT_STICKY.
        try {
            Service service = getOrCreateService(stubRecord);
            if (service == null)
                return START_NOT_STICKY;
            stubRecord.mServiceIntent.setExtrasClassLoader(service.getClassLoader());
            ServiceRecord record = findRecord(stubRecord.mServiceIntent);
            record.setStartId(stubRecord.mStartId);
            int i = service.onStartCommand(stubRecord.mServiceIntent, flags, stubRecord.mStartId);
            BlackBoxCore.getBActivityManager().onStartCommand(proxyIntent, stubRecord.mUserId);
            return i;
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return START_NOT_STICKY;
    }

    public void onDestroy() {
        if (mService.size() > 0) {
            for (ServiceRecord record : mService.values()) {
                try {
                    record.getService().onDestroy();
                } catch (Throwable e) {
                    e.printStackTrace();
                }
            }
        }
        mService.clear();
//        Log.d(TAG, "onDestroy: ");
    }

    public void onConfigurationChanged(Configuration newConfig) {
        if (mService.size() > 0) {
            for (ServiceRecord record : mService.values()) {
                try {
                    record.getService().onConfigurationChanged(newConfig);
                } catch (Throwable e) {
                    e.printStackTrace();
                }
            }
        }
//        Log.d(TAG, "onConfigurationChanged");
    }

    public void onLowMemory() {
        if (mService.size() > 0) {
            for (ServiceRecord record : mService.values()) {
                try {
                    record.getService().onLowMemory();
                } catch (Throwable e) {
                    e.printStackTrace();
                }
            }
        }
//        Log.d(TAG, "onLowMemory");
    }

    public void onTrimMemory(int level) {
        if (mService.size() > 0) {
            for (ServiceRecord record : mService.values()) {
                try {
                    record.getService().onTrimMemory(level);
                } catch (Throwable e) {
                    e.printStackTrace();
                }
            }
        }
        // Log.d(TAG, "onTrimMemory");
    }

    public boolean onUnbind(Intent proxyIntent) {
        ProxyServiceRecord stubRecord = ProxyServiceRecord.create(proxyIntent);
        if (stubRecord.mServiceIntent == null || stubRecord.mServiceInfo == null) {
            return false;
        }
        Intent intent = stubRecord.mServiceIntent;

        try {
            UnbindRecord unbindRecord = BlackBoxCore.getBActivityManager().onServiceUnbind(proxyIntent, BActivityThread.getUserId());
            if (unbindRecord == null)
                return false;

            Service service = getOrCreateService(stubRecord);
            if (service == null)
                return false;

            stubRecord.mServiceIntent.setExtrasClassLoader(service.getClassLoader());

            ServiceRecord record = findRecord(intent);

            boolean destroy = unbindRecord.getStartId() == 0;
            if (destroy || record.decreaseConnectionCount(intent)) {
                boolean b = service.onUnbind(intent);
                if (destroy) {
                    service.onDestroy();
                    BlackBoxCore.getBActivityManager().onServiceDestroy(proxyIntent, BActivityThread.getUserId());
                    mService.remove(new Intent.FilterComparison(intent));
                }
                record.setRebind(true);
//                Log.d(TAG, "onUnbind：" + stubRecord.mServiceIntent.getComponent().toString());
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
        return false;
    }

    public IBinder peekService(Intent intent) {
        // Patch 98: null intent means "no service" — a null
        // FilterComparison would NPE inside findRecord's map lookup.
        if (intent == null) return null;
        ServiceRecord record = findRecord(intent);
        if (record == null) {
            return null;
        }
        return record.getBinder(intent);
    }

    public void stopService(Intent intent) {
        if (intent == null)
            return;
        ServiceRecord record = findRecord(intent);
        if (record == null)
            return;
        if (record.getService() != null) {
            boolean destroy = record.getStartId() > 0;
            try {
                if (destroy) {
                    mHandler.post(() -> record.getService().onDestroy());
                    BlackBoxCore.getBActivityManager().onServiceDestroy(intent, BActivityThread.getUserId());
                    mService.remove(new Intent.FilterComparison(intent));
                }
            } catch (Throwable e) {
                e.printStackTrace();
            }
        }
    }

    private ServiceRecord findRecord(Intent intent) {
        return mService.get(new Intent.FilterComparison(intent));
    }

    private Service getOrCreateService(ProxyServiceRecord proxyServiceRecord) {
        Intent intent = proxyServiceRecord.mServiceIntent;
        ServiceInfo serviceInfo = proxyServiceRecord.mServiceInfo;
        IBinder token = proxyServiceRecord.mToken;

        ServiceRecord record = findRecord(intent);
        if (record != null && record.getService() != null) {
            return record.getService();
        }
        Service service = BActivityThread.currentActivityThread().createService(serviceInfo, token);
        if (service == null)
            return null;
        record = new ServiceRecord();
        record.setService(service);
        mService.put(new Intent.FilterComparison(intent), record);
        return service;
    }
}
