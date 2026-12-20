package top.niunaijun.blackbox.fake.service;

import android.annotation.TargetApi;
import android.content.Context;
import android.os.Build;

import java.lang.reflect.Method;

import black.android.app.usage.BRIStorageStatsManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.Patch126Profile;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.Patch126IdentityHook;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.utils.MethodParameterUtils;

/**
 * Created by BlackBox on 2022/3/3.
 */
@TargetApi(Build.VERSION_CODES.O)
public class IStorageStatsManagerProxy extends BinderInvocationStub {

    public IStorageStatsManagerProxy() {
        super(BRServiceManager.get().getService(Context.STORAGE_STATS_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIStorageStatsManagerStub.get().asInterface(BRServiceManager.get().getService(Context.STORAGE_STATS_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.STORAGE_STATS_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        MethodParameterUtils.replaceFirstAppPkg(args);
        // Patch 126 item 1.18: totals agree with the StatFs
        // profile, package stats answer the profile shape.
        String name = method.getName();
        try {
            if (VirtualUserSettings.isProfileLoaded()) {
                if ("getTotalBytes".equals(name)) {
                    Patch126Marker.mark("StorageStats.served",
                            "PROFILE", "binder total bytes");
                    return Long.valueOf(
                            Patch126Profile.storageTotalBytes());
                }
                if ("getFreeBytes".equals(name)) {
                    Patch126Marker.mark("StorageStats.served",
                            "PROFILE", "binder free bytes");
                    return Long.valueOf(
                            Patch126Profile.storageFreeBytes());
                }
                if (name.startsWith("queryStats")) {
                    Object stats =
                            Patch126IdentityHook.emptyStorageStats();
                    if (stats != null) {
                        Patch126Marker.mark("StorageStats.served",
                                "FAKE", "binder " + name);
                        return stats;
                    }
                }
            }
        } catch (Throwable e) {
            Patch126Marker.mark("StorageStats.fallback", "REAL",
                    name + " " + e.getClass().getSimpleName());
        }
        return super.invoke(proxy, method, args);
    }
}
