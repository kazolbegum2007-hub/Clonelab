package top.niunaijun.blackbox.fake.service.libcore;

import android.os.Process;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import black.libcore.io.BRLibcore;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.app.HookAudit;
import top.niunaijun.blackbox.app.LiveTrace;
import top.niunaijun.blackbox.core.IOCore;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Reflector;

/**
 * Created by Milk on 4/9/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class OsStub extends ClassInvocationStub {
    public static final String TAG = "OsStub";
    private Object mBase;

    /**
     * Patch 41: the ORIGINAL path of the stat call in flight on this
     * thread. invoke() redirects paths before the hook runs, so the
     * stat hook only ever sees the redirected path — the original is
     * stashed here so a FAILED stat can log what the app actually
     * asked for. Set and cleared per call; never leaks across calls.
     */
    private static final ThreadLocal<String> sStatOrigPath = new ThreadLocal<String>();

    /**
     * Patch 46: per-(method, path) first-sight gate for shared-path
     * logging (recordSharedAccess). Static = per-process: each clone
     * process has its own map, so a path logs once per clone process.
     * HookAudit's own dedup is keyed user|pkg|api and cannot dedup
     * per path, so this map is the real flood guard.
     */
    private static final ConcurrentHashMap<String, Boolean> sSeenSharedAccess =
            new ConcurrentHashMap<String, Boolean>();

    // Patch 101: cap for sSeenSharedAccess, same 1000-entry clear
    // as HookAudit's MAX_DEDUP_ENTRIES (P95 precedent). Clearing
    // only resets the first-sight window: the next call for a key
    // writes one audit line again, as if first seen.
    private static final int MAX_SEEN_SHARED_ACCESS = 1000;

    /**
     * Patch 46: shared-storage prefixes — paths OUTSIDE the virtual
     * data dir where a clone could read another app's / shared files.
     * "/storage/emulated/0" already covers Download, Android/media
     * and Android/obb under it; "/sdcard" covers the same trees via
     * the sdcard symlink; "/data/media" is the same physical storage
     * reached by its raw path; "/storage/self" is the per-process
     * view of primary storage. A path matches when it IS a prefix
     * or lives directly under one (prefix + "/").
     */
    private static final String[] SHARED_PREFIXES = {
            "/sdcard",
            "/storage/emulated/0",
            "/storage/self",
            "/data/media",
    };

    /**
     * Patch 46: true iff this absolute path is a shared-outside
     * path worth logging. The virtual data dir itself
     * (".../blackbox/data/...") is never shared evidence, and the
     * clone's OWN external data/obb dir
     * (/sdcard/Android/data/&lt;ownPkg&gt;, /sdcard/Android/obb/&lt;ownPkg&gt;
     * and their /data/media/0/... mirrors) is its own data, not a
     * cross-app read — both are excluded as noise.
     */
    private static boolean isSharedOutsidePath(String path) {
        if (path == null || !path.startsWith("/")) {
            return false;
        }
        if (path.contains("/blackbox/data/")) {
            return false;
        }
        boolean shared = false;
        for (int i = 0; i < SHARED_PREFIXES.length; i++) {
            String prefix = SHARED_PREFIXES[i];
            if (path.equals(prefix) || path.startsWith(prefix + "/")) {
                shared = true;
                break;
            }
        }
        if (!shared) {
            return false;
        }
        return !isOwnExternalAppDir(path);
    }

    /** Patch 46: true iff the path is the clone's own external data/obb dir. */
    private static boolean isOwnExternalAppDir(String path) {
        try {
            String pkg = BActivityThread.getAppPackageName();
            if (pkg == null || pkg.length() == 0) {
                return false;
            }
            return path.contains("/Android/data/" + pkg + "/")
                    || path.endsWith("/Android/data/" + pkg)
                    || path.contains("/Android/obb/" + pkg + "/")
                    || path.endsWith("/Android/obb/" + pkg);
        } catch (Throwable ignored) {
            return false;
        }
    }


    /**
     * Patch136 gap3: libcore Os path-argument positions.
     * invoke() used to redirect only absolute String args,
     * so a relative Os.open("Android/data/<other>/x") or
     * Os.openat(dirfd, "../<other>/x") reached the real
     * file untouched. Returns the dirfd governing arg i
     * (AT_FDCWD for a plain relative path), or null when
     * arg i is not a path argument of this method (setenv
     * names/values, hostnames etc. are never rewritten).
     */
    private static Integer pathArgDirfd(String methodName,
            Object[] args, int i) {
        if (methodName == null) {
            return null;
        }
        // *at family: (dirfd, path, ...) and the two-dirfd
        // forms linkat/renameat/renameat2
        // (olddirfd, old, newdirfd, new, ...), symlinkat
        // (old, newdirfd, new).
        if ("faccessat".equals(methodName)
                || "fchmodat".equals(methodName)
                || "fchownat".equals(methodName)
                || "mkdirat".equals(methodName)
                || "mknodat".equals(methodName)
                || "openat".equals(methodName)
                || "readlinkat".equals(methodName)
                || "unlinkat".equals(methodName)
                || "utimensat".equals(methodName)
                || "fstatat".equals(methodName)
                || "statat".equals(methodName)) {
            return i == 1 && args[0] instanceof Integer
                    ? (Integer) args[0] : null;
        }
        if ("linkat".equals(methodName)
                || "renameat".equals(methodName)
                || "renameat2".equals(methodName)) {
            if (i == 1 && args[0] instanceof Integer) {
                return (Integer) args[0];
            }
            if (i == 3 && args[2] instanceof Integer) {
                return (Integer) args[2];
            }
            return null;
        }
        if ("symlinkat".equals(methodName)) {
            // Arg 0 is the link target text, relative to
            // the link's own directory, not the cwd: a
            // relative target is left alone (the documented
            // own-scope symlink limit); an absolute target
            // is still redirected by the caller.
            return i == 2 && args[1] instanceof Integer
                    ? (Integer) args[1] : null;
        }
        // Plain path methods: path at 0, second path at 1
        // for the two-path forms.
        if ("access".equals(methodName)
                || "chmod".equals(methodName)
                || "chown".equals(methodName)
                || "lchown".equals(methodName)
                || "execv".equals(methodName)
                || "execve".equals(methodName)
                || "lstat".equals(methodName)
                || "mkdir".equals(methodName)
                || "mkfifo".equals(methodName)
                || "mknod".equals(methodName)
                || "open".equals(methodName)
                || "readlink".equals(methodName)
                || "realpath".equals(methodName)
                || "remove".equals(methodName)
                || "stat".equals(methodName)
                || "statvfs".equals(methodName)
                || "truncate".equals(methodName)
                || "unlink".equals(methodName)
                || "rmdir".equals(methodName)) {
            return i == 0 ? Integer.valueOf(-100) : null;
        }
        if ("link".equals(methodName)
                || "rename".equals(methodName)) {
            return i == 0 || i == 1
                    ? Integer.valueOf(-100) : null;
        }
        if ("symlink".equals(methodName)) {
            return i == 1 ? Integer.valueOf(-100) : null;
        }
        return null;
    }

    public OsStub() {
        mBase = BRLibcore.get().os();
    }

    @Override
    protected Object getWho() {
        return mBase;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        BRLibcore.get()._set_os(proxyInvocation);
    }

    @Override
    protected void onBindMethod() {
    }

    @Override
    public boolean isBadEnv() {
        return BRLibcore.get().os() != getProxyInvocation();
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        // Patch 163 step 3a: libcore Os exec is guest exec.
        // Block before delegate; a child is unhooked.
        if (method != null
                && ("execv".equals(method.getName())
                        || "execve".equals(method.getName()))
                && isGuestProcessForBinder()) {
            throw new android.system.ErrnoException(
                    method.getName(), 1); // EPERM
        }
        // Patch 46: shared-outside paths touched by THIS call
        // (originals, before the redirect rewrites them).
        List<String> sharedPaths = null;
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                if (args[i] == null)
                    continue;
                if (args[i] instanceof String
                        && (((String) args[i]).startsWith("/")
                                || pathArgDirfd(method.getName(),
                                        args, i) != null)) {
                    String orig = (String) args[i];
                    // Patch 41: remember the ORIGINAL path for stat,
                    // so a failed stat can log what the app actually
                    // asked for (the hook only sees the redirected
                    // path). Only stat (args[0] is its path).
                    if ("stat".equals(method.getName()) && i == 0) {
                        sStatOrigPath.set(orig);
                    }
                    // Patch 46: remember shared-outside paths BEFORE
                    // the redirect — the redirected path points into
                    // the virtual dir and would hide the real target.
                    // Every String arg is checked, so two-path calls
                    // (rename, link, symlink) record both sides.
                    if (isSharedOutsidePath(orig)) {
                        if (sharedPaths == null) {
                            sharedPaths = new ArrayList<String>();
                        }
                        sharedPaths.add(orig);
                    }
                    Integer dirfd = orig.startsWith("/")
                            ? null : pathArgDirfd(
                                    method.getName(), args, i);
                    args[i] = dirfd == null
                            ? IOCore.get().redirectPath(orig)
                            : IOCore.get().redirectPathAt(
                                    dirfd.intValue(), orig);
//                    if (!ObjectsCompat.equals(orig, args[i])) {
//                        Log.d(TAG, "redirectPath: " + orig + "  => " + args[i]);
//                    }
                }
            }
        }
        // Patch 165: creating/mutating a blocked path must
        // fail ENOENT without materialising the sink (native
        // mirror: NativeIOHook sinkCreateBlocked). Read/stat
        // keep the natural ENOENT of the absent sink.
        if (method != null && args != null
                && isSinkCreate(method.getName(), args)) {
            throw new android.system.ErrnoException(
                    method.getName(), 2); // ENOENT
        }
        String methodName = method == null ? "?" : method.getName();
        try {
            Object result = super.invoke(proxy, method, args);
            if (sharedPaths != null) {
                recordSharedAccess(methodName, sharedPaths,
                        result, null);
            }
            // Patch 165: readlink/realpath/getcwd results were
            // returned raw, leaking the real blackbox path to
            // Java callers (native readlink/getcwd already
            // reverse-rewrite; File.getCanonicalPath is
            // Pine-rewritten). Reverse-rewrite String results
            // the same way.
            if (result instanceof String
                    && ("readlink".equals(methodName)
                            || "readlinkat".equals(methodName)
                            || "realpath".equals(methodName)
                            || "getcwd".equals(methodName))) {
                return reversePath((String) result);
            }
            return result;
        } catch (Throwable e) {
            if (sharedPaths != null) {
                recordSharedAccess(methodName, sharedPaths,
                        null, e);
            }
            throw e;
        }
    }

    /** True when this call would create/mutate the blocked
     *  sink (a redirected arg is the sink path). */
    private static boolean isSinkCreate(String name,
            Object[] args) {
        boolean creating;
        if ("open".equals(name) || "openat".equals(name)) {
            int flagsIndex = "open".equals(name) ? 1 : 2;
            int flags = args.length > flagsIndex
                    && args[flagsIndex] instanceof Integer
                    ? ((Integer) args[flagsIndex]).intValue()
                    : 0;
            creating = (flags & 64) != 0; // O_CREAT
        } else {
            creating = "mkdir".equals(name)
                    || "mkdirat".equals(name)
                    || "mkfifo".equals(name)
                    || "mknod".equals(name)
                    || "mknodat".equals(name)
                    || "symlink".equals(name)
                    || "symlinkat".equals(name)
                    || "link".equals(name)
                    || "linkat".equals(name)
                    || "rename".equals(name)
                    || "renameat".equals(name)
                    || "renameat2".equals(name)
                    || "truncate".equals(name)
                    || "chmod".equals(name)
                    || "fchmodat".equals(name)
                    || "chown".equals(name)
                    || "lchown".equals(name)
                    || "fchownat".equals(name)
                    || "utimensat".equals(name);
        }
        if (!creating) {
            return false;
        }
        for (Object arg : args) {
            if (arg instanceof String
                    && ((String) arg).endsWith(
                            "/.patch137-absent/absent")) {
                return true;
            }
        }
        return false;
    }

    /** Map a real blackbox path back to the fake spelling a
     *  real phone would show, or return it unchanged. */
    private static String reversePath(String path) {
        try {
            if (path == null) {
                return null;
            }
            String virtual = top.niunaijun.blackbox.core.env
                    .BEnvironment.getVirtualRoot()
                    .getAbsolutePath();
            if (path.equals(virtual)
                    || path.startsWith(virtual + "/")) {
                String rel = path.substring(virtual.length());
                // /data/user/<uid>/<pkg>/... and
                // /data/user_de/<uid>/<pkg>/... present as
                // the host-user spelling; /data/app/... and
                // external storage keep their shape.
                java.util.regex.Matcher m =
                        java.util.regex.Pattern.compile(
                                "^(/data/user(?:_de)?)/[0-9]+(/.*)?$")
                                .matcher(rel);
                if (m.matches()) {
                    return m.group(1) + "/"
                            + BlackBoxCore.getHostUserId()
                            + (m.group(2) == null ? ""
                                    : m.group(2));
                }
                if (rel.startsWith("/data/app/")
                        || rel.startsWith("/storage/")) {
                    return rel;
                }
                return path;
            }
            String external = top.niunaijun.blackbox.core.env
                    .BEnvironment.getExternalVirtualRoot()
                    .getAbsolutePath();
            if (path.startsWith(external + "/storage/")) {
                return path.substring(external.length());
            }
            return path;
        } catch (Throwable ignored) {
            return path;
        }
    }

    /**
     * Patch 46: one HookAudit line per distinct (method, shared
     * path), first sight only, per clone process. Outcome of the
     * FIRST sight is what is logged: success (a real shared file
     * was reached) reads REAL, a null result reads EMPTY, a throw
     * reads ERROR with the error kind only. Only the PATH is ever
     * logged — never file contents, never an exception message
     * (it could carry file content). Clone processes only: OsStub
     * is also injected in the server process, whose pkg is the host
     * pkg (or null before bind) — its own storage management is
     * not Meto evidence. Never throws; the real call is returned /
     * rethrown unchanged by the caller above.
     */
    private static void recordSharedAccess(String methodName, List<String> paths,
                                           Object result, Throwable error) {
        try {
            String pkg = BActivityThread.getAppPackageName();
            if (pkg == null || pkg.equals(BlackBoxCore.getHostPkg())) {
                return;
            }
            for (int i = 0; i < paths.size(); i++) {
                try {
                    String path = paths.get(i);
                    String key = methodName + "|" + path;
                    // Patch 46 (coordinator): while Live Trace is on,
                    // the first-sight gate is bypassed so a repeat
                    // open of the same shared path reaches recordPine
                    // / LiveTrace.record on EVERY call (camera-opened-
                    // twice logic applies to shared files too).
                    // isEnabled() is cached (1/sec poll) and cheap.
                    boolean tracing = false;
                    try {
                        tracing = LiveTrace.isEnabled();
                    } catch (Throwable ignored) {
                        // Fall through to the gated path.
                    }
                    // Patch 101: cap the map (see MAX_SEEN_SHARED_ACCESS
                    // above) — the only unbounded map in the :p0 hook
                    // path. The clear is racy by design (two threads
                    // may both clear; the map is a dedup aid, not
                    // state) and putIfAbsent below stays atomic.
                    if (sSeenSharedAccess.size() >= MAX_SEEN_SHARED_ACCESS) {
                        sSeenSharedAccess.clear();
                    }
                    if (!tracing && sSeenSharedAccess.putIfAbsent(key, Boolean.TRUE) != null) {
                        continue;
                    }
                    String source;
                    String value;
                    if (error != null) {
                        source = "ERROR";
                        value = path + " | " + errorCode(error);
                    } else if (result == null) {
                        source = "EMPTY";
                        value = path;
                    } else {
                        source = "REAL";
                        value = path;
                    }
                    // The path is encoded in the api id: HookAudit's
                    // dedup key is user|pkg|api, so a bare
                    // "OsStub.open-shared" api would write only the
                    // FIRST path ever. Same precedent as
                    // "IOCore.addRedirect(<path>)" and
                    // "NetworkInterface.getHardwareAddress(<name>)".
                    // The value carries the path again so the line
                    // reads on its own.
                    HookAudit.recordPine(
                            "OsStub.open-shared." + methodName + "(" + path + ")",
                            source, value);
                } catch (Throwable ignored) {
                    // One bad path must not drop the others.
                }
            }
        } catch (Throwable ignored) {
            // Never throw out of the diagnostics path.
        }
    }

    /**
     * Patch 46: short error identity for a failed call — the
     * exception's simple class name, plus "errno=N" when the public
     * errno field is readable (ErrnoException). Only the error KIND
     * is logged, never the message.
     */
    private static String errorCode(Throwable e) {
        try {
            if (e == null) {
                return "?";
            }
            String name = e.getClass().getSimpleName();
            try {
                java.lang.reflect.Field f = e.getClass().getField("errno");
                Object v = f.get(e);
                if (v instanceof Number) {
                    return name + " errno=" + ((Number) v).intValue();
                }
            } catch (Throwable ignored) {
                // No public errno field on this exception type.
            }
            return name;
        } catch (Throwable ignored) {
            return "?";
        }
    }

    @ProxyMethod("getuid")
    public static class getuid extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int callUid = (int) method.invoke(who, args);
            return getFakeUid(callUid);
        }
    }

    @ProxyMethod("stat")
    public static class stat extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object invoke = null;
            try {
                invoke = method.invoke(who, args);
            } catch (Throwable e) {
                // Patch 41: the stat FAILED (ENOENT in the #19 k2b
                // case) — record the path, first-seen per path only.
                // Successful stats are never recorded, so this cannot
                // flood the log. The path is what Meto actually
                // asked for, not the redirected one.
                recordFailedStat(args);
                throw e.getCause();
            }
            try {
                Reflector.with(invoke).field("st_uid").set(getFakeUid(-1));
            } finally {
                sStatOrigPath.remove();
            }
            return invoke;
        }
    }

    /**
     * Patch 41: log one failed-stat path (first-seen per path, via
     * HookAudit.recordFailedStat). Value is the ORIGINAL path, plus
     * " =&gt; redirected" when the IO redirect rewrote it. Never throws.
     */
    private static void recordFailedStat(Object[] args) {
        try {
            String orig = sStatOrigPath.get();
            sStatOrigPath.remove();
            String redirected = (args != null && args.length > 0 && args[0] instanceof String)
                    ? (String) args[0] : null;
            String path = orig;
            if (path == null) {
                path = redirected;
            } else if (redirected != null && !redirected.equals(path)) {
                path = path + " => " + redirected;
            }
            if (path == null || path.length() == 0) {
                return;
            }
            HookAudit.recordFailedStat(path);
        } catch (Throwable ignored) {
            // Never throw out of the diagnostics path.
        }
    }

    private static int getFakeUid(int callUid) {
        if (callUid > 0 && callUid <= Process.FIRST_APPLICATION_UID)
            return callUid;
//            Log.d(TAG, "getuid: " + BActivityThread.getAppPackageName() + ", " + BActivityThread.getAppUid());
        // Patch 72 (R28): the fake UID is cached eagerly in
        // BActivityThread.initProcess() — the first moment the
        // clone's identity is known — so this no longer waits for
        // bindApplication (isInit()). The old gate returned the
        // REAL host UID for every getuid()/stat call between hook
        // install (doAttachBaseContext) and bind, including any
        // clone code that ran before its Application was bound.
        // Before initProcess there is no clone identity at all in
        // this process (only framework/host code runs), so the
        // host UID remains the only honest answer there. Reading
        // the static cache also avoids currentActivityThread(),
        // which would CREATE the BActivityThread singleton as a
        // side effect before initProcess.
        int fakeUid = BActivityThread.getFakeUid();
        if (fakeUid > 0) {
            return fakeUid;
        }
        return BlackBoxCore.getHostUid();
    }
}
