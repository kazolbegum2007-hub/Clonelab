package top.niunaijun.blackbox.fake.service;

import android.os.IInterface;
import android.os.storage.StorageVolume;

import java.lang.reflect.Method;

import black.android.os.BRServiceManager;
import black.android.os.mount.BRIMountServiceStub;
import black.android.os.storage.BRIStorageManagerStub;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.BuildCompat;

/**
 * Created by Milk on 4/10/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class IStorageManagerProxy extends BinderInvocationStub {

    public static final String TAG = "IStorageManagerProxy";

    public IStorageManagerProxy() {
        super(BRServiceManager.get().getService("mount"));
    }

    @Override
    protected Object getWho() {
        IInterface mount;
        if (BuildCompat.isOreo()) {
            mount = BRIStorageManagerStub.get().asInterface(BRServiceManager.get().getService("mount"));
        } else {
            mount = BRIMountServiceStub.get().asInterface(BRServiceManager.get().getService("mount"));
        }
        return mount;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("mount");
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("getVolumeList")
    public static class GetVolumeList extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 163 step 2c: synthetic volumes only.
            // Real volumes (path/uuid/description) are never
            // merged in; failure answers empty, not real.
            StorageVolume[] proxied = queryProxiedVolumeList(who, method, args);
            return proxied == null
                    ? new StorageVolume[0] : proxied;
        }

        private StorageVolume[] queryProxiedVolumeList(Object who, Method method, Object[] args) throws Throwable {
            if (args == null) {
                StorageVolume[] volumeList = BlackBoxCore.getBStorageManager().getVolumeList(BActivityThread.getBUid(), null, 0, BActivityThread.getUserId());
                if (volumeList == null) {
                    return new StorageVolume[0];
                }
                return volumeList;
            }
            try {
                int uid = (int) args[0];
                String packageName = (String) args[1];
                int flags = (int) args[2];
                StorageVolume[] volumeList = BlackBoxCore.getBStorageManager().getVolumeList(uid, packageName, flags, BActivityThread.getUserId());
                if (volumeList == null) {
                    return new StorageVolume[0];
                }
                return volumeList;
            } catch (Throwable t) {
                return new StorageVolume[0];
            }
        }

    }

    // Patch220Fix4: profile quota, was fail-closed 0.
    @ProxyMethod("getCacheQuotaBytes")
    public static class GetCacheQuotaBytes220 extends MethodHook {
        @Override
        protected Object hook(Object who, Method method,
                Object[] args) throws Throwable {
            long quota220 = top.niunaijun.blackbox.app
                    .Patch126Profile.storageTotalBytes() / 50L;
            top.niunaijun.blackbox.fake.hook.Patch126Marker.mark(
                    "Patch220Fix4.CacheQuota", "PROFILE",
                    "quota=" + quota220);
            return quota220;
        }
    }

    @ProxyMethod("mkdirs")
    public static class mkdirs extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 165: was fake-success (returned 0, created
            // nothing), so callers proceeded and failed later
            // with a confusing ENOENT on write. Create the
            // IOCore-redirected path (never the raw host path:
            // redirectPath sinks out-of-scope paths to the
            // absent sink, whose parent does not exist, so
            // mkdirs there must not materialise it) and return
            // a real errno: 0 on success, ENOENT otherwise.
            try {
                if (args == null || args.length == 0
                        || !(args[0] instanceof String)) {
                    return 2; // ENOENT
                }
                String redirected = top.niunaijun.blackbox.core
                        .IOCore.get().redirectPath((String) args[0]);
                if (redirected == null
                        || redirected.contains(
                                ".patch137-absent")) {
                    return 2; // ENOENT: out of scope / absent
                }
                java.io.File dir = new java.io.File(redirected);
                if (dir.isDirectory()) {
                    return 0;
                }
                dir.mkdirs();
                return dir.isDirectory() ? 0 : 2;
            } catch (Throwable ignored) {
                return 2; // ENOENT
            }
        }
    }
}
