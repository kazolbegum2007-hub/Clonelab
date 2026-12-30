package top.niunaijun.blackbox.app;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.os.Build;

import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicBoolean;

import top.niunaijun.blackbox.fake.hook.Patch131Marker;

/**
 * Patch 131: guest-process triggers that re-apply the
 * captured profile timezone and locale after the host
 * changes them under a running clone.
 *
 * Two triggers, both public framework channels:
 * - ComponentCallbacks.onConfigurationChanged on the guest
 *   Application, which the framework dispatches after it
 *   has already rewritten the Resources configuration and
 *   the Java locale default from the host config, so the
 *   re-apply lands on the new steady state instead of
 *   fighting the framework update;
 * - a context-registered receiver for the protected system
 *   broadcasts ACTION_TIMEZONE_CHANGED and
 *   ACTION_LOCALE_CHANGED (plus ACTION_CONFIGURATION_CHANGED
 *   where the build delivers it to context receivers).
 *   These are system-only broadcasts, so no other app can
 *   spoof a trigger; on API 33+ the receiver is registered
 *   NOT_EXPORTED, which still receives system broadcasts.
 *
 * Installed once per guest Application from
 * BActivityThread.handleBindApplication, after
 * captureDefaults and after the Application exists, before
 * Application.onCreate. A recycled process bound to a new
 * Application unregisters the old guard first, so triggers
 * never stack. Registration is fail-open per trigger: a
 * receiver failure still leaves the config callback, and
 * neither failure breaks bind. The re-apply itself is
 * Patch126Profile.reapplyCapturedDefaults, which touches
 * only profile-captured channels and verifies readback.
 *
 * Known limit: the guest app own onConfigurationChanged
 * and its own timezone/locale receivers can run before
 * this guard, so a read inside that first callback can
 * still see the host value; every read after the dispatch
 * settles sees the profile value again.
 */
public final class Patch131ConfigGuard {
    private static WeakReference<Application> sInstalledFor;
    private static ComponentCallbacks sCallbacks;
    private static BroadcastReceiver sReceiver;
    private static final AtomicBoolean sReapplying =
            new AtomicBoolean(false);

    private Patch131ConfigGuard() {
    }

    public static synchronized void install(Application application) {
        try {
            if (application == null) {
                Patch131Marker.mark("TzLocale.install.fallback", "REAL",
                        "no application");
                return;
            }
            Application installed = sInstalledFor == null
                    ? null : sInstalledFor.get();
            if (installed == application) {
                return;
            }
            if (installed != null) {
                uninstallLocked(installed);
            }
            final WeakReference<Application> appRef =
                    new WeakReference<Application>(application);
            ComponentCallbacks callbacks = new ComponentCallbacks() {
                @Override
                public void onConfigurationChanged(
                        Configuration newConfig) {
                    reapply("config", appRef.get());
                }

                @Override
                public void onLowMemory() {
                }
            };
            boolean callbacksOk = false;
            try {
                application.registerComponentCallbacks(callbacks);
                callbacksOk = true;
            } catch (Throwable ignored) {
            }
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    String action = intent == null
                            ? null : intent.getAction();
                    String trigger = "broadcast";
                    if (Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
                        trigger = "timezone-broadcast";
                    } else if (Intent.ACTION_LOCALE_CHANGED
                            .equals(action)) {
                        trigger = "locale-broadcast";
                    } else if (Intent.ACTION_CONFIGURATION_CHANGED
                            .equals(action)) {
                        trigger = "config-broadcast";
                    }
                    reapply(trigger, appRef.get());
                }
            };
            boolean receiverOk = false;
            try {
                IntentFilter filter = new IntentFilter();
                filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
                filter.addAction(Intent.ACTION_LOCALE_CHANGED);
                filter.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
                if (Build.VERSION.SDK_INT >= 33) {
                    // The flags overload and
                    // Context.RECEIVER_NOT_EXPORTED are API 33
                    // and absent from the SDK 28 stubs this
                    // module compiles against, so this branch
                    // cannot name them directly at compile
                    // time on older stubs; the reflective call
                    // below is in registerReceiverNotExported.
                    receiverOk = registerReceiverNotExported(
                            application, receiver, filter);
                    if (!receiverOk) {
                        application.registerReceiver(receiver, filter);
                        receiverOk = true;
                    }
                } else {
                    application.registerReceiver(receiver, filter);
                    receiverOk = true;
                }
            } catch (Throwable ignored) {
            }
            sInstalledFor = appRef;
            sCallbacks = callbacksOk ? callbacks : null;
            sReceiver = receiverOk ? receiver : null;
            Patch131Marker.mark(
                    callbacksOk || receiverOk
                            ? "TzLocale.install.served"
                            : "TzLocale.install.fallback",
                    callbacksOk && receiverOk ? "BY_DESIGN" : "REAL",
                    "callbacks=" + callbacksOk
                            + " receiver=" + receiverOk
                            + " pkg=" + application.getPackageName());
        } catch (Throwable e) {
            Patch131Marker.mark("TzLocale.install.fallback", "REAL",
                    e.getClass().getSimpleName());
        }
    }

    /**
     * API 33+ registerReceiver with RECEIVER_NOT_EXPORTED
     * (flag value 4, stable platform ABI), reached by
     * reflection because neither the overload nor the
     * constant exists in the SDK 28 stubs. Returns false on
     * any failure; the caller then falls back to the plain
     * two-arg registration, which still receives these
     * protected system broadcasts.
     */
    private static boolean registerReceiverNotExported(
            Application application, BroadcastReceiver receiver,
            IntentFilter filter) {
        try {
            java.lang.reflect.Method method = Context.class.getMethod(
                    "registerReceiver", BroadcastReceiver.class,
                    IntentFilter.class, int.class);
            method.invoke(application, receiver, filter,
                    Integer.valueOf(4));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void uninstallLocked(Application application) {
        try {
            if (sCallbacks != null) {
                application.unregisterComponentCallbacks(sCallbacks);
            }
        } catch (Throwable ignored) {
        }
        try {
            if (sReceiver != null) {
                application.unregisterReceiver(sReceiver);
            }
        } catch (Throwable ignored) {
        }
        sCallbacks = null;
        sReceiver = null;
        sInstalledFor = null;
    }

    private static void reapply(String trigger, Application application) {
        if (!sReapplying.compareAndSet(false, true)) {
            return;
        }
        try {
            Patch126Profile.reapplyCapturedDefaults(trigger, application);
        } finally {
            sReapplying.set(false);
        }
    }
}
