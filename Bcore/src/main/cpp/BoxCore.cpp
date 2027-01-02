//
// Created by Milk on 4/9/21.
//

#include "BoxCore.h"
#include "Log.h"
#include "IO.h"
#include <cstdio>
#include <cstring>
#include <jni.h>
#include <JniHook/JniHook.h>
#include <Hook/VMClassLoaderHook.h>
#include <Hook/UnixFileSystemHook.h>
#include <Hook/NativeIOHook.h>
#include <Hook/NativePropertyHook.h>
#include <Hook/UnityCompatPatch.h>
#include <Hook/LibXposedNative.h>
#include <Hook/MakoGateHook.h>
#include <Hook/BinderHook.h>
#include <Hook/RuntimeHook.h>
#include "Utils/HexDump.h"

struct {
    JavaVM *vm;
    jclass NativeCoreClass;
    jmethodID getCallingUidId;
    jmethodID redirectPathString;
    jmethodID redirectPathFile;
    jmethodID loadEmptyDex;
    jmethodID loadEmptyDexL;
    jmethodID getFakeSystemPropertyId;
    int api_level;
} VMEnv;

// Patch 41: defined in Hook/NativePropertyHook.cpp. Declared here — NOT in
// NativePropertyHook.h — so the header stays untouched. Detail string for
// the last install attempt ("NOT_ATTEMPTED" before any attempt); the
// mandatory check is stricter than isInstalled() (see enableIO).
std::string NativePropertyHookStatusDetail();
bool NativePropertyHookMandatoryHooked();


JNIEnv *getEnv() {
    // AuditFix NAT-11: vm may be unset and GetEnv may fail; never
    // return an uninitialized env pointer.
    JNIEnv *env = nullptr;
    if (VMEnv.vm == nullptr) return nullptr;
    if (VMEnv.vm->GetEnv(reinterpret_cast<void **>(&env),
                          JNI_VERSION_1_6) != JNI_OK) {
        return nullptr;
    }
    return env;
}

JNIEnv *ensureEnvCreated() {
    JNIEnv *env = getEnv();
    if (env == nullptr && VMEnv.vm != nullptr) {
        // AuditFix NAT-11: attach result was ignored; env stayed
        // possibly null and callers dereferenced it.
        if (VMEnv.vm->AttachCurrentThread(&env, nullptr) != JNI_OK) {
            return nullptr;
        }
    }
    return env;
}

// AuditFix NAT-11: hot-path Java callbacks check env/class/method
// and clear any pending exception, returning a safe empty/null
// (orig uid for getCallingUid) instead of passing a null result
// plus pending exception into the original native method.
int BoxCore::getCallingUid(JNIEnv *env, int orig) {
    env = ensureEnvCreated();
    if (env == nullptr || VMEnv.NativeCoreClass == nullptr
            || VMEnv.getCallingUidId == nullptr) {
        return orig;
    }
    int result = env->CallStaticIntMethod(VMEnv.NativeCoreClass, VMEnv.getCallingUidId, orig);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return orig;
    }
    return result;
}

jstring BoxCore::redirectPathString(JNIEnv *env, jstring path) {
    env = ensureEnvCreated();
    if (env == nullptr || VMEnv.NativeCoreClass == nullptr
            || VMEnv.redirectPathString == nullptr) {
        return nullptr;
    }
    jstring result = (jstring) env->CallStaticObjectMethod(VMEnv.NativeCoreClass, VMEnv.redirectPathString, path);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }
    return result;
}

jobject BoxCore::redirectPathFile(JNIEnv *env, jobject path) {
    env = ensureEnvCreated();
    if (env == nullptr || VMEnv.NativeCoreClass == nullptr
            || VMEnv.redirectPathFile == nullptr) {
        return nullptr;
    }
    jobject result = env->CallStaticObjectMethod(VMEnv.NativeCoreClass, VMEnv.redirectPathFile, path);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }
    return result;
}

jlongArray BoxCore::loadEmptyDex(JNIEnv *env) {
    env = ensureEnvCreated();
    if (env == nullptr || VMEnv.NativeCoreClass == nullptr
            || VMEnv.loadEmptyDex == nullptr) {
        return nullptr;
    }
    jlongArray result = (jlongArray) env->CallStaticObjectMethod(VMEnv.NativeCoreClass, VMEnv.loadEmptyDex);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }
    return result;
}

// Patch 26: NativePropertyHook's value lookup. Same pattern as
// redirectPathString above — native calls back into a Java static method.
// Fail-open by contract: any failure (no method id, no env, JNI exception,
// null result) returns false and the hook passes through the real value.
bool BoxCore::fakeSystemProperty(const char *key, std::string *out) {
    if (key == nullptr || out == nullptr) {
        return false;
    }
    if (VMEnv.getFakeSystemPropertyId == nullptr) {
        return false;
    }
    JNIEnv *env = ensureEnvCreated();
    if (env == nullptr) {
        return false;
    }
    jstring jkey = env->NewStringUTF(key);
    if (jkey == nullptr) {
        env->ExceptionClear();
        return false;
    }
    jstring result = (jstring) env->CallStaticObjectMethod(
            VMEnv.NativeCoreClass, VMEnv.getFakeSystemPropertyId, jkey);
    env->DeleteLocalRef(jkey);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    if (result == nullptr) {
        return false;
    }
    const char *chars = env->GetStringUTFChars(result, nullptr);
    if (chars == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(result);
        return false;
    }
    *out = chars;
    env->ReleaseStringUTFChars(result, chars);
    env->DeleteLocalRef(result);
    return true;
}

