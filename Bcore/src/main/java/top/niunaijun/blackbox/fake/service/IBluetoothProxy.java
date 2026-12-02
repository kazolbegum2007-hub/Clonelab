package top.niunaijun.blackbox.fake.service;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.os.IBinder;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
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
     * The Bluetooth address: "02:00:00:00:00:00" is the placeholder
     * Android itself returns when the real address is hidden, so
     * apps already expect it. Never the phone's real Bluetooth MAC.
     */
    @ProxyMethod("getAddress")
    public static class GetAddress extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return "02:00:00:00:00:00";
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
            return VirtualUserSettings.effectiveDeviceName(
                    VirtualUserSettings.getDeviceName());
        }
    }
}
