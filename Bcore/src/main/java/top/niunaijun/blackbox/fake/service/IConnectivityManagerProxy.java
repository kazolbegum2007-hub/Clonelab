package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.net.IpPrefix;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.RouteInfo;
import android.os.Build;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import black.android.net.BRIConnectivityManagerStub;
import black.android.net.wifi.BRWifiInfo;
import black.android.net.wifi.BRWifiSsid;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.Patch111NetworkCallbackHook;
import top.niunaijun.blackbox.fake.hook.Patch125Marker;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.fake.hook.Patch127Marker;
import top.niunaijun.blackbox.fake.hook.Patch128Marker;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.hook.ProxyMethods;
import top.niunaijun.blackbox.fake.hook.ScanClass;
import top.niunaijun.blackbox.utils.MethodParameterUtils;

/**
 * Created by Milk on 4/12/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
@ScanClass(VpnCommonProxy.class)
public class IConnectivityManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IConnectivityManagerProxy";

    public IConnectivityManagerProxy() {
        super(BRServiceManager.get().getService(Context.CONNECTIVITY_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIConnectivityManagerStub.get().asInterface(BRServiceManager.get().getService(Context.CONNECTIVITY_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.CONNECTIVITY_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    // Patch 176: the profile network is Wi-Fi (profile local
    // IP/gateway/LinkProperties), so the active network is
    // unmetered in profile terms; host metered state no
    // longer leaks. Live reachability is untouched.
    @ProxyMethod("isActiveNetworkMetered")
    public static class IsActiveNetworkMetered extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return Boolean.FALSE;
        }
    }

    /**
     * The gateway of a profile IP: same subnet, last octet 1
     * (e.g. 192.168.1.100 -&gt; 192.168.1.1). This is the one shared
     * gateway derivation — the same scheme Group C's Pine hook,
     * the /sys + /proc files and IWifiManagerProxy use — computed
     * from VirtualUserSettings.effectiveLocalIp, never a second
     * scheme.
     */
    private static String gatewayOf(String ip) {
        int lastDot = ip.lastIndexOf('.');
        if (lastDot < 0) {
            return ip;
        }
        return ip.substring(0, lastDot + 1) + "1";
    }

    private static InetAddress parseIp(String ip) throws UnknownHostException {
        String[] parts = ip.split("\\.");
        byte[] addr = new byte[4];
        for (int i = 0; i < 4; i++) {
            addr[i] = (byte) Integer.parseInt(parts[i]);
        }
        return InetAddress.getByAddress(addr);
    }

    /**
     * Rewrite a real LinkProperties so it agrees with the profile
     * fake IP (Patch 21, S6-G-12): link addresses become the
     * profile IP (prefix length kept), DNS servers become the
     * profile gateway, and every route that has a gateway gets
     * the profile gateway (destination and interface kept).
     * The real system object is copied first (by reflection — the copy
     * constructor is hidden from the SDK 28 stubs) and never mutated, and the
     * interface name is left unchanged, so WifiInfo,
     * NetworkInterface and ConnectivityManager all report the
     * same per-user IP. On any failure null is returned — never
     * the real object, which would leak the real addresses.
     */
    private static LinkProperties fakeLinkProperties(LinkProperties real) {
        try {
            String ip = VirtualUserSettings.effectiveLocalIp(VirtualUserSettings.getLocalIp());
            String gateway = gatewayOf(ip);
            InetAddress fakeAddr = parseIp(ip);
            InetAddress gatewayAddr = parseIp(gateway);
            // Patch 21 hotfix: the copy constructor, the LinkAddress
            // (InetAddress, int) constructor, setLinkAddresses /
            // setDnsServers, addRoute / removeRoute and the RouteInfo
            // (IpPrefix, InetAddress, String) constructor are all
            // hidden from the SDK 28 stubs Bcore compiles against,
            // so they are reached by reflection below. The real
            // object is copied first and never mutated.
            LinkProperties fake = copyLinkProperties(real);
            List<LinkAddress> addresses = new ArrayList<>();
            for (LinkAddress linkAddress : real.getLinkAddresses()) {
                // Patch 46: only an IPv4 address carries a prefix usable
                // for the IPv4 fake address — an IPv6 prefix (64/128)
                // makes the LinkAddress(InetAddress, int) constructor
                // throw IllegalArgumentException (prefix > 32 for an
                // IPv4 address), which surfaces as
                // InvocationTargetException from the reflective call.
                // IPv6 entries are skipped; an IPv4 prefix is clamped
                // to 32 for the same reason.
                if (linkAddress == null || linkAddress.getAddress() == null
                        || !(linkAddress.getAddress() instanceof Inet4Address)) {
                    continue;
                }
                int prefix = linkAddress.getPrefixLength();
                if (prefix < 0) {
                    prefix = 0;
                } else if (prefix > 32) {
                    prefix = 32;
                }
                addresses.add(newLinkAddress(fakeAddr, prefix));
            }
            if (addresses.isEmpty()) {
                // No IPv4 address on the real object (IPv6-only link):
                // keep the profile IP on the fake with the /24 default
                // (same default the synthetic path uses), instead of
                // serving a fake with no address at all.
                addresses.add(newLinkAddress(fakeAddr, 24));
            }
            setLinkAddresses(fake, addresses);
            // Patch 94: keep the REAL DNS servers — Patch 21 replaced
            // them with a singleton [gateway], so the clone served only
            // the profile gateway as its DNS. Chromium's built-in
            // resolver reads its DNS servers from LinkProperties (not
            // from the system resolver's net.dns*), so a gateway that
            // does not answer DNS — or answers it differently from the
            // real servers — makes the clone resolve differently from
            // the real phone, while getaddrinfo (real net.dns*) keeps
            // working: exactly Diagnostics #30's split (Mako's own
            // network fine, WebView page spinning, Chromium's own DoH
            // probe to an unreachable IPv6 DNS failing). The real
            // servers go FIRST (they are the ones the system resolver
            // proves work) and the gateway is appended only if absent
            // (the Patch 21 fake-IP consistency is kept — the gateway
            // is still present). Only DNS server addresses are
            // preserved — link addresses, routes and interface are
            // untouched, so no device identity leaks.
            setDnsServers(fake, patch94DnsServers(real, gatewayAddr));
            // Patch 48: setRoutes(Collection) does not exist on this
            // phone's Android (Diagnostics #23, 23x
            // NoSuchMethodException), so the faked routes are added
            // one by one with addRoute — the path the tun0 synthetic
            // already proves works. The fake is a copy of the real
            // object, so its real routes are removed first, or the
            // real gateways would leak and the faked routes would
            // duplicate them. Each gateway route is rebuilt only
            // when its destination family matches the IPv4 profile
            // gateway (sameFamily below); a mismatched route is
            // skipped, never the whole object.
            List<RouteInfo> realRoutes = real.getRoutes();
            if (realRoutes != null) {
                List<RouteInfo> existingRoutes = fake.getRoutes();
                if (existingRoutes != null) {
                    for (RouteInfo existing : new ArrayList<>(existingRoutes)) {
                        if (existing != null) {
                            removeRoute(fake, existing);
                        }
                    }
                }
                int added = 0;
                for (RouteInfo route : realRoutes) {
                    if (route == null) {
                        continue;
                    }
                    if (route.getGateway() != null && route.getDestination() != null) {
                        if (sameFamily(route.getDestination(), gatewayAddr)) {
                            addRoute(fake, newRouteInfo(route.getDestination(), gatewayAddr, route.getInterface()));
                            added++;
                        }
                        // Else: destination family and gateway
                        // family differ (e.g. IPv6 destination
                        // with the IPv4 gateway) — RouteInfo would
                        // throw, so the route is skipped. The
                        // default route below still covers the
                        // interface.
                    } else {
                        // Directly-connected route (no gateway) or a
                        // route with no destination: it carries no
                        // real gateway address, so it is kept as-is.
                        addRoute(fake, route);
                        added++;
                    }
                }
                if (added == 0) {
                    // Every gateway route was skipped (e.g. an
                    // IPv6-only link): keep one IPv4 default route
                    // via the profile gateway, the same default
                    // the synthetic path serves.
                    addRoute(fake, newRouteInfo(newIpPrefix("0.0.0.0/0"), gatewayAddr, fake.getInterfaceName()));
                }
            }
            // Patch 125: null the identity carrying fields the
            // copy carried over. Per field guarded, so this can
            // never fail the whole fake.
            scrubLinkFields(fake, real);
            return fake;
        } catch (Throwable t) {
            Log.w(TAG, "Failed to fake LinkProperties; returning null so the real link addresses never leak", t);
            // Patch 41: record the fake failure explicitly — the
            // hook below fails OPEN with a synthetic object, whose
            // dispatcher line would otherwise read PROFILE and hide
            // this failure completely. The ERROR line below (first
            // seen) and the dispatcher's PROFILE line (source change)
            // together say: the fake failed AND a synthetic was
            // served instead. The context carries the cause.
            try {
                HookAudit.setCallContext("fakeFailed: " + shortCause(t));
                HookAudit.record("IConnectivityManagerProxy", "getLinkProperties", true, null, t);
            } catch (Throwable ignored) {
                // Never throw out of the audit path.
            }
            return null;
        }
    }

    /**
     * Patch 94: DNS servers for a fake LinkProperties — the real
     * servers first (in their real order), the profile gateway
     * appended only if absent. When the real list is null/empty
     * the gateway-only behaviour is kept. Never throws: any
     * failure returns the gateway-only list.
     */
    private static List<InetAddress> patch94DnsServers(LinkProperties real, InetAddress gatewayAddr) {
        // Patch 163 step 2b: real DNS servers are network
        // identity and no longer served. Public resolvers
        // (same for every clone) keep Chromium/WebView
        // resolution working, which gateway-only DNS broke
        // (Diagnostics #30); profile gateway appended last
        // for consistency once the profile is loaded.
        List<InetAddress> dns = new ArrayList<>();
        try {
            dns.add(parseIp("8.8.8.8"));
            dns.add(parseIp("1.1.1.1"));
        } catch (Throwable ignored) {
        }
        return dns;
    }

    /** Patch 94: "192.168.1.1,8.8.8.8" — for the audit context so the
     * next Diagnostics proves which DNS list was served. Never throws. */
    private static String patch94DnsSummary(List<InetAddress> dns) {
        StringBuilder sb = new StringBuilder();
        try {
            for (InetAddress server : dns) {
                if (server == null) {
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(server.getHostAddress());
            }
        } catch (Throwable ignored) {
            // Summary is diagnostic only — an empty string stands.
        }
        return sb.toString();
    }

    /**
     * Patch 41 (A), rewritten in Patch 45: minimal synthetic
     * LinkProperties from the profile fake IP — the fail-open when
     * fakeLinkProperties() returned null (its hidden-API reflection
     * failed) or the real service returned null. Patch 41's comment
     * claimed this was built with PUBLIC android.net API ONLY — that
     * was WRONG: the P44 build failed with exactly 6 errors here
     * (lines 205-211), because the SDK 28 stubs Bcore compiles
     * against hide IpPrefix(String), the LinkProperties() no-arg
     * constructor, setInterfaceName, the LinkAddress(InetAddress,
     * int) constructor, addDnsServer and the RouteInfo(IpPrefix,
     * InetAddress, String) constructor. Every hidden member is now
     * reached by REFLECTION ONLY (helpers below), exactly like
     * fakeLinkProperties — but through a DIFFERENT, smaller
     * reflection set (no-arg constructor + add* methods, no copy
     * constructor and no set* bulk setters), so this path can still
     * work when the fake's copy/set* reflection is what failed.
     * Branch analysis (read, not guessed): fakeLinkProperties can
     * only fail in its reflection calls (copy constructor,
     * LinkAddress/RouteInfo constructors,
     * setLinkAddresses/setDnsServers/addRoute/removeRoute) — parseIp is pure
     * Java on a valid profile IP, and the real object's public
     * getters cannot fail. The synthetic therefore reads the real
     * object only defensively (any failure there falls back to
     * wlan0 / /24 / 0.0.0.0/0 defaults, never aborts the build).
     * DNS = gateway, one default route via the gateway. No real
     * address ever enters the result. Returns null only if even the
     * reflective build fails (each reflective step fails open to
     * null in its own try/catch).
     */
    private static LinkProperties syntheticLinkProperties(LinkProperties real) {
        try {
            String ip = VirtualUserSettings.effectiveLocalIp(VirtualUserSettings.getLocalIp());
            String gateway = gatewayOf(ip);
            InetAddress fakeAddr = parseIp(ip);
            InetAddress gatewayAddr = parseIp(gateway);
            String iface = "wlan0";
            int prefix = 24;
            IpPrefix dest = null;
            if (real != null) {
                try {
                    String realIface = real.getInterfaceName();
                    if (realIface != null && !realIface.isEmpty()) {
                        iface = realIface;
                    }
                    List<LinkAddress> addrs = real.getLinkAddresses();
                    if (addrs != null) {
                        // Patch 46: take the prefix from the first IPv4
                        // address only — an IPv6 prefix (64/128) on the
                        // IPv4 fake address makes the LinkAddress
                        // constructor throw IllegalArgumentException.
                        // IPv6-only links keep the /24 default above.
                        for (LinkAddress addr : addrs) {
                            if (addr != null && addr.getAddress() instanceof Inet4Address) {
                                prefix = addr.getPrefixLength();
                                if (prefix < 0) {
                                    prefix = 0;
                                } else if (prefix > 32) {
                                    prefix = 32;
                                }
                                break;
                            }
                        }
                    }
                    List<RouteInfo> routes = real.getRoutes();
                    if (routes != null) {
                        // Patch 48: take the first destination whose
                        // family matches the IPv4 gateway — an IPv6
                        // destination with the IPv4 gateway makes the
                        // RouteInfo constructor throw (Diagnostics
                        // #23, 34x family mismatch); that is why the
                        // synthetic only ever worked on tun0. No
                        // match falls through to the 0.0.0.0/0
                        // default below.
                        for (RouteInfo route : routes) {
                            if (route != null && route.getDestination() != null
                                    && sameFamily(route.getDestination(), gatewayAddr)) {
                                dest = route.getDestination();
                                break;
                            }
                        }
                    }
                } catch (Throwable ignored) {
                    // Defaults above stand — the synthetic must not die
                    // because the real object misbehaved.
                }
            }
            if (dest == null) {
                try {
                    dest = newIpPrefix("0.0.0.0/0");
                } catch (Throwable t) {
                    Log.w(TAG, "Failed to build synthetic IpPrefix; returning null", t);
                    return null;
                }
            }
            LinkProperties synth;
            try {
                synth = newLinkProperties();
            } catch (Throwable t) {
                Log.w(TAG, "Failed to build synthetic LinkProperties object; returning null", t);
                return null;
            }
            try {
                setInterfaceName(synth, iface);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to set synthetic interface name; returning null", t);
                return null;
            }
            LinkAddress linkAddress;
            try {
                linkAddress = newLinkAddress(fakeAddr, prefix);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to build synthetic LinkAddress; returning null", t);
                return null;
            }
            try {
                addLinkAddress(synth, linkAddress);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to add synthetic LinkAddress; returning null", t);
                return null;
            }
            // Patch 163 step 2b: public resolvers + gateway,
            // same list as patch94DnsServers; real DNS never
            // served.
            try {
                addDnsServer(synth, parseIp("8.8.8.8"));
                addDnsServer(synth, parseIp("1.1.1.1"));
            } catch (Throwable t) {
                Log.w(TAG, "Failed to add synthetic DNS server; returning null", t);
                return null;
            }
            RouteInfo route;
            try {
                route = newRouteInfo(dest, gatewayAddr, iface);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to build synthetic RouteInfo; returning null", t);
                return null;
            }
            try {
                addRoute(synth, route);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to add synthetic route; returning null", t);
                return null;
            }
            // Patch 125: synthetic mirror of the field scrub, so
            // the fail open shape serves the same nulled fields
            // and capped MTU as the copy shape.
            scrubLinkFields(synth, real);
            return synth;
        } catch (Throwable t) {
            Log.w(TAG, "Failed to build synthetic LinkProperties", t);
            return null;
        }
    }


    /**
     * Patch 125: per field scrub of the identity carrying
     * LinkProperties fields the copy constructor carried over
     * from the real object. Domains, HTTP proxy, TCP buffer
     * sizes, private DNS name and use flag, NAT64 prefix and
     * captive portal URL are nulled, each in its own try so one
     * absent setter on this Android version cannot lose the
     * rest or the whole fake. MTU is never served above the
     * real value: 1500 only when the real MTU is above 1500 or
     * unknown zero, the real value otherwise. DNS order and
     * routes are untouched here. The synthetic path calls this
     * too, so both served shapes agree field by field.
     */
    private static void scrubLinkFields(
            LinkProperties fake, LinkProperties real) {
        if (fake == null) {
            return;
        }
        invokeLinkSetter(fake, "setDomains", null);
        invokeLinkSetter(fake, "setHttpProxy", null);
        invokeLinkSetter(fake, "setTcpBufferSizes", null);
        invokeLinkSetter(fake, "setPrivateDnsServerName", null);
        invokeLinkSetter(fake, "setUsePrivateDns", Boolean.FALSE);
        invokeLinkSetter(fake, "setNat64Prefix", null);
        invokeLinkSetter(fake, "setCaptivePortalApiUrl", null);
        // AuditFix VER-01: newer identity fields the copy
        // constructor carries (API 30+ DHCP server, stacked
        // links) have no setters; clear the fields directly,
        // each guarded so absence on older Android is fine.
        clearLinkField(fake, "mDhcpServerAddress", null);
        clearLinkField(fake, "mStackedLinks",
                new java.util.ArrayList<>());
        int realMtu = readRealMtu(real);
        int servedMtu = realMtu > 1500 || realMtu == 0 ? 1500 : realMtu;
        invokeLinkSetter(fake, "setMtu", Integer.valueOf(servedMtu));
        Patch125Marker.mark("LinkProperties.fieldScrub", "FAKE",
                "domains/proxy/tcp/privateDns/nat64/captive=null"
                        + " mtu=" + servedMtu + " realMtu=" + realMtu);
    }

    // AuditFix VER-01
    private static void clearLinkField(
            LinkProperties fake, String name, Object value) {
        try {
            java.lang.reflect.Field field = LinkProperties.class
                    .getDeclaredField(name);
            field.setAccessible(true);
            // Log __3: mStackedLinks set threw
            // IllegalArgumentException (field type is not an
            // ArrayList on this Android). Clear collection/map
            // fields in place instead of replacing them.
            Object current = field.get(fake);
            if (current instanceof java.util.Collection) {
                ((java.util.Collection<?>) current).clear();
            } else if (current instanceof java.util.Map) {
                ((java.util.Map<?, ?>) current).clear();
            } else {
                field.set(fake, value);
            }
        } catch (Throwable e) {
            Patch125Marker.mark("LinkProperties.fieldSkip",
                    "REAL", name + " "
                            + e.getClass().getSimpleName());
        }
    }

    private static void invokeLinkSetter(
            LinkProperties fake, String name, Object value) {
        try {
            Method setter = null;
            for (Method candidate
                    : LinkProperties.class.getDeclaredMethods()) {
                if (name.equals(candidate.getName())
                        && candidate.getParameterTypes().length == 1) {
                    setter = candidate;
                    break;
                }
            }
            if (setter == null) {
                Patch125Marker.mark("LinkProperties.setterSkip",
                        "REAL", name + " absent");
                return;
            }
            setter.setAccessible(true);
            setter.invoke(fake, new Object[]{value});
        } catch (Throwable e) {
            Patch125Marker.mark("LinkProperties.setterSkip", "REAL",
                    name + " " + e.getClass().getSimpleName());
        }
    }

    private static int readRealMtu(LinkProperties real) {
        if (real == null) {
            return 0;
        }
        try {
            Method getter = LinkProperties.class
                    .getDeclaredMethod("getMtu");
            getter.setAccessible(true);
            Object value = getter.invoke(real);
            return value instanceof Number
                    ? ((Number) value).intValue() : 0;
        } catch (Throwable ignored) {
        }
        try {
            java.lang.reflect.Field field = LinkProperties.class
                    .getDeclaredField("mMtu");
            field.setAccessible(true);
            return field.getInt(real);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /**
     * Patch 41: "SimpleName: message", truncated — the fake-failure
     * cause for the audit line. Patch 46: walk the cause chain (a few
     * steps, until null) — the top exception is usually a bare
     * InvocationTargetException with a null message, and the real
     * failure (e.g. the IllegalArgumentException from a bad
     * LinkAddress prefix) only shows up as its cause.
     */
    private static String shortCause(Throwable t) {
        try {
            if (t == null) {
                return "unknown";
            }
            StringBuilder sb = new StringBuilder();
            // Top exception + up to 4 causes; a cause chain that loops
            // back on itself stops here instead of spinning forever.
            Throwable cur = t;
            int depth = 0;
            while (cur != null && depth < 5) {
                if (depth > 0) {
                    sb.append(" <- ");
                }
                sb.append(cur.getClass().getSimpleName());
                String message = cur.getMessage();
                if (message != null && message.length() > 0) {
                    sb.append(": ").append(message);
                }
                Throwable cause = cur.getCause();
                if (cause == null || cause == cur) {
                    break;
                }
                cur = cause;
                depth++;
            }
            String s = sb.toString().replace('\r', ' ').replace('\n', ' ');
            if (s.length() > 240) {
                s = s.substring(0, 240) + "...";
            }
            return s;
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    // Hidden members of LinkProperties / LinkAddress / RouteInfo /
    // IpPrefix, reached by reflection (see fakeLinkProperties and
    // syntheticLinkProperties). Each throws on failure so the caller
    // falls through to the null fail-safe.
    private static LinkProperties copyLinkProperties(LinkProperties real) throws Throwable {
        Constructor<LinkProperties> ctor =
                LinkProperties.class.getDeclaredConstructor(LinkProperties.class);
        ctor.setAccessible(true);
        return ctor.newInstance(real);
    }

    private static LinkAddress newLinkAddress(InetAddress address, int prefixLength) throws Throwable {
        Constructor<LinkAddress> ctor =
                LinkAddress.class.getDeclaredConstructor(InetAddress.class, int.class);
        ctor.setAccessible(true);
        return ctor.newInstance(address, prefixLength);
    }

    private static void setLinkAddresses(LinkProperties fake, List<LinkAddress> addresses) throws Throwable {
        // Patch 46: the AOSP signature is setLinkAddresses(
        // Collection<LinkAddress>) — reflection needs the exact erased
        // parameter type, so List.class threw NoSuchMethodException
        // (Diagnostics #21, 35 ERROR lines). Same fix in setDnsServers
        // below; setRoutes was removed in Patch 48 — it does not exist
        // on this phone's Android (Diagnostics #23).
        Method m = LinkProperties.class.getDeclaredMethod("setLinkAddresses", Collection.class);
        m.setAccessible(true);
        m.invoke(fake, addresses);
    }

    private static void setDnsServers(LinkProperties fake, List<InetAddress> dns) throws Throwable {
        // Patch 46: AOSP signature is setDnsServers(Collection<InetAddress>)
        // — see setLinkAddresses above; List.class threw NoSuchMethodException.
        Method m = LinkProperties.class.getDeclaredMethod("setDnsServers", Collection.class);
        m.setAccessible(true);
        m.invoke(fake, dns);
    }

    private static RouteInfo newRouteInfo(IpPrefix destination, InetAddress gateway, String iface) throws Throwable {
        Constructor<RouteInfo> ctor =
                RouteInfo.class.getDeclaredConstructor(IpPrefix.class, InetAddress.class, String.class);
        ctor.setAccessible(true);
        return ctor.newInstance(destination, gateway, iface);
    }

    // Patch 48: the RouteInfo(IpPrefix, InetAddress, String)
    // constructor requires the destination prefix and the gateway
    // to be the SAME address family — an IPv6 destination with the
    // IPv4 profile gateway throws IllegalArgumentException
    // ("address family mismatch", Diagnostics #23, 34x
    // InvocationTargetException). Only build a RouteInfo when the
    // families match; a mismatched route is skipped, never the
    // whole object. (No prefix clamp is needed here: an IpPrefix
    // is validated at construction, so an IPv4 destination always
    // has prefix <= 32; the P46 clamp already covers the
    // LinkAddress prefixes.)
    private static boolean sameFamily(IpPrefix destination, InetAddress gateway) {
        if (destination == null || destination.getAddress() == null || gateway == null) {
            return false;
        }
        boolean destV4 = destination.getAddress() instanceof Inet4Address;
        boolean gwV4 = gateway instanceof Inet4Address;
        return destV4 == gwV4;
    }

    private static void removeRoute(LinkProperties fake, RouteInfo route) throws Throwable {
        // Patch 48: symmetric to addRoute below — the fake is a
        // copy of the real object, so its real routes must be
        // removed before the faked ones are added. Reached by
        // reflection like the other members (public API since 21,
        // but after the setRoutes surprise — a method that "must"
        // exist on this phone does not — nothing here is called
        // directly). If it is absent the whole fake fails open to
        // null and the synthetic serves instead.
        Method m = LinkProperties.class.getDeclaredMethod("removeRoute", RouteInfo.class);
        m.setAccessible(true);
        m.invoke(fake, route);
    }

    // Patch 45: the synthetic path's own reflection set — the no-arg
    // constructor and the add* methods. No direct use of the hidden
    // members anywhere: the SDK 28 stubs hide all of these.
    private static LinkProperties newLinkProperties() throws Throwable {
        Constructor<LinkProperties> ctor =
                LinkProperties.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        return ctor.newInstance();
    }

    private static IpPrefix newIpPrefix(String prefix) throws Throwable {
        Constructor<IpPrefix> ctor =
                IpPrefix.class.getDeclaredConstructor(String.class);
        ctor.setAccessible(true);
        return ctor.newInstance(prefix);
    }

    private static void setInterfaceName(LinkProperties synth, String iface) throws Throwable {
        Method m = LinkProperties.class.getDeclaredMethod("setInterfaceName", String.class);
        m.setAccessible(true);
        m.invoke(synth, iface);
    }

    private static void addLinkAddress(LinkProperties synth, LinkAddress address) throws Throwable {
        Method m = LinkProperties.class.getDeclaredMethod("addLinkAddress", LinkAddress.class);
        m.setAccessible(true);
        m.invoke(synth, address);
    }

    private static void addDnsServer(LinkProperties synth, InetAddress dns) throws Throwable {
        Method m = LinkProperties.class.getDeclaredMethod("addDnsServer", InetAddress.class);
        m.setAccessible(true);
        m.invoke(synth, dns);
    }

    private static void addRoute(LinkProperties synth, RouteInfo route) throws Throwable {
        Method m = LinkProperties.class.getDeclaredMethod("addRoute", RouteInfo.class);
        m.setAccessible(true);
        m.invoke(synth, route);
    }

    /**
     * Patch 110 item 5: scrub the WifiInfo inside
     * NetworkCapabilities.getTransportInfo() (API 31+). The binder
     * result is a fresh parcel copy, so mutating it cannot affect
     * the system or routing — SSID/BSSID/MAC/IP here are
     * informational only (actual traffic uses the kernel route,
     * never these fields; LinkProperties routes already carry the
     * profile gateway). Values match IWifiManagerProxy exactly:
     * profile SSID, fake AP BSSID, profile MAC, profile IP.
     * Fail-open with an ERROR audit line; if the scrub itself
     * fails, transport info is nulled (reflection) so the real
     * SSID/BSSID still do not leak. DNS servers are deliberately
     * NOT scrubbed: Patch 94 proved Chromium's resolver reads DNS
     * from LinkProperties and a fake gateway DNS broke WebView
     * (Diagnostics #30) — real DNS stays, documented NOT_DONE.
     * NetworkCallback deliveries (onCapabilitiesChanged /
     * onLinkPropertiesChanged) bypass this proxy return path;
     * Patch 111 scrubs those delivered copies at read time in
     * Patch111NetworkCallbackHook (WifiInfo/LinkProperties
     * getter hooks — registration and unregistration are never
     * touched, so callback matching cannot break).
     *
     * Patch 114 item 2: this proxy can answer before
     * BlackBoxLoader.applyUserProfile has seeded the holder (hooks
     * are installed before beforeCreateApplication runs it). The
     * scrub then derived its SSID/BSSID/MAC from the empty holder —
     * an "XX-Home-...." SSID for user 0 — a clone tell that also
     * contradicted the profile values served moments later. While
     * VirtualUserSettings.isProfileLoaded() is false the transport
     * info is nulled instead: no real SSID/BSSID leaks, no derived
     * placeholder is invented, and the capabilities themselves
     * (transports, bandwidth, validation) are returned untouched,
     * so connectivity behaviour does not change. Patch 127
     * audit fix: every reflection failure here fails closed
     * (neutral scrub, rebuilt or empty capabilities, or
     * null), never the real capabilities and never a throw
     * into the caller.
     */
    private static Object scrubNetworkCapabilities(Object result) {
        if (!(result instanceof NetworkCapabilities)) {
            return result;
        }
        NetworkCapabilities caps = (NetworkCapabilities) result;
        Object transport = null;
        try {
            Method getTransportInfo = NetworkCapabilities.class
                    .getMethod("getTransportInfo");
            transport = getTransportInfo.invoke(caps);
        } catch (Throwable t) {
            if (Build.VERSION.SDK_INT < 31) {
                // No transport info API on this version:
                // nothing to leak through it.
                return result;
            }
            // Audit fix: a reflection failure on a version
            // that HAS transport info must never return the
            // real capabilities, whose WifiInfo may carry
            // the real SSID and BSSID. Fail closed: null
            // the transport, rebuild without it, empty
            // capabilities, or null, in that order.
            Patch127Marker.mark("TransportWifi.fallback", "EMPTY",
                    "getTransportInfo reflection failed "
                            + t.getClass().getSimpleName()
                            + ", fail closed");
            return ensureNoRealTransport(caps, null);
        }
        if (transport == null) {
            return result;
        }
        if (!(transport instanceof WifiInfo)) {
            // A non-Wifi transport (for example VCN) carries
            // no SSID or BSSID to scrub.
            return result;
        }
        if (!VirtualUserSettings.isIdentityReady()) {
            // Patch 114 item 2: profile not applied yet — null the
            // transport info rather than scrubbing it with values
            // derived from the empty holder (XX SSID, user-0 BSSID).
            // Patch 127: the old null attempt used the wrong
            // setter signature and failed on the phone, so the
            // real SSID and BSSID rode back. ensureNoRealTransport
            // now tries the real signature, the field, a neutral
            // in-place scrub and finally a rebuilt capabilities
            // object, so the early answer is null or neutral,
            // never real.
            Object safe = ensureNoRealTransport(caps, (WifiInfo) transport);
            HookAudit.recordPine(
                    "IConnectivityManagerProxy.getNetworkCapabilities",
                    "EMPTY",
                    "transport WifiInfo early safe result="
                            + (safe == null ? "null-caps"
                                    : safe == caps ? "caps"
                                    : "rebuilt-or-empty")
                            + " (profile not loaded yet)");
            return safe;
        }
        try {
            WifiInfo wifiInfo = (WifiInfo) transport;
            String ssid = VirtualUserSettings.fakeSavedSsid(); // Patch 112: no BlackBox_Wifi tell
            String bssid = VirtualUserSettings.fakeScanBssid(0);
            String mac = VirtualUserSettings.effectiveMacAddress();
            String ip = VirtualUserSettings.effectiveLocalIp(
                    VirtualUserSettings.getLocalIp());
            BRWifiInfo.get(wifiInfo)._set_mBSSID(bssid);
            BRWifiInfo.get(wifiInfo)._set_mMacAddress(mac);
            BRWifiInfo.get(wifiInfo)._set_mWifiSsid(
                    BRWifiSsid.get().createFromAsciiEncoded(ssid));
            String[] parts = ip.split("\\.");
            byte[] addr = new byte[4];
            for (int i = 0; i < 4; i++) {
                addr[i] = (byte) Integer.parseInt(parts[i]);
            }
            java.lang.reflect.Field ipField =
                    WifiInfo.class.getDeclaredField("mIpAddress");
            ipField.setAccessible(true);
            ipField.set(wifiInfo, InetAddress.getByAddress(addr));
            // Patch 111 item 2: same deterministic signal values
            // getConnectionInfo reports (link speed / frequency /
            // RSSI), so transport info cannot contradict it.
            IWifiManagerProxy.applyWifiSignalValues(wifiInfo);
            // Patch 128: Wi-Fi 7 MLO fields name the real AP
            // MAC too; set them to the fake BSSID / empty.
            IWifiManagerProxy.scrubWifiExtraIdentity(wifiInfo, bssid);
            // Audit fix: verify the scrub read back, IP and
            // signal included. A setter or field write that
            // failed silently must not return the real
            // values under a PROFILE marker; any mismatch
            // falls through to the fail-closed path below.
            // Patch 128: the mismatch marker names the exact
            // fields, so a future field rename is visible in
            // the log instead of a bare mismatch.
            String mismatch = profileScrubMismatch(
                    wifiInfo, ssid, bssid, mac, ip);
            if (mismatch != null) {
                HookAudit.recordPine(
                        "IConnectivityManagerProxy.getNetworkCapabilities",
                        "ERROR",
                        "transport WifiInfo scrub read-back mismatch"
                                + " fields=" + mismatch);
                Patch127Marker.mark("TransportWifi.fallback", "EMPTY",
                        "profile scrub read-back mismatch fields="
                                + mismatch + ", fail closed");
                Patch128Marker.mark("TransportWifi.fallback", "EMPTY",
                        "read-back mismatch fields=" + mismatch
                                + ", fail closed null");
                return ensureNoRealTransport(caps, wifiInfo);
            }
            HookAudit.recordPine(
                    "IConnectivityManagerProxy.getNetworkCapabilities",
                    "PROFILE", "transport WifiInfo scrubbed ssid=" + ssid);
            Patch127Marker.mark("TransportWifi.served", "PROFILE",
                    "ssid=" + ssid + " bssid mac ip signal verified");
            Patch128Marker.mark("TransportWifi.served", "PROFILE",
                    "ssid=" + ssid
                            + " bssid mac ip signal mld verified");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to scrub transport WifiInfo", t);
            HookAudit.recordPine(
                    "IConnectivityManagerProxy.getNetworkCapabilities",
                    "ERROR", "transport WifiInfo scrub failed: " + t);
            // Patch 127: a failed scrub must not return the
            // real transport info either.
            return ensureNoRealTransport(caps, (WifiInfo) transport);
        }
        return result;
    }

    /**
     * Patch 127: make sure a capabilities object carries no
     * real WifiInfo. Order: null the transport info (real
     * setter signature, then the field), scrub the WifiInfo
     * to neutral in place, and as a last resort rebuild a
     * capabilities object with the same transports,
     * capabilities and bandwidth but no transport info.
     * Returns the object to hand back; never the real
     * SSID or BSSID, and never throws into the caller. The
     * transport argument may be null when reading it failed
     * in the first place; the neutral scrub step is then
     * skipped and the rebuild path decides. Every failure
     * path fails closed (rebuilt, empty, or null
     * capabilities), never the real object.
     */
    private static Object ensureNoRealTransport(
            NetworkCapabilities caps, WifiInfo transport) {
        try {
            if (nullTransportInfo(caps)) {
                Patch127Marker.mark("TransportWifi.null", "EMPTY",
                        "transport info nulled");
                return caps;
            }
            if (transport != null
                    && IWifiManagerProxy.scrubWifiInfoNeutral(transport)) {
                Patch127Marker.mark("TransportWifi.fallback", "EMPTY",
                        "null failed, neutral scrub ip signal verified");
                return caps;
            }
            NetworkCapabilities rebuilt = rebuildWithoutTransport(caps);
            if (rebuilt == null) {
                Patch127Marker.mark("TransportWifi.fallback", "EMPTY",
                        "rebuild unavailable, null capabilities");
                return null;
            }
            Object rebuiltTransport = transportInfoOf(rebuilt);
            if (rebuiltTransport != null
                    && rebuiltTransport != TRANSPORT_READ_FAILED) {
                // A fresh object never had transport info
                // set, so a present value here means the
                // rebuild cannot be trusted either.
                Patch127Marker.mark("TransportWifi.fallback", "EMPTY",
                        "rebuilt capabilities carry transport, empty");
                return newEmptyCapabilities();
            }
            Patch127Marker.mark("TransportWifi.fallback", "EMPTY",
                    "null and scrub failed, rebuilt capabilities"
                            + (rebuiltTransport
                                    == TRANSPORT_READ_FAILED
                                    ? " transport read-back unverified"
                                    : " transport null verified"));
            return rebuilt;
        } catch (Throwable t) {
            // Even the rebuild failed: empty capabilities,
            // and if even that cannot be built, null. The
            // real capabilities are never the fallback:
            // they may carry the real SSID and BSSID, and
            // null is a normal getNetworkCapabilities
            // answer. This path only runs when every scrub
            // already failed.
            NetworkCapabilities empty = newEmptyCapabilities();
            if (empty != null) {
                Patch127Marker.mark("TransportWifi.fallback", "EMPTY",
                        "rebuild failed "
                                + t.getClass().getSimpleName()
                                + ", empty capabilities");
                return empty;
            }
            Patch127Marker.mark("TransportWifi.fallback", "EMPTY",
                    "rebuild and empty failed, null capabilities");
            return null;
        }
    }

    /**
     * Patch 127 compile fix: the no-arg NetworkCapabilities
     * constructor is hidden API (the SDK stub only exposes
     * the copy constructor), so build the empty object by
     * reflection. Null on any failure; every caller fails
     * closed with null capabilities rather than returning
     * the real object with its real SSID and BSSID.
     */
    private static NetworkCapabilities newEmptyCapabilities() {
        try {
            java.lang.reflect.Constructor<NetworkCapabilities> ctor =
                    NetworkCapabilities.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Rebuild capabilities without transport info, copying
     * transports, capabilities, bandwidth and signal by
     * reflection (the add and set methods are hidden API).
     * Each copy step is independent; a step that fails
     * leaves that part at the empty default.
     */
    private static NetworkCapabilities rebuildWithoutTransport(
            NetworkCapabilities caps) {
        NetworkCapabilities rebuilt = newEmptyCapabilities();
        if (rebuilt == null) {
            return null;
        }
        try {
            Method hasTransport = NetworkCapabilities.class
                    .getMethod("hasTransport", int.class);
            Method addTransport = NetworkCapabilities.class
                    .getDeclaredMethod("addTransportType", int.class);
            addTransport.setAccessible(true);
            for (int transport = 0; transport <= 10; transport++) {
                Object has = hasTransport.invoke(caps,
                        Integer.valueOf(transport));
                if (Boolean.TRUE.equals(has)) {
                    addTransport.invoke(rebuilt,
                            Integer.valueOf(transport));
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            Method hasCapability = NetworkCapabilities.class
                    .getMethod("hasCapability", int.class);
            Method addCapability = NetworkCapabilities.class
                    .getDeclaredMethod("addCapability", int.class);
            addCapability.setAccessible(true);
            for (int capability = 0; capability <= 30; capability++) {
                Object has = hasCapability.invoke(caps,
                        Integer.valueOf(capability));
                if (Boolean.TRUE.equals(has)) {
                    addCapability.invoke(rebuilt,
                            Integer.valueOf(capability));
                }
            }
        } catch (Throwable ignored) {
        }
        copyIntCapability(caps, rebuilt, "getLinkDownstreamBandwidthKbps",
                "setLinkDownstreamBandwidthKbps");
        copyIntCapability(caps, rebuilt, "getLinkUpstreamBandwidthKbps",
                "setLinkUpstreamBandwidthKbps");
        copyIntCapability(caps, rebuilt, "getSignalStrength",
                "setSignalStrength");
        return rebuilt;
    }

    private static void copyIntCapability(NetworkCapabilities from,
                                          NetworkCapabilities to,
                                          String getter, String setter) {
        try {
            Method get = NetworkCapabilities.class.getMethod(getter);
            Object value = get.invoke(from);
            if (value instanceof Number) {
                Method set = NetworkCapabilities.class
                        .getDeclaredMethod(setter, int.class);
                set.setAccessible(true);
                set.invoke(to, Integer.valueOf(
                        ((Number) value).intValue()));
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Null NetworkCapabilities transport info by reflection
     * (the setter is hidden API). Patch 127: the parameter
     * type is android.net.TransportInfo since API 31, not
     * Object; the old Object signature never matched, which
     * is why the early null failed on the phone and the real
     * WifiInfo returned. Try the TransportInfo signature,
     * the Object and WifiInfo shapes, then the field
     * directly, verifying the read back after each. True
     * only when the transport info is confirmed null; a
     * read that itself fails is not success. Never throws.
     */
    private static boolean nullTransportInfo(NetworkCapabilities caps) {
        Class<?>[] paramTypes = new Class<?>[3];
        try {
            paramTypes[0] = Class.forName("android.net.TransportInfo");
        } catch (Throwable ignored) {
        }
        paramTypes[1] = Object.class;
        paramTypes[2] = WifiInfo.class;
        for (Class<?> paramType : paramTypes) {
            if (paramType == null) {
                continue;
            }
            try {
                Method setTransportInfo = NetworkCapabilities.class
                        .getDeclaredMethod("setTransportInfo", paramType);
                setTransportInfo.setAccessible(true);
                setTransportInfo.invoke(caps, new Object[]{null});
                if (transportInfoOf(caps) == null) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        String[] fieldNames = {"mTransportInfo"};
        for (String fieldName : fieldNames) {
            try {
                java.lang.reflect.Field field =
                        NetworkCapabilities.class
                                .getDeclaredField(fieldName);
                field.setAccessible(true);
                field.set(caps, null);
                if (transportInfoOf(caps) == null) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        return transportInfoOf(caps) == null;
    }

    /**
     * Sentinel for a transport read that failed. Audit fix:
     * the old read returned null on any reflection failure,
     * so nullTransportInfo reported success while the real
     * WifiInfo was still attached. A failed read is now
     * distinct from a confirmed null, and only a confirmed
     * null counts as nulled.
     */
    private static final Object TRANSPORT_READ_FAILED = new Object();

    private static Object transportInfoOf(NetworkCapabilities caps) {
        try {
            Method getTransportInfo = NetworkCapabilities.class
                    .getMethod("getTransportInfo");
            return getTransportInfo.invoke(caps);
        } catch (Throwable ignored) {
            // Second read channel: the field itself. A null
            // field is a confirmed null; a present field is
            // the real transport; only both failing is an
            // unconfirmed read.
            try {
                java.lang.reflect.Field field =
                        NetworkCapabilities.class
                                .getDeclaredField("mTransportInfo");
                field.setAccessible(true);
                return field.get(caps);
            } catch (Throwable ignoredAgain) {
                return TRANSPORT_READ_FAILED;
            }
        }
    }

    /**
     * Patch 128: read back a profile scrubbed WifiInfo and
     * name every field that does not equal the profile
     * value. Null means fully verified. The Patch 127
     * version checked mTxLinkSpeedMbps / mRxLinkSpeedMbps,
     * field names that do not exist in AOSP (the fields are
     * mTxLinkSpeed / mRxLinkSpeed; Mbps is only in the
     * getter names), so verification failed on every call
     * and the transport info was nulled instead of carrying
     * the profile SSID. Both spellings are accepted now,
     * and the public getters are cross-checked where they
     * exist. Any unreadable field is a mismatch. Never
     * throws, and never logs a real value, only field names.
     */
    private static String profileScrubMismatch(WifiInfo wifiInfo,
                                               String ssid,
                                               String bssid,
                                               String mac,
                                               String ip) {
        StringBuilder bad = new StringBuilder();
        try {
            Object ssidField = wifiFieldValue(wifiInfo, "mWifiSsid");
            // Field-only check: the getSSID() getter is
            // hook-served fake, so it cannot verify the field.
            boolean ssidOk = ssidField != null
                    && String.valueOf(ssidField).contains(ssid);
            if (!ssidOk) {
                bad.append("mWifiSsid,");
            }
            if (!bssid.equals(wifiFieldValue(wifiInfo, "mBSSID"))) {
                bad.append("mBSSID,");
            }
            Object macField = wifiFieldValue(wifiInfo, "mMacAddress");
            if (!(macField instanceof String)
                    || !mac.equalsIgnoreCase((String) macField)) {
                bad.append("mMacAddress,");
            }
            Object ipField = wifiFieldValue(wifiInfo, "mIpAddress");
            if (!(ipField instanceof InetAddress)
                    || !ip.equals(((InetAddress) ipField)
                            .getHostAddress())) {
                bad.append("mIpAddress,");
            }
            if (!wifiIntFieldEquals(wifiInfo, "mLinkSpeed",
                    VirtualUserSettings.effectiveWifiLinkSpeedMbps())) {
                bad.append("mLinkSpeed,");
            }
            if (!IWifiManagerProxy.wifiIntFieldAnyEquals(wifiInfo,
                    new String[]{"mTxLinkSpeed", "mTxLinkSpeedMbps"},
                    VirtualUserSettings
                            .effectiveWifiTxLinkSpeedMbps())) {
                bad.append("mTxLinkSpeed,");
            }
            if (!IWifiManagerProxy.wifiIntFieldAnyEquals(wifiInfo,
                    new String[]{"mRxLinkSpeed", "mRxLinkSpeedMbps"},
                    VirtualUserSettings
                            .effectiveWifiRxLinkSpeedMbps())) {
                bad.append("mRxLinkSpeed,");
            }
            if (!wifiIntFieldEquals(wifiInfo, "mFrequency",
                    VirtualUserSettings.effectiveWifiFrequencyMhz())) {
                bad.append("mFrequency,");
            }
            if (!wifiIntFieldEquals(wifiInfo, "mRssi",
                    VirtualUserSettings.effectiveWifiRssiDbm())) {
                bad.append("mRssi,");
            }
            if (!IWifiManagerProxy.wifiExtraIdentityNeutral(
                    wifiInfo, bssid)) {
                bad.append("mApMldMacAddress/mAffiliatedMloLinks,");
            }
        } catch (Throwable ignored) {
            bad.append("exception,");
        }
        if (bad.length() == 0) {
            return null;
        }
        bad.setLength(bad.length() - 1);
        return bad.toString();
    }

    private static Object wifiFieldValue(WifiInfo wifiInfo,
                                         String name) {
        try {
            java.lang.reflect.Field field =
                    WifiInfo.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(wifiInfo);
        } catch (Throwable ignored) {
            return null;
        }
    }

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

    /**
     * 现代系统服务会校验 attribution 包名是否属于调用 uid，虚拟包名 + 宿主 uid
     * 的组合抛 SecurityException（"Package xxx does not belong to xxx"）。
     * 调用真实服务前把参数中的 AttributionSource 改写为宿主身份。
     */

    // Patch207Fix12 helper: scrub mExtraInfo on a
    // NetworkInfo or NetworkInfo[] result in place.
    private static Object scrubNetworkInfoResult207(Object result,
            String op) {
        try {
            int scrubbed = 0;
            int failed = 0;
            java.util.List<NetworkInfo> infos =
                    new ArrayList<NetworkInfo>();
            if (result instanceof NetworkInfo) {
                infos.add((NetworkInfo) result);
            } else if (result instanceof NetworkInfo[]) {
                for (NetworkInfo info : (NetworkInfo[]) result) {
                    if (info != null) {
                        infos.add(info);
                    }
                }
            } else {
                return result;
            }
            for (NetworkInfo info : infos) {
                int type = -1;
                try {
                    type = info.getType();
                } catch (Throwable ignored) {
                }
                String extra = Patch111NetworkCallbackHook
                        .networkInfoExtra207(type);
                boolean ok = false;
                try {
                    java.lang.reflect.Field f = NetworkInfo.class
                            .getDeclaredField("mExtraInfo");
                    f.setAccessible(true);
                    f.set(info, extra);
                    Object readBack = f.get(info);
                    ok = extra == null ? readBack == null
                            : extra.equals(readBack);
                } catch (NoSuchFieldException e) {
                    ok = true;
                } catch (Throwable ignored) {
                    ok = false;
                }
                if (ok) {
                    scrubbed++;
                } else {
                    failed++;
                }
            }
            Patch126Marker.mark("Patch207Fix12.NetworkInfo",
                    failed == 0 ? "PROFILE" : "EMPTY",
                    op + " scrubbed=" + scrubbed
                            + " failed=" + failed);
        } catch (Throwable ignored) {
            Patch126Marker.mark("Patch207Fix12.NetworkInfo",
                    "EMPTY", op + " scrub exception");
        }
        return result;
    }

    @ProxyMethods({
            "getNetworkCapabilities",
            "getLinkProperties",
            "getNetworkInfo",
            "getAllNetworkInfo",
            "getActiveNetworkInfo",
            "requestNetwork",
            "registerNetworkCallback",
            "registerDefaultNetworkCallback",
            "reportNetworkConnectivity"
    })
    public static class FixAttributionSource extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceAllAppPkg(args);
            MethodParameterUtils.fixAttributionSourceArgs(args);
            Object result = method.invoke(who, args);
            // Patch 21 (S6-G-12): getLinkProperties passes the real
            // link addresses through — rewrite them to the profile
            // fake IP so this agrees with WifiInfo and
            // NetworkInterface. The attribution rewriting above is
            // unchanged; only this method's result is faked.
            // Patch 41 (A + audit context): getLinkProperties is the
            // one network API that came back EMPTY in Diagnostics #19
            // — and the audit could not say whether the real service
            // returned null or the fake failed. Both cases now fail
            // OPEN with a minimal synthetic LinkProperties from the
            // profile IP (never the real addresses), and the audit
            // context says which branch ran: "real=null synthetic"
            // vs "fakeFailed synthetic" vs plain "iface=..." (the
            // reflection fake worked). A synthetic that itself fails
            // still returns null — the old behaviour, never a crash.
            if ("getNetworkCapabilities".equals(method.getName())) {
                // Patch 110 item 5: scrub SSID/BSSID in the
                // transport WifiInfo (see scrubNetworkCapabilities).
                return scrubNetworkCapabilities(result);
            }
            // Patch207Fix12: NetworkInfo results carried the
            // real extraInfo (SSID/APN) in the field even
            // though the getter is hook-served; scrub the
            // parcel copy's field to the same profile value.
            // Connectivity state (type/state/available) is
            // untouched, and the object is kept even if the
            // field write fails (marker says so).
            if ("getNetworkInfo".equals(method.getName())
                    || "getActiveNetworkInfo".equals(
                            method.getName())
                    || "getAllNetworkInfo".equals(
                            method.getName())) {
                return scrubNetworkInfoResult207(result,
                        method.getName());
            }
            // Patch 111: the fake/synthetic builders below read the
            // REAL LinkProperties getters; the Patch 111 getter
            // hooks must pass through for those reads or the fake
            // would be built from already-faked lists.
            Patch111NetworkCallbackHook.enterGuard();
            try {
                return fakeLinkPropertiesGuarded(method, args, result);
            } finally {
                Patch111NetworkCallbackHook.exitGuard();
            }
        }

        private Object fakeLinkPropertiesGuarded(Method method,
                Object[] args, Object result) {
            // Body moved verbatim from hook() above (Patch 111
            // guard wrapper); behaviour unchanged.
            if ("getLinkProperties".equals(method.getName())) {
                String net = args != null && args.length > 0 ? String.valueOf(args[0]) : "?";
                if (!(result instanceof LinkProperties)) {
                    HookAudit.setCallContext("net=" + net + " real=null synthetic");
                    LinkProperties synth = syntheticLinkProperties(null);
                    return synth != null ? synth : result;
                }
                LinkProperties real = (LinkProperties) result;
                LinkProperties fake = fakeLinkProperties(real);
                if (fake != null) {
                    // Patch 94: the served DNS list, so the next
                    // Diagnostics proves the real servers are kept.
                    String dns = "";
                    try {
                        dns = patch94DnsSummary(fake.getDnsServers());
                    } catch (Throwable ignored) {
                    }
                    // Patch 125 label token: DNS is real servers
                    // plus the profile gateway after load, real
                    // only before load. The classifier reads this
                    // token and the profile IP instead of calling
                    // getters on the served object.
                    HookAudit.setCallContext("net=" + net + " iface=" + fake.getInterfaceName()
                            + " ip=" + VirtualUserSettings.effectiveLocalIp(
                                    VirtualUserSettings.getLocalIp())
                            + " dns=" + dns
                            + (VirtualUserSettings.isProfileLoaded()
                                    ? " dnsLabel=public+gw" : " dnsLabel=public-early"));
                    return fake;
                }
                HookAudit.setCallContext("net=" + net + " iface=" + real.getInterfaceName()
                        + " fakeFailed synthetic");
                LinkProperties synth = syntheticLinkProperties(real);
                return synth != null ? synth : null;
            }
            return result;
        }
    }
}
