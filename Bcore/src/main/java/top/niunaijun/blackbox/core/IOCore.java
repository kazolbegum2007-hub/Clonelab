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

    // Patch202Fix3: host-thread registry by Thread object
    // identity, not name (guest could rename its thread
    // "CloneLab-*" and spoof host-code exemption).
    private static final java.util.Set<Thread>
            sHostThreads202 = java.util.Collections
                    .newSetFromMap(
                            new java.util.WeakHashMap<Thread,
                                    Boolean>());

    // Patch207Fix3: package-private (was public). Guest code
    // in the same process could call the public register
    // method on its own thread and gain the host-code
    // exemption isHostCodeCaller grants registered threads.
    // Runtime packages are package+classloader, so a guest
    // dex class named top.niunaijun.blackbox.core.* still
    // cannot reach this. Sole caller is
    // startHostWriter207 below (same class); the former
    // LiveTrace caller goes through that trusted entry.
    static void registerHostThread202(Thread thread) {
        if (thread != null) {
            synchronized (sHostThreads202) {
                sHostThreads202.add(thread);
            }
            Patch126Marker.mark("Patch202Fix3.HostThread",
                    "BY_DESIGN", thread.getName());
        }
    }

    /**
     * Patch207Fix3: trusted entry for the one registered
     * host thread, the LiveTrace writer. No stack walk
     * (Patch183: getStackTrace through Pine frames aborted
     * ART). Instead the task itself is verified: it must be
     * the anonymous Runnable defined in LiveTrace, loaded
     * by the host classloader -- a guest class with the
     * same name in the guest loader is rejected, and even
     * a reflectively created instance of the real class
     * only ever runs LiveTrace.writerLoop. IOCore creates,
     * registers and starts the thread itself, so no caller
     * can register a thread it controls or swap the task
     * before start. Returns null on any doubt; LiveTrace
     * then starts its writer unregistered (diagnostics
     * degraded, no exemption granted).
     */
    public static Thread startHostWriter207(Runnable task207) {
        try {
            Class<?> taskClass207 = task207 == null
                    ? null : task207.getClass();
            Class<?> enclosing207 = taskClass207 == null
                    ? null : taskClass207.getEnclosingClass();
            boolean trusted207 = taskClass207 != null
                    && taskClass207.isAnonymousClass()
                    && enclosing207 != null
                    && "top.niunaijun.blackbox.app.LiveTrace"
                            .equals(enclosing207.getName())
                    && taskClass207.getClassLoader()
                            == IOCore.class.getClassLoader()
                    && enclosing207.getClassLoader()
                            == IOCore.class.getClassLoader();
            if (!trusted207) {
                Patch126Marker.mark(
                        "Patch207Fix3.RegisterReject",
                        "BY_DESIGN", taskClass207 == null
                                ? "null task"
                                : taskClass207.getName());
                return null;
            }
            Thread writer207 = new Thread(task207,
                    "CloneLab-LiveTraceWriter");
            writer207.setDaemon(true);
            registerHostThread202(writer207);
            writer207.start();
            Patch126Marker.mark(
                    "Patch207Fix3.HostWriterStarted",
                    "BY_DESIGN", writer207.getName());
            return writer207;
        } catch (Throwable e207) {
            Patch126Marker.mark(
                    "Patch207Fix3.RegisterReject",
                    "BY_DESIGN",
                    e207.getClass().getSimpleName());
            return null;
        }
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
     * Exact installed redirect target for one rule key, or
     * null when no such rule is registered. Unlike
     * redirectPath(), this does not run the scope/alias
     * decision or the host-caller exemption, so an install
     * probe can tell "rule registered with this target"
     * apart from "scope decision returned the original
     * spelling" -- redirectPath() conflates the two and
     * reported a registered rule as missing.
     */
    public String redirectTargetFor(String origPath) {
        if (TextUtils.isEmpty(origPath)) {
            return null;
        }
        return mRedirectMap.get(origPath);
    }

    /** Registered rule keys, for install-probe diagnostics. */
    public String redirectKeysSnapshot() {
        return mRedirectMap.keySet().toString();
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
                    || path.startsWith("odm/")
                    || path.startsWith("blackbox/")
                    || path.contains("/blackbox/");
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

    // ------------------------------------------------------------------
    // Patch136 gap3: blackbox scope. Before, ANY path under
    // the exact host blackbox root passed through -- another
    // virtual user's data, another app's data in the same
    // user, system/accounts-*.conf, and .. escapes such as
    // <root>/data/user/0/<own>/../../1/<other> (boundary
    // prefix matched, the OS resolved the ..). A redirect
    // result could escape the same way
    // (/data/data/<own>/../<other>, /sdcard/Android/data/
    // <other>). Now every path is lexically canonicalised
    // first (dot/dot-dot/double-slash collapse, relative
    // against user.dir), a canonical path under the virtual
    // or external blackbox root (or its /data/data and
    // /sdcard aliases) passes ONLY in this process's own
    // user/app scope, and a redirect result is scope-checked
    // again. Out-of-scope answers a sink inside the own
    // data dir (nonexistent; stat/open fail ENOENT, list is
    // empty, delete/mkdir touch only the sink), never the
    // real other-scope file. Own scope: own (and scoped
    // Xposed-module) data/de/external-app dirs, own-user
    // external storage except Android/data|obb|media of
    // other packages, own fake_* files, own profile
    // snapshot, own proc cmdline, own hotfix, the two cache
    // jars, and any package's base/split apk + lib (code,
    // world-readable on a real phone; module loading needs
    // it) -- never another package's package.conf or data.
    // Before the guest identity exists (own package null,
    // framework-only startup) the old pass-through stays:
    // guest code does not run yet, and blocking there
    // could break bind. Limit: lexical canonicalisation
    // does not resolve a symlink inside own scope pointing
    // out; File.getCanonicalPath() on such a link returns
    // the real target string, and opening THAT string is
    // scope-blocked, but opening through the link itself
    // is not -- closing that needs per-open realpath
    // checks on the IO hot path (race-prone), dropped as
    // unsafe for launch/call.
    // ------------------------------------------------------------------

    private static volatile String[] sScopeRoots;
    private static volatile Set<String> sScopeExtraPkgs =
            java.util.Collections.emptySet();

    /** Scoped Xposed-module packages sharing this scope. */
    static void setScopeExtraPkgs(Set<String> pkgs) {
        sScopeExtraPkgs = pkgs == null
                ? java.util.Collections.<String>emptySet()
                : new HashSet<String>(pkgs);
    }

    private static String[] scopeRoots() {
        String[] roots = sScopeRoots;
        if (roots != null) {
            return roots;
        }
        synchronized (IOCore.class) {
            if (sScopeRoots != null) {
                return sScopeRoots;
            }
            java.util.List<String> list =
                    new java.util.ArrayList<String>();
            try {
                String virtual = BEnvironment.getVirtualRoot()
                        .getAbsolutePath();
                list.add(virtual);
                if (virtual.startsWith("/data/user/")) {
                    int slash = virtual.indexOf('/',
                            "/data/user/".length());
                    if (slash > 0) {
                        list.add("/data/data"
                                + virtual.substring(slash));
                    }
                }
            } catch (Throwable ignored) {
            }
            try {
                String external = BEnvironment
                        .getExternalVirtualRoot()
                        .getAbsolutePath();
                if (!list.contains(external)) {
                    list.add(external);
                }
                // /sdcard alias of /storage/emulated/<n>/...
                if (external.startsWith("/storage/emulated/")) {
                    int slash = external.indexOf('/',
                            "/storage/emulated/".length());
                    if (slash > 0) {
                        list.add("/sdcard"
                                + external.substring(slash));
                    }
                }
            } catch (Throwable ignored) {
            }
            sScopeRoots = list.toArray(new String[0]);
            return sScopeRoots;
        }
    }

    private static String ownPackage() {
        try {
            return BActivityThread.getAppPackageName();
        } catch (Throwable e) {
            return null;
        }
    }

    // Patch 137 step 1: the sink must be UN-CREATABLE. The
    // Patch 136 sink lived inside the guest data dir, so a
    // mkdirs() on a blocked path CREATED it as a directory;
    // from then on exists() on every blocked path returned
    // true (chook_disable read as "libc hook disabled") and
    // FileWriter on it failed silently (HookHealth/Gate
    // evidence invisible). A child of /dev/null can never
    // exist: stat/open/mkdir all fail ENOTDIR, exists() is
    // always false. The same string is published to the
    // native mirror via NativeCore.setIOScope in
    // enableRedirect, so Java and native sink identically.
    // An old .patch136-blocked/ directory may remain in the
    // guest data dir on phones that ran Patch 136; it is
    // inert now (nothing resolves to it) and wipe removes it.
    private static final String BLOCKED_SINK =
            "/dev/null/.patch137-blocked";

    /**
     * Final-audit (2026-12-31): "blocked" must look like
     * "absent". The old sink under /dev/null answers ENOTDIR
     * (not a directory) where a real phone answers ENOENT
     * (no such file) for a path that does not exist — an
     * errno-checking probe can tell clone from real phone.
     * Sink instead to a never-created name inside the
     * guest's own data dir: open/stat/exists all answer
     * exactly like an absent file (ENOENT / false).
     */
    private static String blockedSink(String ownPkg, int userId) {
        try {
            if (ownPkg != null && !ownPkg.isEmpty()) {
                // Compatibility audit (Patch 165): the sink is
                // a CHILD of a never-created directory, not a
                // direct child of the writable data dir. A
                // direct child could be created by a guest
                // write/mkdir on a blocked path, after which
                // every blocked path reported exists()==true.
                // With the parent absent, stat/open still fail
                // ENOENT (absent parent, not ENOTDIR), and
                // open(O_CREAT)/mkdir/createNewFile on the sink
                // itself fail ENOENT instead of materialising
                // it. Only an explicit mkdirs() could create
                // both levels; enableRedirect removes a stale
                // sink tree at clone start (see below).
                return BEnvironment.getDataDir(ownPkg, userId)
                        .getAbsolutePath()
                        + "/.patch137-absent/absent";
            }
        } catch (Throwable ignored) {
        }
        return BLOCKED_SINK;
    }

    /** Remove a sink tree a previous run may have created
     *  (mkdirs on a blocked path, or the pre-Patch165 direct
     *  child sink file), so blocked paths answer ENOENT
     *  again. Host-side cleanup of our own known name inside
     *  the guest data dir only; never follows symlinks. */
    private static void clearBlockedSink(String ownPkg,
            int userId) {
        try {
            java.io.File parent = new java.io.File(
                    BEnvironment.getDataDir(ownPkg, userId),
                    ".patch137-absent");
            java.io.File child = new java.io.File(parent,
                    "absent");
            // delete() on a symlink removes the link itself.
            child.delete();
            parent.delete();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Patch 137 step 1: host-code caller exemption. CloneLab's
     * own code runs inside the guest process with the HOST
     * context, so its diagnostics/HookHealth/audit/watchdog/
     * gate-diary/profile-prefs/LibcHookConfig file IO spells
     * host paths that the Patch 136 scope decision sinks --
     * the evidence system blinded itself. When (and only
     * when) a path is sink-bound, walk the Java stack: skip
     * the redirect machinery itself, generic file utilities
     * and framework frames; the FIRST remaining caller
     * decides. A trusted CloneLab frame
     * (top.niunaijun.blackbox.* / com.clonelab.app.*) gets
     * the original path back; anything else (guest code,
     * Xposed module code) stays sunk. No path whitelist:
     * guest code opening the host diagnostics path directly
     * has a guest first-caller and remains blocked. Known
     * limit: guest code that reflectively invokes a host
     * method which itself opens a guest-supplied path would
     * present a host first-caller; generic utilities
     * (utils.*, PackageManagerCompat, LibcHookConfig,
     * BEnvironment, BlackBoxCore) are transparent for
     * exactly that reason, so a direct guest call into them
     * still sinks and the NEXT caller decides. Dynamic
     * proxy frames ($ProxyN, from OsStub itself) and
     * androidx/kotlinx frames are transparent too -- without
     * that, the proxy frame above OsStub would be the first
     * caller and every host FileWriter would sink again
     * (independent audit blocker, fixed here). Trust also
     * requires the named class to exist in the HOST
     * classloader, so a guest dex class merely named
     * top.niunaijun.blackbox.evil.X is not trusted.
     * SharedPreferencesImpl loads prefs on its own
     * background thread with no host frame; that thread
     * (framework frames only) is exempt, while a guest
     * thread always carries a guest frame and stays sunk.
     */
    private static boolean isHostCodeCaller() {
        // Patch183: CloneLab's own named threads are host code
        // by construction. Answer without a stack walk:
        // getStackTrace() through Pine-hooked frames aborted
        // ART (WalkStack CHECK, SIGABRT in CloneLab-LiveTr
        // thread, diagnostics __17 21:58).
        // Patch202Fix3: registry identity only; name prefix
        // no longer trusted. LiveTrace writer registers
        // itself, preserving Patch183 SIGABRT fix.
        synchronized (sHostThreads202) {
            if (sHostThreads202.contains(
                    Thread.currentThread())) {
                return true;
            }
        }
        try {
            StackTraceElement[] frames =
                    Thread.currentThread().getStackTrace();
            for (int i = 0; i < frames.length; i++) {
                String cls = frames[i].getClassName();
                if (cls == null
                        || cls.equals("java.lang.Thread")
                        || cls.equals(
                                "top.niunaijun.blackbox.core.IOCore")
                        || cls.equals(
                                "top.niunaijun.blackbox.core.NativeCore")
                        || cls.equals("top.niunaijun.blackbox"
                                + ".BlackBoxCore")
                        || cls.equals("top.niunaijun.blackbox.core"
                                + ".LibcHookConfig")
                        || cls.equals("top.niunaijun.blackbox.core"
                                + ".env.BEnvironment")
                        || cls.equals("top.niunaijun.blackbox.core"
                                + ".system.pm.PackageManagerCompat")
                        || cls.equals("top.niunaijun.blackbox.fake"
                                + ".service.libcore.OsStub")
                        || cls.startsWith("top.niunaijun.blackbox"
                                + ".utils.")
                        || cls.equals("top.niunaijun.blackbox.fake"
                                + ".hook.Patch126Marker")
                        || cls.startsWith("top.canyie.pine.")
                        || cls.startsWith("com.sun.proxy.")
                        || cls.contains("$Proxy")
                        || cls.startsWith("java.")
                        || cls.startsWith("javax.")
                        || cls.startsWith("android.")
                        || cls.startsWith("androidx.")
                        || cls.startsWith("com.android.")
                        || cls.startsWith("libcore.")
                        || cls.startsWith("dalvik.")
                        || cls.startsWith("sun.")
                        || cls.startsWith("jdk.")
                        || cls.startsWith("kotlin.")
                        || cls.startsWith("kotlinx.")) {
                    continue;
                }
                if (!cls.startsWith("top.niunaijun.blackbox.")
                        && !cls.startsWith("com.clonelab.app.")) {
                    return false;
                }
                // The name alone is not trust: the class must
                // resolve in the host classloader.
                try {
                    Class<?> hostClass = Class.forName(cls, false,
                            IOCore.class.getClassLoader());
                    return hostClass.getClassLoader()
                            == IOCore.class.getClassLoader();
                } catch (Throwable notHost) {
                    return false;
                }
            }
            // No non-framework caller at all: only the
            // SharedPreferencesImpl background load thread
            // (host profile prefs) is exempt.
            String threadName = Thread.currentThread().getName();
            return threadName != null && threadName.startsWith(
                    "SharedPreferencesImpl-load");
        } catch (Throwable ignored) {
            // Fail closed: no exemption on any doubt.
        }
        return false;
    }

    /** Sink, unless trusted host code is the caller. */
    private static String sinkOrHostExempt(String originalPath,
            String ownPkg, int userId) {
        return isHostCodeCaller()
                ? originalPath
                : blockedSink(ownPkg, userId);
    }

    /**
     * Scope verdict for one canonical absolute path:
     * null = not under a blackbox root (normal rules
     * decide), TRUE = own scope, FALSE = other scope.
     */
    private static Boolean blackboxScopeVerdict(
            String canonical, String ownPkg, int userId) {
        String[] roots = scopeRoots();
        for (int i = 0; i < roots.length; i++) {
            String root = roots[i];
            String rel = null;
            if (canonical.equals(root)) {
                rel = "";
            } else if (canonical.startsWith(root + "/")) {
                rel = canonical.substring(root.length() + 1);
            }
            if (rel == null) {
                continue;
            }
            // External root is the one whose rel tree starts
            // with storage/ (or the internal fallback under
            // the virtual root: external/storage/...).
            boolean external = rel.equals("storage")
                    || rel.startsWith("storage/");
            if (rel.equals("external")
                    || rel.startsWith("external/")) {
                rel = rel.length() == "external".length()
                        ? "" : rel.substring("external/".length());
                external = true;
                if (rel.isEmpty()) {
                    return Boolean.TRUE;
                }
            }
            return Boolean.valueOf(isOwnScopeRel(
                    rel, external, ownPkg, userId));
        }
        return null;
    }

    private static boolean isScopePkg(String pkg, String ownPkg) {
        return pkg != null && (pkg.equals(ownPkg)
                || sScopeExtraPkgs.contains(pkg));
    }

    static boolean isOwnScopeRel(String rel, boolean external,
            String ownPkg, int userId) {
        if (rel == null) {
            return false;
        }
        if (rel.isEmpty()) {
            return true;
        }
        String[] seg = rel.split("/");
        String uid = String.valueOf(userId);
        if (external) {
            // storage/emulated/<uid>/... only.
            if (seg.length < 3 || !"storage".equals(seg[0])
                    || !"emulated".equals(seg[1])
                    || !uid.equals(seg[2])) {
                return false;
            }
            if (seg.length == 3) {
                return true;
            }
            if ("Android".equals(seg[3]) && seg.length >= 5
                    && ("data".equals(seg[4])
                            || "obb".equals(seg[4])
                            || "media".equals(seg[4]))) {
                if (seg.length == 5) {
                    // Listing other packages' names: no.
                    return false;
                }
                return isScopePkg(seg[5], ownPkg);
            }
            return true;
        }
        if ("data".equals(seg[0])) {
            if (seg.length == 1) {
                return true;
            }
            if ("user".equals(seg[1])
                    || "user_de".equals(seg[1])) {
                if (seg.length == 2) {
                    return true;
                }
                if (!uid.equals(seg[2])) {
                    return false;
                }
                if (seg.length == 3) {
                    return true;
                }
                if (isScopePkg(seg[3], ownPkg)) {
                    return true;
                }
                // Own-user fake identity files live directly
                // in the user dir: fake_* single segment.
                return "user".equals(seg[1])
                        && seg.length == 4
                        && seg[3].startsWith("fake_");
            }
            if ("app".equals(seg[1])) {
                if (seg.length < 3) {
                    return false;
                }
                if (isScopePkg(seg[2], ownPkg)) {
                    return true;
                }
                // Other packages: code only (apk + lib),
                // never package.conf or other files.
                if (seg.length == 4
                        && ("base.apk".equals(seg[3])
                                || (seg[3].startsWith("split")
                                        && seg[3].endsWith(
                                                ".apk")))) {
                    return true;
                }
                return seg.length >= 4
                        && "lib".equals(seg[3]);
            }
            return false;
        }
        if ("system".equals(seg[0])) {
            return seg.length == 2 && seg[1].equals(
                    "profile-snapshot-" + uid + ".txt");
        }
        if ("cache".equals(seg[0])) {
            return seg.length == 2
                    && ("junit.apk".equals(seg[1])
                            || "empty.apk".equals(seg[1]));
        }
        if ("proc".equals(seg[0])) {
            int bpid;
            try {
                bpid = BActivityThread.getAppPid();
            } catch (Throwable e) {
                bpid = -1;
            }
            return seg.length == 3
                    && seg[1].equals(String.valueOf(bpid))
                    && "cmdline".equals(seg[2]);
        }
        if ("hotfix".equals(seg[0])) {
            if (seg.length < 2
                    || !seg[1].equals("u" + uid)) {
                return false;
            }
            if (seg.length == 2) {
                return true;
            }
            return seg.length >= 3
                    && (seg[2].equals(ownPkg + ".dex")
                            || seg[2].equals(ownPkg + "_odex"));
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Patch136 gap3 (alias roots): the scope check above only
    // sees the canonical spelling. The same file is reachable
    // through alias roots that never spell the blackbox root:
    // /proc/self/root/<blackbox>/..., /proc/self/cwd/../<other>,
    // /storage/self/primary/Android/data/<other>,
    // /mnt/user/0/emulated/0/..., /mnt/runtime/default/...,
    // /data/media/0/..., /mnt/expand/<uuid>/..., another
    // Android user's /storage/emulated/10 or /data/user/10,
    // the host's own files beside blackbox
    // (/data/user/0/<host>/shared_prefs), and a real other
    // package's /data/data/<other>. resolveAliasRoot rewrites
    // every known alias root to the canonical spelling the
    // scope check + redirect rules already decide, or to the
    // sink when the alias names another user / package /
    // volume outright. It runs in a loop with the scope check
    // (an alias can land on another alias), before the rule
    // match and again on the redirect result. Native mirror:
    // IO.cpp resolveAliasRoot -- keep the two in step.
    // Limit: /proc/self/fd/<n> and a symlink inside own scope
    // are capabilities the guest already holds; lexical
    // rewriting cannot (and does not) revoke them.
    // ------------------------------------------------------------------

    private static int hostUserId() {
        try {
            return BlackBoxCore.getHostUserId();
        } catch (Throwable e) {
            return 0;
        }
    }

    private static String hostPackage() {
        try {
            return BlackBoxCore.getHostPkg();
        } catch (Throwable e) {
            return null;
        }
    }

    private static boolean isDigits(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /** Join seg[from..] as "/a/b", or "" when empty. */
    private static String joinSeg(String[] seg, int from) {
        StringBuilder out = new StringBuilder();
        for (int i = from; i < seg.length; i++) {
            out.append('/').append(seg[i]);
        }
        return out.toString();
    }

    private static String virtualRootPath() {
        try {
            return BEnvironment.getVirtualRoot()
                    .getAbsolutePath();
        } catch (Throwable e) {
            return null;
        }
    }


    /**
     * Alias-aware canonicalisation: walk segments, expanding
     * a known alias root the moment the stack spells it, so
     * a following ".." pops the EXPANDED path -- lexical
     * collapse first would turn /proc/self/cwd/../../<other>
     * into /proc/<other> and lose the escape. Returns the
     * sink for another process's cwd. Null = cannot decide
     * (no user.dir for a relative path).
     */

    private static boolean needsAliasWalk(String path) {
        return needsNormalise(path)
                || path.startsWith("/proc/")
                || path.startsWith("/sdcard")
                || path.startsWith("/storage/")
                || path.startsWith("/mnt/")
                || path.startsWith("/data/media")
                || path.startsWith("/data/data");
    }

    private static String canonicaliseAliasAware(String path,
            String ownPkg, int userId) {
        String candidate = path;
        if (!candidate.startsWith("/")) {
            String dir = System.getProperty("user.dir");
            if (dir == null || dir.isEmpty()) {
                return null;
            }
            candidate = dir + "/" + candidate;
        }
        java.util.List<String> stack =
                new java.util.ArrayList<String>();
        for (String part : candidate.split("/")) {
            if (part.isEmpty() || ".".equals(part)) {
                continue;
            }
            if ("..".equals(part)) {
                if (!stack.isEmpty()) {
                    stack.remove(stack.size() - 1);
                }
                continue;
            }
            stack.add(part);
            String expanded = expandAliasStack(stack, ownPkg,
                    userId);
            if (expanded != null) {
                if (expanded.equals(
                        blockedSink(ownPkg, userId))) {
                    return expanded;
                }
                stack.clear();
                for (String seg : expanded.split("/")) {
                    if (!seg.isEmpty()) {
                        stack.add(seg);
                    }
                }
            }
        }
        StringBuilder out = new StringBuilder();
        for (String part : stack) {
            out.append('/').append(part);
        }
        return out.length() == 0 ? "/" : out.toString();
    }

    /** Expanded path when the stack exactly spells an alias root. */
    private static String expandAliasStack(
            java.util.List<String> st, String ownPkg,
            int userId) {
        int host = hostUserId();
        String emulated = "/storage/emulated/" + host;
        int n = st.size();
        if (n == 1 && "sdcard".equals(st.get(0))) {
            return emulated;
        }
        if (n == 2 && "mnt".equals(st.get(0))
                && "sdcard".equals(st.get(1))) {
            return emulated;
        }
        if (n == 2 && "data".equals(st.get(0))
                && "data".equals(st.get(1))) {
            return "/data/user/" + host;
        }
        if (n == 3 && "storage".equals(st.get(0))
                && "self".equals(st.get(1))
                && "primary".equals(st.get(2))) {
            return emulated;
        }
        if (n == 2 && "storage".equals(st.get(0))
                && "sdcard0".equals(st.get(1))) {
            return emulated;
        }
        if (n == 3 && "storage".equals(st.get(0))
                && "emulated".equals(st.get(1))
                && "legacy".equals(st.get(2))) {
            return emulated;
        }
        if (n == 3 && "data".equals(st.get(0))
                && "media".equals(st.get(1))
                && st.get(2).equals(String.valueOf(host))) {
            return emulated;
        }
        if (n == 4 && "mnt".equals(st.get(0))
                && "expand".equals(st.get(1))
                && "user".equals(st.get(3))) {
            return "/data/user";
        }
        if (n == 4 && "mnt".equals(st.get(0))
                && "expand".equals(st.get(1))
                && "media".equals(st.get(3))) {
            return "/data/media";
        }
        if (n >= 4 && "mnt".equals(st.get(0))
                && ("user".equals(st.get(1))
                        || "user_de".equals(st.get(1))
                        || "pass_through".equals(st.get(1))
                        || "androidwritable".equals(st.get(1)))
                && st.get(2).equals(String.valueOf(host))) {
            if (n == 5 && "emulated".equals(st.get(3))
                    && st.get(4).equals(String.valueOf(host))) {
                return emulated;
            }
            if (n == 5 && "self".equals(st.get(3))
                    && "primary".equals(st.get(4))) {
                return emulated;
            }
            if (n == 4 && "primary".equals(st.get(3))) {
                return emulated;
            }
        }
        if (n >= 4 && "mnt".equals(st.get(0))
                && "runtime".equals(st.get(1))) {
            if (n == 5 && "emulated".equals(st.get(3))
                    && st.get(4).equals(String.valueOf(host))) {
                return emulated;
            }
            if (n == 5 && "self".equals(st.get(3))
                    && "primary".equals(st.get(4))) {
                return emulated;
            }
            if (n == 4 && "sdcard".equals(st.get(3))) {
                return emulated;
            }
        }
        if ("proc".equals(st.get(0))
                && (n == 3 || n == 5)) {
            boolean self = "self".equals(st.get(1))
                    || "thread-self".equals(st.get(1));
            boolean pid = isDigits(st.get(1));
            if (!self && !pid) {
                return null;
            }
            String leaf = null;
            if (n == 3) {
                leaf = st.get(2);
            } else if ("task".equals(st.get(2))
                    && isDigits(st.get(3))) {
                leaf = st.get(4);
            }
            if ("root".equals(leaf)) {
                return "/";
            }
            if ("cwd".equals(leaf)) {
                boolean mine = self || st.get(1).equals(
                        String.valueOf(Process.myPid()));
                String dir = System.getProperty("user.dir");
                if (!mine || dir == null || dir.isEmpty()) {
                    return blockedSink(ownPkg, userId);
                }
                return dir;
            }
        }
        return null;
    }

    /**
     * One alias-root rewrite step. Returns null = no alias
     * (canonical spelling stands), the sink = other scope
     * outright, otherwise the rewritten absolute path (the
     * caller re-canonicalises and re-checks scope).
     */
    private static String resolveAliasRoot(String canonical,
            String ownPkg, int userId) {
        String sink = blockedSink(ownPkg, userId);
        String[] seg = canonical.substring(1).split("/");
        if (seg.length == 1 && seg[0].isEmpty()) {
            return null;
        }
        int host = hostUserId();
        String emulated = "/storage/emulated/" + host;
        // /proc/<self|thread-self|pid>[/task/<tid>]/(root|cwd)
        if ("proc".equals(seg[0]) && seg.length >= 3) {
            int i = 1;
            boolean self = "self".equals(seg[i])
                    || "thread-self".equals(seg[i]);
            boolean pid = isDigits(seg[i]);
            if (self || pid) {
                boolean mine = self || seg[i].equals(
                        String.valueOf(Process.myPid()));
                i++;
                if (i + 1 < seg.length
                        && "task".equals(seg[i])
                        && isDigits(seg[i + 1])) {
                    i += 2;
                }
                if (i < seg.length && "root".equals(seg[i])) {
                    String rest = joinSeg(seg, i + 1);
                    return rest.isEmpty() ? "/" : rest;
                }
                if (i < seg.length && "cwd".equals(seg[i])) {
                    if (!mine) {
                        // Another process's cwd can point
                        // anywhere; never guess it.
                        return sink;
                    }
                    String dir = System.getProperty("user.dir");
                    if (dir == null || dir.isEmpty()) {
                        return sink;
                    }
                    return dir + joinSeg(seg, i + 1);
                }
            }
            return null;
        }
        // Shared-storage aliases of the host user's primary.
        if (("sdcard".equals(seg[0]) && seg.length >= 1)
                || ("mnt".equals(seg[0]) && seg.length >= 2
                        && "sdcard".equals(seg[1]))) {
            int from = "sdcard".equals(seg[0]) ? 1 : 2;
            return emulated + joinSeg(seg, from);
        }
        if ("storage".equals(seg[0])) {
            if (seg.length == 1) {
                return sink;
            }
            if ("self".equals(seg[1])) {
                if (seg.length >= 3
                        && "primary".equals(seg[2])) {
                    return emulated + joinSeg(seg, 3);
                }
                return sink;
            }
            if ("sdcard0".equals(seg[1])) {
                return emulated + joinSeg(seg, 2);
            }
            if ("emulated".equals(seg[1])) {
                if (seg.length == 2) {
                    return sink;
                }
                if ("legacy".equals(seg[2])) {
                    return emulated + joinSeg(seg, 3);
                }
                if (isDigits(seg[2])
                        && !seg[2].equals(
                                String.valueOf(host))) {
                    return sink;
                }
                return null;
            }
            // Removable volume: only the own package's
            // Android/{data,obb,media} may pass; the rest
            // of a real card is not the clone's storage.
            if (seg.length >= 5 && "Android".equals(seg[2])
                    && ("data".equals(seg[3])
                            || "obb".equals(seg[3])
                            || "media".equals(seg[3]))
                    && isScopePkg(seg[4], ownPkg)) {
                return null;
            }
            return sink;
        }
        if ("mnt".equals(seg[0]) && seg.length >= 2) {
            if ("media_rw".equals(seg[1])) {
                return sink;
            }
            if ("user".equals(seg[1])
                    || "user_de".equals(seg[1])
                    || "pass_through".equals(seg[1])
                    || "androidwritable".equals(seg[1])) {
                if (seg.length < 3 || !isDigits(seg[2])
                        || !seg[2].equals(
                                String.valueOf(host))) {
                    return sink;
                }
                if (seg.length >= 5
                        && "emulated".equals(seg[3])) {
                    return seg[4].equals(String.valueOf(host))
                            ? emulated + joinSeg(seg, 5)
                            : sink;
                }
                if (seg.length >= 5 && "self".equals(seg[3])
                        && "primary".equals(seg[4])) {
                    return emulated + joinSeg(seg, 5);
                }
                if (seg.length >= 4
                        && "primary".equals(seg[3])) {
                    return emulated + joinSeg(seg, 4);
                }
                return sink;
            }
            if ("runtime".equals(seg[1])) {
                // /mnt/runtime/<view>/emulated/<n>/...
                if (seg.length >= 5
                        && "emulated".equals(seg[3])) {
                    return seg[4].equals(String.valueOf(host))
                            ? emulated + joinSeg(seg, 5)
                            : sink;
                }
                if (seg.length >= 5 && "self".equals(seg[3])
                        && "primary".equals(seg[4])) {
                    return emulated + joinSeg(seg, 5);
                }
                if (seg.length >= 4
                        && "sdcard".equals(seg[3])) {
                    return emulated + joinSeg(seg, 4);
                }
                return sink;
            }
            if ("expand".equals(seg[1]) && seg.length >= 4) {
                // Adopted storage: .../user/<n>/<pkg>/... is
                // /data/user/<n>/<pkg>, .../media/<n>/... is
                // shared storage of user <n>.
                if ("user".equals(seg[3]) && seg.length >= 6) {
                    return "/data/user/" + seg[4] + "/" + seg[5]
                            + joinSeg(seg, 6);
                }
                if ("media".equals(seg[3]) && seg.length >= 5) {
                    return "/data/media/" + seg[4]
                            + joinSeg(seg, 5);
                }
                return sink;
            }
            return null;
        }
        if ("data".equals(seg[0])) {
            String virtual = virtualRootPath();
            if (seg.length == 1) {
                return virtual == null ? sink
                        : virtual + "/data";
            }
            if ("media".equals(seg[1])) {
                if (seg.length >= 3 && isDigits(seg[2])) {
                    return seg[2].equals(String.valueOf(host))
                            ? emulated + joinSeg(seg, 3)
                            : sink;
                }
                if (seg.length >= 4 && "obb".equals(seg[2])) {
                    return isScopePkg(seg[3], ownPkg)
                            ? null : sink;
                }
                return sink;
            }
            if ("user".equals(seg[1])
                    || "user_de".equals(seg[1])) {
                boolean de = "user_de".equals(seg[1]);
                if (seg.length == 2) {
                    return virtual == null ? sink
                            : virtual + "/data/" + seg[1];
                }
                if (!isDigits(seg[2]) || !seg[2].equals(
                        String.valueOf(host))) {
                    return sink;
                }
                if (seg.length == 3) {
                    return virtual == null ? sink
                            : virtual + "/data/" + seg[1] + "/"
                                    + userId;
                }
                if (seg[3].equals(ownPkg)) {
                    return null;
                }
                // Patch 162: WebView data/cache/prefs live
                // under the HOST data dir with a per-clone
                // suffix (setDataDirectorySuffix
                // "<uid>:<pkg>:<proc>"), so the scope sink
                // broke Chromium startup (webview_data.lock
                // ENOTDIR, Diagnostics #26). Rewrite only this
                // clone's own suffix into its virtual data
                // dir; other uid/package suffixes still sink
                // below. user_de gets no exemption. Native
                // mirror: IO.cpp resolveAliasRoot.
                if (!de && seg[3].equals(hostPackage())) {
                    String own = userId + ":" + ownPkg + ":";
                    if (seg.length >= 5
                            && seg[4].startsWith(
                                    "app_webview_" + own)) {
                        return virtual == null ? sink
                                : virtual + "/data/user/" + userId
                                        + "/" + ownPkg
                                        + joinSeg(seg, 4);
                    }
                    if (seg.length >= 6
                            && "cache".equals(seg[4])
                            && seg[5].startsWith(
                                    "webview_" + own)) {
                        return virtual == null ? sink
                                : virtual + "/data/user/" + userId
                                        + "/" + ownPkg
                                        + joinSeg(seg, 4);
                    }
                    if (seg.length == 5
                            && "shared_prefs".equals(seg[4])) {
                        // Only the exact prefs file (+.bak)
                        // below; the shared_prefs dir itself
                        // stays sunk.
                        return sink;
                    }
                    if (seg.length == 6
                            && "shared_prefs".equals(seg[4])
                            && ("WebViewChromiumPrefs.xml"
                                            .equals(seg[5])
                                    || "WebViewChromiumPrefs.xml.bak"
                                            .equals(seg[5])
                                    // Patch220Fix1: WebView origin
                                    // prefs same own-clone file,
                                    // was sunk -> ENOENT spam and
                                    // origin state never saved.
                                    || "AwOriginVisitLoggerPrefs.xml"
                                            .equals(seg[5])
                                    || "AwOriginVisitLoggerPrefs.xml.bak"
                                            .equals(seg[5])
                                    || seg[5].startsWith(
                                            "WebViewProfilePrefsDefault_"
                                                    + own))) {
                        return virtual == null ? sink
                                : virtual + "/data/user/" + userId
                                        + "/" + ownPkg
                                        + joinSeg(seg, 4);
                    }
                }
                if (isScopePkg(seg[3], ownPkg)
                        && virtual != null) {
                    // Scoped module: real spelling maps to
                    // its virtual data dir, never the real
                    // package dir.
                    return virtual + "/data/" + seg[1] + "/"
                            + userId + "/" + seg[3]
                            + joinSeg(seg, 4);
                }
                // Host package beside blackbox, and every
                // real other package: sink. (The blackbox
                // subtree itself was scope-checked before
                // this alias step and never reaches here.)
                return sink;
            }
            if ("data".equals(seg[1])) {
                if (seg.length == 2) {
                    return virtual == null ? sink
                            : virtual + "/data/user/" + userId;
                }
                if (seg[2].equals(ownPkg)) {
                    return null;
                }
                if (isScopePkg(seg[2], ownPkg)
                        && virtual != null) {
                    return virtual + "/data/user/" + userId
                            + "/" + seg[2] + joinSeg(seg, 3);
                }
                // Patch225: /data/data/<host>/app_webview_*
                // spelling of the Patch162 host-dir WebView
                // tree. canonicaliseAliasAware normally
                // expands /data/data to /data/user/<host>
                // first, but a path reaching resolveAliasRoot
                // unexpanded (redirect-result re-check, fd/
                // dirfd-relative joins) sank here while the
                // /data/user spelling rewrote to virtual:
                // split WebView storage. Rewrite ONLY this
                // clone's own suffix (app_webview/cache/
                // WebView prefs, same set as the /data/user
                // branch above) into its virtual data dir;
                // the host's own app_webview and every other
                // uid/package suffix still sink. Native
                // mirror: IO.cpp resolveAliasRoot.
                if (seg[2].equals(hostPackage())) {
                    String own225 = userId + ":" + ownPkg + ":";
                    if (seg.length >= 4
                            && seg[3].startsWith(
                                    "app_webview_" + own225)) {
                        return virtual == null ? sink
                                : virtual + "/data/user/" + userId
                                        + "/" + ownPkg
                                        + joinSeg(seg, 3);
                    }
                    if (seg.length >= 5
                            && "cache".equals(seg[3])
                            && seg[4].startsWith(
                                    "webview_" + own225)) {
                        return virtual == null ? sink
                                : virtual + "/data/user/" + userId
                                        + "/" + ownPkg
                                        + joinSeg(seg, 3);
                    }
                    if (seg.length == 5
                            && "shared_prefs".equals(seg[3])
                            && ("WebViewChromiumPrefs.xml"
                                            .equals(seg[4])
                                    || "WebViewChromiumPrefs.xml.bak"
                                            .equals(seg[4])
                                    || "AwOriginVisitLoggerPrefs.xml"
                                            .equals(seg[4])
                                    || "AwOriginVisitLoggerPrefs.xml.bak"
                                            .equals(seg[4])
                                    || seg[4].startsWith(
                                            "WebViewProfilePrefsDefault_"
                                                    + own225))) {
                        return virtual == null ? sink
                                : virtual + "/data/user/" + userId
                                        + "/" + ownPkg
                                        + joinSeg(seg, 3);
                    }
                }
                return sink;
            }
            if ("app".equals(seg[1]) && seg.length == 3
                    && isScopePkg(seg[2], ownPkg)) {
                // Exact own app dir (the rule key carries a
                // trailing slash for the sibling guard).
                return virtual == null ? sink
                        : virtual + "/data/app/" + seg[2];
            }
            return null;
        }
        return null;
    }

    /**
     * Scope + alias decision for one canonical absolute
     * path. Returns the path to use when it is decided
     * (own scope canonical, or the sink), or null when no
     * scope/alias rule decides and the redirect rules (or
     * pass-through) still have to run on {@code holder[0]},
     * which this may have rewritten through an alias.
     */
    private static final ThreadLocal<Boolean> sResolvingLink =
            new ThreadLocal<Boolean>();

    // Patch 156: bounded verdict cache (10s TTL) — realpath
    // on every own-scope IO serialized Flutter file access
    // and lagged the clone (Diagnostics #21).
    private static final java.util.concurrent.ConcurrentHashMap<
            String, long[]> sLinkVerdictCache =
            new java.util.concurrent.ConcurrentHashMap<String, long[]>();

    private static boolean symlinkEscapesScope(String current,
            String ownPkg, int userId) {
        if (Boolean.TRUE.equals(sResolvingLink.get())) {
            return false;
        }
        // Patch 163 step 3b: no verdict cache. A cached pass
        // let a swapped symlink escape for 10s.
        return symlinkEscapesScopeUncached(
                current, ownPkg, userId);
    }

    /** Patch 163: symlink target outside scope passes only
     * for a real library file under a system lib dir, or
     * the clone's own /data/app dir. build.prop and every
     * other system file sink. */
    private static boolean isLegitLibTarget(String resolved,
            String ownPkg) {
        if (resolved == null) {
            return false;
        }
        if (ownPkg != null
                && (resolved.equals("/data/app/" + ownPkg)
                        || resolved.startsWith(
                                "/data/app/" + ownPkg + "/"))) {
            return true;
        }
        if (ownPkg != null
                && resolved.startsWith(
                        "/data/app/" + ownPkg + "-")) {
            // Install dir hash suffix ends with ==; a
            // sibling package com.foo-evil has no ==.
            String rest = resolved.substring(
                    ("/data/app/" + ownPkg + "-").length());
            int slash = rest.indexOf('/');
            String segment = slash < 0 ? rest
                    : rest.substring(0, slash);
            if (segment.endsWith("==")) {
                return true;
            }
        }
        if (ownPkg != null && resolved.matches(
                "/data/app/~~[^/]+==/"
                        + java.util.regex.Pattern.quote(ownPkg)
                        + "-[^/]+==(/.*)?")) {
            return true;
        }
        boolean systemRoot = resolved.startsWith("/system/")
                || resolved.startsWith("/apex/")
                || resolved.startsWith("/vendor/")
                || resolved.startsWith("/product/")
                || resolved.startsWith("/system_ext/")
                || resolved.startsWith("/odm/");
        if (!systemRoot) {
            return false;
        }
        boolean libDir = resolved.contains("/lib/")
                || resolved.contains("/lib64/");
        boolean libFile = resolved.endsWith(".so")
                || resolved.matches(".*\\.so\\.[0-9]+");
        return libDir && libFile;
    }

    private static boolean symlinkEscapesScopeUncached(
            String current, String ownPkg, int userId) {
        try {
            sResolvingLink.set(Boolean.TRUE);
            String resolved = new java.io.File(current)
                    .getCanonicalPath();
            if (resolved == null || resolved.equals(current)) {
                return false;
            }
            // Alias-aware: resolved external storage may spell
            // /mnt/user/0/... or /storage/self/primary for the
            // same own files; canonicalise before verdict so
            // own external files do not false-sink.
            String aliasResolved = canonicaliseAliasAware(
                    resolved, ownPkg, userId);
            String check = aliasResolved == null
                    ? resolved : aliasResolved;
            Boolean verdict = blackboxScopeVerdict(
                    check, ownPkg, userId);
            if (verdict != null) {
                return !verdict.booleanValue();
            }
            // Outside blackbox roots: read-only system targets
            // are legit lib symlinks; anything else (host data,
            // another app, real storage) is an escape.
            return !isLegitLibTarget(resolved, ownPkg);
        } catch (Throwable ignored) {
            // Doubt = block.
            return true;
        } finally {
            sResolvingLink.set(Boolean.FALSE);
        }
    }

    private static String scopeAliasDecision(String canonical,
            String ownPkg, int userId, String[] holder) {
        String current = canonical;
        for (int step = 0; step < 6; step++) {
            Boolean verdict = blackboxScopeVerdict(
                    current, ownPkg, userId);
            if (verdict != null) {
                holder[0] = current;
                if (!verdict.booleanValue()) {
                    return blockedSink(ownPkg, userId);
                }
                // Patch 152: symlink inside own scope pointing
                // out. Resolve the real target and re-check:
                // out-of-scope target sinks, system read-only
                // targets (lib symlinks) pass.
                if (symlinkEscapesScope(current, ownPkg, userId)) {
                    // Patch 165: do not mark here. The caller
                    // marks once, after the host-code exemption
                    // decision, so exempt host IO is not counted
                    // as blocked and one guest block is not
                    // counted under two detail keys.
                    if (holder.length > 1) {
                        holder[1] = "symlink";
                    }
                    return blockedSink(ownPkg, userId);
                }
                return current;
            }
            String resolved = resolveAliasRoot(
                    current, ownPkg, userId);
            if (resolved == null) {
                holder[0] = current;
                return null;
            }
            if (resolved.equals(blockedSink(ownPkg, userId))) {
                holder[0] = current;
                // Patch 165: reason only; redirectCanonical
                // marks once after the host-code exemption
                // check (previously this mark fired even for
                // exempt host IO, inflating the blocked count
                // into the thousands, and guest alias blocks
                // were counted again under "user=" there).
                if (holder.length > 1) {
                    holder[1] = "alias root";
                }
                return resolved;
            }
            String normalised = canonicaliseAliasAware(
                    resolved, ownPkg, userId);
            current = normalised == null ? resolved
                    : normalised;
        }
        holder[0] = current;
        return blockedSink(ownPkg, userId);
    }

    /**
     * Canonicalise, scope-check, then redirect. Shared by
     * both redirectPath spellings; ruleMap null = the
     * installed redirect map.
     */
    private static final ThreadLocal<Boolean> sInternalResolve =
            new ThreadLocal<Boolean>();

    private static boolean isOwnMaps(String canonical) {
        // Patch164: own pid only, not any pid's maps.
        return canonical.equals("/proc/self/maps")
                || canonical.equals("/proc/thread-self/maps")
                || canonical.equals("/proc/"
                        + android.os.Process.myPid() + "/maps")
                || canonical.matches(
                        "/proc/self/task/[0-9]+/maps");
    }

    // Patch179-182: Chromium renderer sandbox opens /proc/
    // itself (proc_util OpenProc), then own fd/task/fdinfo;
    // default-deny
    // ENOENT there aborts the renderer (white screen,
    // diagnostics __15). Own-process fd/exe are not identity.
    private static boolean isOwnProcFdExe(String canonical) {
        int pid = android.os.Process.myPid();
        // Patch188: fd/fdinfo/exe-open closed (Patch187
        // markers, log __20: only /proc and task exercised).
        return canonical.equals("/proc")
                || canonical.equals("/proc/self/task")
                || canonical.matches("/proc/self/task/[0-9]+")
                || canonical.matches(
                        "/proc/self/task/[0-9]+/stat")
                || canonical.equals("/proc/" + pid + "/task")
                || canonical.matches(
                        "/proc/" + pid + "/task/[0-9]+")
                || canonical.matches(
                        "/proc/" + pid + "/task/[0-9]+/stat");
    }

    private String redirectCanonical(String path,
            Map<String, String> ruleMap) {
        String ownPkg = ownPackage();
        int userId = BActivityThread.getUserId();
        String canonical = path;
        boolean relative = !path.startsWith("/");
        if (relative && ownPkg != null) {
            // Patch136 gap3: EVERY relative Java path is
            // resolved against user.dir for the scope/rule
            // decision, not only the spellings that look
            // sensitive -- "Android/data/<other>/x" from an
            // external-storage cwd, or "1/<other>/x" from
            // data/user, escaped before. A relative path
            // that decides nothing keeps its original
            // spelling below.
            String normalised = canonicaliseAliasAware(
                    path, ownPkg, userId);
            if (normalised == null) {
                if (path.equals("..")
                        || path.startsWith("../")
                        || path.contains("/../")
                        || path.endsWith("/..")) {
                    return sinkOrHostExempt(path, ownPkg, userId);
                }
                return path;
            }
            canonical = normalised;
        } else if (ownPkg != null && needsAliasWalk(path)) {
            // Hot path: a plain absolute path with no alias
            // root and no dot segment is already canonical;
            // only alias/dot spellings pay the walk.
            String normalised = canonicaliseAliasAware(
                    path, ownPkg, userId);
            if (normalised != null) {
                canonical = normalised;
            }
        } else if (needsNormalise(path)) {
            String normalised = normaliseForMatch(path);
            if (normalised != null) {
                canonical = normalised;
            }
        }
        // Patch196: vcam module injection dir under host
        // cache was scope-sunk (log __26). When a scoped
        // Xposed module is loaded, map that one named dir
        // into the guest virtual cache; host cache stays
        // isolated otherwise.
        if (ownPkg != null && !sScopeExtraPkgs.isEmpty()
                && canonical.contains(
                        "/cache/camera2_injection")) {
            int idx196 = canonical.indexOf(
                    "/cache/camera2_injection");
            String mapped196 = BEnvironment
                    .getDataDir(ownPkg, userId)
                    .getAbsolutePath()
                    + canonical.substring(idx196);
            Patch126Marker.mark("VcamInjection.redirected",
                    "PROFILE", "camera2_injection -> virtual");
            canonical = mapped196;
        }
        if (ownPkg != null && canonical.startsWith("/")) {
            String[] holder = new String[]{canonical, null};
            String decided = scopeAliasDecision(
                    canonical, ownPkg, userId, holder);
            canonical = holder[0];
            if (decided != null) {
                if (decided.equals(blockedSink(ownPkg, userId))) {
                    // Patch 137 step 1: trusted host code gets
                    // its original spelling back (diagnostics,
                    // HookHealth, chook_disable, profile prefs);
                    // guest code stays sunk and is marked.
                    if (isHostCodeCaller()) {
                        return path;
                    }
                    if ("symlink".equals(holder[1])) {
                        Patch126Marker.mark(
                                "BlackboxScope.symlink", "EMPTY",
                                "user=" + userId + " path="
                                        + canonical);
                    } else {
                        Patch126Marker.mark(
                                "BlackboxScope.blocked", "EMPTY",
                                (holder[1] == null ? ""
                                        : holder[1] + " ")
                                        + "user=" + userId
                                        + " path=" + canonical);
                    }
                }
                return decided;
            }
        }
        String key = mTrieTree.searchBoundary(canonical);
        if (!TextUtils.isEmpty(key)
                && boundaryMatch(key, canonical)) {
            String target = ruleMap == null
                    ? mRedirectMap.get(key) : ruleMap.get(key);
            if (target == null) {
                return path;
            }
            String result = target
                    + canonical.substring(key.length());
            if (!result.equals(canonical)
                    && needsNormalise(result)) {
                String normalised = normaliseForMatch(result);
                if (normalised != null) {
                    result = normalised;
                }
            }
            if (ownPkg != null) {
                String[] holder = new String[]{result, null};
                String decided = scopeAliasDecision(
                        result, ownPkg, userId, holder);
                if (decided != null) {
                    // No host exemption here: a redirect RULE
                    // whose target lands out of scope is a
                    // configuration error and stays fail-closed
                    // for every caller (Patch 137 step 1).
                    if (decided.equals(
                            blockedSink(ownPkg, userId))) {
                        Patch126Marker.mark(
                                "BlackboxScope.blocked", "EMPTY",
                                "redirect target user=" + userId
                                        + " path=" + canonical);
                    }
                    return decided;
                }
                result = holder[0];
            }
            if (!canonical.equals(path)) {
                Patch126Marker.mark("PathNorm.redirected",
                        "PROFILE", "prefix after normalise");
            }
            return result;
        }
        // Patch 163 step 3c: /proc, /sys and *.prop are
        // default-deny. Only exact fake redirect rules
        // above pass; every other spelling sinks.
        // /proc/self/maps stays real: Pine initialize
        // fopens it and aborts on null FILE* (Diagnostics
        // #29 SIGABRT). Declared residual.
        if (ownPkg != null
                && !isOwnMaps(canonical)
                && !isOwnProcFdExe(canonical)
                && !Boolean.TRUE.equals(sInternalResolve.get())
                && (canonical.equals("/proc")
                        || canonical.startsWith("/proc/")
                        || canonical.equals("/sys")
                        || canonical.startsWith("/sys/")
                        || canonical.endsWith(".prop"))) {
            if (isHostCodeCaller()) {
                return path;
            }
            // Patch 171: exact path in the marker, so each
            // unknown /proc//sys key is its own counted line
            // instead of one anonymous aggregate.
            Patch126Marker.mark("ProcSys.blocked", "EMPTY",
                    "user=" + userId + " path=" + canonical);
            return blockedSink(ownPkg, userId);
        }
        // No rule: an alias-rewritten absolute path stands
        // (it names the same file canonically); a plain
        // relative path that decided nothing keeps its
        // original spelling and cwd semantics.
        if (!relative && !canonical.equals(path)) {
            return canonical;
        }
        return path;
    }

    /**
     * Patch136 gap3: Os.*at relative path. A relative path
     * in libcore Os resolves against the real cwd (or the
     * dirfd), not user.dir, so resolve it against
     * /proc/self/cwd (AT_FDCWD) or /proc/self/fd/<dirfd>
     * first, then run the same scope/alias/rule decision.
     * An unresolvable base (deleted dir) with a .. escape
     * fails closed to the sink; a plain child of a held
     * dirfd keeps its original spelling.
     */
    public String redirectPathAt(int dirfd, String path) {
        if (TextUtils.isEmpty(path) || path.startsWith("/")) {
            return redirectPath(path);
        }
        String ownPkg = ownPackage();
        if (ownPkg == null) {
            return path;
        }
        int userId = BActivityThread.getUserId();
        String base = null;
        try {
            String link = dirfd == -100 ? "/proc/self/cwd"
                    : "/proc/self/fd/" + dirfd;
            String canonical;
            try {
                sInternalResolve.set(Boolean.TRUE);
                canonical = new File(link).getCanonicalPath();
            } finally {
                sInternalResolve.set(Boolean.FALSE);
            }
            if (canonical != null && canonical.startsWith("/")
                    && !canonical.endsWith(" (deleted)")) {
                base = canonical;
            }
        } catch (Throwable ignored) {
        }
        if (base == null) {
            if (path.equals("..") || path.startsWith("../")
                    || path.contains("/../")
                    || path.endsWith("/..")) {
                return sinkOrHostExempt(path, ownPkg, userId);
            }
            return path;
        }
        return redirectPath(base + "/" + path);
    }

    public String redirectPath(String path) {
        if (TextUtils.isEmpty(path))
            return path;
        return redirectCanonical(path, null);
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
        return redirectCanonical(path, rule);
    }

    public File redirectPath(File path, Map<String, String> rule) {
        if (path == null)
            return null;
        String pathStr = path.getAbsolutePath();
        return new File(redirectPath(pathStr, rule));
    }

    // 由于正常情况Application已完成重定向，以下重定向是怕代码写死。
    public void enableRedirect(Context context) {
        enableRedirect(context, null);
    }

    /**
     * Register the core redirects for one guest. The guest
     * identity comes from the caller's ApplicationInfo, NOT
     * from context.getPackageName(): in a BAppClient slot
     * process the package context can still answer the host
     * package, and deriving the rule keys from it registered
     * every core rule under the wrong package -- the guest's
     * /data/user/<host>/<guest> prefix then had no reverse
     * redirect at all ("reverse redirect missing", the
     * DataPath probe failure), while the rule count still
     * looked healthy. The data-dir target likewise comes
     * from the guest record and is recomputed from the
     * virtual storage root when it is missing or is the
     * fake-looking /data/user/<host>/<guest> spelling itself
     * (an identity rule would map the probe to itself).
     */
    public void enableRedirect(Context context,
            ApplicationInfo guestInfo) {
        Map<String, String> rule = new LinkedHashMap<>();
        Set<String> blackRule = new HashSet<>();
        String coreFakeDataDir = null;
        String packageName = guestInfo != null
                && guestInfo.packageName != null
                && !guestInfo.packageName.isEmpty()
                ? guestInfo.packageName
                : context.getPackageName();

        try {
            ApplicationInfo packageInfo = guestInfo != null
                    && packageName.equals(guestInfo.packageName)
                    ? guestInfo
                    : BlackBoxCore.getBPackageManager().getApplicationInfo(packageName, PackageManager.GET_META_DATA, BActivityThread.getUserId());
            int systemUserId = BlackBoxCore.getHostUserId();
            String fakeDataDir = String.format(
                    "/data/user/%d/%s", systemUserId, packageName);
            String realDataDir = packageInfo.dataDir;
            if (realDataDir == null || realDataDir.isEmpty()
                    || realDataDir.equals(fakeDataDir)
                    || realDataDir.equals(
                            "/data/data/" + packageName)) {
                realDataDir = BEnvironment.getDataDir(
                        packageName, BActivityThread.getUserId())
                        .getAbsolutePath();
            }
            String nativeLibraryDir = packageInfo.nativeLibraryDir;
            if (nativeLibraryDir == null
                    || nativeLibraryDir.isEmpty()) {
                nativeLibraryDir = BEnvironment
                        .getAppLibDir(packageName)
                        .getAbsolutePath();
            }
            rule.put(String.format("/data/data/%s/lib", packageName), nativeLibraryDir);
            rule.put(String.format("/data/user/%d/%s/lib", systemUserId, packageName), nativeLibraryDir);

            rule.put(String.format("/data/data/%s", packageName), realDataDir);
            rule.put(fakeDataDir, realDataDir);
            coreFakeDataDir = fakeDataDir;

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
                    String pkg = packageName;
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
        // Patch136 gap3: publish the own scope to Java and
        // native before enableIO installs the hooks, so the
        // first guest IO is already scope-checked. Scoped
        // Xposed modules (vcam) share the scope for their
        // data/prefs; a module query failure leaves them
        // out (their prefs blocked fail-safe, launch/call
        // untouched) and is marked, never silent.
        //
        // Patch136 scope-publish fail-closed: the publish
        // itself is NOT fail-safe to skip. Before, a throw
        // here (or native silently leaving the scope unset
        // on an empty required field) only marked
        // BlackboxScope.fallback/REAL, enableIO still ran,
        // the health record below still wrote OK, and the
        // clone launched with native IO scope-unchecked --
        // other clones' data reachable by native path. Now
        // a false return or any throw records the critical
        // fake.IOCore.enableRedirect key FAILED (the record
        // below must not overwrite it with OK), so
        // Patch132Gate blocks the guest-main launch before
        // makeApplication with its error screen + marker.
        // Secondary guest processes keep the Patch 133
        // warning-only rule there (marker + diary, not
        // killed); the main clone does not launch.
        boolean scopePublished = false;
        String scopeFailure = null;
        try {
            int userId = BActivityThread.getUserId();
            Set<String> extra = new HashSet<String>();
            try {
                for (top.niunaijun.blackbox.entity.pm
                        .InstalledModule module
                        : BlackBoxCore.get()
                                .getInstalledXPModules()) {
                    if (module != null && module.enable
                            && module.packageName != null
                            && top.niunaijun.blackbox.fake
                                    .frameworks.BXposedManager
                                    .get().isModuleScoped(
                                            module.packageName,
                                            userId, packageName)) {
                        extra.add(module.packageName);
                    }
                }
            } catch (Throwable e) {
                Patch126Marker.mark("BlackboxScope.fallback",
                        "EMPTY", "module scope query failed: "
                                + e.getClass().getSimpleName());
            }
            setScopeExtraPkgs(extra);
            clearBlockedSink(packageName, userId);
            scopePublished = NativeCore.setIOScope(
                    BEnvironment.getVirtualRoot()
                            .getAbsolutePath(),
                    BEnvironment.getExternalVirtualRoot()
                            .getAbsolutePath(),
                    userId, packageName,
                    extra.toArray(new String[0]),
                    blockedSink(packageName, userId),
                    BActivityThread.getAppPid(),
                    hostUserId(), hostPackage());
            if (scopePublished) {
                Patch126Marker.mark("BlackboxScope.served",
                        "PROFILE", "user=" + userId
                                + " extraPkgs=" + extra.size());
            } else {
                scopeFailure = "native setIOScope returned false";
            }
        } catch (Throwable e) {
            // Includes UnsatisfiedLinkError (mismatched .so
            // without the boolean setIOScope) and any
            // BEnvironment/userId failure before the call.
            scopeFailure = e.getClass().getSimpleName();
        }
        if (!scopePublished) {
            // Fail closed: no scoped-module extras stay
            // published on the Java side either (a reused
            // slot must not keep the previous guest's), mark
            // it, and fail the gate-critical key. enableIO
            // below still installs the redirect rules/hooks
            // the gate and secondary-warning path rely on,
            // but no guest-main code runs: the gate stops
            // the clone before makeApplication.
            try {
                setScopeExtraPkgs(null);
            } catch (Throwable ignored) {
            }
            Patch126Marker.mark("BlackboxScope.blocked",
                    "EMPTY", "scope publish failed, gate blocks"
                            + " launch: " + scopeFailure);
            try {
                top.niunaijun.blackbox.app.HookHealth.record(
                        "fake.IOCore.enableRedirect",
                        top.niunaijun.blackbox.app.HookHealth
                                .STATUS_FAILED,
                        "native IO scope publish failed ("
                                + scopeFailure + "); clone must"
                                + " not launch scope-unchecked");
            } catch (Throwable ignored) {
            }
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
                // just because some rules were built. Patch136:
                // a native scope-publish failure recorded FAILED
                // above is kept the same way, so the gate sees
                // it and blocks the launch.
            } else if (rule.isEmpty()) {
                top.niunaijun.blackbox.app.HookHealth.record(
                        "fake.IOCore.enableRedirect",
                        top.niunaijun.blackbox.app.HookHealth.STATUS_FAILED,
                        "no redirect rules built");
            } else {
                // Runtime evidence (2026-12-31 diagnostics):
                // rule count and pkg were correct yet the
                // DataPath probe found no exact rule for the
                // fake data dir. Record whether the core rule
                // is actually registered at this point, so
                // the next export proves whether it vanished
                // inside enableRedirect or afterwards.
                String dataRule = coreFakeDataDir != null
                        && redirectTargetFor(coreFakeDataDir) != null
                        ? "present" : "ABSENT";
                top.niunaijun.blackbox.app.HookHealth.recordOk(
                        "fake.IOCore.enableRedirect",
                        rule.size() + " redirect rules installed"
                                + " pkg=" + packageName
                                + " dataRule=" + dataRule);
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