int BoxCore::getApiLevel() {
    return VMEnv.api_level;
}

JavaVM *BoxCore::getJavaVM() {
    return VMEnv.vm;
}

void nativeHook(JNIEnv *env) {
    BaseHook::init(env);
    UnixFileSystemHook::init(env);
    VMClassLoaderHook::init(env);
//    RuntimeHook::init(env);
    BinderHook::init(env);
}

void hideXposed(JNIEnv *env, jclass clazz) {
    ALOGD("set hideXposed");
    VMClassLoaderHook::hideXposed();
}

void init(JNIEnv *env, jobject clazz, jint api_level) {
    ALOGD("NativeCore init.");
    VMEnv.api_level = api_level;
    VMEnv.NativeCoreClass = (jclass) env->NewGlobalRef(env->FindClass(VMCORE_CLASS));
    VMEnv.getCallingUidId = env->GetStaticMethodID(VMEnv.NativeCoreClass, "getCallingUid", "(I)I");
    VMEnv.redirectPathString = env->GetStaticMethodID(VMEnv.NativeCoreClass, "redirectPath",
                                                      "(Ljava/lang/String;)Ljava/lang/String;");
    VMEnv.redirectPathFile = env->GetStaticMethodID(VMEnv.NativeCoreClass, "redirectPath",
                                                    "(Ljava/io/File;)Ljava/io/File;");
    VMEnv.loadEmptyDex = env->GetStaticMethodID(VMEnv.NativeCoreClass, "loadEmptyDex",
                                                "()[J");
    // Patch 26: may be absent on an older build — a null id only disables
    // the native property fakes (fail-open), so clear any exception here
    // instead of letting it poison later JNI calls in init().
    VMEnv.getFakeSystemPropertyId = env->GetStaticMethodID(VMEnv.NativeCoreClass,
                                                           "getFakeSystemProperty",
                                                           "(Ljava/lang/String;)Ljava/lang/String;");
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        VMEnv.getFakeSystemPropertyId = nullptr;
    }

    JniHook::InitJniHook(env, api_level);
}

void addIORule(JNIEnv *env, jclass clazz, jstring target_path,
               jstring relocate_path) {
    // Patch 79 (fixes the P78 regression): the two GetStringUTFChars
    // buffers may be released here ONLY because IO::addRule copies
    // both strings into RelocateInfo — and since Patch 79 the
    // fields really are std::string, so the assignment copies.
    // P78 released the buffers on a false claim ("std::string
    // assignment") while the fields were still raw const char*:
    // addRule stored the pointers, the release freed them, and
    // redirectPath's strstr never matched again — the whole native
    // redirect died (Diagnostics #31). Never release these buffers
    // unless RelocateInfo owns a copy of the strings.
    const char *targetChars = env->GetStringUTFChars(target_path, JNI_FALSE);
    const char *relocateChars = env->GetStringUTFChars(relocate_path, JNI_FALSE);
    IO::addRule(targetChars, relocateChars);
    if (targetChars != nullptr) env->ReleaseStringUTFChars(target_path, targetChars);
    if (relocateChars != nullptr) env->ReleaseStringUTFChars(relocate_path, relocateChars);
}

