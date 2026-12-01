package top.niunaijun.blackbox.fake.service.context.providers;

import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.IInterface;

import java.lang.reflect.Method;

import black.android.content.BRAttributionSource;
import top.niunaijun.blackbox.BlackBoxCore;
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
        if (args != null && args.length > 0) {
            Object arg = args[0];
            if (arg instanceof String) {
                args[0] = BlackBoxCore.getHostPkg();
            } else if (arg.getClass().getName().equals(BRAttributionSource.getRealClass().getName())) {
                ContextCompat.fixAttributionSourceState(arg, BlackBoxCore.getHostUid());
            }
        }
        return method.invoke(mBase, args);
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
        String androidId = VirtualUserSettings.getAndroidId();
        if (androidId == null || androidId.isEmpty() || args == null) {
            return null;
        }
        if ("call".equals(method.getName())) {
            for (int i = 0; i + 1 < args.length; i++) {
                if ("GET_secure".equals(args[i]) && "android_id".equals(args[i + 1])) {
                    // SettingsProvider.call answers GET_* with a Bundle whose
                    // "value" entry holds the setting.
                    Bundle result = new Bundle();
                    result.putString("value", androidId);
                    return result;
                }
            }
            return null;
        }
        if ("query".equals(method.getName())) {
            boolean isSettings = false;
            boolean wantsAndroidId = false;
            for (Object arg : args) {
                if (arg instanceof Uri) {
                    if ("settings".equals(((Uri) arg).getAuthority())) {
                        isSettings = true;
                    }
                }
                if (arg instanceof String[]) {
                    for (String value : (String[]) arg) {
                        if ("android_id".equals(value)) {
                            wantsAndroidId = true;
                        }
                    }
                }
                if (arg instanceof Bundle) {
                    String[] selectionArgs = ((Bundle) arg).getStringArray(
                            "android:query-arg-sql-selection-args");
                    if (selectionArgs != null) {
                        for (String value : selectionArgs) {
                            if ("android_id".equals(value)) {
                                wantsAndroidId = true;
                            }
                        }
                    }
                }
            }
            if (isSettings && wantsAndroidId) {
                MatrixCursor cursor = new MatrixCursor(
                        new String[]{"_id", "name", "value"});
                cursor.addRow(new Object[]{0, "android_id", androidId});
                return cursor;
            }
        }
        return null;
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
        String deviceName = VirtualUserSettings.effectiveDeviceName(
                VirtualUserSettings.getDeviceName());
        if (args == null) {
            return null;
        }
        if ("call".equals(method.getName())) {
            for (int i = 0; i + 1 < args.length; i++) {
                if ("GET_global".equals(args[i]) && "device_name".equals(args[i + 1])) {
                    Bundle result = new Bundle();
                    result.putString("value", deviceName);
                    return result;
                }
            }
            return null;
        }
        if ("query".equals(method.getName())) {
            boolean isSettings = false;
            boolean wantsDeviceName = false;
            for (Object arg : args) {
                if (arg instanceof Uri) {
                    if ("settings".equals(((Uri) arg).getAuthority())) {
                        isSettings = true;
                    }
                }
                if (arg instanceof String[]) {
                    for (String value : (String[]) arg) {
                        if ("device_name".equals(value)) {
                            wantsDeviceName = true;
                        }
                    }
                }
                if (arg instanceof Bundle) {
                    String[] selectionArgs = ((Bundle) arg).getStringArray(
                            "android:query-arg-sql-selection-args");
                    if (selectionArgs != null) {
                        for (String value : selectionArgs) {
                            if ("device_name".equals(value)) {
                                wantsDeviceName = true;
                            }
                        }
                    }
                }
            }
            if (isSettings && wantsDeviceName) {
                MatrixCursor cursor = new MatrixCursor(
                        new String[]{"_id", "name", "value"});
                cursor.addRow(new Object[]{0, "device_name", deviceName});
                return cursor;
            }
        }
        return null;
    }
}
