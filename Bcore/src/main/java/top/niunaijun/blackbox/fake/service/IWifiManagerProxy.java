package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.content.pm.ParceledListSlice;
import android.net.wifi.WifiInfo;
import android.util.Log;

import java.lang.reflect.Method;
import java.net.InetAddress;
import java.util.ArrayList;

import black.android.net.wifi.BRIWifiManagerStub;
import black.android.net.wifi.BRWifiInfo;
import black.android.net.wifi.BRWifiSsid;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;

/**
 * Created by Milk on 4/12/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class IWifiManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IWifiManagerProxy";

    public IWifiManagerProxy() {
        super(BRServiceManager.get().getService(Context.WIFI_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIWifiManagerStub.get().asInterface(BRServiceManager.get().getService(Context.WIFI_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.WIFI_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("getConnectionInfo")
    public static class GetConnectionInfo extends MethodHook {
        /*
        * It doesn't have public method to set BSSID and SSID fields in WifiInfo class,
        * So the reflection framework invocation appeared.
        * commented by BlackBoxing at 2022/03/08
        * */
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            WifiInfo wifiInfo = (WifiInfo) method.invoke(who, args);
            // Per-user MAC from the profile when set, otherwise the
            // long-standing built-in fake value (never the real MAC).
            String mac = VirtualUserSettings.getMacAddress();
            if (mac == null || mac.isEmpty()) {
                mac = VirtualUserSettings.DEFAULT_FAKE_MAC;
            }
            BRWifiInfo.get(wifiInfo)._set_mBSSID(mac);
            BRWifiInfo.get(wifiInfo)._set_mMacAddress(mac);
            // Per-user network name from the profile when set, otherwise
            // the long-standing fake name.
            String ssid = VirtualUserSettings.getSsid();
            if (ssid == null || ssid.isEmpty()) {
                ssid = "BlackBox_Wifi";
            }
            BRWifiInfo.get(wifiInfo)._set_mWifiSsid(BRWifiSsid.get().createFromAsciiEncoded(ssid));
            // The local IP is not faked by the reflection mirror, so
            // set the field directly. The per-user IP from the profile
            // when set (a random private address), otherwise the fixed
            // private default (VirtualUserSettings.DEFAULT_FAKE_IP):
            // it is shared by millions of networks, and never the
            // phone's real local IP. Best effort — if the field moves
            // on some Android version, the MAC/SSID above still hold
            // and the real IP simply stays. Note: apps that use the
            // local IP for real LAN discovery (casting, local play)
            // will see this address instead of the real one.
            try {
                String[] parts = VirtualUserSettings
                        .effectiveLocalIp(VirtualUserSettings.getLocalIp()).split("\\.");
                byte[] addr = new byte[4];
                for (int i = 0; i < 4; i++) {
                    addr[i] = (byte) Integer.parseInt(parts[i]);
                }
                java.lang.reflect.Field ipField = WifiInfo.class.getDeclaredField("mIpAddress");
                ipField.setAccessible(true);
                ipField.set(wifiInfo, InetAddress.getByAddress(addr));
            } catch (Throwable t) {
                // Patch 19 (S3-D8): never swallow this silently — if the
                // reflection fails, the real local IP stays visible to
                // the app, and that must show up in logcat/Diagnostics.
                Log.w(TAG, "Failed to set fake local IP on WifiInfo; the real local IP remains visible to the app", t);
            }
            return wifiInfo;
        }

        public static String intIP2StringIP(int ip) {
            return (ip & 0xFF) + "." +
                    ((ip >> 8) & 0xFF) + "." +
                    ((ip >> 16) & 0xFF) + "." +
                    (ip >> 24 & 0xFF);
        }

        public static int ip2Int(String ipString) {
            // 取 ip 的各段
            String[] ipSlices = ipString.split("\\.");
            int rs = 0;
            for (int i = 0; i < ipSlices.length; i++) {
                // 将 ip 的每一段解析为 int，并根据位置左移 8 位
                int intSlice = Integer.parseInt(ipSlices[i]) << 8 * i;
                // 或运算
                rs = rs | intSlice;
            }
            return rs;
        }
    }

    /**
     * Saved Wi-Fi networks (Patch 17): the clone has no saved
     * networks, so the phone's real home SSIDs never leak. An empty
     * list is a normal answer (a fresh device), so apps handle it.
     * getPrivilegedConfiguredNetworks is the system-only variant; a
     * name that does not exist on this version simply never matches.
     */
    @ProxyMethod("getConfiguredNetworks")
    public static class GetConfiguredNetworks extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 19 (S3-D1): the declared return type is
            // ParceledListSlice, not List — a bare ArrayList made the
            // caller throw ClassCastException.
            return new ParceledListSlice<>(new ArrayList<>());
        }
    }

    @ProxyMethod("getPrivilegedConfiguredNetworks")
    public static class GetPrivilegedConfiguredNetworks extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 19 (S3-D1): same ParceledListSlice fix as above.
            return new ParceledListSlice<>(new ArrayList<>());
        }
    }

    /**
     * Nearby Wi-Fi scan results (Patch 19, S3-D2): moved here from
     * IWifiScannerProxy, where the hooks were dead — there is no
     * getScanResults on IWifiScanner (the repo's own AIDL lists only
     * getMessenger/getAvailableChannels), and that proxy's getWho()
     * built an IWifiManager proxy for the scanner binder. The real
     * route is WifiManager.getScanResults() ->
     * IWifiManager.getScanResults(), whose declared return type is
     * ParceledListSlice, so an empty slice is returned, not a bare
     * list. The clone sees no networks around it, so the real
     * routers' BSSIDs/SSIDs never leak.
     */
    @ProxyMethod("getScanResults")
    public static class GetScanResults extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return new ParceledListSlice<>(new ArrayList<>());
        }
    }
}
