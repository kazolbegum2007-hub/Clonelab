package top.niunaijun.blackbox.fake.service;

import android.app.AppOpsManager;
import android.content.Context;
import android.os.IBinder;

import java.lang.reflect.Method;

import black.android.app.BRAppOpsManager;
import black.android.os.BRServiceManager;
import black.com.android.internal.app.BRIAppOpsServiceStub;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.hook.ProxyMethods;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.PackageOwnerCheck;

/**
 * Created by Milk on 4/2/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class IAppOpsManagerProxy extends BinderInvocationStub {
    public IAppOpsManagerProxy() {
        super(BRServiceManager.get().getService(Context.APP_OPS_SERVICE));
    }

    @Override
    protected Object getWho() {
        IBinder call = BRServiceManager.get().getService(Context.APP_OPS_SERVICE);
        return BRIAppOpsServiceStub.get().asInterface(call);
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        if (BRAppOpsManager.get(null)._check_mService() != null) {
            AppOpsManager appOpsManager = (AppOpsManager) BlackBoxCore.getContext().getSystemService(Context.APP_OPS_SERVICE);
            try {
                BRAppOpsManager.get(appOpsManager)._set_mService(getProxyInvocation());
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        replaceSystemService(Context.APP_OPS_SERVICE);
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        // Patch261: checkPackage must see the caller's own uid and
        // package; the host rewrite below would destroy the pair.
        if (!"checkPackage".equals(method.getName())) {
            MethodParameterUtils.replaceFirstAppPkg(args);
            MethodParameterUtils.replaceLastUid(args);
        }
        return super.invoke(proxy, method, args);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @ProxyMethod("noteProxyOperation")
    public static class NoteProxyOperation extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            top.niunaijun.blackbox.fake.hook.Patch126Marker.mark("Patch203Fix14.AppOps","EMPTY","mode ignored");
            return auditFixAppOpsResult(method, args);
        }
    }

    // AuditFix VER-02: API 30+ note/start/noteProxy return
    // SyncNotedAppOp, older/check variants return int. Build the
    // declared shape by reflection (compileSdk 28 has no such type).
    static Object auditFixAppOpsResult(Method method, Object[] args) {
        Class<?> type = method.getReturnType();
        if (type == int.class || type == Integer.class) {
            return AppOpsManager.MODE_IGNORED;
        }
        if ("android.app.SyncNotedAppOp".equals(type.getName())) {
            int op = 0;
            if (args != null) {
                for (Object arg : args) {
                    if (arg instanceof Integer) {
                        op = (Integer) arg;
                        break;
                    }
                }
            }
            try {
                // Public (opCode, tag) constructor yields
                // MODE_IGNORED.
                return type.getConstructor(int.class, String.class)
                        .newInstance(op, null);
            } catch (Throwable ignored) {
            }
            try {
                java.lang.reflect.Constructor<?> ctor =
                        type.getDeclaredConstructor();
                ctor.setAccessible(true);
                Object result = ctor.newInstance();
                try {
                    java.lang.reflect.Field field =
                            type.getDeclaredField("mOp");
                    field.setAccessible(true);
                    field.setInt(result, op);
                } catch (Throwable ignored) {
                }
                return result;
            } catch (Throwable ignored) {
            }
            return null;
        }
        return null;
    }

    @ProxyMethod("checkPackage")
    public static class CheckPackage extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch261: this is an ownership check, not an op mode.
            // AppOpsManager.checkPackage throws SecurityException for
            // anything but MODE_ALLOWED, and GMS uses it to verify
            // its callers ("Unknown calling package name").
            if (args == null || args.length < 2
                    || !(args[0] instanceof Integer)
                    || !(args[1] instanceof String)) {
                return method.invoke(who, args);
            }
            int uid = (Integer) args[0];
            String pkg = (String) args[1];
            if (!BlackBoxCore.get().isInstalled(pkg, BActivityThread.getUserId())) {
                // Not a clone package: the real service decides.
                return method.invoke(who, args);
            }
            boolean ok = PackageOwnerCheck.owns(uid, BlackBoxCore.getHostUid(), pkg,
                    BlackBoxCore.getBPackageManager()
                            .getPackagesForUid(PackageOwnerCheck.appId(uid)));
            top.niunaijun.blackbox.fake.hook.Patch126Marker.mark("Patch261.CheckPackage",
                    "BY_DESIGN", (ok ? "allow " : "deny ") + pkg + " uid=" + uid);
            return ok ? AppOpsManager.MODE_ALLOWED : AppOpsManager.MODE_ERRORED;
        }
    }

    // Patch207Fix14: consistency. checkOperation/noteOperation
    // used to delegate to the real service (host uid mode)
    // while checkPackage/noteProxyOperation answered
    // MODE_IGNORED, so the same op read allowed through one
    // entry point and ignored through another, and the real
    // answer described the host package's ops. Every
    // check/note/start variant now answers the one
    // MODE_IGNORED shape; finish is the matching no-op
    // (nothing was started with the real service); the
    // ops-list getters answer empty instead of the host
    // package's op history. Names absent on a given Android
    // version simply never match. AppOps is advisory (the
    // system still enforces the underlying permission), so
    // MODE_IGNORED cannot grant anything.
    @ProxyMethods({"checkOperation", "noteOperation",
            "checkOperationRaw", "checkOperationRawNoThrow",
            "checkAudioOperation", "noteAudioOperation",
            "startOperation", "startOperationRaw"})
    public static class CheckOperation extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            // Patch220Fix5: overlay op only delegates
            // (args already host-rewritten) so
            // canDrawOverlays tells truth; user grant
            // still required in system Settings.
            if (args != null && args.length > 0
                    && args[0] instanceof Integer
                    && (Integer) args[0] == 24
                    && ("checkOperation".equals(method.getName())
                            || "noteOperation"
                                    .equals(method.getName()))) {
                top.niunaijun.blackbox.fake.hook.Patch126Marker.mark(
                        "Patch220Fix5.OverlayOp", "BY_DESIGN",
                        "op24 delegate host grant");
                return method.invoke(who, args);
            }
            top.niunaijun.blackbox.fake.hook.Patch126Marker.mark(
                    "Patch207Fix14.AppOps", "EMPTY",
                    method.getName() + " mode ignored");
            return auditFixAppOpsResult(method, args);
        }
    }

    @ProxyMethods({"finishOperation", "finishAudioOperation"})
    public static class FinishOperation extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            top.niunaijun.blackbox.fake.hook.Patch126Marker.mark(
                    "Patch207Fix14.AppOps", "EMPTY",
                    method.getName() + " no-op");
            return null;
        }
    }

    @ProxyMethods({"getOpsForPackage", "getPackagesForOps",
            "getHistoricalOps", "getHistoricalOpsFromDiskRaw"})
    public static class GetOps extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            top.niunaijun.blackbox.fake.hook.Patch126Marker.mark(
                    "Patch207Fix14.AppOps", "EMPTY",
                    method.getName() + " empty");
            // List-shaped AIDL returns only; a non-list
            // return on some version answers null (the
            // no-history shape) rather than a wrong type.
            if (method.getReturnType() != null
                    && java.util.List.class.isAssignableFrom(
                            method.getReturnType())) {
                return new java.util.ArrayList<Object>();
            }
            return null;
        }
    }
}
