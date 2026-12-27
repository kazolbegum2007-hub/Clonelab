//
// Created for Android 16 compat.
// 容器的路径重定向原来只覆盖两层：Java 层 OsStub 代理（libcore.io.Os）和
// java.io.UnixFileSystem 的 JNI 方法替换。native 代码（模块 .so、加固壳等）
// 直接调用 libc 的 fopen/open/mkdir 等会完全绕过重定向，落到真实路径后被
// Android 11+ 的沙盒拒绝（尤其 /storage/emulated/0/Android/data/<其他包>）。
//
// 这里通过 GOT/PLT hook 解决：遍历本进程加载的 /data/ 下的 ELF（应用自身
// 的库 + Xposed 模块的库），把 fopen/open/openat/mkdir/fstatat/access 等
// 导入表项（JUMP_SLOT / GLOB_DAT）改写为本文件的包装函数。包装函数对路径
// 参数做 IO::redirectPath 后再调真实函数。libc 内部调用与系统库不受影响。
//
// Patch 26：在此基础上补齐 open 路径的汇合点 __openat/__open、creat/
// creat64、freopen，以及返回路径的 readlink/readlinkat/getcwd/__getcwd；
// *at 系列支持 dirfd != AT_FDCWD 时的相对路径解析（readlink
// /proc/self/fd/<dirfd>）。fake 文件（/proc/cpuinfo、/proc/version、
// /sys 序列号）本身仍是 Patch 24 的 IOCore.addRedirect 规则，不另设机制。
// 引擎限度：GOT 层只能覆盖经 PLT 的调用；libc 内部调用、系统库、静态
// 链接代码与手写 syscall 仍绕过。statx 因 compileSdk 28 无声明而未加。
// Patch 49: 同一 GOT 补丁现也覆盖 ioctl（SIOCGIFHWADDR 等）与
// getifaddrs，并把 open/ioctl/getifaddrs 与 sensitive stat/access 的
// 调用记入 Live Trace（只记日志、不伪造——见 NativeIOHook.cpp）。
// Patch 50: coverage visibility only — install-time snapshot 永远不更新
// 是 Diagnostics #25 的盲点（ioctl "0 slots at install" + 导出里 0 行
// ioctl/getifaddrs，hook 落没落到 Meto 的 lib 里判断 করা যায় না）。
// coverageStatus() 返回进程累计值（install/rescan/scan 次数 + 每符号
// 补丁槽数），HookHealth 每次写文件时重新读ে (Patch 41 的
// getNativePropertyHookStatus 模式)。
// Patch 51: 同一 GOT 补丁现也覆盖 socket/sendmsg/sendto/recvmsg/recv
// （NETLINK_ROUTE — ioctl ছাড়া MAC/IP পড়ার আধুনিক পথ; Diagnostics
// #26 ioctl-কে প্রমাণসহ বাতিল করেছে)। শুধু NETLINK_ROUTE সকেটের
// হেডার (টাইপ + ifindex + ইন্টারফেস নাম) লগ হয় — পেলোড কখনো নয়।
// coverage লাইনে netlink=N (চার সিম্বলের slot যোগফল) যোগ হয়েছে।
// Patch 52: 同一 GOT 补丁现也覆盖 connect() — TCP/UDP গন্তব্য
// IP:port শুধু লগ হয় (কোনো fake/block নেই); coverage লাইনে
// conn=N যোগ হয়েছে। Java-স্তরের HTTP (host/path/via/method)
// ProxyHook-এর Net.Http / Net.HttpURLConnection লাইনে আসে।
//
// Patch 55: 同一 GOT 补丁现也覆盖 getaddrinfo() — DNS hostname ->
// first resolved IP শুধু লগ হয় (কোনো fake/block নেই); coverage
// লাইনে dns=N যোগ হয়েছে। Java-স্তরের DNS (InetAddress) এই
// native hook-এর scope-এর বাইরে — /apex libcore-এর কল GOT
// patcher দেখে না।
// Patch 129: 同一 GOT 补丁现也覆盖 read/pread/pread64/fread/fgets
// （只观察 cpuinfo/cpufreq 已跟踪 fd 的读取结果，bytes + 首行 capped
// 记入 Patch129.NativeRead marker，rate-limited；结果与 errno 原样
// 返回）与 close/fclose/dup/dup2/dup3（fd 复用时跟踪表保持诚实）。
// Patch 72: 同一 GOT 补丁现也覆盖 statvfs()/statvfs64() —
// profile-based storage totals (Patch 73: randomized per-profile
// total 128/256 GiB, base free 35–60% + fresh ±1% jitter per read,
// pushed from Java with setStatvfsProfile — see NativeIOHook.cpp)
// for in-scope paths only（clone 自身 data dir / /data /
// emulated storage）；其余路径保持 real totals。数值是 per-profile
// seed（profile Android ID 的 "statfs:" hash），不再是 P72 的 fixed
// constant。Java android.os.StatFs 走 /apex libcore，不在此 scope
// 内——Patch 73 用 Pine hook 盖 android.system.Os.statvfs，
// 与这里用同一套 profile；coverage line carries statvfs=N
// (statvfs + statvfs64 slots)。

