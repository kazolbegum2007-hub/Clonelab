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

#include "NativeIOHook.h"

#include <cctype>
#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include <android/dlext.h>
#include <dirent.h>
#include <dlfcn.h>
#include <elf.h>
#include <fcntl.h>
#include <limits.h>
#include <link.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#include "../IO.h"
#include "../Log.h"
#include "LibXposedNative.h"

#include <errno.h>

#if defined(__aarch64__) || defined(__arm__)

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
        return nullptr;
    }
    base[n] = '\0';
    if (strstr(base, " (deleted)") != nullptr) {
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
    int r = real_open(redir, flags, mode);
    if (r < 0 && errno == EACCES) logDenied("open", path);
    releaseRedirect(path, redir);
    return r;
}

int my_openat(int dirfd, const char *path, int flags, ...) {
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
    int r = real_openat(useDirfd, redir, flags, mode);
    if (r < 0 && errno == EACCES) logDenied("openat", path);
    releaseRedirect(effective, redir);
    free(resolved);
    return r;
}

int my___open_2(const char *path, int flags) {
    const char *redir = tryRedirect(path);
    int r = real___open_2(redir, flags);
    if (r < 0 && errno == EACCES) logDenied("__open_2", path);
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
    int r = real___openat_2(useDirfd, redir, flags);
    if (r < 0 && errno == EACCES) logDenied("__openat_2", path);
    releaseRedirect(effective, redir);
    free(resolved);
    return r;
}

FILE *my_fopen(const char *path, const char *mode) {
    const char *redir = tryRedirect(path);
    FILE *f = real_fopen(redir, mode);
    if (f == nullptr && errno == EACCES) logDenied("fopen", path);
    releaseRedirect(path, redir);
    return f;
}

int my_mkdir(const char *path, mode_t mode) {
    const char *redir = tryRedirect(path);
    int r = real_mkdir(redir, mode);
    if (r != 0 && errno == EACCES) logDenied("mkdir", path);
    releaseRedirect(path, redir);
    return r;
}

int my_mkdirat(int dirfd, const char *path, mode_t mode) {
    if (path == nullptr) {
        return real_mkdirat(dirfd, path, mode);
    }
    // Patch 26: 同 my_openat，dirfd 相对路径先解析再重定向。
    char *resolved = resolveAtPath(dirfd, path);
    const char *effective = resolved != nullptr ? resolved : path;
    int useDirfd = resolved != nullptr ? AT_FDCWD : dirfd;
    const char *redir = tryRedirect(effective);
    int r = real_mkdirat(useDirfd, redir, mode);
    if (r != 0 && errno == EACCES) logDenied("mkdirat", path);
    releaseRedirect(effective, redir);
    free(resolved);
    return r;
}

int my_access(const char *path, int mode) {
    const char *redir = tryRedirect(path);
    int r = real_access(redir, mode);
    if (r != 0 && errno == EACCES) logDenied("access", path);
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
    if (r != 0 && errno == EACCES) logDenied("faccessat", path);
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
    if (r != 0 && errno == EACCES) logDenied("fstatat", path);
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
    int r = real_fstatat64(useDirfd, redir, buf, flags);
    if (r != 0 && errno == EACCES) logDenied("fstatat64", path);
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
    int r = real_chmod(redir, mode);
    releaseRedirect(path, redir);
    return r;
}

int my_truncate(const char *path, off_t length) {
    const char *redir = tryRedirect(path);
    int r = real_truncate(redir, length);
    releaseRedirect(path, redir);
    return r;
}

DIR *my_opendir(const char *path) {
    const char *redir = tryRedirect(path);
    DIR *d = real_opendir(redir);
    if (d == nullptr && errno == EACCES) logDenied("opendir", path);
    releaseRedirect(path, redir);
    return d;
}

int my_stat(const char *path, struct stat *buf) {
    const char *redir = tryRedirect(path);
    int r = real_stat(redir, buf);
    if (r != 0 && errno == EACCES) logDenied("stat", path);
    releaseRedirect(path, redir);
    return r;
}

int my_lstat(const char *path, struct stat *buf) {
    const char *redir = tryRedirect(path);
    int r = real_lstat(redir, buf);
    if (r != 0 && errno == EACCES) logDenied("lstat", path);
    releaseRedirect(path, redir);
    return r;
}

int my_stat64(const char *path, struct stat64 *buf) {
    const char *redir = tryRedirect(path);
    int r = real_stat64(redir, buf);
    if (r != 0 && errno == EACCES) logDenied("stat64", path);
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
    if (r != 0 && errno == EACCES) logDenied("faccessat2", path);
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
    if (r < 0 && errno == EACCES) logDenied("__openat", path);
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
    if (r < 0 && errno == EACCES) logDenied("__open", path);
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
    int r = real_creat(redir, mode);
    if (r < 0 && errno == EACCES) logDenied("creat", path);
    releaseRedirect(path, redir);
    return r;
}

FILE *my_freopen(const char *path, const char *mode, FILE *stream) {
    if (path == nullptr) {
        // NULL path = 复用原流，不涉及路径重定向，原样放行。
        return real_freopen(nullptr, mode, stream);
    }
    const char *redir = tryRedirect(path);
    FILE *f = real_freopen(redir, mode, stream);
    if (f == nullptr && errno == EACCES) logDenied("freopen", path);
    releaseRedirect(path, redir);
    return f;
}

