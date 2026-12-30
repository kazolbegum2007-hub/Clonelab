package top.niunaijun.blackbox.app;

import android.content.Context;
import android.util.Log;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import top.niunaijun.blackbox.BlackBoxCore;

/**
 * Hook-health recorder for CloneLab Patch 39 (Part 3).
 *
 * Problem it closes: HookAudit only logs CALLS that happened. A hook
 * whose install() threw (or a binder proxy whose injectHook() threw)
 * never logs a call, so a missing hook is invisible in Diagnostics.
 * This recorder stores the INSTALL result of every hook instead —
 * OK / FAILED + reason / SKIPPED + reason — so the Diagnostics
 * "Hook health" block can list every hook even when it never ran.
 *
 * Lifecycle (one clone start = one file):
 * HookManager.init() runs in doAttachBaseContext, BEFORE the process
 * knows its own package (AppConfig is set later, by
 * ProxyContentProvider.initProcess). So record() calls made that
 * early are only BUFFERED in memory. The file is written once a
 * package is known: record() auto-begins from
 * BActivityThread.getUserId()/getAppPackageName() (both are set by
 * the time IOCore.enableRedirect -> NativeCore.enableIO runs in
 * handleBindApplication), and the phase-2 wiring calls
 * begin(userId, packageName) explicitly at the top of
 * handleBindApplication. begin() OVERWRITES the file (never appends)
 * and re-seeds every expected key as SKIPPED "not attempted yet", so
 * a stale file from an older clone start can never survive and two
 * exports are always comparable line by line.
 *
 * Patch 41 fix — begin() with a real package PRESERVES the results
 * buffered during this start (the 50 proxy records from injectAll,
 * which run before the package is known). Before this fix begin()
 * cleared them and re-seeded everything as SKIPPED, so Diagnostics
 * #19 showed all 50 proxy lines "not attempted yet" even though the
 * same run's Hook audit proved the proxies work. The null-package
 * begin (HookManager.init, doAttachBaseContext) still clears the
 * buffer — that is what drops stale results when a process is reused
 * for a new clone start. See beginLocked().
 *
 * File location: the SAME pattern HookAudit uses — the app's own
 * filesDir/diagnostics/ directory, which every process of this app
 * (host Diagnostics process AND every :pN clone process) shares,
 * because they run under the same UID and the same data dir. No new
 * directory is invented. One file per userId:
 * filesDir/diagnostics/hook-health-&lt;userId&gt;.txt. The header records
 * the user, the package and the start timestamp of the clone start
 * that wrote it, so a stale file is recognisable.
 *
 * Order: the file is rewritten WHOLE on every record, in the fixed
 * EXPECTED order below (group order matches the hook audits:
 * Telephony, Wi-Fi/BT/Network, Location/Settings/PM, Framework,
 * System properties/native, Build, MediaDrm, WebView,
 * Camera/Mic/Sensors, Accounts, Xposed). Install order is irrelevant
 * — the file order is always the same. Dynamic keys (one Xposed
 * module line per module, xposed.module.&lt;pkg&gt;) are appended after
 * the static list, sorted by module package name by the writer.
 *
 * Status values: OK = installed, FAILED = install threw or reported
 * failure (reason = exception, truncated — EXCEPT the native
 * NativePropertyHook line, whose full step detail is kept up to
 * NATIVE_REASON_MAX chars, Patch 46), SKIPPED = never attempted
 * (version gate, per-app opt-out, not scoped, or phase-2 wiring not
 * yet installed — the reason always says which).
 *
 * Fail-safe: every public entry point is wrapped in try/catch
 * (Throwable) and fails silently. A missing health file just means
 * Diagnostics shows "no data — no clone started yet". The recorder
 * must never crash a clone start.
 *
 * Never throws. SDK 28 stubs only — no hidden framework APIs.
 */
public final class HookHealth {

    public static final String STATUS_OK = "OK";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_SKIPPED = "SKIPPED";

    /** File name is "hook-health-" + userId + ".txt", next to hook-audit.log. */
    // Patch 137 step 1: one logcat line per process when the
    // health file cannot be written (was fully silent, which
    // hid the Patch 136 sink breakage).
    private static final java.util.concurrent.atomic.AtomicBoolean
            sWriteFailureLogged =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    public static final String FILE_PREFIX = "hook-health-";
    public static final String FILE_SUFFIX = ".txt";

    private static final int REASON_MAX = 120;

    private static final String HEADER_1 =
            "# HookHealth — Patch 39. One line per hook, same order every export.";
    private static final String HEADER_3 =
            "# status: OK = installed, FAILED = install failed (reason), SKIPPED = never attempted (reason)";

