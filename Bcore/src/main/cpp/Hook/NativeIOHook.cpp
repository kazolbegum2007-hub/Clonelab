//
// NativeIOHook 实现。
//
// 方案：通过 dl_iterate_phdr 枚举本进程加载的 ELF（应用自身的库 + Xposed
// 模块的库 + art apex 的 libart/libnativeloader），遍历其 .dynamic ->
// .rela.plt / .rela.dyn，命中导入符号表后改写 GOT 表项。相比 inline hook
// libc 无需做指令重定位，安全性高得多。
//
// 并发说明：dl_iterate_phdr 的回调全程持有 linker 锁，期间不可能有并发的
// dlopen/dlclose 改动映射，库列表与内存内容都是稳定快照；且 linker 只会
// 列出已完成加载的库，不会撞上加载到一半的半映射状态。
//

#include <android/log.h>
#include "NativeIOHook.h"

#include <cctype>
#include <cstdint>
#include <cstdarg>
#include <cstddef>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <atomic>
#include <mutex>
#include <string>
#include <vector>

#include <android/dlext.h>
#include <arpa/inet.h>
#include <dirent.h>
#include <dlfcn.h>
#include <elf.h>
#include <fcntl.h>
#include <ifaddrs.h>
#include <limits.h>
#include <link.h>
#include <netdb.h>
#include <net/if.h>
#include <netinet/in.h>
#include <netinet/tcp.h>  // Patch244: TCP_INFO/TCP_MAXSEG
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/statvfs.h>
#include <sys/syscall.h>
#include <sys/uio.h>  // Patch242: struct iovec for writev/readv wrappers
#include <spawn.h>
#include <time.h>
#include <unistd.h>

#include "../BoxCore.h"
#include "../IO.h"
#include "../Log.h"
#include "LibXposedNative.h"

// Patch 49: SIOC* request codes (linux/sockios.h). Guarded so the
// system header wins when it defines them — the values below are the
// canonical Linux numbers, used only as a fallback.
#ifndef SIOCGIFHWADDR
#define SIOCGIFHWADDR 0x8927
#endif
#ifndef SIOCGIFADDR
#define SIOCGIFADDR 0x8915
#endif
#ifndef SIOCGIFNETMASK
#define SIOCGIFNETMASK 0x891b
#endif
#ifndef SIOCGIFFLAGS
#define SIOCGIFFLAGS 0x8913
#endif
#ifndef SIOCGIFBRDADDR
#define SIOCGIFBRDADDR 0x8919
#endif
#ifndef SIOCGIFDSTADDR
#define SIOCGIFDSTADDR 0x8917
#endif
#ifndef SIOCGIFMTU
#define SIOCGIFMTU 0x8921
#endif
#ifndef SIOCGIFINDEX
#define SIOCGIFINDEX 0x8933
#endif
#ifndef SIOCGIFCONF
#define SIOCGIFCONF 0x8912
#endif
#ifndef SIOCSIFHWADDR
#define SIOCSIFHWADDR 0x8924
#endif
#ifndef SIOCSIFADDR
#define SIOCSIFADDR 0x8916
#endif
#ifndef SIOCSIFNETMASK
#define SIOCSIFNETMASK 0x891c
#endif
#ifndef SIOCSIFFLAGS
#define SIOCSIFFLAGS 0x8914
#endif

#include <errno.h>
#ifndef ENOTSUP
#define ENOTSUP EOPNOTSUPP
#endif

#if defined(__aarch64__) || defined(__arm__)

extern char **environ;

namespace {

// Patch 39: 32-bit (armeabi-v7a) GOT patcher — same code, different
// relocation format. arm64 uses RELA (Elf64_Rela, DT_RELA/DT_RELASZ,
// R_AARCH64_*); 32-bit ARM uses REL (Elf32_Rel, DT_REL/DT_RELSZ,
// R_ARM_* — UnityCompatPatch.cpp already branches the same way, and
// bytehook's bh_linker.h guards both __aarch64__ and __arm__). The
// macros below expand to the exact tokens the arm64 code already
// used, so the arm64 build is token-identical; on __arm__ they
// select the 32-bit equivalents. Everything else in this namespace
// is arch-generic (ElfW types, dl_iterate_phdr, dlsym, mprotect).
// Fail-open is unchanged: a lib with no DT_REL/DT_JMPREL, or an
// unresolvable real, simply never gets patched (real values flow).
#if defined(__aarch64__)
#define NIOH_R_TYPE ELF64_R_TYPE
#define NIOH_R_SYM ELF64_R_SYM
#define NIOH_R_JUMP_SLOT R_AARCH64_JUMP_SLOT
#define NIOH_R_GLOB_DAT R_AARCH64_GLOB_DAT
#define NIOH_DT_REL DT_RELA
#define NIOH_DT_RELSZ DT_RELASZ
typedef Elf64_Rela NiohRel;
#else // __arm__
#define NIOH_R_TYPE ELF32_R_TYPE
#define NIOH_R_SYM ELF32_R_SYM
#define NIOH_R_JUMP_SLOT R_ARM_JUMP_SLOT
#define NIOH_R_GLOB_DAT R_ARM_GLOB_DAT
#define NIOH_DT_REL DT_REL
#define NIOH_DT_RELSZ DT_RELSZ
typedef Elf32_Rel NiohRel;
#endif

// 诊断：被补丁库的路径类调用拿到 EACCES 时打印路径，便于定位漏挂/漏重定向
inline void logDenied(const char *symbol, const char *path) {
    if (path != nullptr) {
        ALOGD("NativeIOHook: %s EACCES for %s", symbol, path);
    }
}

// ---------------------------------------------------------------------------
// Patch 49: native Live Trace — MEASUREMENT ONLY (log only, fakes nothing).
//
// Why: Diagnostics #23/#24 proved every watched Java API returns the
// profile value, yet Meto still restores the old account. The remaining
// suspect reads are native (libc open/ioctl/getifaddrs from Meto's own
// .so), which no Java hook can see. These wrappers already intercept
// those calls for the redirect; Patch 49 only makes the interceptions
// visible in live-trace.log, via a JNI up-call to
// LiveTrace.recordSampled (same fail-silent pattern as BoxCore.cpp's
// recordHookHealth/recordHookAuditPine — FindClass fresh is avoided
// here: the class + method id are cached once by initTrace, so the hot
// path does no class loading).
//
// Cost when tracing is OFF: one clock_gettime + two cached atomic reads
// per wrapped call (the flag file is polled at most once per second).
// When tracing is ON, one JNI up-call per logged line — the Java side
// folds repeats (see LiveTrace.recordSampled).
//
// Recursion guards (both, belt and braces):
//  (a) thread_local s_inNativeLog — set around the JNI up-call, so any
//      wrapped call re-entered from inside the up-call skips logging;
//  (b) paths under CloneLab's own diagnostics dir (the live-trace.log /
//      flag file itself) are never logged — LiveTrace's own file writes
//      must never re-enter these wrappers.
// ::access in the flag gate calls libc directly: libblackbox.so is
// excluded from GOT patching (isDataLibPath), so it can never be
// wrapped, and resolveAtPath/my_* only ever call saved real_* pointers.
//
// Volume control: sensitive paths (isSensitivePath) get one line per
// (api,path) per second; every other open shares ONE aggregate sample
// key ("NativeIO.mundane" — one line/sec total, last path + folded
// count, Java side). Total native lines are capped at
// kNativeTraceCap per process lifetime (counted in emitNativeTrace;
// suppressed lines are counted, never written).
//
// errno: every wrapper saves errno right after the real call and
// restores it after logging — the JNI up-call may clobber errno.
// ---------------------------------------------------------------------------

// Patch 49 state. All fail-open: if initTrace never ran (or failed),
// s_traceReady stays false and every emit is a no-op.
thread_local bool s_inNativeLog = false;
static std::atomic<int> s_nativeEmitted{0};
static std::atomic<int> s_nativeSuppressed{0};
static const int kNativeTraceCap = 5000;  // max native lines per process lifetime
// Patch241: log __23 proved the cap is eaten by the fopen flood
// (5000 up-calls in ~57s; machat native lines stop at 00:50:20),
// so every later network marker (connect, DnsUdp, V6FailFast) was
// silently suppressed exactly when the API timeout happened.
// Network/diagnostic markers get their own small budget and never
// count against the main cap. Log-only; fail-open.
static std::atomic<int> s_capBypassEmitted241{0};
static const int kCapBypassCap241 = 1000;
static std::atomic<bool> s_capBypassLogged241{false};
static void flowForget241(int fd);
static void flowCopy243(int oldFd, int newFd);
static void flowCloseSummary241(int fd);
static void traceFlow242(int fd, bool isSend, ssize_t r,
                         int savedErrno, const char *via);
// Patch 55: must match LiveTrace.PREVIEW_MAX_NATIVE (120) — the
// value cap recordSampled applies on the Java side. The
// redirectTarget line is cut to this length HERE (tail kept, see
// traceRedirectTarget) so the Java-side first-120-chars truncation
// cannot eat the distinctive suffix.
static const size_t kRedirectTargetMax = 120;
static std::string g_diagDir;             // <filesDir>/diagnostics
static std::string g_traceFlagPath;       // <filesDir>/diagnostics/live-trace.enabled
static std::atomic<long> s_tracePollMs{0};
static std::atomic<bool> s_traceFlagOn{false};
static std::atomic<bool> s_traceReady{false};
static jclass g_liveTraceClass = nullptr;  // global ref, set by initTrace
static jmethodID g_recordSampledMid = nullptr;

// Patch 50: cumulative coverage counters (Diagnostics #25 hole — the
// HookHealth "0 slots at install" string was an install-time snapshot
// that was never updated, and the ALOGD scan counts never reached the
// export). All atomics, all monotonic, all read without any lock from
// the JNI accessor (coverageStatus) and from the coverage-line emitter
// below. install() invocations after the first ARE rescans (my_dlopen
// / my_android_dlopen_ext / rescanIOHook all funnel through install()).
static std::atomic<int> s_installCount{0};
static std::atomic<int> s_libsScannedTotal{0};
static std::atomic<int> s_libsPatchedTotal{0};
static std::atomic<int> s_libsSkippedTotal{0};
static std::atomic<bool> s_installRan{false};
static std::atomic<int> s_coverageEmitted{0};
static const int kCoverageEmissionMax = 64;  // belt-and-braces bound per process

static bool startsWithStr(const char *s, const char *prefix) {
    if (s == nullptr || prefix == nullptr) return false;
    size_t n = strlen(prefix);
    return strncmp(s, prefix, n) == 0;
}

// Sensitive paths: always eligible for a per-path line (1/sec per path).
// These are the paths a fingerprint read would touch — /proc/cpuinfo,
// /sys/class/net/wlan0/address, /proc/net/*, /sys/devices/* and the
// shared-storage / system-state paths. Everything else is mundane.
static bool isSensitivePath(const char *path) {
    if (path == nullptr) return false;
    if (startsWithStr(path, "/proc/") || startsWithStr(path, "/sys/") ||
        startsWithStr(path, "/dev/") || startsWithStr(path, "/storage/") ||
        startsWithStr(path, "/sdcard") || startsWithStr(path, "/data/misc") ||
        startsWithStr(path, "/data/system")) {
        return true;
    }
    size_t len = strlen(path);
    return len > 5 && strcmp(path + len - 5, ".prop") == 0;
}

// CloneLab's own diagnostics dir: LiveTrace's own file writes must never
// re-enter these wrappers (plus the thread_local guard above).
static bool isDiagnosticsPath(const char *path) {
    if (path == nullptr || g_diagDir.empty()) return false;
    return startsWithStr(path, g_diagDir.c_str());
}

static const char *errnoName(int e) {
    switch (e) {
        case EACCES: return "EACCES";
        case ENOENT: return "ENOENT";
        case EPERM: return "EPERM";
        case ENOTDIR: return "ENOTDIR";
        case EINVAL: return "EINVAL";
        case ENODEV: return "ENODEV";
        case ENOSYS: return "ENOSYS";
        case EFAULT: return "EFAULT";
        case EBADF: return "EBADF";
        case EAGAIN: return "EAGAIN";
        case ENOMEM: return "ENOMEM";
        case ELOOP: return "ELOOP";
        case ENAMETOOLONG: return "ENAMETOOLONG";
        case EIO: return "EIO";
        case EEXIST: return "EEXIST";
        case ENOSPC: return "ENOSPC";
        case EROFS: return "EROFS";
        case EINTR: return "EINTR";
        case EMFILE: return "EMFILE";
        case ENFILE: return "ENFILE";
        default: return nullptr;
    }
}

// Cheap off-gate: poll the flag file at most once per second (the file
// itself is the cross-process switch — the host creates/deletes it).
static bool traceGate() {
    if (!s_traceReady.load(std::memory_order_acquire)) return false;
    struct timespec ts{};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    long nowMs = static_cast<long>(ts.tv_sec) * 1000L + ts.tv_nsec / 1000000L;
    long last = s_tracePollMs.load(std::memory_order_relaxed);
    if (nowMs - last < 1000) {
        return s_traceFlagOn.load(std::memory_order_relaxed);
    }
    s_tracePollMs.store(nowMs, std::memory_order_relaxed);
    bool on = !g_traceFlagPath.empty() && ::access(g_traceFlagPath.c_str(), F_OK) == 0;
    s_traceFlagOn.store(on, std::memory_order_relaxed);
    return on;
}

// JNIEnv for the calling thread. Follows BoxCore::ensureEnvCreated's
// precedent (NativePropertyHook's JNI up-call does the same): an
// unattached native thread is attached and stays attached for the
// process lifetime. Fail-silent: null means "skip this line".
static JNIEnv *getTraceEnv() {
    JavaVM *vm = BoxCore::getJavaVM();
    if (vm == nullptr) return nullptr;
    JNIEnv *env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) == JNI_OK) {
        return env;
    }
    if (vm->AttachCurrentThread(&env, nullptr) == JNI_OK) {
        return env;
    }
    return nullptr;
}

// One native line into LiveTrace.recordSampled. Never throws, never
// blocks the wrapped call beyond one JNI round-trip. The cap counts
// lines actually emitted (up-calls that ran); sampled-out lines were
// already folded by Java and never reach here.
static bool isCapExempt241(const char *api) {
    if (api == nullptr) return false;
    return startsWithStr(api, "Patch244.") ||
                     startsWithStr(api, "Patch236.") ||
           startsWithStr(api, "Patch237.") ||
           startsWithStr(api, "Patch238.") ||
           startsWithStr(api, "Patch240.") ||
           startsWithStr(api, "Patch241.") ||
           startsWithStr(api, "Patch242.") ||
           startsWithStr(api, "Patch243.") ||
           strcmp(api, "NativeIO.connect") == 0 ||
           strcmp(api, "NativeIO.getaddrinfo") == 0;
}

// Patch243: see flood budget note in emitNativeTrace.
static bool floodBudget243() {
    static std::atomic<long long> s_window243{0};
    static std::atomic<int> s_count243{0};
    struct timespec ts243;
    clock_gettime(CLOCK_MONOTONIC, &ts243);
    long long sec243 = static_cast<long long>(ts243.tv_sec);
    long long prev243 = s_window243.load(
            std::memory_order_relaxed);
    if (prev243 != sec243) {
        if (s_window243.compare_exchange_strong(
                    prev243, sec243)) {
            s_count243.store(0, std::memory_order_relaxed);
        }
    }
    return s_count243.fetch_add(1,
            std::memory_order_relaxed) < 100;
}

static void emitNativeTrace(const char *api, const char *source,
                            const std::string &value, bool ok,
                            const char *reason, const std::string &sampleKey) {
    if (s_inNativeLog) return;
    if (!traceGate()) return;
    bool bypass241 = isCapExempt241(api);
    bool capWasReached241 =
            s_nativeEmitted.load(std::memory_order_relaxed) >=
            kNativeTraceCap;
    if (bypass241) {
        if (s_capBypassEmitted241.load(std::memory_order_relaxed) >=
            kCapBypassCap241) {
            s_nativeSuppressed.fetch_add(1,
                                         std::memory_order_relaxed);
            return;
        }
    } else if (!bypass241 && !floodBudget243()) {
        // Patch243: fopen flood (log __23: 2386 fopen lines,
        // mostly /proc/<pid>/task/<tid>/stat polling) ate the
        // 5000 cap AND evicted network markers from the
        // 5000-line export ring (log __24 lost its first
        // ~10s). Non-exempt lines get a native 100/sec
        // budget BEFORE the JNI up-call; exempt network
        // markers are untouched. Log-only, fail-open.
        s_nativeSuppressed.fetch_add(1,
                                     std::memory_order_relaxed);
        return;
    } else if (capWasReached241) {
        s_nativeSuppressed.fetch_add(1, std::memory_order_relaxed);
        static std::atomic<bool> s_capLogged{false};
        bool expected = false;
        if (s_capLogged.compare_exchange_strong(expected, true)) {
            ALOGD("NativeIOHook: native trace cap %d reached, further native lines suppressed",
                  kNativeTraceCap);
        }
        return;
    }
    s_inNativeLog = true;
    JNIEnv *env = getTraceEnv();
    if (env != nullptr && g_liveTraceClass != nullptr && g_recordSampledMid != nullptr) {
        jstring japi = env->NewStringUTF(api);
        jstring jsource = env->NewStringUTF(source);
        jstring jvalue = env->NewStringUTF(value.c_str());
        jstring jreason = env->NewStringUTF(reason == nullptr ? "ok" : reason);
        jstring jkey = env->NewStringUTF(sampleKey.c_str());
        if (japi != nullptr && jsource != nullptr && jvalue != nullptr &&
            jreason != nullptr && jkey != nullptr) {
            env->CallStaticVoidMethod(g_liveTraceClass, g_recordSampledMid,
                                      japi, jsource, jvalue,
                                      ok ? JNI_TRUE : JNI_FALSE, jreason, jkey);
        }
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (japi != nullptr) env->DeleteLocalRef(japi);
        if (jsource != nullptr) env->DeleteLocalRef(jsource);
        if (jvalue != nullptr) env->DeleteLocalRef(jvalue);
        if (jreason != nullptr) env->DeleteLocalRef(jreason);
        if (jkey != nullptr) env->DeleteLocalRef(jkey);
        if (bypass241) {
            s_capBypassEmitted241.fetch_add(
                    1, std::memory_order_relaxed);
        } else {
            s_nativeEmitted.fetch_add(1,
                                      std::memory_order_relaxed);
        }
    }
    s_inNativeLog = false;
    // Patch241: one export-visible line proving the main cap was
    // reached and network markers are running on the bypass
    // budget (log __23 had no such line; the silence was
    // indistinguishable from "nothing happened").
    if (bypass241 && capWasReached241 &&
        strcmp(api, "Patch241.CapBypass") != 0) {
        bool expected241 = false;
        if (s_capBypassLogged241.compare_exchange_strong(
                expected241, true)) {
            emitNativeTrace(
                    "Patch241.CapBypass", "BY_DESIGN",
                    "main native cap reached; network markers "
                    "on bypass budget",
                    true, "ok", "Patch241.CapBypass");
        }
    }
}

// Value for an open/stat-family line: path (48 chars, like LiveTrace's
// preview) + " -> <redirected path>" when a redirect rule matched +
// " errno=<NAME>" when the call failed. Never file contents.
static std::string tracePathValue(const char *orig, const char *redir,
                                  bool succeeded, int savedErrno) {
    std::string value(orig == nullptr ? "?" : orig);
    if (value.size() > 48u) value.resize(48u);
    if (redir != nullptr && redir != orig) {
        value += " -> ";
        std::string r(redir);
        if (r.size() > 48u) r.resize(48u);
        value += r;
    }
    if (!succeeded) {
        value += " errno=";
        const char *name = errnoName(savedErrno);
        if (name != nullptr) {
            value += name;
        } else {
            value += std::to_string(savedErrno);
        }
    }
    return value;
}

// Patch 55: full redirect target for a failed redirected open.
// The NATIVE-ERROR line above caps each half of "path -> fake" at
// 48 chars (tracePathValue), so the target is cut mid-path — #32's
// core_siblings line stopped at ".../blackbox/data/user" and the
// exact file the native layer tried to open was unknowable. This
// extra line carries the FULL target path alone: the orig path is
// already on the NATIVE-ERROR line just emitted, and orig + target
// together (~51 + " -> " + ~88 for core_siblings) exceed the
// 120-char native preview cap, so they cannot share one value.
// The target itself fits the cap (core_siblings: 88 chars); if a
// target is ever longer, the TAIL — the distinctive suffix — is
// logged instead, because recordSampled keeps the first 120 chars
// of what it is given and would otherwise eat the suffix.
// Own sample key (per orig path, distinct from the original line's
// key) so this line is never folded into the original; it counts
// against the same 5000/process native cap. Only called for failed
// redirected opens (rare). If either path is null, logs nothing
// extra — the original NATIVE-ERROR line still stands.
static void traceRedirectTarget(const char *orig, const char *redir, int savedErrno) {
    if (orig == nullptr || redir == nullptr) return;
    std::string target(redir);
    if (target.size() > kRedirectTargetMax) {
        target = "..." + target.substr(target.size() - (kRedirectTargetMax - 3));
    }
    std::string key = std::string("NativeIO.redirectTarget|") + orig;
    emitNativeTrace("NativeIO.redirectTarget", "NATIVE-ERROR", target,
                    false, errnoName(savedErrno), key);
}

// One LiveTrace line for an open-family call. orig = path the caller
// asked for (resolved absolute path for *at variants), redir = path
// actually passed to libc (== orig when no redirect rule matched).
// Sensitive paths: one line per (api,path) per second. Everything else:
// one aggregate line per second total ("NativeIO.mundane" — last path +
// folded count, Java side). Diagnostics-dir paths are never logged.
static void traceOpen(const char *api, const char *orig, const char *redir,
                      bool succeeded, int savedErrno) {
    if (orig == nullptr || isDiagnosticsPath(orig)) return;
    if (!traceGate()) return;  // cheap pre-check before building strings
    bool redirected = redir != nullptr && redir != orig;
    const char *source = !succeeded ? "NATIVE-ERROR"
                         : redirected ? "NATIVE-REDIRECTED" : "NATIVE-REAL";
    std::string key;
    if (isSensitivePath(orig)) {
        key = std::string(api) + "|" + orig;
        // Patch243: /proc/<pid>/task/<tid>/stat polling gave
        // every thread its own 1/sec key (log __23 fopen
        // flood). Fold tid to * so the polling folds into
        // one key with an xN count; value still shows the
        // real path of the sampled line.
        size_t taskPos243 = key.find("/task/");
        if (taskPos243 != std::string::npos &&
            key.find("|/proc/") != std::string::npos) {
            size_t digit243 = taskPos243 + 6;
            size_t end243 = digit243;
            while (end243 < key.size() &&
                   key[end243] >= '0' && key[end243] <= '9') {
                ++end243;
            }
            if (end243 > digit243) {
                key.replace(digit243, end243 - digit243, "*");
            }
        }
    } else {
        key = "NativeIO.mundane";
    }
    emitNativeTrace(api, source, tracePathValue(orig, redir, succeeded, savedErrno),
                    succeeded, "ok", key);
    // Patch 55: a failed redirected open gets one extra line with
    // the full target path (traceRedirectTarget) — the truncated
    // value above cannot name the file the native layer tried to
    // open. Failed redirected opens only; successes and
    // unredirected failures are unchanged.
    if (!succeeded && redirected) {
        traceRedirectTarget(orig, redir, savedErrno);
    }
}

// Patch 77: entry trace for mkdir/mkdirat — emitted at the VERY TOP
// of the wrapper, BEFORE tryRedirect/ensureRedirectedParents runs.
// The post-call traceOpen above files the path under the shared
// "NativeIO.mundane" 1/sec bucket when it is mundane, so a single
// Dart mkdirat is routinely swallowed — #28 has no mkdir line
// despite the hook firing (#28:729 shows the GOT-hooked call
// returning EEXIST). The entry line uses its OWN per-(api,path)
// key, never the mundane bucket, so one call always produces one
// line. Same 5000/process native cap as the other native lines;
// the value is the caller's path only (no redirect target — the
// redirect has not run yet; the post-call line still carries it).
// For mkdirat the raw path is logged (a dirfd-relative path stays
// relative here — the post-call line shows the resolved absolute
// path). Patch 79: the old claim that no libc call here could set
// errno was wrong — traceGate's ::access can set it (and std::string
// allocation can too). Harmless: the emit runs before any
// errno-meaningful work, and the wrappers recapture errno after the
// real call (savedErrno).
static void traceMkdirEntry(const char *api, const char *path) {
    if (path == nullptr || isDiagnosticsPath(path)) return;
    if (!traceGate()) return;  // cheap pre-check before building strings
    std::string value(path);
    if (value.size() > 48u) value.resize(48u);
    std::string key = std::string(api) + "|" + path;
    emitNativeTrace(api, "BY_DESIGN", value, true, "entry", key);
}

// Patch 78: is this a clone data path — the paths tryRedirect
// rewrites (/data/user/0/<pkg> and /data/data/<pkg>)? Pure strncmp,
// so it runs BEFORE traceGate (no clock read) and costs nothing on
// the hot open/stat paths for non-data files.
static bool isDataPath(const char *path) {
    return startsWithStr(path, "/data/user/") || startsWithStr(path, "/data/data/");
}

// Patch 78: entry trace for a data-path call — same shape as
// traceMkdirEntry (own per-(api,path) key, never the shared
// "NativeIO.mundane" 1/sec bucket), so one Dart call always
// produces one line. The value is the caller's path only (no
// redirect target — the redirect has not run yet at entry; the
// post-call line still carries it). Patch 79: the old claim that no
// libc call here could set errno was wrong — traceGate's ::access
// can set it (and std::string allocation can too). Harmless: this
// entry trace runs before the real call, and the wrappers recapture
// errno after it (savedErrno).
static void traceDataPathEntry(const char *api, const char *path) {
    if (path == nullptr || !isDataPath(path) || isDiagnosticsPath(path)) return;
    if (!traceGate()) return;  // cheap pre-check before building strings
    std::string value(path);
    if (value.size() > 48u) value.resize(48u);
    std::string key = std::string(api) + "|" + path;
    emitNativeTrace(api, "BY_DESIGN", value, true, "entry", key);
}

// Patch 78: post-call trace for fstatat64 on a data path, with
// result + errno (tracePathValue). traceSensitivePath stays silent
// here — /data/user/0/... is mundane by isSensitivePath — so Dart's
// createSync re-check (Directory::Exists = one fstatat64 on the
// fake data dir) was invisible in every export. Only redirected
// data paths (redir != orig) or /data/user|/data/data paths get a
// line; ordinary app-internal stats stay silent. Sample key is per
// (api,path), like traceSensitivePath.
static void traceFstatat64DataPath(const char *api, const char *orig, const char *redir,
                                   bool succeeded, int savedErrno) {
    if (orig == nullptr || isDiagnosticsPath(orig)) return;
    bool redirected = redir != nullptr && redir != orig;
    if (!redirected && !isDataPath(orig)) return;
    if (!traceGate()) return;
    const char *source = !succeeded ? "NATIVE-ERROR"
                         : redirected ? "NATIVE-REDIRECTED" : "NATIVE-REAL";
    std::string key = std::string(api) + "|" + orig;
    emitNativeTrace(api, source, tracePathValue(orig, redir, succeeded, savedErrno),
                    succeeded, "ok", key);
}

// Same as traceOpen, but only for sensitive paths — stat/access on a
// mundane path stays silent (volume: stat is called on every file the
// app touches). Sample key is always per (api,path).
static void traceSensitivePath(const char *api, const char *orig, const char *redir,
                               bool succeeded, int savedErrno) {
    if (orig == nullptr || !isSensitivePath(orig) || isDiagnosticsPath(orig)) return;
    if (!traceGate()) return;
    bool redirected = redir != nullptr && redir != orig;
    const char *source = !succeeded ? "NATIVE-ERROR"
                         : redirected ? "NATIVE-REDIRECTED" : "NATIVE-REAL";
    std::string key = std::string(api) + "|" + orig;
    emitNativeTrace(api, source, tracePathValue(orig, redir, succeeded, savedErrno),
                    succeeded, "ok", key);
}

// ---------------------------------------------------------------------------
// Patch 129: native read capture for cpuinfo and cpufreq.
//
// Java cannot see a native read, so this is native by
// necessity; it reuses the Patch 49 up-call pattern (cached
// class and method id, thread_local recursion guard, errno
// saved by every wrapper) but NOT the live-trace flag gate:
// the marker must land in Diagnostics whether or not live
// tracing is on, exactly like the Patch 127 and 128 markers.
// Volume is bounded here, before any JNI: per file kind and
// source, only the first captured read and counts 10, 50,
// 100, 500 and every 1000 after that emit a line; every
// other read of a tracked file costs one array load and one
// atomic increment, and a read of any untracked fd costs one
// bounds check and one array load.
//
// Tracking: the open-family wrappers tag the returned fd
// when the requested path is /proc/cpuinfo or a
// /sys/devices/system/cpu/cpuN/cpufreq file (or the fake
// file opened directly), PROFILE when a redirect rule
// rewrote the path, REAL when it did not. close, fclose,
// dup, dup2 and dup3 wrappers keep the table honest across
// fd reuse; a successful mundane open clears the slot too,
// as do successful socket and opendir calls, whose new fd
// could otherwise inherit a stale tag from a cpuinfo or
// cpufreq fd closed outside the wrappers.
// Fail-open everywhere: no marker class, no env, a bad fd
// or an untracked file simply captures nothing, and the
// read itself is never altered, delayed beyond the bounded
// emit, or failed by this code.
//
// Content: bytes returned by that one read call, the file
// kind, and the first line of the buffer capped at 64
// printable chars. A REAL first line (cpuinfo or cpufreq)
// is real device data, so it is redacted to
// <redacted-real> and only the REAL source is shown; only
// a PROFILE first line, the fake value, is shown.
static const int kPatch129MaxFd = 4096;
static std::atomic<unsigned char> s_patch129FdKind[kPatch129MaxFd] = {};
// Kind codes: 1 cpuinfo REAL, 2 cpuinfo PROFILE,
// 3 cpufreq REAL, 4 cpufreq PROFILE. Index 0 unused.
static std::atomic<int> s_patch129ReadCounts[5] = {};
static jclass g_patch129Class = nullptr;  // global ref, set by initTrace
static jmethodID g_patch129NativeReadMid = nullptr;

static unsigned char patch129Classify(const char *orig, const char *redir) {
    if (orig == nullptr) return 0;
    bool redirected = redir != nullptr && redir != orig;
    if (strcmp(orig, "/proc/cpuinfo") == 0) {
        return redirected ? 2 : 1;
    }
    if (startsWithStr(orig, "/sys/devices/system/cpu/cpu")
            && strstr(orig, "/cpufreq/") != nullptr) {
        return redirected ? 4 : 3;
    }
    // The fake file opened by its own blackbox path: served
    // profile content by construction.
    size_t len = strlen(orig);
    const char *cpuinfoSuffix = "/fake_proc_cpuinfo";
    size_t suffixLen = strlen(cpuinfoSuffix);
    if (len >= suffixLen
            && strcmp(orig + len - suffixLen, cpuinfoSuffix) == 0) {
        return 2;
    }
    if (strstr(orig, "/fake_sys_cpu") != nullptr
            && strstr(orig, "_cpufreq_") != nullptr) {
        return 4;
    }
    return 0;
}

static void patch129TrackFd(int fd, const char *orig, const char *redir) {
    if (fd < 0 || fd >= kPatch129MaxFd) return;
    s_patch129FdKind[fd].store(patch129Classify(orig, redir),
                               std::memory_order_relaxed);
}

static void patch129ClearFd(int fd) {
    if (fd < 0 || fd >= kPatch129MaxFd) return;
    s_patch129FdKind[fd].store(0, std::memory_order_relaxed);
}

static void patch129CopyFd(int oldFd, int newFd) {
    if (newFd < 0 || newFd >= kPatch129MaxFd) return;
    unsigned char kind = 0;
    if (oldFd >= 0 && oldFd < kPatch129MaxFd) {
        kind = s_patch129FdKind[oldFd].load(std::memory_order_relaxed);
    }
    s_patch129FdKind[newFd].store(kind, std::memory_order_relaxed);
}

static void patch129CaptureRead(const char *api, int fd,
                                const void *buf, ssize_t bytes) {
    if (bytes <= 0 || buf == nullptr) return;
    if (fd < 0 || fd >= kPatch129MaxFd) return;
    if (s_inNativeLog) return;
    unsigned char kind =
            s_patch129FdKind[fd].load(std::memory_order_relaxed);
    if (kind == 0 || kind > 4) return;
    int count = s_patch129ReadCounts[kind].fetch_add(
            1, std::memory_order_relaxed) + 1;
    if (!(count == 1 || count == 10 || count == 50 || count == 100
            || count == 500 || count % 1000 == 0)) {
        return;
    }
    if (g_patch129Class == nullptr
            || g_patch129NativeReadMid == nullptr) {
        return;
    }
    bool cpuinfo = kind == 1 || kind == 2;
    bool profile = kind == 2 || kind == 4;
    char firstLine[65];
    if (!profile) {
        snprintf(firstLine, sizeof(firstLine), "<redacted-real>");
    } else {
        const unsigned char *p =
                static_cast<const unsigned char *>(buf);
        size_t n = 0;
        while (n < 64 && n < static_cast<size_t>(bytes)
                && p[n] != '\n' && p[n] != '\0') {
            unsigned char c = p[n];
            firstLine[n] = (c == '\t') ? ' '
                    : (c >= 0x20 && c < 0x7f)
                            ? static_cast<char>(c) : '.';
            n++;
        }
        firstLine[n] = '\0';
    }
    char event[64];
    snprintf(event, sizeof(event), "NativeRead.%s.c%d",
             cpuinfo ? "cpuinfo" : "cpufreq", count);
    char detail[224];
    snprintf(detail, sizeof(detail),
             "api=%s file=%s bytes=%zd count=%d fd=%d firstLine=%s",
             api,
             cpuinfo ? "/proc/cpuinfo"
                     : "/sys/devices/system/cpu/cpu*/cpufreq/*",
             bytes, count, fd, firstLine);
    s_inNativeLog = true;
    JNIEnv *env = getTraceEnv();
    if (env != nullptr) {
        jstring jevent = env->NewStringUTF(event);
        jstring jsource = env->NewStringUTF(profile ? "PROFILE" : "REAL");
        jstring jdetail = env->NewStringUTF(detail);
        if (jevent != nullptr && jsource != nullptr
                && jdetail != nullptr) {
            env->CallStaticVoidMethod(g_patch129Class,
                                      g_patch129NativeReadMid,
                                      jevent, jsource, jdetail);
        }
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (jevent != nullptr) env->DeleteLocalRef(jevent);
        if (jsource != nullptr) env->DeleteLocalRef(jsource);
        if (jdetail != nullptr) env->DeleteLocalRef(jdetail);
    }
    s_inNativeLog = false;
}

// ---------------------------------------------------------------------------
// 真实函数指针与包装函数
// ---------------------------------------------------------------------------

int (*real_open)(const char *, int, ...);
int (*real_openat)(int, const char *, int, ...);
int (*real___open_2)(const char *, int);
int (*real___openat_2)(int, const char *, int);
FILE *(*real_fopen)(const char *, const char *);
int (*real_mkdir)(const char *, mode_t);
int (*real_mkdirat)(int, const char *, mode_t);
int (*real_access)(const char *, int);
int (*real_faccessat)(int, const char *, int, int);
int (*real_fstatat)(int, const char *, struct stat *, int);
int (*real_fstatat64)(int, const char *, struct stat64 *, int);
int (*real_unlink)(const char *);
int (*real_unlinkat)(int, const char *, int);
int (*real_rename)(const char *, const char *);
int (*real_renameat)(int, const char *, int, const char *);
int (*real_rmdir)(const char *);
int (*real_remove)(const char *);
int (*real_chmod)(const char *, mode_t);
int (*real_truncate)(const char *, off_t);
DIR *(*real_opendir)(const char *);
void *(*real_dlopen)(const char *, int);
void *(*real_dlsym)(void *, const char *);
void *(*real_dlvsym)(void *, const char *, const char *);
// Patch 147: native exec family.
int (*real_execve)(const char *, char *const *, char *const *);
int (*real_execv)(const char *, char *const *);
int (*real_execvp)(const char *, char *const *);
int (*real_execvpe)(const char *, char *const *, char *const *);
int (*real_execl)(const char *, const char *, ...);
int (*real_execlp)(const char *, const char *, ...);
int (*real_execle)(const char *, const char *, ...);
int (*real_fexecve)(int, char *const *, char *const *);
int (*real_posix_spawn)(pid_t *, const char *,
        const posix_spawn_file_actions_t *,
        const posix_spawnattr_t *, char *const *, char *const *);
int (*real_posix_spawnp)(pid_t *, const char *,
        const posix_spawn_file_actions_t *,
        const posix_spawnattr_t *, char *const *, char *const *);
