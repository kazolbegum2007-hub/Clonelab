package top.niunaijun.blackbox.utils;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import dalvik.system.BaseDexClassLoader;
import dalvik.system.DexClassLoader;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.env.AppSystemEnv;

/**
 * Patch 103 (P103-1): Trichrome dex injection for WebView renderer processes.
 *
 * <p>INVESTIGATION (Diagnostics #26, established by the coordinator — do not
 * re-investigate): in the SAME run, Service0's class LOADS in the renderer
 * stub process (ChildProcessService created in :p1 PIDs 11335 and 15290)
 * while Service8/9's classes do NOT (ClassNotFoundException in :p3 PID
 * 15365 and :p4 PID 12633, DexPathList = WebView base.apk ONLY).</p>
 *
 * <p>{@code BActivityThread.createService} loads the class via
 * {@code BRLoadedApk.get(mBoundApplication.info).getClassLoader()} — the
 * SAME classloader for a real parsed entry and a synthetic Patch 102 entry.
 * So the parsed-vs-synthetic ServiceInfo distinction is IRRELEVANT to
 * instantiation; copying the parsed entry's structure cannot fix a missing
 * dex path.</p>
 *
 * <p>The chromium service classes live in the Trichrome library APK — a
 * SEPARATE package on the device ({@code com.google.android.trichrome_library}
 * plus .beta/.dev/.canary variants), NOT in WebView base.apk and NOT a split
 * of it. The #26 CNFE DexPathList (base.apk only) proves the stub
 * classloader lacks it. {@code fixJar()} overwriting sharedLibraryFiles is
 * NOT the cause (the renderer loader is built from the real host record via
 * the IPackageManagerProxy WebView exemption, and the framework still does
 * not put Trichrome on the path) — fixJar is deliberately untouched.</p>
 *
 * <p>FIX (option b): put the Trichrome library APK's dex onto the renderer
 * stub process's classloader, in front of the app dex — same proven
 * HotfixManager.inject pattern (temp DexClassLoader, take its DexPathList
 * dexElements, merge them IN FRONT of the app loader's dexElements via
 * reflection on BaseDexClassLoader.pathList.dexElements).</p>
 *
 * <p>NATIVE LIBS: deliberately NOT touched. Evidence shows the native lib
 * already loads in the :p1 success case ({@code cr_LibraryLoader:
 * Successfully loaded native library}), so the native side is handled by
 * Chromium's own loader logic; only the dex path is missing.</p>
 *
 * <p>Fail-open by contract: ANY failure (no Trichrome found, odex failure,
 * reflection failure) logs a warning and the bind proceeds exactly as
 * before (CNFE as before, no regression). One-shot per process.</p>
 */
public final class WebViewTrichromeDex {
    private static final String TAG = "WebViewTrichromeDex";

    /** Trichrome library package names, tried in this order. */
    private static final String[] TRICHROME_PACKAGES = new String[]{
            "com.google.android.trichrome_library",
            "com.google.android.trichrome_library.beta",
            "com.google.android.trichrome_library.dev",
            "com.google.android.trichrome_library.canary",
    };

    /** One-shot per process; handleBindApplication runs once per process anyway. */
    private static volatile boolean sInjected = false;

    private WebViewTrichromeDex() {
    }

    /**
     * If {@code packageName} is a WebView package, inject the Trichrome
     * library APK's dex in front of {@code appClassLoader}'s dexElements.
     * Must be called after the package context (and its LoadedApk
     * classloader) exists and before makeApplication runs any app code.
     * Never throws.
     */
    public static void inject(ClassLoader appClassLoader, String packageName) {
        if (sInjected) {
            return;
        }
        if (!(appClassLoader instanceof BaseDexClassLoader)) {
            return;
        }
        if (!AppSystemEnv.isWebViewPackage(packageName)) {
            return;
        }
        // Patch 103 re-audit (minor 1 + note 2): the guard is set only
        // AFTER the gates pass, so a non-WebView first call can never
        // disable a later WebView injection in the same process.
        sInjected = true;
        try {
            List<String> candidates = resolveTrichromeApks(packageName);
            if (candidates.isEmpty()) {
                Slog.w(TAG, "Patch103: no Trichrome library APK found for " + packageName
                        + " — renderer services above index 0 will keep CNFE as before");
                return;
            }
            File odexDir = new File(BlackBoxCore.getContext().getFilesDir(), "webview-trichrome-odex");
            FileUtils.mkdirs(odexDir.getAbsolutePath());
            // Patch 103 re-audit (minor 1): per-candidate try/catch —
            // one failing candidate (e.g. an odex write failure) must
            // not skip the remaining candidates (WebView splits).
            for (String apkPath : candidates) {
                try {
                    injectOneApk(appClassLoader, packageName, apkPath, odexDir);
                } catch (Throwable t) {
                    Slog.w(TAG, "Patch103: trichrome dex inject failed for candidate " + apkPath
                            + " — trying the next candidate", t);
                }
            }
        } catch (Throwable t) {
            Slog.w(TAG, "Patch103 trichrome dex inject failed for " + packageName, t);
        }
    }

