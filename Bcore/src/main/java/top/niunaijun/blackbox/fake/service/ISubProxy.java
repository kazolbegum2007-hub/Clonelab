package top.niunaijun.blackbox.fake.service;

import android.os.IBinder;

import java.lang.reflect.Method;
import java.util.ArrayList;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;

/**
 * SubscriptionManager (Patch 17): the "isub" service. The clone
 * reports no subscriptions at all, so the phone's real carrier,
 * MCC/MNC, country, number and ICCID never leak through
 * SubscriptionManager. Empty / null / -1 / 0 are all normal answers
 * (a Wi-Fi-only device), so apps handle them.
 *
 * The Stub is reached by plain reflection: the ISub AIDL mirror
 * exists in android-mirror, but no BR accessor for it is used
 * anywhere in this codebase, so there is no generated name to rely
 * on. The real class name (com.android.internal.telephony.ISub$Stub)
 * is stable across Android versions.
 */
public class ISubProxy extends BinderInvocationStub {

    public ISubProxy() {
        super(BRServiceManager.get().getService("isub"));
    }

    @Override
    protected Object getWho() {
        try {
            IBinder binder = BRServiceManager.get().getService("isub");
            Class<?> stub = Class.forName("com.android.internal.telephony.ISub$Stub");
            Method asInterface = stub.getMethod("asInterface", IBinder.class);
            return asInterface.invoke(null, binder);
        } catch (Throwable e) {
            return null;
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("isub");
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("getActiveSubscriptionInfoList")
    public static class GetActiveSubscriptionInfoList extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return new ArrayList<>();
        }
    }

    @ProxyMethod("getAllSubInfoList")
    public static class GetAllSubInfoList extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return new ArrayList<>();
        }
    }

    @ProxyMethod("getAccessibleSubscriptionInfoList")
    public static class GetAccessibleSubscriptionInfoList extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return new ArrayList<>();
        }
    }

    @ProxyMethod("getActiveSubscriptionInfo")
    public static class GetActiveSubscriptionInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return null;
        }
    }

    @ProxyMethod("getActiveSubscriptionInfoForSimSlotIndex")
    public static class GetActiveSubscriptionInfoForSimSlotIndex extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return null;
        }
    }

    @ProxyMethod("getActiveSubIdList")
    public static class GetActiveSubIdList extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return new int[0];
        }
    }

    @ProxyMethod("getActiveSubInfoCount")
    public static class GetActiveSubInfoCount extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }

    @ProxyMethod("getActiveSubInfoCountMax")
    public static class GetActiveSubInfoCountMax extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }

    @ProxyMethod("getDefaultSubId")
    public static class GetDefaultSubId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return -1;
        }
    }

    @ProxyMethod("getDefaultDataSubId")
    public static class GetDefaultDataSubId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return -1;
        }
    }

    @ProxyMethod("getDefaultSmsSubId")
    public static class GetDefaultSmsSubId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return -1;
        }
    }

    @ProxyMethod("getDefaultVoiceSubId")
    public static class GetDefaultVoiceSubId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return -1;
        }
    }
}
