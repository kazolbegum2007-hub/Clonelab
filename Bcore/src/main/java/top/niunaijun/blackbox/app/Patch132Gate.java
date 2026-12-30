package top.niunaijun.blackbox.app;

import android.content.Context;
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
     * Returns normally when the clone may start (including every
     * non-eligible process, whatever FAILED). Only in the guest
     * main process, when a core-identity hook FAILED, records
     * the block and kills this guest process, so it never
     * returns in that case.
     */
    public static void checkOrBlock(String packageName, String processName) {
        boolean eligible = isGateEligible(packageName, processName);
        List<String> criticalFailed = new ArrayList<String>();
        List<String> warningFailed = new ArrayList<String>();
        try {
            for (String key : HookHealth.failedKeys()) {
                if (CRITICAL.contains(key)) {
                    criticalFailed.add(key);
                } else {
                    warningFailed.add(key);
                }
            }
        } catch (Throwable e) {
            Patch133Marker.mark("Gate.error", "ERROR",
                    "eligible=" + eligible + " "
                            + e.getClass().getSimpleName());
            if (!eligible) {
                return;
            }
            // Eligible guest main + gate error = fail closed:
            // cannot prove core identity hooks are healthy.
            criticalFailed.add("gate-error:" + e.getClass().getSimpleName());
        }
        if (!warningFailed.isEmpty()) {
            // Patch 133: non-critical FAILED = warning marker
            // only, in every process type. Count first so the
            // marker's 160-char detail still shows how many.
            Patch133Marker.mark("Gate.warning", "ERROR",
                    "pkg=" + packageName + " process=" + processName
                            + " eligible=" + eligible
                            + " warnCount=" + warningFailed.size()
                            + " failed=" + join(warningFailed));
        }
        if (!eligible) {
            if (!criticalFailed.isEmpty()) {
                Patch133Marker.mark("Gate.skipped", "ERROR",
                        "pkg=" + packageName + " process=" + processName
                                + " not-guest-main critCount="
                                + criticalFailed.size()
                                + " failed=" + join(criticalFailed));
            }
            return;
        }
        if (criticalFailed.isEmpty()) {
            Patch133Marker.mark("Gate.passed", "PROFILE",
                    "pkg=" + packageName + " core identity hooks OK");
            return;
        }
        String names = join(criticalFailed);
        Patch133Marker.mark("Gate.blocked", "ERROR",
                "pkg=" + packageName + " process=" + processName
                        + " failed=" + names);
        Slog.e(TAG, "Patch133 gate BLOCKED guest main start: " + packageName
                + " core identity hook FAILED: " + names);
        appendDiaryLine("Patch133 GATE BLOCKED " + packageName
                + " process=" + processName
                + " core identity hook FAILED: " + names
                + " — clone not started, no real values served."
                + " Force stop and retry; if it repeats, CloneLab"
                + " needs an update for this Android version.");
        try {
            Context ctx = BlackBoxCore.getContext();
            if (ctx != null) {
                Toast.makeText(ctx,
                        "CloneLab: identity hook failed (" + names
                                + "). Clone blocked for safety —"
                                + " real info will not be served."
                                + " Force stop and retry.",
                        Toast.LENGTH_LONG).show();
            }
        } catch (Throwable ignored) {
        }
        // Patch 133: give the toast longer to reach the screen
        // before this guest process dies — in Patch 132 the 1s
        // toast from the dying slot was never seen and the
        // splash just hung. Blocked guest-main start only;
        // normal starts never sleep here.
        try {
            Thread.sleep(2500);
        } catch (Throwable ignored) {
        }
        // Kill only this guest main process. Host main, :black
        // and other clones/slots are separate processes and are
        // unaffected (eligibility above guarantees we are not
        // one of them).
        Process.killProcess(Process.myPid());
        System.exit(0);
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
