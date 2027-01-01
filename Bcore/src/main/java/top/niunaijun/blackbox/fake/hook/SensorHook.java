package top.niunaijun.blackbox.fake.hook;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.SystemClock;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Fake sensor INVENTORY + VALUES per virtual user (Patch 35,
 * research Group 10 + sensor report
 * ~/workspace/clonelab-patch35-sensor-research.md).
 *
 * What a sensor-info app in a clone must see is the PROFILE
 * model's sensors — not the real phone's. Two surfaces:
 * <ul>
 * <li>Inventory: {@code SensorManager.getSensorList(int)},
 * {@code getDynamicSensorList(int)} and
 * {@code getDefaultSensor(int[, boolean])} return fabricated
 * {@code Sensor} objects built from
 * {@code VirtualUserSettings.SENSOR_TABLE} (one roster per model:
 * barometer only on Pixel 7a + Galaxy S23, Y17s gyroscope
 * virtual-only, no barometer on A54 / Note 12 / Y17s / 11R).
 * Unknown model (no table row) passes the real list/sensor
 * through, recorded REAL — never another model's roster.</li>
 * <li>Values: every {@code registerListener} overload wraps the
 * app's {@code SensorEventListener} in a {@link RewritingListener}
 * that rewrites {@code SensorEvent.values} in place with the
 * per-user SEEDED motion model
 * ({@code VirtualUserSettings.fakeSensorValues}) before forwarding
 * the event. {@code unregisterListener} translates the wrapper
 * back, so the app can always unregister. Fixed constant arrays
 * (e.g. accel [0, 9.8, 0]) are FORBIDDEN — a fixed triple shared
 * by every user is a shared fingerprint, more linkable, not less
 * (research report §2.1).</li>
 * </ul>
 *
 * Fabrication (GyroEmu pattern, research report §2.2B): {@code
 * Sensor} has NO public constructor — same problem as
 * {@code CameraCharacteristics} — so a Sensor is built by
 * reflection: the no-arg declared constructor (or, failing that,
 * any declared constructor invoked with default arguments),
 * then the private fields BY NAME, each in its own try/catch,
 * fail-open. Only 6 field names are verified from the research
 * ({@code mType, mStringType, mName, mVendor,
 * mRequiredPermission, mHandle}); every other field name below
 * ({@code mMaximumRange, mResolution, mPower, mMinDelay,
 * mMaxDelay, mReportingMode, mFifoReservedEventCount,
 * mFifoMaxEventCount, mHighestDirectReportRateLevel,
 * mIsDynamicSensor, mIsAdditionalInfoSupported, mId, mVersion})
 * is an UNVERIFIED AOSP name, accessed ONLY by string literal —
 * never a direct reference (Bcore compiles against the SDK 28
 * stubs; no hidden framework API is used directly, like Patch 34
 * BuildFields.java). If a field is absent on this Android
 * version the set is silently skipped; a fabricated Sensor that
 * is missing a field still reports its type/name/vendor through
 * the fields that WERE set.
 *
 * Fallback: if fabrication fails entirely for a sensor type
 * (hidden-API block on Android 15/16, no usable constructor),
 * the hook hands out a FILTERED copy of the REAL sensor list —
 * the real sensor of that type when the profile model has it,
 * nothing when it does not. Presence/absence stays correct;
 * only that sensor's name/vendor/range stay real. The fallback
 * path is recorded in HookAudit as REAL with the type listed,
 * so the phone test shows exactly which path ran. The hook
 * NEVER crashes the app and NEVER returns an empty list for a
 * model that has a roster (an empty list would be a louder
 * tell than a filtered real list).
 *
 * Registration mapping: the real {@code SystemSensorManager}
 * only knows the REAL sensors, so a fabricated sensor can never
 * be registered with it directly. When the app registers a
 * fabricated sensor, the hook swaps in the real sensor of the
 * SAME type (when the real phone has one) and registers the
 * WRAPPER for it; the wrapper rewrites the values and (best
 * effort) swaps {@code SensorEvent.sensor} to the fabricated
 * object, so the app sees the profile sensor in the event too.
 * When the real phone has NO sensor of that type (e.g. the
 * profile model has a barometer but the host phone does not),
 * {@code registerListener} returns false — the honest answer
 * for hardware that is not there — recorded in HookAudit. No
 * synthetic events are invented for absent hardware (NOT_DONE).
 *
 * Values are resolved at CALL time from VirtualUserSettings,
 * never at install time (Patch 25 lesson — the profile is not
 * loaded yet when install() runs). Install point:
 * {@code BActivityThread.handleBindApplication()}, right after
 * {@code MicrophoneCharacteristicsHook.install()}.
 *
 * Not covered (NOT_DONE.md): native / HAL reads
 * (NDK {@code ASensorManager}, SensorDirectChannel — Java hooks
 * never reach them), calibration-fingerprint synthesis
 * (per-axis gain/offset/bias — no open-source method exists),
 * step-counter values (cumulative counts pass through real),
 * synthetic events for hardware the host phone lacks.
 */
public final class SensorHook {
    private static final String TAG = "SensorHook";

    private static volatile boolean sInstalled;

