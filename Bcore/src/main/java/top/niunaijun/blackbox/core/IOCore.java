package top.niunaijun.blackbox.core;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Environment;
import android.os.Process;
import android.text.TextUtils;

import java.io.File;
import java.util.Locale;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.env.BEnvironment;
import top.niunaijun.blackbox.fake.hook.Patch126Marker;
import top.niunaijun.blackbox.utils.FileUtils;
import top.niunaijun.blackbox.utils.TrieTree;

/**
 * Created by Milk on 4/9/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
@SuppressLint("SdCardPath")
public class IOCore {
    public static final String TAG = "IOCore";

    private static final IOCore sIOCore = new IOCore();
    private static final TrieTree mTrieTree = new TrieTree();
    private static final TrieTree sBlackTree = new TrieTree();
    private final Map<String, String> mRedirectMap = new LinkedHashMap<>();

    private static final Map<String, Map<String, String>> sCachePackageRedirect = new HashMap<>();

    public static IOCore get() {
        return sIOCore;
    }

    // /data/data/com.google/  ----->  /data/data/com.virtual/data/com.google/
    public void addRedirect(String origPath, String redirectPath) {
        if (TextUtils.isEmpty(origPath) || TextUtils.isEmpty(redirectPath) || mRedirectMap.get(origPath) != null)
            return;
        //Add the key to TrieTree
        mTrieTree.add(origPath);
        mRedirectMap.put(origPath, redirectPath);
        // Patch 54: only the PARENT may be created here. The old
        // code called FileUtils.mkdirs(redirectPath) itself — when
        // the redirect target is a FILE that does not exist yet,
        // that creates a DIRECTORY at the file's path, after which
        // the file can never be created there and every open
        // fails ENOENT with no exception anywhere (Diagnostics
        // #29's core_siblings: 16x ENOENT while the install
        // summary still said files=40 skipped=0 — the one
        // in-code mechanism that can silently lose a registered
        // fake file). Directory targets (the base enableRedirect
        // rules) already exist, so parent-only mkdirs is a no-op
        // for them.
        File redirectFile = new File(redirectPath);
        if (!redirectFile.exists()) {
            File parent = redirectFile.getParentFile();
            if (parent != null) {
                FileUtils.mkdirs(parent);
            }
        }
        NativeCore.addIORule(origPath, redirectPath);
    }

    /**
     * Patch 59: does an EXACT redirect exist for this path — i.e.
     * did an installer register this exact path, as opposed to a
     * sibling's rule prefix-matching it? redirectPath() cannot tell
     * the two apart (the TrieTree returns the first isEnd prefix),
     * and that matters for the self-check: a prefix-resolved path
     * whose fake file was never created reads FAIL even when the
     * loop legitimately skipped the file (real file absent on this
     * phone). ProfileFakeCheck uses this to report SKIPPED for
     * such files instead of FAIL.
     */
    public boolean hasRedirect(String path) {
        if (TextUtils.isEmpty(path)) {
            return false;
        }
        if (mRedirectMap.containsKey(path)) {
            return true;
        }
        // Patch 126 item 1.14: exact match after lexical
        // normalisation counts too.
        if (!needsNormalise(path)) {
            return false;
        }
        String normalised = normaliseForMatch(path);
        return normalised != null
                && mRedirectMap.containsKey(normalised);
    }

    /**
     * Patch 126 item 1.14: lexical normalisation for redirect
     * matching only. Double slashes, dot segments and dot dot
     * segments collapse; a relative path is matched against
     * the working directory. Nothing here touches the file
     * system, so symlink behaviour is unchanged, and a path
     * with no matching rule keeps its original spelling.
     */
    /**
     * Audit fix (B7): allocation free fast check on the IO
     * hot path. Normalisation (split, deque, builder, a
     * user.dir lookup) runs only when the spelling can
     * actually differ from the canonical one: a double
     * slash, a dot or dot dot segment, or a relative path
     * into a sensitive tree. Every other path, the vast
     * majority of guest IO, allocates nothing here.
     */
    private static boolean needsNormalise(String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        if (path.contains("//") || path.contains("/./")
                || path.contains("/../")
                || path.endsWith("/.") || path.endsWith("/..")) {
            return true;
        }
        if (path.charAt(0) != '/') {
            // Relative spelling: sensitive only when it can
            // resolve into a redirected tree from the working
            // directory, or climbs out of it.
            return path.equals(".") || path.equals("..")
                    || path.startsWith("./")
                    || path.startsWith("../")
                    || path.startsWith("data/")
                    || path.startsWith("sdcard/")
                    || path.startsWith("storage/")
                    || path.startsWith("proc/")
                    || path.startsWith("system/")
                    || path.startsWith("vendor/")
                    || path.startsWith("product/")
                    || path.startsWith("odm/");
        }
        return false;
    }

    /**
     * Directory boundary prefix check: a rule key matches
     * only the exact path or a path under it, never a
     * sibling whose name merely starts with the key
     * (/data/data/com.foo must not redirect
     * /data/data/com.foobar).
     */
    private static boolean boundaryMatch(String key,
            String path) {
        if (key == null || path == null
                || !path.startsWith(key)) {
            return false;
        }
        return path.length() == key.length()
                || key.endsWith("/")
                || path.charAt(key.length()) == '/';
    }

    private static String normaliseForMatch(String path) {
        try {
            String candidate = path;
            if (!candidate.startsWith("/")) {
                String dir = System.getProperty("user.dir");
                if (dir == null || dir.isEmpty()) {
                    return null;
                }
                candidate = dir + "/" + candidate;
            }
            java.util.Deque<String> parts =
                    new java.util.ArrayDeque<>();
            for (String part : candidate.split("/")) {
                if (part.isEmpty() || ".".equals(part)) {
                    continue;
                }
                if ("..".equals(part)) {
                    if (!parts.isEmpty()) {
                        parts.removeLast();
                    }
                    continue;
                }
                parts.addLast(part);
            }
            StringBuilder out = new StringBuilder();
            for (String part : parts) {
                out.append('/').append(part);
            }
            return out.length() == 0 ? "/" : out.toString();
        } catch (Throwable e) {
            return null;
        }
    }

    public void addBlackRedirect(String path) {
        if (TextUtils.isEmpty(path))
            return;
        sBlackTree.add(path);
    }

    public String redirectPath(String path) {
        if (TextUtils.isEmpty(path))
            return path;
        if (path.contains("/blackbox/")) {
            return path;
        }
        // Blacklisted paths (Pictures) fall through to the normal
        // redirect rules below instead of passing through: the
        // native layer has no black rule and redirects Pictures
        // per-user via the /sdcard rule, so Java must do the same.
        // Passing through would let Java readers in a clone see
        // the host's real Pictures while native readers see
        // per-user Pictures. (Patch 21, S5-D4.)

        //Search the key from TrieTree
        String key = mTrieTree.searchBoundary(path);
        if (!TextUtils.isEmpty(key) && boundaryMatch(key, path)) {
            // Prefix only, never every occurrence.
            return Objects.requireNonNull(mRedirectMap.get(key))
                    + path.substring(key.length());
        }
        // Patch 126 item 1.14: spelling variants of a
        // redirected path used to miss every rule and reach
        // the real file. Match the normalised spelling; no
        // match keeps the original path untouched. The fast
        // check keeps ordinary paths allocation free.
        if (!needsNormalise(path)) {
            return path;
        }
        String normalised = normaliseForMatch(path);
        if (normalised != null && !normalised.equals(path)
                && !normalised.contains("/blackbox/")) {
            String normKey = mTrieTree.searchBoundary(normalised);
            if (!TextUtils.isEmpty(normKey)
                    && boundaryMatch(normKey, normalised)) {
                Patch126Marker.mark("PathNorm.redirected",
                        "PROFILE", "prefix after normalise");
                return Objects.requireNonNull(
                        mRedirectMap.get(normKey))
                        + normalised.substring(normKey.length());
            }
        }

        return path;
    }

    public File redirectPath(File path) {
        if (path == null)
            return null;
        String pathStr = path.getAbsolutePath();
        return new File(redirectPath(pathStr));
    }

    public String redirectPath(String path, Map<String, String> rule) {
        if (TextUtils.isEmpty(path))
            return path;

        //Search the key from TrieTree
        String key = mTrieTree.searchBoundary(path);
        if (!TextUtils.isEmpty(key) && boundaryMatch(key, path)) {
            String target = rule.get(key);
            if (target != null) {
                return target + path.substring(key.length());
            }
            return path;
        }
        if (!needsNormalise(path)) {
            return path;
        }
        String normalised = normaliseForMatch(path);
        if (normalised != null && !normalised.equals(path)) {
            String normKey = mTrieTree.searchBoundary(normalised);
            if (!TextUtils.isEmpty(normKey)
                    && boundaryMatch(normKey, normalised)
                    && rule.get(normKey) != null) {
                Patch126Marker.mark("PathNorm.redirected",
                        "PROFILE", "rule prefix after normalise");
                return rule.get(normKey)
                        + normalised.substring(normKey.length());
            }
        }

        return path;
    }

    public File redirectPath(File path, Map<String, String> rule) {
        if (path == null)
            return null;
        String pathStr = path.getAbsolutePath();
        return new File(redirectPath(pathStr, rule));
    }

    // 由于正常情况Application已完成重定向，以下重定向是怕代码写死。
    public void enableRedirect(Context context) {
        Map<String, String> rule = new LinkedHashMap<>();
        Set<String> blackRule = new HashSet<>();
        String packageName = context.getPackageName();

        try {
            ApplicationInfo packageInfo = BlackBoxCore.getBPackageManager().getApplicationInfo(packageName, PackageManager.GET_META_DATA, BActivityThread.getUserId());
            int systemUserId = BlackBoxCore.getHostUserId();
            rule.put(String.format("/data/data/%s/lib", packageName), packageInfo.nativeLibraryDir);
            rule.put(String.format("/data/user/%d/%s/lib", systemUserId, packageName), packageInfo.nativeLibraryDir);

            rule.put(String.format("/data/data/%s", packageName), packageInfo.dataDir);
            rule.put(String.format("/data/user/%d/%s", systemUserId, packageName), packageInfo.dataDir);

            // Patch 122 (Item 1): backing redirects for the two
            // additional fake prefixes the presentation layer now
            // hands out, so opening a presented path still reaches
            // the real file (Java trie + native rule, same as the
            // data-dir rule above):
            // - device-protected storage: Context getters on a DE
            //   context and ApplicationInfo.deviceProtectedDataDir
            //   present /data/user_de/<hostUid>/<pkg>/... instead
            //   of the blackbox tree (which names the host pkg).
            // - app dir: a storage-installed clone's
            //   sourceDir/publicSourceDir/splitSourceDirs and
            //   getPackageCodePath present /data/app/<pkg>/...
            //   The trailing slash keeps the native strstr rule
            //   from matching a sibling package whose name merely
            //   starts with this one (/data/app/com.foo vs
            //   /data/app/com.foobar); the exact app-dir itself
            //   is covered by the Patch 72 File-method swap.
            rule.put(String.format("/data/user_de/%d/%s", systemUserId, packageName),
                    BEnvironment.getDeDataDir(packageName, BActivityThread.getUserId()).getAbsolutePath());
            rule.put(String.format("/data/app/%s/", packageName),
                    BEnvironment.getAppDir(packageName).getAbsolutePath() + "/");

            // Patch 132: external/hideRoot/proc are isolated
            // below so a failure there cannot discard the core
            // data-dir reverse redirect already accumulated.
            try {
            if (BlackBoxCore.getContext().getExternalCacheDir() != null && context.getExternalCacheDir() != null) {
                File external = BEnvironment.getExternalUserDir(BActivityThread.getUserId());

                // 真机上系统会为应用预建 Android/data/<pkg>、Android/obb/<pkg> 及其
                // files/cache 子目录，容器里没人做这件事，应用或模块若不 mkdirs 直接
                // open 外部文件会得到 ENOENT
                try {
                    String pkg = context.getPackageName();
                    FileUtils.mkdirs(BEnvironment.getExternalDataDir(pkg, BActivityThread.getUserId()).getAbsolutePath());
                    FileUtils.mkdirs(new File(external, String.format(Locale.CHINA, "Android/data/%s/files", pkg)).getAbsolutePath());
                    FileUtils.mkdirs(new File(external, String.format(Locale.CHINA, "Android/data/%s/cache", pkg)).getAbsolutePath());
                    FileUtils.mkdirs(new File(external, String.format(Locale.CHINA, "Android/obb/%s", pkg)).getAbsolutePath());
                } catch (Exception ignored) {
                }

                // sdcard
                rule.put("/sdcard", external.getAbsolutePath());
                rule.put(String.format("/storage/emulated/%d", systemUserId), external.getAbsolutePath());

                blackRule.add("/sdcard/Pictures");
                blackRule.add(String.format("/storage/emulated/%d/Pictures", systemUserId));
            }
            } catch (Exception e) {
                e.printStackTrace();
                try {
                    top.niunaijun.blackbox.app.HookAudit.recordPine(
                            "Patch132.IOCore.enableRedirect", "ERROR",
                            "external rules failed, core rules kept: " + e);
                } catch (Throwable ignored) {
                }
            }
            try {
                if (BlackBoxCore.get().isHideRoot()) {
                    hideRoot(rule);
                }
                proc(rule);
            } catch (Exception e) {
                e.printStackTrace();
                try {
                    top.niunaijun.blackbox.app.HookAudit.recordPine(
                            "Patch132.IOCore.enableRedirect", "ERROR",
                            "hideRoot/proc rules failed, core rules kept: " + e);
                } catch (Throwable ignored) {
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            try {
                top.niunaijun.blackbox.app.HookAudit.recordPine(
                        "Patch132.IOCore.enableRedirect", "ERROR",
                        "core rules failed: " + e);
                top.niunaijun.blackbox.app.HookHealth.recordFailed(
                        "fake.IOCore.enableRedirect", e);
            } catch (Throwable ignored) {
            }
        }
        for (String key : rule.keySet()) {
            get().addRedirect(key, rule.get(key));
        }
        for (String s : blackRule) {
            get().addBlackRedirect(s);
        }
        NativeCore.enableIO();
        // Patch 134: this critical key previously recorded only
        // FAILED, never OK, so the gate could not distinguish
        // "ran fine" from "never attempted". Record the result:
        // core data-dir rules present = OK, none = FAILED.
        try {
            String prior = top.niunaijun.blackbox.app.HookHealth
                    .statusSnapshot().get("fake.IOCore.enableRedirect");
            if (prior != null && prior.startsWith(
                    top.niunaijun.blackbox.app.HookHealth.STATUS_FAILED)) {
                // Patch 134 audit fix: a core-rules failure already
                // recorded FAILED must not be overwritten by OK
                // just because some rules were built.
            } else if (rule.isEmpty()) {
                top.niunaijun.blackbox.app.HookHealth.record(
                        "fake.IOCore.enableRedirect",
                        top.niunaijun.blackbox.app.HookHealth.STATUS_FAILED,
                        "no redirect rules built");
            } else {
                top.niunaijun.blackbox.app.HookHealth.recordOk(
                        "fake.IOCore.enableRedirect",
                        rule.size() + " redirect rules installed");
            }
        } catch (Throwable ignored) {
        }
    }

    private void hideRoot(Map<String, String> rule) {
        rule.put("/system/app/Superuser.apk", "/system/app/Superuser.apk-fake");
        rule.put("/sbin/su", "/sbin/su-fake");
        rule.put("/system/bin/su", "/system/bin/su-fake");
        rule.put("/system/xbin/su", "/system/xbin/su-fake");
        rule.put("/data/local/xbin/su", "/data/local/xbin/su-fake");
        rule.put("/data/local/bin/su", "/data/local/bin/su-fake");
        rule.put("/system/sd/xbin/su", "/system/sd/xbin/su-fake");
        rule.put("/system/bin/failsafe/su", "/system/bin/failsafe/su-fake");
        rule.put("/data/local/su", "/data/local/su-fake");
        rule.put("/su/bin/su", "/su/bin/su-fake");
    }

    private void proc(Map<String, String> rule) {
        int appPid = BActivityThread.getAppPid();
        int pid = Process.myPid();
        String selfProc = "/proc/self/";
        String proc = "/proc/" + pid + "/";

        String cmdline = new File(BEnvironment.getProcDir(appPid), "cmdline").getAbsolutePath();
        rule.put(proc + "cmdline", cmdline);
        rule.put(selfProc + "cmdline", cmdline);
    }
}
