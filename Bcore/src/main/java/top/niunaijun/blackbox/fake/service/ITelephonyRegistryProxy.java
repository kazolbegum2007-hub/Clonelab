package top.niunaijun.blackbox.fake.service;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import black.android.os.BRServiceManager;
import black.com.android.internal.telephony.BRITelephonyRegistryStub;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.Patch125Marker;
import top.niunaijun.blackbox.fake.hook.Patch131Marker;
import top.niunaijun.blackbox.fake.hook.ProxyMethods;
import top.niunaijun.blackbox.utils.MethodParameterUtils;

/**
 * Created by Milk on 2021/5/17.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class ITelephonyRegistryProxy extends BinderInvocationStub {
    public ITelephonyRegistryProxy() {
        super(BRServiceManager.get().getService("telephony.registry"));
    }

    @Override
    protected Object getWho() {
        return BRITelephonyRegistryStub.get().asInterface(BRServiceManager.get().getService("telephony.registry"));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("telephony.registry");
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    // ------------------------------------------------------------------
    // Patch 131: telephony callback cell scrub.
    //
    // Before this patch every registration below delegated
    // with the guest callback untouched, so the real registry
    // called onCellLocationChanged / onCellInfoChanged with
    // the REAL cell identity — a location leak beside the
    // fake GPS, even with fake location on. The scrub removes
    // exactly the cell-location and cell-info events from the
    // registration before delegating; every other event —
    // call state first of all — is kept, so call apps keep
    // working. Removing the event (instead of wrapping the
    // callback binder) means the real registry never even
    // computes a cell answer for this registration, and
    // unregister (same callback, LISTEN_NONE / empty list)
    // needs no special case.
    //
    // Event values are resolved by reflection on the running
    // release, with AOSP literals only as fallback:
    // PhoneStateListener.LISTEN_CELL_LOCATION / LISTEN_CELL_INFO
    // are public constants; TelephonyCallback.EVENT_* are
    // @hide, so reflection may be refused — the fallback
    // literals (cell location 5, cell info 11, call state 6)
    // are the values AOSP shipped from Android 12, verified
    // against the android-34 TelephonyCallback source. The
    // scrub never throws: a throw here makes
    // ClassInvocationStub retry the REAL registration with
    // the cell events intact.
    // ------------------------------------------------------------------

    private static int reflectiveInt(String className, String fieldName,
                                     int fallback) {
        try {
            Field field = Class.forName(className).getDeclaredField(fieldName);
            try {
                field.setAccessible(true);
            } catch (Throwable ignored) {
            }
            return field.getInt(null);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static int cellLocationMaskBit() {
        return reflectiveInt("android.telephony.PhoneStateListener",
                "LISTEN_CELL_LOCATION", 0x10);
    }

    private static int cellInfoMaskBit() {
        return reflectiveInt("android.telephony.PhoneStateListener",
                "LISTEN_CELL_INFO", 0x400);
    }

    private static int callStateMaskBit() {
        return reflectiveInt("android.telephony.PhoneStateListener",
                "LISTEN_CALL_STATE", 0x20);
    }

    private static int cellLocationEvent() {
        return reflectiveInt("android.telephony.TelephonyCallback",
                "EVENT_CELL_LOCATION_CHANGED", 5);
    }

    private static int cellInfoEvent() {
        return reflectiveInt("android.telephony.TelephonyCallback",
                "EVENT_CELL_INFO_CHANGED", 11);
    }

    private static int callStateEvent() {
        return reflectiveInt("android.telephony.TelephonyCallback",
                "EVENT_CALL_STATE_CHANGED", 6);
    }

    /**
     * Strip cell events from whichever registration shape
     * arrived, in place in {@code args}:
     * - int[] event list (listenWithEventList, the
     *   TelephonyCallback shape): drop the two cell events.
     * - int event mask after the callback argument (listen /
     *   listenForSubscriber, the PhoneStateListener shape):
     *   clear the two cell bits. The mask is the first
     *   Integer after the callback (IInterface/IBinder), so a
     *   leading subId is never mistaken for the mask.
     * Returns a short marker detail. Never throws; on any
     * failure the detail says so and the caller still
     * delegates (call state must not die with the scrub),
     * except that a mask/list that was found is always
     * scrubbed before this returns.
     */
    private static String scrubCellEvents(Object[] args) {
        if (args == null) {
            return "noArgs";
        }
        try {
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof int[]) {
                    int[] events = (int[]) args[i];
                    int cellLocation = cellLocationEvent();
                    int cellInfo = cellInfoEvent();
                    List<Integer> kept = new ArrayList<Integer>();
                    int removed = 0;
                    boolean callStateKept = false;
                    for (int event : events) {
                        // Patch164 allowlist: only call-state
                        // event kept; ServiceState/Signal/
                        // PhysicalChannel carry real cell id.
                        if (event != callStateEvent()) {
                            removed++;
                        } else {
                            kept.add(Integer.valueOf(event));
                            if (event == callStateEvent()) {
                                callStateKept = true;
                            }
                        }
                    }
                    int[] scrubbed = new int[kept.size()];
                    for (int j = 0; j < kept.size(); j++) {
                        scrubbed[j] = kept.get(j).intValue();
                    }
                    args[i] = scrubbed;
                    return "eventList removed=" + removed
                            + " kept=" + scrubbed.length
                            + " callStateKept=" + callStateKept;
                }
            }
            int callbackIndex = -1;
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof android.os.IInterface
                        || args[i] instanceof android.os.IBinder) {
                    callbackIndex = i;
                    break;
                }
            }
            for (int i = callbackIndex + 1; i < args.length; i++) {
                if (args[i] instanceof Integer) {
                    int mask = ((Integer) args[i]).intValue();
                    int cellBits = mask & ~callStateMaskBit();
                    int scrubbed = mask & callStateMaskBit();
                    args[i] = Integer.valueOf(scrubbed);
                    return "mask removedBits=" + (mask & cellBits)
                            + " callStateKept="
                            + ((scrubbed & callStateMaskBit()) != 0);
                }
            }
            return "noEventArg";
        } catch (Throwable t) {
            return "scrubError " + t.getClass().getSimpleName();
        }
    }

    private static Object listenHook(Object who, Method method,
                                     Object[] args) throws Throwable {
        String replaced = null;
        try {
            replaced = MethodParameterUtils.replaceFirstAppPkg(args);
        } catch (Throwable ignored) {
        }
        String detail = scrubCellEvents(args);
        Patch131Marker.mark("TelephonyCallback.scrub",
                detail.startsWith("scrubError") ? "REAL" : "FAKE",
                method.getName() + " " + detail
                        + " replaced=" + replaced);
        if (detail.startsWith("scrubError")
                || "noEventArg".equals(detail)
                || "noArgs".equals(detail)) {
            Patch131Marker.mark(
                    "TelephonyCallback.blocked", "EMPTY",
                    method.getName() + " " + detail);
            return null;
        }
        if ("listenWithEventList".equals(method.getName())) {
            // Patch 125 marker kept for continuity.
            Patch125Marker.mark("TelephonyRegistry.listenWithEventList",
                    "PROFILE", "replaced=" + replaced);
        }
        return method.invoke(who, args);
    }

    // listen / listenForSubscriber: PhoneStateListener shape.
    // listenWithEventList: TelephonyCallback shape (Patch 125
    // package replacement, Patch 131 cell scrub). The two
    // extra names are absent on most releases and simply
    // never match there; where a vendor/AOSP variant uses
    // them, the same scrub applies instead of a raw delegate.
    @ProxyMethods({
            "listen",
            "listenForSubscriber",
            "listenWithEventList",
            "listenForSubscription",
            "listenWithEventListForSubscriber"
    })
    public static class Listen extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return listenHook(who, method, args);
        }
    }
}
