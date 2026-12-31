package top.niunaijun.blackbox.fake.hook;

import android.content.Context;
import android.os.PersistableBundle;
import android.os.UserHandle;
import android.view.Display;
import android.view.InputDevice;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.Patch126Profile;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Patch 126 public API identity hooks. Each group installs on
 * its own, each hook is fail open, and values resolve at call
 * time from VirtualUserSettings or Patch126Profile, never at
 * install time when the holder is still empty. Groups:
 * timezone and locale channels beside the Java defaults,
 * Bluetooth public API, display mode and refresh, input
 * device identity, NFC consistency, accessibility lists,
 * usage stats, storage stats, network extra info, eSIM,
 * carrier config and telephony object strings.
 *
 * Deliberately not here: camera and audio device identity,
 * sensor roster, GPU and font lists, network interface
 * addresses. Those sit on the call path or need a product
 * decision, and stay in the delivery note NOT_DONE list.
 */
public final class Patch126IdentityHook {
    private static final String TAG = "Patch126IdentityHook";
    private static volatile boolean sInstalled;

    private Patch126IdentityHook() {
    }

    private interface Body {
        /** True when the result was set and the real call must not run. */
        boolean before(Pine.CallFrame frame) throws Throwable;
    }

    private interface AfterBody {
        void after(Pine.CallFrame frame) throws Throwable;
    }

    public static synchronized void install() {
        if (sInstalled) {
            return;
        }
        sInstalled = true;
        // Snapshot the host timezone before the loader
        // applies the profile, so captureDefaults can tell a
        // loader set zone from the host default (B5).
        Patch126Profile.notePreLoaderDefaults();
        installTimezoneLocale();
        installBluetooth();
        installDisplay();
        installInputDevice();
        installNfc();
        installAccessibility();
        installUsageStats();
        installStorageStats();
        installNetworkInfo();
        installNetworkInterface();
        installEsim();
        installCarrierConfig();
        installTelephonyStrings();
        installServiceManagerGuard();
    }