// readlink：路径参数先重定向；返回的链接目标若是宿主真实路径
// （如 /proc/self/fd/<n> 指向 /data/data/<pkg>/...），再按同一套规则
// 改写后返回，保证与 open 重定向一致。改写不下时原样返回真实值。
ssize_t my_readlink(const char *path, char *buf, size_t bufsiz) {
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

// 运行期动态加载的库（QQ 的插件 so、librealm-jni 等）在加载完成那一刻还
// 没有被补丁；已被补丁的库再 dlopen 新库时会经过这里，立即对新库补丁。
// 包装必须等 real 返回后才触发重扫，否则会在 linker 加载中途扫描半成品映射
void *my_dlopen(const char *filename, int flags) {
    void *handle;
    if (real_loader_dlopen != nullptr) {
        handle = real_loader_dlopen(filename, flags, __builtin_return_address(0));
    } else {
        handle = real_dlopen(filename, flags);
    }
    if (handle != nullptr) {
        // 先做 102 native 模块的注册/回调（模块 native_init 里可能经 hook_func
        // 请求补丁，自己会触发全量重扫），再常规刷新 IO 补丁
        LibXposedNative::onDlopen(filename, handle);
        NativeIOHook::install();
    }
    return handle;
}

void *my_android_dlopen_ext(const char *filename, int flags, const android_dlextinfo *info) {
    void *handle;
    if (real_loader_android_dlopen_ext != nullptr) {
        handle = real_loader_android_dlopen_ext(filename, flags, info, __builtin_return_address(0));
    } else {
        handle = real_android_dlopen_ext(filename, flags, info);
    }
    if (handle != nullptr) {
        LibXposedNative::onDlopen(filename, handle);
        NativeIOHook::install();
    }
    return handle;
}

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
        {"stat64",           (void *) my_stat64,             (void **) &real_stat64},
        {"fstat",            (void *) my_fstat,              (void **) &real_fstat},
        {"fstat64",          (void *) my_fstat64,            (void **) &real_fstat64},
        {"faccessat2",       (void *) my_faccessat2,         (void **) &real_faccessat2},
};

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
            default: break;
        }
    }
    if ((jmprel == 0 && rela == 0) || symtab == 0 || strtab == 0) return;

    auto abs = [&](ElfW(Addr) v) -> uintptr_t {
        return v >= base ? static_cast<uintptr_t>(v) : base + static_cast<uintptr_t>(v);
    };
    auto *syms = reinterpret_cast<ElfW(Sym) *>(abs(symtab));
    auto *strs = reinterpret_cast<const char *>(abs(strtab));

    auto scan = [&](uintptr_t relAddr, size_t totalBytes) {
        if (totalBytes == 0 || totalBytes > 4 * 1024 * 1024) return;
        size_t count = totalBytes / sizeof(NiohRel);
        auto *entries = reinterpret_cast<NiohRel *>(relAddr);
        for (size_t i = 0; i < count; ++i) {
            uint32_t type = NIOH_R_TYPE(entries[i].r_info);
            if (type != NIOH_R_JUMP_SLOT && type != NIOH_R_GLOB_DAT) continue;
            uint32_t symIdx = NIOH_R_SYM(entries[i].r_info);
            uint64_t symOff = static_cast<uint64_t>(symIdx) * sizeof(ElfW(Sym));
            if (strsz == 0 || symOff >= strsz) continue;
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

// dl_iterate_phdr 回调，全程持有 linker 锁，可安全读写目标库内存
int hookCallback(struct dl_phdr_info *info, size_t, void *data) {
    const char *path = info->dlpi_name;
    bool dlopenOnly = isDlopenOnlyLibPath(path);
    if (!dlopenOnly && !isDataLibPath(path)) return 0;

    auto *counters = static_cast<ScanCounters *>(data);
    counters->processed++;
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
    if (dyn == nullptr || dynMaxEntries == 0 || dynMaxEntries > 65536) return 0;

    ElfW(Addr) jmprel = 0, rela = 0, symtab = 0, strtab = 0;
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

    uintptr_t firstGot = 0;
    void *firstVal = nullptr;
    auto scan = [&](uintptr_t relAddr, size_t totalBytes) -> bool {
        if (totalBytes == 0 || totalBytes > 4 * 1024 * 1024) return true;
        size_t count = totalBytes / sizeof(NiohRel);
        auto *entries = reinterpret_cast<NiohRel *>(relAddr);
        for (size_t i = 0; i < count; ++i) {
            uint32_t type = NIOH_R_TYPE(entries[i].r_info);
            if (type != NIOH_R_JUMP_SLOT && type != NIOH_R_GLOB_DAT) continue;
            uint32_t symIdx = NIOH_R_SYM(entries[i].r_info);
            // symtab 无独立长度，用 strsz 界定合理范围（每个符号至少对应一个
            // 名字字节），防止损坏的符号索引越界读
            uint64_t symOff = static_cast<uint64_t>(symIdx) * sizeof(ElfW(Sym));
            if (strsz == 0 || symOff >= strsz) continue;
            if (syms[symIdx].st_name >= strsz) continue;
            const char *nm = strs + syms[symIdx].st_name;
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
    if (ok) {
        // 重定位表不完整时（异常库）不入缓存，下次重扫补全
        upsertPatched(base, path, firstGot, firstVal);
    }
    return 0;
}

std::mutex g_installMutex;

// 调用方必须已持有 g_installMutex
void doInstallLocked() {
    if (real_fopen == nullptr) {
        resolveRealsViaDlsym();
        if (real_fopen == nullptr || real_open == nullptr) {
            ALOGE("NativeIOHook: resolve real libc functions failed");
            return;
        }
    }

    ScanCounters counters{0, 0};
    dl_iterate_phdr(hookCallback, &counters);
    ALOGD("NativeIOHook: scanned %d libraries (%d new)", counters.processed, counters.newLibs);
}

} // namespace

void NativeIOHook::install() {
    std::lock_guard<std::mutex> lock(g_installMutex);
    doInstallLocked();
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

#endif // __aarch64__ || __arm__