// Patch136 gap3: JNI entry for NativeCore.setIOScope.
// Copies every string into IO::setScope storage before
// releasing the JNI buffers (same ownership rule as
// addIORule / Patch 79).
//
// Patch136 scope-publish fail-closed: returns JNI_TRUE only
// when IO::setScope actually set the scope. Any failure --
// a required string null/empty, a GetStringUTFChars /
// array extraction failure (null chars for a non-null
// jstring, or a pending JNI exception), or a C++
// allocation failure -- clears the native scope (no stale
// previous-guest scope in a reused slot), clears any
// pending JNI exception so Java sees the false verdict
// instead of a throw it might swallow, and returns
// JNI_FALSE. The Java caller records the critical
// fake.IOCore.enableRedirect key FAILED, so the launch
// gate blocks the clone; it never launches with native IO
// scope-unchecked.
jboolean setIOScope(JNIEnv *env, jclass clazz,
                jstring virtual_root, jstring external_root,
                jint user_id, jstring own_package,
                jobjectArray extra_packages,
                jstring blocked_sink, jint app_pid,
                jint host_user_id, jstring host_package) {
    const char *virtualChars = nullptr;
    const char *externalChars = nullptr;
    const char *ownChars = nullptr;
    const char *sinkChars = nullptr;
    const char *hostChars = nullptr;
    jsize extraCount = 0;
    const char **extraChars = nullptr;
    jstring *extraStrings = nullptr;
    bool ok = true;
    try {
        // Extract one string; a non-null jstring yielding
        // null chars (or a pending exception) is a publish
        // failure, not an empty value. Stop extracting
        // after the first failure: with a pending exception
        // only the release/clear calls below are safe.
        struct Extract {
            JNIEnv *env;
            bool *ok;
            const char *get(jstring value) {
                if (!*ok || value == nullptr) {
                    return nullptr;
                }
                const char *chars = env->GetStringUTFChars(
                        value, JNI_FALSE);
                if (chars == nullptr || env->ExceptionCheck()) {
                    *ok = false;
                    return nullptr;
                }
                return chars;
            }
        };
        Extract extract = {env, &ok};
        virtualChars = extract.get(virtual_root);
        externalChars = extract.get(external_root);
        ownChars = extract.get(own_package);
        sinkChars = extract.get(blocked_sink);
        hostChars = extract.get(host_package);
        if (ok && extra_packages != nullptr) {
            extraCount = env->GetArrayLength(extra_packages);
            if (extraCount < 0 || env->ExceptionCheck()) {
                ok = false;
                extraCount = 0;
            }
        }
        if (ok && extraCount > 0) {
            // Value-initialised: the cleanup below reads
            // every slot even when extraction stops early.
            extraChars = new const char *[extraCount]();
            extraStrings = new jstring[extraCount]();
            for (jsize i = 0; ok && i < extraCount; i++) {
                extraStrings[i] = (jstring)
                        env->GetObjectArrayElement(
                                extra_packages, i);
                if (env->ExceptionCheck()) {
                    ok = false;
                    break;
                }
                // A null element stays null here and
                // IO::setScope rejects the whole publish.
                extraChars[i] = extract.get(extraStrings[i]);
            }
        }
        if (ok) {
            ok = IO::setScope(virtualChars, externalChars,
                              user_id, ownChars, extraChars,
                              (int) extraCount, sinkChars,
                              app_pid, host_user_id, hostChars);
        }
    } catch (...) {
        // Allocation failure in new[]/std::string: never let
        // a C++ exception cross JNI (that crashes the slot
        // with no marker); fall through to the clear below.
        ok = false;
    }
    if (!ok) {
        // Clear any partial/stale scope so native IO cannot
        // run under the previous guest's scope while the
        // gate stops this clone. Empty required fields make
        // setScope clear-and-false by contract.
        try {
            IO::setScope(nullptr, nullptr, 0, nullptr, nullptr,
                         0, nullptr, -1, 0, nullptr);
        } catch (...) {
        }
    }
    for (jsize i = 0; i < extraCount; i++) {
        if (extraChars != nullptr && extraChars[i] != nullptr
                && extraStrings != nullptr
                && extraStrings[i] != nullptr) {
            env->ReleaseStringUTFChars(extraStrings[i],
                                       extraChars[i]);
        }
        if (extraStrings != nullptr
                && extraStrings[i] != nullptr) {
            env->DeleteLocalRef(extraStrings[i]);
        }
    }
    delete[] extraChars;
    delete[] extraStrings;
    if (virtualChars != nullptr) {
        env->ReleaseStringUTFChars(virtual_root, virtualChars);
    }
    if (externalChars != nullptr) {
        env->ReleaseStringUTFChars(external_root, externalChars);
    }
    if (ownChars != nullptr) {
        env->ReleaseStringUTFChars(own_package, ownChars);
    }
    if (sinkChars != nullptr) {
        env->ReleaseStringUTFChars(blocked_sink, sinkChars);
    }
    if (hostChars != nullptr) {
        env->ReleaseStringUTFChars(host_package, hostChars);
    }
    if (env->ExceptionCheck()) {
        // The false return is the verdict Java must see;
        // a leftover pending exception would turn it into a
        // throw at the call site instead.
        env->ExceptionClear();
        ok = false;
    }
    return ok ? JNI_TRUE : JNI_FALSE;
}

// 部分应用的反作弊会扫描 GOT/PLT 里被改写的 libc 导入项，
// 按应用禁用后跳过 NativeIOHook（Java 层重定向与 JniHook 不受影响）
static bool g_libc_hook_enabled = true;

void enableLibcHook(JNIEnv *env, jclass clazz, jboolean enabled) {
    g_libc_hook_enabled = enabled;
    ALOGD("libc got hook enabled: %d", enabled ? 1 : 0);
}

// Patch 39: one HookHealth.record() call from native code. Looks up
// top.niunaijun.blackbox.app.HookHealth.record(String, String, String)
// fresh on every call (few calls per clone start, no caching worth
// the stale-method risk) and fails silently — a missing class or a
// JNI exception here must never break enableIO. The Java side
// buffers the record until the clone's package is known and writes
// the per-user hook-health file.
static void recordHookHealth(JNIEnv *env, const char *key,
                             const char *status, const char *reason) {
    if (env == nullptr || key == nullptr || status == nullptr) {
        return;
    }
    jclass cls = env->FindClass("top/niunaijun/blackbox/app/HookHealth");
    if (cls == nullptr) {
        env->ExceptionClear();
        return;
    }
    jmethodID mid = env->GetStaticMethodID(cls, "record",
            "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V");
    if (mid == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(cls);
        return;
    }
    jstring jkey = env->NewStringUTF(key);
    jstring jstatus = env->NewStringUTF(status);
    jstring jreason = env->NewStringUTF(reason == nullptr ? "" : reason);
    if (jkey != nullptr && jstatus != nullptr && jreason != nullptr) {
        env->CallStaticVoidMethod(cls, mid, jkey, jstatus, jreason);
    }
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
    }
    if (jkey != nullptr) env->DeleteLocalRef(jkey);
    if (jstatus != nullptr) env->DeleteLocalRef(jstatus);
    if (jreason != nullptr) env->DeleteLocalRef(jreason);
    env->DeleteLocalRef(cls);
}

