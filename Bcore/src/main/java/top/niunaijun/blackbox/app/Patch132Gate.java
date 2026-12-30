package top.niunaijun.blackbox.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Process;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.AppSystemEnv;
import top.niunaijun.blackbox.fake.hook.Patch133Marker;
import top.niunaijun.blackbox.fake.hook.Patch134Marker;
import top.niunaijun.blackbox.proxy.GateBlockedActivity;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Patch 132 launch gate, narrowed by Patch 133 (class name kept
 * so the overlay zip needs no file deletion).
 *
 * Patch 132 defect (splash stuck, clone never opens): this gate
 * was called unconditionally from
 * BActivityThread.handleBindApplication, for EVERY bind —
 * including the WebView renderer/sandboxed bind and any other
 * infra/secondary bind — and its CRITICAL list was so broad
 * that hooks which can be FAILED in a normal start (Bluetooth,
 * Locale, Accessibility, LauncherApps, ContentService,
 * Clipboard, GAID/Firebase/AppSet/FCM/Analytics, camera/sensor
 * Pine hooks, ...) killed the guest slot process before
 * makeApplication. The toast was shown from that dying slot
 * process, so the user never saw why; the ProxyActivity splash
 * stayed up and every retry died the same way.
 *
 * Patch 133 safety rules:
 * 1. The gate may BLOCK only in the guest MAIN process:
 *    processName exactly equals the guest packageName, the
 *    physical process is a BAppClient slot (isBlackProcess()
 *    in BlackBoxCore naming — NOT the :black server), the
 *    package is not the host package and not a WebView/
 *    Trichrome infra package, and HookHealth is not suppressed
 *    for this process (renderer). Host main, :black server,
 *    renderer/sandboxed, and every secondary guest process
 *    (guest :background, :push, custom-named main, ...) are
 *    NEVER killed by this gate — they only get a warning
 *    marker. Secondary guest processes are deliberately not
 *    blocked: killing them respawns them in a loop, the guest
 *    main process already gated the same core hooks, and the
 *    Patch 132 ClassInvocationStub identity fail-closed still
 *    returns empty instead of real values there.
 * 2. CRITICAL is narrowed to core identity only (see list).
 *    Every other FAILED key is a warning marker, never a
 *    block. SKIPPED never blocks (unchanged).
 * 3. On block (guest main only): marker + diary line + toast
 *    attempt, a longer wait so the toast can actually reach
 *    the screen, then only this guest process is killed. The
 *    host, :black and other clones are unaffected.
 * 4. A gate-internal error fails closed ONLY when the process
 *    is gate-eligible; in any other process it is a warning.
 *    Eligibility itself fails safe: any doubt (null names,
 *    unknown process type, host-package lookup error) means
 *    NOT eligible, i.e. never kill.
 *
 * Called from BActivityThread.handleBindApplication just before
 * makeApplication, after every install site and BuildFields.
 */
public final class Patch132Gate {
    private static final String TAG = "Patch133Gate";

    private static final HashSet<String> CRITICAL = new HashSet<String>();

    static {
        // Patch 133: core identity binder proxies only.
        // Telephony / subscription.
        CRITICAL.add("proxy.ITelephonyManagerProxy");
        CRITICAL.add("proxy.IPhoneSubInfoProxy");
        CRITICAL.add("proxy.ISubProxy");
        CRITICAL.add("proxy.ITelephonyRegistryProxy");
        // Wifi / connectivity / location.
        CRITICAL.add("proxy.IWifiManagerProxy");
        CRITICAL.add("proxy.IConnectivityManagerProxy");
        CRITICAL.add("proxy.ILocationManagerProxy");
        // Package / account / display.
        CRITICAL.add("proxy.IPackageManagerProxy");
        CRITICAL.add("proxy.IAccountManagerProxy");
        CRITICAL.add("proxy.IDisplayManagerProxy");
        // OsStub (uid/pid/stat identity) and IO redirect.
        CRITICAL.add("proxy.OsStub");
        CRITICAL.add("fake.IOCore.enableRedirect");
        // Native property identity.
        CRITICAL.add("native.NativePropertyHook.install");
        // Install sites in handleBindApplication.
        CRITICAL.add("fake.fakeSystemProperties");
        CRITICAL.add("fake.fakeProcIdentityFiles");
        CRITICAL.add("fake.Patch126IdentityHook.install");
        // Inner-recorded identity hook.
        CRITICAL.add("fake.ScreenMetrics");
        // Build fields: FAILED means real field(s) remain.
        CRITICAL.add("build.BuildFields.apply");
        // Patch 133: everything Patch 132 also listed here —
        // IDeviceIdentifiersPolicyProxy, IBluetooth(Manager)Proxy,
        // ILauncherAppsProxy, IAccessibilityManagerProxy,
        // ILocaleManagerProxy, IUserManagerProxy,
        // ContentServiceStub, IClipboardProxy, fakeWidevine/
        // fakeWlanMac/Gaid/Firebase/FirebaseIid/StatFs,
        // WebViewUserAgent/ChromiumPackage/Camera/Microphone/
        // Sensor Pine hooks, Patch111NetworkCallback,
        // Patch125TelephonyGetter/BatteryRam, SystemFeatures,
        // AppSetId/FcmToken/FcmTokenLegacy/AnalyticsInstanceId —
        // is warning-only now. Several of those can be FAILED
        // in a normal start (service absent on this ROM, class
        // not bundled in this guest, version gate recorded as
        // FAILED by an inner site), and blocking on them made
        // the clone unopenable with no visible reason. Their
        // identity getters still fail closed via
        // ClassInvocationStub where listed there.
    }

