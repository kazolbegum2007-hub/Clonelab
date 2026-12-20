package top.niunaijun.blackbox.fake.service;

import android.os.IBinder;

import java.lang.reflect.Method;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.Patch126Profile;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Bluetooth (Patch 17, Patch 22): the "bluetooth_manager" service. The clone
 * reports the standard "unavailable" address and the profile device
 * name, so the phone's real Bluetooth identity never leaks.
 *
 * Patch 39: the GetBondedDevices hook that used to live here is deleted —
 * getBondedDevices is an IBluetooth method ("bluetooth" service), not
 * an IBluetoothManager method, so that hook could never fire. The real
 * bonded-device fake lives in IBluetoothProxy, which owns the method.
 *
 * The Stub is reached by plain reflection: there is no Bluetooth
 * AIDL mirror in android-mirror, so no BR accessor exists for it.
 * The real class name (android.bluetooth.IBluetoothManager$Stub)
 * is stable across Android versions.
 */
public class IBluetoothManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IBluetoothManagerProxy";

    public IBluetoothManagerProxy() {
        super(BRServiceManager.get().getService("bluetooth_manager"));
    }

    @Override
    protected Object getWho() {
        try {
            IBinder binder = BRServiceManager.get().getService("bluetooth_manager");
            Class<?> stub = Class.forName("android.bluetooth.IBluetoothManager$Stub");
            Method asInterface = stub.getMethod("asInterface", IBinder.class);
            Object who = asInterface.invoke(null, binder);
            if (who == null) {
                // Patch 21 (Audit 7 S4-D6/S3-D16): log only — a null
                // getWho() silently disables the whole proxy.
                Slog.e(TAG, "getWho() returned null, IBluetoothManagerProxy disabled");
            }
            return who;
        } catch (Throwable e) {
            Slog.e(TAG, "getWho() failed, IBluetoothManagerProxy disabled", e);
            return null;
        }
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("bluetooth_manager");
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    /**
     * Patch 126 item 1.12: the seed stable profile Bluetooth
     * MAC, the same value the public adapter hook and the
     * bluetooth_address setting answer. Never the host MAC
     * and no longer the identical placeholder for every user.
     */
    @ProxyMethod("getAddress")
    public static class GetAddress extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            boolean macFallback = Patch126Profile
                    .bluetoothMacIsFallback();
            Patch126Marker.mark(
                    macFallback ? "Bluetooth.fallback"
                            : "Bluetooth.served",
                    macFallback ? "EMPTY" : "PROFILE",
                    macFallback ? "manager address placeholder"
                            : "manager address seed");
            return Patch126Profile.bluetoothMac();
        }
    }

    /**
     * The Bluetooth name is the device name, so it follows the same
     * rule as Settings.Global.DEVICE_NAME: the profile name when
     * set, else the neutral "Android".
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