// Patch 46: same fail-silent JNI pattern as recordHookHealth, but into
// HookAudit.recordPine(api, source, valuePreview) — the hook-audit log
// is the other file Diagnostics exports. No native HookAudit path
// existed (HookAudit is Java-only); recordPine is the existing public
// entry for "caller already knows the source" events, and its
// maybeWrite dedup (one line per api+source per process) fits a
// once-per-clone-start install result. Only the FAILED case is
// recorded here: a successful install is already visible as the
// HookHealth OK line, while a failed install would otherwise be
// invisible in the audit (no hook call ever happens). Source "ERROR"
// is the audit's existing failure value.
static void recordHookAuditPine(JNIEnv *env, const char *api,
                                const char *source, const char *value) {
    if (env == nullptr || api == nullptr || source == nullptr) {
        return;
    }
    jclass cls = env->FindClass("top/niunaijun/blackbox/app/HookAudit");
    if (cls == nullptr) {
        env->ExceptionClear();
        return;
    }
    jmethodID mid = env->GetStaticMethodID(cls, "recordPine",
            "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V");
    if (mid == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(cls);
        return;
    }
    jstring japi = env->NewStringUTF(api);
    jstring jsource = env->NewStringUTF(source);
    jstring jvalue = env->NewStringUTF(value == nullptr ? "" : value);
    if (japi != nullptr && jsource != nullptr && jvalue != nullptr) {
        env->CallStaticVoidMethod(cls, mid, japi, jsource, jvalue);
    }
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
    }
    if (japi != nullptr) env->DeleteLocalRef(japi);
    if (jsource != nullptr) env->DeleteLocalRef(jsource);
    if (jvalue != nullptr) env->DeleteLocalRef(jvalue);
    env->DeleteLocalRef(cls);
}

// Patch 49: one native-GOT symbol's HookHealth verdict. OK = the real
// function resolved via dlsym (N GOT slots patched at install; later
// dlopen rescans patch new libs, so 0 at install is not a failure).
// FAILED = dlsym found no such symbol, so the GOT patch was never
// installed (fail-open — the clone still runs, the symbol just is not
// traced). The count is the install-time count from NativeIOHook.
// Patch 50: this install-time string is only the first value —
// HookHealth.refreshNativeIOHookLocked() rewrites it with the live
// cumulative counts (getNativeIOHookCoverageStatus) on every file
// write, so the export shows the rescans too.
static void recordNativeSymbolHealth(JNIEnv *env, const char *key, const char *symbol) {
    if (env == nullptr || key == nullptr || symbol == nullptr) {
        return;
    }
    if (!NativeIOHook::isRealResolved(symbol)) {
        std::string reason = std::string("dlsym(RTLD_DEFAULT, \"") + symbol +
                "\") returned NULL — GOT patch never installed (fail-open)";
        recordHookHealth(env, key, "FAILED", reason.c_str());
        return;
    }
    char buf[192];
    snprintf(buf, sizeof(buf),
            "real resolved; %d GOT slots patched at install (later dlopen rescans patch new libs)",
            NativeIOHook::patchedCount(symbol));
    recordHookHealth(env, key, "OK", buf);
}

