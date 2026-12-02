package top.niunaijun.blackbox.fake.service;

import android.os.IBinder;
import android.telephony.TelephonyManager;

import java.lang.reflect.Method;
import java.util.ArrayList;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;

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
    public static final String TAG = "ISubProxy";

    public ISubProxy() {
        super(BRServiceManager.get().getService("isub"));
    }

    @Override
    protected Object getWho() {
        try {
            IBinder binder = BRServiceManager.get().getService("isub");
            Class<?> stub = Class.forName("com.android.internal.telephony.ISub$Stub");
            Method asInterface = stub.getMethod("asInterface", IBinder.class);
            Object who = asInterface.invoke(null, binder);
            if (who == null) {
                // Patch 21 (Audit 7 S4-D6/S2-D-09): log only — a null
                // getWho() silently disables the whole proxy.
                Slog.e(TAG, "getWho() returned null, ISubProxy disabled");
            }
            return who;
        } catch (Throwable e) {
            Slog.e(TAG, "getWho() failed, ISubProxy disabled", e);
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
            // S2-D-08: a real device reports its SIM capacity (1–2)
            // even with no SIM, so 0 would itself be a giveaway.
            // 1 is a hardware capacity, not an identifier.
            return 1;
        }
    }

    // Patch 21: SubscriptionManager.getSubscriptionId(int slotIndex)
    // (public API since API 34, replacing deprecated
    // getSubscriptionIds) routes here. A clone has no subscription,
    // so -1 (INVALID_SUBSCRIPTION_ID). Name verified against the
    // Android API reference / AOSP ISub; a wrong name simply never
    // matches and cannot crash, same caveat as Patch 19.
    @ProxyMethod("getSubscriptionId")
    public static class GetSubscriptionId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return -1;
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

    // Patch 19 (Audit 7 S2-D-05): the methods below returned the
    // phone's REAL subscription list / mapping / state through the
    // public SubscriptionManager API. A clone reports no subscriptions
    // at all (a Wi-Fi-only device), so the real carrier, MCC/MNC,
    // country, ICCID and number never leak here either.
    @ProxyMethod("getAvailableSubscriptionInfoList")
    public static class GetAvailableSubscriptionInfoList extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return new ArrayList<>();
        }
    }

    @ProxyMethod("getActiveSubscriptionInfoForIccId")
    public static class GetActiveSubscriptionInfoForIccId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return null;
        }
    }

    @ProxyMethod("getSlotIndex")
    public static class GetSlotIndex extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return -1;
        }
    }

    // NOTE: getSubId returns int[] (one sub id per slot), not int, so
    // it answers with an empty array like getActiveSubIdList above —
    // returning -1 here would throw at the call site.
    @ProxyMethod("getSubId")
    public static class GetSubId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return new int[0];
        }
    }

    @ProxyMethod("getPhoneId")
    public static class GetPhoneId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return -1;
        }
    }

    @ProxyMethod("isActiveSubId")
    public static class IsActiveSubId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return false;
        }
    }

    @ProxyMethod("getSimStateForSubscriber")
    public static class GetSimStateForSubscriber extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return TelephonyManager.SIM_STATE_ABSENT;
        }
    }

    @ProxyMethod("getActiveDataSubscriptionId")
    public static class GetActiveDataSubscriptionId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return -1;
        }
    }

    @ProxyMethod("getOpportunisticSubscriptions")
    public static class GetOpportunisticSubscriptions extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return new ArrayList<>();
        }
    }

    // Per-user default variants (Audit 7: these bypass the -1 fakes
    // above on versions where they exist). A name that does not exist
    // on the device's ISub simply never matches, so these are inert
    // on older versions.
    @ProxyMethod("getDefaultSubIdAsUser")
    public static class GetDefaultSubIdAsUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return -1;
        }
    }

    @ProxyMethod("getDefaultDataSubIdAsUser")
    public static class GetDefaultDataSubIdAsUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return -1;
        }
    }

    @ProxyMethod("getDefaultSmsSubIdAsUser")
    public static class GetDefaultSmsSubIdAsUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return -1;
        }
    }

    @ProxyMethod("getDefaultVoiceSubIdAsUser")
    public static class GetDefaultVoiceSubIdAsUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return -1;
        }
    }
}
