package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.net.IpPrefix;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.RouteInfo;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import black.android.net.BRIConnectivityManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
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
            // setDnsServers / setRoutes and the RouteInfo (IpPrefix,
            // InetAddress, String) constructor are all hidden from the
            // SDK 28 stubs Bcore compiles against, so they are reached
            // by reflection below. The real object is copied first and
            // never mutated.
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
            setDnsServers(fake, Collections.singletonList(gatewayAddr));
            List<RouteInfo> routes = new ArrayList<>();
            for (RouteInfo route : real.getRoutes()) {
                if (route.getGateway() != null && route.getDestination() != null) {
                    routes.add(newRouteInfo(route.getDestination(), gatewayAddr, route.getInterface()));
                } else {
                    // Directly-connected route (no gateway) or a
                    // route with no destination: it carries no real
                    // gateway address, so it is kept as-is.
                    routes.add(route);
                }
            }
            setRoutes(fake, routes);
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
     * setLinkAddresses/setDnsServers/setRoutes) — parseIp is pure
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
                        for (RouteInfo route : routes) {
                            if (route != null && route.getDestination() != null) {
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
            try {
                addDnsServer(synth, gatewayAddr);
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
            return synth;
        } catch (Throwable t) {
            Log.w(TAG, "Failed to build synthetic LinkProperties", t);
            return null;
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
        // and setRoutes below.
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

    private static void setRoutes(LinkProperties fake, List<RouteInfo> routes) throws Throwable {
        // Patch 46: AOSP signature is setRoutes(Collection<RouteInfo>)
        // — see setLinkAddresses above; List.class threw NoSuchMethodException.
        Method m = LinkProperties.class.getDeclaredMethod("setRoutes", Collection.class);
        m.setAccessible(true);
        m.invoke(fake, routes);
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
     * 现代系统服务会校验 attribution 包名是否属于调用 uid，虚拟包名 + 宿主 uid
     * 的组合抛 SecurityException（"Package xxx does not belong to xxx"）。
     * 调用真实服务前把参数中的 AttributionSource 改写为宿主身份。
     */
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
                    HookAudit.setCallContext("net=" + net + " iface=" + fake.getInterfaceName());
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
