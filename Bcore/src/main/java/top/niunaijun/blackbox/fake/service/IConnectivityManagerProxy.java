package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.net.IpPrefix;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.RouteInfo;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import black.android.net.BRIConnectivityManagerStub;
import black.android.os.BRServiceManager;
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
                addresses.add(newLinkAddress(fakeAddr, linkAddress.getPrefixLength()));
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
            return null;
        }
    }

    // Hidden members of LinkProperties / LinkAddress / RouteInfo,
    // reached by reflection (see fakeLinkProperties). Each throws on
    // failure so the caller falls through to the null fail-safe.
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
        Method m = LinkProperties.class.getDeclaredMethod("setLinkAddresses", List.class);
        m.setAccessible(true);
        m.invoke(fake, addresses);
    }

    private static void setDnsServers(LinkProperties fake, List<InetAddress> dns) throws Throwable {
        Method m = LinkProperties.class.getDeclaredMethod("setDnsServers", List.class);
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
        Method m = LinkProperties.class.getDeclaredMethod("setRoutes", List.class);
        m.setAccessible(true);
        m.invoke(fake, routes);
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
            if ("getLinkProperties".equals(method.getName()) && result instanceof LinkProperties) {
                return fakeLinkProperties((LinkProperties) result);
            }
            return result;
        }
    }
}
