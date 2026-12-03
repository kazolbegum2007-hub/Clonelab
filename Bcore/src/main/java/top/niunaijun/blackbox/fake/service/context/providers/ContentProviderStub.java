package top.niunaijun.blackbox.fake.service.context.providers;

import android.database.MatrixCursor;
import android.os.Bundle;
import android.os.IInterface;

import java.lang.reflect.Method;

import black.android.content.BRAttributionSource;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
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

    public IInterface wrapper(final IInterface contentProviderProxy, final String appPkg) {
        mBase = contentProviderProxy;
        mAppPkg = appPkg;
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
        fixProviderArgs(args);
        try {
            return method.invoke(mBase, args);
        } catch (Throwable e) {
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
     * Replaces the callingPkg String (args[0], as before) and fixes
     * every AttributionSource found anywhere in args with the same
     * uid policy as before (Android 14+: host uid, below: virtual
     * uid). Best effort: on Android 10 and below there is no
     * AttributionSource at all, and if the fix itself fails the call
     * below still runs under its own fail-open catch.
     */
    private void fixProviderArgs(Object[] args) {
        if (args == null || args.length == 0) {
            return;
        }
        if (args[0] instanceof String) {
            args[0] = mAppPkg;
        }
        try {
            String attributionSourceClassName = BRAttributionSource.getRealClass().getName();
            int uid = BuildCompat.isUpsideDownCake() ? BlackBoxCore.getHostUid() : BActivityThread.getBUid();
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
