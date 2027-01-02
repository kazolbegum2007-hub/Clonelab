package top.niunaijun.blackbox.fake.hook;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import top.niunaijun.blackbox.app.HookAudit;
import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Patch 125 item B: narrow telephony getter scrub.
 *
 * Objects delivered through callbacks bypass the binder proxy
 * scrub, so the identity getters on the delivered objects are
 * answered from the profile here: ServiceState operator alpha,
 * numeric and roaming plus a fake toString summary, CellIdentity
 * MCC, MNC and operator alpha, TelephonyDisplayInfo network
 * types matching the synchronous fake, ApnSetting generic APN,
 * profile operator numeric and empty credentials, and
 * PreciseDataConnectionState getApnSetting when that hidden
 * class exists.
 *
 * Deliberately NOT touched: call state, signal strength, cell
 * subclass ids such as LAC, CID, PCI and TAC, and the
 * synchronous cell gate. Those stay exactly as before.
 *
 * Every hook is installed on its own: an absent class, an
 * absent method or a final method is skipped with a marker and
 * never takes the other hooks down. Hidden and post SDK 28
 * classes are reached by reflection only. Identity getters are
 * fail closed: a failure inside a hook answers the empty or
 * profile value and never throws to the guest.
 */
public final class Patch125TelephonyGetterHook {
    private static final String TAG = "Patch125TelephonyGetter";
    private static volatile boolean sInstalled;

    private Patch125TelephonyGetterHook() {
    }

    private interface Value {
        Object get() throws Throwable;
    }

    public static synchronized void install() {
        if (sInstalled) {
            return;
        }
        sInstalled = true;
        installServiceState();
        installCellIdentity();
        installDisplayInfo();
        installApnSetting();
        installPreciseData();
    }

    private static String alpha() {
        String name = VirtualUserSettings.operatorAlphaName();
        return name == null ? "" : name;
    }

    private static String operatorCode() {
        String code = VirtualUserSettings.effectiveOperatorCode();
        return code == null ? "" : code;
    }

    private static String mccString() {
        String code = operatorCode();
        return code.length() >= 3 ? code.substring(0, 3) : "";
    }

    private static String mncString() {
        String code = operatorCode();
        return code.length() > 3 ? code.substring(3) : "";
    }

    private static int mccInt() {
        try {
            String mcc = mccString();
            return mcc.isEmpty() ? Integer.MAX_VALUE
                    : Integer.parseInt(mcc);
        } catch (Throwable ignored) {
            return Integer.MAX_VALUE;
        }
    }

    private static int mncInt() {
        try {
            String mnc = mncString();
            return mnc.isEmpty() ? Integer.MAX_VALUE
                    : Integer.parseInt(mnc);
        } catch (Throwable ignored) {
            return Integer.MAX_VALUE;
        }
    }

    private static void installServiceState() {
        String cls = "android.telephony.ServiceState";
        hook(cls, "getOperatorAlphaLong", new Value() {
            @Override public Object get() { return alpha(); }
        }, "");
        hook(cls, "getOperatorAlphaShort", new Value() {
            @Override public Object get() { return alpha(); }
        }, "");
        hook(cls, "getOperatorNumeric", new Value() {
            @Override public Object get() { return operatorCode(); }
        }, "");
        hook(cls, "getRoaming", new Value() {
            @Override public Object get() { return Boolean.FALSE; }
        }, Boolean.FALSE);
        hook(cls, "getVoiceRoaming", new Value() {
            @Override public Object get() { return Boolean.FALSE; }
        }, Boolean.FALSE);
        hook(cls, "getDataRoaming", new Value() {
            @Override public Object get() { return Boolean.FALSE; }
        }, Boolean.FALSE);
        hook(cls, "toString", new Value() {
            @Override public Object get() {
                return "ServiceState{mVoiceRegState=0(IN_SERVICE), "
                        + "mDataRegState=0(IN_SERVICE), "
                        + "mOperatorAlphaLong=" + alpha()
                        + ", mOperatorAlphaShort=" + alpha()
                        + ", mOperatorNumeric=" + operatorCode()
                        + ", mRoaming=false}";
            }
        }, "ServiceState{}");
    }

    private static void installCellIdentity() {
        String cls = "android.telephony.CellIdentity";
        hook(cls, "getMccString", new Value() {
            @Override public Object get() { return mccString(); }
        }, "");
        hook(cls, "getMncString", new Value() {
            @Override public Object get() { return mncString(); }
        }, "");
        hook(cls, "getOperatorAlphaLong", new Value() {
            @Override public Object get() { return alpha(); }
        }, "");
        hook(cls, "getOperatorAlphaShort", new Value() {
            @Override public Object get() { return alpha(); }
        }, "");
        // MCC and MNC int getters live on the subclasses on some
        // releases. Only MCC and MNC are answered here; subclass
        // ids such as LAC, CID, PCI and TAC are never touched.
        String[] subclasses = new String[]{
                "android.telephony.CellIdentityGsm",
                "android.telephony.CellIdentityWcdma",
                "android.telephony.CellIdentityLte",
                "android.telephony.CellIdentityNr",
                "android.telephony.CellIdentityTdscdma",
                "android.telephony.CellIdentityCdma",
        };
        for (String sub : subclasses) {
            hook(sub, "getMcc", new Value() {
                @Override public Object get() {
                    return Integer.valueOf(mccInt());
                }
            }, Integer.valueOf(Integer.MAX_VALUE));
            hook(sub, "getMnc", new Value() {
                @Override public Object get() {
                    return Integer.valueOf(mncInt());
                }
            }, Integer.valueOf(Integer.MAX_VALUE));
        }
    }

