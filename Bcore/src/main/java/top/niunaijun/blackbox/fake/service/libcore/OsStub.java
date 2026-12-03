package top.niunaijun.blackbox.fake.service.libcore;

import android.os.Process;

import java.lang.reflect.Method;

import black.libcore.io.BRLibcore;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.core.IOCore;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Reflector;

/**
 * Created by Milk on 4/9/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class OsStub extends ClassInvocationStub {
    public static final String TAG = "OsStub";
    private Object mBase;

    /**
     * Patch 41: the ORIGINAL path of the stat call in flight on this
     * thread. invoke() redirects paths before the hook runs, so the
     * stat hook only ever sees the redirected path — the original is
     * stashed here so a FAILED stat can log what the app actually
     * asked for. Set and cleared per call; never leaks across calls.
     */
    private static final ThreadLocal<String> sStatOrigPath = new ThreadLocal<String>();

    public OsStub() {
        mBase = BRLibcore.get().os();
    }

    @Override
    protected Object getWho() {
        return mBase;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        BRLibcore.get()._set_os(proxyInvocation);
    }

    @Override
    protected void onBindMethod() {
    }

    @Override
    public boolean isBadEnv() {
        return BRLibcore.get().os() != getProxyInvocation();
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                if (args[i] == null)
                    continue;
                if (args[i] instanceof String && ((String) args[i]).startsWith("/")) {
                    String orig = (String) args[i];
                    // Patch 41: remember the ORIGINAL path for stat,
                    // so a failed stat can log what the app actually
                    // asked for (the hook only sees the redirected
                    // path). Only stat (args[0] is its path).
                    if ("stat".equals(method.getName()) && i == 0) {
                        sStatOrigPath.set(orig);
                    }
                    args[i] = IOCore.get().redirectPath(orig);
//                    if (!ObjectsCompat.equals(orig, args[i])) {
//                        Log.d(TAG, "redirectPath: " + orig + "  => " + args[i]);
//                    }
                }
            }
        }
        return super.invoke(proxy, method, args);
    }

    @ProxyMethod("getuid")
    public static class getuid extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int callUid = (int) method.invoke(who, args);
            return getFakeUid(callUid);
        }
    }

    @ProxyMethod("stat")
    public static class stat extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object invoke = null;
            try {
                invoke = method.invoke(who, args);
            } catch (Throwable e) {
                // Patch 41: the stat FAILED (ENOENT in the #19 k2b
                // case) — record the path, first-seen per path only.
                // Successful stats are never recorded, so this cannot
                // flood the log. The path is what Meto actually
                // asked for, not the redirected one.
                recordFailedStat(args);
                throw e.getCause();
            }
            try {
                Reflector.with(invoke).field("st_uid").set(getFakeUid(-1));
            } finally {
                sStatOrigPath.remove();
            }
            return invoke;
        }
    }

    /**
     * Patch 41: log one failed-stat path (first-seen per path, via
     * HookAudit.recordFailedStat). Value is the ORIGINAL path, plus
     * " =&gt; redirected" when the IO redirect rewrote it. Never throws.
     */
    private static void recordFailedStat(Object[] args) {
        try {
            String orig = sStatOrigPath.get();
            sStatOrigPath.remove();
            String redirected = (args != null && args.length > 0 && args[0] instanceof String)
                    ? (String) args[0] : null;
            String path = orig;
            if (path == null) {
                path = redirected;
            } else if (redirected != null && !redirected.equals(path)) {
                path = path + " => " + redirected;
            }
            if (path == null || path.length() == 0) {
                return;
            }
            HookAudit.recordFailedStat(path);
        } catch (Throwable ignored) {
            // Never throw out of the diagnostics path.
        }
    }

    private static int getFakeUid(int callUid) {
        if (callUid > 0 && callUid <= Process.FIRST_APPLICATION_UID)
            return callUid;
//            Log.d(TAG, "getuid: " + BActivityThread.getAppPackageName() + ", " + BActivityThread.getAppUid());
        if (BActivityThread.isThreadInit() && BActivityThread.currentActivityThread().isInit()) {
            return BActivityThread.getBAppId();
        } else {
            return BlackBoxCore.getHostUid();
        }
    }
}