void enableIO(JNIEnv *env, jclass clazz) {
    IO::init(env);
    nativeHook(env);
    // Patch 39: the four nativeHook inits are void — returning at all
    // is the only success signal they offer (a failure would crash
    // the clone start before this line). Recorded as OK with that
    // honest reason, so they are never silently absent from Hook health.
    recordHookHealth(env, "native.JniHook.init", "OK",
            "init() returned (void - no failure signal)");
    recordHookHealth(env, "native.UnixFileSystemHook.init", "OK",
            "init() returned (void - no failure signal)");
    recordHookHealth(env, "native.VMClassLoaderHook.init", "OK",
            "init() returned (void - no failure signal)");
    recordHookHealth(env, "native.BinderHook.init", "OK",
            "init() returned (void - no failure signal)");
    if (g_libc_hook_enabled) {
        // Patch 49: native Live Trace setup (measurement only — log,
        // fakes nothing). initTrace caches the LiveTrace up-call +
        // flag-file path; a failure only disables native lines —
        // clones are unaffected. Runs only in :pN processes:
        // enableIO is reached only from IOCore.enableRedirect, called
        // only from BActivityThread.handleBindApplication.
        NativeIOHook::initTrace(env);
        if (NativeIOHook::traceReady()) {
            recordHookHealth(env, "native.NativeIOHook.trace", "OK",
                    "LiveTrace up-call cached; flag-file gate active (log-only, nothing faked)");
        } else {
            recordHookHealth(env, "native.NativeIOHook.trace", "FAILED",
                    "LiveTrace class/method or filesDir lookup failed — native trace off, clones unaffected");
        }
        NativeIOHook::install();
#if defined(__aarch64__) || defined(__arm__)
        // NativeIOHook::install() is void too — no per-library
        // failure signal exists (a failed dlsym resolve only logs
        // inside doInstallLocked). OK here means "install() returned".
        // Patch 49: the arch gate used to say __aarch64__ only, but
        // the GOT patcher has covered 32-bit ARM since Patch 39 — a
        // 32-bit clone wrongly reported SKIPPED "arm64-only".
        recordHookHealth(env, "native.NativeIOHook.install", "OK",
                "install() returned (void - no per-library failure signal; scan counts only in logcat)");
        recordNativeSymbolHealth(env, "native.NativeIOHook.ioctl", "ioctl");
        recordNativeSymbolHealth(env, "native.NativeIOHook.getifaddrs", "getifaddrs");
        // Patch 51: netlink family (sendmsg is the representative
        // symbol — socket/sendto/recvmsg/recv ride the same GOT
        // patcher, and the coverage line's netlink=N is the four
        // symbols' slot sum). Same verdict rules as ioctl above.
        recordNativeSymbolHealth(env, "native.NativeIOHook.netlink", "sendmsg");
        // Patch 52: connect() destination logging (TCP/UDP IP:port,
        // log-only). Same verdict rules; the coverage line's conn=N
        // is this symbol's slot count.
        recordNativeSymbolHealth(env, "native.NativeIOHook.connect", "connect");
        // Patch 55: getaddrinfo() DNS logging (hostname -> first
        // resolved IP, log-only). Same verdict rules; the coverage
        // line's dns=N is this symbol's slot count.
        recordNativeSymbolHealth(env, "native.NativeIOHook.getaddrinfo", "getaddrinfo");
        // Patch 72: statvfs()/statvfs64() — profile-based storage
        // totals for in-scope paths only (Patch 73: randomized
        // per-profile total 128/256 GiB, base free 35-60% + fresh
        // ±1% jitter per read, pushed from Java — see the Patch 72
        // block in NativeIOHook.cpp). "statvfs" is the representative
        // symbol — statvfs64 rides the same GOT patcher, and the
        // coverage line's statvfs=N is the two symbols' slot sum. Same
        // verdict rules as getaddrinfo above (OK = real resolved;
        // the slot count is the install-time count for statvfs
        // only — HookHealth rewrites it with the live cumulative
        // counts on every file write).
        recordNativeSymbolHealth(env, "native.NativeIOHook.statvfs", "statvfs");
        // Patch 76: mkdirat()/mkdir() — the Dart mkdirat that killed
        // Mako's main() (Diagnostics #27: ENOENT on the fake data
        // dir). "mkdirat" is the representative symbol — mkdir rides
        // the same GOT patcher, and the coverage line's mkdir=N is
        // the two symbols' slot sum. The wrapper also creates the
        // missing parents of a redirected path (see my_mkdirat) and
        // traces every call (NativeIO.mkdirat). Same verdict rules
        // as getaddrinfo above.
        recordNativeSymbolHealth(env, "native.NativeIOHook.mkdirat", "mkdirat");
        // Patch 76: lstat64() — libflutter.so imports lstat64 but
        // the table had only lstat, so a Dart/native lstat64 on a
        // fake path read the host path (ENOENT). Same verdict rules
        // as mkdirat above; the coverage line does not carry a
        // separate lstat64 count (fstatat=N covers the Dart
        // existence check; lstat64 rides the same patcher).
        recordNativeSymbolHealth(env, "native.NativeIOHook.lstat64", "lstat64");
        // Patch 78: fstatat64() — the Dart Directory::Exists
        // re-check inside File.createSync(recursive: true). Its GOT
        // slot never landed in libflutter.so (Diagnostics #30:
        // patchlib shows mkdirat but no fstatat64/lstat64) because
        // the relocation scan bounded the symbol index by STRSZ
        // (see dynSymCount in NativeIOHook.cpp); the bound is now
        // the .dynsym count. Same verdict rules as mkdirat above;
        // the coverage line's fstatat=N is the fstatat+fstatat64
        // slot sum, and the patchlib line "libflutter.so fstatat64"
        // is the per-lib proof.
        recordNativeSymbolHealth(env, "native.NativeIOHook.fstatat64", "fstatat64");
        // Patch 77: mkdir/mkdirat ENTRY tracing — the top-of-wrapper
        // emit (NativeIO.mkdir-entry / NativeIO.mkdirat-entry) that
        // proves the wrapper fired even when the post-call line is
        // folded into the mundane bucket. Same verdict rules as
        // mkdirat above ("mkdirat" representative — the entry emit
        // lives in both my_mkdir and my_mkdirat); the first entry
        // line in LiveTrace is the proof it fires.
        recordNativeSymbolHealth(env, "native.NativeIOHook.mkdir-entry", "mkdirat");
        // Patch 77: per-library patch logging — one NativeIO.patchlib
        // LiveTrace line per newly patched (lib, symbol) pair for
        // mkdir/mkdirat/lstat64/fstatat64 (flushed by doInstallLocked
        // after each scan). Same verdict rules; "mkdirat" is the
        // representative symbol and the patchlib lines themselves
        // are the proof it fires.
        recordNativeSymbolHealth(env, "native.NativeIOHook.patchlib", "mkdirat");
#else
        recordHookHealth(env, "native.NativeIOHook.install", "SKIPPED",
                "no GOT patch on this arch (arm64 / 32-bit ARM only)");
        recordHookHealth(env, "native.NativeIOHook.ioctl", "SKIPPED",
                "no GOT patch on this arch (arm64 / 32-bit ARM only)");
        recordHookHealth(env, "native.NativeIOHook.getifaddrs", "SKIPPED",
                "no GOT patch on this arch (arm64 / 32-bit ARM only)");
        recordHookHealth(env, "native.NativeIOHook.netlink", "SKIPPED",
                "no GOT patch on this arch (arm64 / 32-bit ARM only)");
        recordHookHealth(env, "native.NativeIOHook.connect", "SKIPPED",
                "no GOT patch on this arch (arm64 / 32-bit ARM only)");
        recordHookHealth(env, "native.NativeIOHook.getaddrinfo", "SKIPPED",
                "no GOT patch on this arch (arm64 / 32-bit ARM only)");
        recordHookHealth(env, "native.NativeIOHook.statvfs", "SKIPPED",
                "no GOT patch on this arch (arm64 / 32-bit ARM only)");
        recordHookHealth(env, "native.NativeIOHook.mkdirat", "SKIPPED",
                "no GOT patch on this arch (arm64 / 32-bit ARM only)");
        recordHookHealth(env, "native.NativeIOHook.lstat64", "SKIPPED",
                "no GOT patch on this arch (arm64 / 32-bit ARM only)");
        recordHookHealth(env, "native.NativeIOHook.mkdir-entry", "SKIPPED",
                "no GOT patch on this arch (arm64 / 32-bit ARM only)");
        recordHookHealth(env, "native.NativeIOHook.patchlib", "SKIPPED",
                "no GOT patch on this arch (arm64 / 32-bit ARM only)");
#endif
        // Patch 26: shadowhook_init + bytehook_init + the four
        // __system_property_* hooks. Same per-app opt-out as the GOT hook
        // above (bytehook also rewrites GOT entries, so an app that scans
        // GOT tables would see it too). Runs only in :pN processes:
        // enableIO is reached only from IOCore.enableRedirect, called
        // only from BActivityThread.handleBindApplication.
        NativePropertyHook::install();
        // Patch 41: the step-by-step detail string (NOT logcat — the
        // Diagnostics export keeps only the last 500 logcat lines, and
        // #19's export contained zero NativeCore lines, so "see logcat"
        // diagnosed nothing). isInstalled() is UNCHANGED (stub-based):
        // hook_all returns a non-NULL stub even when the dl-monitor
        // registration failed (DLMTR) or the symbol was not found, so a
        // FAILED record ALSO requires every mandatory hook to have
        // reported OK through its hooked callback. The detail string is
        // recorded on both outcomes, so #20 shows the failing step even
        // when the hook is OK.
        std::string propDetail = NativePropertyHookStatusDetail();
        if (NativePropertyHook::isInstalled() && NativePropertyHookMandatoryHooked()) {
            recordHookHealth(env, "native.NativePropertyHook.install", "OK",
                    propDetail.c_str());
        } else {
            recordHookHealth(env, "native.NativePropertyHook.install", "FAILED",
                    propDetail.c_str());
            // Patch 46: the same failure in the audit log, so
            // Diagnostics shows it even when the reader only opens
            // hook-audit.log (HookHealth lives in a separate file).
            recordHookAuditPine(env, "native.NativePropertyHook.install", "ERROR",
                    propDetail.c_str());
        }
    } else {
        recordHookHealth(env, "native.NativeIOHook.install", "SKIPPED",
                "disabled for this app (LibcHookConfig)");
        recordHookHealth(env, "native.NativeIOHook.trace", "SKIPPED",
                "disabled for this app (LibcHookConfig)");
        recordHookHealth(env, "native.NativeIOHook.ioctl", "SKIPPED",
                "disabled for this app (LibcHookConfig)");
        recordHookHealth(env, "native.NativeIOHook.getifaddrs", "SKIPPED",
                "disabled for this app (LibcHookConfig)");
        recordHookHealth(env, "native.NativeIOHook.netlink", "SKIPPED",
                "disabled for this app (LibcHookConfig)");
        recordHookHealth(env, "native.NativeIOHook.connect", "SKIPPED",
                "disabled for this app (LibcHookConfig)");
        recordHookHealth(env, "native.NativeIOHook.getaddrinfo", "SKIPPED",
                "disabled for this app (LibcHookConfig)");
        recordHookHealth(env, "native.NativeIOHook.statvfs", "SKIPPED",
                "disabled for this app (LibcHookConfig)");
        recordHookHealth(env, "native.NativePropertyHook.install", "SKIPPED",
                "disabled for this app (LibcHookConfig)");
    }
}

