package top.niunaijun.blackbox.fake.hook;

import java.lang.reflect.Method;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Patch 124 (item B): Chromium embedding-package name.
 *
 * Chromium's ApkInfo reads the embedding app name from
 * Context.getPackageName() before it ever queries PackageManager.
 * In a clone process that Context answers the HOST package, so
 * Chromium caches com.clonelab.app as its host even though the
 * guest app (e.g. Mako) is what a real phone would report.
 *
 * This hook rewrites ONLY that answer: ContextImpl.getPackageName()
 * results equal to the host package are replaced with the guest
 * package when (and only when) an org.chromium.* frame is within
 * the first few stack frames. Every other caller, and every
 * non-host result, passes through untouched, so guest code,
 * framework IO and permission paths keep the name they expect.
 *
 * Cheap check: the stack is scanned only when the real result is
 * already the host package (rare in a clone — guest contexts
 * answer the guest name), and the scan is capped at 14 frames.
 * Any failure leaves the original result in place (fail-open);
 * install failure only loses the hiding, never breaks WebView.
 */
public class Patch124ChromiumPackageHook {
    private static final String TAG = "Patch124ChromiumPkg";
    private static volatile boolean sInstalled;
    private static final ThreadLocal<Boolean> sInHook =
            new ThreadLocal<>();

    /**
     * Guest package from AppConfig ONLY. BActivityThread
     * .getAppPackageName() falls back to
     * mInitialApplication.getPackageName() when config is null,
     * which re-enters this hook (recursion) and can throw.
     * Null here simply means: do not rewrite / use fallback.
     */
    public static String safeGuestPackage() {
        try {
            if (BActivityThread.getAppConfig() != null) {
                return BActivityThread.getAppConfig().packageName;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
    private static final ConcurrentHashMap<String, AtomicInteger> sCounts =
            new ConcurrentHashMap<>();

    /**
     * Patch 124 diagnostics marker, no spam: first occurrence per
     * event+guest+reason is recorded, then only at counts
     * 10/50/100/500/1000... The count in the line is the running
     * total for this process, so the log shows what happened,
     * for which guest, and how often — without a line per call.
     */
    public static void mark(String event, String guest, String reason) {
        try {
            String key = event + "|" + guest + "|" + reason;
            AtomicInteger counter = sCounts.get(key);
            if (counter == null) {
                counter = new AtomicInteger();
                AtomicInteger prev = sCounts.putIfAbsent(key, counter);
                if (prev != null) {
                    counter = prev;
                }
            }
            int count = counter.incrementAndGet();
            if (count == 1 || count == 10 || count == 50 || count == 100
                    || count == 500 || count % 1000 == 0) {
                // Event in api (dedup key + no truncation),
                // count first in value (48-char preview cap).
                HookAudit.recordPine("Patch124.Chromium." + event + ".c" + count,
                        reason != null && reason.startsWith("fallback")
                                ? "REAL" : "PROFILE",
                        "count=" + count + " guest=" + guest
                                + " reason=" + reason);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void install() {
        if (sInstalled) {
            return;
        }
        try {
            Class<?> contextImpl = Class.forName("android.app.ContextImpl");
            Method method = contextImpl.getDeclaredMethod("getPackageName");
            Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    if (Boolean.TRUE.equals(sInHook.get())) {
                        return;
                    }
                    sInHook.set(Boolean.TRUE);
                    try {
                        if (callFrame.getThrowable() != null) {
                            return;
                        }
                        Object result = callFrame.getResult();
                        if (!(result instanceof String)) {
                            return;
                        }
                        String host = BlackBoxCore.getHostPkg();
                        if (host == null || !host.equals(result)) {
                            return;
                        }
                        String guest = safeGuestPackage();
                        if (guest == null || guest.isEmpty()
                                || guest.equals(host)) {
                            return;
                        }
                        if (!isChromiumCaller()) {
                            return;
                        }
                        callFrame.setResult(guest);
                        mark("guest-name-served", guest, "chromium-caller");
                    } catch (Throwable ignored) {
                        // Fail open: original host result stands.
                    } finally {
                        sInHook.remove();
                    }
                }
            });
            sInstalled = true;
            mark("hook-installed", safeGuestPackage(),
                    "contextimpl-getpackagename");
        } catch (Throwable e) {
            Slog.e(TAG, "Patch124 install failed", e);
            mark("hook-install-failed", safeGuestPackage(),
                    "fallback-" + e.getClass().getSimpleName());
        }
    }

    private static boolean isChromiumCaller() {
        try {
            StackTraceElement[] stack =
                    Thread.currentThread().getStackTrace();
            if (stack == null) {
                return false;
            }
            int limit = Math.min(stack.length, 14);
            for (int i = 0; i < limit; i++) {
                String className = stack[i].getClassName();
                if (className != null
                        && className.startsWith("org.chromium.")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
            // Default false: original answer stands.
        }
        return false;
    }
}
