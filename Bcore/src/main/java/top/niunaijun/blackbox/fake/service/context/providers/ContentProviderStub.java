package top.niunaijun.blackbox.fake.service.context.providers;

import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.IInterface;

import java.lang.reflect.Method;

import black.android.content.BRAttributionSource;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.LiveTrace;
import top.niunaijun.blackbox.app.Patch126Profile;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.utils.compat.BuildCompat;
import top.niunaijun.blackbox.utils.compat.ContextCompat;

/**
 * Created by Milk on 4/8/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class ContentProviderStub extends ClassInvocationStub implements BContentProvider {
    public static final String TAG = "ContentProviderStub";
    private IInterface mBase;
    private String mAppPkg;

    // Patch 83: the CALLER's own virtual uid (appId), passed in by
    // IActivityManagerProxy.GetContentProvider when the provider is
    // acquired. 0 = unknown — the ContentProviderDelegate instances
    // wrapping REAL system providers keep the old policy. The value
    // is the caller process's own BActivityThread.getBUid(), i.e.
    // the same appId the provider-side hook resolves per call
    // (NativeCore.getCallingUid -> getBUidByPid), so the two sides
    // agree on the actual caller — not the process starter
    // (callingBUid, Patch 82), which identified the wrong app
    // whenever the provider process was started by someone else.
    private int mCallerBUid;

    public IInterface wrapper(final IInterface contentProviderProxy, final String appPkg) {
        return wrapper(contentProviderProxy, appPkg, 0);
    }

    public IInterface wrapper(final IInterface contentProviderProxy, final String appPkg, final int callerBUid) {
        mBase = contentProviderProxy;
        mAppPkg = appPkg;
        mCallerBUid = callerBUid;
        injectHook();
        return (IInterface) getProxyInvocation();
    }

    @Override
    protected Object getWho() {
        return mBase;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {

    }

    @Override
    protected void onBindMethod() {

    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if ("asBinder".equals(method.getName())) {
            return method.invoke(mBase, args);
        }
        // Patch 40 (Diagnostics #18 LoginActivity crash): the old code
        // only inspected args[0] for an AttributionSource, but on
        // Android 11+ IContentProvider.call() is
        // call(callingPkg, attributionSource, method, arg, extras) —
        // args[0] is the callingPkg String, the AttributionSource is
        // args[1] (same position in query/insert/update/delete/
        // bulkInsert/openFile/getType). The old else-if branch could
        // therefore never fire for any provider method, the parcelled
        // source kept the virtual uid 10001 while the Binder calling
        // uid is the host uid 10764, and system_server threw
        // SecurityException ("Calling uid: 10764 doesn't match source
        // uid: 10001") on the first Meto launch. Scan ALL args.
        // Patch 126 item 1.26: OAID and GSF provider paths.
        // The GAID hook answers the profile GAID; these
        // provider routes must not hand back the host OAID,
        // GSF id or advertising id beside it.
        Object patch126Result = interceptPatch126Provider(
                method, args);
        if (patch126Result != null) {
            return patch126Result;
        }
        fixProviderArgs(args);
        try {
            Object result = method.invoke(mBase, args);
            traceProviderCall(method.getName(), args, true);
            return result;
        } catch (Throwable e) {
            traceProviderCall(method.getName(), args, false);
            // Fail open: a provider-call failure must NEVER crash the
            // app. The old rethrow of the invocation cause is what
            // killed LoginActivity on resume (ContentProviderStub
            // line 66 in the #18 stack). DeviceConfig reads get an
            // ("no settings found") and fall back to their default,
            // so the Activity resumes. The ERROR line is the proof.
            Throwable cause = e.getCause() == null ? e : e.getCause();
            HookAudit.recordPine("ContentProviderStub." + method.getName(),
                    "ERROR", String.valueOf(cause));
            return safeDefault(method);
        }
    }

    /**
     * Patch 51: log one provider call to Live Trace — MEASUREMENT
     * ONLY (nothing faked, nothing blocked). The interception point
     * is this stub (and SystemProviderStub, which calls this same
     * helper): ContentProviderDelegate wraps EVERY provider the clone
     * acquires — update() for newly acquired holders, init() for the
     * ones already in mProviderMap, IActivityManagerProxy for
     * content providers published by the app itself — so a
     * ContentResolver query/insert/update/delete/openFile from a
     * cloned app passes through here before reaching system_server.
     * There is no lower-risk point: hooking ContentResolver itself
     * would mean a new framework hooking mechanism, and the
     * ComponentResolver rewrite is still NOT_DONE.
     *
     * Logged: operation + URI authority + path ONLY — never row
     * contents, column values, selection args or file bytes. The
     * URI is found by scanning args for the first android.net.Uri
     * (position-independent: the layout differs by Android version,
     * same lesson as fixProviderArgs above). call() carries no Uri
     * at all (IContentProvider.call has no Uri parameter), so for
     * call the method name is logged instead, with authority "?".
     * source REAL = a shared-storage authority (the phone's shared
     * store — MediaStore, downloads, external-storage documents —
     * outside the virtual redirect, so a read there is a real-phone
     * read); BY_DESIGN = any other provider (the call passes
     * through unchanged). Sampled 1/sec per (operation, authority)
     * via LiveTrace.recordSampled — the value carries the last URI
     * + folded count, and the key set is bounded (operations x
     * authorities), so the sample map cannot grow with distinct
     * paths. Settings android_id / device-name intercepts in
     * SystemProviderStub return BEFORE this point, so they are not
     * double-logged here (they already have their PROFILE
     * HookAudit lines). Never throws — a logging failure must never
     * fail the provider call.
     */
    static void traceProviderCall(String op, Object[] args, boolean ok) {
        try {
            if (op == null || args == null) {
                return;
            }
            if (!isTracedOp(op)) {
                return;
            }
            Uri uri = firstUri(args);
            String authority;
            String value;
            if (uri == null) {
                // Only call() has no Uri — log its method name.
                if (!"call".equals(op)) {
                    return;
                }
                authority = "?";
                String callMethod = firstStringAfter(args, 0);
                value = "call" + (callMethod == null ? "" : " " + callMethod);
            } else {
                authority = uri.getAuthority();
                if (authority == null) {
                    return;
                }
                String path = uri.getPath();
                value = op + " content://" + authority + (path == null ? "" : path);
                if ("call".equals(op)) {
                    String callMethod = firstStringAfter(args, 0);
                    if (callMethod != null) {
                        value += " " + callMethod;
                    }
                }
            }
            String source = isSharedStorageAuthority(authority) ? "REAL" : "BY_DESIGN";
            LiveTrace.recordSampled("ContentProvider." + op, source, value, ok, "ok",
                    "ContentProvider." + op + "|" + authority);
        } catch (Throwable ignored) {
            // Never throw out of the trace path.
        }
    }

    /** Operations worth tracing. asBinder is filtered by the caller. */
    private static boolean isTracedOp(String op) {
        return "query".equals(op) || "insert".equals(op) || "update".equals(op)
                || "delete".equals(op) || "bulkInsert".equals(op)
                || "openFile".equals(op) || "openAssetFile".equals(op)
                || "call".equals(op) || "getType".equals(op)
                || "canonicalize".equals(op) || "uncanonicalize".equals(op)
                || "refresh".equals(op);
    }

    /** First android.net.Uri anywhere in args, or null. */
    private static Uri firstUri(Object[] args) {
        for (Object arg : args) {
            if (arg instanceof Uri) {
                return (Uri) arg;
            }
        }
        return null;
    }

    /** First String past index `skip` (the callingPkg), or null. */
    private static String firstStringAfter(Object[] args, int skip) {
        for (int i = skip + 1; i < args.length; i++) {
            if (args[i] instanceof String) {
                return (String) args[i];
            }
        }
        return null;
    }

    /**
     * Authorities whose data IS the phone's shared store — a read
     * there survives uninstall and sits outside the virtual
     * redirect, so it is a real-phone read (source REAL). Anything
     * else passes through unchanged (source BY_DESIGN).
     */
    private static boolean isSharedStorageAuthority(String authority) {
        return "media".equals(authority)
                || "downloads".equals(authority)
                || "com.android.externalstorage.documents".equals(authority)
                || "com.android.providers.media.documents".equals(authority)
                || "com.android.providers.downloads.documents".equals(authority);
    }

    /**
     * Replaces the callingPkg String (args[0], as before) and fixes
     * every AttributionSource found anywhere in args.
     *
     * Patch 83 — uid policy: the uid must be the one the provider
     * process's Binder.getCallingUid() returns, because AOSP
     * AttributionSource.enforceCallingUid() (run when the source is
     * unparcelled in the provider process) throws SecurityException
     * ("Calling uid doesn't match source uid") on any mismatch.
     * For a VIRTUAL provider that value is the ACTUAL caller's
     * virtual uid: the hook resolves it per call from the calling
     * pid (NativeCore.getCallingUid -> getBUidByPid), and this stub
     * fixes the source to the caller process's own
     * BActivityThread.getBUid() (passed in through the 3-arg
     * wrapper) — the same appId on both sides. Patch 82 used the
     * provider process's callingBUid instead; that is the uid of
     * whoever STARTED the provider process, so in the normal pattern
     * (user opens vcam, then Mako) the provider saw caller 10002
     * (itself) instead of Mako 10001, and vcam's enforceCaller
     * denied the query (Diagnostics #13) even though the framework
     * check passed. When the caller uid is unknown (0 — the
     * ContentProviderDelegate instances wrapping REAL system
     * providers, whose Binder.getCallingUid() really is the host
     * uid) the old policy stays: Android 14+: host uid, below:
     * the caller's own virtual uid.
     *
     * Patch 84 — shared-storage override (Diagnostics #14/#15):
     * the policy above is NOT enough for the phone's shared store.
     * The documents query/openTypedAssetFile failed with
     * "Calling uid: 10812 doesn't match source uid: 10002" even
     * though the delegate's 2-arg wrapper should have given the
     * host uid on Android 14+ — the wrapper that produced the
     * failing stub was never pinned from code. So the uid for a
     * shared-storage authority (media / downloads / the three
     * documents providers) is forced to the host uid HERE, in the
     * stub, whatever wrapper created it. A real system provider
     * runs in the system process (no hook), so its
     * enforceCallingUid() always sees the real caller uid; the
     * source must agree. Virtual providers are not shared-storage
     * authorities, so the Patch 83 caller-BUid policy still
     * applies to them (Mako→vcam unchanged).
     * Best effort: on Android 10
     * and below there is no AttributionSource at all, and if the
     * fix itself fails the call below still runs under its own
     * fail-open catch.
     */
    private static final String[] OAID_AUTHORITIES = {
            "com.huawei.hwid.pps.apiprovider",
            "com.samsung.android.deviceidservice",
            "com.heytap.openid",
            "com.vivo.vms.IdProvider",
            "com.zui.deviceidservice",
            "com.asus.msa.SupplementaryDID",
            "com.coolpad.deviceidsupport",
            "com.bun.miitmdid",
            "com.google.android.gms.ads.identifier",
    };

    private Object interceptPatch126Provider(Method method,
            Object[] args) {
        try {
            Uri uri = firstUri(args);
            if (uri == null || uri.getAuthority() == null) {
                return null;
            }
            String authority = uri.getAuthority();
            String lower = authority.toLowerCase(
                    java.util.Locale.US);
            boolean oaid = lower.contains("oaid")
                    || lower.contains("openadvertising");
            for (String known : OAID_AUTHORITIES) {
                if (known.equalsIgnoreCase(authority)) {
                    oaid = true;
                    break;
                }
            }
            if (oaid) {
                Patch126Marker.mark("GaidPaths.blocked", "EMPTY",
                        authority + " " + method.getName());
                if ("call".equals(method.getName())) {
                    return new Bundle();
                }
                if ("query".equals(method.getName())) {
                    return new MatrixCursor(
                            new String[]{"_id", "name", "value"});
                }
                return safeDefault(method);
            }
            if ("com.google.android.gsf.gservices"
                    .equalsIgnoreCase(authority)
                    && "query".equals(method.getName())) {
                // Only the android_id row is answered, with
                // the profile GSF shape. Other gservices keys
                // are configuration and pass through.
                boolean wantsId = false;
                if (args != null) {
                    for (Object arg : args) {
                        if (arg instanceof String[]
                                && java.util.Arrays.asList(
                                        (String[]) arg)
                                        .contains("android_id")) {
                            wantsId = true;
                        }
                        if (arg instanceof Bundle) {
                            String[] selectionArgs = ((Bundle) arg)
                                    .getStringArray(
                                            "android:query-arg-sql-selection-args");
                            if (selectionArgs != null
                                    && java.util.Arrays.asList(
                                            selectionArgs)
                                            .contains("android_id")) {
                                wantsId = true;
                            }
                        }
                    }
                }
                if (uri.getPath() != null
                        && uri.getPath().contains("android_id")) {
                    wantsId = true;
                }
                if (wantsId) {
                    MatrixCursor cursor = new MatrixCursor(
                            new String[]{"name", "value"});
                    cursor.addRow(new Object[]{"android_id",
                            Patch126Profile.gsfAndroidId()});
                    Patch126Marker.mark("GaidPaths.served",
                            "PROFILE", "gsf android_id shape");
                    return cursor;
                }
            }
        } catch (Throwable e) {
            Patch126Marker.mark("GaidPaths.fallback", "REAL",
                    e.getClass().getSimpleName());
        }
        return null;
    }

    private void fixProviderArgs(Object[] args) {
        if (args == null || args.length == 0) {
            return;
        }
        if (args[0] instanceof String) {
            args[0] = mAppPkg;
        }
        try {
            String attributionSourceClassName = BRAttributionSource.getRealClass().getName();
            int uid;
            // Patch 84 — shared storage always gets the HOST uid.
            // A real system provider (the phone's MediaStore /
            // documents providers) runs in the system process, where
            // there is no Binder hook: its enforceCallingUid() sees
            // the REAL caller uid (the host uid), so the source must
            // carry the host uid or the check throws — Diagnostics
            // #14/#15: the documents query/openTypedAssetFile failed
            // with "Calling uid: 10812 doesn't match source uid:
            // 10002" because the source carried the caller's virtual
            // uid. The Uri is found the same way traceProviderCall
            // finds it (firstUri — position-independent, because the
            // arg layout differs by Android version). This is decided
            // HERE, in the stub, so it holds no matter which wrapper
            // created this stub (the delegate's 2-arg wrapper or the
            // 3-arg virtual-provider wrapper) — the wrapper that
            // produced the #14/#15 stub was never pinned from code.
            // Virtual providers (vcam, other clones) are NOT shared
            // storage authorities, so they keep the Patch 83 policy
            // below. A call with no Uri (call()) falls through to
            // the Patch 83 policy unchanged.
            Uri uri = firstUri(args);
            if (uri != null && isSharedStorageAuthority(uri.getAuthority())) {
                uid = BlackBoxCore.getHostUid();
            } else if (mCallerBUid > 0) {
                uid = mCallerBUid;
            } else if (BuildCompat.isUpsideDownCake()) {
                uid = BlackBoxCore.getHostUid();
            } else {
                uid = BActivityThread.getBUid();
            }
            for (Object arg : args) {
                if (arg != null && arg.getClass().getName().equals(attributionSourceClassName)) {
                    ContextCompat.fixAttributionSourceState(arg, uid);
                }
            }
        } catch (Throwable ignored) {
            // Best effort only; see above.
        }
    }

    /**
     * Safe default for a failed provider call. call() gets an empty
     * Bundle, query() an empty cursor with the settings columns;
     * int-returning methods get 0 (returning null there would throw
     * NullPointerException when the dynamic proxy unboxes it);
     * everything else gets null.
     */
    private static Object safeDefault(Method method) {
        String name = method.getName();
        if ("call".equals(name)) {
            return new Bundle();
        }
        if ("query".equals(name)) {
            return new MatrixCursor(new String[]{"_id", "name", "value"});
        }
        if ("update".equals(name) || "delete".equals(name) || "bulkInsert".equals(name)) {
            return 0;
        }
        return null;
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}
