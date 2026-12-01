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
     */
    private Object interceptAndroidId(Method method, Object[] args) {
        String androidId = VirtualUserSettings.getAndroidId();
        if (androidId == null || androidId.isEmpty() || args == null) {
            return null;
        }
        if ("call".equals(method.getName()) && args.length >= 3
                && "GET_secure".equals(args[1]) && "android_id".equals(args[2])) {
            // SettingsProvider.call answers GET_* with a Bundle whose
            // "value" entry holds the setting.
            Bundle result = new Bundle();
            result.putString("value", androidId);
            return result;
        }
        if ("query".equals(method.getName())) {
            for (Object arg : args) {
                if (arg instanceof Uri) {
                    Uri uri = (Uri) arg;
                    if (!"settings".equals(uri.getAuthority())) {
                        return null;
                    }
                }
                if (arg instanceof String[]) {
                    for (String value : (String[]) arg) {
                        if ("android_id".equals(value)) {
                            MatrixCursor cursor = new MatrixCursor(
                                    new String[]{"_id", "name", "value"});
                            cursor.addRow(new Object[]{0, "android_id", androidId});
                            return cursor;
                        }
                    }
                }
            }
        }
        return null;
    }
}