#ifndef BLACKBOX_NATIVEIOHOOK_H
#define BLACKBOX_NATIVEIOHOOK_H

#include <jni.h>
#include <string>

class NativeIOHook {
public:
    // 扫描当前已加载库并打补丁。可重复调用（新库加载后刷新），幂等。
    static void install();

    // Patch 49: native Live Trace setup + install-time status for
    // BoxCore's HookHealth records. initTrace caches the LiveTrace
    // up-call and the flag-file path; call once from enableIO before
    // install(). All fail-open: traceReady()==false simply means no
    // native lines are emitted (log-only patch — clones unaffected).
    static void initTrace(JNIEnv *env);
    static bool traceReady();
    // GOT slots rewritten for one symbol so far (0 = no importing
    // /data lib seen yet — later dlopen rescans still patch new libs).
    static int patchedCount(const char *name);
    // Whether dlsym(RTLD_DEFAULT, name) resolved the real function.
    static bool isRealResolved(const char *name);

    // Patch 50: cumulative coverage, read live at export time by
    // HookHealth (via NativeCore.getNativeIOHookCoverageStatus) and
    // by the NativeIO.coverage Live Trace line. symbol == nullptr or
    // "" returns the aggregate line for all symbols; otherwise the
    // per-symbol line. Returns "NOT_ATTEMPTED" when install() never
    // ran in this process, "NOT_RESOLVED" when the symbol's real was
    // never resolved. Never throws, never blocks (atomics only).
    static std::string coverageStatus(const char *symbol);

    // Patch 73: push the per-profile storage totals (4096-byte
    // blocks) derived in Java from the profile Android ID into the
    // statvfs/statvfs64 fill. Until called, the fill keeps the P72
    // fixed fallback (128 GiB, 38% free). Non-positive values, or a
    // base free outside (0, total), are ignored. Thread-safe
    // (atomics); callable any time after load.
    static void setStatvfsProfile(long long totalBlocks, long long baseFreeBlocks);

    // Patch 111 item 1: push the per-profile MAC bytes (6 bytes
    // each, nullptr = leave unrewritten) for wlan0/wlan1, p2p0
    // and eth0 into the ioctl/getifaddrs/netlink MAC rewrite.
    // Values come from VirtualUserSettings
    // .effectiveMacAddressBytesForInterface — the same bytes the
    // Java hooks serve. Until called, native MAC reads keep the
    // real value (fail-open). IP addresses are never rewritten.
    static void setNativeMacProfile(const unsigned char *wlan,
                                    const unsigned char *p2p,
                                    const unsigned char *eth);

    // libxposed 102 native 模块的 hook_func：按 func 真实地址反查导出符号名，
    // 对 /data 下所有库（含后续加载的）改写 GOT 指向 replace，backup 带回真实
    // 函数地址。arm64 + arm32 实现（依赖 GOT 补丁通路），其他架构返回 false。
    static bool addNamedHook(const void *func, void *replace, void **backup);

    // hook_func 的逆操作：按 func 反查符号，恢复被改写的 GOT。arm64 + arm32 实现。
    static bool removeNamedHook(const void *func);
};

#endif //BLACKBOX_NATIVEIOHOOK_H