    /**
     * Fabricated Sensor objects handed to apps, keyed by type —
     * one per roster entry of the cached model. The SAME objects
     * are returned on every call (like the real
     * SystemSensorManager.mFullSensorsList): an app that compares
     * getSensorList() against getDefaultSensor() by identity must
     * see the same object. Rebuilt only when the effective model
     * changes (a new clone process normally has one model).
     */
    private static String sCachedModel;
    private static final Map<Integer, Sensor> sFakeByType =
            new HashMap<Integer, Sensor>();

    /** Fabricated sensor -> real sensor of the same type (or absent). */
    private static final WeakHashMap<Sensor, Sensor> sRealByFake =
            new WeakHashMap<Sensor, Sensor>();

    /** Types whose handed-out sensor is the REAL one (fabrication failed). */
    private static final Set<Integer> sFallbackTypes =
            new HashSet<Integer>();

    /**
     * Original listener -> (sensor the app registered -> wrapper).
     * The inner key is the sensor object the APP passed (fabricated
     * or real); the wrapper is what the real manager holds.
     */
    private static final WeakHashMap<SensorEventListener,
            WeakHashMap<Sensor, SensorEventListener>> sWrappers =
            new WeakHashMap<SensorEventListener,
                    WeakHashMap<Sensor, SensorEventListener>>();

    /** Re-entrancy guard for the manual unregister in unregisterListener. */
    private static final ThreadLocal<Boolean> sInManualUnregister =
            new ThreadLocal<Boolean>();

    /** What the current thread's registerListener beforeCall decided. */
    private static final ThreadLocal<String> sRegisterNote =
            new ThreadLocal<String>();

    /** Next fake handle (real handles are small ints; ours start high). */
    private static int sNextFakeHandle = 1000;

    /** Cached SensorEvent.sensor field (public, final) — may stay null. */
    private static Field sSensorEventSensorField;
    private static boolean sSensorEventSensorFieldTried;

    private SensorHook() {
    }

    /**
     * Install all sensor hooks. Idempotent. Never throws.
     */
    public static synchronized void install() {
        if (sInstalled) {
            return;
        }
        sInstalled = true;
        hookGetSensorList();
        hookGetDynamicSensorList();
        hookGetDefaultSensor();
        hookGetDefaultSensorWakeUp();
        hookRegisterListener3();
        hookRegisterListener4Latency();
        hookRegisterListener4Handler();
        hookRegisterListener5();
        hookUnregisterListener();
        hookUnregisterListenerSensor();
    }

    // ------------------------------------------------------------------
    // Inventory — getSensorList / getDefaultSensor (afterCall: the
    // real result is the fallback source)
    // ------------------------------------------------------------------

    private static void hookGetSensorList() {
        try {
            Method method = SensorManager.class.getMethod(
                    "getSensorList", int.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        if (callFrame.getThrowable() != null) {
                            return;
                        }
                        int type = callFrame.args != null
                                && callFrame.args.length > 0
                                && callFrame.args[0] instanceof Integer
                                ? ((Integer) callFrame.args[0]).intValue()
                                : Sensor.TYPE_ALL;
                        @SuppressWarnings("unchecked")
                        List<Sensor> real = (List<Sensor>) callFrame.getResult();
                        List<Sensor> fake = fakeSensorList(type, real);
                        if (fake == null) {
                            // Patch207Fix11: unknown model answers
                            // empty, never the real roster (the
                            // profile phone's sensors are unknown,
                            // so absent is the only honest shape).
                            callFrame.setResult(
                                    new ArrayList<Sensor>());
                            Patch126Marker.mark(
                                    "Patch207Fix11.SensorUnknown",
                                    "EMPTY",
                                    "getSensorList no row model="
                                            + VirtualUserSettings
                                                    .effectiveModel());
                            return;
                        }
                        callFrame.setResult(fake);
                        HookAudit.recordPine(
                                "Pine.SensorManager.getSensorList",
                                "PROFILE",
                                sensorListPreview(type, fake.size())
                                        + (sFallbackTypes.isEmpty()
                                                ? ""
                                                : " absent-failed-types="
                                                        + sFallbackTypes));
                    } catch (Throwable ignored) {
                        // Patch207Fix11: failure answers empty,
                        // never the real list.
                        try {
                            callFrame.setResult(
                                    new ArrayList<Sensor>());
                            Patch126Marker.mark(
                                    "Patch207Fix11.SensorFail",
                                    "EMPTY", "getSensorList");
                        } catch (Throwable ignoredAgain) {
                        }
                    }
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook SensorManager.getSensorList failed", e);
            HookAudit.recordPine("Pine.SensorManager.getSensorList",
                    "ERROR", "install failed: " + e);
        }
    }

