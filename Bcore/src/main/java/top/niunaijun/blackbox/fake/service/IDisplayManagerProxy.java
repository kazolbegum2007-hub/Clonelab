package top.niunaijun.blackbox.fake.service;

import android.os.IInterface;
import android.view.DisplayInfo;

import java.lang.reflect.Method;

import black.android.hardware.display.BRDisplayManagerGlobal;
import top.niunaijun.blackbox.app.VirtualUserSettings;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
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
     * screen, the main display (id 0) reports those values instead
     * of the phone's real resolution and DPI. Only the logical and
     * physical size/density are changed; the real window frame
     * (appWidth/appHeight) is left alone, so the app still fills
     * the real screen. No screen set in the profile means the real
     * values, as before. Note: the resolution is model-level (every
     * phone of this model reports the same), so this only matters
     * for a fuzzy fingerprint — and a faked size can make an app
     * lay out slightly differently (smaller/larger text and icons).
     * If an app's UI looks wrong, set the screen back to System
     * default in the profile.
     */
    @ProxyMethod("getDisplayInfo")
    public static class GetDisplayInfo extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object info = method.invoke(who, args);
            Integer width = VirtualUserSettings.getScreenWidth();
            Integer height = VirtualUserSettings.getScreenHeight();
            Integer dpi = VirtualUserSettings.getScreenDensityDpi();
            if (info instanceof DisplayInfo && width != null && height != null && dpi != null) {
                if (args != null && args.length > 0 && args[0] instanceof Integer
                        && ((Integer) args[0]) == 0) {
                    DisplayInfo displayInfo = (DisplayInfo) info;
                    displayInfo.logicalWidth = width;
                    displayInfo.logicalHeight = height;
                    displayInfo.logicalDensityDpi = dpi;
                    displayInfo.physicalWidth = width;
                    displayInfo.physicalHeight = height;
                    displayInfo.physicalDensityDpi = dpi;
                }
            }
            return info;
        }
    }
}
