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

    // Patch 174: profile-default functional values instead of
    // host state. Every profile phone is a modern gesture-nav
    // device with a navigation bar, and the profile animator
    // scale is the platform default 1.0 (host developer-option
    // scale no longer leaks or freezes clone animations).
    @ProxyMethod("hasNavigationBar")
    public static class HasNavigationBar extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return Boolean.TRUE;
        }
    }

    @ProxyMethod("getCurrentAnimatorScale")
    public static class GetCurrentAnimatorScale extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return Float.valueOf(1.0f);
        }
    }

    // Patch 175: profile insets. Delegate the real
    // InsetsState (live keyboard/visibility state stays
    // correct), then rewrite only the status-bar and
    // navigation-bar source frames to the profile density's
    // platform heights (status 24dp, gesture nav 16dp), so
    // bar heights follow the profile phone, not the host.
    // Best-effort reflection on hidden InsetsState internals;
    // any failure returns the delegated state unchanged.
    @ProxyMethod("getWindowInsets")
    public static class GetWindowInsets extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object state = method.invoke(who, args);
            try {
                Integer dpi = VirtualUserSettings
                        .effectiveScreenDensityDpi();
                if (state == null || dpi == null || dpi <= 0) {
                    return state;
                }
                int statusPx = Math.round(24f * dpi / 160f);
                int navPx = Math.round(16f * dpi / 160f);
                java.lang.reflect.Field sourcesField = state
                        .getClass().getDeclaredField("mSources");
                sourcesField.setAccessible(true);
                Object sources = sourcesField.get(state);
                if (!(sources instanceof android.util.SparseArray)) {
                    return state;
                }
                android.util.SparseArray<?> array =
                        (android.util.SparseArray<?>) sources;
                for (int i = 0; i < array.size(); i++) {
                    Object source = array.valueAt(i);
                    if (source == null) {
                        continue;
                    }
                    java.lang.reflect.Field typeField = source
                            .getClass().getDeclaredField("mType");
                    typeField.setAccessible(true);
                    int type = typeField.getInt(source);
                    java.lang.reflect.Field frameField = source
                            .getClass().getDeclaredField("mFrame");
                    frameField.setAccessible(true);
                    Object frameObj = frameField.get(source);
                    if (!(frameObj instanceof android.graphics.Rect)) {
                        continue;
                    }
                    android.graphics.Rect frame =
                            (android.graphics.Rect) frameObj;
                    // ITYPE_STATUS_BAR=1, ITYPE_NAVIGATION_BAR=2
                    if (type == 1 && frame.height() > 0) {
                        frame.bottom = frame.top + statusPx;
                    } else if (type == 2 && frame.height() > 0) {
                        frame.top = frame.bottom - navPx;
                    }
                }
            } catch (Throwable ignored) {
                // Delegated state stands.
            }
            return state;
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
