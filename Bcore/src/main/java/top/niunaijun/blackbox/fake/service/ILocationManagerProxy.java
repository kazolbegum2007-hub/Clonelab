package top.niunaijun.blackbox.fake.service;

import android.app.PendingIntent;
import android.content.Context;
import android.location.LocationManager;
import android.os.IBinder;
import android.os.IInterface;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Objects;

import black.android.location.BRILocationManagerStub;
import black.android.location.provider.BRProviderProperties;
import black.android.location.provider.ProviderProperties;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.entity.location.BLocation;
import top.niunaijun.blackbox.fake.frameworks.BLocationManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.Patch125Marker;
import top.niunaijun.blackbox.fake.hook.Patch131Marker;
import top.niunaijun.blackbox.fake.hook.ProxyMethods;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.MethodParameterUtils;

/**
 * Created by Milk on 4/8/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class ILocationManagerProxy extends BinderInvocationStub {
    public static final String TAG = "ILocationManagerProxy";

    public ILocationManagerProxy() {
        super(BRServiceManager.get().getService(Context.LOCATION_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRILocationManagerStub.get().asInterface(BRServiceManager.get().getService(Context.LOCATION_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.LOCATION_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
//        Log.d(TAG, "call: " + method.getName());
        MethodParameterUtils.replaceFirstAppPkg(args);
        return super.invoke(proxy, method, args);
    }

    /**
     * The ILocationListener argument of a location call, found by
     * binder interface descriptor rather than by position — the
     * argument list differs between releases (API 31+ adds a featureId
     * argument) and between location methods. Note the repo mirror
     * (black.android.location.ILocationManager) does not declare
     * getCurrentLocation at all, so the method name is matched by the
     * proxy and only the listener is resolved here.
     */
    private static IBinder findLocationListener(Object[] args) {
        if (args == null) {
            return null;
        }
        for (Object arg : args) {
            if (arg instanceof IInterface) {
                IBinder binder = ((IInterface) arg).asBinder();
                if (binder != null && isLocationListener(binder)) {
                    return binder;
                }
            } else if (arg instanceof IBinder) {
                if (isLocationListener((IBinder) arg)) {
                    return (IBinder) arg;
                }
            }
        }
        return null;
    }

    private static boolean isLocationListener(IBinder binder) {
        try {
            String descriptor = binder.getInterfaceDescriptor();
            // Patch 131: getCurrentLocation's callback is an
            // ILocationListener on Android 12 and an
            // ILocationCallback on newer releases; both are
            // the one callback argument of these calls.
            return "android.location.ILocationListener".equals(descriptor)
                    || "android.location.ILocationCallback".equals(descriptor);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Patch 131: listener by descriptor, else the only
     * IInterface argument (the LocationRequest / provider /
     * package arguments are never IInterfaces), else null.
     */
    private static IBinder findListenerOrFallback(Object[] args) {
        IBinder listener = findLocationListener(args);
        if (listener != null || args == null) {
            return listener;
        }
        for (Object arg : args) {
            if (arg instanceof IInterface) {
                try {
                    return ((IInterface) arg).asBinder();
                } catch (Throwable ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    /**
     * Patch 131: the fail-closed return for the method shape
     * that actually arrived (void / boolean / numeric / object
     * such as getCurrentLocation's ICancellationSignal, which
     * answers null = nothing to cancel). Read from the method
     * itself, never guessed per version.
     */
    private static Object defaultReturn(Method method) {
        Class<?> type = method.getReturnType();
        if (type == boolean.class) {
            return Boolean.FALSE;
        }
        if (type == int.class || type == short.class || type == byte.class) {
            return Integer.valueOf(0);
        }
        if (type == long.class) {
            return Long.valueOf(0L);
        }
        if (type == float.class) {
            return Float.valueOf(0f);
        }
        if (type == double.class) {
            return Double.valueOf(0d);
        }
        if (type == char.class) {
            return Character.valueOf('\0');
        }
        return null;
    }

    /**
     * Patch 131 shared fake registration for
     * requestLocationUpdates (pre-Android-12 name) and
     * registerLocationListener (Android 12+ name): route the
     * listener to the fake service, never to real GPS. When
     * the fake service cannot be the delivery path (pattern
     * UNKNOWN, or the seed-gap write did not stick), deliver
     * the resolved fake fix once, directly. With no listener
     * (PendingIntent-only or unrecognised args) swallow: the
     * fake service has no PendingIntent delivery path and
     * delegating would hand the request to real GPS. Never
     * throws — a throw here makes ClassInvocationStub retry
     * the REAL registration.
     */
    private static Object fakeRegister(Method method, Object[] args) {
        try {
            BLocationManager.seedProfileLocationIfGap();
            IBinder listener = findListenerOrFallback(args);
            if (listener == null) {
                Patch131Marker.mark("Location.register.swallowNoListener",
                        "FAKE", method.getName()
                                + (findPendingIntent(args) != null
                                ? " pendingIntent" : " unrecognisedArgs"));
                return defaultReturn(method);
            }
            BLocationManager.get().requestLocationUpdates(listener);
            int pattern = BLocationManager.get().getPatternOrUnknown(
                    BActivityThread.getUserId(),
                    BActivityThread.getAppPackageName());
            if (pattern == BLocationManager.CLOSE_MODE
                    || pattern == BLocationManager.UNKNOWN_MODE) {
                // The fake service loop reads getLocation()
                // under the pattern and would never deliver;
                // one direct fake fix instead of silence.
                BLocation location = BLocationManager.resolvedFakeLocation();
                boolean delivered = location != null
                        && BLocationManager.deliverLocation(
                        listener, location.convert2SystemLocation());
                Patch131Marker.mark("Location.register.directFix",
                        delivered ? "PROFILE" : "FAKE",
                        method.getName() + " pattern=" + pattern
                                + " delivered=" + delivered);
            } else {
                Patch131Marker.mark("Location.register.fakeService",
                        "PROFILE", method.getName());
            }
        } catch (Throwable t) {
            Patch131Marker.mark("Location.register.error", "FAKE",
                    method.getName() + " "
                            + t.getClass().getSimpleName());
        }
        return defaultReturn(method);
    }

    /**
     * Patch 131 shared fake unregistration: remove from the
     * fake service (best effort) and swallow. Never throws.
     */
    private static Object fakeUnregister(Method method, Object[] args) {
        try {
            IBinder listener = findListenerOrFallback(args);
            if (listener != null) {
                BLocationManager.get().removeUpdates(listener);
            }
            Patch131Marker.mark("Location.unregister.fake", "FAKE",
                    method.getName() + (listener != null
                            ? " listener" : " pendingIntentOrUnknown"));
        } catch (Throwable t) {
            Patch131Marker.mark("Location.unregister.error", "FAKE",
                    method.getName() + " "
                            + t.getClass().getSimpleName());
        }
        return defaultReturn(method);
    }

    /**
     * The PendingIntent argument of a location call, found by type
     * rather than by position — the argument list differs between
     * releases and between overloads (API 34+ shifted indices), so
     * no fixed index is safe.
     */
    private static PendingIntent findPendingIntent(Object[] args) {
        if (args == null) {
            return null;
        }
        for (Object arg : args) {
            if (arg instanceof PendingIntent) {
                return (PendingIntent) arg;
            }
        }
        return null;
    }

    // Patch 125: GNSS gate. Fake location OFF delegates every
    // GNSS registration to the real service, exactly like a
    // real phone. The old status hook swallowed registration
    // even with fake off, so a real location app never got
    // satellite status. Fake location ON swallows measurements,
    // navigation message, NMEA and status registration, because
    // real satellite data would contradict the fake position
    // and name the real sky. Unregister follows the same gate:
    // with fake on nothing was ever registered with the real
    // service, so unregister is swallowed too instead of
    // touching a registration that does not exist there.
    // Return values follow the AIDL return type of the method
    // that actually arrived, read from the method itself, so a
    // boolean registration answers true, a void unregister
    // answers nothing and no shape is guessed per version.
    private static Object gnssSwallow(Method method, String what) {
        Class<?> type = method.getReturnType();
        Patch125Marker.mark("Gnss.swallowFakeOn", "FAKE",
                what + " return=" + type.getSimpleName());
        if (type == boolean.class) {
            return Boolean.TRUE;
        }
        if (type == int.class) {
            return Integer.valueOf(0);
        }
        if (type == long.class) {
            return Long.valueOf(0L);
        }
        return null;
    }

    private static Object gnssGate(
            Object who, Method method, Object[] args) throws Throwable {
        if (!BLocationManager.isFakeLocationEnable()) {
            Patch125Marker.mark("Gnss.delegateFakeOff", "REAL",
                    method.getName());
            return method.invoke(who, args);
        }
        return gnssSwallow(method, method.getName());
    }

    @ProxyMethods({
            "registerGnssStatusCallback",
            "unregisterGnssStatusCallback",
            "registerGnssMeasurementsCallback",
            "registerGnssMeasurementsCallbackWithAttributionTag",
            "unregisterGnssMeasurementsCallback",
            "addGnssMeasurementsListener",
            "removeGnssMeasurementsListener",
            "registerGnssNavigationMessageCallback",
            "unregisterGnssNavigationMessageCallback",
            "addGnssNavigationMessageListener",
            "removeGnssNavigationMessageListener",
            "registerGnssNmeaCallback",
            "unregisterGnssNmeaCallback",
            "addGpsStatusListener",
            "registerGnssAntennaInfoListener",
            "unregisterGnssAntennaInfoListener"
    })
    public static class GnssGate extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return gnssGate(who, method, args);
        }
    }

    @ProxyMethods({
            "getGnssYearOfHardware",
            "getGnssCapabilities"
    })
    public static class GnssYearCapabilities extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (!BLocationManager.isFakeLocationEnable()) {
                Patch125Marker.mark("Gnss.delegateFakeOff", "REAL",
                        method.getName());
                return method.invoke(who, args);
            }
            Class<?> type = method.getReturnType();
            if (type == int.class || type == long.class) {
                Patch125Marker.mark("Gnss.yearFakeOn", "FAKE",
                        method.getName() + " zero");
                return type == int.class
                        ? Integer.valueOf(0) : Long.valueOf(0L);
            }
            // Capabilities object shape: try an empty builder
            // result by reflection, else null, the documented
            // no capabilities answer on older shapes.
            Object empty = emptyGnssCapabilities(type);
            Patch125Marker.mark("Gnss.capabilitiesFakeOn", "FAKE",
                    method.getName() + (empty == null
                            ? " null" : " empty"));
            return empty;
        }

        private static Object emptyGnssCapabilities(Class<?> type) {
            try {
                Class<?> builderClass = Class.forName(
                        type.getName() + "$Builder");
                Object builder = builderClass
                        .getDeclaredConstructor().newInstance();
                Method build = builderClass.getMethod("build");
                Object result = build.invoke(builder);
                return type.isInstance(result) ? result : null;
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    @ProxyMethod("getLastLocation")
    public static class GetLastLocation extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                // Patch 131: resolved fake (pattern, else
                // profile, else stored); no fake fix means
                // "no last known location" (null), never real
                // and never a throw into the dispatcher's
                // real-call fallback.
                try {
                    BLocationManager.seedProfileLocationIfGap();
                    BLocation location = BLocationManager.resolvedFakeLocation();
                    Patch131Marker.mark("Location.getLast",
                            location == null ? "FAKE" : "PROFILE",
                            location == null ? "no fake fix, null" : "fake fix");
                    return location == null ? null
                            : location.convert2SystemLocation();
                } catch (Throwable t) {
                    Patch131Marker.mark("Location.getLast.error", "FAKE",
                            t.getClass().getSimpleName());
                    return null;
                }
            }
            Patch131Marker.mark("Location.getLast.delegate", "REAL",
                    "fake off, no profile seed gap");
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getCurrentLocation")
    public static class GetCurrentLocation extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                // One-shot request (API 30+): never let it reach
                // the real GPS while the gate is on. Patch 131:
                // deliver the resolved fake fix through
                // whichever callback shape arrived
                // (onLocationChanged(List) on Android 12+,
                // onLocationChanged(Location) older,
                // onLocation(Location) newer) — the old mirror
                // call only knew the single-Location shape, so
                // Android 12+ callers got no answer at all.
                // With no fake fix, deliver the empty answer
                // (empty list / null) so the caller's consumer
                // completes with null instead of hanging, and
                // still never call the real service.
                try {
                    BLocationManager.seedProfileLocationIfGap();
                    BLocation location = BLocationManager.resolvedFakeLocation();
                    IBinder listener = findListenerOrFallback(args);
                    boolean delivered = listener != null
                            && BLocationManager.deliverLocation(listener,
                            location == null ? null
                                    : location.convert2SystemLocation());
                    Patch131Marker.mark("Location.getCurrent",
                            location == null ? "FAKE" : "PROFILE",
                            "fix=" + (location != null)
                                    + " delivered=" + delivered);
                } catch (Throwable t) {
                    Patch131Marker.mark("Location.getCurrent.error", "FAKE",
                            t.getClass().getSimpleName());
                }
                // Void on older shapes, ICancellationSignal
                // (null = nothing to cancel) on newer ones.
                return defaultReturn(method);
            }
            Patch131Marker.mark("Location.getCurrent.delegate", "REAL",
                    "fake off, no profile seed gap");
            return method.invoke(who, args);
        }
    }

    // Patch 131: Android 12 renamed the registration surface.
    // requestLocationUpdates / removeUpdates below are the
    // pre-12 binder names; on Android 12+ LocationManager
    // calls registerLocationListener /
    // registerLocationPendingIntent instead, which had NO
    // hook — ClassInvocationStub delegated them to the real
    // service, so a clone with fake location ON still
    // registered with real GPS and received real fixes.
    // These hooks close that: gate on = fake service /
    // swallow, gate off (deliberate OFF or no profile
    // location) = real registration, exactly like the old
    // names. Unregister counterparts follow the same gate,
    // with a best-effort fake removal before a real
    // unregister so a gate flip mid-registration cannot
    // strand a fake listener.
    @ProxyMethods({
            "registerLocationListener",
            "registerLocationPendingIntent"
    })
    public static class RegisterLocation extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                return fakeRegister(method, args);
            }
            Patch131Marker.mark("Location.register.delegate", "REAL",
                    method.getName());
            return method.invoke(who, args);
        }
    }

    @ProxyMethods({
            "unregisterLocationListener",
            "unregisterLocationPendingIntent"
    })
    public static class UnregisterLocation extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                return fakeUnregister(method, args);
            }
            try {
                IBinder listener = findListenerOrFallback(args);
                if (listener != null) {
                    BLocationManager.get().removeUpdates(listener);
                }
            } catch (Throwable ignored) {
            }
            Patch131Marker.mark("Location.unregister.delegate", "REAL",
                    method.getName());
            return method.invoke(who, args);
        }
    }

    // Patch 131: flush against a fake registration must not
    // reach the real service (it holds no such registration)
    // and must not hang the caller: answer onFlushComplete
    // when a listener + request code can be found.
    @ProxyMethods({
            "requestListenerFlush",
            "requestPendingIntentFlush"
    })
    public static class RequestFlush extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (!BLocationManager.isFakeLocationEnable()) {
                return method.invoke(who, args);
            }
            try {
                IBinder listener = findListenerOrFallback(args);
                int requestCode = 0;
                if (args != null) {
                    for (Object arg : args) {
                        if (arg instanceof Integer) {
                            requestCode = ((Integer) arg).intValue();
                        }
                    }
                }
                boolean delivered = false;
                if (listener != null) {
                    try {
                        IInterface iface = black.android.location
                                .BRILocationListenerStub.get()
                                .asInterface(listener);
                        Object target = iface != null
                                ? (Object) iface : (Object) listener;
                        Method flush = target.getClass().getMethod(
                                "onFlushComplete", int.class);
                        try {
                            flush.setAccessible(true);
                        } catch (Throwable ignored) {
                        }
                        flush.invoke(target, Integer.valueOf(requestCode));
                        delivered = true;
                    } catch (Throwable ignored) {
                    }
                }
                Patch131Marker.mark("Location.flush.fake", "FAKE",
                        method.getName() + " delivered=" + delivered);
            } catch (Throwable t) {
                Patch131Marker.mark("Location.flush.error", "FAKE",
                        t.getClass().getSimpleName());
            }
            return defaultReturn(method);
        }
    }

    @ProxyMethod("requestLocationUpdates")
    public static class RequestLocationUpdates extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                // S3-D14 arg scanning lives in fakeRegister
                // (Patch 131), shared with the Android 12+
                // registerLocationListener name.
                return fakeRegister(method, args);
            }
            Patch131Marker.mark("Location.register.delegate", "REAL",
                    method.getName());
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("removeUpdates")
    public static class RemoveUpdates extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                // S3-D9: the listener lives in the fake
                // service, so remove it there. Patch 131:
                // shared with unregisterLocationListener.
                return fakeUnregister(method, args);
            }
            // Gate off: the real service owns the registration.
            // Best-effort fake removal first (gate-flip strand
            // guard, as in UnregisterLocation), then delegate.
            try {
                IBinder listener = findListenerOrFallback(args);
                if (listener != null) {
                    BLocationManager.get().removeUpdates(listener);
                }
            } catch (Throwable ignored) {
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getProviderProperties")
    public static class GetProviderProperties extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 131: provider properties are capabilities,
            // not a fix, so the real object is still the base
            // (mutated under the gate). But a null result or a
            // mirror failure must not throw into the
            // dispatcher's real-call retry.
            Object providerProperties;
            try {
                providerProperties = method.invoke(who, args);
            } catch (Throwable t) {
                if (BLocationManager.isFakeLocationEnable()) {
                    Patch131Marker.mark("Location.providerProperties.error",
                            "FAKE", t.getClass().getSimpleName());
                    return null;
                }
                throw t;
            }
            if (providerProperties != null
                    && BLocationManager.isFakeLocationEnable()) {
                try {
                    BRProviderProperties.get(providerProperties)._set_mHasNetworkRequirement(false);
                    if (BLocationManager.get().getCell(BActivityThread.getUserId(), BActivityThread.getAppPackageName()) == null) {
                        BRProviderProperties.get(providerProperties)._set_mHasCellRequirement(false);
                    }
                } catch (Throwable t) {
                    Patch131Marker.mark("Location.providerProperties.mutateError",
                            "FAKE", t.getClass().getSimpleName());
                }
            }
            // Return the mutated object, not a second fresh call —
            // invoking the real method again discards the fake.
            return providerProperties;
        }
    }

    @ProxyMethod("removeGpsStatusListener")
    public static class RemoveGpsStatusListener extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 125: same GNSS gate as registration. Fake
            // off delegates, fake on swallows with the AIDL
            // return shape of the method that arrived.
            return gnssGate(who, method, args);
        }
    }

    @ProxyMethod("getBestProvider")
    public static class GetBestProvider extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                return LocationManager.GPS_PROVIDER;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getAllProviders")
    public static class GetAllProviders extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 39: fake location OFF means the real provider
            // state — pass through, like getLastLocation does.
            // Fake ON keeps the old fixed [GPS, NETWORK] answer.
            if (BLocationManager.isFakeLocationEnable()) {
                return Arrays.asList(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER);
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("isProviderEnabledForUser")
    public static class isProviderEnabledForUser extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 39: fake location OFF means the real enabled
            // state — pass through. Fake ON keeps GPS-only.
            if (!BLocationManager.isFakeLocationEnable()) {
                return method.invoke(who, args);
            }
            // Patch 131: first String argument, not a blind
            // args[0] cast — a shape change must not throw
            // into the dispatcher's real-call fallback.
            String provider = null;
            if (args != null) {
                for (Object arg : args) {
                    if (arg instanceof String) {
                        provider = (String) arg;
                        break;
                    }
                }
            }
            return Objects.equals(provider, LocationManager.GPS_PROVIDER);
        }
    }

    @ProxyMethod("setExtraLocationControllerPackageEnabled")
    public static class setExtraLocationControllerPackageEnabled extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return 0;
        }
    }
}
