package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.net.DhcpInfo;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

import black.android.net.wifi.BRIWifiManagerStub;
import black.android.net.wifi.BRWifiInfo;
import black.android.net.wifi.BRWifiSsid;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.fake.hook.Patch127Marker;
import top.niunaijun.blackbox.fake.hook.Patch128Marker;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.compat.ParceledListSliceCompat;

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

    /**
     * The gateway of a profile IP: same subnet, last octet 1
     * (e.g. 192.168.1.100 -&gt; 192.168.1.1). This is the one shared
     * gateway derivation — the same scheme Group C's Pine hook and
     * the /sys + /proc files use — computed from
     * VirtualUserSettings.effectiveLocalIp, never a second scheme.
     */
    /**
     * Patch 111 item 2: per-profile deterministic signal values on a
     * WifiInfo copy (link speed / TX / RX / frequency / RSSI).
     * WifiInfo's fields are hidden from the SDK 28 stubs, so each is
     * set by reflection and each failure is independent (fail-open:
     * a field that moved keeps its real value, the rest still land).
     * Shared by getConnectionInfo below and by
     * IConnectivityManagerProxy's transport-WifiInfo scrub, so both
     * paths report identical values. Informational only — routing
     * and the radio never read these fields back.
     */
    public static void applyWifiSignalValues(WifiInfo wifiInfo) {
        if (wifiInfo == null) {
            return;
        }
        setWifiIntField(wifiInfo, "mLinkSpeed",
                VirtualUserSettings.effectiveWifiLinkSpeedMbps());
        // Patch 128: the real AOSP field names are
        // mTxLinkSpeed / mRxLinkSpeed; the Mbps suffix is
        // only in the public getter names. Writing the
        // suffixed names silently failed, so the Patch 127
        // read-back verification always mismatched and the
        // transport WifiInfo was nulled instead of carrying
        // the profile values. Write both spellings; whichever
        // field exists on this Android version lands.
        setWifiIntFieldAny(wifiInfo,
                new String[]{"mTxLinkSpeed", "mTxLinkSpeedMbps"},
                VirtualUserSettings.effectiveWifiTxLinkSpeedMbps());
        setWifiIntFieldAny(wifiInfo,
                new String[]{"mRxLinkSpeed", "mRxLinkSpeedMbps"},
                VirtualUserSettings.effectiveWifiRxLinkSpeedMbps());
        setWifiIntField(wifiInfo, "mFrequency",
                VirtualUserSettings.effectiveWifiFrequencyMhz());
        setWifiIntField(wifiInfo, "mRssi",
                VirtualUserSettings.effectiveWifiRssiDbm());
    }

    /** Patch 128: write the first field spelling that exists. */
    private static void setWifiIntFieldAny(WifiInfo wifiInfo,
            String[] names, int value) {
        for (String name : names) {
            try {
                java.lang.reflect.Field field =
                        WifiInfo.class.getDeclaredField(name);
                field.setAccessible(true);
                field.setInt(wifiInfo, value);
                return;
            } catch (Throwable ignored) {
                // Try the next spelling.
            }
        }
    }

    /**
     * Patch 128: true when any existing field spelling reads
     * back the wanted value. A spelling that does not exist
     * is skipped; no spelling existing answers false, so an
     * unverifiable field is never reported as scrubbed.
     */
    static boolean wifiIntFieldAnyEquals(WifiInfo wifiInfo,
            String[] names, int wanted) {
        for (String name : names) {
            try {
                java.lang.reflect.Field field =
                        WifiInfo.class.getDeclaredField(name);
                field.setAccessible(true);
                return field.getInt(wifiInfo) == wanted;
            } catch (NoSuchFieldException ignored) {
                // Try the next spelling.
            } catch (Throwable ignored) {
                return false;
            }
        }
        return false;
    }

    private static void setWifiIntField(WifiInfo wifiInfo, String name,
            int value) {
        try {
            java.lang.reflect.Field field =
                    WifiInfo.class.getDeclaredField(name);
            field.setAccessible(true);
            field.setInt(wifiInfo, value);
        } catch (Throwable ignored) {
            // Fail-open per field (see applyWifiSignalValues).
        }
    }

    /**
     * Patch 127: scrub a WifiInfo copy to neutral unknown
     * values in place, for the early window when neither the
     * snapshot nor the loader has seeded the holder and the
     * transport info could not be nulled. SSID and BSSID go
     * null (the unknown answer), MAC to the Android
     * placeholder, IP to 0.0.0.0, signal fields to unknown.
     * Returns true only when every scrubbed field reads
     * back neutral, identity, IP and signal alike (audit
     * fix: IP and signal were set but never verified, so a
     * failed field write still reported success with the
     * real local IP or signal standing). A field that
     * cannot be read back is not proof of neutral and
     * answers false, so the caller falls through to a
     * stronger fallback instead of returning real values.
     * Never throws.
     */
    public static boolean scrubWifiInfoNeutral(WifiInfo wifiInfo) {
        if (wifiInfo == null) {
            return true;
        }
        try {
            BRWifiInfo.get(wifiInfo)._set_mBSSID(null);
        } catch (Throwable ignored) {
        }
        try {
            BRWifiInfo.get(wifiInfo)._set_mMacAddress(
                    "02:00:00:00:00:00");
        } catch (Throwable ignored) {
        }
        try {
            BRWifiInfo.get(wifiInfo)._set_mWifiSsid(null);
        } catch (Throwable ignored) {
        }
        try {
            java.lang.reflect.Field ipField =
                    WifiInfo.class.getDeclaredField("mIpAddress");
            ipField.setAccessible(true);
            ipField.set(wifiInfo,
                    InetAddress.getByAddress(new byte[4]));
        } catch (Throwable ignored) {
        }
        setWifiIntField(wifiInfo, "mLinkSpeed", -1);
        setWifiIntFieldAny(wifiInfo,
                new String[]{"mTxLinkSpeed", "mTxLinkSpeedMbps"}, -1);
        setWifiIntFieldAny(wifiInfo,
                new String[]{"mRxLinkSpeed", "mRxLinkSpeedMbps"}, -1);
        setWifiIntField(wifiInfo, "mFrequency", -1);
        setWifiIntField(wifiInfo, "mRssi", -127);
        scrubWifiExtraIdentity(wifiInfo, null);
        return wifiFieldIsNeutral(wifiInfo, "mBSSID")
                && wifiFieldIsNeutral(wifiInfo, "mWifiSsid")
                && "02:00:00:00:00:00".equals(
                        wifiFieldValue(wifiInfo, "mMacAddress"))
                && wifiIpIsZero(wifiInfo)
                && wifiIntFieldEquals(wifiInfo, "mLinkSpeed", -1)
                && wifiIntFieldAnyEquals(wifiInfo,
                        new String[]{"mTxLinkSpeed", "mTxLinkSpeedMbps"}, -1)
                && wifiIntFieldAnyEquals(wifiInfo,
                        new String[]{"mRxLinkSpeed", "mRxLinkSpeedMbps"}, -1)
                && wifiIntFieldEquals(wifiInfo, "mFrequency", -1)
                && wifiIntFieldEquals(wifiInfo, "mRssi", -127)
                && wifiExtraIdentityNeutral(wifiInfo, null);
    }

    /**
     * Patch 128: newer WifiInfo carries extra AP identity
     * fields (Wi-Fi 7 MLO: mApMldMacAddress and the
     * affiliated link list, each link naming its AP MAC).
     * Left alone they would hand back the real AP MAC even
     * with SSID/BSSID scrubbed. When a fake BSSID is given
     * the MLD MAC is set to it; otherwise both go empty.
     * Fields that do not exist on this Android version are
     * skipped. Never throws.
     */
    public static void scrubWifiExtraIdentity(WifiInfo wifiInfo,
            String fakeBssid) {
        try {
            java.lang.reflect.Field mld =
                    WifiInfo.class.getDeclaredField("mApMldMacAddress");
            mld.setAccessible(true);
            Object value = null;
            if (fakeBssid != null) {
                try {
                    Class<?> macClass =
                            Class.forName("android.net.MacAddress");
                    Method fromString = macClass.getMethod(
                            "fromString", String.class);
                    value = fromString.invoke(null, fakeBssid);
                } catch (Throwable ignored) {
                    value = null;
                }
            }
            mld.set(wifiInfo, value);
        } catch (Throwable ignored) {
        }
        try {
            java.lang.reflect.Field links = WifiInfo.class
                    .getDeclaredField("mAffiliatedMloLinks");
            links.setAccessible(true);
            Object current = links.get(wifiInfo);
            if (current instanceof List) {
                try {
                    ((List<?>) current).clear();
                } catch (Throwable ignored) {
                    links.set(wifiInfo, new ArrayList<Object>());
                }
            } else if (current != null) {
                links.set(wifiInfo, null);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Patch 128: true when the extra AP identity fields are
     * absent, empty, or exactly the fake BSSID given. A
     * field that exists but cannot be read answers false.
     */
    public static boolean wifiExtraIdentityNeutral(WifiInfo wifiInfo,
            String fakeBssid) {
        try {
            java.lang.reflect.Field mld =
                    WifiInfo.class.getDeclaredField("mApMldMacAddress");
            mld.setAccessible(true);
            Object value = mld.get(wifiInfo);
            if (value != null && (fakeBssid == null
                    || !fakeBssid.equalsIgnoreCase(
                            String.valueOf(value)))) {
                return false;
            }
        } catch (NoSuchFieldException ignored) {
            // Field absent on this version: nothing to leak.
        } catch (Throwable ignored) {
            return false;
        }
        try {
            java.lang.reflect.Field links = WifiInfo.class
                    .getDeclaredField("mAffiliatedMloLinks");
            links.setAccessible(true);
            Object current = links.get(wifiInfo);
            if (current instanceof List
                    && !((List<?>) current).isEmpty()) {
                return false;
            }
            if (current != null && !(current instanceof List)) {
                return false;
            }
        } catch (NoSuchFieldException ignored) {
        } catch (Throwable ignored) {
            return false;
        }
        return true;
    }

    /** True only when mIpAddress reads back 0.0.0.0. */
    private static boolean wifiIpIsZero(WifiInfo wifiInfo) {
        Object value = wifiFieldValue(wifiInfo, "mIpAddress");
        return value instanceof InetAddress
                && "0.0.0.0".equals(
                        ((InetAddress) value).getHostAddress());
    }

    /** True only when the int field reads back the value. */
    private static boolean wifiIntFieldEquals(WifiInfo wifiInfo,
                                              String name, int wanted) {
        try {
            java.lang.reflect.Field field =
                    WifiInfo.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.getInt(wifiInfo) == wanted;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Object wifiFieldValue(WifiInfo wifiInfo, String name) {
        try {
            java.lang.reflect.Field field =
                    WifiInfo.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(wifiInfo);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean wifiFieldIsNeutral(WifiInfo wifiInfo,
                                              String name) {
        // Null is neutral. A field that cannot be read back
        // is not proof of neutral, so it answers false and
        // the caller uses the stronger fallback.
        try {
            java.lang.reflect.Field field =
                    WifiInfo.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(wifiInfo) == null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String gatewayOf(String ip) {
        int lastDot = ip.lastIndexOf('.');
        if (lastDot < 0) {
            return ip;
        }
        return ip.substring(0, lastDot + 1) + "1";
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
            // Patch 126 item 1.11: before the profile loads
            // the scrub below would derive an SSID and MAC
            // from the empty holder. Null is the normal no
            // connection answer and leaks nothing; the guest
            // asks again after bind and gets the profile.
            if (!VirtualUserSettings.isIdentityReady()) {
                Patch126Marker.mark("EarlyWifi.null", "EMPTY",
                        "getConnectionInfo pre profile");
                Patch127Marker.mark("EarlyWifi.null", "EMPTY",
                        "getConnectionInfo pre profile");
                return null;
            }
            WifiInfo wifiInfo;
            try {
                wifiInfo = (WifiInfo) method.invoke(who, args);
            } catch (Throwable t) {
                Patch127Marker.mark("EarlyWifi.fallback", "EMPTY",
                        "getConnectionInfo real call failed");
                return null;
            }
            // S3-D15: the real service may return null; every
            // reflection line below would NPE on it.
            if (wifiInfo == null) {
                return null;
            }
            // Per-user MAC (Patch 21): the profile value when set,
            // otherwise the per-user derived MAC — never the fixed
            // shared constant, and never the real MAC. This agrees
            // with the Pine NetworkInterface hook and the /sys file.
            String mac = VirtualUserSettings.effectiveMacAddress();
            // Patch 110 item 5: BSSID is the ACCESS POINT, not this
            // device — report the same fake AP BSSID the scan list
            // and saved network use (fakeScanBssid(0)), so every
            // Wi-Fi path agrees. The device MAC stays in mMacAddress.
            // Patch 127: fail closed. If any identity setter
            // fails, the real SSID or BSSID would ride back
            // on this object; null is the normal no
            // connection answer and leaks nothing.
            String ssid;
            try {
                BRWifiInfo.get(wifiInfo)._set_mBSSID(
                        VirtualUserSettings.fakeScanBssid(0));
                BRWifiInfo.get(wifiInfo)._set_mMacAddress(mac);
                // Per-user network name from the profile when set, otherwise
                // the long-standing fake name.
                ssid = VirtualUserSettings.fakeSavedSsid(); // Patch 112: no BlackBox_Wifi tell
                BRWifiInfo.get(wifiInfo)._set_mWifiSsid(BRWifiSsid.get().createFromAsciiEncoded(ssid));
            } catch (Throwable t) {
                Patch127Marker.mark("EarlyWifi.fallback", "EMPTY",
                        "getConnectionInfo scrub failed "
                                + t.getClass().getSimpleName());
                return null;
            }
            Patch127Marker.mark("EarlyWifi.served", "PROFILE",
                    "getConnectionInfo ssid=" + ssid);
            // Patch 111 item 2: deterministic per-profile signal
            // values (the real link speed / frequency / RSSI are
            // per-router fingerprints that contradict the fake AP).
            applyWifiSignalValues(wifiInfo);
            // Patch 128: MLO fields name the real AP MAC.
            // Verify too; unverified means null, never real.
            scrubWifiExtraIdentity(wifiInfo,
                    VirtualUserSettings.fakeScanBssid(0));
            if (!wifiExtraIdentityNeutral(wifiInfo,
                    VirtualUserSettings.fakeScanBssid(0))) {
                Patch128Marker.mark("EarlyWifi.fallback", "EMPTY",
                        "getConnectionInfo MLO scrub unverified");
                return null;
            }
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
                // Patch 39: a PROFILE line must not hide this — the
                // classifier matches the (faked) MAC/SSID in the
                // WifiInfo even when the IP set above failed, so
                // record the failure explicitly as ERROR.
                HookAudit.recordPine("IWifiManagerProxy.getConnectionInfo", "ERROR",
                        "mIpAddress reflection failed; real local IP visible");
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
     * Fake nearby Wi-Fi scan results (Patch 22): per-user SSIDs/BSSIDs
     * from VirtualUserSettings, so the clone sees networks instead of
     * the identical-empty fingerprint — and the real routers'
     * BSSIDs/SSIDs never leak. ScanResult's fields (SSID/BSSID/
     * capabilities/level/frequency/timestamp) are public; its no-arg
     * constructor is package-private in the SDK 28 stubs, so it is
     * built by reflection — the same pattern ITelephonyManagerProxy
     * uses for CellIdentityGsm and IConnectivityManagerProxy for
     * LinkProperties. Any failure falls back to the old empty slice,
     * never to the real scan results.
     */
    private static ScanResult newScanResult() throws Exception {
        Constructor<ScanResult> ctor = ScanResult.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        return ctor.newInstance();
    }

    private static Object buildFakeScanResults() {
        // Patch 126 item 1.11: no derived scan list before
        // the profile loads.
        if (!VirtualUserSettings.isIdentityReady()) {
            Patch126Marker.mark("EarlyWifi.null", "EMPTY",
                    "scan results pre profile");
            Patch127Marker.mark("EarlyWifi.null", "EMPTY",
                    "scan results pre profile");
            return ParceledListSliceCompat.create(new ArrayList<>());
        }
        try {
            List<String> ssids = VirtualUserSettings.fakeScanSsids();
            if (ssids == null || ssids.isEmpty()) {
                return ParceledListSliceCompat.create(new ArrayList<>());
            }
            // Patch 111 item 2: scan[0] is the connected AP
            // (fakeScanBssid(0)), so its level/frequency are the
            // same deterministic values getConnectionInfo reports;
            // the other two stay weaker 2.4 GHz neighbours.
            int connectedRssi = VirtualUserSettings.effectiveWifiRssiDbm();
            int connectedFreq = VirtualUserSettings.effectiveWifiFrequencyMhz();
            int[] levels = new int[]{connectedRssi,
                    Math.max(-85, connectedRssi - 12),
                    Math.max(-90, connectedRssi - 21)};
            int[] frequencies = new int[]{connectedFreq,
                    connectedFreq == 2437 ? 2412 : 2437,
                    connectedFreq == 2462 ? 2412 : 2462};
            long timestamp = SystemClock.elapsedRealtimeNanos();
            List<ScanResult> results = new ArrayList<>();
            int count = Math.min(ssids.size(), 3);
            for (int i = 0; i < count; i++) {
                String ssid = ssids.get(i);
                if (ssid == null || ssid.isEmpty()) {
                    continue;
                }
                ScanResult result = newScanResult();
                result.SSID = ssid;
                result.BSSID = VirtualUserSettings.fakeScanBssid(i);
                result.capabilities = "[WPA2-PSK-CCMP][ESS]";
                result.level = levels[i];
                result.frequency = frequencies[i];
                result.timestamp = timestamp;
                results.add(result);
            }
            return ParceledListSliceCompat.create(results);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to build fake scan results; returning empty slice", t);
            try {
                return ParceledListSliceCompat.create(new ArrayList<>());
            } catch (Throwable t2) {
                // ParceledListSliceCompat itself failed; there is no
                // safe slice to return, so let the caller see null
                // rather than the real scan results.
                Log.w(TAG, "Failed to build even the empty scan slice", t2);
                return null;
            }
        }
    }

    /**
     * Fake saved network (Patch 22): one WifiConfiguration for the
     * profile SSID, so the clone has a saved network instead of the
     * identical-empty fingerprint. WifiConfiguration's public
     * constructor and SSID/BSSID/status fields are public API; no
     * hidden member (e.g. mIpConfiguration) is touched. SSIDs are
     * stored quoted. Any failure falls back to the old empty slice.
     */
    private static Object buildFakeSavedNetwork() {
        if (!VirtualUserSettings.isIdentityReady()) {
            Patch126Marker.mark("EarlyWifi.null", "EMPTY",
                    "saved networks pre profile");
            Patch127Marker.mark("EarlyWifi.null", "EMPTY",
                    "saved networks pre profile");
            return ParceledListSliceCompat.create(new ArrayList<>());
        }
        try {
            String ssid = VirtualUserSettings.fakeSavedSsid();
            if (ssid == null || ssid.isEmpty()) {
                return ParceledListSliceCompat.create(new ArrayList<>());
            }
            WifiConfiguration config = new WifiConfiguration();
            config.SSID = "\"" + ssid + "\"";
            config.BSSID = VirtualUserSettings.fakeScanBssid(0);
            config.status = WifiConfiguration.Status.ENABLED;
            List<WifiConfiguration> list = new ArrayList<>();
            list.add(config);
            return ParceledListSliceCompat.create(list);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to build fake saved network; returning empty slice", t);
            try {
                return ParceledListSliceCompat.create(new ArrayList<>());
            } catch (Throwable t2) {
                Log.w(TAG, "Failed to build even the empty saved-network slice", t2);
                return null;
            }
        }
    }

    /**
     * Saved Wi-Fi networks (Patch 22): one fake saved network for
     * the profile SSID (see buildFakeSavedNetwork), so the phone's
     * real home SSIDs never leak and the clone does not report the
     * identical-empty fingerprint.
     * getPrivilegedConfiguredNetworks is the system-only variant; a
     * name that does not exist on this version simply never matches.
     */
    @ProxyMethod("getConfiguredNetworks")
    public static class GetConfiguredNetworks extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 19 (S3-D1): the declared return type is
            // ParceledListSlice, not List — a bare ArrayList made the
            // caller throw ClassCastException. (Patch 21 hotfix: the
            // slice is built through ParceledListSliceCompat — the
            // class itself is hidden from the SDK 28 stubs.)
            return buildFakeSavedNetwork();
        }
    }

    @ProxyMethod("getPrivilegedConfiguredNetworks")
    public static class GetPrivilegedConfiguredNetworks extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 19 (S3-D1): same ParceledListSlice fix as above
            // (Patch 21 hotfix: built through ParceledListSliceCompat).
            return buildFakeSavedNetwork();
        }
    }

    /**
     * Nearby Wi-Fi scan results (Patch 22): 2-3 fake results built
     * from the per-user SSIDs/BSSIDs (see buildFakeScanResults), so
     * the clone sees networks instead of the identical-empty
     * fingerprint. The real route is WifiManager.getScanResults() ->
     * IWifiManager.getScanResults(), whose declared return type is
     * ParceledListSlice. The clone sees no real networks around it,
     * so the real routers' BSSIDs/SSIDs never leak.
     */
    @ProxyMethod("getScanResults")
    public static class GetScanResults extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // (Patch 21 hotfix: built through ParceledListSliceCompat —
            // the class is hidden from the SDK 28 stubs.)
            return buildFakeScanResults();
        }
    }

    /**
     * Single-scan results (Patch 39): WifiManager.getSingleScanResults()
     * (public API, API 30+) routes to IWifiManager.getSingleScanResults(),
     * not to IWifiScanner — the old scanner hook for this name was dead
     * (see IWifiScannerProxy) and this name was never moved here with
     * getScanResults, so a caller got the REAL scan results. Same fake
     * list as getScanResults (see buildFakeScanResults).
     */
    @ProxyMethod("getSingleScanResults")
    public static class GetSingleScanResults extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return buildFakeScanResults();
        }
    }

    /**
     * Factory MAC addresses (Patch 39): WifiManager.getFactoryMacAddresses()
     * (public API, API 30+) routes to IWifiManager.getFactoryMacAddresses()
     * and returns the phone's REAL factory MACs — the name appeared
     * nowhere in the repo. One-element array with the profile MAC
     * (VirtualUserSettings.effectiveMacAddress(), the same value
     * getConnectionInfo reports), never the real factory MACs.
     */
    @ProxyMethod("getFactoryMacAddresses")
    public static class GetFactoryMacAddresses extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (!VirtualUserSettings.isIdentityReady()) {
                    Patch127Marker.mark("EarlyWifi.null", "EMPTY",
                            "factory mac pre profile");
                    return new String[]{"02:00:00:00:00:00"};
                }
                return new String[]{VirtualUserSettings.effectiveMacAddress()};
            } catch (Throwable t) {
                // Fail closed: never fall through to the real factory
                // MACs — the fixed fake MAC is still a fake.
                Log.w(TAG, "getFactoryMacAddresses failed; returning fixed fake MAC", t);
                return new String[]{VirtualUserSettings.DEFAULT_FAKE_MAC};
            }
        }
    }

    /**
     * DHCP info (Patch 21, S3-D12): the real DHCP reply carries
     * the real local IP, gateway and DNS servers. The fake reply
     * is built from the profile IP, so it agrees with WifiInfo,
     * NetworkInterface and ConnectivityManager on the same
     * per-user address. Android stores these as little-endian
     * ints, which is what the ip2Int helper below produces.
     */
    @ProxyMethod("getDhcpInfo")
    public static class GetDhcpInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 39: fail closed (ISubProxy style) — an exception
            // above used to reach the dispatcher, which runs the REAL
            // call and leaks the real local IP / gateway / DNS.
            try {
                // Patch 94: the real DHCP reply's DNS servers — read
                // ONLY dns1/dns2 (network config, not identity; the
                // system resolver already uses them). The real IP /
                // gateway / server address are never used and never
                // returned. If the real call fails, dns1/dns2 stay the
                // gateway (the old behaviour).
                int realDns1 = 0;
                int realDns2 = 0;
                try {
                    Object realResult = method.invoke(who, args);
                    if (realResult instanceof DhcpInfo) {
                        DhcpInfo realDhcp = (DhcpInfo) realResult;
                        realDns1 = realDhcp.dns1;
                        realDns2 = realDhcp.dns2;
                    }
                } catch (Throwable ignored) {
                    // Real DHCP unreadable — gateway-only DNS stands.
                }
                String ip = VirtualUserSettings.effectiveLocalIp(VirtualUserSettings.getLocalIp());
                String gateway = gatewayOf(ip);
                int gatewayInt = GetConnectionInfo.ip2Int(gateway);
                DhcpInfo dhcp = new DhcpInfo();
                dhcp.ipAddress = GetConnectionInfo.ip2Int(ip);
                dhcp.gateway = gatewayInt;
                dhcp.netmask = GetConnectionInfo.ip2Int("255.255.255.0");
                // Patch 111 item 5: DNS order aligned with
                // LinkProperties (Patch 94 rule): the REAL DNS
                // servers first (they are the ones proven to work —
                // a fake gateway DNS broke Chromium/WebView,
                // Diagnostics #30), the profile gateway appended
                // after them. DhcpInfo has only two slots, so:
                // dns1 = real primary (else real secondary, else
                // gateway), dns2 = gateway when a real server took
                // dns1, else gateway again. Real DNS is NEVER
                // removed when it exists.
                int realPrimary = realDns1 != 0 ? realDns1 : realDns2;
                if (realPrimary != 0 && realPrimary != gatewayInt) {
                    dhcp.dns1 = realPrimary;
                    dhcp.dns2 = gatewayInt;
                } else {
                    dhcp.dns1 = gatewayInt;
                    dhcp.dns2 = gatewayInt;
                }
                dhcp.serverAddress = gatewayInt;
                dhcp.leaseDuration = 86400;
                return dhcp;
            } catch (Throwable t) {
                Log.w(TAG, "getDhcpInfo failed; returning fixed fake DHCP info", t);
                try {
                    String gateway = gatewayOf(VirtualUserSettings.DEFAULT_FAKE_IP);
                    DhcpInfo dhcp = new DhcpInfo();
                    dhcp.ipAddress = GetConnectionInfo.ip2Int(VirtualUserSettings.DEFAULT_FAKE_IP);
                    dhcp.gateway = GetConnectionInfo.ip2Int(gateway);
                    dhcp.netmask = GetConnectionInfo.ip2Int("255.255.255.0");
                    dhcp.dns1 = GetConnectionInfo.ip2Int(gateway);
                    dhcp.dns2 = GetConnectionInfo.ip2Int(gateway);
                    dhcp.serverAddress = GetConnectionInfo.ip2Int(gateway);
                    dhcp.leaseDuration = 86400;
                    return dhcp;
                } catch (Throwable t2) {
                    // No fake address can be built at all — an
                    // all-zero DhcpInfo (0.0.0.0) is still not the
                    // real DHCP reply.
                    Log.w(TAG, "Failed to build even the fixed fake DHCP info", t2);
                    return new DhcpInfo();
                }
            }
        }
    }

    /**
     * Privileged connected network (Patch 21, S3-D12): the real
     * WifiConfiguration would leak the real SSID/BSSID, so the
     * clone reports no privileged network. Null is a normal
     * answer (no connected network), so apps handle it.
     */
    @ProxyMethod("getPrivilegedConnectedNetwork")
    public static class GetPrivilegedConnectedNetwork extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return null;
        }
    }
}