int (*real_system)(const char *);
long (*real_syscall_fn)(long, ...);
// Patch207Fix17: xattr family + statx/openat2 libc entry
// points (classify-blocked in my_* below; real pointers
// kept only so GOT resolution follows the table pattern).
ssize_t (*real_getxattr)(const char *, const char *, void *, size_t);
ssize_t (*real_lgetxattr)(const char *, const char *, void *, size_t);
ssize_t (*real_fgetxattr)(int, const char *, void *, size_t);
ssize_t (*real_listxattr)(const char *, char *, size_t);
ssize_t (*real_llistxattr)(const char *, char *, size_t);
ssize_t (*real_flistxattr)(int, char *, size_t);
int (*real_setxattr)(const char *, const char *, const void *, size_t, int);
int (*real_lsetxattr)(const char *, const char *, const void *, size_t, int);
int (*real_fsetxattr)(int, const char *, const void *, size_t, int);
int (*real_removexattr)(const char *, const char *);
int (*real_lremovexattr)(const char *, const char *);
int (*real_fremovexattr)(int, const char *);
int (*real_statx)(int, const char *, int, unsigned int, void *);
int (*real_openat2)(int, const char *, void *, size_t);
FILE *(*real_popen)(const char *, const char *);
void *(*real_android_dlopen_ext)(const char *, int, const android_dlextinfo *);
// linker 导出的显式 caller 版本。libdl 的 dlopen/android_dlopen_ext 用返回地址
// 当调用方来选 linker 命名空间；GOT 包装把这一跳变成 libblackbox（宿主命名
// 空间），应用 so 里发起的 dlopen 就会在错误的命名空间里解析（表现为
// dlopen failed: library "xxx.so" not found）。这里直接把真实调用方传回去。
void *(*real_loader_dlopen)(const char *, int, const void *);
void *(*real_loader_android_dlopen_ext)(const char *, int, const android_dlextinfo *, const void *);
int (*real_open64)(const char *, int, ...);
int (*real_openat64)(int, const char *, int, ...);
int (*real_stat)(const char *, struct stat *);
int (*real_lstat)(const char *, struct stat *);
int (*real_lstat64)(const char *, struct stat64 *);  // Patch 76: libflutter.so imports lstat64 (readelf --dyn-syms); the table had only lstat.
int (*real_stat64)(const char *, struct stat64 *);
int (*real_fstat)(int, struct stat *);
int (*real_fstat64)(int, struct stat64 *);
int (*real_faccessat2)(int, const char *, int, int);
// Patch 26: __openat 汇合点 + 其余 open 路径 + 返回路径改写
int (*real___openat)(int, const char *, int, ...);
int (*real___open)(const char *, int, ...);
int (*real_creat)(const char *, mode_t);
int (*real_creat64)(const char *, mode_t);
FILE *(*real_freopen)(const char *, const char *, FILE *);
ssize_t (*real_readlink)(const char *, char *, size_t);
ssize_t (*real_readlinkat)(int, const char *, char *, size_t);
char *(*real_getcwd)(char *, size_t);
char *(*real___getcwd)(char *, size_t);
// Patch 49: ioctl (SIOCGIFHWADDR etc.) + getifaddrs — same GOT patcher,
// same fail-open rules as the rest of this file.
int (*real_ioctl)(int, unsigned long, ...);
int (*real_getifaddrs)(struct ifaddrs **);
// Patch 51: netlink (RTM_GETLINK — real MAC/IP without ioctl) + the
// socket() that tags NETLINK_ROUTE fds. socket/sendto/recv are the
// alternates an app may use instead of sendmsg/recvmsg.
int (*real_socket)(int, int, int);
ssize_t (*real_sendmsg)(int, const struct msghdr *, int);
ssize_t (*real_sendto)(int, const void *, size_t, int, const struct sockaddr *, socklen_t);
ssize_t (*real_recvmsg)(int, struct msghdr *, int);
ssize_t (*real_recv)(int, void *, size_t, int);
// Patch 111 item 1: recvfrom is the other netlink-reply alternate
// (RTM_NEWLINK replies carrying the real MAC can arrive here).
ssize_t (*real_recvfrom)(int, void *, size_t, int, struct sockaddr *,
                         socklen_t *);
// Patch242: log __24 proved Patch241's flow markers blind on the
// actual Chromium TCP path: SocketPosix::DoWrite uses send()
// (MSG_NOSIGNAL), not sendmsg, and send/write/writev had no
// wrapper at all, so NetSend could never fire; NetClose then
// suppressed itself (sent=0 recv=0, no error logged). Dart and
// other stacks use write/writev/read. All log-only, fail-open.
ssize_t (*real_send242)(int, const void *, size_t, int);
ssize_t (*real_write242)(int, const void *, size_t);
ssize_t (*real_writev242)(int, const struct iovec *, int);
ssize_t (*real_readv242)(int, const struct iovec *, int);
// Patch 52: connect() — TCP/UDP destination IP:port. Same GOT patcher,
// log-only like the rest: the destination is the socket's immediate
// target (through the profile proxy that is the proxy's IP, not the
// origin's — the Net.Http via= label is what tells direct from
// proxied). Only AF_INET/AF_INET6 are logged; AF_UNIX and other
// families never produce a line.
int (*real_connect)(int, const struct sockaddr *, socklen_t);
// Patch 55: getaddrinfo() — DNS hostname -> first resolved IP.
// Same GOT patcher: the hostname + first IP are the evidence for
// which backend the app resolves (the login server's hostname is
// invisible to the Java hooks — OkHttp lives in app dex, TLS is
// encrypted). Only the public symbol is hooked; bionic's internal
// __getaddrinfo is left alone. Patch232 additionally relinks a
// dual-stack result IPv4-first (see reorderAddrinfoIpv4First).
int (*real_getaddrinfo)(const char *, const char *, const struct addrinfo *,
                        struct addrinfo **);
// Patch234: multinetwork DNS entry points (android/multinetwork.h,
// public NDK ABI). android_getaddrinfofornetwork is the per-network
// getaddrinfo Chromium's PAC resolver dlsym()s and libcore uses for
// Network.getAllByName — it bypassed the getaddrinfo GOT hook
// entirely. android_res_nsend/nquery are the raw netd DnsResolver
// (AIDL resNSend/resNQuery) path a built-in resolver uses; log-only
// pass-through markers prove that bypass, they cannot reorder a
// raw DNS packet. net_handle_t is uint64_t.
int (*real_android_getaddrinfofornetwork)(uint64_t, const char *,
                                          const char *,
                                          const struct addrinfo *,
                                          struct addrinfo **);
int (*real_android_res_nsend)(uint64_t, const unsigned char *, size_t,
                              uint32_t);
int (*real_android_res_nquery)(uint64_t, const char *, int, int, uint32_t);
// Patch 72: statvfs/statvfs64 — profile-based storage totals (see the
// Patch 72 block after my_getaddrinfo for the numbers and scope).
int (*real_statvfs)(const char *, struct statvfs *);
int (*real_statvfs64)(const char *, struct statvfs64 *);
// Patch 129: read capture plus the fd-lifetime calls that
// keep its table honest (close/fclose/dup family). pread64
// takes a 64-bit offset; long long spells it without
// depending on off64_t visibility in the NDK headers.
ssize_t (*real_read)(int, void *, size_t);
ssize_t (*real_pread)(int, void *, size_t, off_t);
ssize_t (*real_pread64)(int, void *, size_t, long long);
size_t (*real_fread)(void *, size_t, size_t, FILE *);
char *(*real_fgets)(char *, int, FILE *);
int (*real_close)(int);
int (*real_fclose)(FILE *);
int (*real_dup)(int);
int (*real_dup2)(int, int);
int (*real_dup3)(int, int, int);

// redirectPath 命中规则时返回 malloc 的新串，否则原样返回入参
inline const char *tryRedirect(const char *path) {
    if (path == nullptr) return nullptr;
    return IO::redirectPath(path);
}

inline void releaseRedirect(const char *orig, const char *redirected) {
    if (redirected != nullptr && redirected != orig) {
        free(const_cast<char *>(redirected));
    }
}

// Patch 165: a creating/mutating operation whose target
// resolved to the blocked sink must fail ENOENT without
// touching the sink. Diagnostics evidence: access() on a
// sunk /proc/<pid>/status and fopen() on sunk
// /proc/self/statm returned OK, i.e. the sink had been
// created and every blocked path then existed. Read/stat
// operations are untouched: absent sink already gives the
// correct ENOENT for a path that does not exist.
inline bool sinkCreateBlocked(const char *redir, bool creating) {
    return creating && IO::isBlockedSink(redir);
}

inline bool fopenModeCreates(const char *mode) {
    return mode != nullptr
            && (mode[0] == 'w' || mode[0] == 'a' || mode[0] == 'x');
}

// ---------------------------------------------------------------------------
// Patch 26: openat dirfd 分辨 + 返回路径改写
//
// 背景：Patch 24 的 fake 文件（/proc/cpuinfo、/proc/version、/sys 序列号
// 路径）只是一套 IOCore.addRedirect 规则（见 BActivityThread
// .fakeProcIdentityFiles，内容来自 VirtualUserSettings 的 effective*
// getter）。Java 层与 native 层共用同一套规则：IO::redirectPath 在调用时
// 查实时规则表，所以规则后加也对已装好的 hook 生效；两层看到的是同一
// 个 fake 文件、同一份 per-user 内容，不存在第二套机制。
//
// 此前 native 层的缺口有二：(1) 只挂了 open/openat/__open_2/__openat_2/
// fopen，bionic 的汇合点 __openat、creat/freopen 以及 readlink/getcwd
// 没挂，直接 import 这些符号的 native 读者会绕过 fake 文件；(2) *at
// 系列在 dirfd != AT_FDCWD 时直接放行（Audit 8 的已知缺口），相对路径
// 永远得不到重定向。
//
// 引擎限度（诚实说明）：这里仍是 GOT/PLT 层面的覆盖，不是 Dobby 式
// inline hook——本仓库没有 vendored 的 Dobby/bhook（cpp/ 下无此目录，
// CMakeLists.txt 也不链接它们，补 vendoring 需要改 CMake，不在本补丁
// 范围内）。因此 libc 自身内部的调用（如 bionic 的 open() 内部调
// __openat——但调用方的 open PLT 项已被挂住，所以这条路实际已覆盖）、
// 系统库（/apex 下的 libart 等，不在 /data/ 补丁范围内）、静态链接
// 代码与手写 syscall 仍会绕过。下面只加引擎安全支持的符号。
// ---------------------------------------------------------------------------

// 把 dirfd 相对路径解析为绝对路径（调用方 free 返回值）。
// 失败时返回 nullptr——调用方原样走真实函数（fail-open），绝不崩溃，
// 也绝不返回半成品路径。以下情况一律返回 nullptr：
//   - 绝对路径 / 空路径 / dirfd == AT_FDCWD（本来就不需要解析）；
//   - dirfd 不是目录（此时内核应返回 ENOTDIR；硬解析会把 ENOTDIR
//     变成 ENOENT，所以直接放行，保持原有 errno 语义）；
//   - readlink 失败，或目标带 " (deleted)" 后缀（目录已被删但 fd 仍
//     有效时内核仍能经 fd 打开；硬解析会把一次本可成功的调用变成
//     ENOENT，所以放行）；
//   - real_readlink / real_fstat 尚未解析（理论上 install 时已全部
//     解析，见 resolveRealsViaDlsym；这里只是防御）。
// 注意：readlink + open 不是原子的（中间目录被改名会有竞态），但对
// 指纹重定向而言可接受；失败时 open 自会返回正确的 errno。
// 递归安全：只调 real_* 函数指针（直接进 libc），不经过本文件的包装，
// 且不调 tryRedirect（fd 路径是内部使用的，不应被重定向）。
char *resolveAtPath(int dirfd, const char *path) {
    if (path == nullptr || path[0] == '\0' || path[0] == '/' || dirfd == AT_FDCWD) {
        return nullptr;
    }
    if (real_readlink == nullptr || real_fstat == nullptr) {
        return nullptr;
    }
    struct stat st{};
    if (real_fstat(dirfd, &st) != 0 || !S_ISDIR(st.st_mode)) {
        return nullptr;
    }
    char fdLink[64];
    snprintf(fdLink, sizeof(fdLink), "/proc/self/fd/%d", dirfd);
    char base[PATH_MAX];
    ssize_t n = real_readlink(fdLink, base, sizeof(base) - 1);
    if (n <= 0) {
        // Same fail-closed rule as the deleted-dir case
        // below: an unresolvable .. escape is sunk.
        if (strcmp(path, "..") == 0
                || strncmp(path, "../", 3) == 0
                || strstr(path, "/../") != nullptr) {
            return IO::blockedSinkPath();
        }
        return nullptr;
    }
    base[n] = '\0';
    if (strstr(base, " (deleted)") != nullptr) {
        // Patch136 gap3: a .. escape from a deleted dirfd
        // cannot be scope-checked (the base is gone), so
        // it fails closed to the sink instead of resolving
        // through the deleted dir's parent unchecked. A
        // plain child of the held dirfd keeps the old
        // pass-through (kernel resolves it via the fd).
        if (strcmp(path, "..") == 0
                || strncmp(path, "../", 3) == 0
                || strstr(path, "/../") != nullptr) {
            return IO::blockedSinkPath();
        }
        return nullptr;
    }
    size_t baseLen = strlen(base);
    size_t pathLen = strlen(path);
    bool slash = baseLen > 0 && base[baseLen - 1] == '/';
    size_t total = baseLen + 1 + pathLen + 1;
    char *out = static_cast<char *>(malloc(total));
    if (out == nullptr) {
        return nullptr;
    }
    if (slash) {
        snprintf(out, total, "%s%s", base, path);
    } else {
        snprintf(out, total, "%s/%s", base, path);
    }
    return out;
}

// 把 libc 返回的路径（readlink/getcwd 的结果）按同一套重定向规则改写，
// 原地进行。readlink 不补 NUL，getcwd 补 NUL（nulTerminated 区分）。
// 改写后放不下时原样保留真实值（fail-open），绝不截断、不越界。
// 返回新的长度；未改写时返回原长度。
ssize_t rewriteReturnedPath(char *buf, size_t bufsiz, ssize_t len, bool nulTerminated) {
    if (buf == nullptr || len <= 0 || bufsiz == 0) {
        return len;
    }
    char *tmp = static_cast<char *>(malloc(static_cast<size_t>(len) + 1));
    if (tmp == nullptr) {
        return len;
    }
    memcpy(tmp, buf, static_cast<size_t>(len));
    tmp[len] = '\0';
    const char *redir = tryRedirect(tmp);
    ssize_t outLen = len;
    if (redir != nullptr && redir != tmp) {
        size_t redirLen = strlen(redir);
        bool fits = nulTerminated ? (redirLen + 1 <= bufsiz) : (redirLen <= bufsiz);
        if (fits) {
            memcpy(buf, redir, redirLen);
            if (nulTerminated) {
                buf[redirLen] = '\0';
            }
            outLen = static_cast<ssize_t>(redirLen);
        }
        releaseRedirect(tmp, redir);
    }
    free(tmp);
    return outLen;
}

int my_open(const char *path, int flags, ...) {
    mode_t mode = 0;
    if (flags & (O_CREAT | O_TMPFILE)) {
        va_list ap;
        va_start(ap, flags);
        mode = static_cast<mode_t>(va_arg(ap, int));
        va_end(ap);
    }
    const char *redir = tryRedirect(path);
    if (sinkCreateBlocked(redir,
            (flags & (O_CREAT | O_TMPFILE)) != 0)) {
        releaseRedirect(path, redir);
        errno = ENOENT;
        return -1;
    }
    int r = real_open(redir, flags, mode);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r < 0 && savedErrno == EACCES) logDenied("open", path);
    traceOpen("NativeIO.open", path, redir, r >= 0, savedErrno);
    if (r >= 0) patch129TrackFd(r, path, redir);
    errno = savedErrno;
    releaseRedirect(path, redir);
    return r;
}

int my_openat(int dirfd, const char *path, int flags, ...) {
    // Patch 78: entry trace on data paths (see traceDataPathEntry)
    // — the base.gs open is a single call and the post-call
    // traceOpen line can fold into the mundane bucket, so the entry
    // line is what proves the open was attempted.
    traceDataPathEntry("NativeIO.openat-entry", path);
    mode_t mode = 0;
    if (flags & (O_CREAT | O_TMPFILE)) {
        va_list ap;
        va_start(ap, flags);
        mode = static_cast<mode_t>(va_arg(ap, int));
        va_end(ap);
    }
    if (path == nullptr) {
        return real_openat(dirfd, path, flags, mode);
    }
    // Patch 26: dirfd != AT_FDCWD 时先解析为绝对路径再重定向（Audit 8
    // 的缺口）。解析失败（resolved == nullptr）时原样走真实函数。
    char *resolved = resolveAtPath(dirfd, path);
    const char *effective = resolved != nullptr ? resolved : path;
    int useDirfd = resolved != nullptr ? AT_FDCWD : dirfd;
    const char *redir = tryRedirect(effective);
    if (sinkCreateBlocked(redir,
            (flags & (O_CREAT | O_TMPFILE)) != 0)) {
        releaseRedirect(effective, redir);
        free(resolved);
        errno = ENOENT;
        return -1;
    }
    int r = real_openat(useDirfd, redir, flags, mode);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r < 0 && savedErrno == EACCES) logDenied("openat", path);
    traceOpen("NativeIO.openat", effective, redir, r >= 0, savedErrno);
    if (r >= 0) patch129TrackFd(r, effective, redir);
    errno = savedErrno;
    releaseRedirect(effective, redir);
    free(resolved);
    return r;
}

int my___open_2(const char *path, int flags) {
    const char *redir = tryRedirect(path);
    if (sinkCreateBlocked(redir,
            (flags & (O_CREAT | O_TMPFILE)) != 0)) {
        releaseRedirect(path, redir);
        errno = ENOENT;
        return -1;
    }
    int r = real___open_2(redir, flags);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r < 0 && savedErrno == EACCES) logDenied("__open_2", path);
    traceOpen("NativeIO.__open_2", path, redir, r >= 0, savedErrno);
    if (r >= 0) patch129TrackFd(r, path, redir);
    errno = savedErrno;
    releaseRedirect(path, redir);
    return r;
}

int my___openat_2(int dirfd, const char *path, int flags) {
    if (path == nullptr) {
        return real___openat_2(dirfd, path, flags);
    }
    // Patch 26: 同 my_openat，dirfd 相对路径先解析再重定向。
    char *resolved = resolveAtPath(dirfd, path);
    const char *effective = resolved != nullptr ? resolved : path;
    int useDirfd = resolved != nullptr ? AT_FDCWD : dirfd;
    const char *redir = tryRedirect(effective);
    if (sinkCreateBlocked(redir,
            (flags & (O_CREAT | O_TMPFILE)) != 0)) {
        releaseRedirect(effective, redir);
        free(resolved);
        errno = ENOENT;
        return -1;
    }
    int r = real___openat_2(useDirfd, redir, flags);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r < 0 && savedErrno == EACCES) logDenied("__openat_2", path);
    traceOpen("NativeIO.__openat_2", effective, redir, r >= 0, savedErrno);
    if (r >= 0) patch129TrackFd(r, effective, redir);
    errno = savedErrno;
    releaseRedirect(effective, redir);
    free(resolved);
    return r;
}

FILE *my_fopen(const char *path, const char *mode) {
    const char *redir = tryRedirect(path);
    if (sinkCreateBlocked(redir, fopenModeCreates(mode))) {
        releaseRedirect(path, redir);
        errno = ENOENT;
        return nullptr;
    }
    FILE *f = real_fopen(redir, mode);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (f == nullptr && savedErrno == EACCES) logDenied("fopen", path);
    traceOpen("NativeIO.fopen", path, redir, f != nullptr, savedErrno);
    if (f != nullptr) patch129TrackFd(fileno(f), path, redir);
    errno = savedErrno;
    releaseRedirect(path, redir);
    return f;
}

// Patch 76: create the missing parents of a REDIRECTED path before
// the real mkdir/mkdirat call. Only ever called with redir != path,
// i.e. a path the redirect rules already rewrote into the clone's own
// blackbox tree — never for an unredirected (host) path. Walks the
// path's parent prefixes shortest-first with real_mkdirat (direct
// libc pointer, never the wrapper — no recursion, no redirect
// re-check). Every failure is ignored (fail-open): if a parent cannot
// be created, the real mkdir/mkdirat call below still runs and
// returns its own errno, so the caller's errno semantics are
// preserved. errno is saved/restored around the walk so a failed
// parent probe never leaks a stale errno into a succeeding call.
static void ensureRedirectedParents(const char *redir) {
    if (redir == nullptr || redir[0] != '/' || real_mkdirat == nullptr) {
        return;
    }
    int savedErrno = errno;
    size_t len = strlen(redir);
    char *buf = static_cast<char *>(malloc(len + 1));
    if (buf == nullptr) {
        errno = savedErrno;
        return;
    }
    memcpy(buf, redir, len + 1);
    // Start at 1: the '/' at 0 is the root, never a parent to create.
    // Stop before the leaf (the last component is the caller's mkdir
    // target, not a parent). Each '/' found truncates buf to that
    // parent prefix for one real_mkdirat attempt.
    for (size_t i = 1; i < len; ++i) {
        if (buf[i] == '/') {
            buf[i] = '\0';
            real_mkdirat(AT_FDCWD, buf, 0777);
            buf[i] = '/';
        }
    }
    free(buf);
    errno = savedErrno;
}

int my_mkdir(const char *path, mode_t mode) {
    // Patch 77: entry trace BEFORE tryRedirect (see traceMkdirEntry).
    traceMkdirEntry("NativeIO.mkdir-entry", path);
    const char *redir = tryRedirect(path);
    // Patch 76: a redirected mkdir whose real parent does not exist
    // yet fails ENOENT even though the leaf itself is creatable —
    // exactly what killed Mako's Dart main() (Diagnostics #27:
    // mkdirat on the fake /data/user/0/<pkg> failed ENOENT, not
    // EACCES, so the call WAS redirected and died downstream).
    // Create the missing parents of the REDIRECTED path first.
    // All parents are inside the clone's own blackbox tree; an
    // unredirected path (redir == path) is never touched, so nothing
    // is ever created under host /data/user/0.
    if (sinkCreateBlocked(redir, true)) {
        releaseRedirect(path, redir);
        errno = ENOENT;
        return -1;
    }
    if (redir != nullptr && redir != path) {
        ensureRedirectedParents(redir);
    }
    int r = real_mkdir(redir, mode);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r != 0 && savedErrno == EACCES) logDenied("mkdir", path);
    traceOpen("NativeIO.mkdir", path, redir, r == 0, savedErrno);
    errno = savedErrno;
    releaseRedirect(path, redir);
    return r;
}

int my_mkdirat(int dirfd, const char *path, mode_t mode) {
    // Patch 77: entry trace BEFORE resolveAtPath/tryRedirect.
    traceMkdirEntry("NativeIO.mkdirat-entry", path);
    if (path == nullptr) {
        return real_mkdirat(dirfd, path, mode);
    }
    // Patch 26: 同 my_openat，dirfd 相对路径先解析再重定向。
    char *resolved = resolveAtPath(dirfd, path);
    const char *effective = resolved != nullptr ? resolved : path;
    int useDirfd = resolved != nullptr ? AT_FDCWD : dirfd;
    const char *redir = tryRedirect(effective);
    // Patch 76: 同 my_mkdir — Dart's Directory::Create is a
    // single-level mkdirat(AT_FDCWD, fake, 0777); if the real parent
    // (.../blackbox/data/user/0) is missing (e.g. the install was
    // really an update, which never runs CreateUserExecutor), the
    // redirected call fails ENOENT and Dart's main() dies before any
    // UI builds. Create the redirected parents first (fail-open).
    if (sinkCreateBlocked(redir, true)) {
        releaseRedirect(effective, redir);
        free(resolved);
        errno = ENOENT;
        return -1;
    }
    if (redir != nullptr && redir != effective) {
        ensureRedirectedParents(redir);
    }
    int r = real_mkdirat(useDirfd, redir, mode);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r != 0 && savedErrno == EACCES) logDenied("mkdirat", path);
    traceOpen("NativeIO.mkdirat", effective, redir, r == 0, savedErrno);
    errno = savedErrno;
    releaseRedirect(effective, redir);
    free(resolved);
    return r;
}

int my_access(const char *path, int mode) {
    const char *redir = tryRedirect(path);
    int r = real_access(redir, mode);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r != 0 && savedErrno == EACCES) logDenied("access", path);
    traceSensitivePath("NativeIO.access", path, redir, r == 0, savedErrno);
    errno = savedErrno;
    releaseRedirect(path, redir);
    return r;
}

int my_faccessat(int dirfd, const char *path, int mode, int flag) {
    if (path == nullptr) {
        return real_faccessat(dirfd, path, mode, flag);
    }
    // Patch 26: 同 my_openat，dirfd 相对路径先解析再重定向。
    char *resolved = resolveAtPath(dirfd, path);
    const char *effective = resolved != nullptr ? resolved : path;
    int useDirfd = resolved != nullptr ? AT_FDCWD : dirfd;
    const char *redir = tryRedirect(effective);
    int r = real_faccessat(useDirfd, redir, mode, flag);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r != 0 && savedErrno == EACCES) logDenied("faccessat", path);
    traceSensitivePath("NativeIO.faccessat", effective, redir, r == 0, savedErrno);
    errno = savedErrno;
    releaseRedirect(effective, redir);
    free(resolved);
    return r;
}

int my_fstatat(int dirfd, const char *path, struct stat *buf, int flags) {
    if (path == nullptr) {
        return real_fstatat(dirfd, path, buf, flags);
    }
    // Patch 26: 同 my_openat。fake 文件的一致性就靠这里：stat 一个被
    // 重定向的路径时，描述的是 fake 文件本身（真实磁盘文件），而不是
    // 原 /proc 文件——所以 size/mode/inode 都是 fake 文件的真实值。
    char *resolved = resolveAtPath(dirfd, path);
    const char *effective = resolved != nullptr ? resolved : path;
    int useDirfd = resolved != nullptr ? AT_FDCWD : dirfd;
    const char *redir = tryRedirect(effective);
    int r = real_fstatat(useDirfd, redir, buf, flags);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r != 0 && savedErrno == EACCES) logDenied("fstatat", path);
    traceSensitivePath("NativeIO.fstatat", effective, redir, r == 0, savedErrno);
    errno = savedErrno;
    releaseRedirect(effective, redir);
    free(resolved);
    return r;
}

int my_fstatat64(int dirfd, const char *path, struct stat64 *buf, int flags) {
    if (path == nullptr) {
        return real_fstatat64(dirfd, path, buf, flags);
    }
    // Patch 26: 同 my_fstatat。
    char *resolved = resolveAtPath(dirfd, path);
    const char *effective = resolved != nullptr ? resolved : path;
    int useDirfd = resolved != nullptr ? AT_FDCWD : dirfd;
    const char *redir = tryRedirect(effective);
    // Patch 78: entry trace on the resolved data path (see
    // traceDataPathEntry) — the createSync re-check must be visible
    // even when it succeeds on a mundane path.
    traceDataPathEntry("NativeIO.fstatat64-entry", effective);
    int r = real_fstatat64(useDirfd, redir, buf, flags);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r != 0 && savedErrno == EACCES) logDenied("fstatat64", path);
    traceSensitivePath("NativeIO.fstatat64", effective, redir, r == 0, savedErrno);
    // Patch 78: data-path post-call line with result + errno —
    // traceSensitivePath above stays silent for /data/user/0/...
    // (mundane), which hid the re-check in every export.
    traceFstatat64DataPath("NativeIO.fstatat64", effective, redir, r == 0, savedErrno);
    errno = savedErrno;
    releaseRedirect(effective, redir);
    free(resolved);
    return r;
}

int my_unlink(const char *path) {
    const char *redir = tryRedirect(path);
    int r = real_unlink(redir);
    releaseRedirect(path, redir);
    return r;
}

int my_unlinkat(int dirfd, const char *path, int flags) {
    if (path == nullptr) {
        return real_unlinkat(dirfd, path, flags);
    }
    // Patch 26: 同 my_openat，dirfd 相对路径先解析再重定向。
    char *resolved = resolveAtPath(dirfd, path);
    const char *effective = resolved != nullptr ? resolved : path;
    int useDirfd = resolved != nullptr ? AT_FDCWD : dirfd;
    const char *redir = tryRedirect(effective);
    int r = real_unlinkat(useDirfd, redir, flags);
    releaseRedirect(effective, redir);
    free(resolved);
    return r;
}

int my_rename(const char *oldp, const char *newp) {
    const char *ro = tryRedirect(oldp);
    const char *rn = tryRedirect(newp);
    if (sinkCreateBlocked(rn, true)) {
        releaseRedirect(oldp, ro);
        releaseRedirect(newp, rn);
        errno = ENOENT;
        return -1;
    }
    int r = real_rename(ro, rn);
    releaseRedirect(oldp, ro);
    releaseRedirect(newp, rn);
    return r;
}

int my_renameat(int olddirfd, const char *oldp, int newdirfd, const char *newp) {
    if (oldp == nullptr || newp == nullptr) {
        return real_renameat(olddirfd, oldp, newdirfd, newp);
    }
    // Patch 26: 两端各自独立解析（任一端解析失败只影响该端，另一端仍
    // 按解析结果走；两端都失败时等价于原样放行）。
    char *resolvedOld = resolveAtPath(olddirfd, oldp);
    char *resolvedNew = resolveAtPath(newdirfd, newp);
    const char *effectiveOld = resolvedOld != nullptr ? resolvedOld : oldp;
    const char *effectiveNew = resolvedNew != nullptr ? resolvedNew : newp;
    int useOldDirfd = resolvedOld != nullptr ? AT_FDCWD : olddirfd;
    int useNewDirfd = resolvedNew != nullptr ? AT_FDCWD : newdirfd;
    const char *ro = tryRedirect(effectiveOld);
    const char *rn = tryRedirect(effectiveNew);
    if (sinkCreateBlocked(rn, true)) {
        releaseRedirect(effectiveOld, ro);
        releaseRedirect(effectiveNew, rn);
        free(resolvedOld);
        free(resolvedNew);
        errno = ENOENT;
        return -1;
    }
    int r = real_renameat(useOldDirfd, ro, useNewDirfd, rn);
    releaseRedirect(effectiveOld, ro);
    releaseRedirect(effectiveNew, rn);
    free(resolvedOld);
    free(resolvedNew);
    return r;
}

int my_rmdir(const char *path) {
    const char *redir = tryRedirect(path);
    int r = real_rmdir(redir);
    releaseRedirect(path, redir);
    return r;
}

int my_remove(const char *path) {
    const char *redir = tryRedirect(path);
    int r = real_remove(redir);
    releaseRedirect(path, redir);
    return r;
}

int my_chmod(const char *path, mode_t mode) {
    const char *redir = tryRedirect(path);
    if (sinkCreateBlocked(redir, true)) {
        releaseRedirect(path, redir);
        errno = ENOENT;
        return -1;
    }
    int r = real_chmod(redir, mode);
    releaseRedirect(path, redir);
    return r;
}

int my_truncate(const char *path, off_t length) {
    const char *redir = tryRedirect(path);
    if (sinkCreateBlocked(redir, true)) {
        releaseRedirect(path, redir);
        errno = ENOENT;
        return -1;
    }
    int r = real_truncate(redir, length);
    releaseRedirect(path, redir);
    return r;
}

DIR *my_opendir(const char *path) {
    const char *redir = tryRedirect(path);
    DIR *d = real_opendir(redir);
    int savedErrno = errno;
    if (d == nullptr && savedErrno == EACCES) logDenied("opendir", path);
    // Patch 129: a successful opendir owns a brand-new fd;
    // clear any stale cpuinfo/cpufreq tag that fd number
    // carried from an earlier file closed outside the
    // wrappers, so a later read cannot be mislabelled.
    if (d != nullptr) patch129ClearFd(dirfd(d));
    errno = savedErrno;
    releaseRedirect(path, redir);
    return d;
}

int my_stat(const char *path, struct stat *buf) {
    const char *redir = tryRedirect(path);
    int r = real_stat(redir, buf);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r != 0 && savedErrno == EACCES) logDenied("stat", path);
    traceSensitivePath("NativeIO.stat", path, redir, r == 0, savedErrno);
    errno = savedErrno;
    releaseRedirect(path, redir);
    return r;
}

int my_lstat(const char *path, struct stat *buf) {
    const char *redir = tryRedirect(path);
    int r = real_lstat(redir, buf);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r != 0 && savedErrno == EACCES) logDenied("lstat", path);
    traceSensitivePath("NativeIO.lstat", path, redir, r == 0, savedErrno);
    errno = savedErrno;
    releaseRedirect(path, redir);
    return r;
}

// Patch 76: lstat64 — same redirect as my_lstat. libflutter.so
// imports lstat64 (readelf --dyn-syms: lstat64@LIBC) but the table
// had only lstat, so any Dart/native lstat64 on a fake path read the
// HOST path (ENOENT for /data/user/0/<pkg>). Same shape as my_lstat;
// the 64-bit struct is the only difference.
int my_lstat64(const char *path, struct stat64 *buf) {
    const char *redir = tryRedirect(path);
    int r = real_lstat64(redir, buf);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r != 0 && savedErrno == EACCES) logDenied("lstat64", path);
    traceSensitivePath("NativeIO.lstat64", path, redir, r == 0, savedErrno);
    errno = savedErrno;
    releaseRedirect(path, redir);
    return r;
}

int my_stat64(const char *path, struct stat64 *buf) {
    const char *redir = tryRedirect(path);
    int r = real_stat64(redir, buf);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r != 0 && savedErrno == EACCES) logDenied("stat64", path);
    traceSensitivePath("NativeIO.stat64", path, redir, r == 0, savedErrno);
    errno = savedErrno;
    releaseRedirect(path, redir);
    return r;
}

// fd 版本无路径可重定向，仅做 EACCES 观测
int my_fstat(int fd, struct stat *buf) {
    int r = real_fstat(fd, buf);
    if (r != 0 && errno == EACCES) ALOGD("NativeIOHook: fstat EACCES for fd=%d", fd);
    return r;
}

int my_fstat64(int fd, struct stat64 *buf) {
    int r = real_fstat64(fd, buf);
    if (r != 0 && errno == EACCES) ALOGD("NativeIOHook: fstat64 EACCES for fd=%d", fd);
    return r;
}

int my_faccessat2(int dirfd, const char *path, int mode, int flags) {
    if (path == nullptr) {
        return real_faccessat2(dirfd, path, mode, flags);
    }
    // Patch 26: 同 my_openat，dirfd 相对路径先解析再重定向。
    char *resolved = resolveAtPath(dirfd, path);
    const char *effective = resolved != nullptr ? resolved : path;
    int useDirfd = resolved != nullptr ? AT_FDCWD : dirfd;
    const char *redir = tryRedirect(effective);
    int r = real_faccessat2(useDirfd, redir, mode, flags);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r != 0 && savedErrno == EACCES) logDenied("faccessat2", path);
    traceSensitivePath("NativeIO.faccessat2", effective, redir, r == 0, savedErrno);
    errno = savedErrno;
    releaseRedirect(effective, redir);
    free(resolved);
    return r;
}

// ---------------------------------------------------------------------------
// Patch 26 新增包装
// ---------------------------------------------------------------------------

// bionic 里 open/open64/openat/openat64/creat 最终都汇合到 __openat；
// 直接 import __openat 的调用方此前完全漏网（只有 fortified 的
// __open_2/__openat_2 被挂住）。注意这仍是 GOT 层面的覆盖：libc 内部
// 的 open() -> __openat() 调用不受影响，但调用方的 open/openat PLT 项
// 本就已被挂住，所以这条路实际已覆盖；真正新覆盖的是直接调 __openat
// 的代码。real___openat 为空只可能发生在符号根本不存在时——此时此包装
// 不可能被装上；防御性返回 ENOSYS，绝不空指针调用。
int my___openat(int dirfd, const char *path, int flags, ...) {
    mode_t mode = 0;
    if (flags & (O_CREAT | O_TMPFILE)) {
        va_list ap;
        va_start(ap, flags);
        mode = static_cast<mode_t>(va_arg(ap, int));
        va_end(ap);
    }
    if (real___openat == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    if (path == nullptr) {
        return real___openat(dirfd, path, flags, mode);
    }
    char *resolved = resolveAtPath(dirfd, path);
    const char *effective = resolved != nullptr ? resolved : path;
    int useDirfd = resolved != nullptr ? AT_FDCWD : dirfd;
    const char *redir = tryRedirect(effective);
    int r = real___openat(useDirfd, redir, flags, mode);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r < 0 && savedErrno == EACCES) logDenied("__openat", path);
    traceOpen("NativeIO.__openat", effective, redir, r >= 0, savedErrno);
    if (r >= 0) patch129TrackFd(r, effective, redir);
    errno = savedErrno;
    releaseRedirect(effective, redir);
    free(resolved);
    return r;
}

// __open：glibc 风格的直接 open 入口；bionic 是否导出此符号未在
// NDK 头文件里核实——不存在时此表项永远匹配不到，无任何影响；存在
// 且被 import 时则被覆盖。防御性处理同 my___openat。
int my___open(const char *path, int flags, ...) {
    mode_t mode = 0;
    if (flags & (O_CREAT | O_TMPFILE)) {
        va_list ap;
        va_start(ap, flags);
        mode = static_cast<mode_t>(va_arg(ap, int));
        va_end(ap);
    }
    if (real___open == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    const char *redir = tryRedirect(path);
    int r = real___open(redir, flags, mode);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r < 0 && savedErrno == EACCES) logDenied("__open", path);
    traceOpen("NativeIO.__open", path, redir, r >= 0, savedErrno);
    if (r >= 0) patch129TrackFd(r, path, redir);
    errno = savedErrno;
    releaseRedirect(path, redir);
    return r;
}