    private Patch132Gate() {
    }

    /**
     * Patch 133: may this bind be blocked at all? True only for
     * the guest main process in a BAppClient slot. Never throws;
     * any doubt returns false (warning only, never kill).
     */
    static boolean isGateEligible(String packageName, String processName) {
        try {
            if (packageName == null || packageName.isEmpty()
                    || processName == null || processName.isEmpty()) {
                return false;
            }
            // Guest MAIN process only. This alone excludes the
            // renderer (":sandboxed_processN" or
            // "com.google.android.webview:sandboxed_processN"),
            // guest :background/:push and every other secondary
            // or custom-named process.
            if (!processName.equals(packageName)) {
                return false;
            }
            // WebView/Trichrome infra packages are pre-installed
            // into every virtual user; never gate them, even if
            // a bind ever arrives with processName == packageName.
            if (AppSystemEnv.isWebViewPackage(packageName)) {
                return false;
            }
            // Renderer suppression (Patch 132) means infra bind.
            if (HookHealth.isSuppressed()) {
                return false;
            }
            BlackBoxCore core = BlackBoxCore.get();
            // Host main and :black server are never gated.
            // isBlackProcess() is BlackBoxCore's name for the
            // BAppClient slot processes (:p0, :p1, ...) that a
            // guest actually runs in — that is the only physical
            // process type allowed to block. An unknown/null
            // process type (not attached yet) is not eligible.
            if (core.isMainProcess() || core.isServerProcess()
                    || !core.isBlackProcess()) {
                return false;
            }
            // The host package itself is never a guest.
            String hostPkg = null;
            try {
                hostPkg = BlackBoxCore.getHostPkg();
            } catch (Throwable ignored) {
            }
            if (hostPkg != null && hostPkg.equals(packageName)) {
                return false;
            }
            try {
                Context ctx = BlackBoxCore.getContext();
                if (ctx != null && packageName.equals(ctx.getPackageName())) {
                    return false;
                }
            } catch (Throwable ignored) {
            }
            return true;
        } catch (Throwable e) {
            // Eligibility doubt = never kill.
            return false;
        }
    }

