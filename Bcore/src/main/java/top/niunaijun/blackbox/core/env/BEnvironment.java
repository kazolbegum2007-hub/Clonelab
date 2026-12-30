package top.niunaijun.blackbox.core.env;

import java.io.File;
import java.util.Locale;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Created by Milk on 4/22/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class BEnvironment {
    private static final String TAG = "BEnvironment";
    private static final File sVirtualRoot = new File(BlackBoxCore.getContext().getCacheDir().getParent(), "blackbox");

    // Patch 135: the external root is resolved lazily, once per
    // process, instead of in a static initializer. Android may
    // return null from getExternalFilesDir (external storage not
    // mounted / not yet ready at early startup); the old code froze
    // that null forever, FileUtils.mkdirs(null) NPE'd in load(), and
    // new File(null, child) NPE'd in getExternalUserDir — the host
    // could fail to open at all. Now: retry the external root a few
    // times at first use; if it is still unavailable, fall back to
    // an internal root under sVirtualRoot for this process only
    // (next process launch retries external again) and log a clear
    // Patch135 marker so diagnostics show which root served.
    // Sticky per process on purpose: switching roots mid-process
    // would split one session's external data across two trees.
    private static volatile File sExternalVirtualRoot;
    private static volatile boolean sExternalFallback;

    public static File JUNIT_JAR = new File(getCacheDir(), "junit.apk");
    public static File EMPTY_JAR = new File(getCacheDir(), "empty.apk");

    public static void load() {
        FileUtils.mkdirs(sVirtualRoot);
        FileUtils.mkdirs(getExternalVirtualRoot());
        FileUtils.mkdirs(getSystemDir());
        FileUtils.mkdirs(getCacheDir());
        FileUtils.mkdirs(getProcDir());
    }

    public static File getVirtualRoot() {
        return sVirtualRoot;
    }

    public static File getExternalVirtualRoot() {
        File root = sExternalVirtualRoot;
        if (root != null) {
            return root;
        }
        synchronized (BEnvironment.class) {
            root = sExternalVirtualRoot;
            if (root != null) {
                return root;
            }
            File external = null;
            Throwable failure = null;
            for (int attempt = 1; attempt <= 3 && external == null; attempt++) {
                try {
                    external = BlackBoxCore.getContext().getExternalFilesDir("blackbox");
                } catch (Throwable t) {
                    failure = t;
                }
            }
            if (external != null) {
                sExternalFallback = false;
                sExternalVirtualRoot = external;
                Slog.i(TAG, "Patch135.ExternalRoot.served external=" + external.getAbsolutePath());
            } else {
                File fallback = new File(sVirtualRoot, "external");
                FileUtils.mkdirs(fallback);
                sExternalFallback = true;
                sExternalVirtualRoot = fallback;
                Slog.w(TAG, "Patch135.ExternalRoot.fallback internal=" + fallback.getAbsolutePath()
                        + " reason=getExternalFilesDir null after retries"
                        + (failure == null ? "" : " error=" + failure));
            }
            return sExternalVirtualRoot;
        }
    }

    /** Patch 135: true when this process is on the internal fallback root. */
    public static boolean isExternalFallback() {
        getExternalVirtualRoot();
        return sExternalFallback;
    }

    public static File getSystemDir() {
        return new File(sVirtualRoot, "system");
    }

    public static File getProcDir() {
        return new File(sVirtualRoot, "proc");
    }

    public static File getCacheDir() {
        return new File(sVirtualRoot, "cache");
    }

    public static File getUserInfoConf() {
        return new File(getSystemDir(), "user.conf");
    }

    /**
     * Patch 28: legacy SHARED accounts file. Kept ONLY as the one-time
     * migration source for BAccountManagerService — after migration it is
     * deleted and never read or written again. New code must use
     * {@link #getAccountsConf(int)}.
     */
    public static File getAccountsConf() {
        return new File(getSystemDir(), "accounts.conf");
    }

    /**
     * Patch 28: per-virtual-user accounts file, e.g.
     * blackbox/system/accounts-1.conf. One file per userId, so one
     * user's accounts can never leak into another user's view and a
     * deleted user's file can be removed with that user.
     */
    public static File getAccountsConf(int userId) {
        return new File(getSystemDir(), "accounts-" + userId + ".conf");
    }

    public static File getUidConf() {
        return new File(getSystemDir(), "uid.conf");
    }

    public static File getSharedUserConf() {
        return new File(getSystemDir(), "shared-user.conf");
    }

    public static File getXPModuleConf() {
        return new File(getSystemDir(), "xposed-module.conf");
    }

    public static File getFakeLocationConf() {
        return new File(getSystemDir(), "fake-location.conf");
    }

    /**
     * 宿主直通应用列表（每行一个包名，# 开头为注释）。
     * 这些应用不在容器内虚拟化，guest 的跨应用调用会直接放行到真实系统。
     */
    public static File getHostAppsConf() {
        return new File(getSystemDir(), "host-apps.conf");
    }

    public static File getHotfixDir() {
        return new File(sVirtualRoot, "hotfix");
    }

    public static File getHotfixDir(int userId) {
        return new File(getHotfixDir(), String.format(Locale.CHINA, "u%d", userId));
    }

    public static File getHotfixPatchFile(int userId, String packageName) {
        return new File(getHotfixDir(userId), packageName + ".dex");
    }

    public static File getHotfixOdexDir(int userId, String packageName) {
        return new File(getHotfixDir(userId), packageName + "_odex");
    }

    public static File getLibcHookDisableDir(int userId) {
        return new File(getHotfixDir(), String.format(Locale.CHINA, "chook_disable/u%d", userId));
    }

    public static File getLibcHookDisableFile(int userId, String packageName) {
        return new File(getLibcHookDisableDir(userId), packageName);
    }

    public static File getPackageConf(String packageName) {
        return new File(getAppDir(packageName), "package.conf");
    }

    public static File getExternalUserDir(int userId) {
        return new File(getExternalVirtualRoot(), String.format(Locale.CHINA, "storage/emulated/%d/", userId));
    }

    public static File getUserDir(int userId) {
        return new File(sVirtualRoot, String.format(Locale.CHINA, "data/user/%d", userId));
    }

    public static File getDeDataDir(String packageName, int userId) {
        return new File(sVirtualRoot, String.format(Locale.CHINA, "data/user_de/%d/%s", userId, packageName));
    }

    public static File getExternalDataDir(String packageName, int userId) {
        return new File(getExternalUserDir(userId), String.format(Locale.CHINA, "Android/data/%s", packageName));
    }


    public static File getDataDir(String packageName, int userId) {
        return new File(sVirtualRoot, String.format(Locale.CHINA, "data/user/%d/%s", userId, packageName));
    }

    public static File getProcDir(int pid) {
        File file = new File(getProcDir(), String.format(Locale.CHINA, "%d", pid));
        FileUtils.mkdirs(file);
        return file;
    }

    public static File getExternalDataFilesDir(String packageName, int userId) {
        return new File(getExternalDataDir(packageName, userId), "files");
    }

    public static File getDataFilesDir(String packageName, int userId) {
        return new File(getDataDir(packageName, userId), "files");
    }

    public static File getExternalDataCacheDir(String packageName, int userId) {
        return new File(getExternalDataDir(packageName, userId), "cache");
    }

    public static File getDataCacheDir(String packageName, int userId) {
        return new File(getDataDir(packageName, userId), "cache");
    }

    public static File getDataLibDir(String packageName, int userId) {
        return new File(getDataDir(packageName, userId), "lib");
    }

    public static File getDataDatabasesDir(String packageName, int userId) {
        return new File(getDataDir(packageName, userId), "databases");
    }

    public static File getAppRootDir() {
        return getAppDir("");
    }

    public static File getAppDir(String packageName) {
        return new File(sVirtualRoot, "data/app/" + packageName);
    }

    public static File getBaseApkDir(String packageName) {
        return new File(sVirtualRoot, "data/app/" + packageName + "/base.apk");
    }

    public static File getAppLibDir(String packageName) {
        return new File(getAppDir(packageName), "lib");
    }

    public static File getXSharedPreferences(String packageName, String prefFileName) {
       return new File(BEnvironment.getDataDir(packageName, BActivityThread.getUserId()), "shared_prefs/" + prefFileName + ".xml");
    }
}
