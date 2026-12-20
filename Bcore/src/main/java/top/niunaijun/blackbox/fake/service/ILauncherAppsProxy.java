package top.niunaijun.blackbox.fake.service;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.UserHandle;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import black.android.content.pm.BRILauncherAppsStub;
import black.android.content.pm.BRParceledListSlice;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.FakeSystemPackages;
import top.niunaijun.blackbox.app.Patch126Profile;
import top.niunaijun.blackbox.core.GmsCore;
import top.niunaijun.blackbox.core.env.AppSystemEnv;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.compat.ParceledListSliceCompat;

/**
 * Created by Milk on 4/13/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class ILauncherAppsProxy extends BinderInvocationStub {

    public ILauncherAppsProxy() {
        super(BRServiceManager.get().getService(Context.LAUNCHER_APPS_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRILauncherAppsStub.get().asInterface(BRServiceManager.get().getService(Context.LAUNCHER_APPS_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.LAUNCHER_APPS_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    protected void onBindMethod() {
        super.onBindMethod();
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        // Audit fix (B1): capture the caller's package BEFORE
        // replaceFirstAppPkg rewrites a virtual package to the
        // host package. The old order turned isPackageEnabled
        // (ownPkg) into a query about the host package, which
        // the visibility rule then answered disabled, and
        // getActivityList(ownPkg) into the host activity list,
        // which the filter then emptied. Own and other virtual
        // packages are now answered from the virtual package
        // manager; only the remaining methods (start, shortcut
        // operations on the real service) keep the host
        // substitution they need to pass the service uid check.
        String name = method.getName();
        String pkg = firstPackageArg(args);
        if ("isPackageEnabled".equals(name)
                || "isActivityEnabled".equals(name)) {
            if (pkg != null && isVirtualPackage(pkg)) {
                boolean enabled = virtualEnabled(name, args, pkg);
                Patch126Marker.mark("LauncherApps.served",
                        "PROFILE",
                        name + " virtual " + pkg + "=" + enabled);
                return Boolean.valueOf(enabled);
            }
            if (pkg != null && !isVisiblePackage(pkg)) {
                Patch126Marker.mark("LauncherApps.deny", "EMPTY",
                        name + " " + pkg);
                return Boolean.FALSE;
            }
            return super.invoke(proxy, method, args);
        }
        if ("getSuspendedPackageLauncherExtras".equals(name)) {
            // This method returns a Bundle, not a list: the old
            // list filter passed the host bundle through.
            if (pkg != null && !isVisiblePackage(pkg)) {
                Patch126Marker.mark("LauncherApps.deny", "EMPTY",
                        name + " " + pkg);
                return new Bundle();
            }
            if (pkg != null && isVirtualPackage(pkg)) {
                Patch126Marker.mark("LauncherApps.served",
                        "EMPTY", name + " virtual " + pkg);
                return new Bundle();
            }
            return super.invoke(proxy, method, args);
        }
        if ("getActivityList".equals(name)
                || "getShortcutConfigActivityList".equals(name)) {
            boolean shortcuts =
                    "getShortcutConfigActivityList".equals(name);
            if (pkg != null && isVirtualPackage(pkg)) {
                List<Object> virtual =
                        virtualLauncherActivities(pkg, shortcuts);
                Patch126Marker.mark("LauncherApps.served",
                        virtual.isEmpty() ? "EMPTY" : "PROFILE",
                        name + " virtual " + pkg
                                + " n=" + virtual.size());
                return wrapLike(method, virtual);
            }
            if (pkg != null && !isVisiblePackage(pkg)) {
                Patch126Marker.mark("LauncherApps.deny", "EMPTY",
                        name + " " + pkg);
                return wrapLike(method, new ArrayList<Object>());
            }
            Object result = super.invoke(proxy, method, args);
            List<Object> kept = filterLauncherList(result, name);
            if (pkg == null) {
                // All-packages query: the real service cannot
                // name virtual packages, so merge the virtual
                // launcher activities in front of the filtered
                // system handlers.
                List<Object> merged =
                        virtualLauncherActivities(null, shortcuts);
                for (Object item : kept) {
                    // A same named host install must not
                    // duplicate the virtual entry.
                    String itemPkg = null;
                    try {
                        Object component = item.getClass()
                                .getMethod("getComponentName")
                                .invoke(item);
                        if (component instanceof ComponentName) {
                            itemPkg = ((ComponentName) component)
                                    .getPackageName();
                        }
                    } catch (Throwable ignored) {
                    }
                    if (itemPkg == null
                            || !isVirtualPackage(itemPkg)) {
                        merged.add(item);
                    }
                }
                kept = merged;
            }
            return wrapLike(method, kept);
        }
        MethodParameterUtils.replaceFirstAppPkg(args);
        return super.invoke(proxy, method, args);
    }

    private static boolean isVirtualPackage(String pkg) {
        try {
            return pkg != null
                    && !pkg.equals(BlackBoxCore.getHostPkg())
                    && BlackBoxCore.get().isInstalled(pkg,
                            BActivityThread.getUserId());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean virtualEnabled(String name,
            Object[] args, String pkg) {
        try {
            int userId = BActivityThread.getUserId();
            if ("isActivityEnabled".equals(name) && args != null) {
                for (Object arg : args) {
                    if (arg instanceof ComponentName) {
                        ActivityInfo info = BlackBoxCore
                                .getBPackageManager()
                                .getActivityInfo(
                                        (ComponentName) arg, 0,
                                        userId);
                        return info != null && info.enabled
                                && (info.applicationInfo == null
                                        || info.applicationInfo
                                                .enabled);
                    }
                }
            }
            ApplicationInfo info = BlackBoxCore
                    .getBPackageManager()
                    .getApplicationInfo(pkg, 0, userId);
            return info == null || info.enabled;
        } catch (Throwable ignored) {
            // Installed in the virtual user: enabled is the
            // safe shape, never the host answer.
            return true;
        }
    }

    /**
     * LauncherActivityInfo entries for virtual packages,
     * built from the virtual MAIN/LAUNCHER resolution. The
     * hidden constructor is reached by reflection and every
     * built entry is verified to name the virtual package
     * before it is served; a construction failure yields an
     * empty list with a fallback marker, never host entries.
     */
    private static List<Object> virtualLauncherActivities(
            String onlyPkg, boolean shortcutsOnly) {
        List<Object> out = new ArrayList<Object>();
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            if (onlyPkg != null) {
                intent.setPackage(onlyPkg);
            }
            int flags = shortcutsOnly
                    ? PackageManager.GET_META_DATA : 0;
            List<ResolveInfo> resolved = BlackBoxCore
                    .getBPackageManager().queryIntentActivities(
                            intent, flags, null,
                            BActivityThread.getUserId());
            if (resolved == null) {
                return out;
            }
            for (ResolveInfo info : resolved) {
                if (info == null || info.activityInfo == null) {
                    continue;
                }
                ActivityInfo activity = info.activityInfo;
                String pkg = activity.packageName;
                if (pkg == null || !isVirtualPackage(pkg)
                        || (onlyPkg != null
                                && !onlyPkg.equals(pkg))) {
                    continue;
                }
                if (shortcutsOnly && (activity.metaData == null
                        || !activity.metaData.containsKey(
                                "android.app.shortcuts"))) {
                    continue;
                }
                Object entry = buildLauncherActivityInfo(activity);
                if (entry != null) {
                    out.add(entry);
                }
            }
        } catch (Throwable e) {
            Patch126Marker.mark("LauncherApps.fallback", "EMPTY",
                    "virtual activities "
                            + e.getClass().getSimpleName());
        }
        return out;
    }

    private static Object buildLauncherActivityInfo(
            ActivityInfo activity) {
        try {
            Class<?> clazz = Class.forName(
                    "android.content.pm.LauncherActivityInfo");
            ComponentName component = new ComponentName(
                    activity.packageName, activity.name);
            // UserHandle.of(int) is hidden in the SDK
            // stubs; reflection helper with a public
            // Process.myUserHandle() fallback.
            UserHandle user = Patch126Profile.userHandleFor(
                    BActivityThread.getUserId());
            ApplicationInfo appInfo = activity.applicationInfo;
            if (appInfo == null) {
                appInfo = BlackBoxCore.getBPackageManager()
                        .getApplicationInfo(activity.packageName,
                                0, BActivityThread.getUserId());
            }
            Object entry = null;
            for (Constructor<?> ctor
                    : clazz.getDeclaredConstructors()) {
                Class<?>[] types = ctor.getParameterTypes();
                Object[] ctorArgs = new Object[types.length];
                boolean fillable = types.length >= 2;
                for (int i = 0; i < types.length && fillable; i++) {
                    if (Context.class.isAssignableFrom(types[i])) {
                        ctorArgs[i] = BlackBoxCore.getContext();
                    } else if (types[i] == ComponentName.class) {
                        ctorArgs[i] = component;
                    } else if (types[i] == UserHandle.class) {
                        ctorArgs[i] = user;
                    } else if (types[i] == ApplicationInfo.class) {
                        ctorArgs[i] = appInfo;
                    } else if (types[i] == ActivityInfo.class) {
                        ctorArgs[i] = activity;
                    } else if (types[i] == int.class) {
                        ctorArgs[i] = Integer.valueOf(0);
                    } else if (types[i] == long.class) {
                        ctorArgs[i] = Long.valueOf(0L);
                    } else if (types[i] == boolean.class) {
                        ctorArgs[i] = Boolean.FALSE;
                    } else {
                        fillable = false;
                    }
                }
                if (!fillable) {
                    continue;
                }
                try {
                    ctor.setAccessible(true);
                    entry = ctor.newInstance(ctorArgs);
                    break;
                } catch (Throwable ignored) {
                    entry = null;
                }
            }
            if (entry == null) {
                return null;
            }
            Object built = clazz.getMethod("getComponentName")
                    .invoke(entry);
            if (built instanceof ComponentName
                    && activity.packageName.equals(
                            ((ComponentName) built)
                                    .getPackageName())) {
                return entry;
            }
            return null;
        } catch (Throwable e) {
            Patch126Marker.mark("LauncherApps.fallback", "EMPTY",
                    "build entry " + e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * Type safe wrap: a List return gets the list, a
     * ParceledListSlice return gets a slice. The unfiltered
     * original is never handed back on a wrap failure.
     */
    private static Object wrapLike(Method method,
            List<Object> kept) {
        List<Object> safe = kept == null
                ? new ArrayList<Object>() : kept;
        if (method != null && List.class.isAssignableFrom(
                method.getReturnType())) {
            return safe;
        }
        try {
            Object wrapped = ParceledListSliceCompat.create(safe);
            if (wrapped != null
                    && (method == null || method.getReturnType()
                            .isInstance(wrapped))) {
                return wrapped;
            }
        } catch (Throwable ignored) {
        }
        Patch126Marker.mark("LauncherApps.fallback", "EMPTY",
                "slice wrap failed, empty slice");
        try {
            Object empty = ParceledListSliceCompat.create(
                    new ArrayList<Object>());
            if (empty != null) {
                return empty;
            }
        } catch (Throwable ignored) {
        }
        return safe;
    }

    private static String firstPackageArg(Object[] args) {
        if (args == null) {
            return null;
        }
        for (Object arg : args) {
            if (arg instanceof String) {
                return (String) arg;
            }
            if (arg instanceof ComponentName) {
                return ((ComponentName) arg).getPackageName();
            }
        }
        return null;
    }

    private static boolean isVisiblePackage(String pkg) {
        try {
            if (pkg == null
                    || pkg.equals(BlackBoxCore.getHostPkg())) {
                return false;
            }
            return BlackBoxCore.get().isInstalled(pkg,
                    BActivityThread.getUserId())
                    || AppSystemEnv.isHostPackage(pkg)
                    || AppSystemEnv.isOpenPackage(pkg)
                    || AppSystemEnv.isWebViewPackage(pkg)
                    || GmsCore.isGoogleAppOrService(pkg)
                    || FakeSystemPackages.isCommonPackage(pkg);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static List<Object> filterLauncherList(Object result,
            String kind) {
        List<Object> kept = new ArrayList<Object>();
        try {
            List<?> list = null;
            if (result instanceof List) {
                list = (List<?>) result;
            } else if (result != null && ParceledListSliceCompat
                    .isParceledListSlice(result)) {
                list = BRParceledListSlice.get(result).getList();
            }
            if (list == null) {
                return kept;
            }
            int hidden = 0;
            for (Object item : list) {
                String pkg = null;
                boolean system = false;
                try {
                    Object component = item.getClass()
                            .getMethod("getComponentName")
                            .invoke(item);
                    if (component instanceof ComponentName) {
                        pkg = ((ComponentName) component)
                                .getPackageName();
                    }
                    Object appInfo = item.getClass()
                            .getMethod("getApplicationInfo")
                            .invoke(item);
                    if (appInfo instanceof ApplicationInfo) {
                        ApplicationInfo info =
                                (ApplicationInfo) appInfo;
                        if (pkg == null) {
                            pkg = info.packageName;
                        }
                        system = (info.flags
                                & (ApplicationInfo.FLAG_SYSTEM
                                        | ApplicationInfo
                                                .FLAG_UPDATED_SYSTEM_APP)) != 0;
                    }
                } catch (Throwable ignored) {
                }
                if (pkg != null && (isVisiblePackage(pkg) || system)
                        && !pkg.equals(BlackBoxCore.getHostPkg())) {
                    kept.add(item);
                } else {
                    hidden++;
                }
            }
            Patch126Marker.mark("LauncherApps.served", "PROFILE",
                    kind + " kept=" + kept.size()
                            + " hidden=" + hidden);
            return kept;
        } catch (Throwable e) {
            Patch126Marker.mark("LauncherApps.fallback", "EMPTY",
                    kind + " " + e.getClass().getSimpleName());
            return new ArrayList<Object>();
        }
    }

}
