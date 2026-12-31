package top.niunaijun.blackbox.fake.service;

import android.graphics.Point;
import android.os.IInterface;

import java.lang.reflect.Method;

import black.android.hardware.display.BRDisplayManagerGlobal;
import top.niunaijun.blackbox.app.Patch126Profile;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.service.base.PkgMethodProxy;
import top.niunaijun.blackbox.utils.MethodParameterUtils;

/**
 * Created by Milk on 4/16/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class IDisplayManagerProxy extends ClassInvocationStub {

    public IDisplayManagerProxy() {
    }

    @Override
    protected Object getWho() {
        return BRDisplayManagerGlobal.get(BRDisplayManagerGlobal.get().getInstance()).mDm();
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        Object dmg = BRDisplayManagerGlobal.get().getInstance();
        BRDisplayManagerGlobal.get(dmg)._set_mDm(getProxyInvocation());
    }

    @Override
    public boolean isBadEnv() {
        Object dmg = BRDisplayManagerGlobal.get().getInstance();
        IInterface mDm = BRDisplayManagerGlobal.get(dmg).mDm();
        return mDm != getProxyInvocation();
    }


    // Patch 167: stable display size from the CURRENT
    // profile's effective screen, same getters as
    // getDisplayInfo below; no profile screen delegates real.
    @ProxyMethod("getStableDisplaySize")
    public static class GetStableDisplaySize extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Integer width = VirtualUserSettings.effectiveScreenWidth();
            Integer height = VirtualUserSettings.effectiveScreenHeight();
            if (width != null && height != null && args != null
                    && args.length > 0 && args[0] instanceof Point) {
                ((Point) args[0]).set(width, height);
                return null;
            }
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("createVirtualDisplay")
    public static class CreateVirtualDisplay extends MethodHook {

        @Override
        protected String getMethodName() {
            return "createVirtualDisplay";
        }

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            return method.invoke(who, args);
        }
    }

    /**
     * Screen size and density (Patch 17): when the profile sets a
     * screen value, the main display (id 0) reports that value
     * instead of the phone's real resolution and DPI. Only the
     * logical and physical size/density are changed; the real window
     * frame (appWidth/appHeight) is left alone, so the app still
     * fills the real screen. No screen set in the profile means the
     * real values, as before. Note: the resolution is model-level
     * (every phone of this model reports the same), so this only
     * matters for a fuzzy fingerprint — and a faked size can make
     * an app lay out slightly differently (smaller/larger text and
     * icons). If an app's UI looks wrong, set the screen back to
     * System default in the profile.
     *
     * Patch 21 (Audit 7 S4-D7): each field is faked independently
     * when its own profile value is set — a profile that sets only
     * the DPI no longer needs a width/height too (and vice versa).
     * The dead physicalDensityDpi write is deleted: that is
     * (almost certainly) not a real DisplayInfo field.
     *
     * android.view.DisplayInfo is a hidden API: it is not in the
     * public SDK stubs, so it cannot be imported or named in code
     * (that fails the build with "cannot find symbol"). The hook
     * therefore checks the class by name and sets the fields by
     * reflection, each field best-effort — a field missing on some
     * Android version is skipped instead of breaking the call.
     */
    @ProxyMethod("getDisplayInfo")
    public static class GetDisplayInfo extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object info = method.invoke(who, args);
            // Patch 110 item 1: model-corrected effective screen —
            // the same getters Resources/Display/WindowMetrics use,
            // so every read path agrees and a preset can never
            // contradict the profile model's panel.
            Integer width = VirtualUserSettings.effectiveScreenWidth();
            Integer height = VirtualUserSettings.effectiveScreenHeight();
            Integer dpi = VirtualUserSettings.effectiveScreenDensityDpi();
            if (info != null
                    && "android.view.DisplayInfo".equals(info.getClass().getName())) {
                if (args != null && args.length > 0 && args[0] instanceof Integer
                        && ((Integer) args[0]) == 0) {
                    // Patch 21 (Audit 7 S4-D7): fake each field
                    // independently when its own profile value is set.
                    if (width != null) {
                        setIntField(info, "logicalWidth", width);
                        setIntField(info, "physicalWidth", width);
                    }
                    if (height != null) {
                        setIntField(info, "logicalHeight", height);
                        setIntField(info, "physicalHeight", height);
                    }
                    if (dpi != null) {
                        setIntField(info, "logicalDensityDpi", dpi);
                        setFloatField(info, "physicalXDpi", dpi);
                        setFloatField(info, "physicalYDpi", dpi);
                    }
                    // Patch 126 item 1.8: refresh rate and the
                    // supported mode list follow the profile
                    // panel when a profile screen is set. HDR
                    // and cutout fields are left alone, a null
                    // there can break guest readers.
                    if (width != null && height != null) {
                        float refresh =
                                Patch126Profile.refreshRateHz();
                        setFloatField(info, "refreshRate", refresh);
                        try {
                            // Hidden constructor in the SDK
                            // stubs; reflection helper, null
                            // leaves supportedModes real.
                            android.view.Display.Mode mode =
                                    Patch126Profile.makeDisplayMode(
                                            width.intValue(),
                                            height.intValue(),
                                            refresh);
                            if (mode == null) {
                                throw new IllegalStateException(
                                        "mode construct failed");
                            }
                            java.lang.reflect.Field modes =
                                    info.getClass()
                                            .getDeclaredField(
                                                    "supportedModes");
                            modes.setAccessible(true);
                            modes.set(info,
                                    new android.view.Display.Mode[]{
                                            mode});
                            setIntField(info, "modeId", 1);
                            setIntField(info, "defaultModeId", 1);
                        } catch (Throwable ignored) {
                            // Field shape differs; refresh
                            // above still stands.
                        }
                        Patch126Marker.mark("DisplayMode.served",
                                "PROFILE",
                                "DisplayInfo refresh=" + refresh);
                    }
                }
            }
            return info;
        }

        private static void setIntField(Object target, String name, int value) {
            try {
                java.lang.reflect.Field field = target.getClass().getDeclaredField(name);
                field.setAccessible(true);
                field.setInt(target, value);
            } catch (Throwable ignored) {
            }
        }

        private static void setFloatField(Object target, String name, float value) {
            try {
                java.lang.reflect.Field field = target.getClass().getDeclaredField(name);
                field.setAccessible(true);
                field.setFloat(target, value);
            } catch (Throwable ignored) {
            }
        }
    }
}
