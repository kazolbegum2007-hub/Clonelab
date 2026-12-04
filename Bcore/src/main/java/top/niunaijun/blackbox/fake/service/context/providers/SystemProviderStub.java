package top.niunaijun.blackbox.fake.service.context.providers;

import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.IInterface;

import java.lang.reflect.Method;

import black.android.content.BRAttributionSource;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.utils.compat.ContextCompat;

/**
 * Created by Milk on 4/8/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class SystemProviderStub extends ClassInvocationStub implements BContentProvider {
    private IInterface mBase;

    @Override
    public IInterface wrapper(IInterface contentProviderProxy, String appPkg) {
        mBase = contentProviderProxy;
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
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if ("asBinder".equals(method.getName())) {
            return method.invoke(mBase, args);
        }
        // Per-user Android ID (Patch 6): when the current virtual user
        // has a custom Android ID in its profile, answer settings reads
        // for it with that value instead of the phone's real one. No
        // custom value set means the real Android ID, as before.
        // Settings.Secure reads arrive either as call("GET_secure",
        // "android_id") or as a query on content://settings/secure.
        Object androidIdResult = interceptAndroidId(method, args);
        if (androidIdResult != null) {
            return androidIdResult;
        }
        // Device name (Patch 17): Settings.Global.DEVICE_NAME is
        // usually the phone model ("iQOO I2302T"), so it is always
        // answered with the profile name, or the neutral "Android"
        // when none is set — never the phone's real name.
        Object deviceNameResult = interceptDeviceName(method, args);
        if (deviceNameResult != null) {
            return deviceNameResult;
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
        // Runs after the intercepts above, so android_id / device
        // name answers are untouched (they return before this point).
        fixProviderArgs(args);
        try {
            Object result = method.invoke(mBase, args);
            // Patch 51: log the provider call (measurement only —
            // see ContentProviderStub.traceProviderCall). Settings
            // android_id / device-name intercepts above return before
            // this point, so they are not double-logged here.
            ContentProviderStub.traceProviderCall(method.getName(), args, true);
            return result;
        } catch (Throwable e) {
            ContentProviderStub.traceProviderCall(method.getName(), args, false);
            // Fail open: a provider-call failure must NEVER crash the
            // app (this invoke is the inner frame of the #18 stack:
            // SystemProviderStub.java:86). DeviceConfig reads get an
            // empty Bundle ("no settings found") and fall back to
            // their default, so the Activity resumes. The ERROR line
            // is the proof.
            Throwable cause = e.getCause() == null ? e : e.getCause();
            HookAudit.recordPine("SystemProviderStub." + method.getName(),
                    "ERROR", String.valueOf(cause));
            return safeDefault(method);
        }
    }

    /**
     * Replaces the callingPkg String (args[0], host pkg as before)
     * and fixes every AttributionSource found anywhere in args.
     * Uid policy unchanged from before: always the host uid.
     * Best effort: on Android 10 and below there is no
     * AttributionSource at all, and if the fix itself fails the call
     * below still runs under its own fail-open catch.
     */
    private static void fixProviderArgs(Object[] args) {
        if (args == null || args.length == 0) {
            return;
        }
        if (args[0] instanceof String) {
            args[0] = BlackBoxCore.getHostPkg();
        }
        try {
            String attributionSourceClassName = BRAttributionSource.getRealClass().getName();
            for (Object arg : args) {
                if (arg != null && arg.getClass().getName().equals(attributionSourceClassName)) {
                    ContextCompat.fixAttributionSourceState(arg, BlackBoxCore.getHostUid());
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

    /**
     * Returns a faked Android ID result when the call reads
     * Settings.Secure.ANDROID_ID and this user has a custom one,
     * otherwise null (forward to the real provider as before).
     *
     * The argument layout differs by Android version, so nothing here
     * assumes a fixed position: up to Android 10,
     * call(callingPkg, method, arg, extras); from Android 11,
     * call(callingPkg, attributionSource, method, arg, extras).
     * The old code checked args[1]/args[2], which on Android 11+ is
     * the AttributionSource and the method name — so the intercept
     * never fired and every clone got the phone's real Android ID.
     * The same holds for query(), whose selection args moved into a
     * Bundle ("android:query-arg-sql-selection-args") from Android 11.
     */
    private Object interceptAndroidId(Method method, Object[] args) {
        if (args == null) {
            return null;
        }
        // First find out whether this call even asks for android_id;
        // only then is a record written. (The old code returned
        // early when no profile value was set, before looking at
        // the call — so a genuine android_id read with no profile
        // value would never have been recorded as PASSTHROUGH.)
        boolean wantsAndroidId = wantsSetting(method, args,
                "GET_secure", "android_id");
        if (!wantsAndroidId) {
            return null;
        }
        // Patch 21 (S1-D1): always answer from the holder — the
        // stored value when set, otherwise the per-user derived
        // Android ID. A read with no stored value used to pass
        // through to the real Android ID; that leak is closed.
        String androidId = VirtualUserSettings.effectiveAndroidId();
        HookAudit.recordPine("Settings.Secure.android_id", "PROFILE", preview(androidId));
        if ("call".equals(method.getName())) {
            // SettingsProvider.call answers GET_* with a Bundle whose
            // "value" entry holds the setting.
            Bundle result = new Bundle();
            result.putString("value", androidId);
            return result;
        }
        MatrixCursor cursor = new MatrixCursor(
                new String[]{"_id", "name", "value"});
        cursor.addRow(new Object[]{0, "android_id", androidId});
        return cursor;
    }

    /**
     * Returns a faked device-name result when the call reads
     * Settings.Global.DEVICE_NAME, otherwise null. Unlike the
     * Android ID intercept, this one always answers: the value is
     * the profile name when set, else the neutral "Android" — the
     * phone's real name is never reported. Same position-independent
     * argument scan as interceptAndroidId: call() is
     * ("GET_global", "device_name") and query() carries
     * "device_name" in its selection args.
     */
    private Object interceptDeviceName(Method method, Object[] args) {
        if (args == null) {
            return null;
        }
        // As above, only a genuine DEVICE_NAME read is recorded.
        // This one never passes through: the value is always the
        // profile name, or the neutral "Android" when none is set.
        boolean wantsDeviceName = wantsSetting(method, args,
                "GET_global", "device_name");
        if (!wantsDeviceName) {
            return null;
        }
        String deviceName = VirtualUserSettings.effectiveDeviceName(
                VirtualUserSettings.getDeviceName());
        HookAudit.recordPine("Settings.Global.DEVICE_NAME", "PROFILE", preview(deviceName));
        if ("call".equals(method.getName())) {
            Bundle result = new Bundle();
            result.putString("value", deviceName);
            return result;
        }
        MatrixCursor cursor = new MatrixCursor(
                new String[]{"_id", "name", "value"});
        cursor.addRow(new Object[]{0, "device_name", deviceName});
        return cursor;
    }

    /**
     * Whether this call/query reads the given setting, with the
     * same position-independent argument scan the intercepts used
     * before: call() is (GET_*, name); query() carries the name in
     * its selection args and the "settings" authority. Other
     * methods never read a setting.
     */
    private static boolean wantsSetting(Method method, Object[] args,
                                        String getMethod, String name) {
        if ("call".equals(method.getName())) {
            for (int i = 0; i + 1 < args.length; i++) {
                if (getMethod.equals(args[i]) && name.equals(args[i + 1])) {
                    return true;
                }
            }
            return false;
        }
        if ("query".equals(method.getName())) {
            boolean isSettings = false;
            boolean wantsName = false;
            for (Object arg : args) {
                if (arg instanceof Uri) {
                    if ("settings".equals(((Uri) arg).getAuthority())) {
                        isSettings = true;
                    }
                }
                if (arg instanceof String[]) {
                    for (String value : (String[]) arg) {
                        if (name.equals(value)) {
                            wantsName = true;
                        }
                    }
                }
                if (arg instanceof Bundle) {
                    String[] selectionArgs = ((Bundle) arg).getStringArray(
                            "android:query-arg-sql-selection-args");
                    if (selectionArgs != null) {
                        for (String value : selectionArgs) {
                            if (name.equals(value)) {
                                wantsName = true;
                            }
                        }
                    }
                }
            }
            return isSettings && wantsName;
        }
        return false;
    }

    private static String preview(String value) {
        if (value == null) {
            return "-";
        }
        return value.length() > 48 ? value.substring(0, 48) : value;
    }
}