// creat/creat64：等价于 open(path, O_CREAT|O_WRONLY|O_TRUNC, mode)。
// arm64 上 creat64 与 creat 是同一实现（与既有 open64 -> my_open
// 共用 real_open 的做法一致），所以两个表项共用此包装。
int my_creat(const char *path, mode_t mode) {
    if (real_creat == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    const char *redir = tryRedirect(path);
    if (sinkCreateBlocked(redir, true)) {
        releaseRedirect(path, redir);
        errno = ENOENT;
        return -1;
    }
    int r = real_creat(redir, mode);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (r < 0 && savedErrno == EACCES) logDenied("creat", path);
    traceOpen("NativeIO.creat", path, redir, r >= 0, savedErrno);
    if (r >= 0) patch129ClearFd(r);
    errno = savedErrno;
    releaseRedirect(path, redir);
    return r;
}

FILE *my_freopen(const char *path, const char *mode, FILE *stream) {
    if (path == nullptr) {
        // NULL path = 复用原流，不涉及路径重定向，原样放行。
        return real_freopen(nullptr, mode, stream);
    }
    const char *redir = tryRedirect(path);
    if (sinkCreateBlocked(redir, fopenModeCreates(mode))) {
        releaseRedirect(path, redir);
        errno = ENOENT;
        return nullptr;
    }
    FILE *f = real_freopen(redir, mode, stream);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    if (f == nullptr && savedErrno == EACCES) logDenied("freopen", path);
    traceOpen("NativeIO.freopen", path, redir, f != nullptr, savedErrno);
    if (f != nullptr) patch129TrackFd(fileno(f), path, redir);
    errno = savedErrno;
    releaseRedirect(path, redir);
    return f;
}

// Patch 129 wrappers: the real call runs first and its
// result and errno are returned untouched; capture only
// observes the buffer the caller already received.
ssize_t my_read(int fd, void *buf, size_t count) {
    if (real_read == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    ssize_t r = real_read(fd, buf, count);
    int savedErrno = errno;
    patch129CaptureRead("read", fd, buf, r);
    // Patch242: tracked :443 flows only (discover=false, so
    // ordinary file reads never pay a getpeername).
    traceFlow242(fd, false, r, savedErrno, "read");
    errno = savedErrno;
    return r;
}

ssize_t my_pread(int fd, void *buf, size_t count, off_t offset) {
    if (real_pread == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    ssize_t r = real_pread(fd, buf, count, offset);
    int savedErrno = errno;
    patch129CaptureRead("pread", fd, buf, r);
    errno = savedErrno;
    return r;
}

ssize_t my_pread64(int fd, void *buf, size_t count, long long offset) {
    if (real_pread64 == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    ssize_t r = real_pread64(fd, buf, count, offset);
    int savedErrno = errno;
    patch129CaptureRead("pread64", fd, buf, r);
    errno = savedErrno;
    return r;
}

size_t my_fread(void *ptr, size_t size, size_t nmemb, FILE *stream) {
    if (real_fread == nullptr) {
        errno = ENOSYS;
        return 0;
    }
    size_t r = real_fread(ptr, size, nmemb, stream);
    int savedErrno = errno;
    if (r > 0 && size > 0 && stream != nullptr) {
        patch129CaptureRead("fread", fileno(stream), ptr,
                            static_cast<ssize_t>(r * size));
    }
    errno = savedErrno;
    return r;
}

char *my_fgets(char *s, int size, FILE *stream) {
    if (real_fgets == nullptr) {
        errno = ENOSYS;
        return nullptr;
    }
    char *r = real_fgets(s, size, stream);
    int savedErrno = errno;
    if (r != nullptr && stream != nullptr) {
        patch129CaptureRead("fgets", fileno(stream), r,
                            static_cast<ssize_t>(strlen(r)));
    }
    errno = savedErrno;
    return r;
}

int my_close(int fd) {
    if (real_close == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    // Clear before the real close: the fd number cannot be
    // reused until close returns, so this can never clear a
    // newer open tracking, and a failed close only loses
    // capture for that fd, never invents it.
    patch129ClearFd(fd);
    flowCloseSummary241(fd);  // Patch241, log-only, before close
    flowForget241(fd);
    return real_close(fd);
}

int my_fclose(FILE *stream) {
    if (real_fclose == nullptr) {
        errno = ENOSYS;
        return EOF;
    }
    if (stream != nullptr) {
        int fd244 = fileno(stream);
        patch129ClearFd(fd244);
        // Patch244: fclose used to leak the flow slot.
        flowCloseSummary241(fd244);
        flowForget241(fd244);
    }
    return real_fclose(stream);
}

int my_dup(int oldFd) {
    if (real_dup == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    int r = real_dup(oldFd);
    int savedErrno = errno;
    if (r >= 0) { patch129CopyFd(oldFd, r); flowCopy243(oldFd, r); }
    errno = savedErrno;
    return r;
}

int my_dup2(int oldFd, int newFd) {
    if (real_dup2 == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    int r = real_dup2(oldFd, newFd);
    int savedErrno = errno;
    if (r >= 0 && oldFd != newFd) { patch129CopyFd(oldFd, r); flowCopy243(oldFd, r); }
    errno = savedErrno;
    return r;
}

int my_dup3(int oldFd, int newFd, int flags) {
    if (real_dup3 == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    int r = real_dup3(oldFd, newFd, flags);
    int savedErrno = errno;
    if (r >= 0 && oldFd != newFd) { patch129CopyFd(oldFd, r); flowCopy243(oldFd, r); }
    errno = savedErrno;
    return r;
}

// readlink：路径参数先重定向；返回的链接目标若是宿主真实路径
// （如 /proc/self/fd/<n> 指向 /data/data/<pkg>/...），再按同一套规则
// 改写后返回，保证与 open 重定向一致。改写不下时原样返回真实值。
// Patch 177: /proc/self/exe (and own-pid exe) answers the
// platform app_process64, exactly as on a real phone.
// Chromium base_paths needs it; without it WebView startup
// dereferences null and SIGSEGVs (diagnostics __14).
static bool isSelfExePath(const char *path) {
    if (path == nullptr) return false;
    if (strcmp(path, "/proc/self/exe") == 0) return true;
    char own[64];
    snprintf(own, sizeof(own), "/proc/%d/exe", (int) getpid());
    return strcmp(path, own) == 0;
}

static ssize_t serveSelfExe(char *buf, size_t bufsiz) {
    static const char kExe[] = "/system/bin/app_process64";
    size_t len = sizeof(kExe) - 1;
    if (bufsiz < len) len = bufsiz;
    memcpy(buf, kExe, len);
    return (ssize_t) len;
}

ssize_t my_readlink(const char *path, char *buf, size_t bufsiz) {
    if (isSelfExePath(path)) return serveSelfExe(buf, bufsiz);
    const char *redir = tryRedirect(path);
    ssize_t r = real_readlink(redir, buf, bufsiz);
    releaseRedirect(path, redir);
    if (r > 0) {
        r = rewriteReturnedPath(buf, bufsiz, r, false);
    }
    return r;
}

ssize_t my_readlinkat(int dirfd, const char *path, char *buf, size_t bufsiz) {
    if (path == nullptr) {
        return real_readlinkat(dirfd, path, buf, bufsiz);
    }
    char *resolved = resolveAtPath(dirfd, path);
    const char *effective = resolved != nullptr ? resolved : path;
    if (isSelfExePath(effective)) {
        free(resolved);
        return serveSelfExe(buf, bufsiz);
    }
    int useDirfd = resolved != nullptr ? AT_FDCWD : dirfd;
    const char *redir = tryRedirect(effective);
    ssize_t r = real_readlinkat(useDirfd, redir, buf, bufsiz);
    if (r > 0) {
        r = rewriteReturnedPath(buf, bufsiz, r, false);
    }
    releaseRedirect(effective, redir);
    free(resolved);
    return r;
}

// getcwd/__getcwd：cwd 本身若是宿主真实路径（如 /data/data/<pkg>），
// 按同一套规则改写后返回，使相对路径解析与 Java/redirect 层一致。
// buf == nullptr 时按 libc 约定 malloc 一份返回（调用方 free）。
char *my_getcwd(char *buf, size_t size) {
    if (buf == nullptr) {
        char tmp[PATH_MAX];
        char *r = real_getcwd(tmp, sizeof(tmp));
        if (r == nullptr) {
            return nullptr;
        }
        ssize_t len = static_cast<ssize_t>(strlen(tmp));
        rewriteReturnedPath(tmp, sizeof(tmp), len, true);
        size_t outLen = strlen(tmp) + 1;
        char *out = static_cast<char *>(malloc(outLen));
        if (out == nullptr) {
            errno = ENOMEM;
            return nullptr;
        }
        memcpy(out, tmp, outLen);
        return out;
    }
    char *r = real_getcwd(buf, size);
    if (r != nullptr) {
        ssize_t len = static_cast<ssize_t>(strlen(r));
        rewriteReturnedPath(r, size, len, true);
    }
    return r;
}

// ---------------------------------------------------------------------------
// Patch 111 item 1: native MAC profile values, pushed from Java
// (NativeCore.setNativeMacProfile, called by BlackBoxLoader after
// applyUserProfile with VirtualUserSettings
// .effectiveMacAddressBytesForInterface values — the SAME bytes
// the Java NetworkInterface hook and /sys redirects serve, so
// native and Java can never disagree). Packed into one atomic
// u64 per interface kind (6 MAC bytes + valid flag in bit 48);
// until pushed, no rewrite happens (real values flow, fail-open).
//
// Slot investigation (why Diagnostics #13 showed ioctl=0):
// that export's HookHealth header is pkg=com.google.android
// .webview:sandboxed_process16, NOT Mako, and the counts are an
// early snapshot (installs=4, libs scanned=24) taken before
// Mako's own libs were loaded. Exports from a mature Mako
// process show the slots DO land (installs=21, scanned=209,
// ioctl=3 getifaddrs=2 netlink=6). "libs newly patched" counts
// every newly processed lib, not slot-bearing libs, which made
// "patched=16, slots=0" look like a patcher failure. It is a
// snapshot/process artifact: GOT slots exist only in libs that
// import the symbol, and rescans patch each lib as it loads.
// Patch 111 adds per-lib patchlib lines for the MAC-path
// symbols so the next export proves which lib each slot is in.
//
// Rewrite scope: MAC bytes ONLY, on wlan0/wlan1 (profile MAC),
// p2p0 and eth0 (per-interface derived, same as Java). IP
// addresses are NEVER rewritten (Agora/WebRTC ICE uses the
// local IP for call setup). lo/rmnet/tun and every other
// interface pass through untouched.
// ---------------------------------------------------------------------------

static std::atomic<unsigned long long> s_macWlan{0};
static std::atomic<unsigned long long> s_macP2p{0};
static std::atomic<unsigned long long> s_macEth{0};
static const unsigned long long kMacValidBit = 1ULL << 48;

static unsigned long long packMac(const unsigned char *bytes) {
    unsigned long long packed = kMacValidBit;
    for (int i = 0; i < 6; ++i) {
        packed |= (unsigned long long) bytes[i] << (8 * i);
    }
    return packed;
}

// Profile MAC for one interface name, or false = do not fake it
// (unknown interface, or Java has not pushed a profile yet).
static bool profileMacForInterface(const char *ifname,
                                   unsigned char out[6]) {
    if (ifname == nullptr || out == nullptr) return false;
    unsigned long long packed = 0;
    if (strcmp(ifname, "wlan0") == 0 || strcmp(ifname, "wlan1") == 0) {
        packed = s_macWlan.load(std::memory_order_relaxed);
    } else if (strcmp(ifname, "p2p0") == 0) {
        packed = s_macP2p.load(std::memory_order_relaxed);
    } else if (strcmp(ifname, "eth0") == 0) {
        packed = s_macEth.load(std::memory_order_relaxed);
    } else {
        return false;
    }
    if ((packed & kMacValidBit) == 0) return false;
    for (int i = 0; i < 6; ++i) {
        out[i] = (unsigned char) ((packed >> (8 * i)) & 0xFF);
    }
    return true;
}

static std::string macToString(const unsigned char mac[6]) {
    char buf[18];
    snprintf(buf, sizeof(buf), "%02x:%02x:%02x:%02x:%02x:%02x",
             mac[0], mac[1], mac[2], mac[3], mac[4], mac[5]);
    return std::string(buf);
}

// ---------------------------------------------------------------------------
// Patch 49: ioctl + getifaddrs — same GOT patcher, same fail-open rules.
// The prime suspect is SIOCGIFHWADDR (0x8927): the real Wi-Fi MAC, read
// natively — no Java hook can see it, and no Java fake covers it.
// The returned MAC itself is NOT logged (only the fact of the read:
// interface + request + fd target) — the call is the evidence.
// ---------------------------------------------------------------------------

static const char *ioctlRequestName(unsigned long request) {
    switch (request) {
        case SIOCGIFHWADDR: return "SIOCGIFHWADDR";
        case SIOCGIFADDR: return "SIOCGIFADDR";
        case SIOCGIFNETMASK: return "SIOCGIFNETMASK";
        case SIOCGIFFLAGS: return "SIOCGIFFLAGS";
        case SIOCGIFBRDADDR: return "SIOCGIFBRDADDR";
        case SIOCGIFDSTADDR: return "SIOCGIFDSTADDR";
        case SIOCGIFMTU: return "SIOCGIFMTU";
        case SIOCGIFINDEX: return "SIOCGIFINDEX";
        case SIOCGIFCONF: return "SIOCGIFCONF";
        case SIOCSIFHWADDR: return "SIOCSIFHWADDR";
        case SIOCSIFADDR: return "SIOCSIFADDR";
        case SIOCSIFNETMASK: return "SIOCSIFNETMASK";
        case SIOCSIFFLAGS: return "SIOCSIFFLAGS";
        default: return nullptr;
    }
}

// SIOC* network codes 0x8900-0x89FF + wireless extensions 0x8B00-0x8BFF.
// Only these are logged: binder/ashmem ioctls fire at IPC rates and can
// leak no identity, so they stay silent (see NOT_DONE.md Patch 49 —
// the brief's "or fd target looks like a network device" clause is
// deliberately narrowed to SIOC* for this reason; a non-SIOC ioctl on
// a socket, e.g. FIONBIO, cannot read an address or MAC).
static bool isNetworkIoctl(unsigned long request) {
    return (request >= 0x8900 && request <= 0x89FF) ||
           (request >= 0x8B00 && request <= 0x8BFF);
}

int my_ioctl(int fd, unsigned long request, ...) {
    void *arg = nullptr;
    {
        va_list ap;
        va_start(ap, request);
        arg = va_arg(ap, void *);
        va_end(ap);
    }
    if (real_ioctl == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    int r = real_ioctl(fd, request, arg);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    // Patch 111 item 1: SIOCGIFHWADDR returns the real MAC in
    // ifr_hwaddr.sa_data — overwrite it with the profile MAC for
    // wlan0/wlan1/p2p0/eth0 (same bytes Java serves). Only on
    // success, only for an Ethernet-family reply (sa_family
    // ARPHRD_ETHER=1; the kernel fills it for these interfaces).
    // IP ioctls (SIOCGIFADDR etc.) are never rewritten.
    bool macRewritten = false;
    unsigned char profileMac[6];
    std::string rewrittenIface;
    if (r == 0 && request == SIOCGIFHWADDR && arg != nullptr) {
        struct ifreq *ifr = static_cast<struct ifreq *>(arg);
        char name[IFNAMSIZ + 1];
        memcpy(name, ifr->ifr_name, IFNAMSIZ);
        name[IFNAMSIZ] = '\0';
        if (ifr->ifr_hwaddr.sa_family == 1 &&
            profileMacForInterface(name, profileMac)) {
            memcpy(ifr->ifr_hwaddr.sa_data, profileMac, 6);
            macRewritten = true;
            rewrittenIface = name;
        }
    }
    if (isNetworkIoctl(request)) {
        // fd -> target via the saved real readlink (never the wrapper:
        // resolveAtPath already relies on real_readlink for the same
        // reason — a wrapped readlink here would recurse into logging).
        std::string fdTarget = "?";
        if (real_readlink != nullptr) {
            char link[64];
            snprintf(link, sizeof(link), "/proc/self/fd/%d", fd);
            char target[PATH_MAX];
            ssize_t n = real_readlink(link, target, sizeof(target) - 1);
            if (n > 0) {
                target[n] = '\0';
                fdTarget = target;
            }
        }
        // ifreq name: only valid to read for SIOC* requests (the caller
        // must have passed a struct ifreq — the kernel reads the same
        // field, so a live call guarantees a valid pointer). SIOCGIFCONF
        // takes struct ifconf instead, whose first bytes are NOT a name.
        std::string ifname = "?";
        if (request == SIOCGIFCONF) {
            ifname = "(ifconf)";
        } else if (arg != nullptr) {
            const struct ifreq *ifr = static_cast<const struct ifreq *>(arg);
            char name[IFNAMSIZ + 1];
            memcpy(name, ifr->ifr_name, IFNAMSIZ);
            name[IFNAMSIZ] = '\0';
            if (name[0] != '\0') ifname = name;
        }
        const char *reqName = ioctlRequestName(request);
        char reqBuf[16];
        if (reqName == nullptr) {
            snprintf(reqBuf, sizeof(reqBuf), "0x%lX", request);
            reqName = reqBuf;
        }
        std::string value = ifname + " " + reqName + " " + fdTarget;
        if (r != 0) {
            value += " errno=";
            const char *en = errnoName(savedErrno);
            if (en != nullptr) {
                value += en;
            } else {
                value += std::to_string(savedErrno);
            }
        }
        std::string key = std::string("NativeIO.ioctl|") + ifname + "|" + reqName;
        if (macRewritten) {
            value += " mac=" + macToString(profileMac) + " (profile)";
        }
        emitNativeTrace("NativeIO.ioctl",
                        macRewritten ? "NATIVE-FAKE"
                                     : (r == 0 ? "NATIVE-REAL" : "NATIVE-ERROR"),
                        value, r == 0, "ok", key);
    }
    errno = savedErrno;
    return r;
}

// getifaddrs: walk the returned list (read-only — the CALLER still owns
// freeifaddrs) and log one line per interface with its kernel address.
// The address IS the real one: getifaddrs reads kernel state directly,
// the Java LinkProperties fake does not cover it — that is exactly the
// finding this patch is meant to surface. AF_PACKET etc. (no IP
// address) are skipped; a failed call logs one NATIVE-ERROR line.
int my_getifaddrs(struct ifaddrs **ifap) {
    if (real_getifaddrs == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    int r = real_getifaddrs(ifap);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    // Patch 111 item 1: AF_PACKET entries carry the real MAC in
    // sockaddr_ll.sll_addr — overwrite with the profile MAC for
    // wlan0/wlan1/p2p0/eth0. AF_INET/AF_INET6 entries (the IP
    // addresses Agora/WebRTC ICE depends on) are NEVER touched.
    // The caller still owns the list (freeifaddrs unchanged).
    if (r == 0 && ifap != nullptr && *ifap != nullptr) {
        for (struct ifaddrs *ifa = *ifap; ifa != nullptr;
             ifa = ifa->ifa_next) {
            if (ifa->ifa_addr == nullptr ||
                ifa->ifa_addr->sa_family != AF_PACKET ||
                ifa->ifa_name == nullptr) {
                continue;
            }
            unsigned char profileMac[6];
            if (!profileMacForInterface(ifa->ifa_name, profileMac)) {
                continue;
            }
            unsigned char *ll =
                    reinterpret_cast<unsigned char *>(ifa->ifa_addr);
            // sll_halen at offset 11; only rewrite a full 6-byte
            // Ethernet address (halen >= 6).
            if (ll[11] < 6) continue;
            memcpy(ll + 12, profileMac, 6);
            std::string value = std::string(ifa->ifa_name) +
                    " AF_PACKET mac=" + macToString(profileMac) +
                    " (profile)";
            std::string key = std::string("NativeIO.getifaddrs|") +
                    ifa->ifa_name + "|AF_PACKET";
            emitNativeTrace("NativeIO.getifaddrs", "NATIVE-FAKE",
                            value, true, "ok", key);
        }
    }
    if (r == 0 && ifap != nullptr && *ifap != nullptr) {
        for (struct ifaddrs *ifa = *ifap; ifa != nullptr; ifa = ifa->ifa_next) {
            if (ifa->ifa_addr == nullptr) continue;
            int family = ifa->ifa_addr->sa_family;
            const char *famName = nullptr;
            char addrBuf[INET6_ADDRSTRLEN];
            if (family == AF_INET) {
                const struct sockaddr_in *sin =
                        reinterpret_cast<const struct sockaddr_in *>(ifa->ifa_addr);
                if (inet_ntop(AF_INET, &sin->sin_addr, addrBuf, sizeof(addrBuf)) == nullptr) {
                    continue;
                }
                famName = "IPv4";
            } else if (family == AF_INET6) {
                const struct sockaddr_in6 *sin6 =
                        reinterpret_cast<const struct sockaddr_in6 *>(ifa->ifa_addr);
                if (inet_ntop(AF_INET6, &sin6->sin6_addr, addrBuf, sizeof(addrBuf)) == nullptr) {
                    continue;
                }
                famName = "IPv6";
            } else {
                continue;  // AF_PACKET etc. — no printable address, skip
            }
            std::string ifname(ifa->ifa_name == nullptr ? "?" : ifa->ifa_name);
            std::string value = ifname + " " + famName + " " + addrBuf;
            std::string key = std::string("NativeIO.getifaddrs|") + ifname + "|" + famName;
            emitNativeTrace("NativeIO.getifaddrs", "NATIVE-REAL", value, true, "ok", key);
        }
    } else if (r != 0) {
        std::string value = "getifaddrs failed errno=";
        const char *en = errnoName(savedErrno);
        if (en != nullptr) {
            value += en;
        } else {
            value += std::to_string(savedErrno);
        }
        emitNativeTrace("NativeIO.getifaddrs", "NATIVE-ERROR", value, false,
                        "ok", "NativeIO.getifaddrs|error");
    }
    errno = savedErrno;
    return r;
}

// ---------------------------------------------------------------------------
// Patch 51: NETLINK_ROUTE logging — the modern way to read MAC/IP
// without ioctl (Diagnostics #26 ruled ioctl out with proof: ioctl=5
// slots patched, zero NativeIO.ioctl lines — Meto never calls ioctl).
// A NETLINK_ROUTE socket (RTM_GETLINK = link + hardware address,
// RTM_GETADDR = addresses) is invisible to the P49/P50 ioctl hook,
// so sendmsg/sendto/recvmsg/recv are patched here in the same GOT
// table. MEASUREMENT ONLY: only the small header is decoded (message
// type + ifindex + interface name) — never attributes, never payloads,
// never the MAC/address itself. Only NETLINK_ROUTE sockets are ever
// logged: socket() remembers fds created with AF_NETLINK /
// NETLINK_ROUTE, and every log first re-checks the fd with
// ::getsockopt(SO_DOMAIN) — a closed netlink fd recycled for a TCP
// socket would otherwise be misclassified. ::getsockopt and
// if_indextoname are called directly from libblackbox.so, whose PLT
// is never GOT-patched, so neither can recurse into these wrappers.
// RTM_* values verified against the kernel UAPI header
// (linux/rtnetlink.h): NEWLINK=16, DELLINK=17, GETLINK=18, SETLINK=19,
// NEWADDR=20, DELADDR=21, GETADDR=22, NEWROUTE=24, DELROUTE=25,
// GETROUTE=26, NEWNEIGH=28, DELNEIGH=29, GETNEIGH=30. NOTE — the
// Patch 51 brief wrote "RTM_GETLINK (16)": that is wrong, 16 is
// RTM_NEWLINK (the reply); a GETLINK request is 18. The decoder
// below uses the header values, not the brief's. The nlmsghdr is
// decoded by hand (memcpy, no struct dependency) so the build does
// not depend on linux/netlink.h being in the NDK sysroot.
// ---------------------------------------------------------------------------

#ifndef AF_NETLINK
#define AF_NETLINK 16
#endif
#ifndef NETLINK_ROUTE
#define NETLINK_ROUTE 0
#endif
#ifndef SO_DOMAIN
#define SO_DOMAIN 39
#endif
#ifndef RTM_NEWLINK
#define RTM_NEWLINK 16
#endif
#ifndef RTM_DELLINK
#define RTM_DELLINK 17
#endif
#ifndef RTM_GETLINK
#define RTM_GETLINK 18
#endif
#ifndef RTM_SETLINK
#define RTM_SETLINK 19
#endif
#ifndef RTM_NEWADDR
#define RTM_NEWADDR 20
#endif
#ifndef RTM_DELADDR
#define RTM_DELADDR 21
#endif
#ifndef RTM_GETADDR
#define RTM_GETADDR 22
#endif
#ifndef RTM_NEWROUTE
#define RTM_NEWROUTE 24
#endif
#ifndef RTM_DELROUTE
#define RTM_DELROUTE 25
#endif
#ifndef RTM_GETROUTE
#define RTM_GETROUTE 26
#endif
#ifndef RTM_NEWNEIGH
#define RTM_NEWNEIGH 28
#endif
#ifndef RTM_DELNEIGH
#define RTM_DELNEIGH 29
#endif
#ifndef RTM_GETNEIGH
#define RTM_GETNEIGH 30
#endif
#ifndef NLMSG_ERROR
#define NLMSG_ERROR 2
#endif
#ifndef NLMSG_DONE
#define NLMSG_DONE 3
#endif

// Message-type name. Direction disambiguates the shared numbers: 16
// is RTM_GETLINK in a request and RTM_NEWLINK in a reply; same for
// 20/22/24/26/28/30. Anything else is "RTM_<n>" (numeric, honest).
static const char *netlinkTypeName(unsigned short type, bool isRequest,
                                   char *numBuf, size_t numBufSize) {
    if (type == NLMSG_ERROR) return "NLMSG_ERROR";
    if (type == NLMSG_DONE) return "NLMSG_DONE";
    if (isRequest) {
        switch (type) {
            case RTM_GETLINK: return "RTM_GETLINK";
            case RTM_GETADDR: return "RTM_GETADDR";
            case RTM_GETROUTE: return "RTM_GETROUTE";
            case RTM_GETNEIGH: return "RTM_GETNEIGH";
            case RTM_SETLINK: return "RTM_SETLINK";
            default: break;
        }
    } else {
        switch (type) {
            case RTM_NEWLINK: return "RTM_NEWLINK";
            case RTM_DELLINK: return "RTM_DELLINK";
            case RTM_NEWADDR: return "RTM_NEWADDR";
            case RTM_DELADDR: return "RTM_DELADDR";
            case RTM_NEWROUTE: return "RTM_NEWROUTE";
            case RTM_DELROUTE: return "RTM_DELROUTE";
            case RTM_NEWNEIGH: return "RTM_NEWNEIGH";
            case RTM_DELNEIGH: return "RTM_DELNEIGH";
            default: break;
        }
    }
    snprintf(numBuf, numBufSize, "RTM_%u", type);
    return numBuf;
}

// Decode the FIRST nlmsghdr of a netlink message (header only).
// Layout: nlmsg_len u32, nlmsg_type u16 (+4), nlmsg_flags u16,
// nlmsg_seq u32, nlmsg_pid u32 (16 bytes total). ifindex lives at
// the same offset in ifinfomsg / ifaddrmsg / ndmsg (family, pad,
// type, index — index is the first u32, offset 4 past the 16-byte
// header), so one read covers all three; struct rtmsg carries no
// ifindex in its header, so route messages report none. Returns
// false when there is no complete header to decode (caller logs
// nothing). Never reads past `len`; never touches attributes.
static bool decodeNetlinkMsg(const void *buf, size_t len, bool isRequest,
                             std::string *valueOut, std::string *kindOut) {
    if (buf == nullptr || len < 16 || valueOut == nullptr || kindOut == nullptr) {
        return false;
    }
    const unsigned char *p = static_cast<const unsigned char *>(buf);
    unsigned short type = 0;
    memcpy(&type, p + 4, sizeof(type));
    char numBuf[16];
    const char *name = netlinkTypeName(type, isRequest, numBuf, sizeof(numBuf));
    *kindOut = name;
    std::string value(name);
    bool hasIfindex = type == RTM_NEWLINK || type == RTM_DELLINK ||
                      type == RTM_GETLINK || type == RTM_SETLINK ||
                      type == RTM_NEWADDR || type == RTM_DELADDR ||
                      type == RTM_GETADDR || type == RTM_NEWNEIGH ||
                      type == RTM_DELNEIGH || type == RTM_GETNEIGH;
    if (hasIfindex && len >= 24) {
        int ifindex = 0;
        memcpy(&ifindex, p + 20, sizeof(ifindex));
        if (ifindex > 0) {
            value += " ifindex=" + std::to_string(ifindex);
            char ifname[IFNAMSIZ];
            if (::if_indextoname(static_cast<unsigned int>(ifindex), ifname) != nullptr &&
                ifname[0] != '\0') {
                value += " (";
                value += ifname;
                value += ")";
            }
        }
    }
    *valueOut = value;
    return true;
}

// NETLINK_ROUTE fds, remembered at socket() time. Bounded (64) with
// round-robin eviction — netlink sockets are rare, so the table
// never grows with traffic. The table alone is NOT trusted at log
// time (see isNetlinkRouteSocket): a closed fd may be recycled.
static const int kMaxNetlinkFds = 64;
static int s_netlinkFds[kMaxNetlinkFds];
static std::atomic<int> s_netlinkFdCount{0};
static int s_netlinkFdNext = 0;  // round-robin eviction slot (mutex-guarded)
static std::mutex s_netlinkFdMutex;

static void rememberNetlinkFd(int fd) {
    if (fd < 0) return;
    std::lock_guard<std::mutex> lock(s_netlinkFdMutex);
    int count = s_netlinkFdCount.load(std::memory_order_relaxed);
    for (int i = 0; i < count; ++i) {
        if (s_netlinkFds[i] == fd) return;
    }
    if (count < kMaxNetlinkFds) {
        s_netlinkFds[count] = fd;
        s_netlinkFdCount.store(count + 1, std::memory_order_relaxed);
    } else {
        s_netlinkFds[s_netlinkFdNext] = fd;
        s_netlinkFdNext = (s_netlinkFdNext + 1) % kMaxNetlinkFds;
    }
}

// True only when the fd was created as NETLINK_ROUTE *and still is
// one. The getsockopt check is the misclassification guard: without
// it, a netlink fd closed and recycled for a TCP/UDP socket would
// log ordinary traffic as netlink. ::getsockopt goes straight to
// libc (libblackbox.so is never GOT-patched), so it cannot recurse
// into my_socket/my_ioctl. A failed getsockopt means "not netlink"
// (fail-closed for the log line, fail-open for the call itself).
static bool isNetlinkRouteSocket(int fd) {
    if (fd < 0 || s_netlinkFdCount.load(std::memory_order_relaxed) == 0) return false;
    {
        std::lock_guard<std::mutex> lock(s_netlinkFdMutex);
        int count = s_netlinkFdCount.load(std::memory_order_relaxed);
        bool tracked = false;
        for (int i = 0; i < count; ++i) {
            if (s_netlinkFds[i] == fd) { tracked = true; break; }
        }
        if (!tracked) return false;
    }
    int domain = -1;
    socklen_t len = sizeof(domain);
    if (::getsockopt(fd, SOL_SOCKET, SO_DOMAIN, &domain, &len) != 0) return false;
    return domain == AF_NETLINK;
}

// One LiveTrace line for a netlink send/recv. Sample key is per
// (api, message type) — 1/sec, like the ioctl lines; the value
// carries the last ifindex + folded count. Counts toward the same
// 5000/process native cap (emitNativeTrace). A failed send still
// logs (the request type is the evidence); a failed recv has no
// reply to decode, so the recv wrappers only call this when bytes
// were actually received.
static void traceNetlink(const char *api, int fd, const void *buf, size_t len,
                         bool succeeded, int savedErrno, bool isRequest) {
    if (!isNetlinkRouteSocket(fd)) return;
    if (!traceGate()) return;
    std::string value;
    std::string kind;
    if (!decodeNetlinkMsg(buf, len, isRequest, &value, &kind)) return;
    if (!succeeded) {
        value += " errno=";
        const char *en = errnoName(savedErrno);
        if (en != nullptr) {
            value += en;
        } else {
            value += std::to_string(savedErrno);
        }
    }
    std::string key = std::string(api) + "|" + kind;
    emitNativeTrace(api, succeeded ? "NATIVE-REAL" : "NATIVE-ERROR",
                    value, succeeded, "ok", key);
}

// Patch 111 item 1: rewrite the MAC in RTM_NEWLINK replies.
// Walks the multipart nlmsghdr chain inside one received buffer;
// for each NEWLINK message, scans its rtattrs for IFLA_IFNAME (3)
// and IFLA_ADDRESS (1) and overwrites a 6-byte address with the
// profile MAC for wlan0/wlan1/p2p0/eth0. Every length is
// bounds-checked against the received byte count; any malformed
// structure stops the walk and leaves the remaining bytes
// exactly as received (fail-open). IP attributes (RTM_NEWADDR)
// are never touched. Only ever called on a verified
// NETLINK_ROUTE fd (isNetlinkRouteSocket), after the real recv.
static void rewriteNetlinkMacs(int fd, void *buf, size_t len) {
    if (buf == nullptr || len < 16) return;
    if (!isNetlinkRouteSocket(fd)) return;
    unsigned char *p = static_cast<unsigned char *>(buf);
    size_t offset = 0;
    while (offset + 16 <= len) {
        unsigned int msgLen = 0;
        unsigned short msgType = 0;
        memcpy(&msgLen, p + offset, sizeof(msgLen));
        memcpy(&msgType, p + offset + 4, sizeof(msgType));
        if (msgLen < 16 || offset + msgLen > len) return;
        if (msgType == RTM_NEWLINK && msgLen >= 16 + 16) {
            // ifinfomsg is 16 bytes after the nlmsghdr; rtattrs
            // follow, each rta_len u16 + rta_type u16 + payload,
            // padded to 4 bytes.
            size_t attrOff = offset + 16 + 16;
            size_t msgEnd = offset + msgLen;
            char ifname[IFNAMSIZ];
            ifname[0] = '\0';
            size_t addrOff = 0;
            unsigned short addrLen = 0;
            while (attrOff + 4 <= msgEnd) {
                unsigned short rtaLen = 0;
                unsigned short rtaType = 0;
                memcpy(&rtaLen, p + attrOff, sizeof(rtaLen));
                memcpy(&rtaType, p + attrOff + 2, sizeof(rtaType));
                if (rtaLen < 4 || attrOff + rtaLen > msgEnd) break;
                if (rtaType == 3 && rtaLen > 4) {
                    // IFLA_IFNAME: NUL-terminated string.
                    size_t nameLen = rtaLen - 4;
                    if (nameLen >= sizeof(ifname)) {
                        nameLen = sizeof(ifname) - 1;
                    }
                    memcpy(ifname, p + attrOff + 4, nameLen);
                    ifname[nameLen] = '\0';
                } else if (rtaType == 1) {
                    // IFLA_ADDRESS.
                    addrOff = attrOff + 4;
                    addrLen = rtaLen - 4;
                }
                attrOff += (rtaLen + 3) & ~3u;
            }
            unsigned char profileMac[6];
            if (ifname[0] != '\0' && addrLen >= 6 &&
                profileMacForInterface(ifname, profileMac)) {
                memcpy(p + addrOff, profileMac, 6);
                std::string value = std::string("RTM_NEWLINK ") +
                        ifname + " mac=" + macToString(profileMac) +
                        " (profile)";
                emitNativeTrace("NativeIO.netlink-mac", "NATIVE-FAKE",
                                value, true, "ok",
                                std::string("NativeIO.netlink-mac|") +
                                        ifname);
            }
        }
        // NLMSG_ALIGN: next message at 4-byte boundary.
        offset += (msgLen + 3) & ~3u;
    }
}

int my_socket(int domain, int type, int protocol) {
    if (real_socket == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    int r = real_socket(domain, type, protocol);
    int savedErrno = errno;
    // Patch 129: a successful socket owns a brand-new fd;
    // clear any stale cpuinfo/cpufreq tag that fd number
    // carried from an earlier file closed outside the
    // wrappers, so a later read cannot be mislabelled.
    if (r >= 0) patch129ClearFd(r);
    if (r >= 0) flowForget241(r);  // Patch241: recycled fd
    if (r >= 0 && domain == AF_NETLINK && protocol == NETLINK_ROUTE) {
        rememberNetlinkFd(r);
    }
    errno = savedErrno;
    return r;
}

static bool v6FailFast237(const struct sockaddr *addr, socklen_t addrlen);

// Patch240.DnsUdpSend / Patch240.DnsUdpReply: log-only proof of
// the Chromium built-in resolver path. LinkProperties hands
// Chromium only 8.8.8.8/1.1.1.1 (Patch163), and its async
// resolver uses unconnected UDP/53 sendto/recvfrom, which no
// earlier marker could see (connect trace never fires for it).
// One sampled line per DNS server IP; payload never read.
static void traceDnsUdp240(const struct sockaddr *addr,
                           socklen_t addrlen, const char *api240,
                           long bytes240, int savedErrno240) {
    if (addr == nullptr || !traceGate()) return;
    char ip240[INET6_ADDRSTRLEN];
    const void *src240 = nullptr;
    int port240 = -1;
    if (addr->sa_family == AF_INET &&
        addrlen >= static_cast<socklen_t>(sizeof(struct sockaddr_in))) {
        const struct sockaddr_in *in240 =
                reinterpret_cast<const struct sockaddr_in *>(addr);
        src240 = &in240->sin_addr;
        port240 = ntohs(in240->sin_port);
    } else if (addr->sa_family == AF_INET6 &&
               addrlen >= static_cast<socklen_t>(
                       sizeof(struct sockaddr_in6))) {
        const struct sockaddr_in6 *in6240 =
                reinterpret_cast<const struct sockaddr_in6 *>(addr);
        src240 = &in6240->sin6_addr;
        port240 = ntohs(in6240->sin6_port);
    } else {
        return;
    }
    if (port240 != 53) return;
    if (inet_ntop(addr->sa_family, src240, ip240,
                  sizeof(ip240)) == nullptr) {
        return;
    }
    std::string value240 = std::string(ip240) + ":53 bytes=" +
            std::to_string(bytes240);
    if (bytes240 < 0) {
        value240 += " errno=" + std::to_string(savedErrno240);
    }
    emitNativeTrace(api240, "BY_DESIGN", value240, bytes240 >= 0,
                    "ok", std::string(api240) + "|" + ip240);
}
// Patch241.NetSend / NetRecv / NetClose: log __23 shows repeated
// non-blocking connect() to api.matchu.app:443 errno=115
// (EINPROGRESS, normal) and then a 30000ms axios timeout, but
// nothing proves whether TCP ever completed, whether the TLS
// ClientHello was sent, or whether any byte came back. These
// markers close that gap with byte counts only (payload is never
// read): first successful send, first successful recv, first
// error per direction, and a close summary per :443 flow.
//   NetSend ok + NetRecv none + NetClose sent>0 recv=0
//     -> server/TLS never replied (or reply path broken)
//   no NetSend ok, NetClose sent=0 (EAGAIN is not logged:
//     it is normal on non-blocking sockets)
//     -> TCP connect never completed / nothing was sent
//   NetRecv ok -> network+TLS path works; hang is above TCP
// Connected-UDP DNS (no msg_name, peer :53) also lands here and
// is reported through the Patch240 DnsUdp markers, which only
// saw addressed sendto/sendmsg before. All log-only, fail-open:
// any lookup failure simply logs nothing. getsockopt
// is not a hooked symbol (getpeername discovery removed
// in Patch243: renderer seccomp kills it, log __24) and libblackbox.so is never GOT-patched,
// so these calls cannot recurse into the wrappers.
// Patch244 amend#2 DNS verification: last native DNS answers
// (host -> up to 8 unique IPs), so NetClose can say whether the
// connect IP came from a native getaddrinfo answer seen in this
// process (dnsMatch=<host>) or from a resolver path we never saw
// (dnsMatch=none: Chromium netd/DoH bypass, or answer evicted).
// Log-only, fixed table, own mutex; lock order is flow->dns in
// NetClose and dns-only in the update, never the reverse.
struct DnsCache244 {
    char host[65] = {0};
    char ips[8][48] = {};
    int n = 0;
};
static DnsCache244 s_dnsCache244[16];
static std::mutex s_dnsMutex244;
static void dnsCacheUpdate244(const std::string &host,
                              const std::vector<std::string> &ips) {
    if (host.empty() || ips.empty()) return;
    std::string clean244 = host;
    for (char &c244 : clean244) {
        unsigned char u244 = static_cast<unsigned char>(c244);
        if (u244 < 0x20 || u244 > 0x7e) c244 = '?';
    }
    std::lock_guard<std::mutex> lock244(s_dnsMutex244);
    DnsCache244 *slot244 = nullptr;
    for (DnsCache244 &e244 : s_dnsCache244) {
        if (clean244 == e244.host) { slot244 = &e244; break; }
        if (slot244 == nullptr && e244.host[0] == '\0') slot244 = &e244;
    }
    if (slot244 == nullptr) {
        static std::atomic<int> s_rr244{0};
        slot244 = &s_dnsCache244[
                s_rr244.fetch_add(1, std::memory_order_relaxed) & 15];
    }
    snprintf(slot244->host, sizeof(slot244->host), "%s",
             clean244.c_str());
    slot244->n = 0;
    for (const std::string &ip244 : ips) {
        if (slot244->n >= 8) break;
        snprintf(slot244->ips[slot244->n],
                 sizeof(slot244->ips[slot244->n]), "%s", ip244.c_str());
        slot244->n++;
    }
}
static std::string dnsMatch244(const char *ip) {
    if (ip == nullptr || ip[0] == '\0') return "none";
    std::lock_guard<std::mutex> lock244(s_dnsMutex244);
    std::string first244;
    int matches244 = 0;
    for (const DnsCache244 &e244 : s_dnsCache244) {
        for (int i244 = 0; i244 < e244.n; i244++) {
            if (strcmp(e244.ips[i244], ip) == 0) {
                if (first244.empty()) first244 = e244.host;
                matches244++;
                break;
            }
        }
    }
    if (matches244 == 0) return "none";
    if (matches244 > 1) {
        first244 += "+" + std::to_string(matches244 - 1);
    }
    return first244;
}
struct Flow241 {
    int fd = -1;
    int port = 0;
    int soType = 0;
    long long connectMs = 0;
    long long sentBytes = 0;
    long long recvBytes = 0;
    bool sendLogged = false;
    bool recvLogged = false;
    bool sendErrLogged = false;
    bool recvErrLogged = false;
    bool summaryLogged242 = false;  // Patch242 stale/close dedup
    // Patch243 TLS-stage milestones (byte counts only).
    int sendCalls243 = 0;
    int recvCalls243 = 0;
    long long firstSendMs243 = -1;
    long long firstRecvMs243 = -1;
    // Patch244: connect outcome + repeat-connect count, so a
    // NetClose line alone separates EINPROGRESS-pending from
    // instant failure, and repeat connect no longer resets
    // counters (log __25 audit confirmed reset bug).
    int connErr244 = -1;
    int repeat244 = 0;
    struct sockaddr_storage peer;
    socklen_t peerLen = 0;
    char peerText[80] = {0};
    char peerIp244[48] = {0};  // Patch244 dnsMatch
};
static Flow241 s_flows241[64];
static std::mutex s_flowMutex241;

static long long nowMs241() {
    struct timespec ts241;
    clock_gettime(CLOCK_MONOTONIC, &ts241);
    return static_cast<long long>(ts241.tv_sec) * 1000LL +
           ts241.tv_nsec / 1000000LL;
}

// Caller holds s_flowMutex241. Returns nullptr when untracked.
static Flow241 *flowFind241(int fd) {
    for (Flow241 &f241 : s_flows241) {
        if (f241.fd == fd) return &f241;
    }
    return nullptr;
}

static void flowRemember241(int fd, const struct sockaddr *addr,
                            socklen_t addrlen,
                            int connErr244 = -1) {
    if (fd < 0 || addr == nullptr) return;
    int port241 = -1;
    const void *src241 = nullptr;
    if (addr->sa_family == AF_INET &&
        addrlen >= static_cast<socklen_t>(
                sizeof(struct sockaddr_in))) {
        const struct sockaddr_in *in241 =
                reinterpret_cast<const struct sockaddr_in *>(addr);
        src241 = &in241->sin_addr;
        port241 = ntohs(in241->sin_port);
    } else if (addr->sa_family == AF_INET6 &&
               addrlen >= static_cast<socklen_t>(
                       sizeof(struct sockaddr_in6))) {
        const struct sockaddr_in6 *in6241 =
                reinterpret_cast<const struct sockaddr_in6 *>(addr);
        src241 = &in6241->sin6_addr;
        port241 = ntohs(in6241->sin6_port);
    } else {
        return;
    }
    if (port241 != 443 && port241 != 53) return;
    char ip241[INET6_ADDRSTRLEN];
    if (inet_ntop(addr->sa_family, src241, ip241,
                  sizeof(ip241)) == nullptr) {
        return;
    }
    int soType241 = 0;
    socklen_t optLen241 = sizeof(soType241);
    if (::getsockopt(fd, SOL_SOCKET, SO_TYPE, &soType241,
                     &optLen241) != 0) {
        soType241 = 0;
    }
    std::lock_guard<std::mutex> lock241(s_flowMutex241);
    Flow241 *slot241 = flowFind241(fd);
    if (slot241 != nullptr && slot241->port == port241 &&
        slot241->peerLen == addrlen &&
        memcmp(&slot241->peer, addr, addrlen) == 0) {
        // Patch244: repeat connect to the SAME peer on the
        // same fd (EISCONN probe / UDP reconnect) keeps the
        // counters; resetting here manufactured sent=0.
        slot241->repeat244++;
        slot241->connErr244 = connErr244;
        return;
    }
    if (slot241 == nullptr) {
        for (Flow241 &f241 : s_flows241) {
            if (f241.fd < 0) { slot241 = &f241; break; }
        }
    }
    if (slot241 == nullptr) {
        // Patch244: table full no longer blinds tracking
        // forever (leaked slots from unpatched closes ate
        // all 64). Evict the oldest already-summarised or
        // >60s-old slot; if none, fail-open untracked.
        long long now244 = nowMs241();
        Flow241 *oldest244 = nullptr;
        for (Flow241 &f241 : s_flows241) {
            if (f241.summaryLogged242 ||
                now244 - f241.connectMs > 60000LL) {
                if (oldest244 == nullptr ||
                    f241.connectMs < oldest244->connectMs) {
                    oldest244 = &f241;
                }
            }
        }
        slot241 = oldest244;
    }
    if (slot241 == nullptr) return;  // table full: fail-open
    *slot241 = Flow241();
    slot241->connErr244 = connErr244;
    slot241->fd = fd;
    slot241->port = port241;
    slot241->soType = soType241;
    slot241->connectMs = nowMs241();
    socklen_t copyLen241 = addrlen;
    if (copyLen241 > static_cast<socklen_t>(
                sizeof(slot241->peer))) {
        copyLen241 = static_cast<socklen_t>(
                sizeof(slot241->peer));
    }
    memcpy(&slot241->peer, addr, copyLen241);
    slot241->peerLen = copyLen241;
    snprintf(slot241->peerIp244, sizeof(slot241->peerIp244),
             "%s", ip241);
    snprintf(slot241->peerText, sizeof(slot241->peerText),
             "%s %s:%d",
             soType241 == SOCK_DGRAM ? "udp" : "tcp", ip241,
             port241);
}

// Patch243: dup()ed :443 fd keeps flow tracking (was a
// blind spot once getpeername discovery is removed).
static void flowCopy243(int oldFd, int newFd) {
    if (oldFd < 0 || newFd < 0 || oldFd == newFd) return;
    std::lock_guard<std::mutex> lock243(s_flowMutex241);
    Flow241 *src243 = flowFind241(oldFd);
    if (src243 == nullptr) {
        // Patch244: dup2 onto a tracked fd from an untracked
        // source must clear the stale :443 identity, or the
        // new socket/file inherits the old flow's counters.
        Flow241 *stale244 = flowFind241(newFd);
        if (stale244 != nullptr) *stale244 = Flow241();
        return;
    }
    Flow241 *dst243 = flowFind241(newFd);
    if (dst243 == nullptr) {
        for (Flow241 &f243 : s_flows241) {
            if (f243.fd < 0) { dst243 = &f243; break; }
        }
    }
    if (dst243 == nullptr) return;
    *dst243 = *src243;
    dst243->fd = newFd;
    dst243->summaryLogged242 = false;
}

static void flowForget241(int fd) {
    if (fd < 0) return;
    std::lock_guard<std::mutex> lock241(s_flowMutex241);
    Flow241 *f241 = flowFind241(fd);
    if (f241 != nullptr) *f241 = Flow241();
}

static void flowCloseSummary241(int fd) {
    if (fd < 0 || !traceGate()) return;
    std::string value241;
    {
        std::lock_guard<std::mutex> lock241(s_flowMutex241);
        Flow241 *f241 = flowFind241(fd);
        if (f241 == nullptr || f241->port != 443) return;
        // Patch242: a tracked :443 flow closing with sent=0
        // recv=0 IS the evidence (connect never completed /
        // nothing moved). Patch241 suppressed exactly that
        // case, so log __24 had no NetClose at all.
        if (f241->summaryLogged242) return;
        f241->summaryLogged242 = true;
        value241 = std::string(f241->peerText) +
                " fd=" + std::to_string(fd) +
                " connErr=" + std::to_string(f241->connErr244) +
                " repeat=" + std::to_string(f241->repeat244) +
                " sent=" + std::to_string(f241->sentBytes) +
                " recv=" + std::to_string(f241->recvBytes) +
                " sendCalls=" +
                std::to_string(f241->sendCalls243) +
                " recvCalls=" +
                std::to_string(f241->recvCalls243) +
                " lifeMs=" +
                std::to_string(nowMs241() - f241->connectMs) +
                " dnsMatch=" + dnsMatch244(f241->peerIp244);
        // Patch244: TCP_INFO instead of SO_ERROR. Reading
        // SO_ERROR clears the pending error, which on a
        // dup'ed fd still in use eats ECONNREFUSED before
        // Chromium reads it; TCP_INFO does not. State +
        // retransmits + unacked separate SYN-blackhole
        // (SYN-SENT, retransmits>0) from ClientHello-drop
        // (ESTABLISHED, unacked>0) from peer silence after
        // ACK (ESTABLISHED, unacked=0). getsockopt is the
        // same syscall already used for SO_TYPE here; no
        // new seccomp surface, browser process only in
        // practice. Fail-open: absent fields on error.
        struct tcp_info ti244;
        socklen_t tiLen244 = sizeof(ti244);
        memset(&ti244, 0, sizeof(ti244));
        if (::getsockopt(fd, IPPROTO_TCP, TCP_INFO, &ti244,
                         &tiLen244) == 0) {
            value241 += " tcpState=" +
                    std::to_string(
                            static_cast<int>(ti244.tcpi_state)) +
                    " retrans=" +
                    std::to_string(
                            static_cast<int>(
                                    ti244.tcpi_retransmits)) +
                    " unacked=" +
                    std::to_string(
                            static_cast<int>(ti244.tcpi_unacked)) +
                    " sndMss=" +
                    std::to_string(
                            static_cast<int>(ti244.tcpi_snd_mss)) +
                    " rttUs=" +
                    std::to_string(
                            static_cast<int>(ti244.tcpi_rtt));
        }
    }
    emitNativeTrace("Patch241.NetClose", "BY_DESIGN", value241,
                    true, "ok",
                    std::string("Patch241.NetClose|") + value241);
}

// Patch242: via names the wrapper that saw the bytes
// (send/write/writev/sendmsg/...); discover=false for
// write/read-family wrappers so untracked file fds never pay
// a getpeername -- their :443 flows are already tracked from
// the connect() Patch241 saw in log __24. Socket-only
// wrappers keep discovery for connects we never saw.
static void traceFlow242(int fd, bool isSend241, ssize_t r241,
                         int savedErrno241, const char *via242) {
    // Patch243 CONFIRMED BUG FIX: Patch241's peer discovery
    // called getpeername() on untracked fds. Log __24 proved
    // Chromium's renderer seccomp policy does not allow
    // getpeername (arm64 nr=0xcd=205): the first Mojo IPC
    // sendmsg after sandbox lockdown killed the renderer
    // (cr_seccomp x16, onRenderProcessGone crashed=true x12;
    // __19-__23 had none). The filter is Chromium's, so no
    // exemption is possible or desirable. Discovery is
    // removed entirely; :443/:53 flows are tracked from
    // my_connect (flowRemember241), which is where every
    // API flow starts. Untracked fds now cost one table
    // scan and nothing else.
    if (fd < 0) return;
    // Patch244: count bytes even when tracing is off; only
    // the emit is gated. Gate-off counting manufactured
    // sent=0 for flows that really moved bytes.
    bool gate244 = traceGate();
    std::string api241;
    std::string value241;
    std::string tlsStage243;
    bool netLine243 = true;
    bool ok241 = r241 >= 0;
    bool dns241 = false;
    struct sockaddr_storage dnsPeer241;
    socklen_t dnsPeerLen241 = 0;
    {
        std::lock_guard<std::mutex> lock241(s_flowMutex241);
        Flow241 *f241 = flowFind241(fd);
        if (f241 == nullptr) return;
        if (f241->port == 53) {
            // Connected-UDP DNS: report via Patch240 markers,
            // outside the lock (emit does a JNI up-call).
            dns241 = true;
            dnsPeer241 = f241->peer;
            dnsPeerLen241 = f241->peerLen;
        } else if (f241->port != 443) {
            return;
        } else {
            if (ok241) {
                // Patch243: count every successful call and
                // emit TLS-stage milestones BEFORE the
                // first-only early return below, or counts
                // would never grow. send1 byte count is the
                // ClientHello size; recv1 proves the
                // ServerHello flight arrived; send2/recv2
                // prove the handshake continued. Byte counts
                // and timing only, payload never read.
                int callNo243 = 0;
                if (isSend241) {
                    f241->sentBytes += r241;
                    if (r241 > 0) {
                        callNo243 = ++f241->sendCalls243;
                        if (f241->firstSendMs243 < 0) {
                            f241->firstSendMs243 =
                                    nowMs241() -
                                    f241->connectMs;
                        }
                    }
                } else {
                    f241->recvBytes += r241;
                    if (r241 > 0) {
                        callNo243 = ++f241->recvCalls243;
                        if (f241->firstRecvMs243 < 0) {
                            f241->firstRecvMs243 =
                                    nowMs241() -
                                    f241->connectMs;
                        }
                    }
                }
                if (callNo243 == 1 || callNo243 == 2) {
                    tlsStage243 = std::string(f241->peerText) +
                            " stage=" +
                            (isSend241 ? "send" : "recv") +
                            std::to_string(callNo243) +
                            " bytes=" +
                            std::to_string(
                                    static_cast<long long>(
                                            r241)) +
                            " totalSent=" +
                            std::to_string(f241->sentBytes) +
                            " totalRecv=" +
                            std::to_string(f241->recvBytes) +
                            " msSinceConnect=" +
                            std::to_string(nowMs241() -
                                           f241->connectMs) +
                            " via=" +
                            (via242 != nullptr ? via242 : "?");
                }
                if (isSend241) {
                    if (f241->sendLogged || r241 == 0) {
                        // fall through to emit tlsStage243
                        netLine243 = false;
                    } else {
                        f241->sendLogged = true;
                    }
                } else {
                    if (f241->recvLogged || r241 == 0) {
                        netLine243 = false;
                    } else {
                        f241->recvLogged = true;
                    }
                }
                if (!netLine243 && tlsStage243.empty()) {
                    return;
                }
            } else {
                if (savedErrno241 == EAGAIN ||
                    savedErrno241 == EWOULDBLOCK) {
                    // Normal for non-blocking sockets; the
                    // close summary carries the totals.
                    return;
                }
                if (isSend241) {
                    if (f241->sendErrLogged) return;
                    f241->sendErrLogged = true;
                } else {
                    if (f241->recvErrLogged) return;
                    f241->recvErrLogged = true;
                }
            }
            api241 = isSend241 ? "Patch241.NetSend"
                               : "Patch241.NetRecv";
            value241 = std::string(f241->peerText) +
                    (ok241 ? " bytes=" + std::to_string(
                                     static_cast<long long>(r241))
                           : " errno=" +
                                     std::to_string(savedErrno241)) +
                    " msSinceConnect=" +
                    std::to_string(nowMs241() - f241->connectMs) +
                    " via=" + (via242 != nullptr ? via242 : "?");
        }
    }
    if (!gate244) return;
    if (dns241) {
        traceDnsUdp240(
                reinterpret_cast<const struct sockaddr *>(
                        &dnsPeer241),
                dnsPeerLen241,
                isSend241 ? "Patch240.DnsUdpSend"
                          : "Patch240.DnsUdpReply",
                static_cast<long>(r241), savedErrno241);
        return;
    }
    if (netLine243 && !api241.empty()) {
        emitNativeTrace(api241.c_str(), "BY_DESIGN", value241,
                        ok241, "ok", api241 + "|" + value241);
    }
    if (!tlsStage243.empty()) {
        emitNativeTrace("Patch243.TlsStage", "BY_DESIGN",
                        tlsStage243, true, "ok",
                        std::string("Patch243.TlsStage|") +
                                tlsStage243);
    }
}

ssize_t my_sendmsg(int fd, const struct msghdr *msg, int flags) {
    if (msg != nullptr && msg->msg_name != nullptr &&
        v6FailFast237(
                reinterpret_cast<const struct sockaddr *>(
                        msg->msg_name),
                static_cast<socklen_t>(msg->msg_namelen))) {
        errno = ENETUNREACH;
        return -1;
    }
    if (real_sendmsg == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    ssize_t r = real_sendmsg(fd, msg, flags);
    int savedErrno = errno;  // Patch 51: logging below may clobber errno
    if (msg != nullptr && msg->msg_name != nullptr) {
        traceDnsUdp240(
                reinterpret_cast<const struct sockaddr *>(
                        msg->msg_name),
                static_cast<socklen_t>(msg->msg_namelen),
                "Patch240.DnsUdpSend", static_cast<long>(r),
                savedErrno);
    }
    if (msg != nullptr && msg->msg_iov != nullptr && msg->msg_iovlen > 0) {
        traceNetlink("NativeIO.sendmsg", fd, msg->msg_iov[0].iov_base,
                     msg->msg_iov[0].iov_len, r >= 0, savedErrno, true);
    }
    traceFlow242(fd, true, r, savedErrno, "sendmsg");
    errno = savedErrno;
    return r;
}

ssize_t my_sendto(int fd, const void *buf, size_t len, int flags,
                  const struct sockaddr *destAddr, socklen_t addrlen) {
    if (destAddr != nullptr && v6FailFast237(destAddr, addrlen)) {
        errno = ENETUNREACH;
        return -1;
    }
    if (real_sendto == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    ssize_t r = real_sendto(fd, buf, len, flags, destAddr, addrlen);
    int savedErrno = errno;  // Patch 51: logging below may clobber errno
    traceDnsUdp240(destAddr, addrlen, "Patch240.DnsUdpSend",
                   static_cast<long>(r), savedErrno);
    traceNetlink("NativeIO.sendto", fd, buf, len, r >= 0, savedErrno, true);
    traceFlow242(fd, true, r, savedErrno, "sendto");
    errno = savedErrno;
    return r;
}

ssize_t my_recvmsg(int fd, struct msghdr *msg, int flags) {
    if (real_recvmsg == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    ssize_t r = real_recvmsg(fd, msg, flags);
    int savedErrno = errno;  // Patch 51: logging below may clobber errno
    if (msg != nullptr && msg->msg_name != nullptr) {
        traceDnsUdp240(
                reinterpret_cast<const struct sockaddr *>(
                        msg->msg_name),
                static_cast<socklen_t>(msg->msg_namelen),
                "Patch240.DnsUdpReply", static_cast<long>(r),
                savedErrno);
    }
    // Patch 111 item 1: MAC rewrite on single-iov netlink replies
    // (multi-iov scatter is left untouched, fail-open).
    if (r > 0 && msg != nullptr && msg->msg_iov != nullptr &&
        msg->msg_iovlen == 1) {
        rewriteNetlinkMacs(fd, msg->msg_iov[0].iov_base,
                           static_cast<size_t>(r));
    }
    if (r > 0 && msg != nullptr && msg->msg_iov != nullptr && msg->msg_iovlen > 0) {
        // Only the first iov is decoded (multipart replies start
        // with the first message; later messages in the same buffer
        // are not walked — one line per recv is enough evidence).
        traceNetlink("NativeIO.recvmsg", fd, msg->msg_iov[0].iov_base,
                     static_cast<size_t>(r), r >= 0, savedErrno, false);
    }
    traceFlow242(fd, false, r, savedErrno, "recvmsg");
    errno = savedErrno;
    return r;
}

ssize_t my_recv(int fd, void *buf, size_t len, int flags) {
    if (real_recv == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    ssize_t r = real_recv(fd, buf, len, flags);
    int savedErrno = errno;  // Patch 51: logging below may clobber errno
    if (r > 0) {
        // Patch 111 item 1: profile MAC in RTM_NEWLINK replies.
        rewriteNetlinkMacs(fd, buf, static_cast<size_t>(r));
        traceNetlink("NativeIO.recv", fd, buf, static_cast<size_t>(r),
                     r >= 0, savedErrno, false);
    }
    traceFlow242(fd, false, r, savedErrno, "recv");
    errno = savedErrno;
    return r;
}

// Patch 111 item 1: recvfrom — same netlink reply handling as
// recv (trace + MAC rewrite), source address untouched.
ssize_t my_recvfrom(int fd, void *buf, size_t len, int flags,
                    struct sockaddr *srcAddr, socklen_t *addrlen) {
    if (real_recvfrom == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    ssize_t r = real_recvfrom(fd, buf, len, flags, srcAddr, addrlen);
    int savedErrno = errno;
    if (srcAddr != nullptr && addrlen != nullptr) {
        traceDnsUdp240(srcAddr, *addrlen, "Patch240.DnsUdpReply",
                       static_cast<long>(r), savedErrno);
    }
    if (r > 0) {
        rewriteNetlinkMacs(fd, buf, static_cast<size_t>(r));
        traceNetlink("NativeIO.recvfrom", fd, buf,
                     static_cast<size_t>(r), r >= 0, savedErrno, false);
    }
    traceFlow242(fd, false, r, savedErrno, "recvfrom");
    errno = savedErrno;
    return r;
}


// Patch242 wrappers: the paths Patch241 never saw. Chromium
// TCP writes via send(); Dart/other stacks via write/writev;
// reads may arrive via read (traced in my_read) or readv.
// Byte counts only, payload never read, errno restored,
// result untouched. write/writev/readv are tracked-only
// (discover=false): a :443 flow is already in the table from
// its connect(), and file fds must not pay a getpeername.
ssize_t my_send242(int fd, const void *buf, size_t len,
                   int flags) {
    if (real_send242 == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    ssize_t r = real_send242(fd, buf, len, flags);
    int savedErrno = errno;
    traceFlow242(fd, true, r, savedErrno, "send");
    errno = savedErrno;
    return r;
}

ssize_t my_write242(int fd, const void *buf, size_t count) {
    if (real_write242 == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    ssize_t r = real_write242(fd, buf, count);
    int savedErrno = errno;
    traceFlow242(fd, true, r, savedErrno, "write");
    errno = savedErrno;
    return r;
}

ssize_t my_writev242(int fd, const struct iovec *iov,
                     int iovcnt) {
    if (real_writev242 == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    ssize_t r = real_writev242(fd, iov, iovcnt);
    int savedErrno = errno;
    traceFlow242(fd, true, r, savedErrno, "writev");
    errno = savedErrno;
    return r;
}

ssize_t my_readv242(int fd, const struct iovec *iov,
                    int iovcnt) {
    if (real_readv242 == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    ssize_t r = real_readv242(fd, iov, iovcnt);
    int savedErrno = errno;
    traceFlow242(fd, false, r, savedErrno, "readv");
    errno = savedErrno;
    return r;
}

// Patch242 build proof, network-process side: once per
// process, on the first tracked :443 connect. Log __24's
// LiveTrace ring (5000) had already evicted the first ~10s
// (process start 01:11:36, oldest line 01:11:46), which is
// also why Patch240.V6Route/V6Probe were missing while the
// repeated V6FailFast survived. An install-time-only marker
// can be evicted the same way; this one sits next to the
// API activity it proves. Guard is set only when tracing
// is on, so a tracing-off start retries on the next connect.
static std::atomic<bool> s_build242ConnectLogged{false};
static void emitBuild242OnConnect() {
    if (s_build242ConnectLogged.load(std::memory_order_relaxed)) {
        return;
    }
    if (!traceGate()) return;
    bool expected242 = false;
    if (!s_build242ConnectLogged.compare_exchange_strong(
                expected242, true)) {
        return;
    }
    emitNativeTrace("Patch242.Build", "BY_DESIGN",
                    "stage=connect443 send/write/writev/read "
                    "flow markers armed",
                    true, "ok", "Patch242.Build|connect443");
    // Patch243 build proof next to API activity (same
    // eviction reasoning as Patch242).
    emitNativeTrace("Patch243.Build", "BY_DESIGN",
                    "stage=connect443 no-getpeername "
                    "tls-stage console intercept armed",
                    true, "ok", "Patch243.Build|connect443");
    emitNativeTrace("Patch244.Build", "BY_DESIGN",
                    "stage=connect443 mss-clamp tcp-info "
                    "honest-counters armed",
                    true, "ok", "Patch244.Build|connect443");
}

// Patch242 stale-flow sweep: a :443 flow still open 35s after
// connect (past the app's 30000ms API timeout) reports its
// byte totals even if close() is never seen through a
// patched lib. Runs from my_connect (the retry bursts in
// log __24 guarantee later connects), collects under the
// lock, emits outside it, once per flow.
static void sweepStaleFlows242() {
    if (!traceGate()) return;
    std::string values242[8];
    int n242 = 0;
    {
        std::lock_guard<std::mutex> lock242(s_flowMutex241);
        long long now242 = nowMs241();
        for (Flow241 &f242 : s_flows241) {
            if (n242 >= 8) break;
            if (f242.fd < 0 || f242.port != 443 ||
                f242.summaryLogged242) {
                continue;
            }
            if (now242 - f242.connectMs < 35000LL) continue;
            f242.summaryLogged242 = true;
            values242[n242++] = std::string(f242.peerText) +
                    " sent=" + std::to_string(f242.sentBytes) +
                    " recv=" + std::to_string(f242.recvBytes) +
                    " sendCalls=" +
                    std::to_string(f242.sendCalls243) +
                    " recvCalls=" +
                    std::to_string(f242.recvCalls243) +
                    " firstSendMs=" +
                    std::to_string(f242.firstSendMs243) +
                    " firstRecvMs=" +
                    std::to_string(f242.firstRecvMs243) +
                    " lifeMs=" +
                    std::to_string(now242 - f242.connectMs);
        }
    }
    for (int i242 = 0; i242 < n242; ++i242) {
        emitNativeTrace("Patch242.NetStale", "BY_DESIGN",
                        values242[i242], true, "ok",
                        std::string("Patch242.NetStale|") +
                                values242[i242]);
    }
}

// Patch 52: connect() destination logging — MEASUREMENT ONLY (log,
// fakes nothing, blocks nothing). One LiveTrace line per (ip, port),
// 1/sec, via the same emitNativeTrace cap (5000/process) as the
// other native lines. Only AF_INET/AF_INET6: AF_UNIX (local IPC) and
// other families carry no network destination and never log. The
// value is tcp/udp + IP:port ONLY — no payload, no hostname lookup
// (reverse DNS would itself open a connection and could block).
// tcp vs udp comes from ::getsockopt(SO_TYPE) straight to libc
// (getsockopt is not a hooked symbol, so no recursion); if it
// fails the kind is "?" and the line still logs. A FAILED connect
// still logs (the destination is the evidence — e.g. a refused
// connection to a restore endpoint still proves the attempt);
// errno is appended, never the reason for the failure. GOT scope
// is the usual one: only PLT calls from patched /data libs are
// seen — the Java stacks' socket connects run through libcore in
// /apex and are NOT seen here (they are seen one layer up, in
// Net.Http / Net.HttpURLConnection, which log host/path instead
// of the raw destination).
static void traceConnect(int fd, const struct sockaddr *addr,
                         bool succeeded, int savedErrno) {
    if (!traceGate()) return;
    char ip[INET6_ADDRSTRLEN];
    int port = 0;
    const void *src = nullptr;
    bool isV6 = (addr->sa_family == AF_INET6);
    if (isV6) {
        const struct sockaddr_in6 *in6 =
                reinterpret_cast<const struct sockaddr_in6 *>(addr);
        src = &in6->sin6_addr;
        port = ntohs(in6->sin6_port);
    } else {
        const struct sockaddr_in *in =
                reinterpret_cast<const struct sockaddr_in *>(addr);
        src = &in->sin_addr;
        port = ntohs(in->sin_port);
    }
    if (inet_ntop(addr->sa_family, src, ip, sizeof(ip)) == nullptr) return;
    const char *kind = "?";
    int soType = 0;
    socklen_t optLen = sizeof(soType);
    if (::getsockopt(fd, SOL_SOCKET, SO_TYPE, &soType, &optLen) == 0) {
        if (soType == SOCK_STREAM) kind = "tcp";
        else if (soType == SOCK_DGRAM) kind = "udp";
    }
    std::string value = std::string(kind) + " ";
    if (isV6) value += "[";
    value += ip;
    if (isV6) value += "]";
    value += ":" + std::to_string(port);
    // Patch241: keep errno=115 visible on the (now OK)
    // EINPROGRESS line so pending vs completed stays readable.
    if (!succeeded || savedErrno == EINPROGRESS) {
        value += " errno=";
        const char *en = errnoName(savedErrno);
        if (en != nullptr) {
            value += en;
        } else {
            value += std::to_string(savedErrno);
        }
    }
    std::string key = std::string("NativeIO.connect|") + ip + ":" +
                      std::to_string(port);
    emitNativeTrace("NativeIO.connect", succeeded ? "NATIVE-REAL" : "NATIVE-ERROR",
                    value, succeeded, "ok", key);
}

// Patch236.DohV6FailFast: IPv6 UDP 443/853 (QUIC/DoH/DoT) on a
// network with no IPv6 route: log __21 shows repeated connect to
// [2001:4860:4860::8888]:443 errno=101 while the WebView API
// call burns its full 30000ms timeout. Fail immediately with
// ENETUNREACH (same errno the kernel returns) so Chromium's
// built-in resolver/QUIC falls back to IPv4/TCP at once instead
// of retrying. Narrow: IPv6 UDP 443/853 only; TCP and all IPv4
// untouched, IPv6-only TCP hosts unaffected.
static bool isDohV6Udp236(int fd, const struct sockaddr *addr,
                          socklen_t addrlen) {
    if (addr == nullptr || addr->sa_family != AF_INET6 ||
        addrlen < static_cast<socklen_t>(sizeof(struct sockaddr_in6))) {
        return false;
    }
    const struct sockaddr_in6 *in6 =
            reinterpret_cast<const struct sockaddr_in6 *>(addr);
    int port = ntohs(in6->sin6_port);
    if (port != 443 && port != 853) return false;
    int soType = 0;
    socklen_t optLen = sizeof(soType);
    if (::getsockopt(fd, SOL_SOCKET, SO_TYPE, &soType, &optLen) != 0) {
        return false;
    }
    return soType == SOCK_DGRAM;
}


// Patch237: more reliable than DoH pref (WebView may ignore
// dns_over_https; UDP connect already ENETUNREACH by kernel).
// If no global IPv6 interface exists, fail-fast ALL global
// IPv6 TCP/UDP connect/send immediately so Happy Eyeballs
// falls to IPv4 instead of burning 30s. Probe cached 30s;
// on IPv6-capable networks nothing changes. Link-local,
// multicast and loopback destinations are never touched.
static std::atomic<long long> s_v6ProbeMs237{0};
static std::atomic<bool> s_hasGlobalV6_237{true};
// Patch240: log __22 proved the Patch237 probe insufficient:
// V6Probe said "global ipv6 present" while global IPv6 TCP
// connect kept returning errno=101 (ENETUNREACH). A global
// address can exist (SLAAC) with no IPv6 default route, so
// Patch237 fail-fast never armed. Two independent layers:
// (a) routability probe: UDP connect() performs a route
//     lookup and sends no packet; ENETUNREACH/EADDRNOTAVAIL
//     means no route even though an address exists.
// (b) observed latch: a real global-IPv6 connect returning
//     ENETUNREACH arms fail-fast for 120s; a connect that
//     succeeds or starts (EINPROGRESS) clears it. Kernel
//     evidence overrides the probe either way.
static std::atomic<long long> s_v6UnreachLatchMs240{0};
static long long nowMs240() {
    struct timespec ts240;
    clock_gettime(CLOCK_MONOTONIC, &ts240);
    return static_cast<long long>(ts240.tv_sec) * 1000LL +
            ts240.tv_nsec / 1000000LL;
}
static bool v6LatchFresh240() {
    long long latch240 = s_v6UnreachLatchMs240.load();
    return latch240 != 0 && nowMs240() - latch240 < 120000LL;
}
static bool isGlobalV6Dest240(const struct sockaddr *addr,
                              socklen_t addrlen) {
    if (addr == nullptr || addr->sa_family != AF_INET6 ||
        addrlen < static_cast<socklen_t>(
                sizeof(struct sockaddr_in6))) {
        return false;
    }
    const struct sockaddr_in6 *in6240 =
            reinterpret_cast<const struct sockaddr_in6 *>(addr);
    const unsigned char *b240 = in6240->sin6_addr.s6_addr;
    bool v4Mapped240 = b240[0]==0 && b240[1]==0 && b240[2]==0 &&
            b240[3]==0 && b240[4]==0 && b240[5]==0 && b240[6]==0 &&
            b240[7]==0 && b240[8]==0 && b240[9]==0 &&
            b240[10]==0xff && b240[11]==0xff;
    return !((b240[0] == 0xfe && (b240[1] & 0xc0) == 0x80) ||
            (b240[0] & 0xfe) == 0xfc || v4Mapped240 ||
            IN6_IS_ADDR_LOOPBACK(&in6240->sin6_addr) ||
            IN6_IS_ADDR_MULTICAST(&in6240->sin6_addr) ||
            IN6_IS_ADDR_UNSPECIFIED(&in6240->sin6_addr));
}
// Returns true only on proven no-route; any other outcome is
// fail-open (route assumed usable).
static bool v6NoRoute240() {
    int fd240 = ::socket(AF_INET6, SOCK_DGRAM, 0);
    if (fd240 < 0) return false;
    patch129ClearFd(fd240);
    struct sockaddr_in6 dst240;
    memset(&dst240, 0, sizeof(dst240));
    dst240.sin6_family = AF_INET6;
    dst240.sin6_port = htons(53);
    // 2001:4860:4860::8888, route lookup only, nothing sent.
    static const unsigned char dns240[16] = {
            0x20, 0x01, 0x48, 0x60, 0x48, 0x60, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x88, 0x88};
    memcpy(&dst240.sin6_addr, dns240, sizeof(dns240));
    int r240 = ::connect(
            fd240,
            reinterpret_cast<const struct sockaddr *>(&dst240),
            sizeof(dst240));
    int e240 = errno;
    ::close(fd240);
    if (r240 == 0) return false;
    bool noRoute240 = (e240 == ENETUNREACH ||
                       e240 == EADDRNOTAVAIL);
    if (traceGate()) {
        emitNativeTrace("Patch240.V6Route", "BY_DESIGN",
                        noRoute240
                                ? "addr present, no route errno=" +
                                          std::to_string(e240)
                                : "route probe inconclusive errno=" +
                                          std::to_string(e240),
                        true, "ok", "Patch240.V6Route");
    }
    return noRoute240;
}
static bool hasGlobalV6_237() {
    long long now237 = nowMs240();
    long long last237 = s_v6ProbeMs237.load();
    if (last237 != 0 && now237 - last237 < 30000L) {
        return s_hasGlobalV6_237.load();
    }
    s_v6ProbeMs237.store(now237);
    struct ifaddrs *list237 = nullptr;
    // Patch239: getifaddrs/freeifaddrs are declared only from
    // API 24 in the NDK headers (minSdk 21), so ::getifaddrs
    // does not compile. Resolve both via dlsym (libc real
    // entry, our GOT patch does not affect dlsym) and fail
    // open if either is unavailable.
    typedef int (*getifaddrsFn239)(struct ifaddrs **);
    typedef void (*freeifaddrsFn239)(struct ifaddrs *);
    static getifaddrsFn239 getFn239 =
            reinterpret_cast<getifaddrsFn239>(
                    dlsym(RTLD_DEFAULT, "getifaddrs"));
    static freeifaddrsFn239 freeFn239 =
            reinterpret_cast<freeifaddrsFn239>(
                    dlsym(RTLD_DEFAULT, "freeifaddrs"));
    if (real_getifaddrs == nullptr &&
        (getFn239 == nullptr || freeFn239 == nullptr)) {
        s_v6ProbeMs237.store(0);
        s_hasGlobalV6_237.store(true);
        return true;
    }
    int r237 = real_getifaddrs != nullptr
            ? real_getifaddrs(&list237)
            : getFn239(&list237);
    if (r237 != 0 || list237 == nullptr) {
        // Patch238: fail-open, but do not cache the failure
        // for 30s; retry on the next call.
        s_v6ProbeMs237.store(0);
        s_hasGlobalV6_237.store(true);
        return true;
    }
    bool found237 = false;
    for (struct ifaddrs *it237 = list237; it237 != nullptr;
         it237 = it237->ifa_next) {
        if (it237->ifa_addr == nullptr ||
            it237->ifa_addr->sa_family != AF_INET6) continue;
        const struct sockaddr_in6 *a237 =
                reinterpret_cast<const struct sockaddr_in6 *>(
                        it237->ifa_addr);
        const unsigned char *b237 = a237->sin6_addr.s6_addr;
        bool linkLocal237 = b237[0] == 0xfe &&
                (b237[1] & 0xc0) == 0x80;
        bool loop237 = IN6_IS_ADDR_LOOPBACK(&a237->sin6_addr);
        bool mcast237 = IN6_IS_ADDR_MULTICAST(&a237->sin6_addr);
        bool unspec237 = IN6_IS_ADDR_UNSPECIFIED(&a237->sin6_addr);
        // Patch238: ULA fc00::/7 is not global reachability.
        bool ula237 = (b237[0] & 0xfe) == 0xfc;
        if (!linkLocal237 && !loop237 && !mcast237 && !unspec237
                && !ula237) {
            found237 = true;
            break;
        }
    }
    if (freeFn239 != nullptr) {
        freeFn239(list237);
    } else {
        // No free entry resolved: list intentionally leaked
        // once per probe rather than calling an undeclared
        // symbol; probe cache limits this to 30s intervals.
    }
    bool usable240 = found237 && !v6NoRoute240();
    s_hasGlobalV6_237.store(usable240);
    if (traceGate()) {
        emitNativeTrace("Patch238.V6Probe", "BY_DESIGN",
                        !found237 ? "no global ipv6"
                        : usable240 ? "global ipv6 present"
                                    : "global ipv6 addr, no route",
                        true, "ok", "Patch238.V6Probe");
    }
    return usable240;
}
static bool v6FailFast237(const struct sockaddr *addr,
                          socklen_t addrlen) {
    if (!isGlobalV6Dest240(addr, addrlen)) return false;
    if (v6LatchFresh240()) {
        if (traceGate()) {
            emitNativeTrace("Patch240.V6Latch", "BY_DESIGN",
                            "observed ENETUNREACH, fail-fast",
                            true, "ok", "Patch240.V6Latch");
        }
        return true;
    }
    if (hasGlobalV6_237()) return false;
    if (traceGate()) {
        emitNativeTrace("Patch237.V6FailFast", "BY_DESIGN",
                        "no usable ipv6, ENETUNREACH", true,
                        "ok", "Patch237.V6FailFast");
    }
    return true;
}
int my_connect(int sockfd, const struct sockaddr *addr, socklen_t addrlen) {
    if (v6FailFast237(addr, addrlen)) {
        errno = ENETUNREACH;
        return -1;
    }
    // Patch240: Patch236 was unconditional, contradicting the
    // Patch238 note ("IPv6-capable network: fail-fast layers
    // inert") and breaking QUIC/DoH where IPv6 works. Gate it
    // on the same no-usable-IPv6 evidence; the first real
    // ENETUNREACH arms the latch for later calls.
    if (isDohV6Udp236(sockfd, addr, addrlen) &&
        (v6LatchFresh240() || !hasGlobalV6_237())) {
        if (traceGate()) {
            emitNativeTrace("Patch236.DohV6FailFast", "BY_DESIGN",
                            "ipv6 udp 443/853 ENETUNREACH", true,
                            "ok", "Patch236.DohV6FailFast");
        }
        errno = ENETUNREACH;
        return -1;
    }
    if (real_connect == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    // Patch244 MSS clamp (PMTU-blackhole layer): log __25
    // has a :443 flow with ClientHello sent (1796B) and no
    // ServerHello byte back, and web/api flows whose recv
    // never completes -- the classic signature of a large
    // ServerHello+certificate flight dropped by a path-MTU
    // blackhole (VPN/PPPoE/TUN, ICMP PTB filtered). Clamp
    // TCP_MAXSEG to 1200 BEFORE connect (the SYN MSS option
    // is fixed then) on IPv4 TCP :443 only, so the peer's
    // segments stay small enough for such paths. Fail-open:
    // any setsockopt failure is ignored and connect proceeds
    // unchanged. setsockopt is not a hooked symbol (no
    // recursion); connect runs in the browser process, not
    // the seccomp-sandboxed renderer. Marker is sampled by
    // emitNativeTrace like other connect lines.
    if (addr != nullptr && addr->sa_family == AF_INET &&
        addrlen >= static_cast<socklen_t>(
                sizeof(struct sockaddr_in)) &&
        ntohs(reinterpret_cast<const struct sockaddr_in *>(
                      addr)->sin_port) == 443) {
        int soType244 = 0;
        socklen_t soLen244 = sizeof(soType244);
        if (::getsockopt(sockfd, SOL_SOCKET, SO_TYPE,
                         &soType244, &soLen244) == 0 &&
            soType244 == SOCK_STREAM) {
            int mss244 = 1200;
            if (::setsockopt(sockfd, IPPROTO_TCP, TCP_MAXSEG,
                             &mss244, sizeof(mss244)) == 0 &&
                traceGate()) {
                emitNativeTrace(
                        "Patch244.MssClamp", "BY_DESIGN",
                        "tcp :443 maxseg=1200 pre-connect",
                        true, "ok", "Patch244.MssClamp");
            }
        }
    }
    int r = real_connect(sockfd, addr, addrlen);
    int savedErrno = errno;  // logging below may clobber errno
    // Patch240 latch update from kernel evidence (see above).
    if (isGlobalV6Dest240(addr, addrlen)) {
        if (r != 0 && savedErrno == ENETUNREACH) {
            s_v6UnreachLatchMs240.store(nowMs240());
            if (traceGate()) {
                emitNativeTrace("Patch240.V6LatchSet",
                                "BY_DESIGN",
                                "real connect ENETUNREACH",
                                true, "ok",
                                "Patch240.V6LatchSet");
            }
        } else if (r == 0 || savedErrno == EINPROGRESS) {
            s_v6UnreachLatchMs240.store(0);
        }
    }
    // addrlen guard: only read sin_addr/sin_port when the caller
    // really passed a full sockaddr_in(6) — a short addrlen must
    // never be read past (fail-open: the call itself already ran).
    if (addr != nullptr &&
        ((addr->sa_family == AF_INET &&
          addrlen >= static_cast<socklen_t>(sizeof(struct sockaddr_in))) ||
         (addr->sa_family == AF_INET6 &&
          addrlen >= static_cast<socklen_t>(sizeof(struct sockaddr_in6))))) {
        // Patch241: EINPROGRESS (115) is the normal start of a
        // non-blocking connect, not a failure; log __23's
        // ok=FAIL errno=115 lines read as errors. Keep the
        // errno in the value, mark the line OK.
        traceConnect(sockfd, addr,
                     r == 0 || savedErrno == EINPROGRESS,
                     savedErrno);
        flowRemember241(sockfd, addr, addrlen,
                        r == 0 ? 0 : savedErrno);
        // Patch242: build proof next to API activity + stale
        // :443 summaries (see helpers above). Port check is
        // the same sockaddr the caller passed, already
        // length-guarded by the enclosing if.
        int port242 = addr->sa_family == AF_INET6
                ? ntohs(reinterpret_cast<
                        const struct sockaddr_in6 *>(addr)
                                ->sin6_port)
                : ntohs(reinterpret_cast<
                        const struct sockaddr_in *>(addr)
                                ->sin_port);
        if (port242 == 443) {
            emitBuild242OnConnect();
            sweepStaleFlows242();
            // Patch243: a repeat connect() returning EISCONN
            // is kernel proof TCP completed (Chromium usually
            // uses poll+SO_ERROR, so this is a cheap bonus
            // signal, not the main one -- first send/recv and
            // NetClose soError carry the proof).
            if (r < 0 && savedErrno == EISCONN && traceGate()) {
                emitNativeTrace("Patch243.TcpDone",
                                "BY_DESIGN",
                                "connect EISCONN tcp "
                                "completed",
                                true, "ok",
                                "Patch243.TcpDone");
            }
        }
    }
    errno = savedErrno;
    return r;
}

// Patch 55: getaddrinfo() DNS logging (the trace itself fakes
// nothing, blocks nothing; Patch232's relink is separate, below).
// One LiveTrace line per hostname,
// 1/sec, via the same emitNativeTrace cap (5000/process) as the
// other native lines. The value is hostname + " -> " + first
// resolved IP ONLY — no payloads, no other fields. On failure the
// value is hostname + " EAI_<name>" (EAI_SYSTEM also carries the
// errno — that is the only case where errno is meaningful for
// getaddrinfo). gai_strerror is deliberately NOT used: it returns
// prose ("Name or service not known"), not an EAI_ token, and the
// export is grepped for EAI_ names. Only the first addrinfo entry
// is read for the trace (that is what the caller uses first);
// Patch232 may relink the list IPv4-first before the trace, but
// nothing here ever frees a node. Hot-path cost: one inet_ntop
// into a stack buffer +
// the usual traceGate/emitNativeTrace — no allocation beyond the
// std::string value/key (same as traceConnect), never a recursive
// getaddrinfo (only real_getaddrinfo is ever called), never blocks.
static const char *eaiName(int e) {
    switch (e) {
        case EAI_AGAIN: return "EAI_AGAIN";
        case EAI_BADFLAGS: return "EAI_BADFLAGS";
        case EAI_FAIL: return "EAI_FAIL";
        case EAI_FAMILY: return "EAI_FAMILY";
        case EAI_MEMORY: return "EAI_MEMORY";
        case EAI_NONAME: return "EAI_NONAME";
        case EAI_SERVICE: return "EAI_SERVICE";
        case EAI_SOCKTYPE: return "EAI_SOCKTYPE";
        case EAI_SYSTEM: return "EAI_SYSTEM";
#ifdef EAI_BADHINTS
        case EAI_BADHINTS: return "EAI_BADHINTS";
#endif
#ifdef EAI_PROTOCOL
        case EAI_PROTOCOL: return "EAI_PROTOCOL";
#endif
#ifdef EAI_OVERFLOW
        case EAI_OVERFLOW: return "EAI_OVERFLOW";
#endif
#ifdef EAI_ADDRFAMILY
        case EAI_ADDRFAMILY: return "EAI_ADDRFAMILY";
#endif
#ifdef EAI_NODATA
        case EAI_NODATA: return "EAI_NODATA";
#endif
        default: return nullptr;
    }
}

static void traceGetaddrinfo(const char *node, const char *service,
                             int result, struct addrinfo *res, int savedErrno,
                             const char *path244 = "native",
                             long long ms244 = -1) {
    // Patch244: answer cache updates even with tracing off (same
    // honesty rule as Patch244 byte counting); only the marker
    // lines below are trace-gated.
    bool gate244 = traceGate();
    // Label: node; when the caller passed node==nullptr (service-only
    // lookup, e.g. AI_PASSIVE) the service is the label instead.
    const char *label = node != nullptr ? node
                        : (service != nullptr ? service : "<null>");
    // LiveTrace's native preview cap is 120 chars — truncate the
    // label so the whole value fits; the sample key uses the same
    // truncated label, so one long hostname cannot flood the log.
    std::string host(label);
    if (host.size() > 64u) host.resize(64u);
    std::string value = host;
    bool succeeded = (result == 0);
    if (succeeded) {
        char ip[INET6_ADDRSTRLEN];
        const char *ipStr = nullptr;
        if (res != nullptr && res->ai_addr != nullptr) {
            int family = res->ai_addr->sa_family;
            const void *src = nullptr;
            if (family == AF_INET) {
                src = &reinterpret_cast<const struct sockaddr_in *>(res->ai_addr)->sin_addr;
            } else if (family == AF_INET6) {
                src = &reinterpret_cast<const struct sockaddr_in6 *>(res->ai_addr)->sin6_addr;
            }
            if (src != nullptr) {
                ipStr = inet_ntop(family, src, ip, sizeof(ip));
            }
        }
        value += " -> ";
        value += (ipStr != nullptr ? ipStr : "<none>");
    } else {
        value += " ";
        const char *en = eaiName(result);
        if (en != nullptr) {
            value += en;
        } else {
            value += "EAI_" + std::to_string(result);
        }
        if (result == EAI_SYSTEM) {
            value += " errno=";
            const char *e = errnoName(savedErrno);
            if (e != nullptr) {
                value += e;
            } else {
                value += std::to_string(savedErrno);
            }
        }
    }
    // Patch244.DnsAnswer: full unique answer set (addrinfo
    // repeats one IP per socktype/protocol, so dedup), family
    // counts, elapsed, resolver path, 0.0.0.0 flag. Compact to
    // fit the 120-char native preview. matchu hosts and every
    // failure are unsampled (bounded: first 200 per process get
    // unique sample keys, then sampled) so a changed CDN edge
    // or an EAI failure cannot hide in the 1/sec fold; other
    // hosts sampled per host+answer.
    try {
        std::vector<std::string> ips244;
        int v4_244 = 0, v6_244 = 0;
        bool zero244 = false;
        if (succeeded) {
            int seen244 = 0;
            for (struct addrinfo *cur244 = res;
                 cur244 != nullptr && seen244 < 64;
                 cur244 = cur244->ai_next, seen244++) {
                if (cur244->ai_addr == nullptr) continue;
                int fam244 = cur244->ai_addr->sa_family;
                const void *src244 = nullptr;
                if (fam244 == AF_INET) {
                    src244 = &reinterpret_cast<const struct sockaddr_in *>(
                            cur244->ai_addr)->sin_addr;
                } else if (fam244 == AF_INET6) {
                    src244 = &reinterpret_cast<const struct sockaddr_in6 *>(
                            cur244->ai_addr)->sin6_addr;
                } else {
                    continue;
                }
                char buf244[INET6_ADDRSTRLEN];
                if (inet_ntop(fam244, src244, buf244,
                              sizeof(buf244)) == nullptr) {
                    continue;
                }
                std::string ip244(buf244);
                bool dup244 = false;
                for (const std::string &e244 : ips244) {
                    if (e244 == ip244) { dup244 = true; break; }
                }
                if (dup244) continue;
                if (fam244 == AF_INET) v4_244++; else v6_244++;
                if (ip244 == "0.0.0.0" || ip244 == "::") zero244 = true;
                if (ips244.size() < 8u) ips244.push_back(ip244);
            }
            dnsCacheUpdate244(host, ips244);
        }
        if (gate244) {
            std::string host244 = host;
            if (host244.size() > 40u) host244.resize(40u);
            for (char &c244 : host244) {
                unsigned char u244 =
                        static_cast<unsigned char>(c244);
                if (u244 < 0x20 || u244 > 0x7e) c244 = '?';
            }
            std::string v244 = host244 + " path=" + path244 +
                    " ms=" + std::to_string(ms244);
            if (succeeded) {
                v244 += " v4=" + std::to_string(v4_244) +
                        " v6=" + std::to_string(v6_244) + " ips=";
                size_t shown244 = 0;
                for (size_t i244 = 0; i244 < ips244.size(); i244++) {
                    std::string add244 =
                            (i244 ? "," : "") + ips244[i244];
                    if (v244.size() + add244.size() > 112u) break;
                    v244 += add244;
                    shown244++;
                }
                int total244 = v4_244 + v6_244;
                if (static_cast<int>(shown244) < total244) {
                    v244 += "+" +
                            std::to_string(total244 -
                                           static_cast<int>(shown244));
                }
                if (zero244) v244 += " zero=1";
            } else {
                const char *en244 = eaiName(result);
                v244 += " err=";
                v244 += en244 != nullptr
                        ? en244
                        : ("EAI_" + std::to_string(result));
                if (result == EAI_SYSTEM) {
                    v244 += " errno=" +
                            std::to_string(savedErrno);
                }
            }
            bool hot244 = !succeeded ||
                    host.find("matchu") != std::string::npos;
            std::string key244;
            static std::atomic<int> s_dnsUnsampled244{0};
            if (hot244 &&
                s_dnsUnsampled244.fetch_add(
                        1, std::memory_order_relaxed) < 200) {
                key244 = "NativeIO.Patch244.DnsAnswer|u" +
                        std::to_string(
                                s_dnsUnsampled244.load(
                                        std::memory_order_relaxed));
            } else {
                key244 = "NativeIO.Patch244.DnsAnswer|" + host244 +
                        "|" + v244;
            }
            emitNativeTrace("Patch244.DnsAnswer", "BY_DESIGN", v244,
                            succeeded, "dns", key244);
        }
    } catch (...) {
        // Marker failure must never fail DNS.
    }
    if (!gate244) return;
    std::string key = std::string("NativeIO.getaddrinfo|") + host;
    emitNativeTrace("NativeIO.getaddrinfo", succeeded ? "NATIVE-REAL" : "NATIVE-ERROR",
                    value, succeeded, "ok", key);
}

// Patch232.Ipv4First: dual-stack result, IPv4 entries first.
//
// Evidence (log __19): the API host resolves to BOTH IPv4 and IPv6,
// IPv6 connect() fails repeatedly with errno 101 (ENETUNREACH — no
// IPv6 route), and the caller burns its full 30000ms API timeout
// instead of falling back to the working IPv4 address promptly;
// user/info never returns, so no cookie/localStorage auth is ever
// stored. (The "indexeddb prevented" line is the app's own JS log,
// not this.) Bionic/RFC6724 ordering puts IPv6 first; a sequential
// or slow-fallback caller then stalls on an unroutable family.
//
// Fix choice — stable reorder, NOT filtering IPv6 out: every node
// stays in the list, so a caller that iterates still reaches IPv6
// if IPv4 fails, IPv6-only hosts are untouched (no IPv4 present =
// no-op), and an explicit AF_INET6/AF_INET hint is untouched (the
// result is single-family = no-op). Only the attempt ORDER of an
// AF_UNSPEC-style dual-stack result changes, which is a resolver
// preference, not a contract.
//
// Ownership audit (freeaddrinfo must keep working): realFn is
// bionic's getaddrinfo, which mallocs each addrinfo node (plus its
// ai_addr/ai_canonname) separately, and bionic's freeaddrinfo
// walks ai_next freeing canonname/addr/node per node. This helper
// allocates and frees NOTHING: it only rewrites ai_next links and
// *res, keeping every original node reachable exactly once in a
// nullptr-terminated list, so freeaddrinfo frees exactly what
// getaddrinfo allocated — no leak, no double-free, regardless of
// order. ai_addr/ai_socktype/etc. stay with their node. The one
// positional field is ai_canonname (POSIX: first entry only, when
// AI_CANONNAME was requested): if the new head has none and some
// other node carries one, that single pointer is MOVED to the new
// head and nulled on the donor, so it is still owned by exactly
// one node and res->ai_canonname keeps working. A defensive bound
// (256 nodes; real results are a handful) aborts BEFORE any
// relinking if the list is implausibly long/cyclic, leaving the
// original list byte-identical. Returns true iff it relinked.
static bool reorderAddrinfoIpv4First(struct addrinfo **res,
                                     int *outV4, int *outV6) {
    // Patch233 audit hardening: never dereference null out-params.
    if (outV4 == nullptr || outV6 == nullptr) return false;
    *outV4 = 0;
    *outV6 = 0;
    if (res == nullptr || *res == nullptr) return false;
    // Pass 1 (read-only): count families, find the canonname donor,
    // and decide whether a non-IPv4 entry precedes an IPv4 one
    // (already IPv4-first lists are left exactly as returned).
    struct addrinfo *canonDonor = nullptr;
    bool seenNonV4 = false;
    bool needsReorder = false;
    int total = 0;
    for (struct addrinfo *cur = *res; cur != nullptr; cur = cur->ai_next) {
        if (++total > 256) return false;  // untouched, see above
        if (canonDonor == nullptr && cur->ai_canonname != nullptr) {
            canonDonor = cur;
        }
        if (cur->ai_family == AF_INET) {
            (*outV4)++;
            if (seenNonV4) needsReorder = true;
        } else {
            if (cur->ai_family == AF_INET6) (*outV6)++;
            seenNonV4 = true;
        }
    }
    if (!needsReorder || *outV4 == 0 || *outV6 == 0) return false;
    // Pass 2: stable partition by relinking only. Both sublists are
    // nullptr-terminated as built (each node's ai_next is cleared
    // before it is appended), then spliced IPv4-then-rest.
    struct addrinfo *v4Head = nullptr;
    struct addrinfo **v4Tail = &v4Head;
    struct addrinfo *restHead = nullptr;
    struct addrinfo **restTail = &restHead;
    struct addrinfo *cur = *res;
    while (cur != nullptr) {
        struct addrinfo *next = cur->ai_next;
        cur->ai_next = nullptr;
        if (cur->ai_family == AF_INET) {
            *v4Tail = cur;
            v4Tail = &cur->ai_next;
        } else {
            *restTail = cur;
            restTail = &cur->ai_next;
        }
        cur = next;
    }
    *v4Tail = restHead;  // v4 list is non-empty (checked above)
    *res = v4Head;
    if (v4Head->ai_canonname == nullptr && canonDonor != nullptr &&
        canonDonor != v4Head) {
        v4Head->ai_canonname = canonDonor->ai_canonname;
        canonDonor->ai_canonname = nullptr;
    }
    return true;
}

// Patch232.Ipv4First marker: sampled (1/sec per host, Java-side
// recordSampled via the sample key) export-visible native trace,
// emitted only when a list was actually relinked. The reorder
// itself is unconditional — traceGate only gates this line, so
// the fix works with tracing off; marker ABSENCE in a diagnostics
// export where the timeout persists means the resolving caller
// never passed through this GOT hook (system WebView/libcore
// resolver), which is the next place to look, not a failed relink.
static void traceIpv4First(const char *node, const char *service,
                           int v4, int v6, const char *tag) {
    // Patch233: marker must never throw across the C caller
    // (bad_alloc from std::string) or feed invalid UTF-8 to
    // NewStringUTF; sanitize to printable ASCII, swallow all.
    try {
    if (!traceGate()) return;
    const char *label = node != nullptr ? node
                        : (service != nullptr ? service : "<null>");
    std::string host(label);
    if (host.size() > 48u) host.resize(48u);
    for (char &c233 : host) {
        unsigned char u233 = static_cast<unsigned char>(c233);
        if (u233 < 0x20 || u233 > 0x7e) c233 = '?';
    }
    std::string value = std::string(tag) + " " + host +
                        " v4=" + std::to_string(v4) +
                        " v6=" + std::to_string(v6);
    std::string key = "NativeIO.getaddrinfo|" + std::string(tag) +
                      "|" + host;
    emitNativeTrace("NativeIO.getaddrinfo", "NATIVE-FAKE", value, true,
                    "ipv4-first", key);
    } catch (...) {
        // Marker failure must never fail DNS (Patch233).
    }
}

int my_getaddrinfo(const char *node, const char *service,
                   const struct addrinfo *hints, struct addrinfo **res) {
    // Patch 55: real==null must never fail the call — install-time
    // dlsym (resolveRealsViaDlsym over g_entries) normally fills
    // this, but a dlsym that failed then is not retried by later
    // rescans, so resolve lazily once here (C++11 magic static:
    // thread-safe, runs at most once). Only if that also fails,
    // return EAI_SYSTEM (errno=ENOSYS, the file's null-real
    // convention) and log ONE ERROR line — never per call.
    int (*realFn)(const char *, const char *, const struct addrinfo *,
                  struct addrinfo **) = real_getaddrinfo;
    if (realFn == nullptr) {
        static int (*lazyReal)(const char *, const char *, const struct addrinfo *,
                               struct addrinfo **) =
                reinterpret_cast<int (*)(const char *, const char *, const struct addrinfo *,
                                         struct addrinfo **)>(
                        dlsym(RTLD_DEFAULT, "getaddrinfo"));
        realFn = lazyReal;
        if (realFn == nullptr) {
            static std::atomic<bool> s_nullLogged{false};
            bool expected = false;
            if (s_nullLogged.compare_exchange_strong(expected, true)) {
                emitNativeTrace("NativeIO.getaddrinfo", "ERROR",
                                node != nullptr ? node : "<null>", false, "real==null",
                                "NativeIO.getaddrinfo|real-null");
            }
            errno = ENOSYS;
            return EAI_SYSTEM;
        }
    }
    long long t0_244 = nowMs241();
    int r = realFn(node, service, hints, res);
    long long ms244 = nowMs241() - t0_244;
    int savedErrno = errno;  // logging below may clobber errno
    // Patch233: respect an explicit family hint even if a
    // resolver returned a mixed list anyway.
    if (r == 0 && res != nullptr &&
        (hints == nullptr || hints->ai_family == AF_UNSPEC)) {
        // Patch232.Ipv4First: relink BEFORE the trace so the
        // getaddrinfo line shows the address the caller now tries
        // first. Failure results (r != 0) are never touched.
        int v4 = 0;
        int v6 = 0;
        if (reorderAddrinfoIpv4First(res, &v4, &v6)) {
            traceIpv4First(node, service, v4, v6, "Patch232.Ipv4First");
        }
    }
    traceGetaddrinfo(node, service, r, res != nullptr ? *res : nullptr,
                     savedErrno, "native", ms244);
    errno = savedErrno;
    return r;
}

// Patch234: android_getaddrinfofornetwork — same IPv4-first relink
// and trace as my_getaddrinfo, for the per-network resolver entry
// point that bypassed it. Real resolved lazily like my_getaddrinfo
// (GOT-slot capture in hookCallback normally fills it first; the
// my_dlsym closure also returns this wrapper, so a dlsym caller —
// Chromium's PAC resolver — lands here too). Fail-open: no real
// means EAI_SYSTEM/ENOSYS, never a fabricated result.
int my_android_getaddrinfofornetwork(uint64_t network, const char *node,
                                     const char *service,
                                     const struct addrinfo *hints,
                                     struct addrinfo **res) {
    int (*realFn)(uint64_t, const char *, const char *,
                  const struct addrinfo *, struct addrinfo **) =
            real_android_getaddrinfofornetwork;
    if (realFn == nullptr) {
        static int (*lazyReal)(uint64_t, const char *, const char *,
                               const struct addrinfo *,
                               struct addrinfo **) =
                reinterpret_cast<int (*)(uint64_t, const char *,
                                         const char *,
                                         const struct addrinfo *,
                                         struct addrinfo **)>(
                        dlsym(RTLD_DEFAULT,
                              "android_getaddrinfofornetwork"));
        realFn = lazyReal;
        if (realFn == nullptr) {
            errno = ENOSYS;
            return EAI_SYSTEM;
        }
    }
    long long t0_244 = nowMs241();
    int r = realFn(network, node, service, hints, res);
    long long ms244 = nowMs241() - t0_244;
    int savedErrno = errno;
    if (r == 0 && res != nullptr &&
        (hints == nullptr || hints->ai_family == AF_UNSPEC)) {
        int v4 = 0;
        int v6 = 0;
        if (reorderAddrinfoIpv4First(res, &v4, &v6)) {
            traceIpv4First(node, service, v4, v6,
                           "Patch234.Ipv4FirstNet");
        }
    }
    traceGetaddrinfo(node, service, r,
                     res != nullptr ? *res : nullptr, savedErrno,
                     "fornet", ms244);
    errno = savedErrno;
    return r;
}

// Patch234: raw netd DnsResolver path markers. Log-only, exact
// pass-through (args, return, errno). The query packet is never
// read or logged; nquery logs hostname + type only (same data the
// getaddrinfo trace already carries — no tokens, no payloads).
// Presence of these lines + no Ipv4First line proves resolution
// bypassed getaddrinfo into netd; absence proves nothing (the
// caller may use DoH/UDP directly, seen only as NativeIO.connect).
static void tracePatch234Res(const char *api, const std::string &value,
                             int r, const std::string &key) {
    try {
        if (!traceGate()) return;
        emitNativeTrace(api, r >= 0 ? "NATIVE-REAL" : "NATIVE-ERROR",
                        value, r >= 0, "res", key);
    } catch (...) {
    }
}

int my_android_res_nsend(uint64_t network, const unsigned char *msg,
                         size_t msglen, uint32_t flags) {
    int (*realFn)(uint64_t, const unsigned char *, size_t, uint32_t) =
            real_android_res_nsend;
    if (realFn == nullptr) {
        static int (*lazyReal)(uint64_t, const unsigned char *, size_t,
                               uint32_t) =
                reinterpret_cast<int (*)(uint64_t,
                                         const unsigned char *, size_t,
                                         uint32_t)>(
                        dlsym(RTLD_DEFAULT, "android_res_nsend"));
        realFn = lazyReal;
        if (realFn == nullptr) { errno = ENOSYS; return -1; } // Patch235: fd convention
    }
    int r = realFn(network, msg, msglen, flags);
    int savedErrno = errno;
    try {  // Patch235: marker must never fail the call
        tracePatch234Res("Patch234.ResNsend",
                         "msglen=" + std::to_string(msglen) +
                                 " flags=" + std::to_string(flags) +
                                 " r=" + std::to_string(r),
                         r, "Patch234.ResNsend");
    } catch (...) {
    }
    errno = savedErrno;
    return r;
}

int my_android_res_nquery(uint64_t network, const char *dname,
                          int nsClass, int nsType, uint32_t flags) {
    int (*realFn)(uint64_t, const char *, int, int, uint32_t) =
            real_android_res_nquery;
    if (realFn == nullptr) {
        static int (*lazyReal)(uint64_t, const char *, int, int,
                               uint32_t) =
                reinterpret_cast<int (*)(uint64_t, const char *, int,
                                         int, uint32_t)>(
                        dlsym(RTLD_DEFAULT, "android_res_nquery"));
        realFn = lazyReal;
        if (realFn == nullptr) { errno = ENOSYS; return -1; } // Patch235: fd convention
    }
    int r = realFn(network, dname, nsClass, nsType, flags);
    int savedErrno = errno;
    try {
        std::string host(dname != nullptr ? dname : "<null>");
        if (host.size() > 48u) host.resize(48u);
        for (char &c234 : host) {
            unsigned char u234 = static_cast<unsigned char>(c234);
            if (u234 < 0x20 || u234 > 0x7e) c234 = '?';
        }
        tracePatch234Res("Patch234.ResNquery",
                         host + " type=" + std::to_string(nsType) +
                                 " class=" + std::to_string(nsClass) +
                                 " r=" + std::to_string(r),
                         r, "Patch234.ResNquery|" + host);
    } catch (...) {
    }
    errno = savedErrno;
    return r;
}

// ---------------------------------------------------------------------------
// Patch 72: statvfs/statvfs64 — profile-based storage totals.
//
// A cloned app that reads storage totals through statvfs() from its
// own .so (Unity/Flutter engine, native SDK, JNI code) sees the REAL
// host phone's /data totals, because the clone's data dir lives on
// the host's /data partition. These wrappers call the real statvfs
// on the (redirected) path, then overwrite ONLY the size fields
// with profile-based totals when the path is one an app uses to ask
// "how much space do I / the user have": its own data dir or the
// emulated storage. Every other path keeps the real values.
//
// Why the real call still runs first:
//  (a) its error behaviour is preserved exactly — a nonexistent
//      path still fails with the real errno, never a faked success;
//  (b) f_fsid/f_flag/f_namemax stay real (f_namemax=255 is correct
//      for ext4/f2fs either way, and the mount flags are not
//      identifying); only the six size fields and the two block
//      sizes are overwritten.
//
// Numbers — Patch 73 (P72 used one fixed total for every profile):
// NO storage-size field exists in the profile (DEVICE_TABLE columns
// are model/brand/device/manufacturer/product/version/build-id/
// incremental/systemId/Widevine-level; CPU_TABLE columns are
// model/max-freq/min-freq/RAM-MB/kernel — neither has storage),
// so Java derives the profile from the profile Android ID
// (BActivityThread.derivePatch73StatvfsProfile, seed "statfs:") and
// pushes totalBlocks + baseFreeBlocks here with
// NativeIOHook::setStatvfsProfile:
//   total 128 or 256 GiB — every one of the six DEVICE_TABLE models
//   ships a 128 GB storage variant (A54 128/256, Pixel 7a 128,
//   Redmi Note 12 128/256, S23 128/256/512, Y17s 64/128,
//   11R 128/256), so both values are plausible for every profile.
//   f_bsize = f_frsize = 4096.
//   f_blocks = total / 4096 (33,554,432 for 128 GiB).
//   f_bfree  = base free (35–60% of total, seeded per profile)
//              plus a fresh per-read jitter of at most ±1% of the
//              total, so EVERY read gives a new value.
//   f_bavail = f_bfree minus a 1% reserved slice.
//   f_files  = 8,388,608 inodes (PLAUSIBLE, not read from a real
//              device — same honesty rule as CPU_TABLE's min freq).
//   f_ffree = f_favail = 6,291,456 (75% of inodes free).
// The Java Os.statvfs hook applies the SAME total / base free /
// jitter scheme, so Java and native agree on the total and the
// base free fraction and differ only inside the ±1% jitter band.
// Invariants: f_bfree <= f_blocks, f_bavail <= f_bfree, never zero
// free — the framework's own in-clone free-space checks (an app's
// download guard, Chromium's cache eviction) always see tens of GiB
// available, so nothing ever refuses for "out of disk" because of
// this fake. The real disk can still fill: writes then fail with
// the real ENOSPC, exactly as on a real phone.
//
// Scope (path-based, narrower than global): fake only when the
// caller-visible (pre-redirect) path is the clone's own data dir
// (/data/data/<pkg>, /data/user[/_de]/0/<pkg>), the data partition
// itself (exact "/data" — Environment.getDataDirectory()), or the
// emulated storage (/storage/..., /sdcard...). /system, /vendor,
// /product, /apex, /cache, /data/misc and everything else keep
// real totals, so no framework/system free-space logic ever sees
// a fake number. A relative path is resolved against the real cwd
// (the clone's cwd is its data dir); a cwd already inside the
// virtual tree (IO::redirectPath's own "/blackbox/" marker) also
// counts as in-scope.
//
// What this does NOT cover (honest gaps, see the packet's RISKS):
// fstatvfs/fstatvfs64 (fd-based, no path to scope on) and statfs/
// fstatfs (older sibling syscalls) are not hooked. Java
// android.os.StatFs WAS in this list in P72 (it calls
// libcore.io.Linux.statvfs in /apex libcore, which the GOT patcher
// never touches) — Patch 73 closes it with a Pine hook on
// android.system.Os.statvfs, the single method every StatFs getter
// reads through (see BActivityThread.installPatch73StatFsHook).
// ---------------------------------------------------------------------------

// Patch 72: profile storage totals, in 4096-byte blocks (see above).
// Patch 73: the total / base free are NO LONGER fixed constants —
// Java derives them per profile from the profile Android ID
// (BActivityThread.derivePatch73StatvfsProfile: total 128 or
// 256 GiB, base free 35–60%) and pushes them here with
// NativeIOHook::setStatvfsProfile before any app code runs.
// The values below are only the fallback used until the push
// lands (the P72 fixed profile: 128 GiB, 38% free), so a clone
// that never pushes still fakes instead of leaking real totals.
// The per-read jitter (±1% of total, fresh on every call) is
// applied in fillProfileStatvfs on both the Java and the native
// side, so the two agree on the total and the base free fraction
// and differ only inside the jitter band.
static const unsigned long kStatvfsBlockSize = 4096;
static std::atomic<long long> s_statvfsTotalBlocks{33554432};    // 128 GiB fallback
static std::atomic<long long> s_statvfsBaseFreeBlocks{12750684}; // 38% fallback
static const fsfilcnt_t kStatvfsTotalFiles = 8388608;
static const fsfilcnt_t kStatvfsFreeFiles = 6291456;      // 75% of total

// Patch 73: xorshift64* state for the per-read statvfs jitter.
// rand()/random() would need locking on the hot path; a torn
// 64-bit read here is harmless (it only perturbs the jitter),
// so a plain atomic load/store pair is enough. Seeded lazily
// from the monotonic clock on first use.
static std::atomic<unsigned long long> s_statvfsJitterState{0};

static unsigned long long nextStatvfsJitterU64() {
    unsigned long long state = s_statvfsJitterState.load(std::memory_order_relaxed);
    if (state == 0) {
        struct timespec ts;
        clock_gettime(CLOCK_MONOTONIC, &ts);
        state = (unsigned long long) ts.tv_nsec ^ ((unsigned long long) getpid() << 32);
        if (state == 0) state = 0x9E3779B97F4A7C15ULL;
    }
    // xorshift64* — one step per call, state stored back.
    state ^= state >> 12;
    state ^= state << 25;
    state ^= state >> 27;
    s_statvfsJitterState.store(state, std::memory_order_relaxed);
    return state * 0x2545F4914F6CDD1DULL;
}

// bionic's struct statvfs64 is field-for-field identical to struct
// statvfs (same fields, same order, same types — verified against
// AOSP libc/include/sys/statvfs.h), so one fill helper serves both
// wrappers. The asserts below make a future bionic layout change a
// compile error instead of silent corruption.
static_assert(sizeof(struct statvfs) == sizeof(struct statvfs64),
              "Patch 72: bionic statvfs/statvfs64 must stay layout-identical");
static_assert(offsetof(struct statvfs, f_blocks) == offsetof(struct statvfs64, f_blocks),
              "Patch 72: statvfs/statvfs64 f_blocks offset mismatch");
static_assert(offsetof(struct statvfs, f_fsid) == offsetof(struct statvfs64, f_fsid),
              "Patch 72: statvfs/statvfs64 f_fsid offset mismatch");

// Overwrite only the size fields of a successful statvfs result.
// f_fsid/f_flag/f_namemax are left exactly as the real call left
// them. Called only for in-scope paths, only on success.
// Patch 73: the total / base free come from the pushed per-profile
// values (fallback: the P72 fixed 128 GiB / 38%); each call adds a
// fresh uniform jitter of at most ±1% of the total to free (avail
// stays free minus the 1% reserved slice), so EVERY read gives a
// new value while a before/after-write comparison never sees a
// wild jump. The Java Os.statvfs hook applies the same scheme
// around the same base values, so the two sides agree on the total
// and the base free fraction and differ only inside the jitter band.
static void fillProfileStatvfs(struct statvfs *buf) {
    if (buf == nullptr) return;
    long long total = s_statvfsTotalBlocks.load(std::memory_order_relaxed);
    long long baseFree = s_statvfsBaseFreeBlocks.load(std::memory_order_relaxed);
    if (total <= 0) total = 33554432;
    if (baseFree <= 0 || baseFree >= total) baseFree = total * 38 / 100;
    long long jitterRange = total / 100;
    long long jitter = 0;
    if (jitterRange > 0) {
        unsigned long long r = nextStatvfsJitterU64();
        // Uniform in [-jitterRange, +jitterRange]; the modulo bias
        // is irrelevant for jitter (the span is ~2.6M blocks wide).
        long long span = 2 * jitterRange + 1;
        jitter = (long long) (r % (unsigned long long) span) - jitterRange;
    }
    long long freeBlocks = baseFree + jitter;
    if (freeBlocks < 1) freeBlocks = 1;
    if (freeBlocks > total - 1) freeBlocks = total - 1;
    long long availBlocks = freeBlocks - total / 100;
    if (availBlocks < 0) availBlocks = 0;
    if (availBlocks > freeBlocks) availBlocks = freeBlocks;
    buf->f_bsize = kStatvfsBlockSize;
    buf->f_frsize = kStatvfsBlockSize;
    buf->f_blocks = (fsblkcnt_t) total;
    buf->f_bfree = (fsblkcnt_t) freeBlocks;
    buf->f_bavail = (fsblkcnt_t) availBlocks;
    buf->f_files = kStatvfsTotalFiles;
    buf->f_ffree = kStatvfsFreeFiles;
    buf->f_favail = kStatvfsFreeFiles;
}

// True when the caller-visible absolute path is an app-storage path
// whose totals get faked (see the block comment above).
static bool isAppStorageAbsPath(const char *path) {
    if (path == nullptr) return false;
    if (strcmp(path, "/data") == 0) return true;
    return startsWithStr(path, "/data/data/") ||
           startsWithStr(path, "/data/user/") ||
           startsWithStr(path, "/data/user_de/") ||
           startsWithStr(path, "/storage/") ||
           startsWithStr(path, "/sdcard");
}

// Scope test on the caller-visible (pre-redirect) path. Absolute
// paths are tested directly; relative paths are resolved against
// the real cwd first (saved real pointer — never the wrapper, which
// would redirect/recurse). A cwd already inside the virtual tree
// (IO::redirectPath's own "/blackbox/" marker) counts as in-scope
// even when the joined path matches no app-visible prefix, because
// the clone's cwd IS its virtual data dir. Anything unresolvable
// passes through real (fail-open).
static bool isAppStoragePath(const char *path) {
    if (path == nullptr || path[0] == '\0') return false;
    if (path[0] == '/') return isAppStorageAbsPath(path);
    if (real_getcwd == nullptr) return false;
    char cwd[PATH_MAX];
    if (real_getcwd(cwd, sizeof(cwd)) == nullptr) return false;
    if (strstr(cwd, "/blackbox/") != nullptr) return true;
    size_t cwdLen = strlen(cwd);
    size_t pathLen = strlen(path);
    if (cwdLen + 1 + pathLen + 1 > sizeof(cwd)) return false;
    char joined[PATH_MAX];
    snprintf(joined, sizeof(joined), "%s/%s", cwd, path);
    return isAppStorageAbsPath(joined);
}

// One LiveTrace line per (path) per second, only for in-scope
// paths: source NATIVE-FAKE when the values were overwritten,
// NATIVE-ERROR when the real call failed (errno in value).
// Out-of-scope paths that pass through real stay silent — the
// coverage line's statvfs=N proves the hook landed; per-call
// lines prove faking. Counts against the same 5000/process native
// cap (emitNativeTrace). The value carries the faked totals in
// human-readable form (Patch 73: the ACTUAL per-read values from
// buf, not constants — free moves ±1% on every read).
static void traceStatvfs(const char *path, bool faked, bool succeeded, int savedErrno,
                         const struct statvfs *buf) {
    if (path == nullptr) return;
    if (!traceGate()) return;
    std::string value(path);
    if (value.size() > 48u) value.resize(48u);
    if (faked && buf != nullptr) {
        char totals[64];
        snprintf(totals, sizeof(totals), " total=%.1fGiB free=%.1fGiB avail=%.1fGiB",
                 (double) buf->f_blocks * (double) buf->f_frsize / 1073741824.0,
                 (double) buf->f_bfree * (double) buf->f_frsize / 1073741824.0,
                 (double) buf->f_bavail * (double) buf->f_frsize / 1073741824.0);
        value += totals;
    } else if (!succeeded) {
        value += " errno=";
        const char *en = errnoName(savedErrno);
        if (en != nullptr) {
            value += en;
        } else {
            value += std::to_string(savedErrno);
        }
    }
    std::string key = std::string("NativeIO.statvfs|") + path;
    emitNativeTrace("NativeIO.statvfs", faked ? "NATIVE-FAKE" : "NATIVE-ERROR",
                    value, succeeded, "ok", key);
}

int my_statvfs(const char *path, struct statvfs *buf) {
    if (real_statvfs == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    if (path == nullptr) {
        return real_statvfs(path, buf);
    }
    const char *redir = tryRedirect(path);
    int r = real_statvfs(redir, buf);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    bool inScope = isAppStoragePath(path);
    if (r == 0 && inScope) {
        fillProfileStatvfs(buf);
    }
    if (inScope) {
        traceStatvfs(path, r == 0, r == 0, savedErrno, buf);
    }
    errno = savedErrno;
    releaseRedirect(path, redir);
    return r;
}

int my_statvfs64(const char *path, struct statvfs64 *buf) {
    if (real_statvfs64 == nullptr) {
        errno = ENOSYS;
        return -1;
    }
    if (path == nullptr) {
        return real_statvfs64(path, buf);
    }
    const char *redir = tryRedirect(path);
    int r = real_statvfs64(redir, buf);
    int savedErrno = errno;  // Patch 49: logging below may clobber errno
    bool inScope = isAppStoragePath(path);
    if (r == 0 && inScope) {
        // Same fill helper: the structs are layout-identical (see
        // the static_asserts above), so the cast cannot misplace
        // a field.
        fillProfileStatvfs(reinterpret_cast<struct statvfs *>(buf));
    }
    if (inScope) {
        traceStatvfs(path, r == 0, r == 0, savedErrno,
                     reinterpret_cast<const struct statvfs *>(buf));
    }
    errno = savedErrno;
    releaseRedirect(path, redir);
    return r;
}

// Patch 26 故意未加的符号（不要半挂）:
//   - statx：compileSdkVersion 28 的 NDK 头文件里没有 statx() 声明与
//     struct statx（要 API 30+）；手写内核 UAPI 结构体 + 原型有 ABI
//     漂移风险。stat/lstat/fstatat 已覆盖 fake 文件的一致性要求；
//     statx 只在较新的 native 代码里出现，且直接 syscall 的调用方
//     本就绕过 GOT。compileSdk 提到 30+ 后再补。
//   - fstat/fstat64：只有 fd、无路径可重定向；经重定向 open 拿到的 fd
//     本就指向 fake 文件，所以 fstat 描述的自然是 fake 文件——按构造
//     已一致，无需改动（既有 EACCES 观测保留）。
//   - readdir：无路径参数；opendir 已重定向，readdir 读到的就是 fake
//     目录的内容，无需单独处理。
//   - read/pread/fread：fd 层过滤需要有状态的 fd 追踪 + 缓冲，NPatch
//     的教训是这会在 /proc 并发读取时死锁；只对 /proc/self/maps 过滤
//     有用，而 maps 伪造本补丁明确不做，故不挂。
//   - /proc/self/maps：不伪造（见任务要求与研究报告：内核实时生成
//     的 VMA 列表，静态 fake 文件瞬间过时，且会破坏 xhook 自身的
//     ELF 解析；只做到不引入新的 .so 名字——本补丁没有新 .so）。
//   - statfs/fstatfs/fstatvfs/fstatvfs64：Patch 72 只挂 statvfs/
//     statvfs64。statfs 是更老的同类调用（struct statfs 不同，
//     需另写 fill）；fstatvfs/fstatvfs64 只有 fd、无路径可分 scope，
//     全局 fake 会把 /system 等系统路径的 totals 也改掉。两者都
//     是已知的漏网（见 Patch 72 packet 的 RISKS），不是遗漏。

// 运行期动态加载的库（QQ 的插件 so、librealm-jni 等）在加载完成那一刻还
// 没有被补丁；已被补丁的库再 dlopen 新库时会经过这里，立即对新库补丁。
// 包装必须等 real 返回后才触发重扫，否则会在 linker 加载中途扫描半成品映射
void *my_dlopen(const char *filename, int flags) {
    // NAT-04 mitigation: patch every already-loaded guest lib
    // BEFORE the new lib's constructors run, so constructor
    // calls through already-loaded libs hit hooked GOT slots.
    // The new lib's own GOT is patched right after load below;
    // its constructor file reads remain a declared residual.
    NativeIOHook::install();
    void *handle;
    if (real_loader_dlopen != nullptr) {
        handle = real_loader_dlopen(filename, flags, __builtin_return_address(0));
    } else {
        handle = real_dlopen(filename, flags);
    }
    if (handle != nullptr) {
        // Patch 76: one logcat line per successful load (filename
        // only — no addresses). This is the proof the next export
        // needs that a library load went through the patched GOT
        // slot: Diagnostics #27 could not tell whether libflutter.so
        // was ever rescanned, because no rescan trigger logs its
        // filename. The rescan itself (install() below) is unchanged.
        ALOGD("NativeIOHook: dlopen %s -> rescan",
              filename != nullptr ? filename : "(null)");
        // 先做 102 native 模块的注册/回调（模块 native_init 里可能经 hook_func
        // 请求补丁，自己会触发全量重扫），再常规刷新 IO 补丁
        LibXposedNative::onDlopen(filename, handle);
        NativeIOHook::install();
    }
    return handle;
}

void *my_android_dlopen_ext(const char *filename, int flags, const android_dlextinfo *info) {
    NativeIOHook::install();
    void *handle;
    if (real_loader_android_dlopen_ext != nullptr) {
        handle = real_loader_android_dlopen_ext(filename, flags, info, __builtin_return_address(0));
    } else {
        handle = real_android_dlopen_ext(filename, flags, info);
    }
    if (handle != nullptr) {
        // Patch 76: 同 my_dlopen — 成功加载的文件名记一行（见上）。
        ALOGD("NativeIOHook: android_dlopen_ext %s -> rescan",
              filename != nullptr ? filename : "(null)");
        LibXposedNative::onDlopen(filename, handle);
        NativeIOHook::install();
    }
    return handle;
}


// Patch 147: native exec blocking. Java exec classification
// (Patch 144) cannot see a native library calling execve /
// posix_spawn / system directly — that child process reads
// the real /proc, getprop, settings with no hook at all.
// Policy mirrors the user rule (block before any real value):
// system binaries, shells and identity commands are refused
// with EPERM; a guest's own helper under /data/ may still run
// unless its argv touches a sensitive path. Raw syscall /
// inline svc remains a declared residual (no GOT slot).
static const char *execBasename(const char *path) {
    if (path == nullptr) return "";
    const char *slash = strrchr(path, '/');
    return slash != nullptr ? slash + 1 : path;
}

static bool execArgSensitive(const char *arg) {
    if (arg == nullptr) return false;
    return strstr(arg, "/proc/") != nullptr
            || strstr(arg, "/sys/") != nullptr
            || strstr(arg, "proc/") != nullptr
            || strstr(arg, "sys/") != nullptr
            || strcmp(arg, "/proc") == 0
            || strcmp(arg, "/sys") == 0
            || strcmp(arg, "proc") == 0
            || strcmp(arg, "sys") == 0
            || strstr(arg, "build.prop") != nullptr;
}

// Patch 147 audit: lexical normalize + symlink resolve; the
// result must stay under /data/ (kills /data/../system/bin/x
// and symlink-to-system-binary).
static bool execPathUnderData(const char *path) {
    char resolved[PATH_MAX];
    const char *check = path;
    if (realpath(path, resolved) != nullptr) {
        check = resolved;
    }
    // Lexical fold of "." and ".." segments.
    char folded[PATH_MAX];
    size_t out = 0;
    const char *p = check;
    while (*p != '\0' && out + 1 < sizeof(folded)) {
        if (p[0] == '/' && p[1] == '.' && p[2] == '.'
                && (p[3] == '/' || p[3] == '\0')) {
            while (out > 0 && folded[out - 1] != '/') out--;
            if (out > 0) out--;
            p += 3;
        } else if (p[0] == '/' && p[1] == '.'
                && (p[2] == '/' || p[2] == '\0')) {
            p += 2;
        } else {
            folded[out++] = *p++;
        }
    }
    folded[out] = '\0';
    return strncmp(folded, "/data/", 6) == 0;
}

// AuditFix NAT-01: the crashpad exemption used to accept any
// argv element merely containing "crashpad", so a guest ELF
// named crashpad_helper under its own data dir ran as a fresh
// unhooked process. The handler argument itself must now be a
// system/WebView/Chrome crashpad handler path: an installed-
// package or system prefix (never /data/user, /data/data or a
// blackbox path), a WebView/Chrome/Chromium/Trichrome path
// component, and a crashpad basename. Chromium launches the
// handler as linker64 <trampoline> <handler-library>
// --database=... so only argv[1] (the program linker64
// actually loads) may qualify; accepting argv[2] would let a
// guest put an arbitrary ELF in argv[1] and a real handler
// path in argv[2]. Later args (e.g. --database=<clone
// crashpad dir>) are not path-checked. Phase 10 repair:
// dot segments are rejected (/system/../data/... must not
// pass the prefix check), the basename must be a known
// handler name, and /data/app paths must belong to a known
// WebView/Chrome/Trichrome package, not any guest package
// whose name merely contains webview/chrome.
static bool crashpadHandlerPath(const char *arg) {
    if (arg == nullptr || arg[0] != '/') return false;
    if (strstr(arg, "/../") != nullptr
            || strstr(arg, "/./") != nullptr) return false;
    size_t len = strlen(arg);
    if (len >= 3 && strcmp(arg + len - 3, "/..") == 0) return false;
    if (strstr(arg, "blackbox") != nullptr) return false;
    const char *base = execBasename(arg);
    if (strcmp(base, "libcrashpad_handler_trampoline.so") != 0
            && strcmp(base, "libcrashpad_handler.so") != 0
            && strcmp(base, "libchrome_crashpad_handler.so") != 0
            && strcmp(base, "crashpad_handler") != 0) return false;
    static const char *const kSystemPrefixes[] = {
            "/system/", "/product/", "/vendor/", "/apex/",
    };
    for (const char *prefix : kSystemPrefixes) {
        if (strncmp(arg, prefix, strlen(prefix)) == 0) {
            return strstr(arg, "webview") != nullptr
                    || strstr(arg, "WebView") != nullptr
                    || strstr(arg, "chrome") != nullptr
                    || strstr(arg, "Chrome") != nullptr
                    || strstr(arg, "chromium") != nullptr
                    || strstr(arg, "Chromium") != nullptr
                    || strstr(arg, "trichrome") != nullptr
                    || strstr(arg, "Trichrome") != nullptr;
        }
    }
    if (strncmp(arg, "/data/app/", 10) != 0) return false;
    static const char *const kKnownPackages[] = {
            "/com.google.android.webview-",
            "/com.google.android.webview/",
            "/com.android.webview-",
            "/com.android.webview/",
            "/com.samsung.android.webview-",
            "/com.samsung.android.webview/",
            "/org.chromium.webview-",
            "/org.chromium.webview/",
            "/com.android.chrome-",
            "/com.android.chrome/",
            "/com.chrome.beta-",
            "/com.chrome.dev-",
            "/com.chrome.canary-",
            "/com.google.android.trichromelibrary-",
            "/com.android.trichromelibrary-",
    };
    for (const char *pkg : kKnownPackages) {
        if (strstr(arg, pkg) != nullptr) return true;
    }
    return false;
}

static bool execBlocked(const char *path, char *const argv[]) {
    // Patch 177: one narrow exception to the full exec block:
    // Chromium's crashpad handler, spawned via
    // /system/bin/linker64 with a crashpad argv. Blocking it
    // SIGSEGVs WebView startup (diagnostics __14, fault
    // 0x128, twice). Every other exec stays blocked.
    // AuditFix NAT-01: scoped by crashpadHandlerPath above.
    if (path != nullptr
            && strcmp(path, "/system/bin/linker64") == 0
            && argv != nullptr) {
        bool crashpad = false;
        bool sensitive = false;
        for (int i = 0; i < 64 && argv[i] != nullptr; i++) {
            if (i == 1 && crashpadHandlerPath(argv[i])) {
                crashpad = true;
            }
            if (execArgSensitive(argv[i])) sensitive = true;
        }
        if (crashpad && !sensitive) {
            ALOGE("NativeIOHook: AuditFix NAT-01 crashpad "
                  "handler exec allowed");
            return false;
        }
    }
    // Patch 163 step 3a: guest exec fully blocked. A child
    // process runs unhooked and reads real values; own
    // /data helper exception removed (doubt = block).
    (void) path; (void) argv;
    return true;
    if (path == nullptr || path[0] == '\0') return true;
    static const char *const kBlocked[] = {
            "sh", "bash", "mksh", "ash", "dash", "zsh", "toybox",
            "busybox", "getprop", "setprop", "settings", "dumpsys",
            "cmd", "service", "pm", "am", "uname", "hostname",
            "whoami", "id", "getenforce", "ip", "ifconfig",
            "netstat", "ss", "arp", "route", "iw", "iwconfig",
            "wm", "getevent", "screencap", "screenrecord", "cat",
            "head", "tail", "less", "more", "strings", "xxd",
            "od", "hexdump", "dd", "cp", "grep", "egrep", "fgrep",
            "awk", "sed", "cut", "sort", "uniq", "wc", "stat",
            "ls", "readlink", "realpath", "md5sum", "sha1sum",
            "sha256sum", "sha512sum", "base64", "tar", "zip",
            "gzip", "zcat", "tac", "diff", "cmp", "cksum",
            "openssl", "ln", "install", "env", "xargs", "find",
            "su", "sudo", "run-as", "app_process", "app_process64",
            "dalvikvm", "linker", "linker64",
    };
    const char *base = execBasename(path);
    for (size_t i = 0; i < sizeof(kBlocked) / sizeof(kBlocked[0]); i++) {
        if (strcmp(base, kBlocked[i]) == 0) return true;
    }
    // Any system binary location is blocked; only the guest's
    // own files under /data/ (its helper binaries) may exec,
    // after normalization + symlink resolution.
    if (!execPathUnderData(path)) return true;
    if (argv != nullptr) {
        for (int i = 0; i < 64 && argv[i] != nullptr; i++) {
            if (execArgSensitive(argv[i])) return true;
            // Renamed-copy trick: argv[0]/any argv naming a
            // blocked command (toybox applet dispatch) blocks.
            const char *argBase = execBasename(argv[i]);
            for (size_t j = 0;
                 j < sizeof(kBlocked) / sizeof(kBlocked[0]); j++) {
                if (strcmp(argBase, kBlocked[j]) == 0) return true;
            }
        }
    }
    return false;
}

static int execRefuse(const char *what, const char *path) {
    ALOGE("NativeIOHook: Patch147 exec blocked %s %s", what,
          path != nullptr ? path : "(null)");
    errno = EPERM;
    return -1;
}

int my_execve(const char *path, char *const argv[],
              char *const envp[]) {
    if (execBlocked(path, argv)) return execRefuse("execve", path);
    if (real_execve == nullptr) return execRefuse("execve-noreal", path);
    return real_execve(path, argv, envp);
}

int my_execv(const char *path, char *const argv[]) {
    if (execBlocked(path, argv)) return execRefuse("execv", path);
    if (real_execv == nullptr) return execRefuse("execv-noreal", path);
    return real_execv(path, argv);
}

int my_execvp(const char *path, char *const argv[]) {
    if (execBlocked(path, argv)) return execRefuse("execvp", path);
    if (real_execvp == nullptr) return execRefuse("execvp-noreal", path);
    return real_execvp(path, argv);
}

int my_execvpe(const char *path, char *const argv[],
               char *const envp[]) {
    if (execBlocked(path, argv)) return execRefuse("execvpe", path);
    if (real_execvpe == nullptr) return execRefuse("execvpe-noreal", path);
    return real_execvpe(path, argv, envp);
}

int my_fexecve(int fd, char *const argv[], char *const envp[]) {
    (void) fd; (void) argv; (void) envp;
    // No path to classify: refuse (rare, never a legit guest
    // helper path we can verify).
    return execRefuse("fexecve", "(fd)");
}

// Variadic execl family: collect argv, then reuse execve path.
static int execListCommon(const char *path, const char *arg0,
                          va_list ap, bool withEnv) {
    char *argv[65];
    int n = 0;
    argv[n++] = const_cast<char *>(arg0);
    while (n < 64) {
        char *a = va_arg(ap, char *);
        argv[n++] = a;
        if (a == nullptr) break;
    }
    argv[64] = nullptr;
    char *const *envp = nullptr;
    if (withEnv) {
        envp = va_arg(ap, char *const *);
    }
    if (execBlocked(path, argv)) return execRefuse("execl", path);
    if (real_execve == nullptr) return execRefuse("execl-noreal", path);
    return real_execve(path, argv,
                       envp != nullptr ? envp : ::environ);
}

int my_execl(const char *path, const char *arg0, ...) {
    va_list ap; va_start(ap, arg0);
    int r = execListCommon(path, arg0, ap, false);
    va_end(ap);
    return r;
}

int my_execlp(const char *path, const char *arg0, ...) {
    va_list ap; va_start(ap, arg0);
    int r = execListCommon(path, arg0, ap, false);
    va_end(ap);
    return r;
}

int my_execle(const char *path, const char *arg0, ...) {
    va_list ap; va_start(ap, arg0);
    int r = execListCommon(path, arg0, ap, true);
    va_end(ap);
    return r;
}

int my_posix_spawn(pid_t *pid, const char *path,
                   const posix_spawn_file_actions_t *actions,
                   const posix_spawnattr_t *attr,
                   char *const argv[], char *const envp[]) {
    // File actions can open /proc or chdir unseen: refuse.
    if (actions != nullptr) return EPERM;
    if (execBlocked(path, argv)) return EPERM;
    if (real_posix_spawn == nullptr) return EPERM;
    return real_posix_spawn(pid, path, actions, attr, argv, envp);
}

int my_posix_spawnp(pid_t *pid, const char *path,
                    const posix_spawn_file_actions_t *actions,
                    const posix_spawnattr_t *attr,
                    char *const argv[], char *const envp[]) {
    if (actions != nullptr) return EPERM;
    if (execBlocked(path, argv)) return EPERM;
    if (real_posix_spawnp == nullptr) return EPERM;
    return real_posix_spawnp(pid, path, actions, attr, argv, envp);
}

// system()/popen() run a shell: the command string itself is
// classified. Identity words / sensitive paths block; a plain
// own-helper invocation under /data/ without them may run.
static bool shellCommandBlocked(const char *cmd) {
    (void) cmd;
    return true;
    if (cmd == nullptr || cmd[0] == '\0') return true;
    if (execArgSensitive(cmd)) return true;
    // Only an absolute /data/ helper with no shell chaining.
    if (strncmp(cmd, "/data/", 6) != 0) return true;
    // Quotes/backslash/parens too: shell would unquote
    // 'sh' / s\h into the applet name (audit bypass).
    if (strpbrk(cmd, ";|&`$><\n'\"\\(){}*?[]~") != nullptr) return true;
    // Patch 147 audit: tokenize on space/tab and check every
    // token's basename against the blocked-command list —
    // substring matching missed end-of-string and tab forms
    // ("/data/copy sh", "/data/copy\tcat\t...").
    static const char *const kBlocked[] = {
            "sh", "bash", "mksh", "ash", "dash", "zsh", "toybox",
            "busybox", "getprop", "setprop", "settings", "dumpsys",
            "cmd", "service", "pm", "am", "uname", "hostname",
            "whoami", "id", "getenforce", "ip", "ifconfig",
            "netstat", "ss", "arp", "route", "iw", "iwconfig",
            "wm", "getevent", "screencap", "screenrecord", "cat",
            "head", "tail", "less", "more", "strings", "xxd",
            "od", "hexdump", "dd", "cp", "grep", "egrep", "fgrep",
            "awk", "sed", "cut", "sort", "uniq", "wc", "stat",
            "ls", "readlink", "realpath", "md5sum", "sha1sum",
            "sha256sum", "sha512sum", "base64", "tar", "zip",
            "gzip", "zcat", "tac", "diff", "cmp", "cksum",
            "openssl", "ln", "install", "env", "xargs", "find",
            "su", "sudo", "run-as", "app_process", "app_process64",
            "dalvikvm", "linker", "linker64", "cpuinfo", "cmdline",
    };
    char buf[1024];
    size_t len = strlen(cmd);
    if (len >= sizeof(buf)) return true;
    memcpy(buf, cmd, len + 1);
    char *save = nullptr;
    bool first = true;
    for (char *tok = strtok_r(buf, " \t", &save); tok != nullptr;
         tok = strtok_r(nullptr, " \t", &save)) {
        // Patch 147 audit: first token must normalize/resolve
        // under /data/ like execve (no /data/../system/bin/x,
        // no symlink to a system binary/shell).
        if (first && !execPathUnderData(tok)) return true;
        first = false;
        const char *base = execBasename(tok);
        for (size_t i = 0;
             i < sizeof(kBlocked) / sizeof(kBlocked[0]); i++) {
            if (strcmp(base, kBlocked[i]) == 0) return true;
        }
        if (execArgSensitive(tok)) return true;
    }
    return false;
}

int my_system(const char *cmd) {
    if (shellCommandBlocked(cmd)) {
        ALOGE("NativeIOHook: Patch147 system blocked");
        errno = EPERM;
        return -1;
    }
    if (real_system == nullptr) return -1;
    return real_system(cmd);
}

FILE *my_popen(const char *cmd, const char *type) {
    if (shellCommandBlocked(cmd)) {
        ALOGE("NativeIOHook: Patch147 popen blocked");
        errno = EPERM;
        return nullptr;
    }
    if (real_popen == nullptr) return nullptr;
    return real_popen(cmd, type);
}

// Patch164 step5 + audit fix: syscall() classify with
// per-arch numbers. The old table hardcoded arm64 numbers,
// so on 32-bit ARM every check compared the wrong number
// (uname answered for the wrong call, dangerous calls
// passed). Use __NR_ macros from <sys/syscall.h> where the
// NDK defines them, with arch literals only as fallback.
// Dangerous blocked before entry; uname synthetic; rest
// pass to real syscall with 6 args.
#ifndef __NR_openat
#if defined(__aarch64__)
#define __NR_openat 56
#elif defined(__arm__)
#define __NR_openat 322
#endif
#endif
#ifndef __NR_openat2
#if defined(__aarch64__)
#define __NR_openat2 437
#elif defined(__arm__)
#define __NR_openat2 437
#endif
#endif
#ifndef __NR_ioctl
#if defined(__aarch64__)
#define __NR_ioctl 29
#elif defined(__arm__)
#define __NR_ioctl 54
#endif
#endif
#ifndef __NR_readlinkat
#if defined(__aarch64__)
#define __NR_readlinkat 78
#elif defined(__arm__)
#define __NR_readlinkat 332
#endif
#endif
#ifndef __NR_statx
#if defined(__aarch64__)
#define __NR_statx 291
#elif defined(__arm__)
#define __NR_statx 397
#endif
#endif
#ifndef __NR_uname
#if defined(__aarch64__)
#define __NR_uname 160
#elif defined(__arm__)
#define __NR_uname 122
#endif
#endif

// Patch207Fix17 classify: xattr reads/writes bypass every
// path redirect (SELinux label / host file metadata) and
// have no profile value, so the whole family answers
// ENOTSUP -- the normal shape on a filesystem without
// xattr support. statx/openat2 answer ENOSYS (pre-kernel
// shape) so callers fall back to the hooked stat/openat
// paths instead of reading real inode/uid or opening
// unredirected. Direct libc calls and syscall() numbers
// classify identically.
static ssize_t xattrRefuse207(const char *what) {
    ALOGE("NativeIOHook: Patch207Fix17 %s blocked ENOTSUP", what);
    errno = ENOTSUP;
    return -1;
}
ssize_t my_getxattr(const char *, const char *, void *, size_t) {
    return xattrRefuse207("getxattr");
}
ssize_t my_lgetxattr(const char *, const char *, void *, size_t) {
    return xattrRefuse207("lgetxattr");
}
ssize_t my_fgetxattr(int, const char *, void *, size_t) {
    return xattrRefuse207("fgetxattr");
}
ssize_t my_listxattr(const char *, char *, size_t) {
    return xattrRefuse207("listxattr");
}
ssize_t my_llistxattr(const char *, char *, size_t) {
    return xattrRefuse207("llistxattr");
}
ssize_t my_flistxattr(int, char *, size_t) {
    return xattrRefuse207("flistxattr");
}
int my_setxattr(const char *, const char *, const void *, size_t, int) {
    return (int) xattrRefuse207("setxattr");
}
int my_lsetxattr(const char *, const char *, const void *, size_t, int) {
    return (int) xattrRefuse207("lsetxattr");
}
int my_fsetxattr(int, const char *, const void *, size_t, int) {
    return (int) xattrRefuse207("fsetxattr");
}
int my_removexattr(const char *, const char *) {
    return (int) xattrRefuse207("removexattr");
}
int my_lremovexattr(const char *, const char *) {
    return (int) xattrRefuse207("lremovexattr");
}
int my_fremovexattr(int, const char *) {
    return (int) xattrRefuse207("fremovexattr");
}
int my_statx(int, const char *, int, unsigned int, void *) {
    ALOGE("NativeIOHook: Patch207Fix17 statx blocked ENOSYS");
    errno = ENOSYS;
    return -1;
}
int my_openat2(int, const char *, void *, size_t) {
    ALOGE("NativeIOHook: Patch207Fix17 openat2 blocked ENOSYS");
    errno = ENOSYS;
    return -1;
}

long my_syscall(long number, ...) {
    va_list ap; va_start(ap, number);
    long a1=va_arg(ap,long),a2=va_arg(ap,long),a3=va_arg(ap,long);
    long a4=va_arg(ap,long),a5=va_arg(ap,long),a6=va_arg(ap,long);
    va_end(ap);
    // Patch210 markers only: log exit/kill syscall numbers,
    // then fall through unchanged (not blocked).
#ifdef __NR_exit_group
    if (number == __NR_exit_group) {
        ALOGE("NativeIOHook: Patch210.NativeExit exit_group code=%ld", a1);
    }
#endif
#ifdef __NR_exit
    if (number == __NR_exit) {
        ALOGE("NativeIOHook: Patch210.NativeExit exit code=%ld", a1);
    }
#endif
#ifdef __NR_kill
    if (number == __NR_kill) {
        ALOGE("NativeIOHook: Patch210.NativeKill pid=%ld sig=%ld", a1, a2);
    }
#endif
#ifdef __NR_tgkill
    if (number == __NR_tgkill) {
        ALOGE("NativeIOHook: Patch210.NativeKill tgkill tid=%ld sig=%ld", a2, a3);
    }
#endif

    // AuditFix NAT-02 (reviewed): route common path syscalls to
    // the hooked libc wrappers so redirect/scope checks apply
    // and own-scope use keeps working, instead of blanket EPERM
    // (which broke native libraries using syscall() directly)
    // or unredirected forwarding (cross-clone rename/unlink).
#ifdef __NR_unlinkat
    if (number == __NR_unlinkat) return my_unlinkat((int) a1, (const char *) a2, (int) a3);
#endif
#ifdef __NR_renameat
    if (number == __NR_renameat) return my_renameat((int) a1, (const char *) a2, (int) a3, (const char *) a4);
#endif
#ifdef __NR_renameat2
    if (number == __NR_renameat2) {
        if (a5 != 0) { errno = EINVAL; return -1; }
        return my_renameat((int) a1, (const char *) a2, (int) a3, (const char *) a4);
    }
#endif
#ifdef __NR_newfstatat
    if (number == __NR_newfstatat) return my_fstatat((int) a1, (const char *) a2, (struct stat *) a3, (int) a4);
#endif
#ifdef __NR_faccessat
    if (number == __NR_faccessat) return my_faccessat((int) a1, (const char *) a2, (int) a3, 0); // kernel faccessat has no flags arg
#endif
#ifdef __NR_faccessat2
    if (number == __NR_faccessat2) return my_faccessat2((int) a1, (const char *) a2, (int) a3, (int) a4);
#endif
#ifdef __NR_mkdirat
    if (number == __NR_mkdirat) return my_mkdirat((int) a1, (const char *) a2, (mode_t) a3);
#endif
#ifdef __NR_getcwd
    if (number == __NR_getcwd) {
        if (a1 == 0 || a2 == 0) { errno = EINVAL; return -1; }
        char *r = my_getcwd((char *) a1, (size_t) a2);
        if (r == nullptr) return -1;
        long len = (long) strlen(r) + 1;
        return len > a2 ? a2 : len;
    }
#endif
#ifdef __NR_truncate
    if (number == __NR_truncate) return my_truncate((const char *) a1, (off_t) a2);
#endif
#ifdef __NR_open
    if (number == __NR_open) return my_open((const char *) a1, (int) a2, (mode_t) a3);
#endif
#ifdef __NR_unlink
    if (number == __NR_unlink) return my_unlink((const char *) a1);
#endif
#ifdef __NR_rename
    if (number == __NR_rename) return my_rename((const char *) a1, (const char *) a2);
#endif
#ifdef __NR_mkdir
    if (number == __NR_mkdir) return my_mkdir((const char *) a1, (mode_t) a2);
#endif
#ifdef __NR_access
    if (number == __NR_access) return my_access((const char *) a1, (int) a2);
#endif
#ifdef __NR_chmod
    if (number == __NR_chmod) return my_chmod((const char *) a1, (mode_t) a2);
#endif
#ifdef __NR_readlink
    if (number == __NR_readlink) return my_readlink((const char *) a1, (char *) a2, (size_t) a3);
#endif
#ifdef __NR_stat64
    if (number == __NR_stat64) return my_stat64((const char *) a1, (struct stat64 *) a2);
#endif
#ifdef __NR_lstat64
    if (number == __NR_lstat64) return my_lstat64((const char *) a1, (struct stat64 *) a2);
#endif
#ifdef __NR_fstatat64
    if (number == __NR_fstatat64) return my_fstatat64((int) a1, (const char *) a2, (struct stat64 *) a3, (int) a4);
#endif
#ifdef __NR_truncate64
    if (number == __NR_truncate64) {
#if defined(__arm__)
        if (a3 != 0) { errno = EFBIG; return -1; }
#endif
        return my_truncate((const char *) a1, (off_t) a2);
    }
#endif

    // Blocked: file-open/exec/ptrace/mount/module/bpf/key
    // paths that bypass every redirect hook, plus ioctl
    // (SIOCGIFHWADDR real MAC), readlinkat (host path
    // disclosure) and statx (real inode/uid) classify-block.
    // Numbers via __NR_ so arm64 and arm32 both match.
    static const long kBlocked[] = {
#ifdef __NR_openat
        __NR_openat,
#endif
        // AuditFix NAT-02 (reviewed): common path syscalls are
        // routed to the hooked wrappers above my_syscall, so
        // own-scope use works redirected; only creation/watch/
        // cwd-changing numbers with no wrapper stay blocked.
#ifdef __NR_symlinkat
        __NR_symlinkat,
#endif
#ifdef __NR_linkat
        __NR_linkat,
#endif
#ifdef __NR_mknodat
        __NR_mknodat,
#endif
#ifdef __NR_chdir
        __NR_chdir,
#endif
#ifdef __NR_fchdir
        __NR_fchdir,
#endif
#ifdef __NR_inotify_add_watch
        __NR_inotify_add_watch,
#endif
#ifdef __NR_fchmodat
        __NR_fchmodat,
#endif
#ifdef __NR_utimensat
        __NR_utimensat,
#endif
        // arm32 legacy variants routed above where a wrapper
        // exists; the rest stay blocked.
#ifdef __NR_symlink
        __NR_symlink,
#endif
#ifdef __NR_link
        __NR_link,
#endif
#ifdef __NR_mknod
        __NR_mknod,
#endif
#ifdef __NR_utime
        __NR_utime,
#endif
#ifdef __NR_utimes
        __NR_utimes,
#endif
#ifdef __NR_openat2
        __NR_openat2,
#endif
#ifdef __NR_ioctl
        __NR_ioctl,
#endif
#ifdef __NR_readlinkat
        __NR_readlinkat,
#endif
#ifdef __NR_statx
        __NR_statx,
#endif
#ifdef __NR_execve
        __NR_execve,
#endif
#ifdef __NR_execveat
        __NR_execveat,
#endif
#ifdef __NR_ptrace
        __NR_ptrace,
#endif
#ifdef __NR_mount
        __NR_mount,
#endif
#ifdef __NR_umount2
        __NR_umount2,
#endif
#ifdef __NR_io_uring_setup
        __NR_io_uring_setup,
#endif
        // Patch203Fix17 + Patch207Fix17: full xattr family
        // classify-block (fd and write/remove variants were
        // missing, so syscall(__NR_fgetxattr) passed).
#ifdef __NR_getxattr
        __NR_getxattr,
#endif
#ifdef __NR_lgetxattr
        __NR_lgetxattr,
#endif
#ifdef __NR_fgetxattr
        __NR_fgetxattr,
#endif
#ifdef __NR_listxattr
        __NR_listxattr,
#endif
#ifdef __NR_llistxattr
        __NR_llistxattr,
#endif
#ifdef __NR_flistxattr
        __NR_flistxattr,
#endif
#ifdef __NR_setxattr
        __NR_setxattr,
#endif
#ifdef __NR_lsetxattr
        __NR_lsetxattr,
#endif
#ifdef __NR_fsetxattr
        __NR_fsetxattr,
#endif
#ifdef __NR_removexattr
        __NR_removexattr,
#endif
#ifdef __NR_lremovexattr
        __NR_lremovexattr,
#endif
#ifdef __NR_fremovexattr
        __NR_fremovexattr,
#endif
#ifdef __NR_io_uring_enter
        __NR_io_uring_enter,
#endif
#ifdef __NR_io_uring_register
        __NR_io_uring_register,
#endif
#ifdef __NR_open_by_handle_at
        __NR_open_by_handle_at,
#endif
#ifdef __NR_name_to_handle_at
        __NR_name_to_handle_at,
#endif
#ifdef __NR_process_vm_readv
        __NR_process_vm_readv,
#endif
#ifdef __NR_process_vm_writev
        __NR_process_vm_writev,
#endif
#ifdef __NR_kexec_load
        __NR_kexec_load,
#endif
#ifdef __NR_init_module
        __NR_init_module,
#endif
#ifdef __NR_finit_module
        __NR_finit_module,
#endif
#ifdef __NR_delete_module
        __NR_delete_module,
#endif
#ifdef __NR_bpf
        __NR_bpf,
#endif
#ifdef __NR_perf_event_open
        __NR_perf_event_open,
#endif
#ifdef __NR_fanotify_init
        __NR_fanotify_init,
#endif
#ifdef __NR_keyctl
        __NR_keyctl,
#endif
#ifdef __NR_add_key
        __NR_add_key,
#endif
#ifdef __NR_request_key
        __NR_request_key,
#endif
#ifdef __NR_lookup_dcookie
        __NR_lookup_dcookie,
#endif
    };
    for (long blocked : kBlocked) {
        if (number == blocked) {
            // Patch207Fix17 errno classify, matching the
            // libc wrappers: xattr ENOTSUP, statx/openat2
            // ENOSYS (fallback shape), everything else
            // EPERM as before.
            int refuseErrno = EPERM;
#if defined(__NR_getxattr) || defined(__NR_lgetxattr) \
        || defined(__NR_fgetxattr) || defined(__NR_listxattr) \
        || defined(__NR_llistxattr) || defined(__NR_flistxattr) \
        || defined(__NR_setxattr) || defined(__NR_lsetxattr) \
        || defined(__NR_fsetxattr) || defined(__NR_removexattr) \
        || defined(__NR_lremovexattr) || defined(__NR_fremovexattr)
            if (false
#ifdef __NR_getxattr
                    || number == __NR_getxattr
#endif
#ifdef __NR_lgetxattr
                    || number == __NR_lgetxattr
#endif
#ifdef __NR_fgetxattr
                    || number == __NR_fgetxattr
#endif
#ifdef __NR_listxattr
                    || number == __NR_listxattr
#endif
#ifdef __NR_llistxattr
                    || number == __NR_llistxattr
#endif
#ifdef __NR_flistxattr
                    || number == __NR_flistxattr
#endif
#ifdef __NR_setxattr
                    || number == __NR_setxattr
#endif
#ifdef __NR_lsetxattr
                    || number == __NR_lsetxattr
#endif
#ifdef __NR_fsetxattr
                    || number == __NR_fsetxattr
#endif
#ifdef __NR_removexattr
                    || number == __NR_removexattr
#endif
#ifdef __NR_lremovexattr
                    || number == __NR_lremovexattr
#endif
#ifdef __NR_fremovexattr
                    || number == __NR_fremovexattr
#endif
                    ) {
                refuseErrno = ENOTSUP;
            }
#endif
#ifdef __NR_statx
            if (number == __NR_statx) refuseErrno = ENOSYS;
#endif
#ifdef __NR_openat2
            if (number == __NR_openat2) refuseErrno = ENOSYS;
#endif
            // Patch220Fix2: sample log only, block same.
            {
                static std::atomic<int> s220Counts[512] = {};
                int c220 = (number >= 0 && number < 512)
                        ? ++s220Counts[number] : 1;
                if (c220 == 1 || c220 == 10 || c220 == 50
                        || c220 == 100 || c220 == 500
                        || c220 % 1000 == 0) {
                    ALOGE("NativeIOHook: Patch220Fix2 syscall "
                          "%ld blocked errno=%d count=%d",
                          number, refuseErrno, c220);
                }
            }
            errno = refuseErrno;
            return -1;
        }
    }
#ifdef __NR_uname
    if (number == __NR_uname) {
        struct Uts { char sysname[65]; char nodename[65];
            char release[65]; char version[65];
            char machine[65]; char domainname[65]; };
        Uts *u = (Uts*)(uintptr_t)a1;
        if (u == nullptr) { errno = EFAULT; return -1; }
        memset(u, 0, sizeof(*u));
        strncpy(u->sysname, "Linux", 64);
        strncpy(u->nodename, "localhost", 64);
        strncpy(u->release, "5.15.94-android13-8", 64);
        strncpy(u->version, "#1 SMP PREEMPT", 64);
#if defined(__aarch64__)
        strncpy(u->machine, "aarch64", 64);
#elif defined(__arm__)
        strncpy(u->machine, "armv7l", 64);
#else
        strncpy(u->machine, "unknown", 64);
#endif
        return 0;
    }
#endif
    if (real_syscall_fn == nullptr) { errno = ENOSYS; return -1; }
    return real_syscall_fn(number, a1, a2, a3, a4, a5, a6);
}

void *my_dlsym(void *handle, const char *name);
void *my_dlvsym(void *handle, const char *name,
                const char *version);

struct HookEntry {
    const char *name;
    void *hook;
    void **real;
};

HookEntry g_entries[] = {
        {"open",         (void *) my_open,         (void **) &real_open},
        {"openat",       (void *) my_openat,       (void **) &real_openat},
        {"__open_2",     (void *) my___open_2,     (void **) &real___open_2},
        {"__openat_2",   (void *) my___openat_2,   (void **) &real___openat_2},
        // Patch 26: __openat 汇合点 + 其余 open 路径 + 返回路径改写
        {"__openat",     (void *) my___openat,     (void **) &real___openat},
        {"__open",       (void *) my___open,       (void **) &real___open},
        {"creat",        (void *) my_creat,        (void **) &real_creat},
        {"creat64",      (void *) my_creat,        (void **) &real_creat64},
        {"freopen",      (void *) my_freopen,      (void **) &real_freopen},
        {"readlink",     (void *) my_readlink,     (void **) &real_readlink},
        {"readlinkat",   (void *) my_readlinkat,   (void **) &real_readlinkat},
        {"getcwd",       (void *) my_getcwd,       (void **) &real_getcwd},
        {"__getcwd",     (void *) my_getcwd,       (void **) &real___getcwd},
        {"fopen",        (void *) my_fopen,        (void **) &real_fopen},
        {"mkdir",        (void *) my_mkdir,        (void **) &real_mkdir},
        {"mkdirat",      (void *) my_mkdirat,      (void **) &real_mkdirat},
        {"access",       (void *) my_access,       (void **) &real_access},
        {"faccessat",    (void *) my_faccessat,    (void **) &real_faccessat},
        {"fstatat",      (void *) my_fstatat,      (void **) &real_fstatat},
        {"fstatat64",    (void *) my_fstatat64,    (void **) &real_fstatat64},
        {"unlink",       (void *) my_unlink,       (void **) &real_unlink},
        {"unlinkat",     (void *) my_unlinkat,     (void **) &real_unlinkat},
        {"rename",       (void *) my_rename,       (void **) &real_rename},
        {"renameat",     (void *) my_renameat,     (void **) &real_renameat},
        {"rmdir",        (void *) my_rmdir,        (void **) &real_rmdir},
        {"remove",       (void *) my_remove,       (void **) &real_remove},
        {"chmod",        (void *) my_chmod,        (void **) &real_chmod},
        {"truncate",     (void *) my_truncate,     (void **) &real_truncate},
        {"opendir",      (void *) my_opendir,      (void **) &real_opendir},
        {"dlopen",           (void *) my_dlopen,             (void **) &real_dlopen},
        {"android_dlopen_ext", (void *) my_android_dlopen_ext, (void **) &real_android_dlopen_ext},
        {"open64",           (void *) my_open,               (void **) &real_open64},
        {"openat64",         (void *) my_openat,             (void **) &real_openat64},
        {"stat",             (void *) my_stat,               (void **) &real_stat},
        {"lstat",            (void *) my_lstat,              (void **) &real_lstat},
        {"lstat64",          (void *) my_lstat64,            (void **) &real_lstat64},
        {"stat64",           (void *) my_stat64,             (void **) &real_stat64},
        {"fstat",            (void *) my_fstat,              (void **) &real_fstat},
        {"fstat64",          (void *) my_fstat64,            (void **) &real_fstat64},
        {"faccessat2",       (void *) my_faccessat2,         (void **) &real_faccessat2},
        // Patch 49: ioctl (SIOCGIFHWADDR — real Wi-Fi MAC) + getifaddrs.
        {"ioctl",            (void *) my_ioctl,              (void **) &real_ioctl},
        {"getifaddrs",       (void *) my_getifaddrs,         (void **) &real_getifaddrs},
        // Patch 51: netlink (RTM_GETLINK — real MAC/IP without ioctl).
        // socket() only tags NETLINK_ROUTE fds; sendmsg/sendto/recvmsg/
        // recv only ever log on those fds (re-verified with getsockopt
        // SO_DOMAIN at log time), so TCP/UDP traffic never logs.
        {"socket",           (void *) my_socket,             (void **) &real_socket},
        {"sendmsg",          (void *) my_sendmsg,            (void **) &real_sendmsg},
        {"sendto",           (void *) my_sendto,             (void **) &real_sendto},
        {"recvmsg",          (void *) my_recvmsg,            (void **) &real_recvmsg},
        {"recv",             (void *) my_recv,               (void **) &real_recv},
        {"recvfrom",         (void *) my_recvfrom,           (void **) &real_recvfrom},
        // Patch242: Chromium TCP write is send(); Dart/other
        // stacks write/writev/readv. Same GOT patcher; the
        // dlsym closure above returns these too.
        {"send",             (void *) my_send242,            (void **) &real_send242},
        {"write",            (void *) my_write242,           (void **) &real_write242},
        {"writev",           (void *) my_writev242,          (void **) &real_writev242},
        {"readv",            (void *) my_readv242,           (void **) &real_readv242},
        // Patch 52: connect() — TCP/UDP destination IP:port, log-only.
        // Same GOT patcher; coverage line carries conn=N.
        {"connect",          (void *) my_connect,            (void **) &real_connect},
        // Patch 55: getaddrinfo() — DNS hostname -> first resolved IP,
        // log-only. Same GOT patcher; coverage line carries dns=N.
        {"getaddrinfo",      (void *) my_getaddrinfo,        (void **) &real_getaddrinfo},
        // Patch234: per-network getaddrinfo (same relink) + raw
        // netd DnsResolver markers (log-only). Same GOT patcher;
        // the my_dlsym closure returns these wrappers too.
        {"android_getaddrinfofornetwork", (void *) my_android_getaddrinfofornetwork, (void **) &real_android_getaddrinfofornetwork},
        {"android_res_nsend",  (void *) my_android_res_nsend,  (void **) &real_android_res_nsend},
        {"android_res_nquery", (void *) my_android_res_nquery, (void **) &real_android_res_nquery},
        // Patch 72: statvfs()/statvfs64() — profile-based storage
        // totals for in-scope paths only (see the Patch 72 block
        // after my_getaddrinfo). Same GOT patcher; coverage line
        // carries statvfs=N (both symbols' slot sum).
        {"statvfs",          (void *) my_statvfs,            (void **) &real_statvfs},
        {"statvfs64",        (void *) my_statvfs64,          (void **) &real_statvfs64},
        // Patch 129: native read capture (cpuinfo/cpufreq)
        // plus fd-lifetime calls. Log-only; the read result
        // and errno pass through untouched.
        {"read",             (void *) my_read,               (void **) &real_read},
        {"pread",            (void *) my_pread,              (void **) &real_pread},
        {"pread64",          (void *) my_pread64,            (void **) &real_pread64},
        {"fread",            (void *) my_fread,              (void **) &real_fread},
        {"fgets",            (void *) my_fgets,              (void **) &real_fgets},
        {"close",            (void *) my_close,              (void **) &real_close},
        {"fclose",           (void *) my_fclose,             (void **) &real_fclose},
        {"dup",              (void *) my_dup,                (void **) &real_dup},
        {"dup2",             (void *) my_dup2,               (void **) &real_dup2},
        {"dup3",             (void *) my_dup3,               (void **) &real_dup3},
        // Patch 147: native exec family (see execBlocked).
        {"execve",           (void *) my_execve,             (void **) &real_execve},
        {"execv",            (void *) my_execv,              (void **) &real_execv},
        {"execvp",           (void *) my_execvp,             (void **) &real_execvp},
        {"execvpe",          (void *) my_execvpe,            (void **) &real_execvpe},
        {"execl",            (void *) my_execl,              (void **) &real_execl},
        {"execlp",           (void *) my_execlp,             (void **) &real_execlp},
        {"execle",           (void *) my_execle,             (void **) &real_execle},
        {"fexecve",          (void *) my_fexecve,            (void **) &real_fexecve},
        {"posix_spawn",      (void *) my_posix_spawn,        (void **) &real_posix_spawn},
        {"posix_spawnp",     (void *) my_posix_spawnp,       (void **) &real_posix_spawnp},
        {"system",           (void *) my_system,             (void **) &real_system},
        {"popen",            (void *) my_popen,              (void **) &real_popen},
        // Patch 153: dlsym/dlvsym symbol-resolution closure.
        {"syscall",          (void *) my_syscall,            (void **) &real_syscall_fn},
        // Patch207Fix17: xattr/statx/openat2 libc classify
        // (dlsym closure above returns these hooks too).
        {"getxattr",         (void *) my_getxattr,           (void **) &real_getxattr},
        {"lgetxattr",        (void *) my_lgetxattr,          (void **) &real_lgetxattr},
        {"fgetxattr",        (void *) my_fgetxattr,          (void **) &real_fgetxattr},
        {"listxattr",        (void *) my_listxattr,          (void **) &real_listxattr},
        {"llistxattr",       (void *) my_llistxattr,         (void **) &real_llistxattr},
        {"flistxattr",       (void *) my_flistxattr,         (void **) &real_flistxattr},
        {"setxattr",         (void *) my_setxattr,           (void **) &real_setxattr},
        {"lsetxattr",        (void *) my_lsetxattr,          (void **) &real_lsetxattr},
        {"fsetxattr",        (void *) my_fsetxattr,          (void **) &real_fsetxattr},
        {"removexattr",      (void *) my_removexattr,        (void **) &real_removexattr},
        {"lremovexattr",     (void *) my_lremovexattr,       (void **) &real_lremovexattr},
        {"fremovexattr",     (void *) my_fremovexattr,       (void **) &real_fremovexattr},
        {"statx",            (void *) my_statx,              (void **) &real_statx},
        {"openat2",          (void *) my_openat2,            (void **) &real_openat2},
        {"dlsym",            (void *) my_dlsym,              (void **) &real_dlsym},
        {"dlvsym",           (void *) my_dlvsym,             (void **) &real_dlvsym},
};

// Patch 153: dlsym bypass closure. A guest library resolving
// execve/open/system by dlsym got the real libc function,
// skipping every GOT hook. Return our hook for any symbol in
// the table; everything else resolves normally.
void *my_dlsym(void *handle, const char *name) {
    if (name != nullptr) {
        for (size_t i = 0;
             i < sizeof(g_entries) / sizeof(g_entries[0]); i++) {
            if (strcmp(name, g_entries[i].name) == 0) {
                return g_entries[i].hook;
            }
        }
    }
    if (real_dlsym == nullptr) return nullptr;
    return real_dlsym(handle, name);
}

void *my_dlvsym(void *handle, const char *name,
                const char *version) {
    if (name != nullptr) {
        for (size_t i = 0;
             i < sizeof(g_entries) / sizeof(g_entries[0]); i++) {
            if (strcmp(name, g_entries[i].name) == 0) {
                return g_entries[i].hook;
            }
        }
    }
    if (real_dlvsym == nullptr) return nullptr;
    return real_dlvsym(handle, name, version);
}

// Patch 49: GOT slots rewritten per g_entries symbol, for BoxCore's
// HookHealth verdict (OK = real resolved; the count is only how many
// importing /data libs were seen at install — later dlopen rescans
// patch new libs, so 0 at install is not a failure). Incremented in
// hookCallback next to writeGotEntry; already-patched libs are skipped
// by the sentinel cache, so a slot is normally counted once.
// Patch 50: atomic (the JNI coverage accessor reads these without
// holding g_installMutex) + install-time snapshot below, so the
// export can show "install-time: N" next to the live total.
static std::atomic<int> g_entryPatchCounts[sizeof(g_entries) / sizeof(g_entries[0])] = {};
// Patch 77: per-library patch log for the four Mako black-screen
// symbols (mkdir/mkdirat/lstat64/fstatat64). The aggregate counters
// cannot answer "did the slot land in libflutter.so?" — #28's
// "mkdirat slots patched: 0 total" at install-time vs "mkdir=1" in
// a later coverage line proved the aggregates are unreadable
// without the lib name. One entry per (lib, symbol), recorded in
// hookCallback when the slot is patched, flushed as LiveTrace
// lines (api NativeIO.patchlib, value "<basename> <symbol>") after
// the scan in doInstallLocked. ALOGD was REJECTED for this:
// Diagnostics #28 contains zero "NativeIOHook:" logcat lines, so
// an ALOGD line would never reach the export. Bounded: 128 entries
// max (one per lib per symbol — a lib has at most one GOT slot per
// symbol, and the sentinel cache skips already-patched libs, so
// re-patching only happens after dlclose). Recording runs inside
// dl_iterate_phdr (linker lock held): only strcmp + a bounded
// vector push_back, no JNI, no file I/O — the flush does the JNI,
// outside the scan.
static std::vector<std::string> g_patchLibLog;
static size_t s_patchLibFlushed = 0;
static const size_t kPatchLibLogMax = 256;  // Patch 111: MAC-path symbols added

// Patch 77: record one (lib, symbol) patch event. Only the four
// symbols above; anything else returns before allocating. The lib
// name is the basename only ("/data/app/.../lib/arm64/libflutter.so"
// -> "libflutter.so") so the LiveTrace value stays short.
static void recordPatchLib(const char *path, const char *symbol) {
    if (path == nullptr || symbol == nullptr) return;
    if (strcmp(symbol, "mkdir") != 0 && strcmp(symbol, "mkdirat") != 0 &&
        strcmp(symbol, "lstat64") != 0 && strcmp(symbol, "fstatat64") != 0 &&
        // Patch 111 item 1: the MAC-path symbols — per-lib proof
        // for the slot investigation (aggregate counts alone
        // cannot say whether the slot landed in libflutter.so /
        // the Agora lib or only in a small helper lib).
        strcmp(symbol, "ioctl") != 0 &&
        strcmp(symbol, "getifaddrs") != 0 &&
        strcmp(symbol, "sendmsg") != 0 &&
        strcmp(symbol, "recvmsg") != 0 &&
        strcmp(symbol, "recvfrom") != 0 &&
        // Patch234: DNS/connect symbols — per-lib proof of WHICH
        // lib (e.g. libmonochrome) took the slot; aggregate dns=N
        // alone cannot say whether Chromium itself is covered.
        strcmp(symbol, "getaddrinfo") != 0 &&
        strcmp(symbol, "android_getaddrinfofornetwork") != 0 &&
        strcmp(symbol, "android_res_nsend") != 0 &&
        strcmp(symbol, "android_res_nquery") != 0 &&
        strcmp(symbol, "connect") != 0 &&
        // Patch242: which lib took the send/write slots is
        // the whole question log __24 left open.
        strcmp(symbol, "send") != 0 &&
        strcmp(symbol, "sendto") != 0 &&
        strcmp(symbol, "recv") != 0 &&
        strcmp(symbol, "read") != 0 &&
        strcmp(symbol, "close") != 0 &&
        strcmp(symbol, "socket") != 0 &&
        strcmp(symbol, "dup") != 0 &&
        strcmp(symbol, "write") != 0 &&
        strcmp(symbol, "writev") != 0 &&
        strcmp(symbol, "readv") != 0) {
        return;
    }
    const char *base = strrchr(path, '/');
    base = base != nullptr ? base + 1 : path;
    std::string entry = std::string(base) + " " + symbol;
    for (size_t i = 0; i < g_patchLibLog.size(); ++i) {
        if (g_patchLibLog[i] == entry) return;  // already logged
    }
    if (g_patchLibLog.size() >= kPatchLibLogMax) return;
    g_patchLibLog.push_back(entry);
}
// Per-symbol counts right after the FIRST install() scan finished.
// Written once, under g_installMutex, before s_installRan is stored
// (release) — readers that see s_installRan==true (acquire) see the
// finished snapshot.
static int g_entryPatchCountsAtInstall[sizeof(g_entries) / sizeof(g_entries[0])] = {};

// Patch 50: bases of libs that passed the path filter but had no
// usable dynamic section (hookCallback's dyn==nullptr path). Counted
// once per base (a lib that fails once would otherwise be re-counted
// on every rescan). Written only under g_installMutex (hookCallback
// always runs under it, via doInstallLocked).
static std::vector<uintptr_t> g_skippedLibBases;

// Patch 78: number of .dynsym entries for one lib — the bound a
// relocation scan must check a symbol index against. DT_SYMTAB has
// no length tag, so it is derived, in order:
//   (a) the .dynsym -> .dynstr layout distance (the Android linker
//       lays .dynsym before .dynstr): an UPPER bound. It may exceed
//       the true count — libflutter.so: layout 618 vs true 553
//       (.gnu.version/.gnu.version_r/.gnu.hash sit between them) —
//       but the region [symtab, strtab) is mapped file bytes, so an
//       index below it can only read a garbage name, never fault;
//       the st_name < strsz check and the g_entries name match still
//       stand between a garbage name and any GOT write.
//   (b) DT_HASH nchain: exact when present.
//   (c) DT_GNU_HASH bucket/chain walk: the highest hashed index + 1.
//       Exact for libflutter.so (553 == its 553 .dynsym entries,
//       verified against the phone's libflutter.so with readelf),
//       but it can UNDERCOUNT trailing undefined symbols (they are
//       not hashed), so it only ever RAISES the layout bound, never
//       lowers it.
// Returns 0 when nothing could be derived — the caller then keeps
// the old strsz guard (never worse than Patch 77). All inputs are
// ABSOLUTE addresses (0 = absent); symtab/strtab are used only for
// the layout distance, never dereferenced here.
static size_t dynSymCount(uintptr_t symtabAddr, uintptr_t strtabAddr,
                          uintptr_t gnuHashAddr, uintptr_t sysvHashAddr) {
    size_t count = 0;
    if (strtabAddr > symtabAddr) {
        size_t layout = static_cast<size_t>(
                (strtabAddr - symtabAddr) / sizeof(ElfW(Sym)));
        if (layout > 0 && layout <= (1u << 20)) count = layout;
    }
    if (sysvHashAddr != 0) {
        const uint32_t *h = reinterpret_cast<const uint32_t *>(sysvHashAddr);
        uint32_t nchain = h[1];
        if (nchain > 0 && nchain <= (1u << 20) && nchain > count) {
            count = nchain;
        }
    }
    if (gnuHashAddr != 0) {
        const uint32_t *h = reinterpret_cast<const uint32_t *>(gnuHashAddr);
        uint32_t nbuckets = h[0];
        uint32_t symoffset = h[1];
        uint32_t bloomSize = h[2];
        if (nbuckets > 0 && nbuckets <= 65536 && symoffset <= (1u << 20) &&
            bloomSize <= 65536) {
            const ElfW(Addr) *bloom =
                    reinterpret_cast<const ElfW(Addr) *>(h + 4);
            const uint32_t *buckets =
                    reinterpret_cast<const uint32_t *>(bloom + bloomSize);
            const uint32_t *chains = buckets + nbuckets;
            size_t highest = symoffset;
            size_t steps = 0;
            bool ok = true;
            for (uint32_t b = 0; b < nbuckets && ok; ++b) {
                uint32_t idx = buckets[b];
                if (idx < symoffset) continue;
                while (true) {
                    if (++steps > (1u << 20) || idx >= (1u << 20)) {
                        ok = false;  // corrupt table — ignore this source
                        break;
                    }
                    if (static_cast<size_t>(idx) + 1 > highest) {
                        highest = static_cast<size_t>(idx) + 1;
                    }
                    // Patch 79: bound the chain read by the dynsym count
                    // already derived above (layout upper bound / DT_HASH
                    // nchain are exact). A corrupt chain whose terminator
                    // bit never sets would otherwise walk idx up to ~1M
                    // and read up to ~4 MB past the chains array — past a
                    // small lib's mapping (SIGSEGV in the install thread).
                    // A genuine hashed index is always < the true dynsym
                    // count, so idx >= count means corrupt. When count == 0
                    // the GNU walk is the only source — keep the step cap
                    // and accept the residual risk.
                    if (count != 0 && static_cast<size_t>(idx) >= count) {
                        ok = false;  // corrupt table — ignore this source
                        break;
                    }
                    if ((chains[idx - symoffset] & 1u) != 0) break;
                    ++idx;
                }
            }
            if (ok && highest > count) count = highest;
        }
    }
    return count;
}

// resolveRemaining: 通过 dlsym 兜底填充仍未解析的 real 指针
static void *g_foundLoaderDlopen;
static void *g_foundLoaderDlopenExt;

// __loader_* 不在应用可见的符号搜索组里（dlsym 拿不到），但 libdl 自身是
// BIND_NOW：它的重定位表里就存着这两个函数的最终地址。用 dladdr 拿到 libdl
// 的加载基址后解析内存中的 ELF，把 GOT 槽里的地址读出来。
void scanLoaderSymbolsInLibdl(uintptr_t base) {
    auto *ehdr = reinterpret_cast<const ElfW(Ehdr) *>(base);
    if (ehdr->e_phoff == 0 || ehdr->e_phnum == 0 || ehdr->e_phnum > 128) return;
    auto *phdr = reinterpret_cast<const ElfW(Phdr) *>(base + ehdr->e_phoff);
    ElfW(Dyn) *dyn = nullptr;
    size_t dynMaxEntries = 0;
    for (int i = 0; i < ehdr->e_phnum; ++i) {
        if (phdr[i].p_type == PT_DYNAMIC) {
            dyn = reinterpret_cast<ElfW(Dyn) *>(base + phdr[i].p_vaddr);
            dynMaxEntries = phdr[i].p_memsz / sizeof(ElfW(Dyn));
            break;
        }
    }
    if (dyn == nullptr || dynMaxEntries == 0 || dynMaxEntries > 65536) return;

    ElfW(Addr) jmprel = 0, rela = 0, symtab = 0, strtab = 0;
    ElfW(Addr) gnuHash = 0, sysvHash = 0;  // Patch 78: dynSymCount sources
    size_t pltrelsz = 0, relasz = 0, strsz = 0;
    size_t scanned = 0;
    for (ElfW(Dyn) *d = dyn; scanned < dynMaxEntries; ++d, ++scanned) {
        ElfW(Sxword) tag = d->d_tag;
        if (tag == DT_NULL) break;
        switch (tag) {
            case DT_JMPREL: jmprel = d->d_un.d_ptr; break;
            case DT_PLTRELSZ: pltrelsz = d->d_un.d_val; break;
            case NIOH_DT_REL: rela = d->d_un.d_ptr; break;
            case NIOH_DT_RELSZ: relasz = d->d_un.d_val; break;
            case DT_SYMTAB: symtab = d->d_un.d_ptr; break;
            case DT_STRTAB: strtab = d->d_un.d_ptr; break;
            case DT_STRSZ: strsz = d->d_un.d_val; break;
            case DT_GNU_HASH: gnuHash = d->d_un.d_ptr; break;
            case DT_HASH: sysvHash = d->d_un.d_ptr; break;
            default: break;
        }
    }
    if ((jmprel == 0 && rela == 0) || symtab == 0 || strtab == 0) return;

    auto abs = [&](ElfW(Addr) v) -> uintptr_t {
        return v >= base ? static_cast<uintptr_t>(v) : base + static_cast<uintptr_t>(v);
    };
    auto *syms = reinterpret_cast<ElfW(Sym) *>(abs(symtab));
    auto *strs = reinterpret_cast<const char *>(abs(strtab));

    // Patch 78: .dynsym entry count for the index bound below (0
    // keeps the old strsz guard — see dynSymCount).
    size_t symCount = dynSymCount(abs(symtab), abs(strtab),
                                  gnuHash != 0 ? abs(gnuHash) : 0,
                                  sysvHash != 0 ? abs(sysvHash) : 0);

    auto scan = [&](uintptr_t relAddr, size_t totalBytes) {
        if (totalBytes == 0 || totalBytes > 4 * 1024 * 1024) return;
        size_t count = totalBytes / sizeof(NiohRel);
        auto *entries = reinterpret_cast<NiohRel *>(relAddr);
        for (size_t i = 0; i < count; ++i) {
            uint32_t type = NIOH_R_TYPE(entries[i].r_info);
            if (type != NIOH_R_JUMP_SLOT && type != NIOH_R_GLOB_DAT) continue;
            uint32_t symIdx = NIOH_R_SYM(entries[i].r_info);
            // Patch 78: the index bound is the .dynsym count (see
            // dynSymCount), NOT strsz — the old check compared a
            // symtab offset (symIdx * 24) against the STRING table
            // size and silently skipped every symbol past it.
            // Falls back to the old guard when no count was derived.
            if (symCount != 0) {
                if (symIdx >= symCount) continue;
            } else {
                uint64_t symOff = static_cast<uint64_t>(symIdx) * sizeof(ElfW(Sym));
                if (strsz == 0 || symOff >= strsz) continue;
            }
            if (syms[symIdx].st_name >= strsz) continue;
            const char *nm = strs + syms[symIdx].st_name;
            void **slot = reinterpret_cast<void **>(base + entries[i].r_offset);
            if (*slot == nullptr) continue;
            if (g_foundLoaderDlopen == nullptr && strcmp(nm, "__loader_dlopen") == 0) {
                g_foundLoaderDlopen = *slot;
            } else if (g_foundLoaderDlopenExt == nullptr && strcmp(nm, "__loader_android_dlopen_ext") == 0) {
                g_foundLoaderDlopenExt = *slot;
            }
        }
    };
    if (jmprel != 0 && pltrelsz > 0) scan(abs(jmprel), pltrelsz);
    if (rela != 0 && relasz > 0) scan(abs(rela), relasz);
}

void *resolveLoaderSymbol(const char *name) {
    void *fn = dlsym(RTLD_DEFAULT, name);
    if (fn != nullptr) return fn;
    if (g_foundLoaderDlopen == nullptr && g_foundLoaderDlopenExt == nullptr) {
        void *anchor = dlsym(RTLD_DEFAULT, "dlopen");
        Dl_info di{};
        if (anchor != nullptr && dladdr(anchor, &di) != 0 && di.dli_fbase != nullptr) {
            scanLoaderSymbolsInLibdl(reinterpret_cast<uintptr_t>(di.dli_fbase));
        }
        ALOGD("NativeIOHook: libdl scan dlopen=%p ext=%p", g_foundLoaderDlopen, g_foundLoaderDlopenExt);
    }
    if (strcmp(name, "__loader_dlopen") == 0) return g_foundLoaderDlopen;
    return g_foundLoaderDlopenExt;
}

void resolveRealsViaDlsym() {
    for (auto &e: g_entries) {
        if (*e.real == nullptr) {
            *e.real = dlsym(RTLD_DEFAULT, e.name);
        }
    }
    if (real_loader_dlopen == nullptr) {
        real_loader_dlopen = reinterpret_cast<void *(*)(const char *, int, const void *)>(
                resolveLoaderSymbol("__loader_dlopen"));
    }
    if (real_loader_android_dlopen_ext == nullptr) {
        real_loader_android_dlopen_ext =
                reinterpret_cast<void *(*)(const char *, int, const android_dlextinfo *, const void *)>(
                        resolveLoaderSymbol("__loader_android_dlopen_ext"));
    }
    ALOGD("NativeIOHook: loader dlopen resolver %s, ext resolver %s",
          real_loader_dlopen != nullptr ? "ok" : "missing",
          real_loader_android_dlopen_ext != nullptr ? "ok" : "missing");
}

// ---------------------------------------------------------------------------
// 已处理库缓存。重扫（每次 dlopen 后触发）必须只解析新出现的库，否则大应用
// 启动期会成百次重复解析全部库。base+path 命中且哨兵 GOT 槽仍指向包装函数
// 时跳过；库被 dlclose 后重定位会把 GOT 还原，此时哨兵失效，自然触发重补。
// ---------------------------------------------------------------------------

struct PatchedLib {
    uintptr_t base;
    std::string path;
    uintptr_t sentinelGot;    // 第一个被改写的 GOT 槽地址；0 表示该库无命中符号
    void *sentinelValue;      // 写入哨兵槽的包装函数指针
};

std::vector<PatchedLib> g_patchedLibs;

PatchedLib *findPatched(uintptr_t base) {
    for (auto &p: g_patchedLibs) {
        if (p.base == base) return &p;
    }
    return nullptr;
}

void upsertPatched(uintptr_t base, const std::string &path, uintptr_t sentinelGot, void *sentinelValue) {
    PatchedLib *p = findPatched(base);
    if (p == nullptr) {
        PatchedLib n{};
        n.base = base;
        n.path = path;
        n.sentinelGot = sentinelGot;
        n.sentinelValue = sentinelValue;
        g_patchedLibs.push_back(n);
        return;
    }
    p->path = path;
    p->sentinelGot = sentinelGot;
    p->sentinelValue = sentinelValue;
}

// ---------------------------------------------------------------------------
// 目标库筛选
// ---------------------------------------------------------------------------

bool isDataLibPath(const char *path) {
    // 只补丁应用/模块自己的库（都在 /data 下）；系统库保持原行为
    if (path == nullptr || path[0] == '\0') return false;
    if (strncmp(path, "/data/", 6) != 0) return false;
    if (strstr(path, "libblackbox.so") != nullptr) return false;
    return true;
}

// System.loadLibrary 的实际 dlopen 发生在 libart/libnativeloader 里（不在
// /data 下，上面的全量补丁不会碰它们）。对这两个库只补 dlopen 家族符号，
// 让每次库加载完成都触发一次对新库的补丁。注意不能在 Java 层挂
// System.loadLibrary：Runtime.loadLibrary0 按调用者类解析库名空间，挂掉
// 之后库会被放进 BOOT 名空间导致 dlopen failed。
bool isDlopenOnlyLibPath(const char *path) {
    if (path == nullptr || path[0] == '\0') return false;
    if (strncmp(path, "/apex/com.android.art/", 22) != 0) return false;
    return strstr(path, "/libart.so") != nullptr ||
           strstr(path, "/libnativeloader.so") != nullptr;
}

// ---------------------------------------------------------------------------
// dl_iterate_phdr 遍历补丁
// ---------------------------------------------------------------------------

// GOT 页改写后不再恢复 RELRO 只读：恢复纯属加固，而判断原页属性需要解析
// maps；保持可写对功能无影响（bionic 默认 BIND_NOW，没有延迟绑定回写）
void writeGotEntry(void **got, void *hook) {
    long pageSize = sysconf(_SC_PAGESIZE);
    uintptr_t page = reinterpret_cast<uintptr_t>(got) & ~static_cast<uintptr_t>(pageSize - 1);
    mprotect(reinterpret_cast<void *>(page), static_cast<size_t>(pageSize), PROT_READ | PROT_WRITE);
    *got = hook;
}

struct ScanCounters {
    int processed;
    int newLibs;
};

// ---------------------------------------------------------------------------
// libxposed 102 native 模块的命名 hook 表。模块经 hook_func(func, replace,
// backup) 请求 hook 任意导出函数（典型如 kill/_exit/exit/raise/abort），
// func 是模块 so 解析到的函数地址，dladdr 反查导出符号名后对 /data 下所有
// 库（含后续加载）改写 GOT。与 inline hook 不同，只影响经各自 PLT/GOT 的
// 调用方——游戏 so 内的调用均可覆盖，libc 内部调用不受影响。
// 加锁顺序恒为 installMutex -> 命名表锁；扫描路径只拿命名表锁。
// ---------------------------------------------------------------------------
struct NamedHook {
    std::string name;
    void *replace;
    void *real;
    bool active;
};

std::vector<NamedHook> g_namedHooks;
std::mutex g_namedHooksMutex;

NamedHook *findNamedHookLocked(const char *name) {
    for (auto &mh: g_namedHooks) {
        if (mh.name == name) return &mh;
    }
    return nullptr;
}

void applyNamedHooks(const char *nm, uintptr_t base, ElfW(Addr) gotOffset) {
    std::lock_guard<std::mutex> lock(g_namedHooksMutex);
    for (auto &mh: g_namedHooks) {
        if (mh.name != nm) continue;
        void **got = reinterpret_cast<void **>(base + gotOffset);
        if (!mh.active) {
            // 已 unhook：把此前指向 replace 的槽恢复为真实函数
            if (*got == mh.replace) writeGotEntry(got, mh.real);
        } else if (*got != mh.replace) {
            writeGotEntry(got, mh.replace);
        }
        break;
    }
}

// ---------------------------------------------------------------------------
// Patch253: libalog.so only. Every appender_open SIGSEGV in the logs faults
// at exactly (heap buffer + 153600): the 150 KiB log buffer is on the heap
// and gets overrun. Hand that one allocation out zero-filled, so the buffer
// never starts with stale heap bytes. Every other size and every other
// library is untouched. Markers go straight to logcat (they survive a crash).
// ---------------------------------------------------------------------------
static const size_t kAlogBuf253 = 150 * 1024;
static void *(*real_malloc253)(size_t) = nullptr;
static void *(*real_znam253)(size_t) = nullptr;
static void *(*real_znwm253)(size_t) = nullptr;

static void *alogAlloc253(size_t n, void *(*real)(size_t), const char *via) {
    if (n != kAlogBuf253) return real(n);
    void *p = calloc(1, n);
    __android_log_print(ANDROID_LOG_ERROR, "Patch253",
                        "Patch253.AlogBuf zeroed via=%s size=%zu ok=%d",
                        via, n, p != nullptr ? 1 : 0);
    return p != nullptr ? p : real(n);
}
static void *my_malloc253(size_t n) { return alogAlloc253(n, real_malloc253, "malloc"); }
static void *my_znam253(size_t n) { return alogAlloc253(n, real_znam253, "new[]"); }
static void *my_znwm253(size_t n) { return alogAlloc253(n, real_znwm253, "new"); }

// true = this import was one of the allocators and is now wrapped.
static bool patchAlog253(const char *nm, void **got) {
    void *hook = nullptr;
    void *(**real)(size_t) = nullptr;
    if (strcmp(nm, "malloc") == 0) {
        hook = (void *) my_malloc253; real = &real_malloc253;
    } else if (strcmp(nm, "_Znam") == 0) {
        hook = (void *) my_znam253; real = &real_znam253;
    } else if (strcmp(nm, "_Znwm") == 0) {
        hook = (void *) my_znwm253; real = &real_znwm253;
    } else {
        return false;
    }
    if (*got != hook && *got != nullptr) {
        *real = reinterpret_cast<void *(*)(size_t)>(*got);
        writeGotEntry(got, hook);
    }
    return true;
}

// dl_iterate_phdr 回调，全程持有 linker 锁，可安全读写目标库内存
int hookCallback(struct dl_phdr_info *info, size_t, void *data) {
    const char *path = info->dlpi_name;
    bool dlopenOnly = isDlopenOnlyLibPath(path);
    if (!dlopenOnly && !isDataLibPath(path)) return 0;

    auto *counters = static_cast<ScanCounters *>(data);
    counters->processed++;
    static bool buildLogged253 = false;  // linker lock held here
    if (!buildLogged253) {
        buildLogged253 = true;
        __android_log_print(ANDROID_LOG_ERROR, "Patch253", "Patch253.Build v2 active");
    }
    uintptr_t base = static_cast<uintptr_t>(info->dlpi_addr);

    PatchedLib *cached = findPatched(base);
    if (cached != nullptr && cached->path == path) {
        bool stillHooked;
        if (cached->sentinelGot == 0) {
            stillHooked = true; // 库里本来就没有目标符号，重扫不会有效果
        } else {
            stillHooked = *reinterpret_cast<void **>(cached->sentinelGot) == cached->sentinelValue;
        }
        if (stillHooked) return 0;
    }
    counters->newLibs++;

    ElfW(Dyn) *dyn = nullptr;
    size_t dynMaxEntries = 0;
    for (int i = 0; i < info->dlpi_phnum; ++i) {
        const ElfW(Phdr) &ph = info->dlpi_phdr[i];
        if (ph.p_type == PT_DYNAMIC) {
            dyn = reinterpret_cast<ElfW(Dyn) *>(base + ph.p_vaddr);
            dynMaxEntries = ph.p_memsz / sizeof(ElfW(Dyn));
            break;
        }
    }
    if (dyn == nullptr || dynMaxEntries == 0 || dynMaxEntries > 65536) {
        // Patch 50: honest aggregate — this lib passed the path filter
        // but cannot be patched (no usable dynamic section). Counted
        // once per base so rescans do not inflate it. Not a failure of
        // any one symbol; the aggregate reaches the export via
        // coverageStatus ("libs skipped: N").
        bool seen = false;
        for (uintptr_t b : g_skippedLibBases) {
            if (b == base) { seen = true; break; }
        }
        if (!seen) {
            g_skippedLibBases.push_back(base);
            s_libsSkippedTotal.fetch_add(1, std::memory_order_relaxed);
        }
        return 0;
    }

    ElfW(Addr) jmprel = 0, rela = 0, symtab = 0, strtab = 0;
    ElfW(Addr) gnuHash = 0, sysvHash = 0;  // Patch 78: dynSymCount sources
    size_t pltrelsz = 0, relasz = 0, strsz = 0;
    size_t scanned = 0;
    for (ElfW(Dyn) *d = dyn; scanned < dynMaxEntries; ++d, ++scanned) {
        ElfW(Sxword) tag = d->d_tag;
        if (tag == DT_NULL) break;
        switch (tag) {
            case DT_JMPREL:
                jmprel = d->d_un.d_ptr;
                break;
            case DT_PLTRELSZ:
                pltrelsz = d->d_un.d_val;
                break;
            case NIOH_DT_REL:
                rela = d->d_un.d_ptr;
                break;
            case NIOH_DT_RELSZ:
                relasz = d->d_un.d_val;
                break;
            case DT_SYMTAB:
                symtab = d->d_un.d_ptr;
                break;
            case DT_STRTAB:
                strtab = d->d_un.d_ptr;
                break;
            case DT_STRSZ:
                strsz = d->d_un.d_val;
                break;
            case DT_GNU_HASH:
                gnuHash = d->d_un.d_ptr;
                break;
            case DT_HASH:
                sysvHash = d->d_un.d_ptr;
                break;
            default:
                break;
        }
    }
    if ((jmprel == 0 && rela == 0) || symtab == 0 || strtab == 0) return 0;

    // bionic 已把 .dynamic 的 d_ptr 重定位为绝对地址；兜底按"小于 base 加 bias"
    auto abs = [&](ElfW(Addr) v) -> uintptr_t {
        return v >= base ? static_cast<uintptr_t>(v) : base + static_cast<uintptr_t>(v);
    };
    auto *syms = reinterpret_cast<ElfW(Sym) *>(abs(symtab));
    auto *strs = reinterpret_cast<const char *>(abs(strtab));

    // Patch 78: .dynsym entry count for the index bound in scan()
    // below (0 keeps the old strsz guard — see dynSymCount). This is
    // the fix for Diagnostics #30: the old guard compared a symtab
    // offset against STRSZ, so in libflutter.so (STRSZ 9227) every
    // symbol with index >= 385 was silently skipped — fstatat64
    // (417), lstat64 (423), fstat64 (399), getifaddrs (408),
    // sendmsg/sendto/recvmsg (403/405/413), readlinkat (424),
    // unlink (434) — while mkdirat (175) and openat (181) landed.
    // Dart's Directory::Exists is one fstatat64 on the fake data
    // dir, so it ran unhooked, saw ENOENT, and createSync threw.
    size_t symCount = dynSymCount(abs(symtab), abs(strtab),
                                  gnuHash != 0 ? abs(gnuHash) : 0,
                                  sysvHash != 0 ? abs(sysvHash) : 0);

    uintptr_t firstGot = 0;
    void *firstVal = nullptr;
    // The crash log names it by SONAME (libalog.so); the file inside
    // Mako's split APK, which dlpi_name reports, is libyx_alog.so.
    const bool isAlog253 = strstr(path, "/libyx_alog.so") != nullptr ||
                           strstr(path, "/libalog.so") != nullptr;
    int alogAllocSlots253 = 0;
    int alogIoSlots253 = 0;
    auto scan = [&](uintptr_t relAddr, size_t totalBytes) -> bool {
        if (totalBytes == 0 || totalBytes > 4 * 1024 * 1024) return true;
        size_t count = totalBytes / sizeof(NiohRel);
        auto *entries = reinterpret_cast<NiohRel *>(relAddr);
        for (size_t i = 0; i < count; ++i) {
            uint32_t type = NIOH_R_TYPE(entries[i].r_info);
            if (type != NIOH_R_JUMP_SLOT && type != NIOH_R_GLOB_DAT) continue;
            uint32_t symIdx = NIOH_R_SYM(entries[i].r_info);
            // Patch 78: the index bound is the .dynsym count (see
            // dynSymCount), NOT strsz — the old check compared a
            // symtab offset (symIdx * 24) against the STRING table
            // size and silently skipped every symbol past it
            // (libflutter.so: everything with index >= 385, i.e.
            // fstatat64/lstat64/fstat64/getifaddrs/netlink). Falls
            // back to the old guard when no count was derived.
            if (symCount != 0) {
                if (symIdx >= symCount) continue;
            } else {
                uint64_t symOff = static_cast<uint64_t>(symIdx) * sizeof(ElfW(Sym));
                if (strsz == 0 || symOff >= strsz) continue;
            }
            if (syms[symIdx].st_name >= strsz) continue;
            const char *nm = strs + syms[symIdx].st_name;
                if (isAlog253 && patchAlog253(
                        nm, reinterpret_cast<void **>(base + entries[i].r_offset))) {
                    alogAllocSlots253++;
                    continue;
                }
                for (auto &e: g_entries) {
                    if (dlopenOnly && strcmp(e.name, "dlopen") != 0 &&
                        strcmp(e.name, "android_dlopen_ext") != 0) {
                        continue;
                    }
                    if (strcmp(nm, e.name) != 0) continue;
                    void **got = reinterpret_cast<void **>(base + entries[i].r_offset);
                    if (*got == e.hook) break; // 已打过
                    if (*e.real == nullptr && *got != nullptr) {
                        *e.real = *got;
                    }
                    writeGotEntry(got, e.hook);
                    // Patch 49: per-symbol patch count for HookHealth.
                    g_entryPatchCounts[&e - g_entries]++;
                    // Patch 77: per-lib patch log (mkdir/mkdirat/
                    // lstat64/fstatat64 only — see recordPatchLib).
                    recordPatchLib(path, e.name);
                    if (isAlog253) alogIoSlots253++;
                    if (firstGot == 0) {
                        firstGot = reinterpret_cast<uintptr_t>(got);
                        firstVal = e.hook;
                    }
                    break;
                }
                if (!dlopenOnly) {
                    applyNamedHooks(nm, base, entries[i].r_offset);
                }
        }
        return true;
    };

    bool ok = true;
    if (jmprel != 0 && pltrelsz > 0) ok = scan(abs(jmprel), pltrelsz);
    if (ok && rela != 0 && relasz > 0) scan(abs(rela), relasz);
    if (isAlog253) {
        __android_log_print(ANDROID_LOG_ERROR, "Patch253",
                            "Patch253.AlogScan allocSlots=%d ioSlots=%d symCount=%zu",
                            alogAllocSlots253, alogIoSlots253, symCount);
    }
    if (ok) {
        // 重定位表不完整时（异常库）不入缓存，下次重扫补全
        upsertPatched(base, path, firstGot, firstVal);
    }
    return 0;
}

std::mutex g_installMutex;

// Patch 50: one NativeIO.coverage Live Trace line carrying the
// cumulative totals. Same JNI up-call as emitNativeTrace, but it does
// NOT count against the 5000-line native cap (it is a handful of
// summary lines per process, not per-call traffic) and it bypasses
// sampling: the sample key is null, so recordSampled always writes.
// Returns true iff the JNI up-call actually ran (false when tracing
// is off — the caller then keeps the old snapshot so the line is
// retried on the next rescan instead of being silently dropped).
// Fail-silent like emitNativeTrace; never throws, never blocks the
// wrapped call beyond one JNI round-trip.
static bool emitCoverageTrace(const std::string &value,
                              const char *api = "NativeIO.coverage") {
    if (s_inNativeLog) return false;
    if (!traceGate()) return false;
    s_inNativeLog = true;
    bool emitted = false;
    JNIEnv *env = getTraceEnv();
    if (env != nullptr && g_liveTraceClass != nullptr && g_recordSampledMid != nullptr) {
        jstring japi = env->NewStringUTF(api);
        jstring jsource = env->NewStringUTF("BY_DESIGN");
        jstring jvalue = env->NewStringUTF(value.c_str());
        jstring jreason = env->NewStringUTF("coverage");
        if (japi != nullptr && jsource != nullptr && jvalue != nullptr && jreason != nullptr) {
            // Null sample key: LiveTrace.recordSampled writes every
            // call with a null key (no 1/sec folding).
            env->CallStaticVoidMethod(g_liveTraceClass, g_recordSampledMid,
                                      japi, jsource, jvalue,
                                      JNI_TRUE, jreason, nullptr);
            emitted = true;
        }
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (japi != nullptr) env->DeleteLocalRef(japi);
        if (jsource != nullptr) env->DeleteLocalRef(jsource);
        if (jvalue != nullptr) env->DeleteLocalRef(jvalue);
        if (jreason != nullptr) env->DeleteLocalRef(jreason);
    }
    s_inNativeLog = false;
    return emitted;
}

// Patch 77: one NativeIO.patchlib LiveTrace line per newly patched
// (lib, symbol) pair — same JNI up-call as emitCoverageTrace (null
// sample key: always writes, never sampled), but its own api so the
// lines are greppable, and NOT counted against the coverage
// emission cap (the entries are already bounded at 128 total).
// Returns true iff the up-call ran; false (tracing off) leaves the
// entries unflushed so the next scan retries them.
static bool emitPatchLibTrace(const std::string &value) {
    if (s_inNativeLog) return false;
    if (!traceGate()) return false;
    s_inNativeLog = true;
    bool emitted = false;
    JNIEnv *env = getTraceEnv();
    if (env != nullptr && g_liveTraceClass != nullptr && g_recordSampledMid != nullptr) {
        jstring japi = env->NewStringUTF("NativeIO.patchlib");
        jstring jsource = env->NewStringUTF("BY_DESIGN");
        jstring jvalue = env->NewStringUTF(value.c_str());
        jstring jreason = env->NewStringUTF("patchlib");
        if (japi != nullptr && jsource != nullptr && jvalue != nullptr && jreason != nullptr) {
            env->CallStaticVoidMethod(g_liveTraceClass, g_recordSampledMid,
                                      japi, jsource, jvalue,
                                      JNI_TRUE, jreason, nullptr);
            emitted = true;
        }
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (japi != nullptr) env->DeleteLocalRef(japi);
        if (jsource != nullptr) env->DeleteLocalRef(jsource);
        if (jvalue != nullptr) env->DeleteLocalRef(jvalue);
        if (jreason != nullptr) env->DeleteLocalRef(jreason);
    }
    s_inNativeLog = false;
    return emitted;
}

// Patch 77: flush patch-lib entries recorded since the last flush.
// Only runs under g_installMutex from doInstallLocked (after the
// scan, outside dl_iterate_phdr). Stops at the first failed emit
// so the remainder is retried on the next scan.
static void emitPatchLibIfNew() {
    if (!s_traceReady.load(std::memory_order_acquire)) return;
    while (s_patchLibFlushed < g_patchLibLog.size()) {
        if (!emitPatchLibTrace(g_patchLibLog[s_patchLibFlushed])) return;
        ++s_patchLibFlushed;
    }
}

// Patch 50: emit a coverage line after a scan, but only when the
// totals actually moved (or on the first install, so the export has
// a baseline even when 0 slots were patched). The last-emitted
// snapshot is plain ints, written only here — and this function only
// ever runs under g_installMutex (from doInstallLocked), so no
// atomic/lock is needed for it. A lib that cannot be patched is
// NOT a coverage change by itself — it only moves the "skipped"
// total, which the line carries whenever it is emitted for another
// reason, and HookHealth always shows the live skipped count.
static void emitCoverageIfChanged(bool firstInstall) {
    if (!s_traceReady.load(std::memory_order_acquire)) return;
    if (s_coverageEmitted.load(std::memory_order_relaxed) >= kCoverageEmissionMax) return;
    auto countFor = [](const char *name) -> int {
        for (size_t i = 0; i < sizeof(g_entries) / sizeof(g_entries[0]); ++i) {
            if (strcmp(g_entries[i].name, name) == 0) {
                return g_entryPatchCounts[i].load(std::memory_order_relaxed);
            }
        }
        return 0;
    };
    int openN = countFor("open");
    int openatN = countFor("openat");
    int fopenN = countFor("fopen");
    int ioctlN = countFor("ioctl");
    int getifaddrsN = countFor("getifaddrs");
    // Patch 51: netlink = all four socket-call symbols together
    // (sendmsg + sendto + recvmsg + recv). A rescan that only patches
    // netlink symbols must still emit a line — hence its own
    // last-value below.
    int netlinkN = countFor("sendmsg") + countFor("sendto") +
                   countFor("recvmsg") + countFor("recv") +
                   countFor("recvfrom");
    // Patch 52: connect slots — same rule: a rescan that only
    // patches connect must still emit a line.
    int connectN = countFor("connect");
    // Patch 55: getaddrinfo slots — same rule: a rescan that only
    // patches getaddrinfo must still emit a line.
    int dnsN = countFor("getaddrinfo") +
               countFor("android_getaddrinfofornetwork");  // Patch234
    // Patch 72: statvfs slots (statvfs + statvfs64) — same rule:
    // a rescan that only patches statvfs must still emit a line.
    int statvfsN = countFor("statvfs") + countFor("statvfs64");
    // Patch 76: mkdir slots (mkdir + mkdirat) and fstatat slots
    // (fstatat + fstatat64) — same rule: a rescan that only patches
    // the Dart mkdirat/fstatat64 pair (the Mako black-screen pair)
    // must still emit a line, or the next diagnosis is blind again
    // (Diagnostics #27 had no mkdir/mkdirat/fstatat line at all).
    int mkdirN = countFor("mkdir") + countFor("mkdirat");
    int fstatatN = countFor("fstatat") + countFor("fstatat64");
    static int s_lastOpen = -1;
    static int s_lastOpenat = -1;
    static int s_lastFopen = -1;
    static int s_lastIoctl = -1;
    static int s_lastGetifaddrs = -1;
    static int s_lastNetlink = -1;
    static int s_lastConnect = -1;
    static int s_lastDns = -1;
    static int s_lastStatvfs = -1;
    static int s_lastMkdir = -1;
    static int s_lastFstatat = -1;
    if (!firstInstall && openN == s_lastOpen && openatN == s_lastOpenat &&
        fopenN == s_lastFopen && ioctlN == s_lastIoctl &&
        getifaddrsN == s_lastGetifaddrs && netlinkN == s_lastNetlink &&
        connectN == s_lastConnect && dnsN == s_lastDns &&
        statvfsN == s_lastStatvfs && mkdirN == s_lastMkdir &&
        fstatatN == s_lastFstatat) {
        return;
    }
    // Value must fit LiveTrace's 120-char native preview cap, so the
    // line uses the short labels resc (= rescans) and gif (=
    // getifaddrs slots); the LiveTrace HEADER spells them out.
    // netlink sits before gif so a worst-case truncation loses the
    // already-known getifaddrs count, never the new netlink count.
    // Patch 52: conn sits between netlink and gif for the same
    // reason — a truncation loses gif (known since Patch 49),
    // never the new connect count.
    // Patch 55: dns sits between conn and gif for the same reason —
    // a truncation loses gif, never the new dns count. Typical
    // values keep the line at ~111 chars, inside the 120 cap.
    // Patch 72: svfs sits between dns and gif for the same reason —
    // a truncation loses gif, never the new svfs count. With svfs
    // the typical line is ~119 chars; worst case (two-digit slot
    // counts) snprintf still truncates safely at 127 and only the
    // trailing gif count is cut, which the P49 convention accepts.
    // Patch 76: mkdir sits between svfs and gif, fstatat between
    // mkdir and gif, for the same reason — a truncation loses gif
    // (known since Patch 49), never the new mkdir/fstatat counts.
    // The buf grows 128 -> 160 so the full line survives in the
    // export (typical ~137 chars); the 120-char LiveTrace preview
    // may still cut the trailing gif on long lines, which the P49
    // convention accepts. The same two counts are also carried in
    // full by the HookHealth install-key line (coverageStatus
    // aggregate, 256-byte buf, no preview cap).
    char buf[160];
    snprintf(buf, sizeof(buf),
            "installs=%d resc=%d scanned=%d patched=%d skipped=%d open=%d openat=%d fopen=%d ioctl=%d netlink=%d conn=%d dns=%d svfs=%d mkdir=%d fstatat=%d gif=%d",
            s_installCount.load(std::memory_order_relaxed),
            s_installCount.load(std::memory_order_relaxed) > 0
                ? s_installCount.load(std::memory_order_relaxed) - 1 : 0,
            s_libsScannedTotal.load(std::memory_order_relaxed),
            s_libsPatchedTotal.load(std::memory_order_relaxed),
            s_libsSkippedTotal.load(std::memory_order_relaxed),
            openN, openatN, fopenN, ioctlN, netlinkN, connectN, dnsN, statvfsN, mkdirN, fstatatN, getifaddrsN);
    if (!emitCoverageTrace(std::string(buf))) return;  // tracing off — retry next scan
    s_lastOpen = openN;
    s_lastOpenat = openatN;
    s_lastFopen = fopenN;
    s_lastIoctl = ioctlN;
    s_lastGetifaddrs = getifaddrsN;
    s_lastNetlink = netlinkN;
    s_lastConnect = connectN;
    s_lastDns = dnsN;
    s_lastStatvfs = statvfsN;
    s_lastMkdir = mkdirN;
    s_lastFstatat = fstatatN;
    s_coverageEmitted.fetch_add(1, std::memory_order_relaxed);
}

// Patch234: DNS install marker, emitted from doInstallLocked on
// the first install and whenever the DNS/connect slot totals move
// (a rescan patching Chromium's lib after it loads). Unsampled
// LiveTrace line (null sample key, like coverage), so it fires at
// install even if no DNS call ever happens — build + process role
// are provable from the export alone. Role comes from
// /proc/self/cmdline argv[0] (setArgV0 processName): a WebView
// renderer binds as <webview-pkg>:sandboxed_processN. The native
// hook DOES install in the renderer (every bindApplication runs
// enableIO); Chromium network/DNS normally runs in the browser
// (guest) process, not the renderer, so renderer dns slots may
// stay 0 — that is expected, not a failed install. If tracing is
// off at install the snapshot is NOT updated, so the next rescan
// retries (same rule as coverage); the Java Patch234.DnsInstall
// HookAudit line covers the tracing-off case. Caller holds
// g_installMutex; plain statics are safe.
static void emitPatch234DnsInstallIfChanged(bool firstInstall) {
    if (!s_traceReady.load(std::memory_order_acquire)) return;
    auto countFor = [](const char *name) -> int {
        for (size_t i = 0; i < sizeof(g_entries) / sizeof(g_entries[0]);
             ++i) {
            if (strcmp(g_entries[i].name, name) == 0) {
                return g_entryPatchCounts[i].load(
                        std::memory_order_relaxed);
            }
        }
        return 0;
    };
    int dnsN = countFor("getaddrinfo");
    int forNetN = countFor("android_getaddrinfofornetwork");
    int resN = countFor("android_res_nsend") +
               countFor("android_res_nquery");
    int connN = countFor("connect");
    static int s_lastDns234 = -1;
    static int s_lastForNet234 = -1;
    static int s_lastRes234 = -1;
    static int s_lastConn234 = -1;
    if (!firstInstall && dnsN == s_lastDns234 &&
        forNetN == s_lastForNet234 && resN == s_lastRes234 &&
        connN == s_lastConn234) {
        return;
    }
    char cmdline[128] = {0};
    int fd = ::open("/proc/self/cmdline", O_RDONLY);
    if (fd >= 0) {
        ssize_t n = ::read(fd, cmdline, sizeof(cmdline) - 1);
        if (n < 0) cmdline[0] = '\0';
        ::close(fd);
    }
    bool renderer = strstr(cmdline, "sandboxed_process") != nullptr;
    const char *suffix = strrchr(cmdline, ':');
    std::string proc(suffix != nullptr ? suffix + 1 : cmdline);
    if (proc.size() > 32u) proc.resize(32u);
    for (char &c234 : proc) {
        unsigned char u234 = static_cast<unsigned char>(c234);
        if (u234 < 0x20 || u234 > 0x7e) c234 = '?';
    }
    if (proc.empty()) proc = "?";
    char buf[160];
    snprintf(buf, sizeof(buf),
             "role=%s proc=%s installs=%d dns=%d fornet=%d res=%d "
             "conn=%d scanned=%d patched=%d scope=data-libs",
             renderer ? "renderer" : "guest", proc.c_str(),
             s_installCount.load(std::memory_order_relaxed), dnsN,
             forNetN, resN, connN,
             s_libsScannedTotal.load(std::memory_order_relaxed),
             s_libsPatchedTotal.load(std::memory_order_relaxed));
    if (!emitCoverageTrace(std::string(buf), "Patch234.DnsInstall")) {
        return;  // tracing off — retry on next scan
    }
    s_lastDns234 = dnsN;
    s_lastForNet234 = forNetN;
    s_lastRes234 = resN;
    s_lastConn234 = connN;
}


// Patch242 build proof, install side: one unsampled
// Patch242.Build line per process carrying the send/write/
// connect slot counts, so the export alone proves the build
// AND whether the new slots landed. Retries on later scans
// while tracing is off (snapshot rule, like coverage); the
// connect-side marker (emitBuild242OnConnect) is the second
// chance if this line is evicted from the 5000-line ring.
// Caller holds g_installMutex; plain static is safe.
static void emitBuild242InstallIfNeeded() {
    static bool s_build242InstallLogged = false;
    if (s_build242InstallLogged) return;
    if (!s_traceReady.load(std::memory_order_acquire)) return;
    auto countFor242 = [](const char *name) -> int {
        for (size_t i = 0;
             i < sizeof(g_entries) / sizeof(g_entries[0]); ++i) {
            if (strcmp(g_entries[i].name, name) == 0) {
                return g_entryPatchCounts[i].load(
                        std::memory_order_relaxed);
            }
        }
        return 0;
    };
    char buf242[160];
    snprintf(buf242, sizeof(buf242),
             "stage=install send=%d write=%d writev=%d "
             "readv=%d conn=%d installs=%d",
             countFor242("send"), countFor242("write"),
             countFor242("writev"), countFor242("readv"),
             countFor242("connect"),
             s_installCount.load(std::memory_order_relaxed));
    if (!emitCoverageTrace(std::string(buf242),
                           "Patch242.Build")) {
        return;  // tracing off -- retry on the next scan
    }
    // Patch243 install build proof, same slot counts.
    emitCoverageTrace(std::string(buf242) +
                              " patch243=no-getpeername",
                      "Patch243.Build");
    s_build242InstallLogged = true;
}

// 调用方必须已持有 g_installMutex
void doInstallLocked() {
    if (real_fopen == nullptr) {
        resolveRealsViaDlsym();
        if (real_fopen == nullptr || real_open == nullptr) {
            ALOGE("NativeIOHook: resolve real libc functions failed");
            return;
        }
    }

    // Patch 50: cumulative coverage. The first install() is the
    // install-time scan; every later one is a rescan (dlopen /
    // rescanIOHook). Snapshot the per-symbol counts right after the
    // first scan so the export can show "install-time: N" next to
    // the live total — the exact comparison Diagnostics #25 lacked.
    bool firstInstall = s_installCount.load(std::memory_order_relaxed) == 0;
    s_installCount.fetch_add(1, std::memory_order_relaxed);
    ScanCounters counters{0, 0};
    dl_iterate_phdr(hookCallback, &counters);
    s_libsScannedTotal.fetch_add(counters.processed, std::memory_order_relaxed);
    s_libsPatchedTotal.fetch_add(counters.newLibs, std::memory_order_relaxed);
    if (firstInstall) {
        for (size_t i = 0; i < sizeof(g_entries) / sizeof(g_entries[0]); ++i) {
            g_entryPatchCountsAtInstall[i] =
                    g_entryPatchCounts[i].load(std::memory_order_relaxed);
        }
        s_installRan.store(true, std::memory_order_release);
    }
    ALOGD("NativeIOHook: scanned %d libraries (%d new)", counters.processed, counters.newLibs);
    emitCoverageIfChanged(firstInstall);
    // Patch234: install marker (see above) — after coverage so a
    // tracing-off retry keeps both pending for the next scan.
    emitPatch234DnsInstallIfChanged(firstInstall);
    // Patch242: build proof (see helper above).
    emitBuild242InstallIfNeeded();
    // Patch 77: flush per-lib patch lines recorded by this scan
    // (NativeIO.patchlib — "libflutter.so mkdirat" etc.).
    emitPatchLibIfNew();
}

} // namespace

// Patch 73: JNI-pushed profile (see NativeCore.setStatvfsProfile).
// Moved here (Patch 75): this definition must live at global scope,
// after the anonymous namespace closes — a NativeIOHook:: member
// cannot be defined from inside the anonymous namespace.
// Invalid values (non-positive, or base free outside (0, total))
// are ignored — the current profile stands.
void NativeIOHook::setStatvfsProfile(long long totalBlocks, long long baseFreeBlocks) {
    if (totalBlocks <= 0 || baseFreeBlocks <= 0 || baseFreeBlocks >= totalBlocks) return;
    s_statvfsTotalBlocks.store(totalBlocks, std::memory_order_relaxed);
    s_statvfsBaseFreeBlocks.store(baseFreeBlocks, std::memory_order_relaxed);
}

void NativeIOHook::install() {
    std::lock_guard<std::mutex> lock(g_installMutex);
    doInstallLocked();
}

// Patch 111 item 1: JNI-pushed profile MACs (see
// NativeCore.setNativeMacProfile). Each argument is 6 bytes or
// nullptr (leave that interface unrewritten). Thread-safe
// (atomics); callable any time after load, including before
// install() — the wrappers read the atomics at call time.
void NativeIOHook::setNativeMacProfile(const unsigned char *wlan,
                                       const unsigned char *p2p,
                                       const unsigned char *eth) {
    if (wlan != nullptr) {
        s_macWlan.store(packMac(wlan), std::memory_order_relaxed);
    }
    if (p2p != nullptr) {
        s_macP2p.store(packMac(p2p), std::memory_order_relaxed);
    }
    if (eth != nullptr) {
        s_macEth.store(packMac(eth), std::memory_order_relaxed);
    }
}

// Patch 49: native Live Trace setup. Resolves the diagnostics dir once
// (BlackBoxCore context = the host app context, shared by every process
// of this UID) and caches the LiveTrace.recordSampled up-call, so the
// hot path does no class loading. Called once from BoxCore.enableIO
// before install(). Every step fail-silent: a null anywhere leaves
// tracing off (traceReady()==false) and clones are unaffected.
void NativeIOHook::initTrace(JNIEnv *env) {
    if (env == nullptr) return;
    // Patch 129: cache the read-capture marker up-call
    // first and independently, so a LiveTrace setup failure
    // below cannot silence the Patch129.NativeRead lines.
    // Fail-silent: no class or method means no capture
    // lines, reads are unaffected.
    if (g_patch129Class == nullptr) {
        jclass local129 = env->FindClass(
                "top/niunaijun/blackbox/fake/hook/Patch129Marker");
        if (local129 == nullptr) {
            env->ExceptionClear();
        } else {
            jmethodID mid129 = env->GetStaticMethodID(local129,
                    "nativeRead",
                    "(Ljava/lang/String;Ljava/lang/String;"
                    "Ljava/lang/String;)V");
            if (mid129 == nullptr) {
                env->ExceptionClear();
            } else {
                g_patch129Class =
                        (jclass) env->NewGlobalRef(local129);
                if (g_patch129Class == nullptr) {
                    env->ExceptionClear();
                } else {
                    g_patch129NativeReadMid = mid129;
                }
            }
            env->DeleteLocalRef(local129);
        }
    }
    jclass bbClass = env->FindClass("top/niunaijun/blackbox/BlackBoxCore");
    if (bbClass == nullptr) {
        env->ExceptionClear();
        return;
    }
    jmethodID getCtx = env->GetStaticMethodID(bbClass, "getContext",
                                              "()Landroid/content/Context;");
    if (getCtx == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(bbClass);
        return;
    }
    jobject ctx = env->CallStaticObjectMethod(bbClass, getCtx);
    if (ctx == nullptr || env->ExceptionCheck()) {
        env->ExceptionClear();
        env->DeleteLocalRef(bbClass);
        return;
    }
    jclass ctxClass = env->GetObjectClass(ctx);
    jmethodID getFilesDir = env->GetMethodID(ctxClass, "getFilesDir",
                                             "()Ljava/io/File;");
    jobject dir = nullptr;
    if (getFilesDir != nullptr) {
        dir = env->CallObjectMethod(ctx, getFilesDir);
    }
    if (dir == nullptr || env->ExceptionCheck()) {
        env->ExceptionClear();
        env->DeleteLocalRef(ctx);
        env->DeleteLocalRef(bbClass);
        return;
    }
    jclass fileClass = env->GetObjectClass(dir);
    jmethodID getAbs = env->GetMethodID(fileClass, "getAbsolutePath",
                                        "()Ljava/lang/String;");
    jstring path = nullptr;
    if (getAbs != nullptr) {
        path = (jstring) env->CallObjectMethod(dir, getAbs);
    }
    if (path == nullptr || env->ExceptionCheck()) {
        env->ExceptionClear();
        env->DeleteLocalRef(dir);
        env->DeleteLocalRef(ctx);
        env->DeleteLocalRef(bbClass);
        return;
    }
    const char *chars = env->GetStringUTFChars(path, nullptr);
    if (chars == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(path);
        env->DeleteLocalRef(dir);
        env->DeleteLocalRef(ctx);
        env->DeleteLocalRef(bbClass);
        return;
    }
    g_diagDir = std::string(chars) + "/diagnostics";
    g_traceFlagPath = g_diagDir + "/live-trace.enabled";
    env->ReleaseStringUTFChars(path, chars);
    env->DeleteLocalRef(path);
    env->DeleteLocalRef(dir);
    env->DeleteLocalRef(ctx);
    env->DeleteLocalRef(bbClass);
    // Cache the up-call (class + method id) now, not per wrapped call.
    jclass local = env->FindClass("top/niunaijun/blackbox/app/LiveTrace");
    if (local == nullptr) {
        env->ExceptionClear();
        return;
    }
    jmethodID mid = env->GetStaticMethodID(local, "recordSampled",
            "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;ZLjava/lang/String;Ljava/lang/String;)V");
    if (mid == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(local);
        return;
    }
    g_liveTraceClass = (jclass) env->NewGlobalRef(local);
    env->DeleteLocalRef(local);
    if (g_liveTraceClass == nullptr) {
        env->ExceptionClear();
        return;
    }
    g_recordSampledMid = mid;
    s_traceReady.store(true, std::memory_order_release);
}

bool NativeIOHook::traceReady() {
    return s_traceReady.load(std::memory_order_acquire);
}

int NativeIOHook::patchedCount(const char *name) {
    if (name == nullptr) return 0;
    for (size_t i = 0; i < sizeof(g_entries) / sizeof(g_entries[0]); ++i) {
        if (strcmp(g_entries[i].name, name) == 0) {
            return g_entryPatchCounts[i].load(std::memory_order_relaxed);
        }
    }
    return 0;
}

// Patch 50: per-symbol install-time count (snapshot taken in
// doInstallLocked after the first scan). -1 when install() never ran.
static int installTimeCount(const char *name) {
    if (name == nullptr || !s_installRan.load(std::memory_order_acquire)) return -1;
    for (size_t i = 0; i < sizeof(g_entries) / sizeof(g_entries[0]); ++i) {
        if (strcmp(g_entries[i].name, name) == 0) return g_entryPatchCountsAtInstall[i];
    }
    return -1;
}

std::string NativeIOHook::coverageStatus(const char *symbol) {
    if (!s_installRan.load(std::memory_order_acquire)) return "NOT_ATTEMPTED";
    int installs = s_installCount.load(std::memory_order_relaxed);
    int rescans = installs > 0 ? installs - 1 : 0;
    int scanned = s_libsScannedTotal.load(std::memory_order_relaxed);
    int patched = s_libsPatchedTotal.load(std::memory_order_relaxed);
    int skipped = s_libsSkippedTotal.load(std::memory_order_relaxed);
    if (symbol == nullptr || symbol[0] == '\0') {
        // Aggregate line (HookHealth native.NativeIOHook.install key).
        // Patch 51: netlink = sendmsg+sendto+recvmsg+recv slots.
        // Patch 52: connect slots added the same way.
        // Patch 55: getaddrinfo slots (dns) added the same way.
        // Patch 72: statvfs slots (statvfs) = statvfs + statvfs64
        // slots, added the same way.
        // Patch 76: mkdir slots (mkdir) = mkdir + mkdirat slots,
        // fstatat slots (fstatat) = fstatat + fstatat64 slots — the
        // Mako black-screen pair. This aggregate line has a
        // 256-byte buf and no 120-char preview cap, so both counts
        // always survive in full in the HookHealth section even
        // when the LiveTrace coverage preview cuts its tail.
        char buf[320];
        snprintf(buf, sizeof(buf),
                "installs=%d rescans=%d libs scanned=%d libs newly patched=%d libs skipped=%d; "
                "slots open=%d openat=%d fopen=%d ioctl=%d getifaddrs=%d netlink=%d connect=%d dns=%d statvfs=%d mkdir=%d fstatat=%d readcapture=%d",
                installs, rescans, scanned, patched, skipped,
                patchedCount("open"), patchedCount("openat"), patchedCount("fopen"),
                patchedCount("ioctl"), patchedCount("getifaddrs"),
                patchedCount("sendmsg") + patchedCount("sendto") +
                patchedCount("recvmsg") + patchedCount("recv") +
                patchedCount("recvfrom"),
                patchedCount("connect"),
                patchedCount("getaddrinfo") +
                        patchedCount("android_getaddrinfofornetwork"),
                patchedCount("statvfs") + patchedCount("statvfs64"),
                patchedCount("mkdir") + patchedCount("mkdirat"),
                patchedCount("fstatat") + patchedCount("fstatat64"),
                patchedCount("read") + patchedCount("pread") +
                patchedCount("pread64") + patchedCount("fread") +
                patchedCount("fgets"));
        return std::string(buf);
    }
    if (!isRealResolved(symbol)) return "NOT_RESOLVED";
    char buf[256];
    snprintf(buf, sizeof(buf),
            "real resolved; %s slots patched: %d total (install-time: %d), "
            "libs scanned: %d, libs newly patched: %d, rescans: %d, libs skipped: %d",
            symbol, patchedCount(symbol), installTimeCount(symbol),
            scanned, patched, rescans, skipped);
    return std::string(buf);
}

bool NativeIOHook::isRealResolved(const char *name) {
    if (name == nullptr) return false;
    for (auto &e : g_entries) {
        if (strcmp(e.name, name) == 0) return *e.real != nullptr;
    }
    return false;
}

bool NativeIOHook::addNamedHook(const void *func, void *replace, void **backup) {
    if (func == nullptr || replace == nullptr || backup == nullptr) return false;
    Dl_info di{};
    if (dladdr(const_cast<void *>(func), &di) == 0 || di.dli_sname == nullptr ||
        di.dli_saddr == nullptr) {
        ALOGD("NativeIOHook: hook_func: cannot resolve symbol for %p", func);
        return false;
    }
    {
        std::lock_guard<std::mutex> installLock(g_installMutex);
        {
            std::lock_guard<std::mutex> lock(g_namedHooksMutex);
            NamedHook *existing = findNamedHookLocked(di.dli_sname);
            if (existing != nullptr) {
                existing->replace = replace;
                existing->real = di.dli_saddr;
                existing->active = true;
            } else {
                NamedHook mh{};
                mh.name = di.dli_sname;
                mh.replace = replace;
                mh.real = di.dli_saddr;
                mh.active = true;
                g_namedHooks.push_back(mh);
            }
        }
        // 新 hook 要对已加载库生效：清缓存强制全量重扫（缓存命中会早退跳过）
        g_patchedLibs.clear();
        doInstallLocked();
    }
    *backup = di.dli_saddr;
    ALOGD("NativeIOHook: named hook %s -> %p (real %p)", di.dli_sname, replace, di.dli_saddr);
    return true;
}

bool NativeIOHook::removeNamedHook(const void *func) {
    if (func == nullptr) return false;
    Dl_info di{};
    if (dladdr(const_cast<void *>(func), &di) == 0 || di.dli_sname == nullptr) return false;
    std::lock_guard<std::mutex> installLock(g_installMutex);
    {
        std::lock_guard<std::mutex> lock(g_namedHooksMutex);
        NamedHook *existing = findNamedHookLocked(di.dli_sname);
        if (existing == nullptr) return false;
        existing->active = false;
    }
    g_patchedLibs.clear();
    doInstallLocked();
    ALOGD("NativeIOHook: named hook %s removed", di.dli_sname);
    return true;
}

#else // !(__aarch64__ || __arm__)

void NativeIOHook::install() {
    // arm64 与 32-bit ARM 已实现 GOT 补丁；其他架构保持原行为
    ALOGD("NativeIOHook: not supported on this arch, skipped");
}

bool NativeIOHook::addNamedHook(const void *, void *, void **) {
    // 无 GOT 补丁通路，102 native 模块的 hook_func 不可用（模块会跳过自身 hook）
    return false;
}

bool NativeIOHook::removeNamedHook(const void *) {
    return false;
}

// Patch 49: no GOT patch on this arch, so the native trace stays off.
void NativeIOHook::initTrace(JNIEnv *) {
}

bool NativeIOHook::traceReady() {
    return false;
}

int NativeIOHook::patchedCount(const char *) {
    return 0;
}

bool NativeIOHook::isRealResolved(const char *) {
    return false;
}

// Patch 50: no GOT patch on this arch, so install() never ran.
std::string NativeIOHook::coverageStatus(const char *) {
    return "NOT_ATTEMPTED";
}

// Patch 111 item 1: no GOT patch on this arch, MACs never rewrite.
void NativeIOHook::setNativeMacProfile(const unsigned char *,
                                       const unsigned char *,
                                       const unsigned char *) {
}

#endif // __aarch64__ || __arm__
