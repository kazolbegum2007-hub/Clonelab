package top.niunaijun.blackbox.fake.service.context;

import java.lang.reflect.Method;

import black.android.content.BRIContentServiceStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.hook.ProxyMethods;

import java.util.ArrayList;

/**
 * Created by Milk on 4/6/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class ContentServiceStub extends BinderInvocationStub {

    public ContentServiceStub() {
        super(BRServiceManager.get().getService("content"));
    }

    @Override
    protected Object getWho() {
        return BRIContentServiceStub.get().asInterface(BRServiceManager.get().getService("content"));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("content");
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("registerContentObserver")
    public static class RegisterContentObserver extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }

    // Patch 126 item 1.4: sync state answers empty, so host
    // account names in current syncs and the host sync
    // adapter roster never reach the guest. A guest account
    // sync is not shown either, that limit is in the
    // delivery note.
    @ProxyMethods({"getCurrentSyncs", "getCurrentSyncsAsUser",
            "getPeriodicSyncs"})
    public static class EmptySyncList extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) {
            Patch126Marker.mark("Sync.empty", "EMPTY",
                    method.getName());
            return new ArrayList<Object>();
        }
    }

    @ProxyMethods({"getSyncAdapterTypes",
            "getSyncAdapterTypesAsUser"})
    public static class EmptySyncAdapters extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) {
            Patch126Marker.mark("Sync.empty", "EMPTY",
                    method.getName());
            Class<?> type = method.getReturnType();
            if (type != null && type.isArray()) {
                return java.lang.reflect.Array.newInstance(
                        type.getComponentType(), 0);
            }
            return new ArrayList<Object>();
        }
    }

    @ProxyMethods({"getSyncStatus", "getSyncStatusAsUser"})
    public static class NullSyncStatus extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) {
            Patch126Marker.mark("Sync.empty", "EMPTY",
                    method.getName());
            return null;
        }
    }

    @ProxyMethods({"isSyncActive", "isSyncActiveAsUser",
            "getSyncAutomatically", "getSyncAutomaticallyAsUser"})
    public static class FalseSyncState extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) {
            Patch126Marker.mark("Sync.empty", "FAKE",
                    method.getName() + " false");
            return Boolean.FALSE;
        }
    }

    @ProxyMethod("getMasterSyncAutomatically")
    public static class MasterSync extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) {
            Patch126Marker.mark("Sync.served", "FAKE",
                    "master sync true");
            return Boolean.TRUE;
        }
    }

    @ProxyMethod("notifyChange")
    public static class NotifyChange extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }
}
