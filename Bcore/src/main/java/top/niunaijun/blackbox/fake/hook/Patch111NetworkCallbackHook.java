package top.niunaijun.blackbox.fake.hook;

import android.net.IpPrefix;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.RouteInfo;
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
        hookWifiInfoGetters();
        hookLinkPropertiesGetters();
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
            @SuppressWarnings("unchecked")
            public Object get(Object realResult) throws Throwable {
                // Patch 94 rule, identical to LinkProperties fake:
                // real servers first, profile gateway appended.
                String ip = VirtualUserSettings.effectiveLocalIp(
                        VirtualUserSettings.getLocalIp());
                InetAddress gateway = parseIp(gatewayOf(ip));
                List<InetAddress> dns = new ArrayList<InetAddress>();
                if (realResult instanceof List) {
                    for (Object item : (List<Object>) realResult) {
                        if (item instanceof InetAddress
                                && !dns.contains(item)) {
                            dns.add((InetAddress) item);
                        }
                    }
                }
                // Patch 115 (item 3): same early-DNS guard as
                // IConnectivityManagerProxy.patch94DnsServers —
                // no empty-holder gateway before profile load;
                // real servers stay first (Patch 94).
                if (VirtualUserSettings.isProfileLoaded()
                        && !dns.contains(gateway)) {
                    dns.add(gateway);
                }
                return dns;
            }
        });
        hookLinkGetter("getRoutes", new LinkValue() {
            @Override
            @SuppressWarnings("unchecked")
            public Object get(Object realResult) throws Throwable {
                if (!(realResult instanceof List)) {
                    return null;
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
                return routes.isEmpty() ? null : routes;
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
            return VirtualUserSettings.isProfileLoaded()
                    ? "BY_DESIGN" : "REAL";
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
            return (VirtualUserSettings.isProfileLoaded()
                    ? "dns=real+gw " : "dns=real-early ")
                    + String.valueOf(fake);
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
                        // Fail-open: the real result stands.
                    }
                }
            });
        } catch (Throwable e) {
            Slog.w(TAG, "hook LinkProperties." + methodName
                    + " skipped: " + e);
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
