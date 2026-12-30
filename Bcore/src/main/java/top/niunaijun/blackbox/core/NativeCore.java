package top.niunaijun.blackbox.core;


import android.os.Binder;
import android.os.Process;

import androidx.annotation.Keep;

import java.io.File;
import java.util.List;

import dalvik.system.DexFile;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.utils.compat.DexFileCompat;

import static top.niunaijun.blackbox.core.env.BEnvironment.EMPTY_JAR;

/**
 * Created by Milk on 4/9/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public class NativeCore {
    public static final String TAG = "NativeCore";

    static {
        new File("");
        System.loadLibrary("blackbox");
    }

    public static native void init(int apiLevel);

    public static native void enableIO();

    public static native void addIORule(String targetPath, String relocatePath);

    /**
     * Patch136 gap3: publish this guest process's blackbox
     * scope to the native IO redirect (IO::setScope), so
     * native open/stat/... canonicalise and scope-check
     * exactly like IOCore.redirectPath. Called from
     * IOCore.enableRedirect before enableIO.
     *
     * Patch136 scope-publish fail-closed: returns true only
     * when the native scope is actually set (virtual root,
     * own package and blocked sink all present and copied).
     * False (or a throw, e.g. UnsatisfiedLinkError on a
     * mismatched .so) means native IO would run WITHOUT the
     * scope check, so the caller records the critical
     * fake.IOCore.enableRedirect key FAILED and the launch
     * gate blocks the clone instead of launching it
     * fail-open. Never throws from native code itself: a
     * JNI extraction failure clears the scope and returns
     * false.
     */
    public static native boolean setIOScope(String virtualRoot,
            String externalRoot, int userId, String ownPackage,
            String[] extraPackages, String blockedSink,
            int appPid, int hostUserId, String hostPackage);

    /**
     * 是否对已加载的 so 做 libc GOT hook（NativeIOHook）。
     * 反作弊类应用可能扫描被改写的 GOT 表项，可在 bindApplication 阶段按包名关掉。
     */
    public static native void enableLibcHook(boolean enabled);

    public static native void hideXposed();

    /**
     * 应用或 Xposed 模块在运行期加载了新的 native 库后调用，
     * 重新扫描并为新库的 GOT 打上 IO 重定向补丁。
     */
    public static native void rescanIOHook();

    /**
     * Patch 34: JNI fallback for BuildFields — writes one
     * {@code android.os.Build} static String field with
     * SetStaticObjectField, which bypasses the Java final-field
     * check ART applies to Field.set. Called only for a field
     * whose reflection write already failed. Returns true iff the
     * field was written. Never throws into Java (any JNI failure
     * returns false); the caller records REAL for the field.
     * Registered in BoxCore.cpp gMethods — no new native file.
     */
    public static native boolean setBuildField(String field, String value);

    /**
     * Patch 34: JNI fallback for Build.VERSION.SDK_INT (the one int
     * Build field) — SetStaticIntField. Same contract as
     * {@link #setBuildField(String, String)}.
     */
    public static native boolean setBuildIntField(String field, int value);

    /**
     * Patch 110: JNI fallback for Build.TIME (the one long Build
     * field) — SetStaticLongField. Same contract as
     * {@link #setBuildField(String, String)}.
     */
    public static native boolean setBuildLongField(String field, long value);

    /**
     * Patch 110: JNI fallback for the String[] Build fields
     * (SUPPORTED_ABIS family) — SetStaticObjectField with a
     * [Ljava/lang/String; field signature. Same contract as
     * {@link #setBuildField(String, String)}.
     */
    public static native boolean setBuildStringArrayField(String field, String[] value);

    /**
     * 对容器内解压的 libunity.so 打“安装位置校验”补丁（见 UnityCompatPatch）。
     * 纯文件改写，不注入也不 hook，所以不受 libc hook 开关影响。
     * 返回 true 表示本次真的改写了文件。
     */
    public static native boolean patchUnityCompat(String libDir);

    /**
     * 登记 libxposed 102 模块 native_init.list 里的 so 名。模块 Java 入口
     * System.loadLibrary 这些 so 时，native 层的 dlopen 包装按名单拦截，
     * 调用 so 导出的 native_init 完成回调注册，此后每次 dlopen 成功都会
     * 通知模块（libil2cpp.so 加载即 dump 的触发源）。
     */
    public static native void addXposedNativeLibs(String[] libNames);

    public static void dumpDex(ClassLoader classLoader, String packageName) {
        List<Long> cookies = DexFileCompat.getCookies(classLoader);
        for (Long cookie : cookies) {
            if (cookie == 0)
                continue;
//            File file = new File(BlackBoxCore.get().getDexDumpDir(), packageName);
//            FileUtils.mkdirs(file);
//            dumpDex(cookie, file.getAbsolutePath());
        }
    }

    @Keep
    public static int getCallingUid(int origCallingUid) {
        // 系统uid
        if (origCallingUid > 0 && origCallingUid < Process.FIRST_APPLICATION_UID)
            return origCallingUid;
        // 非用户应用
        if (origCallingUid > Process.LAST_APPLICATION_UID)
            return origCallingUid;

        if (origCallingUid == BlackBoxCore.getHostUid()) {
            // Patch 83 — per-call caller identity. The caller is a
            // virtual app process (every clone runs as the host uid),
            // so the stored starter uid (getCallingBUid, Patch 82)
            // identifies the wrong app whenever the provider process
            // was started by someone else — Diagnostics #13: the vcam
            // provider saw caller 10002 (itself) instead of Mako
            // 10001, and enforceCaller denied the query. Resolve the
            // ACTUAL caller per call: Binder.getCallingPid() is NOT
            // hooked anywhere (real Linux pid), and the main process
            // maps pid -> virtual uid (getBUidByPid). If the lookup
            // fails the caller is not a virtual app (e.g. the host
            // process itself, whose AttributionSource really carries
            // the host uid) — fall back to the real uid, not the
            // starter uid, so the framework check still agrees.
            // Never throws: any failure degrades to the real uid.
            try {
                int callingPid = Binder.getCallingPid();
                int buid = BlackBoxCore.getBActivityManager().getBUidByPid(callingPid);
                if (buid > 0)
                    return buid;
            } catch (Throwable ignored) {
            }
            return origCallingUid;
        }
        return origCallingUid;
    }

    @Keep
    public static String redirectPath(String path) {
        return IOCore.get().redirectPath(path);
    }

    @Keep
    public static File redirectPath(File path) {
        return IOCore.get().redirectPath(path);
    }

    /**
     * Patch 26: native property hook's value lookup, called from C++
     * (BoxCore::fakeSystemProperty). Returns the fake value for one
     * system-property key, or null to pass through to the real value.
     * Delegates to BActivityThread.fakeSystemProperty — the exact same
     * helpers the Pine SystemProperties hook calls — so the native hook
     * and the Java hook can never disagree about a key.
     */
    @Keep
    public static String getFakeSystemProperty(String key) {
        return BActivityThread.fakeSystemProperty(key);
    }

    /**
     * Patch 41: last NativePropertyHook install attempt, step by step.
     * Returns "NOT_ATTEMPTED" if install() never ran in this process,
     * otherwise e.g. "shadowhook_init=0 bytehook_init=0
     * hook_all:__system_property_get=0 __system_property_find=0
     * __system_property_read=0 __system_property_foreach=255 installed=1
     * mandatory_ok=1". Per-symbol value: 0 = at least one already-loaded
     * caller hooked; -1 = hook_all returned NULL; 10 = DLMTR (dl-monitor
     * registration failed — nothing hooked); 13 = NOSYM (symbol absent
     * from libc); 255 = no already-loaded caller imports it yet (future
     * loads still covered by the monitor). Diagnostics #19 showed only
     * "isInstalled() false — see logcat", which diagnosed nothing: the
     * export keeps only the last 500 logcat lines and contained zero
     * NativeCore lines. Read this string instead — the same value is
     * recorded in the HookHealth reason. Never null, never throws.
     * Registered in BoxCore.cpp gMethods — no new native file.
     */
    public static native String getNativePropertyHookStatus();

    /**
     * Patch 50: cumulative NativeIOHook coverage, live at call time.
     * Returns "NOT_ATTEMPTED" if install() never ran in this process,
     * "NOT_RESOLVED" if the symbol's real never resolved, otherwise
     * e.g. "real resolved; ioctl slots patched: 5 total
     * (install-time: 0), libs scanned: 47, libs newly patched: 12,
     * rescans: 2, libs skipped: 0" — or, with a null/empty symbol,
     * the aggregate line for all symbols. Read by HookHealth on
     * every file write (reflection, Patch 41 precedent), so the
     * export shows the live totals, not the install-time snapshot.
     * Registered in BoxCore.cpp gMethods — no new native file.
     * Never null, never throws.
     */
    public static native String getNativeIOHookCoverageStatus(String symbol);

    /**
     * Patch 73: push the per-profile storage totals to the native
     * statvfs/statvfs64 hook (NativeIOHook.cpp) — totalBlocks and
     * baseFreeBlocks in 4096-byte blocks, derived in Java from the
     * profile Android ID (BActivityThread.derivePatch73StatvfsProfile).
     * The native fill applies its own per-read jitter around the
     * pushed base free, the same way the Java Os.statvfs hook does,
     * so Java and native agree on the total and the base free
     * fraction and differ only inside the ±1% jitter band. Until
     * this is called the native hook keeps the P72 fixed fallback
     * (128 GiB, 38% free). Non-positive values are ignored by the
     * native side. Registered in BoxCore.cpp gMethods.
     * Never throws into Java.
     */
    public static native void setStatvfsProfile(long totalBlocks, long baseFreeBlocks);

    /**
     * Patch 111 item 1: push the per-profile MAC bytes to the
     * native MAC rewrite (ioctl SIOCGIFHWADDR, getifaddrs
     * AF_PACKET, netlink RTM_NEWLINK) — wlan0/wlan1, p2p0 and
     * eth0 values from
     * VirtualUserSettings.effectiveMacAddressBytesForInterface,
     * the same bytes the Java NetworkInterface hook serves, so
     * native and Java agree. A null array leaves that interface
     * unrewritten. IP addresses are never rewritten (call setup
     * depends on the real local IP). Registered in BoxCore.cpp
     * gMethods. Never throws into Java.
     */
    public static native void setNativeMacProfile(byte[] wlanMac,
            byte[] p2pMac, byte[] ethMac);

    /**
     * Patch 61: starts the Mako login-gate watcher (MakoGateHook.cpp).
     * Mako-only — the Java side gates on the package name before
     * calling; the native side polls for libapp.so, verifies the
     * Mako v2.4.3 BuildID/snapshot hash, then installs the 6 Dart
     * intercepts. Measurement only — logs [MAKO-GATE] lines, never
     * changes behavior. Registered in BoxCore.cpp gMethods.
     */
    public static native void installMakoGateHook();

    @Keep
    public static long[] loadEmptyDex() {
        try {
            DexFile dexFile = new DexFile(EMPTY_JAR);
            List<Long> cookies = DexFileCompat.getCookies(dexFile);
            long[] longs = new long[cookies.size()];
            for (int i = 0; i < cookies.size(); i++) {
                longs[i] = cookies.get(i);
            }
            return longs;
        } catch (Exception e) {
            e.printStackTrace();
        }
        return new long[]{};
    }
}
