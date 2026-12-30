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
import top.niunaijun.blackbox.fake.hook.Patch132Marker;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Patch 132 launch gate, BLOCK mode.
 *
 * User requirement: at no moment may the clone receive the real
 * phone's values or a previous profile's values. If a critical
 * identity hook FAILED to install (Android update renamed a
 * hidden method, timing, corrupt prefs), the clone must not
 * start at all and must say why, instead of running fail-open
 * with real values mixed into the profile.
 *
 * Only FAILED blocks. SKIPPED is normal (service absent, class
 * not bundled, version gate) and never blocks. DataPath keys are
 * deliberately NOT critical: the WebView renderer bind records
 * them FAILED every start (reverse redirect missing there) and
 * gating on them would block every clone forever; the renderer
 * is suppressed in HookHealth instead. Native IO keys are not
 * critical either: the per-app libc-hook opt-out is a user
 * choice and must not become a launch block. Diagnostics-only
 * keys (net.*, mako.Gate.*) never block.
 *
 * Called from BActivityThread.handleBindApplication just before
 * makeApplication, after every install site and BuildFields.
 * On block: marker + diary line + toast naming the failed
 * hooks, then this clone process is killed. The host and other
 * clones are unaffected. Force-stop + retry gives a fresh
 * process; a persistent failure (Android update) will block
 * every time until CloneLab is updated, which is the point.
 */
public final class Patch132Gate {
    private static final String TAG = "Patch132Gate";

    private static final HashSet<String> CRITICAL = new HashSet<String>();

    static {
        // Binder proxies carrying identity.
        CRITICAL.add("proxy.ITelephonyManagerProxy");
        CRITICAL.add("proxy.IPhoneSubInfoProxy");
        CRITICAL.add("proxy.ISubProxy");
        CRITICAL.add("proxy.ITelephonyRegistryProxy");
        CRITICAL.add("proxy.IDeviceIdentifiersPolicyProxy");
        CRITICAL.add("proxy.IWifiManagerProxy");
        CRITICAL.add("proxy.IConnectivityManagerProxy");
        CRITICAL.add("proxy.ILocationManagerProxy");
        CRITICAL.add("proxy.IPackageManagerProxy");
        CRITICAL.add("proxy.IAccountManagerProxy");
        CRITICAL.add("proxy.IDisplayManagerProxy");
        CRITICAL.add("proxy.IBluetoothManagerProxy");
        CRITICAL.add("proxy.OsStub");
        CRITICAL.add("proxy.IBluetoothProxy");
        CRITICAL.add("proxy.ILauncherAppsProxy");
        CRITICAL.add("proxy.IAccessibilityManagerProxy");
        CRITICAL.add("proxy.ILocaleManagerProxy");
        CRITICAL.add("proxy.IUserManagerProxy");
        CRITICAL.add("proxy.ContentServiceStub");
        CRITICAL.add("proxy.IClipboardProxy");
        CRITICAL.add("fake.IOCore.enableRedirect");
        // Native property identity.
        CRITICAL.add("native.NativePropertyHook.install");
        // Install sites in handleBindApplication.
        CRITICAL.add("fake.fakeSystemProperties");
        CRITICAL.add("fake.fakeProcIdentityFiles");
        CRITICAL.add("fake.fakeWidevineDeviceId");
        CRITICAL.add("fake.fakeWlanMac");
        CRITICAL.add("fake.GaidHook");
        CRITICAL.add("fake.FirebaseHook");
        CRITICAL.add("fake.FirebaseIidHook");
        CRITICAL.add("fake.StatFsHook");
        CRITICAL.add("pine.WebViewUserAgentHook.install");
        CRITICAL.add("pine.Patch124ChromiumPackageHook.install");
        CRITICAL.add("pine.CameraCharacteristicsHook.install");
        CRITICAL.add("pine.MicrophoneCharacteristicsHook.install");
        CRITICAL.add("pine.SensorHook.install");
        CRITICAL.add("fake.Patch111NetworkCallbackHook.install");
        CRITICAL.add("fake.Patch125TelephonyGetterHook.install");
        CRITICAL.add("fake.Patch125BatteryRamHook.install");
        CRITICAL.add("fake.Patch126IdentityHook.install");
        // Inner-recorded identity hooks (Patch 110).
        CRITICAL.add("fake.ScreenMetrics");
        CRITICAL.add("fake.SystemFeatures");
        CRITICAL.add("fake.AppSetIdHook");
        CRITICAL.add("fake.FcmTokenHook");
        CRITICAL.add("fake.FcmTokenLegacyHook");
        CRITICAL.add("fake.AnalyticsInstanceIdHook");
        // Build fields: FAILED means real field(s) remain.
        CRITICAL.add("build.BuildFields.apply");
    }

    private Patch132Gate() {
    }

    /**
     * Returns normally when the clone may start. When a critical
     * hook FAILED, records the block and kills this process, so
     * it never returns in that case.
     */
    public static void checkOrBlock(String packageName, String processName) {
        List<String> failed;
        try {
            failed = new ArrayList<String>();
            for (String key : HookHealth.failedKeys()) {
                if (CRITICAL.contains(key)) {
                    failed.add(key);
                }
            }
        } catch (Throwable e) {
            // Patch 132: gate error fails CLOSED. If we cannot
            // prove critical hooks are healthy, the clone does
            // not start with possibly real values.
            Patch132Marker.mark("Gate.error", "ERROR",
                    e.getClass().getSimpleName());
            failed = new ArrayList<String>();
            failed.add("gate-error:" + e.getClass().getSimpleName());
        }
        if (failed.isEmpty()) {
            Patch132Marker.mark("Gate.passed", "PROFILE",
                    "pkg=" + packageName + " critical hooks OK");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (String key : failed) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(key);
        }
        String names = sb.toString();
        Patch132Marker.mark("Gate.blocked", "ERROR",
                "pkg=" + packageName + " process=" + processName
                        + " failed=" + names);
        Slog.e(TAG, "Patch132 gate BLOCKED clone start: " + packageName
                + " critical identity hook FAILED: " + names);
        appendDiaryLine("Patch132 GATE BLOCKED " + packageName
                + " process=" + processName
                + " critical identity hook FAILED: " + names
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
        // Give the toast a moment to reach the screen before the
        // process dies. Bind already takes seconds; 1s more on a
        // blocked start only is acceptable.
        try {
            Thread.sleep(1000);
        } catch (Throwable ignored) {
        }
        Process.killProcess(Process.myPid());
        System.exit(0);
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