    /**
     * Canonical inventory: {group, key, default SKIPPED reason}.
     * Every hook the four audits found MUST appear here, exactly once.
     * Keys are stable identifiers — Diagnostics prints them verbatim.
     * "proxy.*" = a binder-proxy injector (HookManager records its
     * injectHook() REGISTRATION result; there is no separate install()
     * for a proxy, and the reason says so). "native.*" = recorded
     * from BoxCore.cpp enableIO(). "fake.*"/"pine.*"/"build.*" =
     * BActivityThread install sites — phase-2 wiring (see NOT_DONE.md
     * Patch 39) records their real result; until then they stay
     * SKIPPED with the "phase-2 wiring pending" reason below, never
     * silently absent. "xposed.loadXposed" is the static Xposed key;
     * per-module lines are dynamic (recordModule) and are NOT in
     * this table.
     */
    private static final String[][] EXPECTED = {
            // Telephony (Audit A).
            {"Telephony", "proxy.ITelephonyManagerProxy", "not attempted yet"},
            {"Telephony", "proxy.IPhoneSubInfoProxy", "not attempted yet"},
            {"Telephony", "proxy.ISubProxy", "not attempted yet"},
            {"Telephony", "proxy.ITelephonyRegistryProxy", "not attempted yet"},
            {"Telephony", "proxy.IDeviceIdentifiersPolicyProxy", "not attempted yet"},
            // Wi-Fi / Bluetooth / Network (Audit A).
            {"Wi-Fi / Bluetooth / Network", "proxy.IWifiManagerProxy", "not attempted yet"},
            {"Wi-Fi / Bluetooth / Network", "proxy.IWifiScannerProxy", "not attempted yet"},
            {"Wi-Fi / Bluetooth / Network", "proxy.IBluetoothManagerProxy", "not attempted yet"},
            {"Wi-Fi / Bluetooth / Network", "proxy.IBluetoothProxy", "not attempted yet"},
            {"Wi-Fi / Bluetooth / Network", "proxy.IConnectivityManagerProxy", "not attempted yet"},
            {"Wi-Fi / Bluetooth / Network", "proxy.INetworkManagementServiceProxy", "not attempted yet"},
            {"Wi-Fi / Bluetooth / Network", "proxy.IVpnManagerProxy", "not attempted yet"},
            // Location / Settings / PackageManager (Audit B).
            {"Location / Settings / PackageManager", "proxy.ILocationManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IPackageManagerProxy", "not attempted yet"},
            // Patch 73: the common-packages list (per-user list of
            // package names clones report as installed — P53 fakes
            // take precedence, unlisted packages answer null/-1).
            // Recorded by BlackBoxLoader.applyUserProfile at clone
            // start with the list size; OK = the list was populated
            // (stored list, or the built-in default when nothing is
            // stored).
            {"Location / Settings / PackageManager", "fake.CommonPackages", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IActivityManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IActivityTaskManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IActivityClientProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IUserManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IAppOpsManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IAlarmManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IAppWidgetManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IJobServiceProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.ILauncherAppsProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IShortcutManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IPermissionManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.ILocaleManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.ISystemUpdateProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IAutofillManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IDevicePolicyManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IStorageManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IStorageStatsManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.INotificationManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IPowerManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IWindowManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IDisplayManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IClipboardProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IAccessibilityManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IContextHubServiceProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IVibratorServiceProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IPersistentDataBlockServiceProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IMediaSessionManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IMediaRouterServiceProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IGraphicsStatsProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.IFingerprintManagerProxy", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.ContentServiceStub", "not attempted yet"},
            {"Location / Settings / PackageManager", "proxy.RestrictionsManagerStub", "not attempted yet"},
            {"Location / Settings / PackageManager", "fake.fakeStorageManagerStatus", "phase-2 wiring pending (BActivityThread.handleBindApplication)"},
            // Framework (Audit B: app-framework hooks, no binder service).
            {"Framework", "proxy.HCallbackProxy", "not attempted yet"},
            {"Framework", "proxy.AppInstrumentation", "not attempted yet"},
            // System properties / native (Audit B).
            {"System properties / native", "proxy.OsStub", "not attempted yet"},
            {"System properties / native", "native.JniHook.init", "not attempted yet"},
            {"System properties / native", "native.UnixFileSystemHook.init", "not attempted yet"},
            {"System properties / native", "native.VMClassLoaderHook.init", "not attempted yet"},
            {"System properties / native", "native.BinderHook.init", "not attempted yet"},
            {"System properties / native", "native.NativeIOHook.install", "not attempted yet"},
            {"System properties / native", "native.NativeIOHook.trace", "not attempted yet"},
            {"System properties / native", "native.NativeIOHook.ioctl", "not attempted yet"},
            {"System properties / native", "native.NativeIOHook.getifaddrs", "not attempted yet"},
            {"System properties / native", "native.NativeIOHook.netlink", "not attempted yet"},
            {"System properties / native", "native.NativeIOHook.connect", "not attempted yet"},
            {"System properties / native", "native.NativeIOHook.getaddrinfo", "not attempted yet"},
            {"System properties / native", "native.NativeIOHook.statvfs", "not attempted yet"},
            // Patch 76: mkdirat()/mkdir() — the Dart mkdirat that
            // killed Mako's main() (Diagnostics #27: ENOENT on the
            // fake data dir); the wrapper now creates the missing
            // parents of a redirected path and traces every call.
            // lstat64() — libflutter.so imports it but the table had
            // only lstat. Both verdicts are recorded by BoxCore
            // (recordNativeSymbolHealth) at enableIO; the refresh
            // below rewrites the OK reason with live counts.
            {"System properties / native", "native.NativeIOHook.mkdirat", "not attempted yet"},
            {"System properties / native", "native.NativeIOHook.lstat64", "not attempted yet"},
            // Patch 78: fstatat64() — the Dart Directory::Exists
            // re-check inside File.createSync(recursive: true).
            // Verdict recorded by BoxCore (recordNativeSymbolHealth)
            // at enableIO; the refresh below rewrites the OK reason
            // with live counts. The coverage line's fstatat=N is the
            // fstatat+fstatat64 slot sum.
            {"System properties / native", "native.NativeIOHook.fstatat64", "not attempted yet"},
            // Patch 77: mkdir/mkdirat ENTRY tracing — the
            // top-of-wrapper emit (NativeIO.mkdir-entry /
            // NativeIO.mkdirat-entry) that proves the wrapper fired
            // even when the post-call line folds into the mundane
            // bucket; and per-library patch logging — one
            // NativeIO.patchlib LiveTrace line per newly patched
            // (lib, symbol) pair for mkdir/mkdirat/lstat64/
            // fstatat64. Both verdicts are recorded by BoxCore
            // (recordNativeSymbolHealth) at enableIO; the
            // LiveTrace lines themselves are the proof they fire.
            {"System properties / native", "native.NativeIOHook.mkdir-entry", "not attempted yet"},
            {"System properties / native", "native.NativeIOHook.patchlib", "not attempted yet"},
            {"System properties / native", "native.NativePropertyHook.install", "not attempted yet"},
            {"System properties / native", "fake.fakeSystemProperties", "phase-2 wiring pending (BActivityThread.handleBindApplication)"},
            {"System properties / native", "fake.Patch136GetpropExecHook.install", "not attempted yet"},
            {"Other", "fake.Patch136PickerUriHook.install", "not attempted yet"},
            {"System properties / native", "fake.fakeWlanMac", "phase-2 wiring pending (BActivityThread.handleBindApplication)"},
            {"System properties / native", "fake.fakeProcIdentityFiles", "phase-2 wiring pending (BActivityThread.handleBindApplication)"},
            // Patch 71 FIX: the GAID hook — Pine MethodReplacement
            // on AdvertisingIdClient.getAdvertisingIdInfo, returning
            // a stable per-user GAID without calling GMS. Installed
            // for every app (not Mako-only); an app that does not
            // bundle GMS is SKIPPED, not failed.
            {"System properties / native", "fake.GaidHook", "not attempted yet"},
            // Patch 72 FIX: the Firebase Installation ID (FID)
            // hooks — Pine MethodReplacement on
            // FirebaseInstallations.getId() and the legacy
            // FirebaseInstanceId.getId(), each returning a
            // completed Task carrying a stable per-user FID
            // (22-char cdef-prefixed, derived from the profile
            // Android ID) without calling the Firebase SDK.
            // Installed for every app (not Mako-only); an app
            // that does not bundle Firebase is SKIPPED, not failed.
            {"System properties / native", "fake.FirebaseHook", "not attempted yet"},
            {"System properties / native", "fake.FirebaseIidHook", "not attempted yet"},
            // Patch 73: the stored-FID state — whether the FID the
            // Firebase hooks serve came from the stored per-user
            // profile value (regenerable from the profile screen)
            // or from the P72 derivation (no stored value).
            // Recorded by installPatch72FirebaseHook alongside
            // fake.FirebaseHook / fake.FirebaseIidHook; an app
            // with no Firebase stays SKIPPED on this row too,
            // because no FID is actually served to it.
            {"System properties / native", "fake.FirebaseId", "not attempted yet"},
            // Patch 85: the stored-GAID state — whether the GAID the
            // AdvertisingIdClient hook serves came from the stored
            // per-user profile value (regenerable from the profile
            // screen) or from the P71 derivation (no stored value).
            // Recorded by installPatch71GaidHook alongside
            // fake.GaidHook; an app with no GMS stays SKIPPED on
            // this row too, because no GAID is actually served.
            {"System properties / native", "fake.GaidId", "not attempted yet"},
            // Patch 73 (STORAGE): the Java StatFs hole — a Pine
            // afterCall hook on android.system.Os.statvfs (the single
            // method every android.os.StatFs getter reads through)
            // returns the same per-profile fake totals as the native
            // statvfs hook (randomized total 128/256 GiB, base free
            // 35-60% + ±1% per-read jitter, seeded from the profile
            // Android ID), and pushes that profile to the native hook
            // so the two sides agree. Installed for every app (not
            // Mako-only); an Android version without Os.statvfs is
            // SKIPPED, not failed.
            {"System properties / native", "fake.StatFsHook", "not attempted yet"},
            // Patch 72 FIX: data-path hiding — the clone's own
            // data dir contains "com.clonelab.app" and "blackbox"
            // in the path the app sees. Ten Context getters
            // (getDataDir etc.) are rewritten to the real-looking
            // /data/user/0/<pkg>/... path, fifteen java.io.File
            // methods operate on the real path, and three
            // SQLiteDatabase.openDatabase overloads rewrite their
            // String path argument. Each hook records its own row
            // below; all three groups are installed by one call
            // (installPatch72DataPathHooks) at clone start.
            {"Data path", "fake.DataPath.Context.getDataDir", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getFilesDir", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getCacheDir", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getDatabasePath", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getCodeCacheDir", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getNoBackupFilesDir", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getDir", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getExternalFilesDir", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getExternalCacheDir", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getObbDir", "not attempted yet"},
            // Patch 122: remaining storage-path presentation
            // channels (plural external getters, ApplicationInfo
            // copy, package code/resource path, shared-prefs
            // path, PM query records). Same install as above.
            {"Data path", "fake.DataPath.Context.getExternalFilesDirs", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getExternalCacheDirs", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getExternalMediaDirs", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getObbDirs", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getApplicationInfo", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getPackageCodePath", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getPackageResourcePath", "not attempted yet"},
            {"Data path", "fake.DataPath.Context.getSharedPreferencesPath", "not attempted yet"},
            {"Data path", "fake.DataPath.PMApplicationInfo", "not attempted yet"},
            {"Data path", "fake.DataPath.File.exists", "not attempted yet"},
            {"Data path", "fake.DataPath.File.isDirectory", "not attempted yet"},
            {"Data path", "fake.DataPath.File.isFile", "not attempted yet"},
            {"Data path", "fake.DataPath.File.mkdir", "not attempted yet"},
            {"Data path", "fake.DataPath.File.list", "not attempted yet"},
            {"Data path", "fake.DataPath.File.createNewFile", "not attempted yet"},
            {"Data path", "fake.DataPath.File.lastModified", "not attempted yet"},
            {"Data path", "fake.DataPath.File.setReadable", "not attempted yet"},
            {"Data path", "fake.DataPath.File.setWritable", "not attempted yet"},
            {"Data path", "fake.DataPath.File.setExecutable", "not attempted yet"},
            {"Data path", "fake.DataPath.File.setLastModified", "not attempted yet"},
            {"Data path", "fake.DataPath.File.setReadOnly", "not attempted yet"},
            {"Data path", "fake.DataPath.File.getFreeSpace", "not attempted yet"},
            {"Data path", "fake.DataPath.File.getTotalSpace", "not attempted yet"},
            {"Data path", "fake.DataPath.File.getUsableSpace", "not attempted yet"},
            // Patch 80: the File.get*Space profile fakes — the same
            // three methods P72 already hooks for the path swap
            // (fake.DataPath.File.* above) now ALSO carry the P73
            // profile totals in afterCall, in the SAME MethodHook
            // (no second Pine.hook — Pine chaining is unverified).
            // Separate keys on purpose: P72 records OK on its own
            // keys above, and would overwrite a shared key, hiding
            // a P80 install failure.
            {"Data path", "fake.FileSpace.getFreeSpace", "not attempted yet"},
            {"Data path", "fake.FileSpace.getTotalSpace", "not attempted yet"},
            {"Data path", "fake.FileSpace.getUsableSpace", "not attempted yet"},
            {"Data path", "fake.DataPath.SQLiteDatabase.openDatabase", "not attempted yet"},
            // Build (Audit C).
            {"Build", "build.BuildFields.apply", "phase-2 wiring pending (BActivityThread.handleBindApplication)"},
            // MediaDrm (Audit C).
            {"MediaDrm", "fake.fakeWidevineDeviceId", "phase-2 wiring pending (BActivityThread.handleBindApplication)"},
            // WebView (Audit C).
            {"WebView", "pine.WebViewUserAgentHook.install", "phase-2 wiring pending (BActivityThread.handleBindApplication)"},
            // Network (Patch 52): the HTTP method hook lives in
            // ProxyHook.install() (clone process, before the clone's
            // Application is created) — OK = Pine hook installed on
            // the framework HttpURLConnection impl's connect(),
            // SKIPPED = impl class not found on this Android
            // version, FAILED = Pine.hook threw. The selector's own
            // Net.Http line needs no key: the Proxy.Selector audit
            // line already proves select() ran for a real request.
            {"Network", "net.HttpURLConnection.connect", "not attempted yet"},
            // Network (Patch 55, measurement only): Toast timing,
            // Socket/SocketChannel connect, ConnectivityManager
            // queries and callback registrations — all log-only
            // diagnostics for the Machat "Network not stable" toast.
            // Per-method keys: a method absent on this API level is
            // SKIPPED, a Pine.hook throw is FAILED.
            {"Network", "net.Patch55Diagnostics", "not attempted yet"},
            {"Network", "net.Toast.show", "not attempted yet"},
            {"Network", "net.Toast.makeText", "not attempted yet"},
            {"Network", "net.Toast.setText", "not attempted yet"},
            {"Network", "net.Socket.connect", "not attempted yet"},
            {"Network", "net.SocketChannel.connect", "not attempted yet"},
            {"Network", "net.ConnectivityManager.getActiveNetwork", "not attempted yet"},
            {"Network", "net.ConnectivityManager.getNetworkCapabilities", "not attempted yet"},
            {"Network", "net.ConnectivityManager.getActiveNetworkInfo", "not attempted yet"},
            {"Network", "net.ConnectivityManager.getNetworkInfo", "not attempted yet"},
            {"Network", "net.ConnectivityManager.callbacks", "not attempted yet"},
            // Network (Patch 55, measurement only): Java DNS
            // logging — Pine hooks on the static
            // InetAddress.getByName / getAllByName (afterCall only,
            // log-only, hostname + resolved IP). One key per
            // method; a Pine.hook throw is FAILED for that method
            // only, the other still installs.
            {"Network", "net.Dns.getByName", "not attempted yet"},
            {"Network", "net.Dns.getAllByName", "not attempted yet"},
            // Camera / Mic / Sensors (Audit D).
            {"Camera / Mic / Sensors", "pine.CameraCharacteristicsHook.install", "phase-2 wiring pending (BActivityThread.handleBindApplication)"},
            {"Camera / Mic / Sensors", "pine.MicrophoneCharacteristicsHook.install", "phase-2 wiring pending (BActivityThread.handleBindApplication)"},
            {"Camera / Mic / Sensors", "pine.SensorHook.install", "phase-2 wiring pending (BActivityThread.handleBindApplication)"},
            // Accounts (Audit D).
            {"Accounts", "proxy.IAccountManagerProxy", "not attempted yet"},
            // Xposed (Audit D). Per-module lines are dynamic, see recordModule.
            {"Xposed", "xposed.loadXposed", "phase-2 wiring pending (BActivityThread.loadXposed)"},
            // Mako gate (Patch 61, measurement only): the Dart
            // login-gate watcher for the Machat "Network not stable"
            // toast. "mako.Gate.install" is recorded by the Java
            // side (watcher started / skipped-not-Mako / failed);
            // "mako.Gate.libapp" and "mako.Gate.hooks" are recorded
            // from native (libapp.so found + build check, and the
            // 31 delayed intercepts installed). Mako-only — every
            // other package stays SKIPPED on all three keys.
            // Patch 77: the 11 startup markers (main() awaits +
            // splash build + GetStorage._fileDb — 10 in Patch 77, 1
            // more in Patch 78: GSTOR-OPEN-DONE) install IMMEDIATELY
            // after libapp verification — "mako.Gate.startup" is
            // their install verdict (11/11), and each marker
            // records its own row once when it first fires (OK +
            // address); a marker that never fires stays "not
            // attempted yet", which is itself the diagnosis (stall
            // before it — read it together with the install line's
            // timestamp, see the LiveTrace header).
            // Patch 78: GSTOR-EXISTS-YES / GSTOR-EXISTS-NO were
            // INVERTED (0x6a4558 is existsSync==FALSE, the create
            // path; 0x6a4578 is the _getFile return site) — renamed
            // GSTOR-CREATE-PATH / GSTOR-CREATE-RET; GSTOR-OPEN-DONE
            // (0x6a5658, File.open completed) is new.
            {"Mako gate", "mako.Gate.install", "not attempted yet"},
            {"Mako gate", "mako.Gate.libapp", "not attempted yet"},
            {"Mako gate", "mako.Gate.hooks", "not attempted yet"},
            {"Mako gate", "mako.Gate.startup", "not attempted yet"},
            {"Mako gate", "mako.Gate.MAIN-ENTRY", "not attempted yet"},
            {"Mako gate", "mako.Gate.MAIN-AFTER-ORIENT", "not attempted yet"},
            {"Mako gate", "mako.Gate.MAIN-AFTER-UIMODE", "not attempted yet"},
            {"Mako gate", "mako.Gate.MAIN-AFTER-CRYPTO", "not attempted yet"},
            {"Mako gate", "mako.Gate.MAIN-AFTER-MKSTORE", "not attempted yet"},
            {"Mako gate", "mako.Gate.MAIN-RUNAPP", "not attempted yet"},
            // Patch 134: critical gate keys that previously had
            // no seeded row, so "never attempted" was invisible
            // to the gate. Seeded SKIPPED; a real install record
            // overwrites them.
            {"Other", "fake.IOCore.enableRedirect", "not attempted yet"},
            {"Other", "fake.Patch126IdentityHook.install", "not attempted yet"},
            {"Other", "fake.ScreenMetrics", "not attempted yet"},
            // Patch 136 step 8: SystemFeatures joined the gate's
            // strict critical list; seed its row so a never-
            // attempted install is visible instead of absent.
            {"Other", "fake.SystemFeatures", "not attempted yet"},
            // Patch 136 step 14: Java GLES glGetString GPU
            // strings (neutral renderer/vendor, version level
            // preserved). Seeded so never-attempted is visible;
            // install() records its own per-hook lines.
            {"Other", "fake.Patch136GpuRendererHook.install", "not attempted yet"},
            {"Mako gate", "mako.Gate.SPLASH-BUILD", "not attempted yet"},
            {"Mako gate", "mako.Gate.GSTOR-DIR-OK", "not attempted yet"},
            {"Mako gate", "mako.Gate.GSTOR-CREATE-PATH", "not attempted yet"},
            {"Mako gate", "mako.Gate.GSTOR-CREATE-RET", "not attempted yet"},
            {"Mako gate", "mako.Gate.GSTOR-OPEN-DONE", "not attempted yet"},
    };

    /** Group for one dynamic Xposed module line. */
    private static final String XPOSED_GROUP = "Xposed";

    private static final class Entry {
        final String group;
        final String status;
        final String reason;

        Entry(String group, String status, String reason) {
            this.group = group;
            this.status = status;
            this.reason = reason;
        }
    }

    /** Group per static key, for records that arrive before begin(). */
    private static final Map<String, String> GROUP_BY_KEY = new LinkedHashMap<String, String>();

    static {
        for (String[] row : EXPECTED) {
            GROUP_BY_KEY.put(row[1], row[0]);
        }
    }

    private static final Object sLock = new Object();
    private static final LinkedHashMap<String, Entry> sResults = new LinkedHashMap<String, Entry>();
    private static boolean sBegun = false;
    /** Patch 132: renderer/infra process suppression. */
    private static volatile boolean sSuppressed = false;

    public static void suppressForThisProcess() { sSuppressed = true; }
    public static boolean isSuppressed() { return sSuppressed; }

    /** Patch 132: snapshot of FAILED keys for the launch gate. */
    public static List<String> failedKeys() {
        List<String> out = new ArrayList<String>();
        try {
            synchronized (sLock) {
                for (Map.Entry<String, Entry> e : sResults.entrySet()) {
                    if (STATUS_FAILED.equals(e.getValue().status)) out.add(e.getKey());
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }
    /** Patch 134: snapshot key -> "STATUS\treason" for the
     *  launch gate, so a critical SKIPPED (or a critical key
     *  missing entirely = never attempted) can block, while an
     *  explicit SDK N/A reason does not. */
    public static java.util.Map<String, String> statusSnapshot() {
        java.util.Map<String, String> out =
                new java.util.LinkedHashMap<String, String>();
        try {
            synchronized (sLock) {
                for (Map.Entry<String, Entry> e : sResults.entrySet()) {
                    out.put(e.getKey(), e.getValue().status + "\t"
                            + (e.getValue().reason == null ? "" : e.getValue().reason));
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }
    private static int sUserId = -1;
    private static String sPackageName = null;
    private static String sStartedAt = null;

    /** Key whose FAILED reason is enriched from NativeCore (Patch 41). */
    private static final String NATIVE_PROPERTY_HOOK_KEY = "native.NativePropertyHook.install";
    /** Patch 50: keys whose OK reason is refreshed live from
     * NativeCore.getNativeIOHookCoverageStatus(String) on every
     * write — the install-time "N slots patched at install" string
     * BoxCore recorded is a snapshot, and Diagnostics #25 proved a
     * snapshot cannot answer whether the hook later landed in a
     * dlopen-loaded lib (ioctl: 0 at install, 0 lines in the export).
     * The refresh only rewrites OK entries; a FAILED (real never
     * resolved) or SKIPPED (hook disabled / wrong arch) entry keeps
     * its own reason — a live count must never overwrite a failure. */
    private static final String NATIVE_IO_HOOK_INSTALL_KEY = "native.NativeIOHook.install";
    private static final String NATIVE_IO_HOOK_IOCTL_KEY = "native.NativeIOHook.ioctl";
    private static final String NATIVE_IO_HOOK_GETIFADDRS_KEY = "native.NativeIOHook.getifaddrs";
    /** Patch 51: netlink family — live per-symbol line is sendmsg's
     * (the representative symbol); the aggregate install key carries
     * the four-symbol netlink=N sum. Same refresh rules as ioctl. */
    private static final String NATIVE_IO_HOOK_NETLINK_KEY = "native.NativeIOHook.netlink";
    /** Patch 52: connect() family — live per-symbol line is
     * connect's own (the coverage line's conn=N is the same
     * count). Same refresh rules as ioctl. */
    private static final String NATIVE_IO_HOOK_CONNECT_KEY = "native.NativeIOHook.connect";
    /** Patch 55: getaddrinfo() family — live per-symbol line is
     * getaddrinfo's own (the coverage line's dns=N is the same
     * count). Same refresh rules as ioctl. */
    private static final String NATIVE_IO_HOOK_GETADDRINFO_KEY = "native.NativeIOHook.getaddrinfo";
    /** Patch 76: mkdirat() family — live per-symbol line is
     * mkdirat's own (the coverage line's mkdir=N is the
     * mkdir+mkdirat slot sum). Same refresh rules as ioctl. */
    private static final String NATIVE_IO_HOOK_MKDIRAT_KEY = "native.NativeIOHook.mkdirat";
    /** Patch 76: lstat64() — live per-symbol line is lstat64's own.
     * Same refresh rules as ioctl. */
    private static final String NATIVE_IO_HOOK_LSTAT64_KEY = "native.NativeIOHook.lstat64";
    /** Patch 78: fstatat64() — live per-symbol line is fstatat64's
     * own (the coverage line's fstatat=N is the fstatat+fstatat64
     * slot sum). Same refresh rules as ioctl. */
    private static final String NATIVE_IO_HOOK_FSTATAT64_KEY = "native.NativeIOHook.fstatat64";
    /**
     * Longer cap for the native step detail — its steps must survive on one line.
     * Patch 46: 300 -> 600. The Patch 46 detail string (errmsg + errno +
     * failing step + api/linker_syms/nothing_so probes) is ~350 chars;
     * at 300 the tail (installed=/mandatory_ok=) was cut off, which is
     * exactly the verdict the reader needs. 600 leaves headroom for a
     * longer errmsg without touching the 120 cap every other reason gets.
     */
    private static final int NATIVE_REASON_MAX = 600;

    /** Reflection handle for NativeCore.getNativePropertyHookStatus() (Worker B, Patch 41). */
    private static volatile Method sNativeStatusMethod = null;
    private static volatile boolean sNativeStatusLookedUp = false;

    /** Reflection handle for NativeCore.getNativeIOHookCoverageStatus(String) (Patch 50). */
    private static volatile Method sNativeIOCoverageMethod = null;
    private static volatile boolean sNativeIOCoverageLookedUp = false;

    private HookHealth() {
    }

    /**
     * Start of a clone start: overwrite the per-user file, re-seed
     * every expected key as SKIPPED, then write the header. Call with
     * the real userId + packageName (top of
     * BActivityThread.handleBindApplication, phase-2 wiring). Calling
     * it again for the same process (a second clone start reusing the
     * process) resets the file — a stale file can never survive.
     * A null packageName means "too early to know" (HookManager.init
     * in doAttachBaseContext): seed in memory only, write nothing.
     * Patch 41: a real packageName PRESERVES results buffered during
     * this start (beginLocked(..., true)) — the proxy records from
     * injectAll, which run before the package is known. A null
     * packageName still clears the buffer, so stale results from a
     * reused process are dropped at the next start's init.
     */
    public static void begin(int userId, String packageName) {
        // Patch 132: suppressed (renderer) still seeds in memory
        // so the launch gate can read FAILED keys; only the file
        // write is suppressed, never the recording itself.
        if (sSuppressed) {
            try {
                synchronized (sLock) {
                    beginLocked(userId, null, true);
                }
            } catch (Throwable ignored) {
            }
            return;
        }
        try {
            synchronized (sLock) {
                beginLocked(userId, packageName, packageName != null);
            }
        } catch (Throwable ignored) {
            // Never throw out of the health path.
        }
    }

    /** One install result. Never throws. Writes the file through when begun. */
    public static void record(String key, String status, String reason) {
        if (sSuppressed) {
            try {
                synchronized (sLock) {
                    putLocked(key, status, reason);
                }
            } catch (Throwable ignored) {
            }
            return;
        }
        try {
            if (key == null || status == null) {
                return;
            }
            synchronized (sLock) {
                if (!sBegun) {
                    // Too early for a file (no package known yet)?
                    // Buffer the result and try to begin from the
                    // process statics — by the time the native
                    // enableIO records arrive in handleBindApplication,
                    // AppConfig is set and both are known.
                    if (!tryAutoBeginLocked()) {
                        putLocked(key, status, reason);
                        return;
                    }
                }
                putLocked(key, status, reason);
                writeLocked();
            }
        } catch (Throwable ignored) {
            // Never throw out of the health path.
        }
    }

    /** Convenience: install returned normally. */
    public static void recordOk(String key, String reason) {
        record(key, STATUS_OK, reason);
    }

    /** Convenience: install was never attempted (version gate, opt-out, not scoped). */
    public static void recordSkipped(String key, String reason) {
        record(key, STATUS_SKIPPED, reason);
    }

    /** Convenience: install threw — reason is "ClassName: message", truncated. */
    public static void recordFailed(String key, Throwable e) {
        String reason;
        try {
            if (e == null) {
                reason = "unknown failure";
            } else {
                String message = e.getMessage();
                reason = e.getClass().getSimpleName()
                        + (message == null || message.length() == 0 ? "" : ": " + message);
            }
        } catch (Throwable ignored) {
            reason = "unknown failure";
        }
        record(key, STATUS_FAILED, reason);
    }

    /**
     * One Xposed module load/skip result, from BActivityThread
     * loadXposed (phase-2 wiring). Dynamic key
     * "xposed.module.&lt;modulePackage&gt;", listed after the static
     * Xposed key, sorted by module package name by the writer.
     * Status is OK (loaded), SKIPPED (not scoped / disabled), or
     * FAILED (load threw + reason).
     */
    public static void recordModule(String modulePackage, String status, String reason) {
        try {
            if (modulePackage == null || status == null) {
                return;
            }
            record("xposed.module." + modulePackage, status, reason);
        } catch (Throwable ignored) {
            // Never throw out of the health path.
        }
    }

    /** File Diagnostics reads: filesDir/diagnostics/hook-health-&lt;userId&gt;.txt. */
    public static File healthFile(Context ctx, int userId) {
        try {
            if (ctx == null) {
                return null;
            }
            return new File(new File(ctx.getFilesDir(), "diagnostics"),
                    FILE_PREFIX + userId + FILE_SUFFIX);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Same, from the BlackBox context (clone processes). */
    public static File healthFile(int userId) {
        try {
            return healthFile(BlackBoxCore.getContext(), userId);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Patch 137 step 6: per-process health file. The per-user
     * file meant a secondary guest process (:push) starting
     * after the main process overwrote the main process's
     * evidence. Writers now use
     * hook-health-&lt;userId&gt;-&lt;process&gt;.txt; Diagnostics
     * reads every hook-health-&lt;userId&gt;*.txt (legacy file
     * included). Process name is sanitised to [A-Za-z0-9._-].
     */
    public static File healthFileForThisProcess(int userId) {
        try {
            Context ctx = BlackBoxCore.getContext();
            if (ctx == null) {
                return null;
            }
            String process = null;
            try {
                process = BActivityThread.getAppProcessName();
            } catch (Throwable ignored) {
            }
            if (process == null || process.isEmpty()) {
                process = "unknown";
            }
            StringBuilder safe = new StringBuilder();
            for (int i = 0; i < process.length(); i++) {
                char c = process.charAt(i);
                boolean ok = (c >= 'a' && c <= 'z')
                        || (c >= 'A' && c <= 'Z')
                        || (c >= '0' && c <= '9')
                        || c == '.' || c == '_' || c == '-';
                safe.append(ok ? c : '_');
            }
            return new File(new File(ctx.getFilesDir(), "diagnostics"),
                    FILE_PREFIX + userId + "-" + safe.toString()
                            + FILE_SUFFIX);
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Internals — caller holds sLock, never throws out.
    // ------------------------------------------------------------------

    private static void beginLocked(int userId, String packageName, boolean preserveBuffered) {
        Map<String, Entry> buffered = null;
        if (preserveBuffered && !sResults.isEmpty()) {
            buffered = new LinkedHashMap<String, Entry>(sResults);
        }
        sResults.clear();
        seedLocked();
        if (buffered != null) {
            for (Map.Entry<String, Entry> e : buffered.entrySet()) {
                // Only real results overlay the seed — a buffered
                // SKIPPED seed from an earlier begin() must not win
                // over the fresh seed (same value either way).
                sResults.put(e.getKey(), e.getValue());
            }
        }
        sUserId = userId;
        sPackageName = packageName;
        if (packageName == null) {
            // Too early: keep buffering, write nothing yet.
            sBegun = false;
            sStartedAt = null;
            return;
        }
        sBegun = true;
        sStartedAt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
        writeLocked();
    }

    /** Seed every expected key as SKIPPED, in canonical order. */
    private static void seedLocked() {
        for (String[] row : EXPECTED) {
            sResults.put(row[1], new Entry(row[0], STATUS_SKIPPED, row[2]));
        }
    }

    /**
     * Begin from the process statics when a first record arrives.
     * Returns true when a file is now being written. AppConfig is
     * null in doAttachBaseContext (HookManager.init time), so this
     * only succeeds once initProcess has run — i.e. from the native
     * enableIO records in handleBindApplication onwards.
     */
    private static boolean tryAutoBeginLocked() {
        try {
            String pkg = BActivityThread.getAppPackageName();
            if (pkg == null) {
                return false;
            }
            beginLocked(BActivityThread.getUserId(), pkg, true);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void putLocked(String key, String status, String reason) {
        String group = GROUP_BY_KEY.get(key);
        if (group == null) {
            // Dynamic key (xposed.module.*) or unknown — group by prefix.
            if (key.startsWith("xposed.module.")) {
                group = XPOSED_GROUP;
            } else {
                group = "Other";
            }
        }
        // Patch 46: the native key keeps its full step detail (up to
        // NATIVE_REASON_MAX) even before the write-time refresh below
        // replaces it — the default 120 cap would cut the detail to
        // "shadowhook_init=12 sh_msg=..." and lose the verdict, and
        // the UI short view reads the same stored reason. Every other
        // key keeps the 120 cap.
        // Patch 50: the three NativeIOHook keys get the same 600 cap —
        // the live coverage line ("real resolved; ioctl slots patched:
        // 5 total (install-time: 0), libs scanned: 47, ...") is ~150
        // chars and the 120 cap would cut it mid-sentence, hiding
        // exactly the rescans/skipped totals the reader needs.
        int cap = (NATIVE_PROPERTY_HOOK_KEY.equals(key)
                || NATIVE_IO_HOOK_INSTALL_KEY.equals(key)
                || NATIVE_IO_HOOK_IOCTL_KEY.equals(key)
                || NATIVE_IO_HOOK_GETIFADDRS_KEY.equals(key)
                || NATIVE_IO_HOOK_NETLINK_KEY.equals(key)
                || NATIVE_IO_HOOK_CONNECT_KEY.equals(key))
                ? NATIVE_REASON_MAX : REASON_MAX;
        sResults.put(key, new Entry(group, status, sanitize(reason, cap)));
    }

    /** Rewrite the whole file in canonical order. Caller holds sLock. */
    private static void writeLocked() {
        // Patch 41: enrich the native FAILED reason (if any) before
        // writing, so the step detail lands in the file itself.
        refreshNativePropertyHookLocked();
        // Patch 50: refresh the live NativeIOHook coverage totals
        // (install-time snapshot -> current cumulative counts).
        refreshNativeIOHookLocked();
        File file = null;
        try {
            file = healthFileForThisProcess(sUserId);
        } catch (Throwable ignored) {
            return;
        }
        if (file == null) {
            return;
        }
        try {
            File dir = file.getParentFile();
            if (dir != null && !dir.exists()) {
                dir.mkdirs();
            }
            String processName = "?";
            try {
                String name = BActivityThread.getAppProcessName();
                if (name != null) {
                    processName = name;
                }
            } catch (Throwable ignored) {
                // Keep "?".
            }
            BufferedWriter writer = null;
            try {
                writer = new BufferedWriter(new FileWriter(file, false));
                writer.write(HEADER_1);
                writer.newLine();
                writer.write("# user=" + sUserId + " pkg=" + sPackageName
                        + " started=" + sStartedAt + " process=" + processName);
                writer.newLine();
                writer.write(HEADER_3);
                writer.newLine();
                writer.write("# Format: <group> | <hook> | <status> | <reason>."
                        + " A proxy line records its injectHook() REGISTRATION result —"
                        + " a proxy has no separate install().");
                writer.newLine();
                // Static keys first, in EXPECTED order; dynamic keys
                // (xposed.module.*) after them, sorted by key.
                for (String[] row : EXPECTED) {
                    Entry e = sResults.get(row[1]);
                    if (e != null) {
                        writeEntry(writer, e, row[1]);
                    }
                }
                java.util.List<String> dynamic = new java.util.ArrayList<String>();
                for (String key : sResults.keySet()) {
                    if (!GROUP_BY_KEY.containsKey(key)) {
                        dynamic.add(key);
                    }
                }
                java.util.Collections.sort(dynamic);
                for (String key : dynamic) {
                    writeEntry(writer, sResults.get(key), key);
                }
            } finally {
                if (writer != null) {
                    try {
                        writer.close();
                    } catch (Throwable ignored) {
                        // Skip silently.
                    }
                }
            }
        } catch (Throwable ignored) {
            // Patch 137 step 1: never silent again -- one
            // logcat line per process, no flood.
            if (sWriteFailureLogged.compareAndSet(false, true)) {
                Log.w("HookHealth", "Patch137 health file write"
                        + " failed: "
                        + ignored.getClass().getSimpleName());
            }
        }
    }

    private static void writeEntry(BufferedWriter writer, Entry e, String key) throws java.io.IOException {
        writer.write(e.group + " | " + key + " | " + e.status + " | " + e.reason);
        writer.newLine();
    }

    /**
     * Patch 41: enrich the native.NativePropertyHook.install FAILED
     * reason with Worker B's step detail
     * (NativeCore.getNativePropertyHookStatus(), added in parallel —
     * looked up by reflection so this file still compiles when the
     * method is absent). Only the FAILED line is touched: the status
     * itself stays whatever BoxCore.cpp recorded (the isInstalled()
     * aggregate); the reason just stops saying "see logcat" and names
     * the step + error code instead. No-op when the method is absent
     * or returns nothing usable — the old reason survives. Caller
     * holds sLock; never throws.
     * Patch 46: the cap is NATIVE_REASON_MAX (600) and putLocked()
     * already stores the full detail for this key, so the refresh is
     * now a second source for the same string rather than the only
     * place the full reason survives — if the JNI method is absent,
     * the BoxCore-recorded reason (also capped at 600) still lands
     * whole in the file.
     */
    private static void refreshNativePropertyHookLocked() {
        try {
            Entry e = sResults.get(NATIVE_PROPERTY_HOOK_KEY);
            if (e == null || !STATUS_FAILED.equals(e.status)) {
                return;
            }
            if (!sNativeStatusLookedUp) {
                sNativeStatusLookedUp = true;
                try {
                    Class<?> clazz = Class.forName("top.niunaijun.blackbox.core.NativeCore");
                    sNativeStatusMethod = clazz.getMethod("getNativePropertyHookStatus");
                } catch (Throwable ignored) {
                    sNativeStatusMethod = null;
                }
            }
            if (sNativeStatusMethod == null) {
                return;
            }
            Object detail = sNativeStatusMethod.invoke(null);
            if (!(detail instanceof String)) {
                return;
            }
            String s = (String) detail;
            if (s == null || s.length() == 0) {
                return;
            }
            sResults.put(NATIVE_PROPERTY_HOOK_KEY,
                    new Entry(e.group, e.status, sanitize(s, NATIVE_REASON_MAX)));
        } catch (Throwable ignored) {
            // Never throw out of the health path.
        }
    }

    /**
     * Patch 50: refresh the NativeIOHook OK reasons with the
     * LIVE cumulative coverage
     * (NativeCore.getNativeIOHookCoverageStatus(symbol), looked up by
     * reflection so this file still compiles when the method is
     * absent). Only OK entries are touched: a FAILED entry means the
     * real never resolved (the hook never landed — the live read
     * would only say NOT_RESOLVED), and a SKIPPED entry means the
     * hook was disabled or the arch has no GOT patcher (the live
     * read would say NOT_ATTEMPTED). A "NOT_ATTEMPTED" /
     * "NOT_RESOLVED" / empty answer never overwrites the recorded
     * install-time reason — counts are never fabricated. The install
     * key gets the aggregate line (null symbol); ioctl/getifaddrs
     * get their per-symbol line. No-op when the method is absent.
     * Caller holds sLock; never throws.
     */
    private static void refreshNativeIOHookLocked() {
        try {
            if (!sNativeIOCoverageLookedUp) {
                sNativeIOCoverageLookedUp = true;
                try {
                    Class<?> clazz = Class.forName("top.niunaijun.blackbox.core.NativeCore");
                    sNativeIOCoverageMethod = clazz.getMethod(
                            "getNativeIOHookCoverageStatus", String.class);
                } catch (Throwable ignored) {
                    sNativeIOCoverageMethod = null;
                }
            }
            if (sNativeIOCoverageMethod == null) {
                return;
            }
            refreshNativeIOHookKeyLocked(NATIVE_IO_HOOK_INSTALL_KEY, null);
            refreshNativeIOHookKeyLocked(NATIVE_IO_HOOK_IOCTL_KEY, "ioctl");
            refreshNativeIOHookKeyLocked(NATIVE_IO_HOOK_GETIFADDRS_KEY, "getifaddrs");
            refreshNativeIOHookKeyLocked(NATIVE_IO_HOOK_NETLINK_KEY, "sendmsg");
            refreshNativeIOHookKeyLocked(NATIVE_IO_HOOK_CONNECT_KEY, "connect");
            refreshNativeIOHookKeyLocked(NATIVE_IO_HOOK_GETADDRINFO_KEY, "getaddrinfo");
            refreshNativeIOHookKeyLocked(NATIVE_IO_HOOK_MKDIRAT_KEY, "mkdirat");
            refreshNativeIOHookKeyLocked(NATIVE_IO_HOOK_LSTAT64_KEY, "lstat64");
            refreshNativeIOHookKeyLocked(NATIVE_IO_HOOK_FSTATAT64_KEY, "fstatat64");
        } catch (Throwable ignored) {
            // Never throw out of the health path.
        }
    }

    private static void refreshNativeIOHookKeyLocked(String key, String symbol) {
        try {
            Entry e = sResults.get(key);
            if (e == null || !STATUS_OK.equals(e.status)) {
                return;
            }
            Object detail = sNativeIOCoverageMethod.invoke(null, symbol);
            if (!(detail instanceof String)) {
                return;
            }
            String s = (String) detail;
            if (s == null || s.length() == 0
                    || "NOT_ATTEMPTED".equals(s) || "NOT_RESOLVED".equals(s)) {
                return;
            }
            sResults.put(key, new Entry(e.group, e.status, sanitize(s, NATIVE_REASON_MAX)));
        } catch (Throwable ignored) {
            // Never throw out of the health path.
        }
    }

    /** Single line, truncated — a reason must never break the line format. */
    private static String sanitize(String reason) {
        return sanitize(reason, REASON_MAX);
    }

    /** Same as sanitize(String), with an explicit cap. */
    private static String sanitize(String reason, int max) {
        try {
            if (reason == null || reason.length() == 0) {
                return "(no reason)";
            }
            String clean = reason.replace('\r', ' ').replace('\n', ' ');
            if (clean.length() > max) {
                clean = clean.substring(0, max) + "...";
            }
            return clean;
        } catch (Throwable ignored) {
            return "(no reason)";
        }
    }
}