    private static boolean loaded() {
        try {
            // Patch 127: the early snapshot seed counts as
            // loaded for identity answers; the values are
            // the same profile values the loader re-seeds.
            return VirtualUserSettings.isIdentityReady();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean hook(Class<?> clazz, final String group,
            final String name, Class<?>[] params, final Body body) {
        return hook(clazz, group, name, params, body, false);
    }

    private static boolean hook(Class<?> clazz, final String group,
            final String name, Class<?>[] params, final Body body,
            boolean declared) {
        try {
            // Patch 165: declared=true for non-public framework
            // methods (ServiceManager.getIServiceManager is not
            // public, so getMethod always threw
            // NoSuchMethodException and that guard never
            // installed -- diagnostics ServiceManager.skipped).
            Method method = declared
                    ? clazz.getDeclaredMethod(name, params)
                    : clazz.getMethod(name, params);
            if (Modifier.isFinal(method.getModifiers())
                    || Modifier.isAbstract(method.getModifiers())) {
                Patch126Marker.mark(group + ".skipped", "REAL",
                        name + " final or abstract");
                // Final/abstract = real value served: an
                // install failure for gate purposes.
                HookAudit.noteInstallFailure(group + "." + name);
                return false;
            }
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame frame) {
                    try {
                        body.before(frame);
                    } catch (Throwable e) {
                        // Fail open: the real method runs unless
                        // the body already set a result.
                        Patch126Marker.mark(group + ".fallback", "REAL",
                                name + " "
                                        + e.getClass().getSimpleName());
                    }
                }
            });
            Patch126Marker.mark(group + ".installed", "FAKE", name);
            return true;
        } catch (Throwable e) {
            Slog.w(TAG, "hook " + group + "." + name + " skipped: " + e);
            Patch126Marker.mark(group + ".skipped", "REAL",
                    name + " " + e.getClass().getSimpleName());
            // Absent method on this Android = legitimate skip;
            // anything else = inner install failure.
            if (!(e instanceof NoSuchMethodException)
                    && !(e instanceof ClassNotFoundException)) {
                HookAudit.noteInstallFailure(group + "." + name);
            }
            return false;
        }
    }

    private static void hookAfter(Class<?> clazz, final String group,
            final String name, Class<?>[] params, final AfterBody body) {
        try {
            Method method = clazz.getMethod(name, params);
            if (Modifier.isFinal(method.getModifiers())
                    || Modifier.isAbstract(method.getModifiers())) {
                Patch126Marker.mark(group + ".skipped", "REAL",
                        name + " final or abstract");
                // Final/abstract = real value served: an
                // install failure for gate purposes.
                HookAudit.noteInstallFailure(group + "." + name);
                return;
            }
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame frame) {
                    try {
                        if (!frame.hasThrowable()) {
                            body.after(frame);
                        }
                    } catch (Throwable e) {
                        Patch126Marker.mark(group + ".fallback", "REAL",
                                name + " "
                                        + e.getClass().getSimpleName());
                    }
                }
            });
            Patch126Marker.mark(group + ".installed", "FAKE", name);
        } catch (Throwable e) {
            Slog.w(TAG, "hook " + group + "." + name + " skipped: " + e);
            Patch126Marker.mark(group + ".skipped", "REAL",
                    name + " " + e.getClass().getSimpleName());
            // Absent method on this Android = legitimate skip;
            // anything else = inner install failure.
            if (!(e instanceof NoSuchMethodException)
                    && !(e instanceof ClassNotFoundException)) {
                HookAudit.noteInstallFailure(group + "." + name);
            }
        }
    }

    private static Class<?> classOrNull(String name) {
        try {
            return Class.forName(name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // 1.10 ZoneId and ICU beside the Java defaults. The loader
    // sets TimeZone and Locale defaults from the profile; these
    // channels read the host zone unless they answer the same
    // captured snapshot.
    // ------------------------------------------------------------------

    private static void installServiceManagerGuard() {
        Class<?> sm = classOrNull("android.os.ServiceManager");
        if (sm == null) {
            top.niunaijun.blackbox.app.HookHealth.record(
                    "fake.ServiceManagerGuard",
                    top.niunaijun.blackbox.app.HookHealth
                            .STATUS_FAILED,
                    "ServiceManager class absent");
            return;
        }
        // Patch 165: HookHealth is recorded AFTER the install
        // attempts below, with the real count. It used to say
        // OK before any hook ran, hiding the missing
        // getIServiceManager guard.
        int installed = 0;
        if (hook(sm, "ServiceManager", "getService",
                new Class<?>[]{String.class}, new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        if (isFrameworkCaller()) {
                            return false;
                        }
                        String name = frame.args != null
                                && frame.args.length > 0
                                ? String.valueOf(frame.args[0])
                                : "";
                        try {
                            java.util.Map<?, ?> cache =
                                    black.android.os.BRServiceManager
                                            .get().sCache();
                            Object binder = cache.get(name);
                            if (binder instanceof BinderInvocationStub) {
                                frame.setResult(binder);
                                return true;
                            }
                        } catch (Throwable ignored) {
                        }
                        Patch126Marker.mark(
                                "ServiceManager.blocked", "EMPTY",
                                name);
                        frame.setResult(null);
                        return true;
                    }
                })) {
            installed++;
        }
        // Same guard for checkService/getServiceOrThrow;
        // listServices guest-direct gets empty.
        if (hook(sm, "ServiceManager", "checkService",
                new Class<?>[]{String.class}, new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        return serviceManagerGuard(frame, false);
                    }
                })) {
            installed++;
        }
        if (hook(sm, "ServiceManager", "getServiceOrThrow",
                new Class<?>[]{String.class}, new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        // Patch 165: getServiceOrThrow must throw
                        // ServiceNotFoundException for a missing
                        // service, not return null (callers that
                        // rely on the contract NPEd instead).
                        return serviceManagerGuard(frame, true);
                    }
                })) {
            installed++;
        }
        if (hook(sm, "ServiceManager", "waitForService",
                new Class<?>[]{String.class}, new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        return serviceManagerGuard(frame, false);
                    }
                })) {
            installed++;
        }
        if (hook(sm, "ServiceManager", "getIServiceManager",
                new Class<?>[0], new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        if (isFrameworkCaller()) {
                            return false;
                        }
                        frame.setResult(null);
                        return true;
                    }
                }, true)) {
            installed++;
        }
        if (hook(sm, "ServiceManager", "listServices",
                new Class<?>[0], new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        if (isFrameworkCaller()) {
                            return false;
                        }
                        frame.setResult(new String[0]);
                        return true;
                    }
                })) {
            installed++;
        }
        if (installed == 6) {
            top.niunaijun.blackbox.app.HookHealth.recordOk(
                    "fake.ServiceManagerGuard",
                    "installed 6/6 guards");
        } else {
            top.niunaijun.blackbox.app.HookHealth.record(
                    "fake.ServiceManagerGuard",
                    top.niunaijun.blackbox.app.HookHealth
                            .STATUS_FAILED,
                    "installed " + installed + "/6 guards");
        }
    }

    private static boolean isFrameworkCaller() {
        Class<?> caller = ClassInvocationStub.firstCallerClass(
                "top.niunaijun.blackbox.fake.hook.Patch126",
                "top.canyie.pine",
                "java.lang.reflect.", "jdk.internal.reflect.");
        if (caller == null) {
            return false;
        }
        ClassLoader loader = caller.getClassLoader();
        // Boot classpath (framework) or host loader only;
        // guest shadow classes load in guest loader.
        return loader == null
                || loader == Patch126IdentityHook.class
                        .getClassLoader();
    }

    private static boolean serviceManagerGuard(
            Pine.CallFrame frame, boolean throwIfMissing) {
        if (isFrameworkCaller()) {
            return false;
        }
        String name = frame.args != null
                && frame.args.length > 0
                ? String.valueOf(frame.args[0]) : "";
        try {
            java.util.Map<?, ?> cache =
                    black.android.os.BRServiceManager.get()
                            .sCache();
            Object binder = cache.get(name);
            if (binder instanceof BinderInvocationStub) {
                frame.setResult(binder);
                return true;
            }
        } catch (Throwable ignored) {
        }
        Patch126Marker.mark("ServiceManager.blocked",
                "EMPTY", name);
        if (throwIfMissing) {
            Throwable notFound = serviceNotFound(name);
            if (notFound != null) {
                frame.setThrowable(notFound);
                return true;
            }
        }
        frame.setResult(null);
        return true;
    }

    /** android.os.ServiceManager.ServiceNotFoundException via
     *  reflection (hidden API), or null if it cannot be built
     *  on this Android version. */
    private static Throwable serviceNotFound(String name) {
        try {
            Class<?> cls = Class.forName(
                    "android.os.ServiceManager"
                            + "$ServiceNotFoundException");
            java.lang.reflect.Constructor<?> ctor =
                    cls.getDeclaredConstructor(String.class);
            ctor.setAccessible(true);
            return (Throwable) ctor.newInstance(name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void installTimezoneLocale() {
        Class<?> zoneId = classOrNull("java.time.ZoneId");
        if (zoneId != null) {
            hook(zoneId, "Timezone", "systemDefault", new Class<?>[0],
                    new Body() {
                        @Override
                        public boolean before(Pine.CallFrame frame)
                                throws Throwable {
                            String zone = Patch126Profile.timezoneId();
                            if (zone == null) {
                                // Patch 163: neutral UTC,
                                // never host zone.
                                zone = "UTC";
                            }
                            Class<?> clazz =
                                    Class.forName("java.time.ZoneId");
                            Object value;
                            try {
                                value = clazz.getMethod(
                                        "of", String.class)
                                        .invoke(null, zone);
                            } catch (Throwable badZone) {
                                zone = "UTC";
                                value = clazz.getMethod(
                                        "of", String.class)
                                        .invoke(null, zone);
                            }
                            frame.setResult(value);
                            Patch126Marker.mark("Timezone.served",
                                    "PROFILE", "ZoneId " + zone);
                            Patch127Marker.mark("Timezone.served",
                                    "PROFILE", "ZoneId " + zone);
                            return true;
                        }
                    });
        }
        Class<?> icuTimeZone = classOrNull("android.icu.util.TimeZone");
        if (icuTimeZone != null) {
            hook(icuTimeZone, "Timezone", "getDefault", new Class<?>[0],
                    new Body() {
                        @Override
                        public boolean before(Pine.CallFrame frame)
                                throws Throwable {
                            String zone = Patch126Profile.timezoneId();
                            if (zone == null) {
                                zone = "UTC";
                            }
                            Class<?> clazz = Class.forName(
                                    "android.icu.util.TimeZone");
                            Object value = clazz.getMethod(
                                    "getTimeZone", String.class)
                                    .invoke(null, zone);
                            if (value == null) {
                                value = clazz.getMethod(
                                        "getTimeZone", String.class)
                                        .invoke(null, "UTC");
                            }
                            frame.setResult(value);
                            Patch126Marker.mark("Timezone.served",
                                    "PROFILE", "ICU " + zone);
                            Patch127Marker.mark("Timezone.served",
                                    "PROFILE", "ICU " + zone);
                            return true;
                        }
                    });
        }
        Class<?> icuLocale = classOrNull("android.icu.util.ULocale");
        if (icuLocale != null) {
            hook(icuLocale, "Timezone", "getDefault", new Class<?>[0],
                    new Body() {
                        @Override
                        public boolean before(Pine.CallFrame frame)
                                throws Throwable {
                            String tag = Patch126Profile.localeTag();
                            if (tag == null) {
                                tag = "en-US";
                            }
                            Class<?> clazz = Class.forName(
                                    "android.icu.util.ULocale");
                            Object value = clazz.getMethod(
                                    "forLanguageTag", String.class)
                                    .invoke(null, tag);
                            if (value == null) {
                                value = clazz.getMethod(
                                        "forLanguageTag",
                                        String.class)
                                        .invoke(null, "en-US");
                            }
                            if (value == null) {
                                return false;
                            }
                            frame.setResult(value);
                            Patch126Marker.mark("Timezone.served",
                                    "PROFILE", "ULocale " + tag);
                            return true;
                        }
                    });
        }
    }

    // ------------------------------------------------------------------
    // 1.12 Bluetooth public API. The binder proxies may never
    // register on phones where the bluetooth service binder is
    // only reachable through the manager, so the adapter the
    // guest actually holds answers here as well.
    // ------------------------------------------------------------------

    private static void installBluetooth() {
        Class<?> adapter = classOrNull(
                "android.bluetooth.BluetoothAdapter");
        if (adapter == null) {
            return;
        }
        hook(adapter, "Bluetooth", "getName", new Class<?>[0],
                new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        frame.setResult(VirtualUserSettings
                                .effectiveDeviceName(
                                        VirtualUserSettings
                                                .getDeviceName()));
                        Patch126Marker.mark("Bluetooth.served",
                                "PROFILE", "adapter name");
                        return true;
                    }
                });
        hook(adapter, "Bluetooth", "getAddress", new Class<?>[0],
                new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        frame.setResult(Patch126Profile.bluetoothMac());
                        boolean macFallback = Patch126Profile
                                .bluetoothMacIsFallback();
                        Patch126Marker.mark(
                                macFallback
                                        ? "Bluetooth.fallback"
                                        : "Bluetooth.served",
                                macFallback ? "EMPTY" : "PROFILE",
                                macFallback
                                        ? "adapter address"
                                                + " placeholder"
                                        : "adapter address seed");
                        return true;
                    }
                });
        hook(adapter, "Bluetooth", "setName",
                new Class<?>[]{String.class}, new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        frame.setResult(Boolean.TRUE);
                        Patch126Marker.mark("Bluetooth.served",
                                "FAKE", "setName swallowed");
                        return true;
                    }
                });
        hook(adapter, "Bluetooth", "getBondedDevices",
                new Class<?>[0], new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        Set<Object> bonded = new HashSet<Object>();
                        if (loaded()) {
                            Object device = fakeBondedDevice();
                            if (device != null) {
                                bonded.add(device);
                            }
                        }
                        frame.setResult(bonded);
                        Patch126Marker.mark("Bluetooth.served",
                                bonded.isEmpty() ? "EMPTY" : "PROFILE",
                                "bonded n=" + bonded.size());
                        return true;
                    }
                });
        Class<?> device = classOrNull(
                "android.bluetooth.BluetoothDevice");
        if (device != null) {
            Body nameBody = new Body() {
                @Override
                public boolean before(Pine.CallFrame frame) {
                    try {
                        Object target = frame.thisObject;
                        java.lang.reflect.Field addrField =
                                target.getClass()
                                        .getDeclaredField("mAddress");
                        addrField.setAccessible(true);
                        Object address = addrField.get(target);
                        if (address != null && address.equals(
                                VirtualUserSettings
                                        .fakeBondedBtAddress())) {
                            frame.setResult(VirtualUserSettings
                                    .fakeBondedBtName());
                            Patch126Marker.mark("Bluetooth.served",
                                    "PROFILE", "bonded name");
                            return true;
                        }
                    } catch (Throwable ignored) {
                    }
                    // Patch 163: non-fake device name blocked.
                    frame.setResult(null);
                    return true;
                }
            };
            hook(device, "Bluetooth", "getName", new Class<?>[0],
                    nameBody);
            hook(device, "Bluetooth", "getAlias", new Class<?>[0],
                    nameBody);
            hook(device, "Bluetooth", "toString",
                    new Class<?>[0], new Body() {
                        @Override
                        public boolean before(
                                Pine.CallFrame frame) {
                            try {
                                java.lang.reflect.Field f =
                                        frame.thisObject.getClass()
                                                .getDeclaredField(
                                                        "mAddress");
                                f.setAccessible(true);
                                Object address =
                                        f.get(frame.thisObject);
                                if (address != null
                                        && address.equals(
                                                VirtualUserSettings
                                                        .fakeBondedBtAddress())) {
                                    frame.setResult(address);
                                    return true;
                                }
                            } catch (Throwable ignored) {
                            }
                            frame.setResult("02:00:00:00:00:00");
                            return true;
                        }
                    });
            hook(device, "Bluetooth", "getAddress",
                    new Class<?>[0], new Body() {
                        @Override
                        public boolean before(
                                Pine.CallFrame frame) {
                            try {
                                java.lang.reflect.Field f =
                                        frame.thisObject.getClass()
                                                .getDeclaredField(
                                                        "mAddress");
                                f.setAccessible(true);
                                Object address =
                                        f.get(frame.thisObject);
                                if (address != null
                                        && address.equals(
                                                VirtualUserSettings
                                                        .fakeBondedBtAddress())) {
                                    frame.setResult(address);
                                    return true;
                                }
                            } catch (Throwable ignored) {
                            }
                            // Patch163: real device MAC blocked.
                            frame.setResult("02:00:00:00:00:00");
                            return true;
                        }
                    });
        }
    }

    private static Object fakeBondedDevice() {
        try {
            Class<?> clazz = Class.forName(
                    "android.bluetooth.BluetoothDevice");
            Constructor<?> ctor =
                    clazz.getDeclaredConstructor(String.class);
            ctor.setAccessible(true);
            return ctor.newInstance(
                    VirtualUserSettings.fakeBondedBtAddress());
        } catch (Throwable e) {
            Patch126Marker.mark("Bluetooth.fallback", "EMPTY",
                    "bonded construct "
                            + e.getClass().getSimpleName());
            return null;
        }
    }

    // ------------------------------------------------------------------
    // 1.8 Display mode and refresh, only with a profile screen
    // so a system default screen keeps its real panel values.
    // ------------------------------------------------------------------

    private static Display.Mode profileMode() {
        Integer width = VirtualUserSettings.effectiveScreenWidth();
        Integer height = VirtualUserSettings.effectiveScreenHeight();
        if (width == null || height == null) {
            return null;
        }
        // Display.Mode(int,int,int,float) is hidden in the
        // SDK stubs; Patch126Profile builds it by reflection
        // and returns null on failure, which passes the real
        // mode through (fail open).
        return Patch126Profile.makeDisplayMode(width.intValue(),
                height.intValue(),
                Patch126Profile.refreshRateHz());
    }

    private static void installDisplay() {
        hook(Display.class, "DisplayMode", "getMode", new Class<?>[0],
                new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        Display.Mode mode = loaded() ? profileMode() : null;
                        if (mode == null) {
                            return false;
                        }
                        frame.setResult(mode);
                        Patch126Marker.mark("DisplayMode.served",
                                "PROFILE",
                                mode.getPhysicalWidth() + "x"
                                        + mode.getPhysicalHeight()
                                        + "@" + mode.getRefreshRate());
                        return true;
                    }
                });
        hook(Display.class, "DisplayMode", "getSupportedModes",
                new Class<?>[0], new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        Display.Mode mode = loaded() ? profileMode() : null;
                        if (mode == null) {
                            return false;
                        }
                        frame.setResult(new Display.Mode[]{mode});
                        Patch126Marker.mark("DisplayMode.served",
                                "PROFILE", "supported modes n=1");
                        return true;
                    }
                });
        hook(Display.class, "DisplayMode", "getRefreshRate",
                new Class<?>[0], new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        if (!loaded() || profileMode() == null) {
                            return false;
                        }
                        frame.setResult(Float.valueOf(
                                Patch126Profile.refreshRateHz()));
                        Patch126Marker.mark("DisplayMode.served",
                                "PROFILE", "refresh rate");
                        return true;
                    }
                });
    }

    // ------------------------------------------------------------------
    // 1.22 Input device identity, touchscreen only. Keyboards
    // and gamepads keep their real names so guest input code
    // that branches on them keeps working.
    // ------------------------------------------------------------------

    private static boolean isTouchscreen(Object target) {
        try {
            if (target instanceof InputDevice) {
                int sources = ((InputDevice) target).getSources();
                return (sources & InputDevice.SOURCE_TOUCHSCREEN)
                        == InputDevice.SOURCE_TOUCHSCREEN;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void installInputDevice() {
        hook(InputDevice.class, "InputDevice", "getName",
                new Class<?>[0], new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        if (!loaded() || !isTouchscreen(frame.thisObject)) {
                            return false;
                        }
                        frame.setResult(
                                Patch126Profile.inputDeviceName());
                        Patch126Marker.mark("InputDevice.served",
                                "PROFILE", "touchscreen name");
                        return true;
                    }
                });
        hook(InputDevice.class, "InputDevice", "getDescriptor",
                new Class<?>[0], new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        if (!loaded() || !isTouchscreen(frame.thisObject)) {
                            return false;
                        }
                        frame.setResult(
                                Patch126Profile.inputDeviceDescriptor());
                        Patch126Marker.mark("InputDevice.served",
                                "PROFILE", "touchscreen descriptor");
                        return true;
                    }
                });
        hook(InputDevice.class, "InputDevice", "getVendorId",
                new Class<?>[0], new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        if (!loaded() || !isTouchscreen(frame.thisObject)) {
                            return false;
                        }
                        frame.setResult(Integer.valueOf(
                                Patch126Profile.inputVendorId()));
                        Patch126Marker.mark("InputDevice.served",
                                "PROFILE", "touchscreen vendor");
                        return true;
                    }
                });
        hook(InputDevice.class, "InputDevice", "getProductId",
                new Class<?>[0], new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        if (!loaded() || !isTouchscreen(frame.thisObject)) {
                            return false;
                        }
                        frame.setResult(Integer.valueOf(
                                Patch126Profile.inputProductId()));
                        Patch126Marker.mark("InputDevice.served",
                                "PROFILE", "touchscreen product");
                        return true;
                    }
                });
    }

    // ------------------------------------------------------------------
    // 1.19 NFC consistency with the feature table. A profile
    // model without NFC answers no adapter. A model with NFC
    // on a host without it cannot be conjured, and that limit
    // is marked instead of faked.
    // ------------------------------------------------------------------

    private static void installNfc() {
        Class<?> adapter = classOrNull("android.nfc.NfcAdapter");
        if (adapter == null) {
            return;
        }
        hook(adapter, "Nfc", "getDefaultAdapter",
                new Class<?>[]{Context.class}, new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        if (!loaded()) {
                            return false;
                        }
                        Boolean feature = VirtualUserSettings
                                .systemFeatureOverride(
                                        "android.hardware.nfc");
                        if (Boolean.FALSE.equals(feature)) {
                            frame.setResult(null);
                            Patch126Marker.mark("Nfc.consistent",
                                    "PROFILE",
                                    "feature absent, adapter null");
                            return true;
                        }
                        if (Boolean.TRUE.equals(feature)) {
                            Patch126Marker.mark("Nfc.consistent",
                                    "BY_DESIGN",
                                    "feature present, real adapter path");
                        }
                        return false;
                    }
                });
        hook(adapter, "Nfc", "isEnabled", new Class<?>[0],
                new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        if (!loaded()) {
                            return false;
                        }
                        Boolean feature = VirtualUserSettings
                                .systemFeatureOverride(
                                        "android.hardware.nfc");
                        if (Boolean.FALSE.equals(feature)) {
                            frame.setResult(Boolean.FALSE);
                            Patch126Marker.mark("Nfc.consistent",
                                    "PROFILE", "isEnabled false");
                            return true;
                        }
                        return false;
                    }
                });
    }

    // ------------------------------------------------------------------
    // 1.34 Accessibility lists. The enabled flag itself is
    // left real so guest accessibility function is untouched.
    // ------------------------------------------------------------------

    private static void installAccessibility() {
        Class<?> manager = classOrNull(
                "android.view.accessibility.AccessibilityManager");
        if (manager == null) {
            return;
        }
        Body empty = new Body() {
            @Override
            public boolean before(Pine.CallFrame frame) {
                frame.setResult(new ArrayList<Object>());
                Patch126Marker.mark("AccessibilityList.empty",
                        "EMPTY", "service list");
                return true;
            }
        };
        hook(manager, "AccessibilityList",
                "getEnabledAccessibilityServiceList",
                new Class<?>[]{int.class}, empty);
        hook(manager, "AccessibilityList",
                "getInstalledAccessibilityServiceList",
                new Class<?>[0], empty);
    }

    // ------------------------------------------------------------------
    // 1.6 Usage stats empty. Permission gated on a real phone,
    // and the host usage history is never guest data.
    // ------------------------------------------------------------------

    private static void installUsageStats() {
        Class<?> manager = classOrNull(
                "android.app.usage.UsageStatsManager");
        if (manager == null) {
            return;
        }
        hook(manager, "UsageStats", "queryUsageStats",
                new Class<?>[]{int.class, long.class, long.class},
                new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        frame.setResult(new ArrayList<Object>());
                        Patch126Marker.mark("UsageStats.empty",
                                "EMPTY", "queryUsageStats");
                        return true;
                    }
                });
        hook(manager, "UsageStats", "queryAndAggregateUsageStats",
                new Class<?>[]{long.class, long.class}, new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        frame.setResult(new HashMap<Object, Object>());
                        Patch126Marker.mark("UsageStats.empty",
                                "EMPTY", "aggregate");
                        return true;
                    }
                });
        hook(manager, "UsageStats", "queryEvents",
                new Class<?>[]{long.class, long.class}, new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        Object events = emptyUsageEvents();
                        if (events == null) {
                            // Never answer null: the guest
                            // dereferences hasNextEvent with no
                            // null check on a real phone. The
                            // real call is permission gated and
                            // answers an empty events object
                            // without usage access, so it is
                            // the last resort shape.
                            Patch126Marker.mark(
                                    "UsageStats.fallback", "REAL",
                                    "queryEvents empty construct"
                                            + " failed, real call");
                            return false;
                        }
                        frame.setResult(events);
                        Patch126Marker.mark("UsageStats.empty",
                                "FAKE", "queryEvents");
                        return true;
                    }
                });
        hook(manager, "UsageStats", "getAppStandbyBucket",
                new Class<?>[0], new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        // STANDBY_BUCKET_ACTIVE.
                        frame.setResult(Integer.valueOf(10));
                        Patch126Marker.mark("UsageStats.empty",
                                "FAKE", "standby bucket active");
                        return true;
                    }
                });
        hook(manager, "UsageStats", "isAppInactive",
                new Class<?>[]{String.class}, new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        frame.setResult(Boolean.FALSE);
                        Patch126Marker.mark("UsageStats.empty",
                                "FAKE", "isAppInactive false");
                        return true;
                    }
                });
    }

    /**
     * A guaranteed empty UsageEvents, verified before it is
     * served: construction tries every fillable constructor
     * shape, then field injection on an allocated instance,
     * and the result must answer hasNextEvent false. Null
     * only when every shape fails, and the caller then runs
     * the real permission gated call instead of answering
     * null into the guest.
     */
    private static Object emptyUsageEvents() {
        try {
            Class<?> clazz = Class.forName(
                    "android.app.usage.UsageEvents");
            for (Constructor<?> ctor : clazz.getDeclaredConstructors()) {
                Class<?>[] params = ctor.getParameterTypes();
                Object[] ctorArgs = new Object[params.length];
                boolean fillable = true;
                for (int i = 0; i < params.length; i++) {
                    if (List.class.isAssignableFrom(params[i])) {
                        ctorArgs[i] = new ArrayList<Object>();
                    } else if (params[i] == int[].class) {
                        ctorArgs[i] = new int[0];
                    } else if (params[i] == int.class) {
                        ctorArgs[i] = Integer.valueOf(0);
                    } else if (params[i] == long.class) {
                        ctorArgs[i] = Long.valueOf(0L);
                    } else if (params[i] == boolean.class) {
                        ctorArgs[i] = Boolean.FALSE;
                    } else {
                        fillable = false;
                        break;
                    }
                }
                if (!fillable) {
                    continue;
                }
                try {
                    ctor.setAccessible(true);
                    Object events = ctor.newInstance(ctorArgs);
                    if (isEmptyUsageEvents(events)) {
                        return events;
                    }
                } catch (Throwable ignored) {
                    // Try the next shape.
                }
            }
            // Allocated instance with fields filled by type:
            // the event list empty, the bucket array empty,
            // the index at zero.
            Object events = allocateInstance(clazz);
            if (events != null) {
                for (Field field : clazz.getDeclaredFields()) {
                    try {
                        field.setAccessible(true);
                        if (List.class.isAssignableFrom(
                                field.getType())) {
                            field.set(events,
                                    new ArrayList<Object>());
                        } else if (field.getType() == int[].class) {
                            field.set(events, new int[0]);
                        } else if (field.getType() == int.class
                                && !Modifier.isStatic(
                                        field.getModifiers())) {
                            field.setInt(events, 0);
                        }
                    } catch (Throwable ignored) {
                    }
                }
                if (isEmptyUsageEvents(events)) {
                    return events;
                }
            }
        } catch (Throwable e) {
            Patch126Marker.mark("UsageStats.fallback", "EMPTY",
                    "events construct "
                            + e.getClass().getSimpleName());
        }
        return null;
    }

    private static boolean isEmptyUsageEvents(Object events) {
        try {
            Object hasNext = events.getClass()
                    .getMethod("hasNextEvent").invoke(events);
            return Boolean.FALSE.equals(hasNext);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Object allocateInstance(Class<?> clazz) {
        try {
            Class<?> unsafeClass = Class.forName(
                    "sun.misc.Unsafe");
            Field theUnsafe = unsafeClass
                    .getDeclaredField("theUnsafe");
            theUnsafe.setAccessible(true);
            Object unsafe = theUnsafe.get(null);
            return unsafeClass.getMethod("allocateInstance",
                    Class.class).invoke(unsafe, clazz);
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // 1.18 Storage stats agree with the StatFs profile.
    // ------------------------------------------------------------------

    private static void installStorageStats() {
        Class<?> manager = classOrNull(
                "android.app.usage.StorageStatsManager");
        if (manager == null) {
            return;
        }
        hook(manager, "StorageStats", "getTotalBytes",
                new Class<?>[]{UUID.class}, new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        if (!loaded()) {
                            return false;
                        }
                        frame.setResult(Long.valueOf(
                                Patch126Profile.storageTotalBytes()));
                        Patch126Marker.mark("StorageStats.served",
                                "PROFILE", "total bytes");
                        return true;
                    }
                });
        hook(manager, "StorageStats", "getFreeBytes",
                new Class<?>[]{UUID.class}, new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        if (!loaded()) {
                            return false;
                        }
                        frame.setResult(Long.valueOf(
                                Patch126Profile.storageFreeBytes()));
                        Patch126Marker.mark("StorageStats.served",
                                "PROFILE", "free bytes");
                        return true;
                    }
                });
        Body statsBody = new Body() {
            @Override
            public boolean before(Pine.CallFrame frame) {
                if (!loaded()) {
                    return false;
                }
                Object stats = emptyStorageStats();
                if (stats == null) {
                    Patch126Marker.mark("StorageStats.fallback",
                            "REAL", "construct failed, real stands");
                    return false;
                }
                frame.setResult(stats);
                Patch126Marker.mark("StorageStats.served",
                        "FAKE", "package stats shape");
                return true;
            }
        };
        hook(manager, "StorageStats", "queryStatsForPackage",
                new Class<?>[]{UUID.class, String.class,
                        UserHandle.class}, statsBody);
        hook(manager, "StorageStats", "queryStatsForUid",
                new Class<?>[]{UUID.class, int.class}, statsBody);
        hook(manager, "StorageStats", "queryStatsForUser",
                new Class<?>[]{UUID.class, UserHandle.class},
                statsBody);
    }

    public static Object emptyStorageStats() {
        try {
            Class<?> clazz = Class.forName(
                    "android.app.usage.StorageStats");
            Constructor<?> ctor = clazz.getDeclaredConstructor();
            ctor.setAccessible(true);
            Object stats = ctor.newInstance();
            long code = 40L * 1024L * 1024L;
            long data = 12L * 1024L * 1024L;
            long cache = 2L * 1024L * 1024L;
            setLongField(stats, "codeBytes", code);
            setLongField(stats, "mCodeBytes", code);
            setLongField(stats, "dataBytes", data);
            setLongField(stats, "mDataBytes", data);
            setLongField(stats, "cacheBytes", cache);
            setLongField(stats, "mCacheBytes", cache);
            return stats;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void setLongField(Object target, String name,
            long value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.setLong(target, value);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------
    // 1.27 NetworkInfo extra info only. Interface addresses
    // are not touched: call media gathering uses them.
    // ------------------------------------------------------------------

    private static void installNetworkInterface() {
        Class<?> ni = classOrNull("java.net.NetworkInterface");
        if (ni == null) return;
        Body addrs = new Body() {
            @Override public boolean before(Pine.CallFrame frame) {
                try {
                    String ip = VirtualUserSettings.effectiveLocalIp();
                    java.net.InetAddress addr =
                            java.net.InetAddress.getByName(ip);
                    java.util.List<java.net.InterfaceAddress> list =
                            new ArrayList<java.net.InterfaceAddress>();
                    // Patch 165: actually add the profile
                    // address. This used to construct addr and
                    // return an always-empty list, contradicting
                    // getInetAddresses() (same interface, profile
                    // IP there, no address here). InterfaceAddress
                    // has no public ctor, so build it by
                    // reflection (libcore ctor: InetAddress,
                    // short prefixLength, InetAddress broadcast);
                    // empty list only if construction fails.
                    java.net.InterfaceAddress ia =
                            makeInterfaceAddress(addr);
                    if (ia != null) {
                        list.add(ia);
                    }
                    frame.setResult(list);
                } catch (Throwable e) {
                    frame.setResult(new ArrayList<Object>());
                }
                Patch126Marker.mark("NetInterface.addrs",
                        "EMPTY", "profile-only");
                return true;
            }
        };
        hook(ni, "NetInterface", "getInterfaceAddresses",
                new Class<?>[0], addrs);
        hook(ni, "NetInterface", "getInetAddresses",
                new Class<?>[0], new Body() {
                    @Override public boolean before(
                            Pine.CallFrame frame) {
                        try {
                            String ip = VirtualUserSettings
                                    .effectiveLocalIp();
                            java.util.List<java.net.InetAddress> l =
                                    new ArrayList<java.net.InetAddress>();
                            l.add(java.net.InetAddress.getByName(ip));
                            frame.setResult(
                                    java.util.Collections.enumeration(l));
                        } catch (Throwable e) {
                            frame.setResult(java.util.Collections
                                    .emptyEnumeration());
                        }
                        return true;
                    }
                });
        // (makeInterfaceAddress below)
        // Audit fix: getHardwareAddress has exactly one
        // hook (BActivityThread.fakeWlanMac, profile MAC);
        // the constant-MAC duplicate here raced it.
    }

    /** InterfaceAddress for the profile IP via the libcore
     *  package-private constructor, or null on failure.
     *  IPv4: /24 with .255 broadcast (same subnet shape the
     *  profile gateway derivation assumes). IPv6: /64, no
     *  broadcast. */
    private static java.net.InterfaceAddress makeInterfaceAddress(
            java.net.InetAddress addr) {
        try {
            if (addr == null || addr.isLoopbackAddress()
                    || addr.isAnyLocalAddress()) {
                return null;
            }
            boolean v4 = addr instanceof java.net.Inet4Address;
            short prefix = (short) (v4 ? 24 : 64);
            java.net.InetAddress broadcast = null;
            if (v4) {
                byte[] b = addr.getAddress().clone();
                b[3] = (byte) 255;
                broadcast = java.net.InetAddress.getByAddress(b);
            }
            java.lang.reflect.Constructor<
                    java.net.InterfaceAddress> ctor =
                    java.net.InterfaceAddress.class
                            .getDeclaredConstructor(
                                    java.net.InetAddress.class,
                                    Short.TYPE,
                                    java.net.InetAddress.class);
            ctor.setAccessible(true);
            return ctor.newInstance(addr, prefix, broadcast);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void installNetworkInfo() {
        Class<?> info = classOrNull("android.net.NetworkInfo");
        if (info == null) {
            return;
        }
        hook(info, "NetInterface", "getExtraInfo", new Class<?>[0],
                new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        if (!loaded()) {
                            frame.setResult(null);
                            Patch126Marker.mark("NetInterface.early",
                                    "EMPTY", "extraInfo pre profile");
                            return true;
                        }
                        int type = -1;
                        try {
                            Object value = frame.thisObject.getClass()
                                    .getMethod("getType")
                                    .invoke(frame.thisObject);
                            if (value instanceof Number) {
                                type = ((Number) value).intValue();
                            }
                        } catch (Throwable ignored) {
                        }
                        // TYPE_WIFI is 1, TYPE_MOBILE is 0.
                        if (type == 1) {
                            frame.setResult(VirtualUserSettings
                                    .fakeSavedSsid());
                        } else if (type == 0) {
                            frame.setResult("internet");
                        } else {
                            frame.setResult(null);
                        }
                        Patch126Marker.mark("NetInterface.served",
                                "PROFILE", "extraInfo type=" + type);
                        return true;
                    }
                });
        hook(info, "NetInterface", "toString", new Class<?>[0],
                new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        if (!loaded()) {
                            return false;
                        }
                        frame.setResult("NetworkInfo: type="
                                + safeCall(frame.thisObject, "getType")
                                + " state=" + safeCall(
                                        frame.thisObject, "getState")
                                + " available=" + safeCall(
                                        frame.thisObject,
                                        "isAvailable"));
                        Patch126Marker.mark("NetInterface.served",
                                "FAKE", "NetworkInfo toString");
                        return true;
                    }
                });
    }

    private static Object safeCall(Object target, String name) {
        try {
            return target.getClass().getMethod(name).invoke(target);
        } catch (Throwable ignored) {
            return "?";
        }
    }

    // ------------------------------------------------------------------
    // 1.33 eSIM blocked: no EID, not enabled. The profile SIM
    // is a physical SIM shape everywhere else.
    // ------------------------------------------------------------------

    private static void installEsim() {
        Class<?> manager = classOrNull(
                "android.telephony.euicc.EuiccManager");
        if (manager == null) {
            return;
        }
        hook(manager, "Esim", "isEnabled", new Class<?>[0],
                new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        frame.setResult(Boolean.FALSE);
                        Patch126Marker.mark("Esim.blocked",
                                "FAKE", "isEnabled false");
                        return true;
                    }
                });
        hook(manager, "Esim", "getEid", new Class<?>[0],
                new Body() {
                    @Override
                    public boolean before(Pine.CallFrame frame) {
                        frame.setResult(null);
                        Patch126Marker.mark("Esim.blocked",
                                "EMPTY", "getEid null");
                        return true;
                    }
                });
    }

    // ------------------------------------------------------------------
    // 1.28 Carrier config operator values follow the profile.
    // Only keys already present are overwritten, so the bundle
    // shape a guest expects never changes.
    // ------------------------------------------------------------------

    private static void installCarrierConfig() {
        Class<?> manager = classOrNull(
                "android.telephony.CarrierConfigManager");
        if (manager == null) {
            return;
        }
        AfterBody scrub = new AfterBody() {
            @Override
            public void after(Pine.CallFrame frame) {
                Object result = frame.getResult();
                if (!(result instanceof PersistableBundle)
                        || !loaded()) {
                    return;
                }
                PersistableBundle bundle = (PersistableBundle) result;
                String alpha = VirtualUserSettings.operatorAlphaName();
                String code = VirtualUserSettings.effectiveOperatorCode();
                int changed = 0;
                for (String key : new ArrayList<String>(
                        bundle.keySet())) {
                    if (key == null) {
                        continue;
                    }
                    String lower = key.toLowerCase(
                            java.util.Locale.US);
                    Object value = bundle.get(key);
                    if (!(value instanceof String)) {
                        continue;
                    }
                    if (lower.contains("carrier_name")
                            || lower.equals("spn")
                            || lower.contains("operator_name")) {
                        if (alpha != null) {
                            bundle.putString(key, alpha);
                            changed++;
                        }
                    } else if (lower.contains("gid")) {
                        bundle.putString(key, "");
                        changed++;
                    } else if (lower.equals("mcc")
                            || lower.endsWith("_mcc")
                            || lower.contains("mcc_string")) {
                        if (code != null && code.length() >= 3) {
                            bundle.putString(key, code.substring(0, 3));
                            changed++;
                        }
                    } else if (lower.equals("mnc")
                            || lower.endsWith("_mnc")
                            || lower.contains("mnc_string")) {
                        if (code != null && code.length() > 3) {
                            bundle.putString(key, code.substring(3));
                            changed++;
                        }
                    }
                }
                Patch126Marker.mark("CarrierConfig.served",
                        changed > 0 ? "PROFILE" : "BY_DESIGN",
                        "keys changed=" + changed);
            }
        };
        hookAfter(manager, "CarrierConfig", "getConfig",
                new Class<?>[0], scrub);
        hookAfter(manager, "CarrierConfig", "getConfigForSubId",
                new Class<?>[]{int.class}, scrub);
    }

    // ------------------------------------------------------------------
    // 1.28 Telephony object strings. Values and callbacks are
    // untouched; only the summary string stops carrying raw
    // cell and signal detail.
    // ------------------------------------------------------------------

    private static void installTelephonyStrings() {
        String[] classes = new String[]{
                "android.telephony.SignalStrength",
                "android.telephony.CellInfo",
                "android.telephony.CellInfoGsm",
                "android.telephony.CellInfoLte",
                "android.telephony.CellInfoNr",
                "android.telephony.CellInfoWcdma",
                "android.telephony.CellInfoCdma",
                "android.telephony.CellInfoTdscdma",
                "android.telephony.NetworkRegistrationInfo",
        };
        for (final String className : classes) {
            Class<?> clazz = classOrNull(className);
            if (clazz == null) {
                continue;
            }
            try {
                Method toString = clazz.getDeclaredMethod("toString");
                if (Modifier.isFinal(toString.getModifiers())) {
                    continue;
                }
                Pine.hook(toString, new MethodHook() {
                    @Override
                    public void beforeCall(Pine.CallFrame frame) {
                        try {
                            if (!loaded()) {
                                return;
                            }
                            String simple = className.substring(
                                    className.lastIndexOf('.') + 1);
                            String detail = "";
                            if ("SignalStrength".equals(simple)) {
                                detail = " level=" + safeCall(
                                        frame.thisObject, "getLevel");
                            } else if (simple.startsWith("CellInfo")) {
                                detail = " registered=" + safeCall(
                                        frame.thisObject,
                                        "isRegistered");
                            }
                            frame.setResult(simple + ":" + detail);
                            Patch126Marker.mark(
                                    "TelephonyToString.served",
                                    "FAKE", simple);
                        } catch (Throwable ignored) {
                            // Real toString stands.
                        }
                    }
                });
                Patch126Marker.mark("TelephonyToString.installed",
                        "FAKE", className);
            } catch (Throwable e) {
                Patch126Marker.mark("TelephonyToString.skipped",
                        "REAL", className + " "
                                + e.getClass().getSimpleName());
            }
        }
    }
}
