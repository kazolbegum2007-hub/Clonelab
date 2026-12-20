package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.IBinder;

import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.fake.hook.Patch126StubResolver;
import top.niunaijun.blackbox.fake.service.base.PkgMethodProxy;

import java.lang.reflect.Method;

/**
 * @author Findger
 * @function
 * @date :2022/4/2 22:40
 **/
public class IFingerprintManagerProxy extends BinderInvocationStub {
    public IFingerprintManagerProxy() {
        super(BRServiceManager.get().getService(Context.FINGERPRINT_SERVICE));
    }

    @Override
    protected Object getWho() {
        // Patch 126 item 1.2: this used to wrap the fingerprint
        // binder as IGraphicsStats, so no call ever routed here.
        return Patch126StubResolver.resolve(
                Context.FINGERPRINT_SERVICE, new String[]{
                        "android.hardware.fingerprint.IFingerprintService",
                        "android.hardware.biometrics.fingerprint.IFingerprintService",
                        "android.hardware.fingerprint.IFingerprintManager",
                });
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.FINGERPRINT_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    protected void onBindMethod() {
        super.onBindMethod();
        addMethodHook(new PkgMethodProxy("hasEnrolledFingerprints"));
        addMethodHook(new PkgMethodProxy("authenticate"));
        addMethodHook(new PkgMethodProxy("cancelAuthentication"));
        addMethodHook(new PkgMethodProxy("getEnrolledFingerprints"));
        // Audit fix (B8): getAuthenticatorId is NOT hooked.
        // The authenticator id is bound into guest crypto
        // key invalidation checks; answering a seed derived
        // id while authenticate and hasEnrolledFingerprints
        // run on the real hardware can break biometric login
        // activation. Those paths pass through to the real
        // service (PkgMethodProxy only substitutes the host
        // package name the service uid check requires), the
        // enrolled state stays real, and the authenticator
        // id stays real with them.
        addMethodHook("isHardwareDetected", new MethodHook() {
            @Override
            protected Object hook(Object who, Method method,
                    Object[] args) throws Throwable {
                Boolean feature = VirtualUserSettings
                        .systemFeatureOverride(
                                "android.hardware.fingerprint");
                if (feature != null
                        && VirtualUserSettings.isIdentityReady()) {
                    Patch126Marker.mark("ProxyStub.served",
                            "PROFILE",
                            "fingerprint hardware " + feature);
                    return feature;
                }
                top.niunaijun.blackbox.utils.MethodParameterUtils.replaceFirstAppPkg(args);
                return method.invoke(who, args);
            }
        });
    }
}
