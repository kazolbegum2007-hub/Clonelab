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
 *    Patch 136 step 9: not blocking must not mean silent. A
 *    critical FAILED/SKIPPED in a secondary guest process
 *    (guest :push/:background/custom-named) records a clear
 *    Gate.secondaryWarning marker AND a diary WARNING line
 *    naming every failed key, and the process is explicitly
 *    NOT killed/stopped — killing :push would break push and
 *    respawn-loop. Identity in that secondary process is
 *    then NOT proven fake; the warning says so. Renderer/
 *    host/:black binds keep the old Gate.skipped marker only
 *    (their seeded SKIPPED rows are not a guest warning).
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

    /**
     * Patch 136 step 8: conditional critical keys. FAILED and
     * missing (never attempted) block exactly like CRITICAL,
     * but a SKIPPED whose reason says the hooked class/service
     * is absent in this guest/on this device passes: there is
     * no such API surface in that guest for a real value to be
     * served through, and blocking would make every guest that
     * does not bundle GMS/Firebase (or every start with the
     * Bluetooth stack off) unopenable — the Patch 132 defect
     * again. Any other SKIPPED reason blocks.
     */
    private static final HashSet<String> CRITICAL_IF_PRESENT =
            new HashSet<String>();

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
        CRITICAL.add("fake.ServiceManagerGuard");
        // Inner-recorded identity hook.
        CRITICAL.add("fake.ScreenMetrics");
        // Build fields: FAILED means real field(s) remain.
        CRITICAL.add("build.BuildFields.apply");

        // Patch 136 step 8: strict expansion. Every key below
        // was checked at its recording site: it installs
        // unconditionally before this gate on a normal phone,
        // its record is honest (a proxy registration result, or
        // a Patch 136 step 4 inner-failure-aware result), and
        // it has no legitimate SKIPPED state on a normal start
        // except an explicit SDK N/A (isSdkNotApplicable).
        // The binder services are system_server services that
        // exist on every normal phone (Diagnostics evidence in
        // CHANGES_BN: the only absent-service proxies were
        // IBluetoothProxy/ISystemUpdateProxy/
        // IContextHubServiceProxy; the other 50 were OK), and
        // each carries an identity getter that
        // ClassInvocationStub already fails closed.
        // Serial (device_identifiers, Android 8+; below that
        // the SKIPPED reason is "requires Android 8.0" = SDK
        // N/A, the service does not exist there).
        CRITICAL.add("proxy.IDeviceIdentifiersPolicyProxy");
        // User list / profile parent.
        CRITICAL.add("proxy.IUserManagerProxy");
        // Sync accounts (content service).
        CRITICAL.add("proxy.ContentServiceStub");
        // Host clipboard must never reach a clone.
        CRITICAL.add("proxy.IClipboardProxy");
        // Installed-app list via LauncherApps.
        CRITICAL.add("proxy.ILauncherAppsProxy");
        // Installed/enabled accessibility service lists.
        CRITICAL.add("proxy.IAccessibilityManagerProxy");
        // System locales (locale service, Android 13+; below
        // that "requires Android 13" = SDK N/A).
        CRITICAL.add("proxy.ILocaleManagerProxy");
        // Storage volume list (mount service).
        CRITICAL.add("proxy.IStorageManagerProxy");
        // Widevine deviceUniqueId/provisioning/systemId and
        // WLAN MAC/local IP: framework methods that always
        // exist, inner Pine failures recorded honestly since
        // Patch 136 step 4, no SKIPPED path at all.
        CRITICAL.add("fake.fakeWidevineDeviceId");
        CRITICAL.add("fake.fakeWlanMac");
        // Java StatFs totals. SKIPPED only when Os.statvfs is
        // "not present on this Android version" = SDK N/A.
        CRITICAL.add("fake.StatFsHook");
        // System-feature list. SKIPPED here means no feature
        // method could be hooked — a real failure, so it
        // blocks; the framework class always exists.
        CRITICAL.add("fake.SystemFeatures");
        // Patch 137 step 4: getprop-exec / GPU renderer /
        // KeyStore listing hooks join CRITICAL. Their install
        // sites record honest OK/FAILED (partial = FAILED, no
        // SKIPPED path; framework classes always exist), so a
        // failure means that identity channel is real and the
        // clone must not start. NativeIOHook.install joins
        // too: SKIPPED only passes for the user's explicit
        // per-app libc-disable (warning, see checkOrBlock);
        // any other SKIPPED/FAILED blocks.
        CRITICAL.add("fake.Patch136GetpropExecHook.install");
        CRITICAL.add("fake.Patch136GpuRendererHook.install");
        CRITICAL.add("fake.Patch136KeyStoreAliasHook.install");
        CRITICAL.add("native.NativeIOHook.install");

        // Patch 136 step 8: conditional expansion (see
        // CRITICAL_IF_PRESENT). Each of these is SKIPPED in a
        // normal start whenever the guest does not bundle the
        // class or the service binder is not registered, so
        // strict critical would always block normal guests:
        // GAID/Firebase classes live in the guest dex
        // (ClassNotFound = SKIPPED "not found in this app"),
        // and the "bluetooth" binder only exists while the
        // Bluetooth stack runs (proven SKIPPED "service
        // absent" on the Diagnostics phone; Patch 126's
        // public-API Bluetooth hook still covers the adapter
        // getters). FAILED — class/service present but the
        // hook did not install — blocks.
        CRITICAL_IF_PRESENT.add("fake.GaidHook");
        CRITICAL_IF_PRESENT.add("fake.FirebaseHook");
        CRITICAL_IF_PRESENT.add("fake.FirebaseIidHook");
        CRITICAL_IF_PRESENT.add("proxy.IBluetoothManagerProxy");
        CRITICAL_IF_PRESENT.add("proxy.IBluetoothProxy");
        // Patch202Fix6: identity proxies evidenced OK in
        // log __31; FAILED/missing blocks, absent-service
        // SKIPPED passes (CRITICAL_IF_PRESENT semantics).
        CRITICAL_IF_PRESENT.add("proxy.IActivityManagerProxy");
        CRITICAL_IF_PRESENT.add("proxy.IAppOpsManagerProxy");
        CRITICAL_IF_PRESENT.add("proxy.INotificationManagerProxy");
        CRITICAL_IF_PRESENT.add("proxy.IPermissionManagerProxy");
        CRITICAL_IF_PRESENT.add("proxy.IWindowManagerProxy");
        CRITICAL_IF_PRESENT.add("proxy.IAutofillManagerProxy");
        // Patch204: audit BUG Fix7 - uaGuard is install-once
        // and not re-recorded per bind; CRITICAL caused
        // slot-reuse missing-key blocks. FAILED still blocks
        // via fake.* any-FAILED rule.

        // Patch 136 step 8: deliberately NOT critical, with
        // reason (checked at each recording site):
        // - fake.AppSetIdHook / fake.FcmTokenHook /
        //   fake.FcmTokenLegacyHook /
        //   fake.AnalyticsInstanceIdHook: Patch110IdentityHook
        //   .install() early-returns on sInstalled, so in a
        //   reused slot process these guest-dex keys keep the
        //   previous guest's status (stale FAILED would block
        //   a normal guest; stale SKIPPED would pass an
        //   unhooked one). FcmTokenLegacyHook also records
        //   nothing at all when the class is present but
        //   getToken is absent (missing key on a normal
        //   guest). They can join CRITICAL_IF_PRESENT only
        //   after per-bind recording.
        // - pine.WebViewUserAgentHook.install /
        //   pine.Patch124ChromiumPackageHook.install /
        //   pine.CameraCharacteristicsHook.install /
        //   pine.MicrophoneCharacteristicsHook.install /
        //   pine.SensorHook.install /
        //   fake.Patch111NetworkCallbackHook.install /
        //   fake.Patch125TelephonyGetterHook.install /
        //   fake.Patch125BatteryRamHook.install: the wrapper
        //   records OK merely because install() returned;
        //   inner Pine failures are swallowed inside, so
        //   FAILED almost never happens and critical would be
        //   false proof. They need the Patch 136 step 4
        //   inner-honesty treatment first. (The pre-existing
        //   fake.Patch126IdentityHook.install entry above has
        //   the same limit; it is not new here.)
        // - proxy.IWifiScannerProxy: carries no identity hook
        //   methods at all, and the wifiscanner binder may be
        //   absent on some ROMs; scan-result identity already
        //   rides on proxy.IWifiManagerProxy above.
        // - fake.fakeStorageManagerStatus: functional
        //   (isExternalStorageManager), not identity.
        // - Patch 137 step 4 moved GetpropExec/GpuRenderer/
        //   KeyStoreAlias/NativeIOHook.install into CRITICAL
        //   above (honest FAILED recording; NativeIOHook
        //   SKIPPED passes only on explicit user libc-disable).
        // - fake.DataPath.* / fake.FileSpace.*: dozens of
        //   per-method keys, several legitimately SKIPPED
        //   when a method is absent on this Android; the
        //   group needs its own aggregate key first.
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
     * Patch 136 step 9: is this a secondary GUEST process
     * (guest :push/:background/:remote, or a custom-named
     * guest process in a BAppClient slot)? Warning-only
     * classification — it can never make a process killable.
     * Renderer/WebView infra, host package and the guest main
     * process are false. "pkg:<suffix>" is definitive guest
     * secondary naming and returns true before any core-type
     * lookup, so a lookup error cannot silence a :push
     * warning; a custom-named process additionally requires
     * the slot check. Never throws.
     */
    static boolean isSecondaryGuestProcess(String packageName,
            String processName) {
        try {
            if (packageName == null || packageName.isEmpty()
                    || processName == null || processName.isEmpty()
                    || processName.equals(packageName)) {
                return false;
            }
            if (AppSystemEnv.isWebViewPackage(packageName)
                    || HookHealth.isSuppressed()) {
                return false;
            }
            try {
                String hostPkg = BlackBoxCore.getHostPkg();
                if (hostPkg != null && hostPkg.equals(packageName)) {
                    return false;
                }
            } catch (Throwable ignored) {
                // Host lookup doubt must not silence a warning.
            }
            if (processName.startsWith(packageName + ":")) {
                return true;
            }
            BlackBoxCore core = BlackBoxCore.get();
            return !core.isMainProcess() && !core.isServerProcess()
                    && core.isBlackProcess();
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * Patch 136 step 9: record a secondary-process critical
     * failure loudly — marker (count-gated, detail truncated
     * by the marker) + Slog + diary line with the FULL failed
     * list — and do nothing else. No kill, no stopPackage:
     * the secondary process (e.g. :push) keeps running.
     * Never throws (marker/diary/Slog are fail-safe).
     */
    private static void recordSecondaryWarning(String packageName,
            String processName, int userId, List<String> criticalFailed) {
        String names = join(criticalFailed);
        Patch134Marker.mark("Gate.secondaryWarning", "ERROR",
                "WARNING secondary NOT-killed pkg=" + packageName
                        + " process=" + processName
                        + " critCount=" + criticalFailed.size()
                        + " failed=" + names);
        Slog.e(TAG, "Patch136 WARNING secondary process critical hook"
                + " FAILED/SKIPPED, NOT killed: pkg=" + packageName
                + " process=" + processName + " failed=" + names);
        appendDiaryLine("Patch136 WARNING secondary process critical hook"
                + " FAILED/SKIPPED pkg=" + packageName
                + " process=" + processName + " user=" + userId
                + " critCount=" + criticalFailed.size()
                + " failed=" + names
                + " — NOT killed/stopped (push/background preserved);"
                + " identity in this secondary process is NOT proven"
                + " fake, check HookHealth. Guest main gate unchanged.");
    }

    /**
     * Patch 134 gate. Returns normally when the clone may start.
     * In the eligible guest MAIN process it blocks (error screen
     * + intentional stop, never returns) when any critical key
     * is FAILED, SKIPPED without an explicit SDK N/A reason,
     * missing entirely (never attempted), or when core result
     * verification (public API readback vs profile) mismatches.
     * Non-eligible processes: warning only, never kill
     * (Patch 133 rule kept — host/renderer/secondary safety);
     * a secondary guest process additionally gets the Patch
     * 136 step 9 marker + diary WARNING (never silent).
     */
    /**
     * Patch 145 audit: classification doubt must not become a
     * return path for guest code. Any bind executing in a
     * BAppClient slot for a non-host, non-WebView package is
     * guest code (custom-named process, null processName,
     * lookup error) and blocks on critical failure. Host
     * main/:black/renderer are excluded by process type,
     * package and suppression. Never throws.
     */
    static boolean isGuestSlotBind(String packageName) {
        try {
            if (packageName == null || packageName.isEmpty()
                    || AppSystemEnv.isWebViewPackage(packageName)
                    || HookHealth.isSuppressed()) {
                return false;
            }
            String hostPkg = BlackBoxCore.getHostPkg();
            if (hostPkg != null && hostPkg.equals(packageName)) {
                return false;
            }
            BlackBoxCore core = BlackBoxCore.get();
            return !core.isMainProcess() && !core.isServerProcess()
                    && core.isBlackProcess();
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * Patch207Fix9: classification-doubt guest. True only with
     * POSITIVE guest naming (process == package or package:*)
     * AND positive exclusion of every never-kill process: not
     * the host package (host lookup must succeed and differ),
     * not a WebView/Trichrome package, not a sandboxed
     * renderer name, HookHealth not suppressed, and the core
     * process type is not Main and not Server (:black). The
     * remaining doubt is only slot-vs-unknown process type
     * (e.g. type not attached yet), which previously escaped
     * the gate entirely (Patch205 marker-only). Such a bind
     * is guest code from handleBindApplication, so it blocks
     * like a secondary guest; host/renderer can never match.
     * Any lookup failure returns false (never kill on doubt
     * about host/renderer identity itself).
     */
    static boolean isGuestDoubtBlockable207(String packageName,
            String processName) {
        try {
            if (packageName == null || packageName.isEmpty()
                    || processName == null || processName.isEmpty()
                    || !(processName.equals(packageName)
                            || processName.startsWith(
                                    packageName + ":"))
                    || processName.contains("sandboxed")
                    || AppSystemEnv.isWebViewPackage(packageName)
                    || HookHealth.isSuppressed()) {
                return false;
            }
            String hostPkg = BlackBoxCore.getHostPkg();
            if (hostPkg == null || hostPkg.isEmpty()
                    || hostPkg.equals(packageName)) {
                return false;
            }
            try {
                Context ctx = BlackBoxCore.getContext();
                if (ctx != null
                        && packageName.equals(ctx.getPackageName())) {
                    return false;
                }
            } catch (Throwable ignored) {
                // Host-pkg positive check above already passed.
            }
            BlackBoxCore core = BlackBoxCore.get();
            if (core == null || core.isMainProcess()
                    || core.isServerProcess()) {
                return false;
            }
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    public static void checkOrBlock(String packageName, String processName,
            int userId) {
        boolean eligible = isGateEligible(packageName, processName);
        boolean secondaryGuest = !eligible
                && (isSecondaryGuestProcess(packageName, processName)
                        || isGuestSlotBind(packageName));
        // Patch207Fix9: doubt guest blocks like secondary.
        boolean doubtGuest207 = !eligible && !secondaryGuest
                && isGuestDoubtBlockable207(packageName, processName);
        if (doubtGuest207) {
            Patch134Marker.mark("Patch207Fix9.GateDoubt",
                    "ERROR", "pkg=" + packageName + " process="
                            + processName
                            + " guest-named, host/renderer excluded,"
                            + " blocking on critical failure");
        }
        // Patch 137 step 2: gate stage evidence in logcat
        // unconditionally (once per bind, no flood), so a
        // missing Gate.passed/blocked marker can be told
        // apart from "gate never entered".
        Slog.i(TAG, "Patch137 Gate.entered pkg=" + packageName
                + " process=" + processName + " user=" + userId
                + " eligible=" + eligible
                + " secondaryGuest=" + secondaryGuest);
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
                    // Patch164 step4: any FAILED identity hook
                    // blocks. Final-audit tightening
                    // (2026-12-31): DataPath/FileSpace/Picker
                    // were exempted when they FAILED on every
                    // normal start; runtime diagnostics now
                    // prove all three install OK (DataPath via
                    // self-heal, Picker 6/6), so a FAILED there
                    // is a real failure -- DataPath FAILED
                    // would present the real blackbox path,
                    // Picker FAILED leaves picker delivery
                    // unrecorded/unverified. Per the user rule
                    // (any chance of a real value = clone must
                    // not open), they block like every other
                    // identity key. Only mako.* diagnostic
                    // markers stay exempt: they serve no value.
                    String k = e.getKey();
                    boolean normalFailed =
                            k.startsWith("mako.");
                    // Audit fix: any-FAILED blocks only for
                    // identity surfaces; unrelated FAILED
                    // keys (functional hooks) stay warnings
                    // so a normal start cannot false-block.
                    boolean identityKey =
                            k.startsWith("fake.")
                            || k.startsWith("proxy.")
                            || k.startsWith("native.")
                            || k.startsWith("build.")
                            || k.startsWith("pine.");
                    if (!normalFailed && identityKey) {
                        criticalFailed.add(k);
                    } else {
                        warningFailed.add(k);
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
                    // Patch 163 step 4: libc-disable blocks.
                    // Without native hooks real values are
                    // served; doubt = block, not warning.
                    criticalFailed.add(e.getKey() + "(SKIPPED)");
                } else if (HookHealth.STATUS_SKIPPED.equals(status)
                        && CRITICAL_IF_PRESENT.contains(e.getKey())
                        && !isAbsentInGuest(reason)
                        && !isSdkNotApplicable(reason)) {
                    // Patch204: audit BUG Fix6 - SDK-gated
                    // SKIPPED (requires Android 11/8) blocked
                    // every clone on old Android.
                    // Patch 136 step 8: a conditional key may be
                    // SKIPPED only when its class/service is
                    // absent in this guest/on this device. Any
                    // other skip reason (never attempted, apply
                    // incomplete, ...) blocks like a strict key.
                    criticalFailed.add(e.getKey() + "(SKIPPED)");
                }
            }
            for (String key : CRITICAL) {
                if (!snap.containsKey(key)) {
                    criticalFailed.add(key + "(not-attempted)");
                }
            }
            for (String key : CRITICAL_IF_PRESENT) {
                if (!snap.containsKey(key)) {
                    criticalFailed.add(key + "(not-attempted)");
                }
            }
            // Patch 146 audit: no identity salt seeded means
            // derived values cannot be proven unique to this
            // profile — block before guest code runs.
            if ((eligible || secondaryGuest || doubtGuest207)
                    && !VirtualUserSettings.isProfileLoaded()) {
                criticalFailed.add("profile-not-loaded");
            }
            if ((eligible || secondaryGuest || doubtGuest207)
                    && !VirtualUserSettings.isIdentityReady()) {
                criticalFailed.add("identity-not-ready");
            }
            if ((eligible || secondaryGuest || doubtGuest207)
                    && (VirtualUserSettings.getIdentitySalt() == null
                            || VirtualUserSettings.getIdentitySalt()
                                    .isEmpty())) {
                criticalFailed.add("identity-salt-missing");
            }
            verifyCoreResults(criticalFailed);
        } catch (Throwable e) {
            Patch134Marker.mark("Gate.error", "ERROR",
                    "eligible=" + eligible + " "
                            + e.getClass().getSimpleName());
            if (!eligible && !secondaryGuest && !doubtGuest207) {
                return;
            }
            // Patch 145: a gate error in a secondary guest
            // process fails closed like the main process —
            // identity there is unproven, so guest code must
            // not run (user rule: block before any real value,
            // now or days later).
            criticalFailed.add("gate-error:" + e.getClass().getSimpleName());
        }
        if (!warningFailed.isEmpty()) {
            Patch133Marker.mark("Gate.warning", "ERROR",
                    "pkg=" + packageName + " process=" + processName
                            + " eligible=" + eligible
                            + " warnCount=" + warningFailed.size()
                            + " failed=" + join(warningFailed));
        }
        if (!eligible && !secondaryGuest && !doubtGuest207) {
            if (!criticalFailed.isEmpty()) {
                // Patch 154: WebView renderer runs web content
                // with this process's identity; a critical
                // failure there must not serve real values to
                // pages. Kill only this renderer process (no
                // stopPackage, no error screen — WebView
                // recreates the renderer on next use).
                boolean renderer = false;
                try {
                    renderer = AppSystemEnv.isWebViewPackage(
                            packageName)
                            && processName != null
                            && !processName.equals(packageName)
                            && HookHealth.isSuppressed();
                } catch (Throwable ignored) {
                }
                if (renderer) {
                    Patch134Marker.mark("Gate.rendererBlocked",
                            "ERROR", "pkg=" + packageName
                                    + " process=" + processName
                                    + " failed="
                                    + join(criticalFailed));
                    android.os.Process.killProcess(
                            android.os.Process.myPid());
                    System.exit(0);
                }
                // Patch203Fix9: classification doubt for a
                // guest-like process (process name is the
                // guest package or its sub-process) blocks
                // instead of skipping.
                // Patch204: audit BUG Fix9 - exclude WebView
                // renderer and suppressed processes; killing
                // renderer loops white screen.
                boolean guestLike203 = packageName != null
                        && processName != null
                        && (processName.equals(packageName)
                                || processName.startsWith(
                                        packageName + ":"))
                        && !packageName.contains("webview")
                        && !processName.contains("sandboxed")
                        && !HookHealth.isSuppressed()
                        && !isHostPkg206(packageName);
                Patch134Marker.mark(
                        "Patch203Fix9.GateDoubt", "ERROR",
                        "pkg=" + packageName + " process="
                                + processName
                                + " guestLike=" + guestLike203);
                // Patch205: marker only here. Patch207Fix9:
                // positively guest-named doubt with host/
                // renderer excluded never reaches this branch
                // (doubtGuest207 blocks below); what remains
                // is unproven host/renderer identity, so it
                // is still never killed here.
                if (guestLike203) {
                    Patch134Marker.mark(
                            "Patch205.GateDoubtNoKill",
                            "ERROR", "guestLike doubt, not killed");
                }
                Patch134Marker.mark("Gate.skipped", "ERROR",
                        "pkg=" + packageName + " process=" + processName
                                + " not-guest-process critCount="
                                + criticalFailed.size()
                                + " failed=" + join(criticalFailed));
            }
            // Host/:black/renderer infra: never killed here.
            return;
        }
        // Patch 145: secondary guest processes (:push,
        // :background, custom-named) run guest code, so a
        // critical failure there blocks exactly like the main
        // process — before makeApplication, before any guest
        // code in that process can read a real value. The old
        // warning-only rule (Patch 136 step 9) left identity
        // unproven in that process; the user's rule is block,
        // not warn. stopPackage below stops the whole clone,
        // so no respawn loop forms.
        if (criticalFailed.isEmpty()) {
            Slog.i(TAG, "Patch137 Gate.passed pkg=" + packageName
                    + " process=" + processName);
            Patch134Marker.mark("Patch202Fix6.GatePassed",
                    "PROFILE", "expanded critical set passed");
            Patch134Marker.mark("Gate.passed", "PROFILE",
                    "pkg=" + packageName + " process=" + processName
                            + " core hooks OK/SDK-NA, results verified");
            return;
        }
        String names = join(criticalFailed);
        Patch134Marker.mark("Gate.blocked", "ERROR",
                "pkg=" + packageName + " process=" + processName
                        + " failed=" + names);
        Slog.e(TAG, "Patch145 gate BLOCKED guest process start: " + packageName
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
     *  through it. Any other SKIPPED reason blocks. The last
     *  two phrases are the exact wordings the recording sites
     *  use (HookManager version gates: "requires Android 13";
     *  StatFs: "not present on this Android version"). */
    private static boolean isSdkNotApplicable(String reason) {
        if (reason == null) return false;
        return reason.contains("NA_SDK")
                || reason.contains("N/A SDK")
                || reason.contains("absent on this Android")
                || reason.contains("requires Android")
                || reason.contains("not present on this Android");
    }

    /** Patch 136 step 8: conditional-key absence only — the
     *  exact wordings the GAID/Firebase install sites use for
     *  a class the guest does not bundle ("not found in this
     *  app") and ClassInvocationStub uses for an unregistered
     *  service binder ("service absent on this device"). The
     *  seeded "not attempted yet" default matches neither and
     *  blocks, as it must. */
    private static boolean isAbsentInGuest(String reason) {
        if (reason == null) return false;
        return reason.contains("not found in this app")
                || reason.contains("not bundled in this app")
                || reason.contains("service absent on this device");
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
        // Patch 137 step 6: verify more identity fields, not
        // just model/brand/fingerprint.
        checkField(criticalFailed, "verify:Build.DEVICE",
                Build.DEVICE, VirtualUserSettings.effectiveDevice());
        checkField(criticalFailed, "verify:Build.MANUFACTURER",
                Build.MANUFACTURER,
                VirtualUserSettings.effectiveManufacturer());
        checkField(criticalFailed, "verify:Build.PRODUCT",
                Build.PRODUCT,
                VirtualUserSettings.effectiveProductName());
        checkField(criticalFailed, "verify:Build.ID",
                Build.ID, VirtualUserSettings.effectiveBuildId());
        // Patch203Fix18: extended read-back (only fields
        // with profile getters; empty expected is skipped
        // by checkField as before).
        Patch134Marker.mark("Patch203Fix18.ReadBack",
                "BY_DESIGN", "extended fields checked");
        checkField(criticalFailed, "verify:Build.BOARD",
                Build.BOARD,
                VirtualUserSettings.effectiveBoard());
        checkField(criticalFailed, "verify:Build.HARDWARE",
                Build.HARDWARE,
                VirtualUserSettings.effectiveHardware());
        // Patch207Fix18: extend read-back to every other
        // profile-sourced field BuildFields actually writes
        // (same effective* getter as the writer, checkField
        // skips null/empty expected so an unknown-model
        // NO_VALUE field cannot false-block here; that case
        // is already build.BuildFields.apply FAILED).
        // Deliberately NOT checked: BASE_OS (expected ""),
        // CPU_ABI/ABI family and TIME (constants/array/long,
        // emulator shape risk), SUPPORTED_ABIS arrays.
        Patch134Marker.mark("Patch207Fix18.ReadBack",
                "BY_DESIGN", "profile fields extended");
        checkField(criticalFailed, "verify:Build.DISPLAY",
                Build.DISPLAY,
                VirtualUserSettings.effectiveDisplay());
        checkField(criticalFailed, "verify:Build.TAGS",
                Build.TAGS,
                VirtualUserSettings.effectiveBuildTags());
        checkField(criticalFailed, "verify:Build.TYPE",
                Build.TYPE,
                VirtualUserSettings.effectiveBuildType());
        checkField(criticalFailed, "verify:Build.USER",
                Build.USER,
                VirtualUserSettings.effectiveBuildUser());
        checkField(criticalFailed, "verify:Build.HOST",
                Build.HOST,
                VirtualUserSettings.effectiveBuildHost());
        checkField(criticalFailed, "verify:Build.BOOTLOADER",
                Build.BOOTLOADER,
                VirtualUserSettings.effectiveBootloader());
        checkField(criticalFailed, "verify:Build.VERSION.RELEASE",
                Build.VERSION.RELEASE,
                VirtualUserSettings.effectiveAndroidVersion());
        checkField(criticalFailed,
                "verify:Build.VERSION.INCREMENTAL",
                Build.VERSION.INCREMENTAL,
                VirtualUserSettings.effectiveIncremental());
        checkField(criticalFailed,
                "verify:Build.VERSION.SECURITY_PATCH",
                Build.VERSION.SECURITY_PATCH,
                VirtualUserSettings.effectiveSecurityPatch());
        checkField(criticalFailed, "verify:Build.VERSION.CODENAME",
                Build.VERSION.CODENAME, "REL");
        try {
            Integer sdk207 = VirtualUserSettings.effectiveSdkInt();
            if (sdk207 != null
                    && sdk207.intValue() != Build.VERSION.SDK_INT) {
                criticalFailed.add("verify:Build.VERSION.SDK_INT");
            }
        } catch (Throwable ignored) {
        }
        // SOC_* exist only on Android 12+: reflection, and a
        // missing field is skipped (nothing to leak through
        // Build there; ro.soc.* props are checked below).
        checkReflectiveBuildField207(criticalFailed, "SOC_MODEL",
                VirtualUserSettings.effectiveSocModel());
        checkReflectiveBuildField207(criticalFailed,
                "SOC_MANUFACTURER",
                VirtualUserSettings.effectiveSocManufacturer());
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            // Patch207Fix18: only keys the property resolver
            // actually serves from the same effective* getter
            // (BActivityThread fake property chain); a key it
            // does not serve could read real/empty and
            // false-block, so none is added speculatively.
            String[][] props = {
                    {"ro.product.model",
                            VirtualUserSettings.effectiveModel()},
                    {"ro.product.brand",
                            VirtualUserSettings.effectiveBrand()},
                    {"ro.product.device",
                            VirtualUserSettings.effectiveDevice()},
                    {"ro.product.manufacturer",
                            VirtualUserSettings.effectiveManufacturer()},
                    {"ro.build.fingerprint",
                            VirtualUserSettings.effectiveFingerprint()},
                    {"ro.build.id",
                            VirtualUserSettings.effectiveBuildId()},
                    {"ro.product.name",
                            VirtualUserSettings.effectiveProductName()},
                    {"ro.build.version.release",
                            VirtualUserSettings
                                    .effectiveAndroidVersion()},
                    {"ro.build.version.incremental",
                            VirtualUserSettings.effectiveIncremental()},
                    {"ro.build.tags",
                            VirtualUserSettings.effectiveBuildTags()},
                    {"ro.build.type",
                            VirtualUserSettings.effectiveBuildType()},
                    {"ro.hardware",
                            VirtualUserSettings.effectiveHardware()},
                    {"ro.serialno",
                            VirtualUserSettings.effectiveSerial()},
                    {"ro.boot.serialno",
                            VirtualUserSettings.effectiveSerial()},
                    {"ro.board.platform",
                            VirtualUserSettings.effectiveBoard()},
                    {"ro.bootloader",
                            VirtualUserSettings.effectiveBootloader()},
                    {"ro.build.version.security_patch",
                            VirtualUserSettings
                                    .effectiveSecurityPatch()},
                    {"ro.build.display.id",
                            VirtualUserSettings.effectiveDisplay()},
                    {"ro.soc.model",
                            VirtualUserSettings.effectiveSocModel()},
                    {"ro.soc.manufacturer",
                            VirtualUserSettings
                                    .effectiveSocManufacturer()},
            };
            for (int i = 0; i < props.length; i++) {
                Object value = sp.getMethod("get", String.class)
                        .invoke(null, props[i][0]);
                checkField(criticalFailed, "verify:" + props[i][0],
                        value == null ? null : String.valueOf(value),
                        props[i][1]);
            }
        } catch (Throwable e) {
            // Patch 163: unverifiable = block.
            criticalFailed.add("verify:SystemProperties:"
                    + e.getClass().getSimpleName());
        }
    }

    /** Patch207Fix18: reflective Build field read-back;
     *  absent field (older Android) or empty expected skips,
     *  a present field with a mismatched value blocks. */
    private static void checkReflectiveBuildField207(
            List<String> criticalFailed, String name,
            String expected) {
        if (expected == null || expected.isEmpty()) {
            return;
        }
        try {
            java.lang.reflect.Field field =
                    Build.class.getDeclaredField(name);
            field.setAccessible(true);
            Object actual = field.get(null);
            checkField(criticalFailed, "verify:Build." + name,
                    actual == null ? null : String.valueOf(actual),
                    expected);
        } catch (NoSuchFieldException absent) {
            // Field does not exist on this Android: skip.
        } catch (Throwable e) {
            criticalFailed.add("verify:Build." + name + ":"
                    + e.getClass().getSimpleName());
        }
    }

    private static void checkField(List<String> criticalFailed,
            String name, String actual, String expected) {
        if (expected == null || expected.isEmpty()) return;
        if (!expected.equals(actual)) {
            criticalFailed.add(name);
        }
    }

    // Patch206: guarded host pkg check (audit Fix9).
    private static boolean isHostPkg206(String pkg206) {
        try {
            return pkg206 != null && pkg206.equals(
                    top.niunaijun.blackbox.BlackBoxCore
                            .getHostPkg());
        } catch (Throwable ignored) {
            return false;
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
