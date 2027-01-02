package top.niunaijun.blackbox.fake.service;

import top.niunaijun.blackbox.utils.IntentSenderFlags;
import top.niunaijun.blackbox.fake.hook.ProxyMethods;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;

import java.io.File;
import java.lang.reflect.Method;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.env.AppSystemEnv;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.provider.FileProviderHandler;
import top.niunaijun.blackbox.utils.ComponentUtils;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.BuildCompat;
import top.niunaijun.blackbox.utils.compat.StartActivityCompat;

import static android.content.pm.PackageManager.GET_META_DATA;

/**
 * Created by Milk on 4/21/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class ActivityManagerCommonProxy {
    public static final String TAG = "CommonStub";

    @ProxyMethod("startActivity")
    public static class StartActivity extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            Intent intent = getIntent(args);
            Slog.d(TAG, "Hook in : " + intent);
            if (intent == null) {
                return method.invoke(who, args);
            }
            // Patch 131: install check FIRST, before the internal
            // _B_|_target_ pass-through — a guest could otherwise
            // set that extra itself and forward an install intent
            // straight to the real system. Internal proxy intents
            // are not install intents, so this cannot break them.
            // Detection covers ACTION_INSTALL_PACKAGE etc., not
            // just the APK MIME type (Patch 130 gap).
            if (ComponentUtils.isRequestInstall(intent)) {
                // Patch 130: do not forward clone APK installs to the
                // real installer. Forwarding needed a host FileProvider
                // exposing the whole filesystem (root-path), which let
                // other apps reach clone data. Install apps from
                // CloneLab itself instead.
                Slog.w(TAG, "Patch131 clone APK install forwarding blocked action=" + intent.getAction());
                return 0;
            }
            if (intent.getParcelableExtra("_B_|_target_") != null) {
                return method.invoke(who, args);
            }
            String dataString = intent.getDataString();
            if (dataString != null && dataString.equals("package:" + BActivityThread.getAppPackageName())) {
                intent.setData(Uri.parse("package:" + BlackBoxCore.getHostPkg()));
            }

            ResolveInfo resolveInfo = BlackBoxCore.getBPackageManager().resolveActivity(
                    intent,
                    GET_META_DATA,
                    StartActivityCompat.getResolvedType(args),
                    BActivityThread.getUserId());

            // 宿主直通：Intent 显式指向的包，或容器内解析出的目标包命中直通列表时，
            // 不在容器内虚拟化，直接放行给真实系统，由系统拉起设备上真正安装的那个应用。
            // 典型场景：游戏内通过第三方客户端登录——容器里的客户端副本可能因自身
            // 多进程/插件架构而跑不起来。
            // Patch255: Google sign-in intents.
            boolean gmsAuth = intent.getAction() != null
                    && intent.getAction().startsWith("com.google.android.gms.auth.");
            if (gmsAuth) {
                android.util.Log.e("Patch255", "Patch255.SignIn launch action="
                        + intent.getAction() + " virtual=" + (resolveInfo != null));
                top.niunaijun.blackbox.fake.hook.Patch126Marker.mark("Patch256.Launch", "BY_DESIGN",
                        "virtual=" + (resolveInfo != null) + " action=" + intent.getAction());
            }

            if (isHostPassThrough(intent, resolveInfo)) {
                Slog.d(TAG, "HostPassThrough: " + intent);
                // 注：这里试过把 callingPackage 换成 guest 包名，让宿主客户端按 callingPackage
                // 去查真正的分身签名，结果被系统直接拒绝：
                //   Permission Denial: package=<guest 包名> does not belong to uid=<宿主 uid>
                // 调用方身份由 uid 决定、不可伪造，所以只能以宿主包名发起。
                return method.invoke(who, args);
            }

            if (resolveInfo == null) {
                String origPackage = intent.getPackage();
                if (intent.getPackage() == null && intent.getComponent() == null) {
                    intent.setPackage(BActivityThread.getAppPackageName());
                } else {
                    origPackage = intent.getPackage();
                }
                resolveInfo = BlackBoxCore.getBPackageManager().resolveActivity(
                        intent,
                        GET_META_DATA,
                        StartActivityCompat.getResolvedType(args),
                        BActivityThread.getUserId());
                if (resolveInfo == null) {
                    intent.setPackage(origPackage);
                    if (gmsAuth) {
                        // Patch255: fail closed. Never hand a clone's
                        // sign-in to the host's real Play services.
                        android.util.Log.e("Patch255", "Patch255.SignIn host-blocked");
                        top.niunaijun.blackbox.fake.hook.Patch126Marker.mark("Patch256.HostStop", "BY_DESIGN",
                                "action=" + intent.getAction());
                        // Patch261: log-only, why did resolution fail?
                        top.niunaijun.blackbox.fake.hook.Patch126Marker.mark("Patch261.Unresolved", "BY_DESIGN",
                                "gmsInstalled=" + BlackBoxCore.get().isInstalled(
                                        "com.google.android.gms", BActivityThread.getUserId())
                                        + " pkg=" + intent.getPackage()
                                        + " component=" + (intent.getComponent() != null));
                        return -91; // ActivityManager.START_INTENT_NOT_RESOLVED
                    }
                    return method.invoke(who, args);
                }
            }


            intent.setExtrasClassLoader(who.getClass().getClassLoader());
            intent.setComponent(new ComponentName(resolveInfo.activityInfo.packageName, resolveInfo.activityInfo.name));
            BlackBoxCore.getBActivityManager().startActivityAms(BActivityThread.getUserId(),
                    StartActivityCompat.getIntent(args),
                    StartActivityCompat.getResolvedType(args),
                    StartActivityCompat.getResultTo(args),
                    StartActivityCompat.getResultWho(args),
                    StartActivityCompat.getRequestCode(args),
                    StartActivityCompat.getFlags(args),
                    StartActivityCompat.getOptions(args));
            return 0;
        }

        /**
         * 目标是否属于「宿主直通」应用。
         *
         * <p>判断两个来源：Intent 自身显式指定的包（setPackage / setComponent），
         * 以及容器 PackageManager 解析出来的目标包。任一命中即直通宿主。</p>
         */
        static boolean isHostPassThrough(Intent intent, ResolveInfo resolveInfo) {
            if (intent != null) {
                String pkg = intent.getPackage();
                if (pkg == null && intent.getComponent() != null) {
                    pkg = intent.getComponent().getPackageName();
                }
                if (AppSystemEnv.isHostPackage(pkg)) {
                    return true;
                }
            }
            return resolveInfo != null
                    && resolveInfo.activityInfo != null
                    && AppSystemEnv.isHostPackage(resolveInfo.activityInfo.packageName);
        }

        private Intent getIntent(Object[] args) {
            int index;
            if (BuildCompat.isR()) {                index = 3;
            } else {
                index = 2;
            }
            if (args[index] instanceof Intent) {
                return (Intent) args[index];
            }
            for (Object arg : args) {
                if (arg instanceof Intent) {
                    return (Intent) arg;
                }
            }
            return null;
        }
    }

    @ProxyMethod("startActivities")
    public static class StartActivities extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int index = getIntents();
            Intent[] intents = (Intent[]) args[index++];
            String[] resolvedTypes = (String[]) args[index++];
            IBinder resultTo = (IBinder) args[index++];
            Bundle options = (Bundle) args[index];
            // Patch 131: startActivities had no install check at
            // all — one install intent in the array forwarded to
            // the real installer. Block the whole batch (partial
            // launch would desync the caller's back-stack intent).
            if (intents != null) {
                for (Intent intent : intents) {
                    if (ComponentUtils.isRequestInstall(intent)) {
                        Slog.w(TAG, "Patch131 clone APK install forwarding blocked (startActivities) action="
                                + (intent != null ? intent.getAction() : null));
                        return 0;
                    }
                }
            }
            // todo ??
            if (!ComponentUtils.isSelf(intents)) {
                return method.invoke(who, args);
            }

            for (Intent intent : intents) {
                intent.setExtrasClassLoader(who.getClass().getClassLoader());
            }
            return BlackBoxCore.getBActivityManager().startActivities(BActivityThread.getUserId(),
                    intents, resolvedTypes, resultTo, options);
        }

        public int getIntents() {
            if (BuildCompat.isR()) {
                return 3;
            }
            return 2;
        }
    }

    // Patch263: the old hook was named after the Activity method,
    // which is no binder method, so the real one was blocked as
    // unknown and GMS waited forever behind a dimmed screen. The
    // intent is launched inside the container; it never reaches the
    // real system, so a clone cannot open a host app this way.
    @ProxyMethods({"startActivityIntentSender", "startIntentSender"})
    public static class StartIntentSender extends MethodHook {
        private static final int START_CANCELED = -96;

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return launch(who, args);
            } catch (Throwable t) {
                Patch126Marker.mark("Patch263.Resolve", "BY_DESIGN",
                        "failed " + t.getClass().getSimpleName());
                return START_CANCELED;
            }
        }

        private int launch(Object who, Object[] args) {
            // caller, sender, token, fillIn, type, resultTo, resultWho,
            // requestCode, flagsMask, flagsValues, options
            // IIntentSender is hidden from the SDK: use IInterface.
            int s = 1;
            Intent saved = args[s] instanceof android.os.IInterface
                    ? BlackBoxCore.getBActivityManager().getIntentSenderTarget(
                            ((android.os.IInterface) args[s]).asBinder())
                    : null;
            if (saved == null) {
                Patch126Marker.mark("Patch263.Resolve", "BY_DESIGN", "no-target");
                return START_CANCELED;
            }
            ClassLoader loader = BActivityThread.getAppClassLoader();
            Intent intent = new Intent(saved);
            intent.setExtrasClassLoader(loader);
            Intent fillIn = (Intent) args[s + 2];
            if (fillIn != null) {
                fillIn.setExtrasClassLoader(loader);
                intent.fillIn(fillIn, 0);
            }
            IBinder resultTo = (IBinder) args[s + 4];
            int requestCode = (Integer) args[s + 6];
            intent.setFlags(IntentSenderFlags.merge(intent.getFlags(), (Integer) args[s + 7],
                    (Integer) args[s + 8], resultTo != null && requestCode >= 0));
            String type = (String) args[s + 3];
            ResolveInfo info = BlackBoxCore.getBPackageManager().resolveActivity(
                    intent, GET_META_DATA, type, BActivityThread.getUserId());
            if (info == null || info.activityInfo == null) {
                Patch126Marker.mark("Patch263.Resolve", "BY_DESIGN",
                        "unresolved act=" + intent.getAction());
                return START_CANCELED;
            }
            intent.setComponent(new ComponentName(
                    info.activityInfo.packageName, info.activityInfo.name));
            Patch126Marker.mark("Patch263.Resolve", "BY_DESIGN",
                    "launch " + info.activityInfo.name);
            BlackBoxCore.getBActivityManager().startActivityAms(BActivityThread.getUserId(),
                    intent, type, resultTo, (String) args[s + 5], requestCode, 0,
                    (android.os.Bundle) args[s + 9]);
            return 0;
        }
    }

    @ProxyMethod("activityResumed")
    public static class ActivityResumed extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            BlackBoxCore.getBActivityManager().onActivityResumed((IBinder) args[0]);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("activityDestroyed")
    public static class ActivityDestroyed extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            BlackBoxCore.getBActivityManager().onActivityDestroyed((IBinder) args[0]);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("finishActivity")
    public static class FinishActivity extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            BlackBoxCore.getBActivityManager().onFinishActivity((IBinder) args[0]);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getAppTasks")
    public static class GetAppTasks extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch 163 step 2c: real AMS tasks carry real
            // component/recents identity; clone sees none.
            return new java.util.ArrayList<Object>();
        }
    }

    @ProxyMethod("getCallingPackage")
    public static class getCallingPackage extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return BlackBoxCore.getBActivityManager().getCallingPackage((IBinder) args[0], BActivityThread.getUserId());
        }
    }

    @ProxyMethod("getCallingActivity")
    public static class getCallingActivity extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return BlackBoxCore.getBActivityManager().getCallingActivity((IBinder) args[0], BActivityThread.getUserId());
        }
    }
}
