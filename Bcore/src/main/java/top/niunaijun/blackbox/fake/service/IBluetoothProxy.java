package top.niunaijun.blackbox.fake.service;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.os.IBinder;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.Patch126Profile;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Bluetooth (Patch 19, Patch 22): the "bluetooth" service. This is the service
 * that actually owns getBondedDevices/getAddress/getName — the
 * IBluetoothManagerProxy hooks for those methods are dead because
 * getBondedDevices is an IBluetooth method (service "bluetooth"),
 * not an IBluetoothManager method. The clone reports one fake bonded
 * device (Patch 22, per-user derived MAC), the standard "unavailable"
 * address and the profile device name, so the phone's real paired
 * devices (the user's own headphones, car, watch) never leak.
 *
 * Patch 113 — bonded name delivery: the fake bonded NAME
 * (VirtualUserSettings.fakeBondedBtName()) used to be display-only
 * (Diagnostics/Persona getter); nothing delivered it to a clone, so
 * BluetoothDevice.getName() on the fabricated bonded device
 * returned null (or the real name for a real address). AOSP
 * BluetoothDevice carries only its address (private final
 * mAddress; no name field — verified against AOSP source) and
 * getName()/getAlias() delegate to IBluetooth.getRemoteName() /
 * getRemoteAlias() on this very service, so the name is delivered
 * by answering those methods for the fake bonded address below,
 * plus a best-effort reflection write of any OEM name field on the
 * fabricated device object. All fail-open: any failure returns
 * null (Android's unknown-name answer), never the real service's
 * name for a real device, and never throws into the caller.
 * deliver() in particular NEVER throws: a throw would make the
 * dispatcher fall back to the real call and leak the real bonded
 * list / names, so a failed receiver delivery is swallowed and
 * the fake value is returned anyway (see deliver()).
 *
 * The Stub is reached by plain reflection: there is no Bluetooth
 * AIDL mirror in android-mirror, so no BR accessor exists for it.
 * The real class name (android.bluetooth.IBluetooth$Stub) is stable
 * across Android versions.
 */
public class IBluetoothProxy extends BinderInvocationStub {
    public static final String TAG = "IBluetoothProxy";

    public IBluetoothProxy() {
        super(BRServiceManager.get().getService("bluetooth"));
    }

    @Override
    protected Object getWho() {
        try {
            IBinder binder = BRServiceManager.get().getService("bluetooth");
            Class<?> stub = Class.forName("android.bluetooth.IBluetooth$Stub");
            Method asInterface = stub.getMethod("asInterface", IBinder.class);
            Object who = asInterface.invoke(null, binder);
            if (who == null) {
                // Patch 21 (Audit 7 S4-D6): log only — a null getWho()
                // silently disables the whole proxy.
                Slog.e(TAG, "getWho() returned null, IBluetoothProxy disabled");
            }
            return who;
        } catch (Throwable e) {
            Slog.e(TAG, "getWho() failed, IBluetoothProxy disabled", e);
            return null;
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("bluetooth");
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    /**
     * One fake bonded device (Patch 22): the per-user derived
     * Bluetooth MAC from VirtualUserSettings (derived from userId,
     * distinct from the Wi-Fi MAC — never one shared constant, never
     * the real bonded set), so the clone reports a paired device
     * instead of the identical-empty fingerprint. The AIDL return
     * type differs by Android version (an array on some, a List or
     * Set on others), so the container is built from the method's
     * own return type — returning the wrong container type would
     * crash the caller. Any failure falls back to the old empty
     * container, never to the real bonded set.
     */
    @ProxyMethod("getBondedDevices")
    public static class GetBondedDevices extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            BluetoothDevice device = createFakeBondedDevice();
            // Patch 113, defensive only: IF some IBluetooth variant
            // ever declares this oneway void with a
            // SynchronousResultReceiver arg (unverified — AOSP's
            // SynchronousResultReceiver has no send(Object), only
            // send(int, Bundle), so this path is not expected to
            // fire), the caller would wait on that receiver. The
            // container such a caller would expect is a List (the
            // AIDL return type on the List variants), so build
            // that, hand it to deliver(), and still return it so
            // the Hook audit records what was delivered. deliver()
            // never throws, so a failed receiver send can never
            // fall back to the real bonded list. On the classic
            // return-value variants there is no receiver arg and
            // deliver() is a no-op pass-through.
            if (findResultReceiver(args) != null) {
                List<BluetoothDevice> list = new ArrayList<>();
                if (device != null) {
                    list.add(device);
                }
                return deliver(args, list);
            }
            if (device == null) {
                return emptyContainer(method.getReturnType());
            }
            Class<?> returnType = method.getReturnType();
            if (returnType.isArray()) {
                Object array = Array.newInstance(returnType.getComponentType(), 1);
                Array.set(array, 0, device);
                return array;
            }
            if (Set.class.isAssignableFrom(returnType)) {
                Set<BluetoothDevice> set = new HashSet<>();
                set.add(device);
                return set;
            }
            if (List.class.isAssignableFrom(returnType)) {
                List<BluetoothDevice> list = new ArrayList<>();
                list.add(device);
                return list;
            }
            return null;
        }

        private static Object emptyContainer(Class<?> returnType) {
            if (returnType == null) {
                return null;
            }
            if (returnType.isArray()) {
                return Array.newInstance(returnType.getComponentType(), 0);
            }
            if (Set.class.isAssignableFrom(returnType)) {
                return new HashSet<>();
            }
            if (List.class.isAssignableFrom(returnType)) {
                return new ArrayList<>();
            }
            return null;
        }

        /**
         * Fallback chain for the fake device object:
         * 1. BluetoothAdapter.getDefaultAdapter().getRemoteDevice()
         *    — public API, only constructs the object, no radio use.
         * 2. Reflection on the hidden BluetoothDevice(String)
         *    constructor.
         * 3. null — the caller returns the old empty container.
         * Never crashes, never returns a real device.
         */
        private static BluetoothDevice createFakeBondedDevice() {
            String address = null;
            try {
                address = VirtualUserSettings.fakeBondedBtAddress();
            } catch (Throwable t) {
                Slog.w(TAG, "fakeBondedBtAddress() failed; no fake bonded device", t);
                return null;
            }
            if (address == null || address.isEmpty()) {
                Slog.w(TAG, "fakeBondedBtAddress() returned empty; no fake bonded device");
                return null;
            }
            try {
                BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
                if (adapter != null) {
                    BluetoothDevice device = adapter.getRemoteDevice(address);
                    if (device != null) {
                        applyBondedName(device);
                        return device;
                    }
                }
                Slog.w(TAG, "BluetoothAdapter unavailable or getRemoteDevice returned null; trying reflection fallback");
            } catch (Throwable t) {
                Slog.w(TAG, "getRemoteDevice failed for fake bonded device; trying reflection fallback", t);
            }
            try {
                Class<?> clazz = Class.forName("android.bluetooth.BluetoothDevice");
                Constructor<?> ctor = clazz.getDeclaredConstructor(String.class);
                ctor.setAccessible(true);
                Object device = ctor.newInstance(address);
                if (device instanceof BluetoothDevice) {
                    applyBondedName((BluetoothDevice) device);
                    return (BluetoothDevice) device;
                }
                Slog.w(TAG, "BluetoothDevice(String) reflection returned an unexpected type; no fake bonded device");
            } catch (Throwable t) {
                Slog.w(TAG, "BluetoothDevice(String) reflection fallback failed; returning empty bonded set", t);
            }
            return null;
        }
    }

    /**
     * Patch 113, best effort only: write the fake bonded name into
     * any name field an OEM BluetoothDevice variant may carry.
     * AOSP BluetoothDevice has NO name field (only mAddress, and
     * getName() delegates to IBluetooth.getRemoteName — answered
     * by the hooks below), so on AOSP every field lookup here
     * misses and this is a no-op; the service hooks are the real
     * delivery path. Hidden APIs are reached by reflection only,
     * each attempt is isolated, and any failure is swallowed —
     * the fabricated device is delivered either way. Static or
     * final fields are skipped (never write class state or a
     * constant). mAddress is never touched.
     */
    private static void applyBondedName(BluetoothDevice device) {
        try {
            String name = VirtualUserSettings.fakeBondedBtName();
            if (device == null || name == null || name.isEmpty()) {
                return;
            }
            String[] fieldNames = {"mName", "mAlias", "mRemoteName", "name", "alias"};
            for (String fieldName : fieldNames) {
                try {
                    Field field = BluetoothDevice.class.getDeclaredField(fieldName);
                    int modifiers = field.getModifiers();
                    if (field.getType() == String.class
                            && !Modifier.isStatic(modifiers)
                            && !Modifier.isFinal(modifiers)) {
                        field.setAccessible(true);
                        field.set(device, name);
                    }
                } catch (Throwable ignored) {
                    // No such field on this variant (the AOSP case),
                    // or hidden-API reflection refused it. The
                    // getRemoteName/getRemoteAlias hooks below are
                    // the delivery path; never fail device creation.
                }
            }
        } catch (Throwable ignored) {
            // Fail-open: deliver the device without a field name.
        }
    }

    /**
     * Patch 113: the bonded name for the device/address argument
     * of a getRemoteName/getRemoteAlias call — fakeBondedBtName()
     * iff the queried address is the fake bonded address, else
     * null (Android's unknown-name answer; a real device's real
     * name must never leak, and an unknown address has no fake
     * name to give). The first argument is a BluetoothDevice on
     * current AIDL and was a plain address String on very old
     * variants; both are handled, anything else yields null.
     * Never throws.
     */
    private static String bondedNameFor(Object[] args) {
        try {
            if (args == null || args.length == 0 || args[0] == null) {
                return null;
            }
            String address = null;
            if (args[0] instanceof BluetoothDevice) {
                address = ((BluetoothDevice) args[0]).getAddress();
            } else if (args[0] instanceof String) {
                address = (String) args[0];
            } else {
                try {
                    Object value = args[0].getClass()
                            .getMethod("getAddress").invoke(args[0]);
                    if (value instanceof String) {
                        address = (String) value;
                    }
                } catch (Throwable ignored) {
                    return null;
                }
            }
            String fakeAddress = VirtualUserSettings.fakeBondedBtAddress();
            if (address == null || fakeAddress == null
                    || !fakeAddress.equalsIgnoreCase(address)) {
                return null;
            }
            return VirtualUserSettings.fakeBondedBtName();
        } catch (Throwable t) {
            Slog.w(TAG, "bondedNameFor failed; returning null name", t);
            return null;
        }
    }

    /**
     * Patch 113, defensive only: find a SynchronousResultReceiver
     * argument IF some IBluetooth variant ever delivers its result
     * through one instead of a return value (unverified — no such
     * AOSP variant is known), or null when the classic
     * return-value variant was called. Matched by class name only
     * — the type is hidden and must not be referenced directly.
     */
    private static Object findResultReceiver(Object[] args) {
        if (args == null) {
            return null;
        }
        for (Object arg : args) {
            if (arg != null && arg.getClass().getName()
                    .endsWith("SynchronousResultReceiver")) {
                return arg;
            }
        }
        return null;
    }

    /**
     * Patch 113: deliver a hook result. Classic variants: no
     * receiver arg, the returned value IS the delivery.
     *
     * Defensive receiver path: IF a SynchronousResultReceiver arg
     * is ever present (unverified — AOSP's
     * SynchronousResultReceiver has no send(Object), only
     * send(int, Bundle), so this is not an AOSP shape), the value
     * is also sent through a reflective send(Object) attempt and
     * still returned (the proxy ignores a return value for a void
     * method, and the Hook audit records it).
     *
     * NEVER-REAL RULE: this method must NEVER throw. A throw
     * makes the dispatcher fall back to the real call, which
     * would leak the real bonded list / real names. So on ANY
     * failure of the receiver send the failure is swallowed and
     * the fake value is returned anyway; a caller waiting on an
     * unanswered receiver may time out to empty/null — that is
     * always preferable to answering with real data.
     */
    private static Object deliver(Object[] args, Object value) {
        try {
            Object receiver = findResultReceiver(args);
            if (receiver != null) {
                try {
                    Method send = receiver.getClass()
                            .getMethod("send", Object.class);
                    send.invoke(receiver, value);
                } catch (Throwable t) {
                    Slog.w(TAG, "SynchronousResultReceiver send(Object) "
                            + "failed; returning fake value anyway, "
                            + "never falling back to the real call", t);
                }
            }
        } catch (Throwable t) {
            Slog.w(TAG, "deliver() receiver lookup failed; "
                    + "returning fake value anyway", t);
        }
        return value;
    }

    /**
     * Patch 113: BluetoothDevice.getName() delegates here. Answer
     * the fake bonded name for the fake bonded device, null for
     * anything else — never the real service's cached name.
     */
    @ProxyMethod("getRemoteName")
    public static class GetRemoteName extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return deliver(args, bondedNameFor(args));
        }
    }

    /**
     * Patch 113: BluetoothDevice.getAlias() delegates here (and
     * falls back to getName() on null). Same answer as
     * getRemoteName so name and alias agree on the fake device.
     */
    @ProxyMethod("getRemoteAlias")
    public static class GetRemoteAlias extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return deliver(args, bondedNameFor(args));
        }
    }

    /**
     * Patch 113: attribution variant of getRemoteAlias on newer
     * AIDL. Same answer; a name that does not exist on some
     * version simply never matches.
     */
    @ProxyMethod("getRemoteAliasWithAttribution")
    public static class GetRemoteAliasWithAttribution extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return deliver(args, bondedNameFor(args));
        }
    }

    /**
     * The Bluetooth address: "02:00:00:00:00:00" is the placeholder
     * Android itself returns when the real address is hidden, so
     * apps already expect it. Never the phone's real Bluetooth MAC.
     */
    @ProxyMethod("getAddress")
    public static class GetAddress extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 113: deliver() defensively also answers a
            // SynchronousResultReceiver arg if one is ever
            // present (unverified shape); otherwise unchanged.
            // It never throws, so no real-address fallback.
            // Patch 126 item 1.12: seed stable profile MAC,
            // same as the manager proxy and public hook.
            boolean macFallback = Patch126Profile
                    .bluetoothMacIsFallback();
            Patch126Marker.mark(
                    macFallback ? "Bluetooth.fallback"
                            : "Bluetooth.served",
                    macFallback ? "EMPTY" : "PROFILE",
                    macFallback ? "service address placeholder"
                            : "service address seed");
            return deliver(args, Patch126Profile.bluetoothMac());
        }
    }

    /**
     * The Bluetooth name is the device name, so it follows the same
     * rule as Settings.Global.DEVICE_NAME: the profile name when
     * set, else the neutral "Android". Same value as the manager
     * proxy, so both services agree.
     */
    @ProxyMethod("getName")
    public static class GetName extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 113: deliver() defensively also answers a
            // SynchronousResultReceiver arg if one is ever
            // present (unverified shape); otherwise unchanged.
            // It never throws, so no real-name fallback. This is
            // the ADAPTER name; the bonded device name is
            // getRemoteName above.
            return deliver(args, VirtualUserSettings.effectiveDeviceName(
                    VirtualUserSettings.getDeviceName()));
        }
    }
}