void rescanIOHook(JNIEnv *env, jclass clazz) {
    if (g_libc_hook_enabled) {
        NativeIOHook::install();
    }
}

// 对容器内解压的 libunity.so 打安装位置校验补丁（纯文件改写，与 hook 开关无关）
jboolean patchUnityCompat(JNIEnv *env, jclass clazz, jstring lib_dir) {
    if (lib_dir == nullptr) return JNI_FALSE;
    const char *dir = env->GetStringUTFChars(lib_dir, JNI_FALSE);
    if (dir == nullptr) return JNI_FALSE;
    bool changed = UnityCompatPatch::patchLibDir(dir);
    env->ReleaseStringUTFChars(lib_dir, dir);
    return changed ? JNI_TRUE : JNI_FALSE;
}

// Patch 34: JNI fallback for BuildFields — writes one android.os.Build
// static field with SetStaticObjectField / SetStaticIntField, which
// bypass the Java final-field check ART applies to Field.set. Called
// from Java only for a field whose reflection write already failed.
// Fail-open by contract: any failure (class/field not found, JNI
// exception, null argument) returns JNI_FALSE and the Java side
// records REAL for the field. One shared helper does the lookup;
// the two entry points differ only in the field signature + setter.
// Patch 39: the four Build.VERSION fields (RELEASE, INCREMENTAL,
// SDK_INT, CODENAME) live on the nested android.os.Build$VERSION
// class, not on android.os.Build — the owner class is chosen by
// field name below, so the Java side stays unchanged.
static jboolean setBuildFieldImpl(JNIEnv *env, const char *name,
                                  jstring strValue, jint intValue,
                                  bool isInt) {
    if (name == nullptr) return JNI_FALSE;
    if (!isInt && strValue == nullptr) return JNI_FALSE;
    // Patch 39: Build.VERSION fields resolve against
    // "android/os/Build$VERSION"; all other Build.* fields resolve
    // against "android/os/Build". The four names are unique across
    // the two classes, so the branch cannot misroute a field.
    const char *ownerClass = "android/os/Build";
    if (strcmp(name, "RELEASE") == 0
            || strcmp(name, "INCREMENTAL") == 0
            || strcmp(name, "SDK_INT") == 0
            || strcmp(name, "CODENAME") == 0
            || strcmp(name, "SECURITY_PATCH") == 0
            || strcmp(name, "BASE_OS") == 0) {
        ownerClass = "android/os/Build$VERSION";
    }
    jclass build = env->FindClass(ownerClass);
    if (build == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return JNI_FALSE;
    }
    jfieldID fid = nullptr;
    if (isInt) {
        fid = env->GetStaticFieldID(build, name, "I");
    } else {
        fid = env->GetStaticFieldID(build, name, "Ljava/lang/String;");
    }
    if (fid == nullptr) {
        // No such field on this Android version (e.g. SOC_MODEL
        // below Android 12) — not an error, just unwritable here.
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(build);
        return JNI_FALSE;
    }
    if (isInt) {
        env->SetStaticIntField(build, fid, intValue);
    } else {
        env->SetStaticObjectField(build, fid, strValue);
    }
    env->DeleteLocalRef(build);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

jboolean setBuildField(JNIEnv *env, jclass clazz, jstring field, jstring value) {
    if (field == nullptr || value == nullptr) return JNI_FALSE;
    const char *name = env->GetStringUTFChars(field, nullptr);
    if (name == nullptr) return JNI_FALSE;
    jboolean ok = setBuildFieldImpl(env, name, value, 0, false);
    env->ReleaseStringUTFChars(field, name);
    return ok;
}

jboolean setBuildIntField(JNIEnv *env, jclass clazz, jstring field, jint value) {
    if (field == nullptr) return JNI_FALSE;
    const char *name = env->GetStringUTFChars(field, nullptr);
    if (name == nullptr) return JNI_FALSE;
    jboolean ok = setBuildFieldImpl(env, name, nullptr, value, true);
    env->ReleaseStringUTFChars(field, name);
    return ok;
}


// Patch 110: JNI fallbacks for Build.TIME (long) and the String[]
// SUPPORTED_ABIS family. Same fail-open contract as setBuildField:
// any lookup failure returns JNI_FALSE, never throws into Java.
jboolean setBuildLongField(JNIEnv *env, jclass clazz, jstring field, jlong value) {
    (void) clazz;
    if (field == nullptr) return JNI_FALSE;
    const char *name = env->GetStringUTFChars(field, nullptr);
    if (name == nullptr) return JNI_FALSE;
    jboolean ok = JNI_FALSE;
    jclass build = env->FindClass("android/os/Build");
    if (build != nullptr) {
        jfieldID fid = env->GetStaticFieldID(build, name, "J");
        if (fid != nullptr) {
            env->SetStaticLongField(build, fid, value);
            ok = env->ExceptionCheck() ? JNI_FALSE : JNI_TRUE;
        }
        env->DeleteLocalRef(build);
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->ReleaseStringUTFChars(field, name);
    return ok;
}

jboolean setBuildStringArrayField(JNIEnv *env, jclass clazz, jstring field,
                                  jobjectArray value) {
    (void) clazz;
    if (field == nullptr || value == nullptr) return JNI_FALSE;
    const char *name = env->GetStringUTFChars(field, nullptr);
    if (name == nullptr) return JNI_FALSE;
    jboolean ok = JNI_FALSE;
    jclass build = env->FindClass("android/os/Build");
    if (build != nullptr) {
        jfieldID fid = env->GetStaticFieldID(build, name,
                                             "[Ljava/lang/String;");
        if (fid != nullptr) {
            env->SetStaticObjectField(build, fid, value);
            ok = env->ExceptionCheck() ? JNI_FALSE : JNI_TRUE;
        }
        env->DeleteLocalRef(build);
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->ReleaseStringUTFChars(field, name);
    return ok;
}

// 登记 libxposed 102 模块 native_init.list 的 so 名单；模块 Java 入口里
// System.loadLibrary 这些 so 时，dlopen 包装按名单拦截并调用其 native_init
void addXposedNativeLibs(JNIEnv *env, jclass clazz, jobjectArray libs) {
    if (libs == nullptr) return;
    jsize count = env->GetArrayLength(libs);
    for (jsize i = 0; i < count; ++i) {
        jstring s = (jstring) env->GetObjectArrayElement(libs, i);
        if (s == nullptr) continue;
        const char *name = env->GetStringUTFChars(s, nullptr);
        if (name != nullptr) {
            LibXposedNative::addPendingLib(name);
            env->ReleaseStringUTFChars(s, name);
        }
        env->DeleteLocalRef(s);
    }
}

// Patch 41: JNI for NativeCore.getNativePropertyHookStatus(). Returns the
// step-by-step detail string of the last install attempt, or
// "NOT_ATTEMPTED" if install() never ran in this process. Never null, never
// throws; safe to call from Diagnostics at any time.
jstring getNativePropertyHookStatus(JNIEnv *env, jclass clazz) {
    (void) clazz;
    return env->NewStringUTF(NativePropertyHookStatusDetail().c_str());
}

// Patch 50: JNI for NativeCore.getNativeIOHookCoverageStatus(String).
// Live cumulative coverage from NativeIOHook::coverageStatus — the
// same totals the NativeIO.coverage Live Trace line carries. A null
// or empty symbol returns the aggregate line. Never null, never
// throws; safe to call from HookHealth at any time.
jstring getNativeIOHookCoverageStatus(JNIEnv *env, jclass clazz, jstring symbol) {
    (void) clazz;
    std::string symStr;
    const char *sym = nullptr;
    if (symbol != nullptr) {
        const char *chars = env->GetStringUTFChars(symbol, nullptr);
        if (chars != nullptr) {
            symStr = chars;
            env->ReleaseStringUTFChars(symbol, chars);
            sym = symStr.c_str();
        }
    }
    return env->NewStringUTF(NativeIOHook::coverageStatus(sym).c_str());
}

// Patch 73: JNI for NativeCore.setStatvfsProfile(long, long).
// Pushes the per-profile storage totals (4096-byte blocks) derived
// in Java from the profile Android ID into the native statvfs/
// statvfs64 fill. Until called, the native hook keeps the P72 fixed
// fallback (128 GiB, 38% free). Invalid (non-positive) values are
// ignored by the native side. Never throws.
void setStatvfsProfile(JNIEnv *env, jclass clazz, jlong totalBlocks, jlong baseFreeBlocks) {
    (void) env;
    (void) clazz;
    NativeIOHook::setStatvfsProfile((long long) totalBlocks, (long long) baseFreeBlocks);
}

// Patch 111 item 1: JNI for NativeCore.setNativeMacProfile(byte[],
// byte[], byte[]). Copies 6 bytes per non-null array into the
// native MAC rewrite (ioctl SIOCGIFHWADDR / getifaddrs AF_PACKET
// / netlink RTM_NEWLINK). A null or short array leaves that
// interface unrewritten. Never throws.
void setNativeMacProfile(JNIEnv *env, jclass clazz, jbyteArray wlan,
                         jbyteArray p2p, jbyteArray eth) {
    (void) clazz;
    unsigned char wlanBytes[6];
    unsigned char p2pBytes[6];
    unsigned char ethBytes[6];
    const unsigned char *wlanPtr = nullptr;
    const unsigned char *p2pPtr = nullptr;
    const unsigned char *ethPtr = nullptr;
    if (wlan != nullptr && env->GetArrayLength(wlan) >= 6) {
        env->GetByteArrayRegion(wlan, 0, 6,
                                reinterpret_cast<jbyte *>(wlanBytes));
        if (!env->ExceptionCheck()) wlanPtr = wlanBytes;
        env->ExceptionClear();
    }
    if (p2p != nullptr && env->GetArrayLength(p2p) >= 6) {
        env->GetByteArrayRegion(p2p, 0, 6,
                                reinterpret_cast<jbyte *>(p2pBytes));
        if (!env->ExceptionCheck()) p2pPtr = p2pBytes;
        env->ExceptionClear();
    }
    if (eth != nullptr && env->GetArrayLength(eth) >= 6) {
        env->GetByteArrayRegion(eth, 0, 6,
                                reinterpret_cast<jbyte *>(ethBytes));
        if (!env->ExceptionCheck()) ethPtr = ethBytes;
        env->ExceptionClear();
    }
    NativeIOHook::setNativeMacProfile(wlanPtr, p2pPtr, ethPtr);
}

static JNINativeMethod gMethods[] = {
        {"hideXposed", "()V",                                     (void *) hideXposed},
        {"addIORule",  "(Ljava/lang/String;Ljava/lang/String;)V", (void *) addIORule},
        {"setIOScope", "(Ljava/lang/String;Ljava/lang/String;ILjava/lang/String;[Ljava/lang/String;Ljava/lang/String;IILjava/lang/String;)Z", (void *) setIOScope},
        {"enableLibcHook", "(Z)V",                                (void *) enableLibcHook},
        {"enableIO",   "()V",                                     (void *) enableIO},
        {"installMakoGateHook", "()V",                             (void *) installMakoGateHook},
        {"rescanIOHook", "()V",                                   (void *) rescanIOHook},
        {"setStatvfsProfile", "(JJ)V",                             (void *) setStatvfsProfile},
        {"setNativeMacProfile", "([B[B[B)V",                       (void *) setNativeMacProfile},
        {"patchUnityCompat", "(Ljava/lang/String;)Z",             (void *) patchUnityCompat},
        {"addXposedNativeLibs", "([Ljava/lang/String;)V",         (void *) addXposedNativeLibs},
        {"getNativePropertyHookStatus", "()Ljava/lang/String;",   (void *) getNativePropertyHookStatus},
        {"getNativeIOHookCoverageStatus", "(Ljava/lang/String;)Ljava/lang/String;", (void *) getNativeIOHookCoverageStatus},
        {"setBuildField", "(Ljava/lang/String;Ljava/lang/String;)Z", (void *) setBuildField},
        {"setBuildIntField", "(Ljava/lang/String;I)Z",            (void *) setBuildIntField},
        {"setBuildLongField", "(Ljava/lang/String;J)Z",           (void *) setBuildLongField},
        {"setBuildStringArrayField", "(Ljava/lang/String;[Ljava/lang/String;)Z", (void *) setBuildStringArrayField},
        {"init",       "(I)V",                                    (void *) init},
};

int registerNativeMethods(JNIEnv *env, const char *className,
                          JNINativeMethod *gMethods, int numMethods) {
    jclass clazz;
    clazz = env->FindClass(className);
    if (clazz == nullptr) {
        return JNI_FALSE;
    }
    if (env->RegisterNatives(clazz, gMethods, numMethods) < 0) {
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

int registerNatives(JNIEnv *env) {
    if (!registerNativeMethods(env, VMCORE_CLASS, gMethods,
                               sizeof(gMethods) / sizeof(gMethods[0])))
        return JNI_FALSE;
    return JNI_TRUE;
}

void registerMethod(JNIEnv *jenv) {
    registerNatives(jenv);
}

JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *reserved) {
    JNIEnv *env;
    VMEnv.vm = vm;
    if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return JNI_EVERSION;
    }
    registerMethod(env);
    return JNI_VERSION_1_6;
}