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

import black.android.location.BRILocationListener;
import black.android.location.BRILocationListenerStub;
import black.android.location.BRILocationManagerStub;
import black.android.location.provider.BRProviderProperties;
import black.android.location.provider.ProviderProperties;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.entity.location.BLocation;
import top.niunaijun.blackbox.fake.frameworks.BLocationManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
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
            return "android.location.ILocationListener".equals(binder.getInterfaceDescriptor());
        } catch (Throwable ignored) {
            return false;
        }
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

    @ProxyMethod("registerGnssStatusCallback")
    public static class RegisterGnssStatusCallback extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // todo
            return true;
        }
    }

    @ProxyMethod("getLastLocation")
    public static class GetLastLocation extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                // No stored location means "no last known location",
                // not a crash: convert2SystemLocation() on null NPEs.
                BLocation location = BLocationManager.get().getLocation(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
                return location == null ? null : location.convert2SystemLocation();
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getLastKnownLocation")
    public static class GetLastKnownLocation extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                // No stored location means "no last known location",
                // not a crash: convert2SystemLocation() on null NPEs.
                BLocation location = BLocationManager.get().getLocation(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
                return location == null ? null : location.convert2SystemLocation();
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getCurrentLocation")
    public static class GetCurrentLocation extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                // One-shot request (API 30+): never let it reach the
                // real GPS while fake location is on. Deliver the
                // stored fake location through the ILocationListener
                // argument; with no stored location there is no
                // answer at all (and still no call to the real service).
                BLocation location = BLocationManager.get().getLocation(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
                if (location != null) {
                    IBinder listener = findLocationListener(args);
                    if (listener != null) {
                        try {
                            IInterface listenerInterface = BRILocationListenerStub.get().asInterface(listener);
                            BRILocationListener.get(listenerInterface).onLocationChanged(location.convert2SystemLocation());
                        } catch (Throwable ignored) {
                        }
                    }
                }
                // getCurrentLocation returns void.
                return null;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("requestLocationUpdates")
    public static class RequestLocationUpdates extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                // S3-D14: scan args by type instead of assuming the
                // listener is args[1] — API 34+ overloads shifted the
                // indices, so PendingIntent-only callers fell through
                // to real GPS. Descriptor match first; any binder arg
                // as fallback (the only IInterface in these overloads
                // is the listener).
                IBinder listener = findLocationListener(args);
                if (listener == null && args != null) {
                    for (Object arg : args) {
                        if (arg instanceof IInterface) {
                            listener = ((IInterface) arg).asBinder();
                            break;
                        }
                    }
                }
                if (listener != null) {
                    BLocationManager.get().requestLocationUpdates(listener);
                    return 0;
                }
                if (findPendingIntent(args) != null) {
                    // PendingIntent-only while fake is on: swallow.
                    // The fake service has no PendingIntent delivery
                    // path, and delegating would hand the request to
                    // real GPS.
                    return 0;
                }
                // Unrecognised args while fake is on: never delegate
                // to real GPS.
                return 0;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("removeUpdates")
    public static class RemoveUpdates extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (BLocationManager.isFakeLocationEnable()) {
                // S3-D9: the fake path only when fake is on — the
                // listener lives in the fake service, so remove it
                // there. With fake off the real service owns the
                // registration; removing only from the fake service
                // would leave real updates flowing.
                if (args != null) {
                    for (Object arg : args) {
                        if (arg instanceof IInterface) {
                            BLocationManager.get().removeUpdates(((IInterface) arg).asBinder());
                            return 0;
                        }
                    }
                }
                // PendingIntent-based removal, or unrecognised args:
                // nothing is registered in the fake service for it,
                // and the real service never received the request
                // while fake is on, so there is nothing to remove.
                return 0;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getProviderProperties")
    public static class GetProviderProperties extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object providerProperties = method.invoke(who, args);
            if (BLocationManager.isFakeLocationEnable()) {
                BRProviderProperties.get(providerProperties)._set_mHasNetworkRequirement(false);
                if (BLocationManager.get().getCell(BActivityThread.getUserId(), BActivityThread.getAppPackageName()) == null) {
                    BRProviderProperties.get(providerProperties)._set_mHasCellRequirement(false);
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
            // todo
            return 0;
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
            return Arrays.asList(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER);
        }
    }

    @ProxyMethod("isProviderEnabledForUser")
    public static class isProviderEnabledForUser extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            String provider = (String) args[0];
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