    /**
     * Patch 39: {@code SensorManager.getDynamicSensorList(int)}
     * (API 24+) was not hooked anywhere — a dynamic sensor (e.g.
     * a Bluetooth heart-rate sensor) would have shown the REAL
     * list. Same afterCall path as {@link #hookGetSensorList}:
     * the fabricated list per profile model, fabrication
     * failure -&gt; filtered real list recorded REAL, unknown
     * model -&gt; real list recorded REAL, fail-open.
     *
     * Known limit: the fabricated sensors are built by
     * {@link #fabricateSensor} with {@code mIsDynamicSensor}
     * false, so a sensor returned here still reports
     * {@code isDynamicSensor() == false} on this dynamic query
     * — the roster (presence/absence, name, vendor) is the
     * profile's, the dynamic flag is not faked (NOT_DONE.md).
     * The method does not exist below API 24: a missing method
     * is a skip, not a failure.
     */
    private static void hookGetDynamicSensorList() {
        try {
            Method method = SensorManager.class.getMethod(
                    "getDynamicSensorList", int.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        if (callFrame.getThrowable() != null) {
                            return;
                        }
                        int type = callFrame.args != null
                                && callFrame.args.length > 0
                                && callFrame.args[0] instanceof Integer
                                ? ((Integer) callFrame.args[0]).intValue()
                                : Sensor.TYPE_ALL;
                        // Patch207Fix11: no roster sensor is
                        // dynamic (fabricated mIsDynamicSensor
                        // is false), so the dynamic list is
                        // empty for every model, known or not.
                        // The old code returned the full static
                        // roster here (and the real list for an
                        // unknown model).
                        callFrame.setResult(new ArrayList<Sensor>());
                        Patch126Marker.mark(
                                "Patch207Fix11.SensorDynamic",
                                "EMPTY", "type=" + type);
                    } catch (Throwable ignored) {
                        try {
                            callFrame.setResult(
                                    new ArrayList<Sensor>());
                        } catch (Throwable ignoredAgain) {
                        }
                    }
                }
            });
        } catch (NoSuchMethodException e) {
            // getDynamicSensorList does not exist below API 24 —
            // a missing method is a skip, not a failure.
        } catch (Throwable e) {
            Slog.e(TAG, "hook SensorManager.getDynamicSensorList failed", e);
            HookAudit.recordPine("Pine.SensorManager.getDynamicSensorList",
                    "ERROR", "install failed: " + e);
        }
    }

    private static void hookGetDefaultSensor() {
        try {
            Method method = SensorManager.class.getMethod(
                    "getDefaultSensor", int.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    afterGetDefaultSensor(callFrame, false);
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook SensorManager.getDefaultSensor failed", e);
            HookAudit.recordPine("Pine.SensorManager.getDefaultSensor",
                    "ERROR", "install failed: " + e);
        }
    }

    private static void hookGetDefaultSensorWakeUp() {
        try {
            Method method = SensorManager.class.getMethod(
                    "getDefaultSensor", int.class, boolean.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    afterGetDefaultSensor(callFrame, true);
                }
            });
        } catch (NoSuchMethodException e) {
            // The (int, boolean) overload does not exist on this
            // build — a missing overload is a skip, not a failure.
        } catch (Throwable e) {
            Slog.e(TAG, "hook SensorManager.getDefaultSensor(int, boolean) failed", e);
            HookAudit.recordPine(
                    "Pine.SensorManager.getDefaultSensorWakeUp",
                    "ERROR", "install failed: " + e);
        }
    }

    private static void afterGetDefaultSensor(Pine.CallFrame callFrame,
            boolean wakeUp) {
        try {
            if (callFrame.getThrowable() != null) {
                return;
            }
            int type = callFrame.args != null && callFrame.args.length > 0
                    && callFrame.args[0] instanceof Integer
                    ? ((Integer) callFrame.args[0]).intValue()
                    : -1;
            String api = wakeUp
                    ? "Pine.SensorManager.getDefaultSensorWakeUp"
                    : "Pine.SensorManager.getDefaultSensor";
            String model = VirtualUserSettings.effectiveModel();
            VirtualUserSettings.SensorSpec spec =
                    VirtualUserSettings.sensorSpecForModel(model, type);
            if (VirtualUserSettings.sensorSpecsForModel(model) == null) {
                // Patch207Fix11: unknown model -> null (absent
                // shape), never the real sensor.
                callFrame.setResult(null);
                Patch126Marker.mark("Patch207Fix11.SensorUnknown",
                        "EMPTY", api + " no row model=" + model);
                return;
            }
            if (spec == null) {
                // This model has no sensor of that type: null, like
                // a phone without the hardware.
                callFrame.setResult(null);
                HookAudit.recordPine(api, "PROFILE",
                        VirtualUserSettings.sensorTypeShortName(type)
                                + " not in " + model + " roster -> null");
                return;
            }
            Sensor real = callFrame.getResult() instanceof Sensor
                    ? (Sensor) callFrame.getResult() : null;
            Sensor fake = ensureFakeSensor(spec, real);
            if (fake != null) {
                callFrame.setResult(fake);
                HookAudit.recordPine(api, "PROFILE",
                        spec.name + " (" + model + ")");
            } else {
                // Fabrication failed and no real sensor either:
                // null is the honest answer for missing hardware.
                callFrame.setResult(null);
                HookAudit.recordPine(api, "FAKE",
                        "fabrication failed, no real "
                                + VirtualUserSettings
                                .sensorTypeShortName(type)
                                + " -> null");
            }
        } catch (Throwable ignored) {
            // Patch207Fix11: failure -> null, never real.
            try {
                callFrame.setResult(null);
                Patch126Marker.mark("Patch207Fix11.SensorFail",
                        "EMPTY", "getDefaultSensor");
            } catch (Throwable ignoredAgain) {
            }
        }
    }

    // ------------------------------------------------------------------
    // Fabricated sensor cache
    // ------------------------------------------------------------------

    /**
     * Patch 40: the audit preview for a sensor-list call must name
     * the requested type. {@code getSensorList(TYPE_PROXIMITY)}
     * correctly returns 1 sensor and
     * {@code getSensorList(TYPE_ALL)} returns the full roster, but
     * the old preview ("N sensors (model)") hid the type, so a
     * per-type call looked like a broken roster (Diagnostics #18:
     * user 0 "1 sensors" twice and "10 sensors" once — three
     * launches, whose first sensor call differed). TYPE_ALL has no
     * short name ({@code sensorTypeShortName(-1)} would print
     * "type -1"), so it is spelled "ALL". Behaviour is unchanged:
     * only the string passed to {@code HookAudit.recordPine}.
     */
    private static String sensorListPreview(int type, int size) {
        String typeName = type == Sensor.TYPE_ALL
                ? "ALL"
                : VirtualUserSettings.sensorTypeShortName(type);
        return "type=" + typeName + " (" + type + "): "
                + size + " sensors ("
                + VirtualUserSettings.effectiveModel() + ")";
    }

    /**
     * The fabricated list for getSensorList(type): the full roster
     * for TYPE_ALL, else the single matching sensor, else an empty
     * list (the model genuinely lacks that type — never the real
     * sensor of a type the profile model does not have). Returns
     * null when the model has no sensor row (pass-through REAL).
     * realList is the real result, used as the fallback source and
     * to find real counterparts per type.
     */
    private static synchronized List<Sensor> fakeSensorList(int type,
            List<Sensor> realList) {
        String model = VirtualUserSettings.effectiveModel();
        List<VirtualUserSettings.SensorSpec> specs =
                VirtualUserSettings.sensorSpecsForModel(model);
        if (specs == null) {
            return null;
        }
        List<Sensor> out = new ArrayList<Sensor>();
        for (int i = 0; i < specs.size(); i++) {
            VirtualUserSettings.SensorSpec spec = specs.get(i);
            if (type != Sensor.TYPE_ALL && spec.type != type) {
                continue;
            }
            Sensor real = realSensorOfType(realList, spec.type);
            Sensor fake = ensureFakeSensor(spec, real);
            if (fake != null) {
                out.add(fake);
            }
            // A null fake (fabrication failed AND no real sensor)
            // is simply absent from the list — the honest shape
            // for hardware neither the profile nor the phone has.
        }
        return out;
    }

    /** First real sensor of the type in the real list, or null. */
    private static Sensor realSensorOfType(List<Sensor> realList,
            int type) {
        if (realList == null) {
            return null;
        }
        for (int i = 0; i < realList.size(); i++) {
            Sensor sensor = realList.get(i);
            if (sensor != null && sensor.getType() == type) {
                return sensor;
            }
        }
        return null;
    }

    /**
     * The fabricated Sensor for one roster entry, cached per model.
     * real is the real sensor of the same type when the phone has
     * one (may be null). When fabrication fails, the real sensor
     * is handed out instead (recorded in sFallbackTypes); when
     * there is no real sensor either, null is returned.
     */
    private static synchronized Sensor ensureFakeSensor(
            VirtualUserSettings.SensorSpec spec, Sensor real) {
        String model = VirtualUserSettings.effectiveModel();
        if (sCachedModel == null || !sCachedModel.equals(model)) {
            sCachedModel = model;
            sFakeByType.clear();
            sFallbackTypes.clear();
        }
        Integer key = Integer.valueOf(spec.type);
        Sensor cached = sFakeByType.get(key);
        if (cached != null) {
            // Remember a counterpart learned later (a
            // getDefaultSensor call after a getSensorList call
            // may be the first to see the real sensor). Overwrite
            // unconditionally: the first put may have stored null.
            if (real != null && !sFallbackTypes.contains(key)) {
                synchronized (sRealByFake) {
                    sRealByFake.put(cached, real);
                }
            }
            return cached;
        }
        Sensor fabricated = fabricateSensor(spec);
        if (fabricated != null) {
            sFakeByType.put(key, fabricated);
            synchronized (sRealByFake) {
                sRealByFake.put(fabricated, real);
            }
            return fabricated;
        }
        // Patch203Fix11: fabrication failure -> absent,
        // never the real sensor. Patch207Fix11: same for a
        // partially fabricated sensor (identity read-back
        // mismatch in fabricateSensor).
        sFallbackTypes.add(key);
        Patch126Marker.mark("Patch207Fix11.SensorAbsent", "EMPTY",
                "fabrication failed type=" + spec.type);
        return null;
    }

    /** True when this sensor object is one this hook handed out. */
    private static synchronized boolean isHandedOutSensor(Sensor sensor) {
        if (sensor == null) {
            return false;
        }
        for (Map.Entry<Integer, Sensor> entry : sFakeByType.entrySet()) {
            if (entry.getValue() == sensor) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Fabrication — GyroEmu reflection (see class javadoc)
    // ------------------------------------------------------------------

    /**
     * Build a Sensor object for one roster entry via reflection.
     * Returns null when no usable constructor exists. Individual
     * fields that cannot be set are skipped (fail-open per field);
     * a Sensor missing a field still reports its type/name/vendor
     * through the fields that were set.
     */
    private static Sensor fabricateSensor(
            VirtualUserSettings.SensorSpec spec) {
        try {
            Constructor<?> ctor = null;
            try {
                ctor = Sensor.class.getDeclaredConstructor();
            } catch (Throwable ignored) {
                // No no-arg constructor on this Android version:
                // fall through to the any-constructor path below.
            }
            Sensor sensor;
            if (ctor != null) {
                ctor.setAccessible(true);
                sensor = (Sensor) ctor.newInstance();
            } else {
                sensor = newInstanceAnyConstructor();
                if (sensor == null) {
                    return null;
                }
            }
            setIntField(sensor, "mType", spec.type);
            String stringType =
                    VirtualUserSettings.sensorStringType(spec.type);
            if (stringType != null) {
                setStringField(sensor, "mStringType", stringType);
            }
            setStringField(sensor, "mName", spec.name);
            setStringField(sensor, "mVendor", spec.vendor);
            setStringField(sensor, "mRequiredPermission", "");
            setIntField(sensor, "mHandle", nextFakeHandle());
            setFloatField(sensor, "mMaximumRange", spec.maxRange);
            setFloatField(sensor, "mResolution", spec.resolution);
            setFloatField(sensor, "mPower", spec.power);
            setIntField(sensor, "mMinDelay", spec.minDelay);
            setIntField(sensor, "mMaxDelay", spec.maxDelay);
            setIntField(sensor, "mReportingMode", spec.reportingMode);
            setIntField(sensor, "mFifoReservedEventCount",
                    spec.fifoReservedEventCount);
            setIntField(sensor, "mFifoMaxEventCount",
                    spec.fifoMaxEventCount);
            setIntField(sensor, "mHighestDirectReportRateLevel", 0);
            setBooleanField(sensor, "mIsDynamicSensor", false);
            setBooleanField(sensor, "mIsAdditionalInfoSupported", false);
            setIntField(sensor, "mId", spec.type);
            setIntField(sensor, "mVersion", spec.version);
            // Patch207Fix11: identity fields must read back
            // through the public getters. A sensor whose
            // type/name/vendor writes silently failed is a
            // half-default object (type 0, null name) that
            // contradicts the roster; absent is honest.
            if (sensor.getType() != spec.type
                    || !spec.name.equals(sensor.getName())
                    || !spec.vendor.equals(sensor.getVendor())) {
                Patch126Marker.mark(
                        "Patch207Fix11.SensorAbsent", "EMPTY",
                        "identity read-back mismatch type="
                                + spec.type);
                return null;
            }
            return sensor;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Any declared Sensor constructor, invoked with default args. */
    private static Sensor newInstanceAnyConstructor() {
        try {
            Constructor<?>[] ctors =
                    Sensor.class.getDeclaredConstructors();
            Constructor<?> best = null;
            for (int i = 0; i < ctors.length; i++) {
                if (best == null || ctors[i].getParameterTypes().length
                        < best.getParameterTypes().length) {
                    best = ctors[i];
                }
            }
            if (best == null) {
                return null;
            }
            Class<?>[] params = best.getParameterTypes();
            Object[] args = new Object[params.length];
            for (int i = 0; i < params.length; i++) {
                if (params[i] == int.class) {
                    args[i] = Integer.valueOf(0);
                } else if (params[i] == float.class) {
                    args[i] = Float.valueOf(0.0f);
                } else if (params[i] == boolean.class) {
                    args[i] = Boolean.FALSE;
                } else if (params[i] == long.class) {
                    args[i] = Long.valueOf(0L);
                } else if (params[i] == double.class) {
                    args[i] = Double.valueOf(0.0);
                } else {
                    args[i] = null;
                }
            }
            best.setAccessible(true);
            return (Sensor) best.newInstance(args);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static synchronized int nextFakeHandle() {
        return sNextFakeHandle++;
    }

    private static void setIntField(Object target, String name,
            int value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.setInt(target, value);
        } catch (Throwable ignored) {
            // UNVERIFIED field name on this Android version:
            // skip it, keep the other fields.
        }
    }

    private static void setFloatField(Object target, String name,
            float value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.setFloat(target, value);
        } catch (Throwable ignored) {
            // See setIntField.
        }
    }

    private static void setStringField(Object target, String name,
            String value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (Throwable ignored) {
            // See setIntField.
        }
    }

    private static void setBooleanField(Object target, String name,
            boolean value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.setBoolean(target, value);
        } catch (Throwable ignored) {
            // See setIntField.
        }
    }

    // ------------------------------------------------------------------
    // Values — registerListener wrapping / unregisterListener mapping
    // ------------------------------------------------------------------

    private static void hookRegisterListener3() {
        try {
            Method method = SensorManager.class.getMethod(
                    "registerListener", SensorEventListener.class,
                    Sensor.class, int.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    beforeRegisterListener(callFrame);
                }

                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    afterRegisterListener(callFrame);
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook SensorManager.registerListener/3 failed", e);
            HookAudit.recordPine("Pine.SensorManager.registerListener",
                    "ERROR", "install failed: " + e);
        }
    }

    private static void hookRegisterListener4Latency() {
        try {
            Method method = SensorManager.class.getMethod(
                    "registerListener", SensorEventListener.class,
                    Sensor.class, int.class, int.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    beforeRegisterListener(callFrame);
                }

                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    afterRegisterListener(callFrame);
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook SensorManager.registerListener/4-latency failed", e);
            HookAudit.recordPine("Pine.SensorManager.registerListener",
                    "ERROR", "install failed: " + e);
        }
    }

    private static void hookRegisterListener4Handler() {
        try {
            Method method = SensorManager.class.getMethod(
                    "registerListener", SensorEventListener.class,
                    Sensor.class, int.class, Handler.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    beforeRegisterListener(callFrame);
                }

                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    afterRegisterListener(callFrame);
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook SensorManager.registerListener/4-handler failed", e);
            HookAudit.recordPine("Pine.SensorManager.registerListener",
                    "ERROR", "install failed: " + e);
        }
    }

    private static void hookRegisterListener5() {
        try {
            Method method = SensorManager.class.getMethod(
                    "registerListener", SensorEventListener.class,
                    Sensor.class, int.class, int.class, Handler.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    beforeRegisterListener(callFrame);
                }

                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    afterRegisterListener(callFrame);
                }
            });
        } catch (NoSuchMethodException e) {
            // The 5-arg overload does not exist on this build — a
            // missing overload is a skip, not a failure.
        } catch (Throwable e) {
            Slog.e(TAG, "hook SensorManager.registerListener/5 failed", e);
            HookAudit.recordPine("Pine.SensorManager.registerListener",
                    "ERROR", "install failed: " + e);
        }
    }

    /**
     * Route one registerListener call: swap the app's listener for
     * a rewriting wrapper and the fabricated sensor for its real
     * counterpart (same type). Sets the per-thread note for the
     * afterCall audit. Never throws into the caller; any failure
     * leaves the call unmodified (pass-through real).
     */
    private static void beforeRegisterListener(Pine.CallFrame callFrame) {
        try {
            sRegisterNote.remove();
            Object[] args = callFrame.args;
            if (args == null || args.length < 2
                    || !(args[0] instanceof SensorEventListener)
                    || !(args[1] instanceof Sensor)) {
                return;
            }
            SensorEventListener original =
                    (SensorEventListener) args[0];
            Sensor sensor = (Sensor) args[1];
            String model = VirtualUserSettings.effectiveModel();
            int type = sensor.getType();
            String typeName =
                    VirtualUserSettings.sensorTypeShortName(type);
            if (isHandedOutSensor(sensor)) {
                // The app registered a sensor this hook handed out.
                Sensor real;
                synchronized (sRealByFake) {
                    real = sRealByFake.get(sensor);
                }
                boolean fallback = sFallbackTypes.contains(
                        Integer.valueOf(type));
                if (real == null && !fallback) {
                    // Profile sensor, no real counterpart on this
                    // phone: no events can ever arrive. Return
                    // false — the honest answer for absent hardware.
                    callFrame.setResult(Boolean.FALSE);
                    sRegisterNote.set("no-counterpart");
                    HookAudit.recordPine(
                            "Pine.SensorManager.registerListener",
                            "PROFILE",
                            typeName + " (" + model + ") — no real "
                                    + "counterpart on this phone, "
                                    + "no events (returns false)");
                    return;
                }
                Sensor registerSensor = fallback ? sensor : real;
                SensorEventListener wrapper = getOrCreateWrapper(
                        original, sensor, registerSensor, type);
                args[0] = wrapper;
                args[1] = registerSensor;
                sRegisterNote.set("wrapped:" + typeName);
                HookAudit.recordPine(
                        "Pine.SensorManager.registerListener",
                        fallback ? "REAL" : "PROFILE",
                        typeName + " (" + model + ") — values "
                                + "rewritten (seeded per user)"
                                + (fallback ? " [filtered real sensor]"
                                        : ""));
                return;
            }
            // A real sensor the app got another way (e.g. from an
            // earlier SensorEvent): wrap the listener when the type
            // is in this model's roster, so the values still match
            // the profile. Patch207Fix11: the wrapper also needs
            // the fabricated sensor for event/accuracy identity;
            // if it cannot be fabricated, registration fails
            // (absent shape) instead of delivering the real
            // sensor object. A type outside the roster (or an
            // unknown model) likewise returns false instead of
            // registering the real sensor with real values --
            // inventory already answered absent for it.
            VirtualUserSettings.SensorSpec spec207 =
                    VirtualUserSettings.sensorSpecForModel(model, type);
            if (spec207 != null) {
                Sensor fabricated207 = ensureFakeSensor(spec207, sensor);
                if (fabricated207 == null) {
                    callFrame.setResult(Boolean.FALSE);
                    sRegisterNote.set("fabrication-failed");
                    Patch126Marker.mark(
                            "Patch207Fix11.SensorAbsent", "EMPTY",
                            "register type=" + type);
                    return;
                }
                SensorEventListener wrapper = getOrCreateWrapper(
                        original, sensor, sensor, type);
                args[0] = wrapper;
                sRegisterNote.set("wrapped-real:" + typeName);
                HookAudit.recordPine(
                        "Pine.SensorManager.registerListener",
                        "PROFILE",
                        typeName + " (" + model + ") real sensor "
                                + "object, values rewritten");
                return;
            }
            callFrame.setResult(Boolean.FALSE);
            sRegisterNote.set("absent:" + typeName);
            Patch126Marker.mark("Patch207Fix11.SensorUnknown",
                    "EMPTY", "register " + typeName
                            + " not in roster model=" + model);
        } catch (Throwable ignored) {
            // Patch207Fix11: a routing failure on a well-formed
            // register call fails closed (false = no events,
            // the absent-hardware answer), never a real
            // registration with real values.
            sRegisterNote.remove();
            try {
                Object[] args207 = callFrame.args;
                if (args207 != null && args207.length >= 2
                        && args207[0] instanceof SensorEventListener
                        && args207[1] instanceof Sensor) {
                    callFrame.setResult(Boolean.FALSE);
                    Patch126Marker.mark(
                            "Patch207Fix11.SensorFail", "EMPTY",
                            "registerListener");
                }
            } catch (Throwable ignoredAgain) {
            }
        }
    }

    /**
     * After a wrapped registration: if the real manager refused
     * (returned false), say so — the app then gets no events,
     * and the audit must not claim otherwise.
     */
    private static void afterRegisterListener(Pine.CallFrame callFrame) {
        try {
            String note = sRegisterNote.get();
            sRegisterNote.remove();
            if (note == null || !note.startsWith("wrapped")) {
                return;
            }
            if (Boolean.FALSE.equals(callFrame.getResult())) {
                HookAudit.recordPine(
                        "Pine.SensorManager.registerListener",
                        "PROFILE",
                        note + " — real manager returned false "
                                + "(no events will arrive)");
            }
        } catch (Throwable ignored) {
            // Audit must never break the call.
        }
    }

    /** The wrapper for (original listener, sensor the app passed). */
    private static SensorEventListener getOrCreateWrapper(
            SensorEventListener original, Sensor appSensor,
            Sensor registerSensor, int type) {
        synchronized (sWrappers) {
            WeakHashMap<Sensor, SensorEventListener> bySensor =
                    sWrappers.get(original);
            if (bySensor == null) {
                bySensor = new WeakHashMap<Sensor, SensorEventListener>();
                sWrappers.put(original, bySensor);
            }
            SensorEventListener wrapper = bySensor.get(appSensor);
            if (wrapper == null) {
                // The fabricated sensor to show in events: the one
                // the app registered, when it came from this hook.
                // Patch207Fix11: a real sensor object registered
                // directly still shows the cached fabricated
                // sensor of its type in events/accuracy.
                Sensor fabricated;
                if (isHandedOutSensor(appSensor)) {
                    fabricated = appSensor;
                } else {
                    synchronized (SensorHook.class) {
                        fabricated = sFakeByType.get(
                                Integer.valueOf(type));
                    }
                }
                wrapper = new RewritingListener(original, fabricated,
                        type);
                bySensor.put(appSensor, wrapper);
            }
            return wrapper;
        }
    }

    private static void hookUnregisterListener() {
        try {
            Method method = SensorManager.class.getMethod(
                    "unregisterListener", SensorEventListener.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    beforeUnregisterListener(callFrame);
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook SensorManager.unregisterListener failed", e);
            HookAudit.recordPine("Pine.SensorManager.unregisterListener",
                    "ERROR", "install failed: " + e);
        }
    }

    /**
     * unregisterListener(listener) unregisters ALL of the listener's
     * sensors — one arg cannot be translated to many wrappers, so
     * unregister each wrapper directly (under the re-entrancy
     * guard, so the inner calls pass through). The original call
     * then runs as a harmless no-op (the original listener was
     * never registered with the real manager).
     */
    private static void beforeUnregisterListener(
            Pine.CallFrame callFrame) {
        try {
            if (Boolean.TRUE.equals(sInManualUnregister.get())) {
                return;
            }
            Object[] args = callFrame.args;
            if (args == null || args.length < 1
                    || !(args[0] instanceof SensorEventListener)
                    || !(callFrame.thisObject instanceof SensorManager)) {
                return;
            }
            SensorEventListener original =
                    (SensorEventListener) args[0];
            List<SensorEventListener> wrappers;
            synchronized (sWrappers) {
                WeakHashMap<Sensor, SensorEventListener> bySensor =
                        sWrappers.get(original);
                if (bySensor == null || bySensor.isEmpty()) {
                    return;
                }
                wrappers = new ArrayList<SensorEventListener>(
                        bySensor.values());
                bySensor.clear();
            }
            SensorManager manager =
                    (SensorManager) callFrame.thisObject;
            sInManualUnregister.set(Boolean.TRUE);
            try {
                for (int i = 0; i < wrappers.size(); i++) {
                    try {
                        manager.unregisterListener(wrappers.get(i));
                    } catch (Throwable ignored) {
                        // One failed unregister must not block the rest.
                    }
                }
            } finally {
                sInManualUnregister.remove();
            }
            // Deliberately NO setResult(null) here: this method
            // returns void, and the original call below is a
            // harmless no-op — the original listener was never
            // registered with the real manager, so the real
            // unregister finds nothing to remove.
            HookAudit.recordPine(
                    "Pine.SensorManager.unregisterListener",
                    "PROFILE",
                    "unregistered " + wrappers.size()
                            + " wrapped registration(s)");
        } catch (Throwable ignored) {
            // Pass-through on any failure.
        }
    }

    private static void hookUnregisterListenerSensor() {
        try {
            Method method = SensorManager.class.getMethod(
                    "unregisterListener", SensorEventListener.class,
                    Sensor.class);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    beforeUnregisterListenerSensor(callFrame);
                }
            });
        } catch (Throwable e) {
            Slog.e(TAG, "hook SensorManager.unregisterListener(listener, sensor) failed", e);
            HookAudit.recordPine("Pine.SensorManager.unregisterListener",
                    "ERROR", "install failed: " + e);
        }
    }

    /**
     * unregisterListener(listener, sensor): translate the original
     * listener to its wrapper and the fabricated sensor to the real
     * one it was registered with, then let the call proceed.
     */
    private static void beforeUnregisterListenerSensor(
            Pine.CallFrame callFrame) {
        try {
            if (Boolean.TRUE.equals(sInManualUnregister.get())) {
                return;
            }
            Object[] args = callFrame.args;
            if (args == null || args.length < 2
                    || !(args[0] instanceof SensorEventListener)
                    || !(args[1] instanceof Sensor)) {
                return;
            }
            SensorEventListener original =
                    (SensorEventListener) args[0];
            Sensor sensor = (Sensor) args[1];
            SensorEventListener wrapper;
            synchronized (sWrappers) {
                WeakHashMap<Sensor, SensorEventListener> bySensor =
                        sWrappers.get(original);
                if (bySensor == null) {
                    return;
                }
                wrapper = bySensor.get(sensor);
                if (wrapper != null) {
                    bySensor.remove(sensor);
                }
            }
            if (wrapper == null) {
                return;
            }
            args[0] = wrapper;
            if (isHandedOutSensor(sensor)) {
                Sensor real;
                synchronized (sRealByFake) {
                    real = sRealByFake.get(sensor);
                }
                if (real != null) {
                    args[1] = real;
                }
            }
            HookAudit.recordPine(
                    "Pine.SensorManager.unregisterListener",
                    "PROFILE",
                    VirtualUserSettings.sensorTypeShortName(
                            sensor.getType()) + " — wrapper translated");
        } catch (Throwable ignored) {
            // Pass-through on any failure.
        }
    }

    // ------------------------------------------------------------------
    // Listener wrapper — rewrites SensorEvent.values in flight
    // ------------------------------------------------------------------

    /**
     * Wraps one app listener for one sensor. onSensorChanged
     * rewrites event.values in place with the seeded per-user
     * values (or leaves them when the model returns null, e.g.
     * step counter) and — best effort — swaps event.sensor to the
     * fabricated Sensor, so the app sees the profile sensor in
     * the event as well as in the inventory. Forwarding never
     * throws into the framework: an app listener that throws is
     * swallowed here, exactly as the real manager would have to
     * survive it (a crashing wrapper would kill sensor delivery
     * for every app in the process).
     */
    private static final class RewritingListener
            implements SensorEventListener {
        private final SensorEventListener mOriginal;
        private final Sensor mFabricated;
        private final int mType;

        RewritingListener(SensorEventListener original,
                Sensor fabricated, int type) {
            mOriginal = original;
            mFabricated = fabricated;
            mType = type;
        }

        @Override
        public void onSensorChanged(SensorEvent event) {
            try {
                if (event != null && event.values != null) {
                    float[] replacement =
                            VirtualUserSettings.fakeSensorValues(mType,
                                    SystemClock.elapsedRealtime());
                    if (replacement != null) {
                        int n = Math.min(replacement.length,
                                event.values.length);
                        for (int i = 0; i < n; i++) {
                            event.values[i] = replacement[i];
                        }
                    }
                    if (mFabricated != null) {
                        swapEventSensor(event, mFabricated);
                    }
                }
            } catch (Throwable ignored) {
                // Patch207Fix11: a failed rewrite drops this
                // event instead of forwarding real values.
                // (A null replacement above is the deliberate
                // step-counter pass-through, not a failure.)
                Patch126Marker.mark("Patch207Fix11.SensorFail",
                        "EMPTY", "event dropped type=" + mType);
                return;
            }
            try {
                mOriginal.onSensorChanged(event);
            } catch (Throwable ignored) {
                // Swallow: the framework must survive a throwing app.
            }
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {
            // Patch207Fix11: never forward the real sensor
            // object; no fabricated sensor, no callback.
            if (mFabricated == null) {
                return;
            }
            try {
                mOriginal.onAccuracyChanged(mFabricated, accuracy);
            } catch (Throwable ignored) {
                // See onSensorChanged.
            }
        }
    }

    /**
     * Best-effort swap of SensorEvent.sensor to the fabricated
     * sensor. The field is public but final; ART may or may not
     * accept the write — a failure is silently kept (the event
     * then carries the real sensor object, values still faked;
     * NOT_DONE.md). Resolved once, never retried after failure.
     */
    private static void swapEventSensor(SensorEvent event,
            Sensor fabricated) {
        try {
            if (!sSensorEventSensorFieldTried) {
                sSensorEventSensorFieldTried = true;
                try {
                    Field field = SensorEvent.class.getField("sensor");
                    field.setAccessible(true);
                    sSensorEventSensorField = field;
                } catch (Throwable ignored) {
                    sSensorEventSensorField = null;
                }
            }
            if (sSensorEventSensorField != null) {
                sSensorEventSensorField.set(event, fabricated);
            }
        } catch (Throwable ignored) {
            // Keep the real sensor object in the event.
        }
    }
}
