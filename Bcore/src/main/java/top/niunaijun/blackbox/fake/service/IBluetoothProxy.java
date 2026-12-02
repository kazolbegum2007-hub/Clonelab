package top.niunaijun.blackbox.fake.service;

import android.os.IBinder;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Bluetooth (Patch 19): the "bluetooth" service. This is the service
 * that actually owns getBondedDevices/getAddress/getName — the
 * IBluetoothManagerProxy hooks for those methods are dead because
 * getBondedDevices is an IBluetooth method (service "bluetooth"),
 * not an IBluetoothManager method. The clone reports no bonded
 * devices, the standard "unavailable" address and the profile device
 * name, so the phone's real paired devices (the user's own
 * headphones, car, watch) never leak. Empty is a normal answer (no
 * devices paired), so apps handle it.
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
     * No bonded devices. The AIDL return type differs by Android
     * version (an array on some, a List or Set on others), so the
     * empty value is built from the method's own return type —
     * returning the wrong container type would crash the caller.
     */
    @ProxyMethod("getBondedDevices")
    public static class GetBondedDevices extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Class<?> returnType = method.getReturnType();
            if (returnType.isArray()) {
                return Array.newInstance(returnType.getComponentType(), 0);
            }
            if (Set.class.isAssignableFrom(returnType)) {
                return Collections.emptySet();
            }
            if (List.class.isAssignableFrom(returnType)) {
                return new ArrayList<>();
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
