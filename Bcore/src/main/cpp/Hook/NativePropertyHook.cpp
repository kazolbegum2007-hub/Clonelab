#include "NativePropertyHook.h"

#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cerrno>
#include <cstring>
#include <dlfcn.h>
#include <string>

#include <sys/system_properties.h>

#include "bytehook.h"
#include "shadowhook.h"

#include "../BoxCore.h"
#include "../Log.h"

namespace {

// True once the mandatory property functions are hooked.
bool s_installed = false;

// Re-entrancy guard: the fake-value lookup calls back into Java. The Java
// resolver (VirtualUserSettings getters) never reads a system property, so
// this should never trip — but if any path ever re-enters a proxy, answer
// with the real value instead of recursing.
thread_local bool s_inLookup = false;

// Per-key allowlist (see header). This is the ceiling of what may ever be
// faked; whether a key IS faked is decided by the Java resolver.
bool isAllowlisted(const char *key) {
    if (key == nullptr || key[0] == '\0') {
        return false;
    }
    if (strncmp(key, "ro.product.", 11) == 0) {
        return true;
    }
    if (strncmp(key, "ro.soc.", 7) == 0) {
        return true;
    }
    if (strncmp(key, "gsm.", 4) == 0) {
        return true;
    }
    // Patch 110 item 6: partition prefixes. The allowlist is a
    // ceiling only — the Java resolver answers a bounded key set
    // (isPatch110PropertyKey) and every other key under these
    // prefixes passes through with its real value.
    if (strncmp(key, "ro.vendor.", 10) == 0
            || strncmp(key, "ro.odm.", 7) == 0
            || strncmp(key, "ro.system.", 10) == 0
            || strncmp(key, "ro.system_ext.", 14) == 0
            || strncmp(key, "ro.build.", 9) == 0) {
        return true;
    }
    if (strcmp(key, "ro.hardware") == 0
            || strcmp(key, "ro.serialno") == 0
            || strcmp(key, "ro.boot.serialno") == 0
            || strcmp(key, "ro.boot.hardware") == 0
            || strcmp(key, "ro.board.platform") == 0
            || strcmp(key, "ro.bootloader") == 0
            // Patch 111 item 4: lcd_density (Java resolver answers
            // only when a screen preset is set; otherwise the real
            // value passes through). release_or_codename needs no
            // line here: the ro.build. prefix above covers it.
            || strcmp(key, "ro.sf.lcd_density") == 0) {
        return true;
    }
    return false;
}

// The fake value for one key, from the same Java source as the Pine hook
// (BoxCore::fakeSystemProperty -> NativeCore.getFakeSystemProperty ->
// BActivityThread.fakeSystemProperty). False = no fake for this key (pass
// through) or any failure (fail-open: pass through, never crash).
// Deliberately NOT cached: the holder is populated by applyUserProfile
// after install, and an early cached read would pin user-0's values.
// Patch 151: identity property prefixes deny-by-default.
// When the Java resolver has no fake for a key under these
// prefixes, answer empty instead of the real value (unknown
// ro.vendor.* / ro.boot.* / persist.radio.* keys carried
// real device identity). Functional version keys exempt.
bool isDenyListed(const char *key) {
    if (key == nullptr || key[0] == '\0') return false;
    if (strncmp(key, "ro.build.version.", 17) == 0
            || strcmp(key, "ro.build.type") == 0
            || strcmp(key, "ro.build.tags") == 0
            || strcmp(key, "ro.product.first_api_level") == 0) {
        return false;
    }
    static const char *const kPrefixes[] = {
            "ro.product.", "ro.vendor.", "ro.odm.", "ro.system.",
            "ro.system_ext.", "ro.soc.", "ro.board.", "ro.boot.",
            "ro.build.", "gsm.", "persist.radio.", "persist.sys.usb",
            "net.hostname", "dhcp.", "wifi.", "ro.miui.", "ro.vivo.",
            "ro.oppo.", "ro.mediatek.", "ro.crypto.", "vendor.",
            "persist.vendor.", "persist.sys.locale",
    };
    for (size_t i = 0; i < sizeof(kPrefixes) / sizeof(kPrefixes[0]); i++) {
        if (strncmp(key, kPrefixes[i], strlen(kPrefixes[i])) == 0) {
            return true;
        }
    }
    return strcmp(key, "ro.hardware") == 0
            || strcmp(key, "ro.serialno") == 0
            || strcmp(key, "ro.bootloader") == 0;
}

bool lookupFake(const char *key, std::string *out) {
    if (s_inLookup) {
        return false;
    }
    s_inLookup = true;
    bool ok = false;
    try {
        ok = BoxCore::fakeSystemProperty(key, out);
    } catch (...) {
        ok = false;
    }
    s_inLookup = false;
    return ok;
}

// Copy a fake value into a PROP_VALUE_MAX buffer, truncating if needed.
// Returns the length that __system_property_get/read report for it.
int copyFakeValue(char *dst, const std::string &fake) {
    if (dst == nullptr) {
        return static_cast<int>(fake.size());
    }
    size_t len = fake.size();
    if (len >= PROP_VALUE_MAX) {
        len = PROP_VALUE_MAX - 1;
    }
    memcpy(dst, fake.data(), len);
    dst[len] = '\0';
    return static_cast<int>(len);
}

int prop_get_proxy(const char *name, char *value) {
    BYTEHOOK_STACK_SCOPE();
    if (name != nullptr && value != nullptr && isAllowlisted(name)) {
        try {
            std::string fake;
            if (lookupFake(name, &fake)) {
                return copyFakeValue(value, fake);
            }
        } catch (...) {
        }
    }
    if (name != nullptr && value != nullptr && isDenyListed(name)) {
        value[0] = '\0';
        return 0;
    }
    return BYTEHOOK_CALL_PREV(prop_get_proxy, name, value);
}

const prop_info *prop_find_proxy(const char *name) {
    BYTEHOOK_STACK_SCOPE();
    // Transparent forwarder, deliberately: returning NULL for a faked key
    // would make callers fall back to a default instead of the fake value,
    // and returning a fabricated prop_info is unsafe (opaque struct backed
    // by the property shared memory). The real prop_info is returned; the
    // value substitution happens in prop_read_proxy, which every legitimate
    // reader must call to get a value out of a prop_info.
    return BYTEHOOK_CALL_PREV(prop_find_proxy, name);
}

int prop_read_proxy(const prop_info *pi, char *name, char *value) {
    BYTEHOOK_STACK_SCOPE();
    // Read through the real function into scratch buffers first: callers
    // such as libbase's CachedProperty pass name == NULL (they already
    // know the key), so the key must be learned from the real read.
    char realName[PROP_NAME_MAX];
    char realValue[PROP_VALUE_MAX];
    int len = BYTEHOOK_CALL_PREV(prop_read_proxy, pi, realName, realValue);
    if (len < 0) {
        return len;
    }
    if (isAllowlisted(realName)) {
        try {
            std::string fake;
            if (lookupFake(realName, &fake)) {
                if (name != nullptr) {
                    strncpy(name, realName, PROP_NAME_MAX - 1);
                    name[PROP_NAME_MAX - 1] = '\0';
                }
                return copyFakeValue(value, fake);
            }
        } catch (...) {
            // Fall through to the real value below. Never crash the clone.
        }
    }
    if (isDenyListed(realName)) {
        if (name != nullptr) {
            strncpy(name, realName, PROP_NAME_MAX - 1);
            name[PROP_NAME_MAX - 1] = '\0';
        }
        if (value != nullptr) value[0] = '\0';
        return 0;
    }
    if (name != nullptr) {
        strncpy(name, realName, PROP_NAME_MAX - 1);
        name[PROP_NAME_MAX - 1] = '\0';
    }
    if (value != nullptr) {
        strncpy(value, realValue, PROP_VALUE_MAX - 1);
        value[PROP_VALUE_MAX - 1] = '\0';
    }
    return len;
}


// Patch 110 item 6: __system_property_read_callback (API 26+) —
// the path modern libbase (android::base::GetProperty /
// CachedProperty on newer Android) uses instead of
// __system_property_read. Without this hook those readers got
// the real value even when get/read were faked. The proxy wraps
// the caller's callback+cookie in a stack struct and hands libc
// a trampoline; the trampoline substitutes the fake value for
// allowlisted keys (same Java resolver, same fail-open rule:
// unknown key or any failure = real name/value/serial untouched).
// The real function invokes the callback synchronously before
// returning, so the stack struct outlives every trampoline call.
struct ReadCallbackWrap {
    void (*callback)(void *cookie, const char *name,
                     const char *value, uint32_t serial);
    void *cookie;
};

void prop_read_callback_trampoline(void *cookie, const char *name,
                                   const char *value, uint32_t serial) {
    ReadCallbackWrap *wrap = static_cast<ReadCallbackWrap *>(cookie);
    if (wrap == nullptr || wrap->callback == nullptr) {
        return;
    }
    if (name != nullptr && isAllowlisted(name)) {
        try {
            std::string fake;
            if (lookupFake(name, &fake)) {
                wrap->callback(wrap->cookie, name, fake.c_str(), serial);
                return;
            }
        } catch (...) {
            // Fall through to the real value below.
        }
    }
    if (name != nullptr && isDenyListed(name)) {
        wrap->callback(wrap->cookie, name, "", serial);
        return;
    }
    wrap->callback(wrap->cookie, name, value, serial);
}

void prop_read_callback_proxy(
        const prop_info *pi,
        void (*callback)(void *cookie, const char *name,
                         const char *value, uint32_t serial),
        void *cookie) {
    BYTEHOOK_STACK_SCOPE();
    if (callback == nullptr) {
        BYTEHOOK_CALL_PREV(prop_read_callback_proxy, pi, callback, cookie);
        return;
    }
    ReadCallbackWrap wrap;
    wrap.callback = callback;
    wrap.cookie = cookie;
    BYTEHOOK_CALL_PREV(prop_read_callback_proxy, pi,
                       prop_read_callback_trampoline,
                       static_cast<void *>(&wrap));
}

int prop_foreach_proxy(void (*propfn)(const prop_info *pi, void *cookie),
                       void *cookie) {
    BYTEHOOK_STACK_SCOPE();
    // Transparent forwarder, deliberately: there is no safe fake prop_info
    // to hand the callback. The callback's own value reads go through
    // __system_property_read — which this file hooks — so an enumerated
    // faked key still reports its fake value to any reader that uses the
    // public API.
    return BYTEHOOK_CALL_PREV(prop_foreach_proxy, propfn, cookie);
}

// ---- Patch 41: per-step error capture ------------------------------------
// Diagnostics #19 proved isInstalled() false on the iQOO Android 16 phone
// but NOT which step failed: install() only logged the aggregate, and the
// "see logcat" pointer in BoxCore was dead — the export keeps only the
// last 500 logcat lines, install runs ~5 s before the first kept line,
// and the export contains zero NativeCore-tagged lines at all.
// So every step's code is captured here, and the detail string built from
// it travels to Java (NativeCore.getNativePropertyHookStatus) and into the
// HookHealth reason, which IS in the export file.
//
// What the codes mean (bytehook.h / shadowhook.h):
//   shadowhook_init: 0 OK, else SHADOWHOOK_ERRNO_* (7 INIT_ERRNO,
//     8 INIT_SIGSEGV, 9 INIT_SIGBUS, 11 INIT_SAFE, 12 INIT_LINKER,
//     13 INIT_HUB, 39 INIT_TASK, 45 DISABLED).
//   bytehook_init: 0 OK, else BYTEHOOK_STATUS_CODE_* (3 INITERR_SYM =
//     bh_linker_init, 9 INITERR_SIG = bytesig_init, 24 INITERR_CFI =
//     bh_cfi_disable_slowpath, 26 INITERR_SAFE = bh_safe_init,
//     27 INITERR_HUB = bh_hub_init). bytehook_init is sticky/idempotent:
//     a second call returns the first call's errno, so a retry is useless.
// Per-symbol hook_all value:
//   0   = at least one already-loaded caller ELF got its GOT patched.
//   -1  = bytehook_hook_all returned NULL (bytehook uninitialised, or OOM).
//   10  = DLMTR: the dl-init/fini monitor registration failed, so
//         bh_task_manager_hook returned WITHOUT hooking anything —
//         this is what a shadowhook_init failure causes downstream,
//         even though bytehook_init itself may still return OK.
//   13  = NOSYM: dlsym(RTLD_DEFAULT) cannot find the symbol in libc.
//   255 = no callback fired: no already-loaded caller imports this
//         symbol yet (the AUTOMATIC dl-monitor still hooks future loads,
//         if it registered). NOT an error by itself.
// Note the pre-existing gate this capture exposes: hook_all returns a
// non-NULL stub even when the monitor failed (10) or the callee symbol
// was not found, so the old stub!=NULL check alone could report
// installed=true with nothing hooked. isInstalled() itself is UNCHANGED
// (stub-based, per contract); the stricter mandatory_ok check lives in
// NativePropertyHookMandatoryHooked() and is used only by BoxCore's
// HookHealth record and the detail string.
//
// ---- Patch 46: root causes of Diagnostics #21's
// "shadowhook_init=12 bytehook_init=9" (both users, iQOO Android 16) ----
// Read from the vendored sources (no phone log needed — both are
// deterministic in this build):
// (1) bytehook_init=9 INITERR_SIG: shadowhook_init runs FIRST and its
//     bytesig_init(SIGSEGV) + bytesig_init(SIGBUS) succeed, filling the
//     shared bytesig_signal_array. bytehook_init then calls the SAME
//     bytesig_init (single compiled bytesig.c — Patch 37 dropped
//     bytehook's copy to fix the duplicate-symbol link error), which
//     returns -1 when the slot is already taken (bytesig.c:193).
//     Upstream this never happens: bytehook and shadowhook ship as
//     separate .so files, each with its own bytesig statics. Swapping
//     the init order does NOT fix it (the second init always fails);
//     the fix is bytesig_init idempotency (return 0 when already
//     registered) in vendored bytesig.c — NOT applied here: that file
//     is outside this worker's scope, and no native code is changed
//     on a guess. install() logs the diagnosis when it is certain
//     (shadowhook's bytesig completed — see shadowhookBytesigRegistered).
// (2) shadowhook_init=12 INIT_LINKER: sh_linker_init() fails, and the
//     last step of its hook setup dlopens "libshadowhook_nothing.so"
//     (sh_linker.c sh_linker_hook_call_ctors_dtors) to scan the soinfo
//     layout — that dummy lib is NOT built or packaged by this repo
//     (no CMake target, no such file anywhere in the repo), so the
//     dlopen fails and init dies even if the soinfo symbols and the
//     call_constructors/call_destructors hooks succeed. Whether the
//     failure is at the symbol lookup, the hook, or the nothing-dlopen
//     is what collectProbes() distinguishes in #22 (linker_syms +
//     nothing_so). Adding the nothing lib is a new .so — forbidden
//     by this patch's constraints — so no fix is applied here either.
// Consequence until both are fixed: bytehook never initialises, so
// hook_all is never reached and native ro.* reads stay real (the
// Java/native mismatch seen in #21). install() stays fail-open:
// FAILED is reported, the clone keeps running on the Java hooks.
static bool s_attempted = false;
static int s_shadowhookErr = -1;  // -1 = not attempted yet
static int s_bytehookErr = -1;    // -1 = not attempted yet
static const char *kHookSyms[5] = {
    "__system_property_get",
    "__system_property_find",
    "__system_property_read",
    "__system_property_foreach",
    "__system_property_read_callback",
};
static int s_hookStatus[5] = {
    BYTEHOOK_STATUS_CODE_MAX, BYTEHOOK_STATUS_CODE_MAX,
    BYTEHOOK_STATUS_CODE_MAX, BYTEHOOK_STATUS_CODE_MAX,
    BYTEHOOK_STATUS_CODE_MAX,
};
static int s_hookOkCallers[5] = {0, 0, 0, 0, 0};
static bool s_hookStubNull[5] = {false, false, false, false, false};

// ---- Patch 46: failure detail + read-only probes -----------------------
// Captured in install() so the detail string (which travels to Java and
// into the HookHealth file — logcat is NOT a reliable channel here)
// names the failing step instead of only the aggregate codes.
static int s_shInitErrno = -1;  // shadowhook_get_init_errno(): sticky one-shot init result
static int s_shErrno = -1;      // shadowhook_get_errno(): TLS errno at failure time
static int s_errno = 0;         // C errno, captured immediately after shadowhook_init
static const char *s_failStep = nullptr;  // first failing step (null = none yet)
static int s_apiLevel = -1;     // ro.build.version.sdk, -1 = unreadable
static bool s_ctorsSym = false; // dlsym soinfo::call_constructors visible
static bool s_dtorsSym = false; // dlsym soinfo::call_destructors visible
static bool s_nothingSo = false;// dlopen libshadowhook_nothing.so succeeded
static bool s_probesDone = false;

// First failing step wins: shadowhook_init fails before bytehook_init
// is attempted, so the detail string names the earliest failure.
static void noteFailStep(const char *step) {
    if (s_failStep == nullptr) {
        s_failStep = step;
    }
}

// bytehook has NO to_errmsg API (bytehook.h exposes no errno/errmsg
// getter), so the init-code names come from the BYTEHOOK_STATUS_CODE_*
// defines in the vendored bytehook.h. Only the codes bytehook_init can
// return are named; anything else is UNKNOWN.
static const char *bytehookCodeName(int code) {
    switch (code) {
        case BYTEHOOK_STATUS_CODE_OK: return "OK";
        case BYTEHOOK_STATUS_CODE_INITERR_INVALID_ARG: return "INITERR_INVALID_ARG";
        case BYTEHOOK_STATUS_CODE_INITERR_SYM: return "INITERR_SYM(bh_linker_init)";
        case BYTEHOOK_STATUS_CODE_INITERR_TASK: return "INITERR_TASK";
        case BYTEHOOK_STATUS_CODE_INITERR_HOOK: return "INITERR_HOOK";
        case BYTEHOOK_STATUS_CODE_INITERR_ELF: return "INITERR_ELF";
        case BYTEHOOK_STATUS_CODE_INITERR_ELF_REFR: return "INITERR_ELF_REFR";
        case BYTEHOOK_STATUS_CODE_INITERR_TRAMPO: return "INITERR_TRAMPO";
        case BYTEHOOK_STATUS_CODE_INITERR_SIG: return "INITERR_SIG(bytesig_init)";
        case BYTEHOOK_STATUS_CODE_INITERR_DLMTR: return "INITERR_DLMTR";
        case BYTEHOOK_STATUS_CODE_INITERR_CFI: return "INITERR_CFI";
        case BYTEHOOK_STATUS_CODE_INITERR_SAFE: return "INITERR_SAFE";
        case BYTEHOOK_STATUS_CODE_INITERR_HUB: return "INITERR_HUB";
        default: return "UNKNOWN";
    }
}

// Did shadowhook_init get PAST its bytesig_init(SIGSEGV/SIGBUS) calls?
// Init order in vendored shadowhook.c shadowhook_init(): INIT_ERRNO(7)
// -> DISABLED(45) -> INVALID_ARG(3) -> bytesig SIGSEGV(8) -> bytesig
// SIGBUS(9) -> SAFE(11) -> LINKER(12) -> TASK(39) -> OK(0). So a return
// of 0/11/12/13/39 means both handlers are registered; 7/45/3/8/9
// means bytesig never completed. Used only to decide whether a
// bytehook INITERR_SIG is the double-registration (certain) or a
// first-time bytesig failure (unknown cause).
static bool shadowhookBytesigRegistered(int shErr) {
    return shErr == SHADOWHOOK_ERRNO_OK
            || shErr == SHADOWHOOK_ERRNO_INIT_SAFE
            || shErr == SHADOWHOOK_ERRNO_INIT_LINKER
            || shErr == SHADOWHOOK_ERRNO_INIT_HUB
            || shErr == SHADOWHOOK_ERRNO_INIT_TASK;
}

// Read-only diagnostic probes — no hooking, no writes, no behaviour
// change. They run AFTER the init attempts, only to explain a failure
// in the next Diagnostics export:
//   api: ro.build.version.sdk (Android 16 = 36 on the iQOO phone).
//   linker_syms: whether the two soinfo::call_* symbols shadowhook's
//     sh_linker_init needs are visible via dlsym(RTLD_DEFAULT). 0 =
//     the linker no longer exports them on this Android version, so
//     sh_linker_get_symbol_info() fails and shadowhook_init dies with
//     INIT_LINKER before any hook is attempted.
//   nothing_so: dlopen("libshadowhook_nothing.so") — shadowhook's
//     sh_linker_hook_call_ctors_dtors() dlopens this dummy lib to scan
//     the soinfo layout, and fails the whole init when it is absent.
//     The lib is NOT built or packaged by this repo's CMakeLists
//     (no such target, no such file anywhere in the repo), so this
//     probe is expected to read 0 until a later patch adds it.
//     dlopen+dlclose of an (empty) lib is inert: it has no JNI_OnLoad
//     and no constructors with side effects; on the failure path the
//     hooks are down anyway, so nothing can observe the load.
static void collectProbes() {
    if (s_probesDone) {
        return;
    }
    s_probesDone = true;
    char sdk[PROP_VALUE_MAX];
    if (__system_property_get("ro.build.version.sdk", sdk) > 0) {
        s_apiLevel = atoi(sdk);
    }
    s_ctorsSym = dlsym(RTLD_DEFAULT,
            "__dl__ZN6soinfo17call_constructorsEv") != NULL;
    s_dtorsSym = dlsym(RTLD_DEFAULT,
            "__dl__ZN6soinfo16call_destructorsEv") != NULL;
    void *h = dlopen("libshadowhook_nothing.so", RTLD_NOW);
    if (h != NULL) {
        s_nothingSo = true;
        dlclose(h);
    } else {
        s_nothingSo = false;
    }
}

// bytehook_hooked_t, one call per already-loaded caller ELF hooked (or
// failed) for this symbol, fired synchronously inside bytehook_hook_all;
// plus one call with caller_path_name==NULL and status 10 (DLMTR) if the
// dl-init/fini monitor registration failed. For hook_all tasks the
// per-caller NOSYM results NEVER reach this callback (bh_task_do_hooked_
// callback returns early for NOSYM/READ_ELF on non-single tasks), so a
// symbol with no callback is disambiguated with dlsym() in install().
// hook_all's hooked_arg carries the symbol index. Writes here can also
// happen later, when the AUTOMATIC monitor hooks a newly dlopen'd lib —
// plain ints, same as bytehook's own status handling; install-time reads
// happen-before any Diagnostics read.
static void onHooked(bytehook_stub_t /*stub*/, int status_code,
                     const char * /*caller_path_name*/,
                     const char * /*sym_name*/, void * /*new_func*/,
                     void * /*prev_func*/, void *arg) {
    int idx = static_cast<int>(reinterpret_cast<intptr_t>(arg));
    if (idx < 0 || idx > 4) {
        return;
    }
    if (status_code == BYTEHOOK_STATUS_CODE_OK) {
        s_hookOkCallers[idx]++;
        s_hookStatus[idx] = BYTEHOOK_STATUS_CODE_OK;
    } else if (s_hookStatus[idx] != BYTEHOOK_STATUS_CODE_OK) {
        s_hookStatus[idx] = status_code;
    }
}

// "NOT_ATTEMPTED" before any install() call, else e.g.
// "shadowhook_init=12 sh_msg=\"Init linker mod failed\" sh_init_errno=12 sh_errno=0 errno=0 bytehook_init=9 bh_msg=\"INITERR_SIG(bytesig_init)\" fail_step=bytehook_init api=36 linker_syms=ctors:1/dtors:1 nothing_so=0 hook_all:__system_property_get=-1
//  __system_property_find=-1 __system_property_read=-1
//  __system_property_foreach=-1 installed=0 mandatory_ok=0"
// (Patch 46: sh_msg from shadowhook_to_errmsg(), bh_msg from the
// bytehook code table — bytehook has no errmsg API — plus the failing
// step and the read-only probes. Single line, no newlines, so it
// survives HookHealth.sanitize() and the one-line file format.)
static std::string buildStatusDetail() {
    if (!s_attempted) {
        return "NOT_ATTEMPTED";
    }
    bool mandatoryOk = (s_hookStatus[0] == BYTEHOOK_STATUS_CODE_OK &&
                        s_hookStatus[1] == BYTEHOOK_STATUS_CODE_OK &&
                        s_hookStatus[2] == BYTEHOOK_STATUS_CODE_OK);
    char buf[1024];
    int n = snprintf(buf, sizeof(buf),
            "shadowhook_init=%d sh_msg=\"%s\" sh_init_errno=%d sh_errno=%d errno=%d bytehook_init=%d bh_msg=\"%s\" fail_step=%s api=%d linker_syms=ctors:%d/dtors:%d nothing_so=%d hook_all:%s=%d %s=%d %s=%d %s=%d %s=%d installed=%d mandatory_ok=%d",
            s_shadowhookErr, shadowhook_to_errmsg(s_shadowhookErr),
            s_shInitErrno, s_shErrno, s_errno,
            s_bytehookErr, bytehookCodeName(s_bytehookErr),
            s_failStep != nullptr ? s_failStep : "none", s_apiLevel,
            s_ctorsSym ? 1 : 0, s_dtorsSym ? 1 : 0, s_nothingSo ? 1 : 0,
            kHookSyms[0], s_hookStubNull[0] ? -1 : s_hookStatus[0],
            kHookSyms[1], s_hookStubNull[1] ? -1 : s_hookStatus[1],
            kHookSyms[2], s_hookStubNull[2] ? -1 : s_hookStatus[2],
            kHookSyms[3], s_hookStubNull[3] ? -1 : s_hookStatus[3],
            kHookSyms[4], s_hookStubNull[4] ? -1 : s_hookStatus[4],
            s_installed ? 1 : 0,
            mandatoryOk ? 1 : 0);
    if (n < 0) {
        return "ERROR_FORMATTING_STATUS";
    }
    size_t len = static_cast<size_t>(n);
    if (len >= sizeof(buf)) {
        len = sizeof(buf) - 1;
    }
    return std::string(buf, len);
}

} // namespace

