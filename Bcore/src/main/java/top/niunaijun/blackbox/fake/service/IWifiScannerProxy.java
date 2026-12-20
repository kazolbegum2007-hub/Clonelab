package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.IBinder;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.Patch126StubResolver;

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
        // Patch 126 item 1.2: was wrapped as IWifiManager.
        // Scan result delivery stays as it was; this only
        // makes the proxy interface the real scanner one.
        return Patch126StubResolver.resolve("wifiscanner",
                new String[]{"android.net.wifi.IWifiScanner"});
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
