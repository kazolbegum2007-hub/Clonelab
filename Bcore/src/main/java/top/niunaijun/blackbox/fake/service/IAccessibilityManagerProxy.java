package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import java.lang.reflect.Method;

import black.android.os.BRServiceManager;
import black.android.view.accessibility.BRIAccessibilityManagerStub;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.system.user.BUserHandle;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.hook.ProxyMethods;

import java.util.ArrayList;

/**
 * Created by Milk on 4/25/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class IAccessibilityManagerProxy extends BinderInvocationStub {

    public IAccessibilityManagerProxy() {
        super(BRServiceManager.get().getService(Context.ACCESSIBILITY_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIAccessibilityManagerStub.get().asInterface(BRServiceManager.get().getService(Context.ACCESSIBILITY_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.ACCESSIBILITY_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    // Patch 174: profile accessibility default is no extra
    // interactive timeout, so the caller's original timeout
    // stands; host accessibility settings no longer leak.
    @ProxyMethod("getRecommendedTimeoutMillis")
    public static class GetRecommendedTimeoutMillis extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null && args.length > 0
                    && args[0] instanceof Integer) {
                return args[0];
            }
            return Integer.valueOf(0);
        }
    }

    // Patch 126 item 1.34: enabled and installed service
    // lists answer empty, so host accessibility services are
    // not named to the guest. Event delivery is untouched.
    @ProxyMethods({"getInstalledAccessibilityServiceList",
            "getEnabledAccessibilityServiceList"})
    public static class EmptyServiceList extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) {
            Patch126Marker.mark("AccessibilityList.empty", "EMPTY",
                    method.getName());
            return new ArrayList<Object>();
        }
    }

    @ProxyMethods({"interrupt", "sendAccessibilityEvent", "addClient",
            "addAccessibilityInteractionConnection", "getWindowToken"})
    public static class ReplaceUserId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null) {
                int index = args.length - 1;
                Object arg = args[index];
                if (arg instanceof Integer) {
                    ApplicationInfo applicationInfo = BlackBoxCore.getContext().getApplicationInfo();
                    args[index] = BUserHandle.getUserId(applicationInfo.uid);
                }
            }
            return method.invoke(who, args);
        }
    }
}
