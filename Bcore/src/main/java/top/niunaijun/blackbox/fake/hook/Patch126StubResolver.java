package top.niunaijun.blackbox.fake.hook;

import android.os.IBinder;

import java.lang.reflect.Method;

import black.android.os.BRServiceManager;

/**
 * Patch 126 item 1.2: resolve the correct AIDL Stub for a
 * service whose proxy used to wrap the wrong interface
 * (fingerprint wrapped IGraphicsStats, system_update wrapped
 * IAutoFillManager, wifiscanner wrapped IWifiManager). With a
 * wrong interface the proxy object never matched the service
 * descriptor, asInterface built a real stub proxy around the
 * binder, and every call went to the real service while Hook
 * health said OK.
 *
 * A candidate is accepted only when its interface name equals
 * the binder descriptor, so a renamed or absent interface can
 * never register a wrong proxy again. No match returns null:
 * ClassInvocationStub then records SKIPPED and the real
 * service stays reachable exactly as before, with a marker
 * saying so. Never throws.
 */
public final class Patch126StubResolver {
    private Patch126StubResolver() {
    }

    public static Object resolve(String serviceName, String[] candidates) {
        try {
            IBinder binder = BRServiceManager.get().getService(serviceName);
            if (binder == null) {
                Patch126Marker.mark("ProxyStub.skipped", "EMPTY",
                        serviceName + " service absent");
                return null;
            }
            String descriptor = null;
            try {
                descriptor = binder.getInterfaceDescriptor();
            } catch (Throwable ignored) {
            }
            if (descriptor == null || descriptor.isEmpty()) {
                // Audit fix: a null descriptor proves nothing
                // about the interface, so no candidate may be
                // accepted on a guess. The real service stays
                // reachable and the marker says REAL.
                // Patch205: binder exists, descriptor null
                // -> FAILED like mismatch, gate blocks.
                Patch126Marker.mark("Patch205.StubNullDesc",
                        "ERROR", serviceName);
                top.niunaijun.blackbox.app.HookHealth
                        .recordFailed(
                                "proxy.stub." + serviceName,
                                new IllegalStateException(
                                        "descriptor null"));
                return null;
            }
            if (candidates != null) {
                for (String candidate : candidates) {
                    if (candidate == null) {
                        continue;
                    }
                    if (!descriptor.equals(candidate)) {
                        continue;
                    }
                    try {
                        Class<?> stub = Class.forName(candidate + "$Stub");
                        Method asInterface = stub.getMethod(
                                "asInterface", IBinder.class);
                        Object who = asInterface.invoke(null, binder);
                        if (who != null) {
                            // Patch 165: BY_DESIGN, not PROFILE
                            // -- the real service binder is
                            // wrapped; no profile value is served.
                            Patch126Marker.mark("ProxyStub.served",
                                    "BY_DESIGN",
                                    serviceName + " " + candidate);
                            return who;
                        }
                    } catch (Throwable ignored) {
                        // Try the next candidate name.
                    }
                }
            }
            // Patch203Fix13: binder exists but descriptor
            // unmatched -> FAILED identity key, gate blocks
            // instead of real service reachable.
            Patch126Marker.mark("Patch203Fix13.StubMismatch",
                    "EMPTY", serviceName + " descriptor="
                            + descriptor);
            top.niunaijun.blackbox.app.HookHealth
                    .recordFailed("proxy.stub." + serviceName,
                            new IllegalStateException(
                                    "descriptor unmatched"));
            return null;
        } catch (Throwable e) {
            // Patch206: outer failure also FAILED, gate blocks.
            Patch126Marker.mark("Patch206.StubError", "ERROR",
                    serviceName + " " + e.getClass().getSimpleName());
            top.niunaijun.blackbox.app.HookHealth
                    .recordFailed("proxy.stub." + serviceName, e);
            return null;
        }
    }
}