    private static void installDisplayInfo() {
        String cls = "android.telephony.TelephonyDisplayInfo";
        hook(cls, "getNetworkType", new Value() {
            @Override public Object get() {
                return Integer.valueOf(
                        VirtualUserSettings.effectiveDataNetworkType());
            }
        }, Integer.valueOf(0));
        hook(cls, "getOverrideNetworkType", new Value() {
            @Override public Object get() {
                // Override values use their own namespace: 0 is
                // OVERRIDE_NETWORK_TYPE_NONE and 3 is
                // OVERRIDE_NETWORK_TYPE_NR_NSA. NR sync fake
                // reports NR_NSA, anything else reports NONE.
                int type = VirtualUserSettings.effectiveDataNetworkType();
                return Integer.valueOf(type == 20 ? 3 : 0);
            }
        }, Integer.valueOf(0));
    }

    private static void installApnSetting() {
        String cls = "android.telephony.data.ApnSetting";
        hook(cls, "getApnName", new Value() {
            @Override public Object get() { return "internet"; }
        }, "internet");
        hook(cls, "getOperatorNumeric", new Value() {
            @Override public Object get() { return operatorCode(); }
        }, "");
        hook(cls, "getUser", new Value() {
            @Override public Object get() { return ""; }
        }, "");
        hook(cls, "getPassword", new Value() {
            @Override public Object get() { return ""; }
        }, "");
    }

    private static void installPreciseData() {
        // Hidden class on most releases. The returned ApnSetting
        // is scrubbed by the ApnSetting getter hooks above, so
        // this hook only proves the path and leaves the object
        // itself untouched. Absent class or method is a skip.
        final String cls = "android.telephony.PreciseDataConnectionState";
        try {
            Class<?> clazz = Class.forName(cls);
            Method method = findMethod(clazz, "getApnSetting");
            if (method == null) {
                Patch125Marker.mark("TelephonyGetter.skip", "REAL",
                        cls + ".getApnSetting absent");
                return;
            }
            if (Modifier.isFinal(method.getModifiers())) {
                Patch125Marker.mark("TelephonyGetter.skip", "REAL",
                        cls + ".getApnSetting final");
                return;
            }
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        if (callFrame.getThrowable() != null) {
                            callFrame.setThrowable(null);
                            callFrame.setResult(null);
                            Patch125Marker.mark(
                                    "TelephonyGetter.preciseApn", "EMPTY",
                                    "real threw, answered null");
                        } else {
                            Patch125Marker.mark(
                                    "TelephonyGetter.preciseApn", "PROFILE",
                                    "apn getters scrubbed");
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            Patch125Marker.mark("TelephonyGetter.installed", "PROFILE",
                    cls + ".getApnSetting");
        } catch (Throwable e) {
            Patch125Marker.mark("TelephonyGetter.skip", "REAL",
                    cls + " absent " + e.getClass().getSimpleName());
        }
    }

    private static Method findMethod(Class<?> clazz, String name) {
        Class<?> current = clazz;
        while (current != null) {
            try {
                return current.getDeclaredMethod(name);
            } catch (NoSuchMethodException e) {
                current = current.getSuperclass();
            }
        }
        try {
            return clazz.getMethod(name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void hook(final String className,
            final String methodName, final Value value,
            final Object fallback) {
        try {
            Class<?> clazz = Class.forName(className);
            Method method = findMethod(clazz, methodName);
            if (method == null) {
                // Absent method cannot be called on this
                // Android; no real value can go through it.
                Patch125Marker.mark("TelephonyGetter.skip", "EMPTY",
                        className + "." + methodName + " absent");
                return;
            }
            if (Modifier.isFinal(method.getModifiers())) {
                Patch125Marker.mark("TelephonyGetter.skip", "REAL",
                        className + "." + methodName + " final");
                HookAudit.noteInstallFailure(
                        className + "." + methodName);
                return;
            }
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = value.get();
                        callFrame.setResult(
                                result == null ? fallback : result);
                    } catch (Throwable e) {
                        // Fail closed: empty or profile fallback,
                        // never the real value, never a throw.
                        try {
                            callFrame.setResult(fallback);
                        } catch (Throwable ignored) {
                        }
                        Patch125Marker.mark("TelephonyGetter.failClosed",
                                "EMPTY", className + "." + methodName
                                        + " " + e.getClass().getSimpleName());
                    }
                }
            });
            Patch125Marker.mark("TelephonyGetter.installed", "PROFILE",
                    className + "." + methodName);
        } catch (Throwable e) {
            Slog.w(TAG, "hook " + className + "." + methodName
                    + " skipped: " + e);
            Patch125Marker.mark("TelephonyGetter.skip", "REAL",
                    className + "." + methodName + " "
                            + e.getClass().getSimpleName());
            if (!(e instanceof NoSuchMethodException)
                    && !(e instanceof ClassNotFoundException)) {
                HookAudit.noteInstallFailure(
                        className + "." + methodName);
            }
        }
    }
}