    /**
     * Patch 134 gate. Returns normally when the clone may start.
     * In the eligible guest MAIN process it blocks (error screen
     * + intentional stop, never returns) when any critical key
     * is FAILED, SKIPPED without an explicit SDK N/A reason,
     * missing entirely (never attempted), or when core result
     * verification (public API readback vs profile) mismatches.
     * Non-eligible processes: warning markers only, never kill
     * (Patch 133 rule kept — host/renderer/secondary safety).
     */
    public static void checkOrBlock(String packageName, String processName,
            int userId) {
        boolean eligible = isGateEligible(packageName, processName);
        List<String> criticalFailed = new ArrayList<String>();
        List<String> warningFailed = new ArrayList<String>();
        try {
            java.util.Map<String, String> snap = HookHealth.statusSnapshot();
            for (java.util.Map.Entry<String, String> e : snap.entrySet()) {
                String value = e.getValue() == null ? "" : e.getValue();
                int tab = value.indexOf('\t');
                String status = tab >= 0 ? value.substring(0, tab) : value;
                String reason = tab >= 0 ? value.substring(tab + 1) : "";
                if (HookHealth.STATUS_FAILED.equals(status)) {
                    if (CRITICAL.contains(e.getKey())) {
                        criticalFailed.add(e.getKey());
                    } else {
                        warningFailed.add(e.getKey());
                    }
                } else if (HookHealth.STATUS_SKIPPED.equals(status)
                        && CRITICAL.contains(e.getKey())
                        && !isSdkNotApplicable(reason)) {
                    // Patch 134 (Claude F1): a critical hook that
                    // was skipped — service name changed/absent,
                    // apply() incomplete, never attempted — used
                    // to pass silently. Only an explicit SDK N/A
                    // (the thing does not exist on this Android,
                    // so nothing real can be served through it)
                    // may pass.
                    criticalFailed.add(e.getKey() + "(SKIPPED)");
                }
            }
            for (String key : CRITICAL) {
                if (!snap.containsKey(key)) {
                    criticalFailed.add(key + "(not-attempted)");
                }
            }
            verifyCoreResults(criticalFailed);
        } catch (Throwable e) {
            Patch134Marker.mark("Gate.error", "ERROR",
                    "eligible=" + eligible + " "
                            + e.getClass().getSimpleName());
            if (!eligible) {
                return;
            }
            criticalFailed.add("gate-error:" + e.getClass().getSimpleName());
        }
        if (!warningFailed.isEmpty()) {
            Patch133Marker.mark("Gate.warning", "ERROR",
                    "pkg=" + packageName + " process=" + processName
                            + " eligible=" + eligible
                            + " warnCount=" + warningFailed.size()
                            + " failed=" + join(warningFailed));
        }
        if (!eligible) {
            if (!criticalFailed.isEmpty()) {
                Patch134Marker.mark("Gate.skipped", "ERROR",
                        "pkg=" + packageName + " process=" + processName
                                + " not-guest-main critCount="
                                + criticalFailed.size()
                                + " failed=" + join(criticalFailed));
            }
            return;
        }
        if (criticalFailed.isEmpty()) {
            Patch134Marker.mark("Gate.passed", "PROFILE",
                    "pkg=" + packageName
                            + " core hooks OK/SDK-NA, results verified");
            return;
        }
        String names = join(criticalFailed);
        Patch134Marker.mark("Gate.blocked", "ERROR",
                "pkg=" + packageName + " process=" + processName
                        + " failed=" + names);
        Slog.e(TAG, "Patch134 gate BLOCKED guest main start: " + packageName
                + " core identity check failed: " + names);
        appendDiaryLine("Patch134 GATE BLOCKED " + packageName
                + " process=" + processName + " user=" + userId
                + " core identity check failed: " + names
                + " — clone not started, no real values served.");
        // Patch 134: stable host error screen instead of a toast
        // from the dying slot. Host main process, singleTop,
        // excludeFromRecents: it stays up after this guest
        // process stops and cannot restart-loop with it.
        try {
            Context ctx = BlackBoxCore.getContext();
            if (ctx != null) {
                Intent error = new Intent();
                error.setComponent(new ComponentName(
                        BlackBoxCore.getHostPkg(),
                        GateBlockedActivity.class.getName()));
                error.putExtra(GateBlockedActivity.EXTRA_PACKAGE, packageName);
                error.putExtra(GateBlockedActivity.EXTRA_REASON, names);
                error.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                ctx.startActivity(error);
            }
        } catch (Throwable ignored) {
        }
        // Intentional stop through :black: stopPackage stops the
        // stub service record in AMS before killing, so no
        // sticky restart is scheduled (Patch 115 mechanism) —
        // the splash/restart loop cannot form. This call may
        // kill this very process before it returns.
        try {
            if (userId >= 0) {
                BlackBoxCore.get().stopPackage(packageName, userId);
            }
        } catch (Throwable ignored) {
        }
        try {
            Thread.sleep(500);
        } catch (Throwable ignored) {
        }
        Process.killProcess(Process.myPid());
        System.exit(0);
    }

    /** Explicit SDK N/A only: the hooked thing does not exist
     *  on this Android version, so no real value can be served
     *  through it. Any other SKIPPED reason blocks. */
    private static boolean isSdkNotApplicable(String reason) {
        if (reason == null) return false;
        return reason.contains("NA_SDK")
                || reason.contains("N/A SDK")
                || reason.contains("absent on this Android");
    }

    /** Patch 134 result verification (Claude design point 3):
     *  install returning is not proof. Read core identity back
     *  through the public API and compare with the profile.
     *  Only checked when the profile actually has a value;
     *  a missing profile value is BuildFields' NO_VALUE case,
     *  already FAILED there. */
    private static void verifyCoreResults(List<String> criticalFailed) {
        checkField(criticalFailed, "verify:Build.MODEL",
                Build.MODEL, VirtualUserSettings.effectiveModel());
        checkField(criticalFailed, "verify:Build.BRAND",
                Build.BRAND, VirtualUserSettings.effectiveBrand());
        checkField(criticalFailed, "verify:Build.FINGERPRINT",
                Build.FINGERPRINT, VirtualUserSettings.effectiveFingerprint());
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object value = sp.getMethod("get", String.class)
                    .invoke(null, "ro.product.model");
            checkField(criticalFailed, "verify:ro.product.model",
                    value == null ? null : String.valueOf(value),
                    VirtualUserSettings.effectiveModel());
        } catch (Throwable ignored) {
            // Reflection path unavailable: fakeSystemProperties
            // status above is the verdict for that hook.
        }
    }

    private static void checkField(List<String> criticalFailed,
            String name, String actual, String expected) {
        if (expected == null || expected.isEmpty()) return;
        if (!expected.equals(actual)) {
            criticalFailed.add(name);
        }
    }

    private static String join(List<String> keys) {
        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(key);
        }
        return sb.toString();
    }

    private static void appendDiaryLine(String line) {
        try {
            Context ctx = BlackBoxCore.getContext();
            if (ctx == null || ctx.getFilesDir() == null) {
                return;
            }
            File dir = new File(ctx.getFilesDir(), "diagnostics");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File diary = new File(dir, "clonelab-diagnostics.log");
            try (FileOutputStream stream = new FileOutputStream(diary, true)) {
                stream.write((line + "\n").getBytes("UTF-8"));
            }
        } catch (Throwable ignored) {
        }
    }
}
