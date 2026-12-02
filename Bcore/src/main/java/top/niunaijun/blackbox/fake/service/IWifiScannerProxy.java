package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.IBinder;

import black.android.net.wifi.BRIWifiManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;

/**
 * @author Findger
 * @function
 * @date :2022/4/3 13:05
 **/
public class IWifiScannerProxy extends BinderInvocationStub {

    public IWifiScannerProxy() {
        super(BRServiceManager.get().getService("wifiscanner"));
    }

    @Override
    protected Object getWho() {
        return BRIWifiManagerStub.get().asInterface(BRServiceManager.get().getService("wifiscanner"));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("wifiscanner");
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    // Patch 19 (S3-D2): the getScanResults / getSingleScanResults hooks
    // that used to live here are deleted — they were dead (no such
    // methods exist on IWifiScanner; the repo's own AIDL lists only
    // getMessenger/getAvailableChannels, and getWho() built an
    // IWifiManager proxy for the scanner binder). getScanResults now
    // lives on IWifiManagerProxy, where the real call routes.
}