    /**
     * Resolve the Trichrome APK path(s) at runtime via the HOST
     * PackageManager: first existing sourceDir among the Trichrome
     * variants (in order), then — as a secondary source — any existing
     * splitSourceDirs of the WebView package itself.
     */
    private static List<String> resolveTrichromeApks(String webviewPackage) {
        List<String> apks = new ArrayList<>();
        PackageManager pm = BlackBoxCore.getPackageManager();
        for (String trichromePkg : TRICHROME_PACKAGES) {
            try {
                ApplicationInfo info = pm.getApplicationInfo(trichromePkg, 0);
                if (info != null && info.sourceDir != null && new File(info.sourceDir).isFile()) {
                    apks.add(info.sourceDir);
                    break;
                }
            } catch (PackageManager.NameNotFoundException ignored) {
                // Variant not installed on this device — try the next one.
            }
        }
        // Secondary source: the WebView package's own host splits (on some
        // devices the Trichrome library ships as a split of the provider).
        try {
            ApplicationInfo webviewInfo = pm.getApplicationInfo(webviewPackage, 0);
            if (webviewInfo != null && webviewInfo.splitSourceDirs != null) {
                for (String split : webviewInfo.splitSourceDirs) {
                    if (split != null && new File(split).isFile() && !apks.contains(split)) {
                        apks.add(split);
                    }
                }
            }
        } catch (PackageManager.NameNotFoundException ignored) {
            // WebView package not visible to the host PM — primary source already tried.
        }
        return apks;
    }

    private static void injectOneApk(ClassLoader appClassLoader, String packageName,
                                     String apkPath, File odexDir) throws Throwable {
        File apk = new File(apkPath);
        // Parent loader = the app classloader (same as HotfixManager):
        // classes the Trichrome dex cannot resolve fall back to the app dex.
        // Library path = the APK's own dir, same convention as HotfixManager
        // (only the temp loader sees it; the app loader's native library
        // dirs are NOT changed — see the class header).
        DexClassLoader trichromeLoader = new DexClassLoader(apkPath,
                odexDir.getAbsolutePath(), apk.getParent(), appClassLoader);
        Object trichromeElements = getFieldValue(getFieldValue(trichromeLoader, "pathList"), "dexElements");
        int trichromeCount = trichromeElements == null ? 0 : Array.getLength(trichromeElements);
        if (trichromeCount == 0) {
            Slog.w(TAG, "Patch103: no dex in " + apkPath + " — skipped");
            return;
        }

        Object appPathList = getFieldValue(appClassLoader, "pathList");
        Object appElements = getFieldValue(appPathList, "dexElements");
        if (appElements == null) {
            Slog.w(TAG, "Patch103: app dexElements null, cannot inject " + apkPath);
            return;
        }
        int appCount = Array.getLength(appElements);

        Object merged = Array.newInstance(appElements.getClass().getComponentType(), trichromeCount + appCount);
        System.arraycopy(trichromeElements, 0, merged, 0, trichromeCount);
        System.arraycopy(appElements, 0, merged, trichromeCount, appCount);
        setFieldValue(appPathList, "dexElements", merged);
        String injectedMsg = "Patch103 trichrome dex injected: " + apkPath
                + " (" + trichromeCount + " element(s) before " + appCount
                + " for " + packageName + ")";
        Slog.i(TAG, injectedMsg);
        // Patch 104 (P104-2): same line to the AppLogger diary, so
        // it survives in the Diagnostics export — logcat channels do
        // not cover the bind window (Diagnostics #27: the diary died
        // 67s before the first loadUrl).
        appendDiaryLine(injectedMsg);
    }

    /**
     * Patch 104 (P104-2): append one line to the AppLogger diary
     * (filesDir/diagnostics/clonelab-diagnostics.log) — the file the
     * Diagnostics export reads. Bcore cannot import
     * com.clonelab.app.util.AppLogger (the app module depends on
     * Bcore, not vice versa), so this writes the file directly,
     * exactly like BPackageManagerService.writeWebViewRendererStateFile
     * (P103-3a): FileOutputStream in append mode, open/write/close
     * per line, so the line is on disk the moment the call returns.
     * Best effort — never throws.
     */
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
            // Diagnostics only — never break the injection.
        }
    }

    private static Object getFieldValue(Object target, String name)
            throws NoSuchFieldException, IllegalAccessException {
        Field field = findField(target.getClass(), name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void setFieldValue(Object target, String name, Object value)
            throws NoSuchFieldException, IllegalAccessException {
        Field field = findField(target.getClass(), name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Field findField(Class<?> clazz, String name) throws NoSuchFieldException {
        for (Class<?> c = clazz; c != null; c = c.getSuperclass()) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new NoSuchFieldException(name);
    }
}
