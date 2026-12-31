package top.niunaijun.blackbox.fake.service;

import android.graphics.Point;
import android.os.IInterface;

import java.lang.reflect.Method;

import black.android.os.BRServiceManager;
import black.android.view.BRIWindowManagerStub;
import black.android.view.BRWindowManagerGlobal;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;

/**
 * Created by Milk on 4/6/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class IWindowManagerProxy extends BinderInvocationStub {
    public static final String TAG = "WindowManagerStub";

    public IWindowManagerProxy() {
        super(BRServiceManager.get().getService("window"));
    }

    @Override
    protected Object getWho() {
        return BRIWindowManagerStub.get().asInterface(BRServiceManager.get().getService("window"));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("window");
        BRWindowManagerGlobal.get()._set_sWindowManagerService(null);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    // Patch 167: display-size getters fill the out Point from
    // the CURRENT profile's effective screen (model panel row
    // wins, same getters IDisplayManagerProxy.getDisplayInfo
    // uses), so changing the profile changes the answer and
    // every read path agrees. No profile screen set, or a
    // non-default display, delegates to the real service.
    private static boolean fillProfileDisplaySize(Object[] args) {
        if (args == null || args.length < 2
                || !(args[0] instanceof Integer)
                || ((Integer) args[0]) != 0
                || !(args[1] instanceof Point)) {
            return false;
        }
        Integer width = VirtualUserSettings.effectiveScreenWidth();
        Integer height = VirtualUserSettings.effectiveScreenHeight();
        if (width == null || height == null) {
            return false;
        }
        ((Point) args[1]).set(width, height);
        return true;
    }

    @ProxyMethod("getInitialDisplaySize")
    public static class GetInitialDisplaySize extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (fillProfileDisplaySize(args)) {
                return null;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getBaseDisplaySize")
    public static class GetBaseDisplaySize extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (fillProfileDisplaySize(args)) {
                return null;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("openSession")
    public static class OpenSession extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            IInterface session = (IInterface) method.invoke(who, args);
            IWindowSessionProxy IWindowSessionProxy = new IWindowSessionProxy(session);
            IWindowSessionProxy.injectHook();
            return IWindowSessionProxy.getProxyInvocation();
        }
    }
}
