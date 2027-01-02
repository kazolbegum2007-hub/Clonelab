package top.niunaijun.blackbox.fake.hook;

import android.net.IpPrefix;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.RouteInfo;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiInfo;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Patch 111 item 2 (second half): NetworkCallback delivery scrub.
 *
 * <p>Why getters, not the callback binder: deliveries
 * (onCapabilitiesChanged / onLinkPropertiesChanged) arrive as
 * parcel copies through the app's INetworkCallback stub, bypassing
 * IConnectivityManagerProxy's return path (Patch 110 NOT_DONE).
 * Wrapping that binder would break unregisterNetworkCallback
 * matching (the system identifies a callback by its binder), and
 * re-marshalling the delivery parcel guesses at AIDL parcel
 * layout (presence flags differ by compiler version) — both can
 * break connectivity callbacks, which call setup depends on.
 *
 * <p>Instead the delivered objects are scrubbed at READ time:
 * Pine hooks on the WifiInfo and LinkProperties getters return
 * the same profile values every other path reports (profile
 * SSID/BSSID/MAC/IP + Patch 111 signal values; profile link
 * address, Patch 94 DNS order — real servers first, gateway
 * appended, real DNS never removed — and profile-gateway
 * routes). Registration, unregistration and delivery itself are
 * never touched; no object is mutated. Honest limit: an app
 * reading the delivered objects' private fields by reflection
 * still sees the real values (NOT_DONE).
 *
 * <p>Re-entrancy guard: our own fake-building code
 * (IConnectivityManagerProxy.fakeLinkProperties and friends)
 * reads the REAL getters to build its fake; it sets the guard
 * around those reads so the hooks pass through there. Without
 * the guard the fake would be built from already-faked lists
 * and route removal would silently fail.
 *
 * <p>Every hook is fail-open: any failure leaves the real getter
 * result in place. Install records its own HookHealth line via
 * the caller; values resolve at call time from the loaded
 * profile (hooks install before the profile loads).
 */
public final class Patch111NetworkCallbackHook {
    private static final String TAG = "Patch111NetworkCallbackHook";

    private static volatile boolean sInstalled;

    private static final ThreadLocal<Boolean> sGuard =
            new ThreadLocal<Boolean>();

    // Patch 127: sentinel for a hook answer of null itself
    // (a plain null return from a value supplier means keep
    // the real result, which is wrong for an early BSSID).
    private static final Object NULL_RESULT = new Object();

    private Patch111NetworkCallbackHook() {
    }

    /** Our own fake-building reads must see the real getters. */
    public static void enterGuard() {
        sGuard.set(Boolean.TRUE);
    }

    public static void exitGuard() {
        sGuard.remove();
    }

    private static boolean guarded() {
        return Boolean.TRUE.equals(sGuard.get());
    }

    public static synchronized void install() {
        if (sInstalled) {
            return;
        }
        sInstalled = true;
        // Patch207Fix12: safe callback scrub parts. Getter
        // hooks stay; WifiInfo/NetworkInfo/NetworkCapabilities
        // parcel copies are additionally scrubbed at
        // unparcel (CREATOR) so field reflection and
        // writeToParcel on a callback-delivered object cannot
        // recover real SSID/BSSID/MAC/extraInfo/specifier.
        // Registration/unregistration/delivery are still
        // never touched. Patch207Fix16: extra WifiInfo
        // getters (network id, standard, security, MLO,
        // passpoint, subscription) scrubbed in the same set.
        Patch126Marker.mark("Patch207Fix12.Network",
                "BY_DESIGN", "wifi/link/caps/info scrub active");
        hookWifiInfoGetters();
        hookWifiExtraGetters207();
        hookLinkPropertiesGetters();
        hookLinkPropertiesCreator();
        hookWifiInfoCreator207();
        hookNetworkInfoCreator207();
        hookNetworkCapabilitiesCreator207();
    }

    // ------------------------------------------------------------------
    // WifiInfo getters — profile values, identical to
    // IWifiManagerProxy.getConnectionInfo + transport scrub.
    // ------------------------------------------------------------------