// Patch 41: free-function accessors for BoxCore.cpp / JNI. Declared in
// BoxCore.cpp (not in NativePropertyHook.h — the header stays untouched).
std::string NativePropertyHookStatusDetail() {
    return buildStatusDetail();
}

bool NativePropertyHookMandatoryHooked() {
    return s_hookStatus[0] == BYTEHOOK_STATUS_CODE_OK &&
           s_hookStatus[1] == BYTEHOOK_STATUS_CODE_OK &&
           s_hookStatus[2] == BYTEHOOK_STATUS_CODE_OK;
}

bool NativePropertyHook::isInstalled() {
    return s_installed;
}

void NativePropertyHook::install() {
    if (s_installed) {
        return;
    }
    s_attempted = true;
    // Order is mandatory (PLAN.md §7): bytehook's dl-init/fini monitor
    // registers a shadowhook callback, so shadowhook must be initialised
    // first — reversed order fails hook setup on arm64 with
    // BYTEHOOK_STATUS_CODE_INITERR_DLMTR. (Order verified in Patch 41:
    // this file already does shadowhook first, bytehook second.)
    // Patch 46: the order is NOT a fix for the #21 bytehook INITERR_SIG
    // either — reversed, shadowhook's bytesig_init fails instead
    // (INIT_SIGSEGV), because both inits share one bytesig.c.
    int shErr = shadowhook_init(SHADOWHOOK_MODE_SHARED, false);
    s_shadowhookErr = shErr;
    // Patch 46: capture the failure detail NOW — errno is clobbered by
    // the next libc call (including ALOGE itself). shadowhook_get_errno()
    // is the TLS errno (sh_errno_get); shadowhook_get_init_errno() is the
    // sticky one-shot init result (a retry returns the same code).
    s_errno = errno;
    s_shErrno = shadowhook_get_errno();
    s_shInitErrno = shadowhook_get_init_errno();
    if (shErr != SHADOWHOOK_ERRNO_OK) {
        noteFailStep("shadowhook_init");
        // Patch 41: was ALOGD + continue. A shadowhook failure is fatal
        // to this hook even if bytehook_init below returns OK, because
        // bytehook's dl-init/fini monitor registration needs shadowhook —
        // bh_task_manager_hook then fails with DLMTR and hooks nothing.
        // Logged at ERROR now, and the code is kept in s_shadowhookErr
        // for the detail string (logcat alone is not a reliable channel:
        // Diagnostics keeps only the last 500 lines).
        ALOGE("NativePropertyHook: shadowhook_init failed: %d (%s) init_errno=%d sh_errno=%d errno=%d (%s)",
              shErr, shadowhook_to_errmsg(shErr), s_shInitErrno, s_shErrno,
              s_errno, strerror(s_errno));
    }
    int bhErr = bytehook_init(BYTEHOOK_MODE_AUTOMATIC, false);
    s_bytehookErr = bhErr;
    if (bhErr != BYTEHOOK_STATUS_CODE_OK) {
        noteFailStep("bytehook_init");
        ALOGE("NativePropertyHook: bytehook_init failed: %d (%s)", bhErr,
              bytehookCodeName(bhErr));
        if (bhErr == BYTEHOOK_STATUS_CODE_INITERR_SIG
                && shadowhookBytesigRegistered(shErr)) {
            // Patch 46: certain, not a guess — shadowhook_init already
            // registered both signal handlers in the ONE shared
            // bytesig.c (Patch 37 merge), so bytehook's bytesig_init
            // re-registration fails. Fix = bytesig_init idempotency in
            // vendored bytesig.c (outside this worker's scope); init
            // order swap does NOT help (the second init always fails).
            ALOGE("NativePropertyHook: bytehook INITERR_SIG cause: "
                  "bytesig_init re-registration — shadowhook_init already "
                  "registered SIGSEGV/SIGBUS in the shared bytesig.c");
        }
        // hook_all is never reached, so all four stubs are NULL by
        // contract (bytehook_hook_all returns NULL while uninitialised).
        for (int i = 0; i < 5; i++) {
            s_hookStubNull[i] = true;
        }
        collectProbes();
        ALOGE("NativePropertyHook: install FAILED: %s",
              NativePropertyHookStatusDetail().c_str());
        return;
    }

    // Per-symbol hooked callback (was NULL: per-caller failures were
    // invisible). The symbol index travels as hooked_arg.
    void *kProxies[5] = {
        (void *)prop_get_proxy,
        (void *)prop_find_proxy,
        (void *)prop_read_proxy,
        (void *)prop_foreach_proxy,
        (void *)prop_read_callback_proxy,
    };
    bytehook_stub_t stubs[5];
    for (int i = 0; i < 5; i++) {
        stubs[i] = bytehook_hook_all(
                "libc.so", kHookSyms[i], kProxies[i], onHooked,
                reinterpret_cast<void *>(static_cast<intptr_t>(i)));
        s_hookStubNull[i] = (stubs[i] == NULL);
        if (!s_hookStubNull[i] && s_hookStatus[i] == BYTEHOOK_STATUS_CODE_MAX) {
            // No callback fired: either no already-loaded caller imports
            // this symbol, or the callee address lookup found no export
            // (bh_task_check_pre_hook fails silently). dlsym tells the
            // two apart; 255 (no caller yet) is kept otherwise.
            if (dlsym(RTLD_DEFAULT, kHookSyms[i]) == NULL) {
                s_hookStatus[i] = BYTEHOOK_STATUS_CODE_NOSYM;
            }
        }
    }
    // __system_property_foreach exists only on API 26+. On older devices
    // the lookup fails with NOSYM — best effort, not fatal: the read proxy
    // still covers every enumerated reader that uses the public API.
    if (stubs[3] == NULL) {
        ALOGD("NativePropertyHook: __system_property_foreach hook skipped "
              "(absent below API 26 or NOSYM)");
    }
    // Patch 110: __system_property_read_callback also exists only
    // on API 26+ — same best-effort rule as foreach, never fatal.
    if (stubs[4] == NULL) {
        ALOGD("NativePropertyHook: __system_property_read_callback hook "
              "skipped (absent below API 26 or NOSYM)");
    }

    if (stubs[0] == NULL || stubs[1] == NULL || stubs[2] == NULL) {
        noteFailStep("hook_all");
        collectProbes();
        ALOGE("NativePropertyHook: install FAILED: %s",
              NativePropertyHookStatusDetail().c_str());
        return;
    }
    s_installed = true;
    collectProbes();
    ALOGD("NativePropertyHook: installed (get/find/read/foreach/read_callback, foreach=%s, read_callback=%s) %s",
          stubs[3] != NULL ? "yes" : "skipped",
          stubs[4] != NULL ? "yes" : "skipped",
          NativePropertyHookStatusDetail().c_str());
}
