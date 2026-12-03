package top.niunaijun.blackbox.fake.service;


import java.lang.reflect.Method;

import black.android.os.BRIDeviceIdentifiersPolicyServiceStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;

/**
 * Created by Milk on 4/3/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class IDeviceIdentifiersPolicyProxy extends BinderInvocationStub {

    public IDeviceIdentifiersPolicyProxy() {
        super(BRServiceManager.get().getService("device_identifiers"));
    }

    @Override
    protected Object getWho() {
        return BRIDeviceIdentifiersPolicyServiceStub.get().asInterface(BRServiceManager.get().getService("device_identifiers"));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("device_identifiers");
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("getSerialForPackage")
    public static class x extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
//                args[0] = BlackBoxCore.getHostPkg();
//                return method.invoke(who, args);
            // Patch 24 (Audit 8 §1): the old value MD5(hostPkg) was
            // identical for every virtual user — a cross-user
            // correlator the server could link accounts with. The
            // serial now comes from VirtualUserSettings
            // .effectiveSerial(): the profile value when set,
            // otherwise 12 uppercase hex chars derived from the
            // userId — the SAME value ro.serialno, /proc/cpuinfo
            // Serial and the /sys serial files report (Patch 24
            // engine slice), so all serial channels agree, as they
            // do on a real phone. Build.getSerial() is covered by
            // this same hook — AOSP Build.getSerial() calls
            // IDeviceIdentifiersPolicyService.getSerialForPackage(),
            // so no separate Build hook is needed. No other caller
            // in the repo depends on the old value:
            // getSerialForPackage is referenced nowhere else (only
            // this proxy).
            return VirtualUserSettings.effectiveSerial();
        }
    }
}