    // Patch 127: before the snapshot or the loader seeds
    // the holder, these getters answered values derived
    // from the empty user-0 holder (the XX placeholder).
    // Now the early answer is the neutral unknown shape a
    // disconnected WifiInfo reports, and the profile shape
    // from the first call once identity is ready.
    private static boolean wifiReady() {
        try {
            return VirtualUserSettings.isIdentityReady();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void hookWifiInfoGetters() {
        hookWifiGetter("getSSID", new WifiValue() {
            @Override
            public Object get() {
                if (!wifiReady()) {
                    return "<unknown ssid>";
                }
                String ssid = VirtualUserSettings.fakeSavedSsid(); // Patch 112: no BlackBox_Wifi tell
                // WifiInfo.getSSID() returns the quoted form.
                return "\"" + ssid + "\"";
            }
        });
        hookWifiGetter("getBSSID", new WifiValue() {
            @Override
            public Object get() {
                if (!wifiReady()) {
                    return NULL_RESULT;
                }
                return VirtualUserSettings.fakeScanBssid(0);
            }
        });
        hookWifiGetter("getMacAddress", new WifiValue() {
            @Override
            public Object get() {
                if (!wifiReady()) {
                    return "02:00:00:00:00:00";
                }
                return VirtualUserSettings.effectiveMacAddress();
            }
        });
        hookWifiGetter("getIpAddress", new WifiValue() {
            @Override
            public Object get() {
                if (!wifiReady()) {
                    return Integer.valueOf(0);
                }
                return Integer.valueOf(ipToInt(VirtualUserSettings
                        .effectiveLocalIp(VirtualUserSettings.getLocalIp())));
            }
        });
        hookWifiGetter("getLinkSpeed", new WifiValue() {
            @Override
            public Object get() {
                if (!wifiReady()) {
                    return Integer.valueOf(-1);
                }
                return Integer.valueOf(
                        VirtualUserSettings.effectiveWifiLinkSpeedMbps());
            }
        });
        hookWifiGetter("getTxLinkSpeedMbps", new WifiValue() {
            @Override
            public Object get() {
                if (!wifiReady()) {
                    return Integer.valueOf(-1);
                }
                return Integer.valueOf(
                        VirtualUserSettings.effectiveWifiTxLinkSpeedMbps());
            }
        });
        hookWifiGetter("getRxLinkSpeedMbps", new WifiValue() {
            @Override
            public Object get() {
                if (!wifiReady()) {
                    return Integer.valueOf(-1);
                }
                return Integer.valueOf(
                        VirtualUserSettings.effectiveWifiRxLinkSpeedMbps());
            }
        });
        hookWifiGetter("getFrequency", new WifiValue() {
            @Override
            public Object get() {
                if (!wifiReady()) {
                    return Integer.valueOf(-1);
                }
                return Integer.valueOf(
                        VirtualUserSettings.effectiveWifiFrequencyMhz());
            }
        });
        hookWifiGetter("getRssi", new WifiValue() {
            @Override
            public Object get() {
                if (!wifiReady()) {
                    return Integer.valueOf(-127);
                }
                return Integer.valueOf(
                        VirtualUserSettings.effectiveWifiRssiDbm());
            }
        });
        // Patch 127: WifiInfo.toString embeds SSID, BSSID,
        // MAC and IP in one string; a summary keeps every
        // channel in agreement with the getters above.
        hookWifiGetter("toString", new WifiValue() {
            @Override
            public Object get() {
                if (!wifiReady()) {
                    return "SSID: <unknown ssid>, BSSID: null"
                            + ", MAC: 02:00:00:00:00:00"
                            + ", IP: 0.0.0.0";
                }
                return "SSID: \"" + VirtualUserSettings.fakeSavedSsid()
                        + "\", BSSID: "
                        + VirtualUserSettings.fakeScanBssid(0)
                        + ", MAC: "
                        + VirtualUserSettings.effectiveMacAddress()
                        + ", IP: " + VirtualUserSettings
                                .effectiveLocalIp(
                                        VirtualUserSettings.getLocalIp());
            }
        });
    }

    // Patch207Fix16: remaining identity-carrying WifiInfo
    // getters. Values agree with the profile shape served
    // elsewhere (saved-network id 0, WPA2-PSK scan
    // capabilities, profile frequency band, fake BSSID as
    // MLO MAC); unknown-shape answers (standard, max link
    // speeds, passpoint, subscription) are the empty value
    // a network without them reports. Absent methods on
    // older Android are skipped by hookWifiGetter.
    private static void hookWifiExtraGetters207() {
        hookWifiGetter("getNetworkId", new WifiValue() {
            @Override public Object get() {
                return Integer.valueOf(wifiReady() ? 0 : -1);
            }
        });
        hookWifiGetter("getHiddenSSID", new WifiValue() {
            @Override public Object get() {
                return Boolean.FALSE;
            }
        });
        hookWifiGetter("getSupplicantState", new WifiValue() {
            @Override public Object get() {
                return wifiReady() ? SupplicantState.COMPLETED
                        : SupplicantState.DISCONNECTED;
            }
        });
        hookWifiGetter("getWifiStandard", new WifiValue() {
            @Override public Object get() {
                return Integer.valueOf(0);
            }
        });
        hookWifiGetter("getMaxSupportedTxLinkSpeedMbps",
                new WifiValue() {
            @Override public Object get() {
                return Integer.valueOf(-1);
            }
        });
        hookWifiGetter("getMaxSupportedRxLinkSpeedMbps",
                new WifiValue() {
            @Override public Object get() {
                return Integer.valueOf(-1);
            }
        });
        hookWifiGetter("is24GHz", new WifiValue() {
            @Override public Object get() {
                return Boolean.valueOf(wifiReady()
                        && VirtualUserSettings
                                .effectiveWifiFrequencyMhz() < 2500);
            }
        });
        hookWifiGetter("is5GHz", new WifiValue() {
            @Override public Object get() {
                int f = VirtualUserSettings
                        .effectiveWifiFrequencyMhz();
                return Boolean.valueOf(wifiReady()
                        && f >= 4900 && f < 5900);
            }
        });
        hookWifiGetter("is6GHz", new WifiValue() {
            @Override public Object get() {
                return Boolean.valueOf(wifiReady()
                        && VirtualUserSettings
                                .effectiveWifiFrequencyMhz() >= 5900);
            }
        });
        hookWifiGetter("getCurrentSecurityType", new WifiValue() {
            @Override public Object get() {
                // SECURITY_TYPE_PSK, matching the fake scan
                // capabilities [WPA2-PSK-CCMP][ESS].
                return Integer.valueOf(wifiReady() ? 2 : 0);
            }
        });
        hookWifiGetter("getSubscriptionId", new WifiValue() {
            @Override public Object get() {
                return Integer.valueOf(-1);
            }
        });
        hookWifiGetter("getPasspointFqdn", new WifiValue() {
            @Override public Object get() {
                return NULL_RESULT;
            }
        });
        hookWifiGetter("getPasspointProviderFriendlyName",
                new WifiValue() {
            @Override public Object get() {
                return NULL_RESULT;
            }
        });
        hookWifiGetter("getApMldMacAddress", new WifiValue() {
            @Override public Object get() {
                if (!wifiReady()) {
                    return NULL_RESULT;
                }
                try {
                    Class<?> macClass =
                            Class.forName("android.net.MacAddress");
                    return macClass.getMethod("fromString",
                            String.class).invoke(null,
                            VirtualUserSettings.fakeScanBssid(0));
                } catch (Throwable ignored) {
                    return NULL_RESULT;
                }
            }
        });
        hookWifiGetter("getAffiliatedMloLinks", new WifiValue() {
            @Override public Object get() {
                return new ArrayList<Object>();
            }
        });
        hookWifiGetter("getMloLinkId", new WifiValue() {
            @Override public Object get() {
                return Integer.valueOf(-1);
            }
        });
        // AuditFix VER-01 (Phase10 repair): real AP information
        // elements must not reach the guest via the getter either.
        hookWifiGetter("getInformationElements", new WifiValue() {
            @Override public Object get() {
                return new ArrayList<Object>();
            }
        });
        Patch126Marker.mark("Patch207Fix16.WifiExtra",
                "BY_DESIGN", "extra wifi getters scrubbed");
    }

    private interface WifiValue {
        Object get();
    }

    private static void hookWifiGetter(final String methodName,
            final WifiValue value) {
        try {
            Method method = WifiInfo.class.getMethod(methodName);
            Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        if (guarded()
                                || !(callFrame.thisObject instanceof WifiInfo)) {
                            return;
                        }
                        Object fake = value.get();
                        if (fake == NULL_RESULT) {
                            callFrame.setResult(null);
                            Patch127Marker.mark(
                                    "WifiGetter.null", "EMPTY",
                                    methodName + " pre profile");
                        } else if (fake != null) {
                            callFrame.setResult(fake);
                            boolean ready = wifiReady();
                            HookAudit.recordPine(
                                    "Pine.WifiInfo." + methodName,
                                    ready ? "PROFILE" : "EMPTY",
                                    String.valueOf(fake));
                            Patch127Marker.mark(
                                    ready ? "WifiGetter.served"
                                            : "WifiGetter.fallback",
                                    ready ? "PROFILE" : "EMPTY",
                                    methodName + " "
                                            + String.valueOf(fake));
                        }
                    } catch (Throwable ignored) {
                        // Patch 127: fail neutral, not real. A
                        // supplier failure must not hand back
                        // the real SSID, BSSID or MAC.
                        try {
                            Object neutral = neutralWifiValue(methodName);
                            if (neutral == NULL_RESULT) {
                                callFrame.setResult(null);
                            } else if (neutral != null) {
                                callFrame.setResult(neutral);
                            }
                            Patch127Marker.mark(
                                    "WifiGetter.fallback", "EMPTY",
                                    methodName + " supplier failed");
                        } catch (Throwable ignoredAgain) {
                        }
                    }
                }
            });
        } catch (Throwable e) {
            // Absent on this Android version (e.g. TX/RX speed
            // before API 29): skipped, never fatal.
            Slog.w(TAG, "hook WifiInfo." + methodName + " skipped: " + e);
            if (!(e instanceof NoSuchMethodException)) {
                HookAudit.noteInstallFailure("WifiInfo." + methodName);
            }
        }
    }

    private static Object neutralWifiValue(String methodName) {
        if ("getSSID".equals(methodName)) {
            return "<unknown ssid>";
        }
        if ("getBSSID".equals(methodName)) {
            return NULL_RESULT;
        }
        if ("getMacAddress".equals(methodName)) {
            return "02:00:00:00:00:00";
        }
        if ("getIpAddress".equals(methodName)) {
            return Integer.valueOf(0);
        }
        if ("getRssi".equals(methodName)) {
            return Integer.valueOf(-127);
        }
        if ("toString".equals(methodName)) {
            return "SSID: <unknown ssid>, BSSID: null"
                    + ", MAC: 02:00:00:00:00:00, IP: 0.0.0.0";
        }
        // Patch207Fix16: neutral shapes for the extra getters.
        if ("getHiddenSSID".equals(methodName)
                || "is24GHz".equals(methodName)
                || "is5GHz".equals(methodName)
                || "is6GHz".equals(methodName)) {
            return Boolean.FALSE;
        }
        if ("getSupplicantState".equals(methodName)) {
            return SupplicantState.DISCONNECTED;
        }
        if ("getPasspointFqdn".equals(methodName)
                || "getPasspointProviderFriendlyName"
                        .equals(methodName)
                || "getApMldMacAddress".equals(methodName)) {
            return NULL_RESULT;
        }
        if ("getAffiliatedMloLinks".equals(methodName)
                || "getInformationElements".equals(methodName)) {
            return new ArrayList<Object>();
        }
        if ("getWifiStandard".equals(methodName)
                || "getCurrentSecurityType".equals(methodName)) {
            return Integer.valueOf(0);
        }
        return Integer.valueOf(-1);
    }

    /** Little-endian int form WifiInfo.getIpAddress() reports. */
    private static int ipToInt(String ip) {
        String[] parts = ip.split("\\.");
        int result = 0;
        for (int i = 0; i < parts.length && i < 4; i++) {
            result |= (Integer.parseInt(parts[i]) & 0xFF) << (8 * i);
        }
        return result;
    }

    // ------------------------------------------------------------------
    // LinkProperties getters — afterCall rebuilds from the real
    // result (DNS keeps the real servers; see class doc).
    // ------------------------------------------------------------------

    private static void hookLinkPropertiesGetters() {
        hookLinkGetter("getLinkAddresses", new LinkValue() {
            @Override
            @SuppressWarnings("unchecked")
            public Object get(Object realResult) throws Throwable {
                String ip = VirtualUserSettings.effectiveLocalIp(
                        VirtualUserSettings.getLocalIp());
                int prefix = 24;
                if (realResult instanceof List) {
                    for (Object item : (List<Object>) realResult) {
                        if (item instanceof LinkAddress
                                && ((LinkAddress) item).getAddress()
                                        instanceof Inet4Address) {
                            prefix = ((LinkAddress) item).getPrefixLength();
                            if (prefix < 0) {
                                prefix = 0;
                            } else if (prefix > 32) {
                                prefix = 32;
                            }
                            break;
                        }
                    }
                }
                List<LinkAddress> addresses = new ArrayList<LinkAddress>();
                addresses.add(newLinkAddress(parseIp(ip), prefix));
                return addresses;
            }
        });
        hookLinkGetter("getDnsServers", new LinkValue() {
            @Override
            public Object get(Object realResult) throws Throwable {
                // Patch 163 step 2b: public resolvers +
                // profile gateway; real DNS never served.
                String ip = VirtualUserSettings.effectiveLocalIp(
                        VirtualUserSettings.getLocalIp());
                InetAddress gateway = parseIp(gatewayOf(ip));
                List<InetAddress> dns = new ArrayList<InetAddress>();
                dns.add(parseIp("8.8.8.8"));
                dns.add(parseIp("1.1.1.1"));
                return dns;
            }
        });
        hookLinkGetter("getRoutes", new LinkValue() {
            @Override
            @SuppressWarnings("unchecked")
            public Object get(Object realResult) throws Throwable {
                if (!(realResult instanceof List)) {
                    return new ArrayList<RouteInfo>();
                }
                String ip = VirtualUserSettings.effectiveLocalIp(
                        VirtualUserSettings.getLocalIp());
                InetAddress gateway = parseIp(gatewayOf(ip));
                List<RouteInfo> routes = new ArrayList<RouteInfo>();
                for (Object item : (List<Object>) realResult) {
                    if (!(item instanceof RouteInfo)) {
                        continue;
                    }
                    RouteInfo route = (RouteInfo) item;
                    if (route.getGateway() != null
                            && route.getDestination() != null) {
                        if (sameFamily(route.getDestination(), gateway)) {
                            routes.add(newRouteInfo(route.getDestination(),
                                    gateway, route.getInterface()));
                        }
                        // Family mismatch: skipped, never the
                        // whole list (Patch 48 rule).
                    } else {
                        routes.add(route);
                    }
                }
                return routes;
            }
        });
        // Patch 125: the remaining identity carrying
        // LinkProperties getters. Domains, proxy, private DNS
        // name, NAT64 prefix, TCP buffer sizes and the captive
        // portal URL can name the real network, so they answer
        // null, the same value a network without them reports.
        // MTU is never served above the real value: 1500 only
        // when the real MTU is above 1500 or unknown zero, the
        // real value otherwise. DNS order above is untouched.
        hookLinkGetter("getDomains", nullLinkValue());
        hookLinkGetter("getHttpProxy", nullLinkValue());
        hookLinkGetter("getPrivateDnsServerName", nullLinkValue());
        // Patch 163 step 2b: toString embeds DNS/addresses/
        // routes; answer a profile summary instead.
        hookLinkGetter("toString", new LinkValue() {
            @Override
            public Object get(Object realResult) throws Throwable {
                String ip = VirtualUserSettings.effectiveLocalIp(
                        VirtualUserSettings.getLocalIp());
                return "LinkProperties{interface=wlan0"
                        + " linkAddresses=[" + ip + "/24]"
                        + " dnsServers=[8.8.8.8, 1.1.1.1]"
                        + " routes=[0.0.0.0/0 -> "
                        + gatewayOf(ip) + "]}";
            }
        });
        hookLinkGetter("isPrivateDnsActive", new LinkValue() {
            @Override
            public Object get(Object realResult) {
                return Boolean.FALSE;
            }
        });
        hookLinkGetter("getNat64Prefix", nullLinkValue());
        hookLinkGetter("getTcpBufferSizes", nullLinkValue());
        hookLinkGetter("getCaptivePortalApiUrl", nullLinkValue());
        hookLinkGetter("getMtu", new LinkValue() {
            @Override
            public Object get(Object realResult) {
                int real = realResult instanceof Number
                        ? ((Number) realResult).intValue() : 0;
                if (real > 1500 || real == 0) {
                    return Integer.valueOf(1500);
                }
                return null;
            }
        });
        // AuditFix VER-01 (Phase10 repair): CREATOR scrub alone
        // left these getters serving real DHCP/stacked values on
        // objects obtained outside the parcel path.
        hookLinkGetter("getDhcpServerAddress", nullLinkValue());
        hookLinkGetter("getAllLinkAddresses", new LinkValue() {
            @Override
            public Object get(Object realResult) throws Throwable {
                String ip = VirtualUserSettings.effectiveLocalIp(
                        VirtualUserSettings.getLocalIp());
                List<LinkAddress> addresses =
                        new ArrayList<LinkAddress>();
                addresses.add(newLinkAddress(parseIp(ip), 24));
                return addresses;
            }
        });
        hookLinkGetter("getAllDnsServers", new LinkValue() {
            @Override
            public Object get(Object realResult) throws Throwable {
                List<InetAddress> dns = new ArrayList<InetAddress>();
                dns.add(parseIp("8.8.8.8"));
                dns.add(parseIp("1.1.1.1"));
                return dns;
            }
        });
        hookLinkGetter("getAllRoutes", new LinkValue() {
            @Override
            public Object get(Object realResult) throws Throwable {
                String ip = VirtualUserSettings.effectiveLocalIp(
                        VirtualUserSettings.getLocalIp());
                List<RouteInfo> routes = new ArrayList<RouteInfo>();
                routes.add(newRouteInfo(newIpPrefix("0.0.0.0/0"),
                        parseIp(gatewayOf(ip)), "wlan0"));
                return routes;
            }
        });
    }

    private static LinkValue nullLinkValue() {
        return new LinkValue() {
            @Override
            public Object get(Object realResult) {
                return NULL_RESULT;
            }
        };
    }

    // Patch 125 audit labels, honest about mixed values. DNS
    // before the profile loads is the real servers only, so it
    // reads REAL. After load it is real servers plus the
    // profile gateway by design, so it reads BY_DESIGN with
    // the dns token in the value. Routes keep real
    // destinations with a profile gateway, also BY_DESIGN.
    // Null scrub getters read FAKE and the capped MTU reads
    // BY_DESIGN because the cap derives from the real value.
    private static String linkLabel(String methodName) {
        if ("getDnsServers".equals(methodName)) {
            return "FAKE";
        }
        if ("getRoutes".equals(methodName)
                || "getMtu".equals(methodName)) {
            return "BY_DESIGN";
        }
        if ("getDomains".equals(methodName)
                || "getHttpProxy".equals(methodName)
                || "getPrivateDnsServerName".equals(methodName)
                || "isPrivateDnsActive".equals(methodName)
                || "getNat64Prefix".equals(methodName)
                || "getTcpBufferSizes".equals(methodName)
                || "getCaptivePortalApiUrl".equals(methodName)) {
            return "FAKE";
        }
        return "PROFILE";
    }

    private static String linkValuePreview(
            String methodName, Object fake) {
        if ("getDnsServers".equals(methodName)) {
            return "dns=public+gw " + String.valueOf(fake);
        }
        if ("getRoutes".equals(methodName)) {
            return "routes=real-dest+profile-gw "
                    + String.valueOf(fake);
        }
        return String.valueOf(fake);
    }

    private interface LinkValue {
        /** Null = keep the real result (fail-open). */
        Object get(Object realResult) throws Throwable;
    }

    private static void hookLinkGetter(final String methodName,
            final LinkValue value) {
        try {
            // Patch 125: some getters are hidden or post SDK 28,
            // so the declared method walk is the fallback. An
            // absent getter is a skip, never a failure.
            Method method;
            try {
                method = LinkProperties.class.getMethod(methodName);
            } catch (NoSuchMethodException e) {
                method = LinkProperties.class
                        .getDeclaredMethod(methodName);
            }
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        if (guarded()
                                || !(callFrame.thisObject
                                        instanceof LinkProperties)) {
                            return;
                        }
                        Object fake = value.get(callFrame.getResult());
                        if (fake == NULL_RESULT) {
                            callFrame.setResult(null);
                            HookAudit.recordPine(
                                    "Pine.LinkProperties." + methodName,
                                    linkLabel(methodName), "null");
                        } else if (fake != null) {
                            callFrame.setResult(fake);
                            HookAudit.recordPine(
                                    "Pine.LinkProperties." + methodName,
                                    linkLabel(methodName),
                                    linkValuePreview(methodName, fake));
                        }
                    } catch (Throwable ignored) {
                        // Patch 163: fail closed, never real.
                        try {
                            callFrame.setResult(
                                    neutralLinkValue(methodName));
                        } catch (Throwable ignoredAgain) {
                        }
                    }
                }
            });
        } catch (Throwable e) {
            Slog.w(TAG, "hook LinkProperties." + methodName
                    + " skipped: " + e);
            if (!(e instanceof NoSuchMethodException)) {
                HookAudit.noteInstallFailure(
                        "LinkProperties." + methodName);
            }
        }
    }

    private static Object neutralLinkValue(String methodName) {
        if ("getDnsServers".equals(methodName)
                || "getLinkAddresses".equals(methodName)
                || "getRoutes".equals(methodName)
                || "getAllLinkAddresses".equals(methodName)
                || "getAllRoutes".equals(methodName)
                || "getAllDnsServers".equals(methodName)) {
            return new ArrayList<Object>();
        }
        if ("isPrivateDnsActive".equals(methodName)
                || "isWakeOnLanSupported".equals(methodName)) {
            return Boolean.FALSE;
        }
        if ("getMtu".equals(methodName)) {
            return Integer.valueOf(1500);
        }
        if ("toString".equals(methodName)) {
            return "LinkProperties{}";
        }
        return null;
    }

    /**
     * Patch 163 step 2b: scrub identity fields on every
     * LinkProperties unparcelled in the guest, so field
     * reflection / writeToParcel cannot recover real DNS,
     * domains or private-DNS name from a callback object.
     */
    private static void hookLinkPropertiesCreator() {
        try {
            java.lang.reflect.Field creatorField =
                    LinkProperties.class.getField("CREATOR");
            Object creator = creatorField.get(null);
            Method create = creator.getClass().getMethod(
                    "createFromParcel", android.os.Parcel.class);
            Pine.hook(create, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        if (!(result instanceof LinkProperties)) {
                            return;
                        }
                        String ip = VirtualUserSettings
                                .effectiveLocalIp(
                                        VirtualUserSettings
                                                .getLocalIp());
                        List<InetAddress> dns =
                                new ArrayList<InetAddress>();
                        dns.add(parseIp("8.8.8.8"));
                        dns.add(parseIp("1.1.1.1"));
                        List<LinkAddress> addresses =
                                new ArrayList<LinkAddress>();
                        addresses.add(newLinkAddress(
                                parseIp(ip), 24));
                        List<RouteInfo> routes =
                                new ArrayList<RouteInfo>();
                        routes.add(newRouteInfo(
                                newIpPrefix("0.0.0.0/0"),
                                parseIp(gatewayOf(ip)),
                                "wlan0"));
                        setField(result, "mDnsServers", dns);
                        setField(result, "mLinkAddresses",
                                addresses);
                        setField(result, "mRoutes", routes);
                        setField(result, "mIfaceName", "wlan0");
                        setField(result, "mDomains", null);
                        setField(result, "mPrivateDnsServerName",
                                null);
                        setField(result, "mUsePrivateDns",
                                Boolean.FALSE);
                        setField(result, "mHttpProxy", null);
                        setField(result, "mNat64Prefix", null);
                        setField(result, "mCaptivePortalApiUrl",
                                null);
                        setField(result, "mTcpBufferSizes", null);
                        // AuditFix VER-01: newer identity fields;
                        // setField is absent-field safe (catches).
                        setField(result, "mDhcpServerAddress", null);
                        clearStackedLinks(result);
                        // Read-back: scrub that did not take
                        // replaces the object with an empty
                        // LinkProperties, never the real one.
                        if (!fieldEquals(result, "mDnsServers",
                                        dns)
                                || !fieldEquals(result,
                                        "mLinkAddresses",
                                        addresses)
                                || !fieldEquals(result, "mRoutes",
                                        routes)
                                || !fieldEquals(result,
                                        "mIfaceName", "wlan0")
                                || !fieldEquals(result,
                                        "mDomains", null)
                                || !fieldEquals(result,
                                        "mPrivateDnsServerName",
                                        null)
                                || !fieldEquals(result,
                                        "mUsePrivateDns",
                                        Boolean.FALSE)
                                || !fieldEquals(result,
                                        "mHttpProxy", null)
                                || !fieldEquals(result,
                                        "mNat64Prefix", null)
                                || !fieldEquals(result,
                                        "mCaptivePortalApiUrl",
                                        null)
                                || !fieldEquals(result,
                                        "mTcpBufferSizes", null)
                                || !fieldEquals(result,
                                        "mDhcpServerAddress", null)
                                || !stackedLinksEmpty(result)) {
                            Patch126Marker.mark(
                                    "LinkCreator.scrubFail",
                                    "EMPTY",
                                    "replaced with empty");
                            Constructor<LinkProperties> ctor =
                                    LinkProperties.class
                                            .getDeclaredConstructor();
                            ctor.setAccessible(true);
                            callFrame.setResult(
                                    ctor.newInstance());
                        }
                    } catch (Throwable scrubFailed) {
                        // Fail closed: empty object + marker,
                        // never the real LinkProperties.
                        try {
                            Patch126Marker.mark(
                                    "LinkCreator.scrubFail",
                                    "EMPTY",
                                    scrubFailed.getClass()
                                            .getSimpleName());
                            Constructor<LinkProperties> ctor =
                                    LinkProperties.class
                                            .getDeclaredConstructor();
                            ctor.setAccessible(true);
                            callFrame.setResult(
                                    ctor.newInstance());
                        } catch (Throwable ignoredAgain) {
                        }
                    }
                }
            });
        } catch (Throwable e) {
            Slog.w(TAG, "hook LinkProperties.CREATOR skipped: " + e);
            if (!(e instanceof NoSuchMethodException)
                    && !(e instanceof NoSuchFieldException)) {
                HookAudit.noteInstallFailure("LinkProperties.CREATOR");
            }
        }
    }

    // Patch207Fix12: scrub a WifiInfo parcel copy in place
    // (callback transport info, getConnectionInfo result).
    // Same profile/neutral values the getters serve, written
    // to the fields so reflection/writeToParcel agree.
    // Identity read-back failure replaces the object with an
    // empty WifiInfo, never the real one.
    private static void hookWifiInfoCreator207() {
        try {
            java.lang.reflect.Field creatorField =
                    WifiInfo.class.getField("CREATOR");
            Object creator = creatorField.get(null);
            Method create = creator.getClass().getMethod(
                    "createFromParcel", android.os.Parcel.class);
            Pine.hook(create, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        if (!(result instanceof WifiInfo)) {
                            return;
                        }
                        WifiInfo wifi = (WifiInfo) result;
                        boolean ready = wifiReady();
                        String bssid = ready
                                ? VirtualUserSettings
                                        .fakeScanBssid(0) : null;
                        setField(wifi, "mBSSID", bssid);
                        setField(wifi, "mMacAddress", ready
                                ? VirtualUserSettings
                                        .effectiveMacAddress()
                                : "02:00:00:00:00:00");
                        Object ssidObject = null;
                        if (ready) {
                            try {
                                Class<?> ssidClass = Class.forName(
                                        "android.net.wifi.WifiSsid");
                                ssidObject = ssidClass.getMethod(
                                        "createFromAsciiEncoded",
                                        String.class).invoke(null,
                                        VirtualUserSettings
                                                .fakeSavedSsid());
                            } catch (Throwable ignored) {
                                ssidObject = null;
                            }
                        }
                        setField(wifi, "mWifiSsid", ssidObject);
                        String ip = ready
                                ? VirtualUserSettings
                                        .effectiveLocalIp(
                                                VirtualUserSettings
                                                        .getLocalIp())
                                : "0.0.0.0";
                        setField(wifi, "mIpAddress", parseIp(ip));
                        setIntField207(wifi, "mLinkSpeed", ready
                                ? VirtualUserSettings
                                        .effectiveWifiLinkSpeedMbps()
                                : -1);
                        setIntField207(wifi, "mTxLinkSpeed", ready
                                ? VirtualUserSettings
                                        .effectiveWifiTxLinkSpeedMbps()
                                : -1);
                        setIntField207(wifi, "mRxLinkSpeed", ready
                                ? VirtualUserSettings
                                        .effectiveWifiRxLinkSpeedMbps()
                                : -1);
                        setIntField207(wifi, "mFrequency", ready
                                ? VirtualUserSettings
                                        .effectiveWifiFrequencyMhz()
                                : -1);
                        setIntField207(wifi, "mRssi", ready
                                ? VirtualUserSettings
                                        .effectiveWifiRssiDbm()
                                : -127);
                        setIntField207(wifi, "mNetworkId",
                                ready ? 0 : -1);
                        // MLO AP MAC / affiliated links.
                        setField(wifi, "mApMldMacAddress", null);
                        // AuditFix VER-01: newer WifiInfo identity
                        // fields; setField/setIntField207 absent-safe.
                        setField(wifi, "mInformationElements", new ArrayList<>());
                        setField(wifi, "mPasspointUniqueId", null);
                        setIntField207(wifi, "mSubscriptionId", -1);
                        setIntField207(wifi, "mSecurityType", -1);
                        try {
                            java.lang.reflect.Field links =
                                    WifiInfo.class.getDeclaredField(
                                            "mAffiliatedMloLinks");
                            links.setAccessible(true);
                            Object current = links.get(wifi);
                            if (current instanceof List) {
                                ((List<?>) current).clear();
                            } else if (current != null) {
                                links.set(wifi, null);
                            }
                        } catch (Throwable ignored) {
                        }
                        boolean ok = fieldEquals(wifi, "mBSSID",
                                        bssid)
                                && fieldEquals(wifi, "mWifiSsid",
                                        ssidObject)
                                && fieldEquals(wifi,
                                        "mInformationElements",
                                        new ArrayList<>())
                                && fieldEquals(wifi,
                                        "mPasspointUniqueId", null)
                                && fieldEquals(wifi,
                                        "mSubscriptionId", -1)
                                && fieldEquals(wifi,
                                        "mSecurityType", -1);
                        Patch126Marker.mark(
                                "Patch207Fix12.WifiCreator",
                                ok ? (ready ? "PROFILE" : "EMPTY")
                                        : "EMPTY",
                                ok ? "fields scrubbed"
                                        : "scrub unverified, empty");
                        if (!ok) {
                            callFrame.setResult(emptyWifiInfo208());
                        }
                    } catch (Throwable scrubFailed) {
                        try {
                            Patch126Marker.mark(
                                    "Patch207Fix12.WifiCreator",
                                    "EMPTY", "failed, empty");
                            callFrame.setResult(emptyWifiInfo208());
                        } catch (Throwable ignoredAgain) {
                        }
                    }
                }
            });
        } catch (Throwable e) {
            Slog.w(TAG, "hook WifiInfo.CREATOR skipped: " + e);
            if (!(e instanceof NoSuchMethodException)
                    && !(e instanceof NoSuchFieldException)) {
                HookAudit.noteInstallFailure("WifiInfo.CREATOR");
            }
        }
    }

    // Patch208: WifiInfo() is not public; construct via
    // reflection, null on failure (fail-closed empty).
    private static WifiInfo emptyWifiInfo208() {
        try {
            java.lang.reflect.Constructor<WifiInfo> ctor208 =
                    WifiInfo.class.getDeclaredConstructor();
            ctor208.setAccessible(true);
            return ctor208.newInstance();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void setIntField207(Object target, String name,
            int value) {
        try {
            java.lang.reflect.Field f = target.getClass()
                    .getDeclaredField(name);
            f.setAccessible(true);
            f.setInt(target, value);
        } catch (Throwable ignored) {
        }
    }

    // Patch207Fix12: NetworkInfo parcel copy (broadcast /
    // callback extras): mExtraInfo carries the real SSID
    // (wifi) or APN (mobile). Scrub to the same value the
    // getExtraInfo getter serves. The object itself is kept
    // even if the field write fails (connectivity state
    // must survive); the marker says so honestly.
    private static void hookNetworkInfoCreator207() {
        try {
            Class<?> infoClass =
                    Class.forName("android.net.NetworkInfo");
            java.lang.reflect.Field creatorField =
                    infoClass.getField("CREATOR");
            Object creator = creatorField.get(null);
            Method create = creator.getClass().getMethod(
                    "createFromParcel", android.os.Parcel.class);
            Pine.hook(create, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        if (result == null
                                || !"android.net.NetworkInfo".equals(
                                        result.getClass().getName())) {
                            return;
                        }
                        scrubNetworkInfo207(result);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            Slog.w(TAG, "hook NetworkInfo.CREATOR skipped: " + e);
        }
    }

    /** Shared with IConnectivityManagerProxy via reflection
     *  shape: extraInfo for a NetworkInfo-like object. */
    public static String networkInfoExtra207(int type) {
        if (!wifiReady()) {
            return null;
        }
        if (type == 1) {
            return VirtualUserSettings.fakeSavedSsid();
        }
        if (type == 0) {
            return "internet";
        }
        return null;
    }

    private static void scrubNetworkInfo207(Object info) {
        int type = -1;
        try {
            Object value = info.getClass().getMethod("getType")
                    .invoke(info);
            if (value instanceof Number) {
                type = ((Number) value).intValue();
            }
        } catch (Throwable ignored) {
        }
        String extra = networkInfoExtra207(type);
        setField(info, "mExtraInfo", extra);
        boolean ok = fieldEquals(info, "mExtraInfo", extra);
        Patch126Marker.mark("Patch207Fix12.NetworkInfo",
                ok ? "PROFILE" : "EMPTY",
                "creator type=" + type + " scrubbed=" + ok);
    }

    // Patch207Fix12: NetworkCapabilities parcel copy: the
    // transport WifiInfo unparcels through its own CREATOR
    // scrub above; the network specifier (a
    // WifiNetworkSpecifier names SSID/BSSID pattern) is
    // nulled. Capabilities/transports themselves are live
    // connectivity state and stay untouched.
    private static void hookNetworkCapabilitiesCreator207() {
        try {
            Class<?> capsClass = Class.forName(
                    "android.net.NetworkCapabilities");
            java.lang.reflect.Field creatorField =
                    capsClass.getField("CREATOR");
            Object creator = creatorField.get(null);
            Method create = creator.getClass().getMethod(
                    "createFromParcel", android.os.Parcel.class);
            Pine.hook(create, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    try {
                        Object result = callFrame.getResult();
                        if (result == null
                                || !"android.net.NetworkCapabilities"
                                        .equals(result.getClass()
                                                .getName())) {
                            return;
                        }
                        setField(result, "mNetworkSpecifier",
                                null);
                        boolean ok = fieldEquals(result,
                                "mNetworkSpecifier", null);
                        Patch126Marker.mark(
                                "Patch207Fix12.CapsCreator",
                                ok ? "EMPTY" : "BY_DESIGN",
                                "specifier nulled=" + ok);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            Slog.w(TAG,
                    "hook NetworkCapabilities.CREATOR skipped: "
                            + e);
        }
    }

    private static boolean fieldEquals(Object target,
            String name, Object expected) {
        try {
            java.lang.reflect.Field f = target.getClass()
                    .getDeclaredField(name);
            f.setAccessible(true);
            Object actual = f.get(target);
            return expected == null ? actual == null
                    : expected.equals(actual);
        } catch (NoSuchFieldException e) {
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    // AuditFix VER-01 (log __3): mStackedLinks may be a
    // collection or map depending on Android; empty either
    // way (or absent/null) is the scrubbed state.
    private static void clearStackedLinks(Object target) {
        try {
            java.lang.reflect.Field field = target.getClass()
                    .getDeclaredField("mStackedLinks");
            field.setAccessible(true);
            Object value = field.get(target);
            if (value instanceof java.util.Collection) {
                ((java.util.Collection<?>) value).clear();
            } else if (value instanceof java.util.Map) {
                ((java.util.Map<?, ?>) value).clear();
            } else if (value != null) {
                field.set(target, null);
            }
        } catch (Throwable absent) {
        }
    }

    private static boolean stackedLinksEmpty(Object target) {
        try {
            java.lang.reflect.Field field = target.getClass()
                    .getDeclaredField("mStackedLinks");
            field.setAccessible(true);
            Object value = field.get(target);
            if (value == null) return true;
            if (value instanceof java.util.Collection) {
                return ((java.util.Collection<?>) value).isEmpty();
            }
            if (value instanceof java.util.Map) {
                return ((java.util.Map<?, ?>) value).isEmpty();
            }
            return false;
        } catch (Throwable absent) {
            return true;
        }
    }

    private static void setField(Object target, String name,
            Object value) {
        try {
            java.lang.reflect.Field f = target.getClass()
                    .getDeclaredField(name);
            f.setAccessible(true);
            f.set(target, value);
        } catch (Throwable ignored) {
        }
    }

    private static String gatewayOf(String ip) {
        int lastDot = ip.lastIndexOf('.');
        return lastDot < 0 ? ip : ip.substring(0, lastDot + 1) + "1";
    }

    private static InetAddress parseIp(String ip) throws Throwable {
        String[] parts = ip.split("\\.");
        byte[] addr = new byte[4];
        for (int i = 0; i < 4; i++) {
            addr[i] = (byte) Integer.parseInt(parts[i]);
        }
        return InetAddress.getByAddress(addr);
    }

    private static boolean sameFamily(IpPrefix destination,
            InetAddress gateway) {
        if (destination == null || destination.getAddress() == null
                || gateway == null) {
            return false;
        }
        return (destination.getAddress() instanceof Inet4Address)
                == (gateway instanceof Inet4Address);
    }

    // Hidden constructors, reflection only (SDK 28 stubs hide them;
    // same pattern as IConnectivityManagerProxy).
    private static IpPrefix newIpPrefix(String prefix)
            throws Throwable {
        Constructor<IpPrefix> ctor = IpPrefix.class
                .getDeclaredConstructor(String.class);
        ctor.setAccessible(true);
        return ctor.newInstance(prefix);
    }

    private static LinkAddress newLinkAddress(InetAddress address,
            int prefixLength) throws Throwable {
        Constructor<LinkAddress> ctor = LinkAddress.class
                .getDeclaredConstructor(InetAddress.class, int.class);
        ctor.setAccessible(true);
        return ctor.newInstance(address, prefixLength);
    }

    private static RouteInfo newRouteInfo(IpPrefix destination,
            InetAddress gateway, String iface) throws Throwable {
        Constructor<RouteInfo> ctor = RouteInfo.class
                .getDeclaredConstructor(IpPrefix.class,
                        InetAddress.class, String.class);
        ctor.setAccessible(true);
        return ctor.newInstance(destination, gateway, iface);
    }
}
