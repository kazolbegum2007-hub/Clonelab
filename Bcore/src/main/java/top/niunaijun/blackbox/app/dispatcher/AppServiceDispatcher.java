package top.niunaijun.blackbox.app.dispatcher;

import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.IBinder;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.concurrent.ConcurrentHashMap;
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

    // AuditFix THR-05: main/Binder concurrent access.
    private Map<Intent.FilterComparison, ServiceRecord> mService = new ConcurrentHashMap<>();

    public static AppServiceDispatcher get() {
        return sServiceDispatcher;
    }

    private final Handler mHandler = BlackBoxCore.get().getHandler();

    // Patch 99 (c): set once, when the WebView LibraryProcessType
    // collision below has been logged, so the warning is not spammed
    // on every renderer-service bind (the collision is a per-process
    // fact — the Chromium static is set once per process).
    private static volatile boolean sLibraryProcessTypeCollisionLogged;

    // Patch 103 (P103-2): WebView renderer-service bind probe — same
    // values as BPackageManagerService's RENDERER_POOL_SIZE /
    // RENDERER_SERVICE_PREFIX / WEBVIEW_PACKAGE (duplicated here:
    // those are private there, and this dispatcher must not reach
    // into :black-side internals). sRendererResolverStateLogged is
    // the one-shot guard: the 40-call probe runs once per stub
    // process, on the first renderer bind.
    private static final String RENDERER_SERVICE_PREFIX =
            "org.chromium.content.app.SandboxedProcessService";
    private static final String WEBVIEW_PACKAGE = "com.google.android.webview";
    private static final int RENDERER_POOL_SIZE = 40;
    private static volatile boolean sRendererResolverStateLogged;

    public IBinder onBind(Intent proxyIntent) {
        ProxyServiceRecord serviceRecord = ProxyServiceRecord.create(proxyIntent);
        Intent intent = serviceRecord.mServiceIntent;
        ServiceInfo serviceInfo = serviceRecord.mServiceInfo;

        // Patch 103 re-audit (minor): compute the renderer name BEFORE
        // the null check below — serviceInfo comes from the
        // "_B_|_service_info_" intent extra and can be missing while
        // the intent still names a SandboxedProcessServiceN. A bind
        // that fails resolution must still leave its outcome line, so
        // the "exactly one outcome line per renderer bind" claim holds
        // on every exit. rendererServiceName() is null-safe for both
        // arguments (serviceInfo first, intent component as fallback).
        String rendererServiceName = rendererServiceName(serviceInfo, intent);
        boolean isRendererBind = rendererServiceName != null;
        if (intent == null || serviceInfo == null) {
            if (isRendererBind) {
                logRendererBindOutcome(rendererServiceName, false, null);
            }
            return null;
        }

        // Patch 103 (P103-2): the guest-side "Patch102 BindService"
        // line (IActivityManagerProxy.logRendererResolverStateOnce)
        // fired 0 times in Diagnostics #24/#25/#26 although binds
        // DO reach this stub (old E/cr_ChildProcessConn bind failure
        // = 0; the stub starts, onBind runs, then CNFE) — the bind
        // path bypasses the IActivityManager.bindService proxy hook
        // it lives in, so the probe moves here, onto the real bind
        // path. The guest hook stays (it may still fire on paths
        // that DO go through the proxy); this line keeps the SAME
        // prefix so the two stay comparable in one grep. The check
        // must run BEFORE the service is created — serviceInfo.name
        // (resolved) or the intent component names the renderer
        // service either way — so the line fires even when
        // instantiation then fails (CNFE): that is the whole point,
        // the line proves the bind reached the stub.
        if (isRendererBind) {
            logRendererResolverStateOnce();
        }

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
        if (service == null) {
            if (isRendererBind) {
                logRendererBindOutcome(rendererServiceName, false, null);
            }
            return null;
        }
        intent.setExtrasClassLoader(service.getClassLoader());

        ServiceRecord record = findRecord(intent);
        record.incrementAndGetBindCount(intent);
        if (record.hasBinder(intent)) {
            if (record.isRebind()) {
                service.onRebind(intent);
                record.setRebind(false);
            }
            IBinder existingBinder = record.getBinder(intent);
            if (isRendererBind) {
                logRendererBindOutcome(rendererServiceName, true, existingBinder);
            }
            return existingBinder;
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
            if (isRendererBind) {
                logRendererBindOutcome(rendererServiceName, true, iBinder);
            }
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
        // Patch 103 (P103-2): both catch paths above fall through
        // here — service was created but onBind returned no binder
        // (collision or other throw). One outcome line, same as the
        // success exits, so every renderer bind ends with exactly
        // one outcome line.
        if (isRendererBind) {
            logRendererBindOutcome(rendererServiceName, true, null);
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
     * Patch 103 (P103-2): the renderer service name for this bind,
     * or null when it is not a WebView renderer bind. Checks
     * serviceInfo.name first (the resolved name — same shape as
     * isWebViewChildService above, but usable BEFORE the service is
     * created) and falls back to the intent component (same shape as
     * IActivityManagerProxy.isWebViewRendererService). One helper
     * returns the matched name so the probe and the outcome log
     * can never disagree about which service this bind is.
     */
    private static String rendererServiceName(ServiceInfo serviceInfo, Intent intent) {
        if (serviceInfo != null && serviceInfo.name != null
                && serviceInfo.name.startsWith(RENDERER_SERVICE_PREFIX)) {
            return serviceInfo.name;
        }
        if (intent != null && intent.getComponent() != null) {
            String className = intent.getComponent().getClassName();
            if (className != null && className.startsWith(RENDERER_SERVICE_PREFIX)) {
                return className;
            }
        }
        return null;
    }

    /**
     * Patch 103 (P103-2): query the :black resolver once per stub
     * process for the whole SandboxedProcessService 0..39 pool and
     * log the result with the SAME prefix as the guest-side
     * IActivityManagerProxy line, so a mylog grep stays comparable.
     * Runs on the binder thread that called onBind — no lock is held
     * here (mService is a plain HashMap, no lock) — and the 40
     * getServiceInfo calls are one-shot per process. Fully
     * exception-guarded: a probe failure must never break the bind
     * (getServiceInfo itself only printStackTraces on
     * RemoteException; a dead :black binder would NPE inside it,
     * which this catch swallows).
     */
    private static void logRendererResolverStateOnce() {
        if (sRendererResolverStateLogged) {
            return;
        }
        sRendererResolverStateLogged = true;
        try {
            int userId = BActivityThread.getUserId();
            int present = 0;
            StringBuilder missing = new StringBuilder();
            for (int i = 0; i < RENDERER_POOL_SIZE; i++) {
                boolean has = BlackBoxCore.getBPackageManager().getServiceInfo(
                        new ComponentName(WEBVIEW_PACKAGE,
                                RENDERER_SERVICE_PREFIX + i),
                        0, userId) != null;
                if (has) {
                    present++;
                } else {
                    if (missing.length() > 0) {
                        missing.append(",");
                    }
                    missing.append(i);
                }
            }
            String stateMsg = "Patch102 BindService: renderer resolver state: "
                    + present + "/" + RENDERER_POOL_SIZE
                    + " (missing=" + (missing.length() == 0 ? "none" : missing.toString()) + ")";
            Log.d(TAG, stateMsg);
            // Patch 104 (P104-2): same line to the AppLogger diary,
            // so it survives in the Diagnostics export.
            appendDiaryLine(stateMsg);
        } catch (Throwable ignored) {
            // Diagnostic only — the bind proceeds exactly as before.
        }
    }

    /**
     * Patch 103 (P103-2): one line per renderer bind, on the same
     * prefix, naming the outcome — was the service created, and did
     * onBind return a binder. Called at every onBind exit for
     * renderer binds only, so exactly one outcome line fires per
     * renderer bind. Cannot throw (plain string concat + Log.d +
     * a never-throwing diary append).
     */
    private static void logRendererBindOutcome(String serviceName, boolean created, IBinder binder) {
        String outcomeMsg = "Patch102 BindService: renderer bind " + serviceName
                + " created=" + created
                + " binder=" + (binder == null ? "null" : "non-null");
        Log.d(TAG, outcomeMsg);
        // Patch 104 (P104-2): same line to the AppLogger diary, so
        // it survives in the Diagnostics export. appendDiaryLine
        // never throws, so the exactly-one-outcome-line-per-bind
        // guarantee still holds on every exit.
        appendDiaryLine(outcomeMsg);
    }

    /**
     * Patch 104 (P104-2): append one line to the AppLogger diary
     * (filesDir/diagnostics/clonelab-diagnostics.log) — the file the
     * Diagnostics export reads. Bcore cannot import
     * com.clonelab.app.util.AppLogger (the app module depends on
     * Bcore, not vice versa), so this writes the file directly,
     * exactly like BPackageManagerService.writeWebViewRendererStateFile
     * (P103-3a): FileOutputStream in append mode, open/write/close
     * per line, so the line is on disk the moment the call returns.
     * Best effort — never throws.
     */
    private static void appendDiaryLine(String line) {
        try {
            Context ctx = BlackBoxCore.getContext();
            if (ctx == null || ctx.getFilesDir() == null) {
                return;
            }
            File dir = new File(ctx.getFilesDir(), "diagnostics");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File diary = new File(dir, "clonelab-diagnostics.log");
            try (FileOutputStream stream = new FileOutputStream(diary, true)) {
                stream.write((line + "\n").getBytes("UTF-8"));
            }
        } catch (Throwable ignored) {
            // Diagnostics only — never break the bind.
        }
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
        // Patch 105 (P105-1): the renderer class rewrite — see
        // rewriteRendererServiceForInstantiation below. The intent /
        // record key is untouched (the outcome log still names the
        // requested service), only the class createService loads.
        ServiceInfo instantiateInfo = rewriteRendererServiceForInstantiation(serviceInfo);
        Service service = BActivityThread.currentActivityThread().createService(instantiateInfo, token);
        if (service == null)
            return null;
        record = new ServiceRecord();
        record.setService(service);
        mService.put(new Intent.FilterComparison(intent), record);
        return service;
    }

    /**
     * Patch 105 (P105-1): force ALL Chromium renderer binds to
     * SandboxedProcessService0 — the only renderer class present in
     * the WebView base.apk on this phone.
     *
     * <p>Proof (Diagnostics #29, 2026-12-09): Service12 CNFE
     * 22:19:05.500 and Service13 CNFE 22:19:14.723, both with a
     * DexPathList holding ONLY base.apk; Service12/13 are NOT in
     * it. Service0 IS in base.apk — created=true proven in #28
     * phase (a), Task/Credit opened via Service0. Chromium does NOT
     * fall back to Service0 after a CNFE — it spins forever. Mako in
     * :p3 lands on slot 3 (services 12-15), so Service0 is never
     * attempted without this rewrite.</p>
     *
     * <p>Why Service0 is a valid stand-in: all 40
     * SandboxedProcessServiceN classes are identical entry points
     * (same ChildProcessService, same binder protocol) — only the
     * manifest-declared process differs, and that comes from
     * serviceInfo.processName, which this rewrite NEVER touches
     * (stub-process placement is unchanged). P103's trichrome dex
     * injection is left exactly as is (harmless fail-open — its
     * premise, a trichrome library APK on the host, is false on
     * this phone); this rewrite does not depend on it.</p>
     *
     * <p>Shape: the original ServiceInfo is never mutated — a copy
     * (ServiceInfo copy ctor) carries the rewritten name, so the
     * caller's record, the resolver probe and the outcome log all
     * still see the requested name. Non-renderer services and
     * Service0 itself pass through untouched (index 0 and any
     * non-numeric / out-of-pool suffix return the original).
     * The rewrite is logged (Log + diary) so the next audit can
     * see "requested N, instantiated 0" on one grep.</p>
     */
    private static ServiceInfo rewriteRendererServiceForInstantiation(ServiceInfo serviceInfo) {
        if (serviceInfo == null || serviceInfo.name == null) {
            return serviceInfo;
        }
        String name = serviceInfo.name;
        if (!name.startsWith(RENDERER_SERVICE_PREFIX)) {
            return serviceInfo;
        }
        int index;
        try {
            index = Integer.parseInt(name.substring(RENDERER_SERVICE_PREFIX.length()));
        } catch (Throwable t) {
            return serviceInfo;
        }
        if (index <= 0 || index >= RENDERER_POOL_SIZE) {
            return serviceInfo;
        }
        ServiceInfo rewritten = new ServiceInfo(serviceInfo);
        rewritten.name = RENDERER_SERVICE_PREFIX + "0";
        String rewriteMsg = "Patch105 renderer bind " + name + " -> " + rewritten.name;
        Log.d(TAG, rewriteMsg);
        // Same diary helper as the P104-2 lines — never throws.
        appendDiaryLine(rewriteMsg);
        return rewritten;
    }
}
