package top.niunaijun.blackbox.fake.hook;

import android.app.Activity;
import android.os.Process;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;

/**
 * Patch210: markers ONLY. Every hook logs in beforeCall and
 * lets the original run unchanged (no setResult, no throw).
 * Purpose: catch who exits/kills/finishes the guest (packer
 * self-exit investigation, Chamet/Matemet black screen).
 * Sampled by Patch126Marker counting.
 */
public final class Patch210MarkerHook {
    private static final AtomicBoolean sInstalled210 =
            new AtomicBoolean(false);

    private Patch210MarkerHook() {
    }

    private static String topFrames210() {
        try {
            StackTraceElement[] st =
                    Thread.currentThread().getStackTrace();
            StringBuilder sb = new StringBuilder();
            int added = 0;
            for (StackTraceElement e : st) {
                String cn = e.getClassName();
                if (cn.startsWith("java.lang.Thread")
                        || cn.startsWith("top.niunaijun.blackbox")
                        || cn.startsWith("top.canyie.pine")) {
                    continue;
                }
                if (added > 0) sb.append(" <- ");
                String simple = cn.substring(
                        cn.lastIndexOf('.') + 1);
                sb.append(simple).append('.')
                        .append(e.getMethodName());
                if (++added >= 3) break;
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "?";
        }
    }

    private static void mark210(String what, Object arg) {
        Patch126Marker.mark("Patch210." + what, "BY_DESIGN",
                "arg=" + arg + " " + topFrames210());
    }

    private static void hook210(Class<?> cls, String name,
            Class<?>... params) {
        try {
            Method m = cls.getDeclaredMethod(name, params);
            m.setAccessible(true);
            final String label = cls.getSimpleName() + "." + name;
            Pine.hook(m, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    try {
                        Object[] a = callFrame.args;
                        mark210(label,
                                a != null && a.length > 0
                                        ? a[0] : "");
                    } catch (Throwable ignored) {
                    }
                }
            });
            Patch126Marker.mark("Patch210.HookInstalled",
                    "BY_DESIGN", label);
        } catch (Throwable e) {
            Patch126Marker.mark("Patch210.HookFailed",
                    "BY_DESIGN", cls.getSimpleName() + "." + name
                            + " " + e.getClass().getSimpleName());
        }
    }

    public static void install210() {
        if (!sInstalled210.compareAndSet(false, true)) return;
        hook210(System.class, "exit", int.class);
        hook210(Runtime.class, "exit", int.class);
        hook210(Runtime.class, "halt", int.class);
        hook210(Process.class, "killProcess", int.class);
        hook210(Process.class, "sendSignal", int.class, int.class);
        hook210(Process.class, "sendSignalQuiet",
                int.class, int.class);
        hook210(Activity.class, "finish");
        hook210(Activity.class, "finishAffinity");
        hook210(Activity.class, "finishAndRemoveTask");
        // Installer / signature queries (hidden PM impl).
        try {
            Class<?> pm = Class.forName(
                    "android.app.ApplicationPackageManager");
            hook210(pm, "getInstallerPackageName", String.class);
            hook210(pm, "getInstallSourceInfo", String.class);
            hook210(pm, "checkSignatures",
                    String.class, String.class);
        } catch (Throwable e) {
            Patch126Marker.mark("Patch210.HookFailed",
                    "BY_DESIGN", "ApplicationPackageManager "
                            + e.getClass().getSimpleName());
        }
    }
}
