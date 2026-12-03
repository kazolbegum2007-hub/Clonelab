#include "NativePropertyHook.h"

#include <cstdint>
#include <cstdio>
#include <cstring>
#include <dlfcn.h>
#include <string>

#include <sys/system_properties.h>

#include "bytehook.h"
#include "shadowhook.h"

#include "../BoxCore.h"
#include "../Log.h"

namespace {

// True once all four property functions are hooked.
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
    if (strcmp(key, "ro.build.id") == 0
            || strcmp(key, "ro.build.fingerprint") == 0
            || strcmp(key, "ro.build.version.release") == 0
            || strcmp(key, "ro.build.version.incremental") == 0
            || strcmp(key, "ro.build.tags") == 0
            || strcmp(key, "ro.build.type") == 0
            || strcmp(key, "ro.hardware") == 0
            || strcmp(key, "ro.serialno") == 0) {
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
            // Fall through to the real value below. Never crash the clone.
        }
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
static bool s_attempted = false;
static int s_shadowhookErr = -1;  // -1 = not attempted yet
static int s_bytehookErr = -1;    // -1 = not attempted yet
static const char *kHookSyms[4] = {
    "__system_property_get",
    "__system_property_find",
    "__system_property_read",
    "__system_property_foreach",
};
static int s_hookStatus[4] = {
    BYTEHOOK_STATUS_CODE_MAX, BYTEHOOK_STATUS_CODE_MAX,
    BYTEHOOK_STATUS_CODE_MAX, BYTEHOOK_STATUS_CODE_MAX,
};
static int s_hookOkCallers[4] = {0, 0, 0, 0};
static bool s_hookStubNull[4] = {false, false, false, false};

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
    if (idx < 0 || idx > 3) {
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
// "shadowhook_init=0 bytehook_init=0 hook_all:__system_property_get=0
//  __system_property_find=0 __system_property_read=0
//  __system_property_foreach=255 installed=1 mandatory_ok=1"
static std::string buildStatusDetail() {
    if (!s_attempted) {
        return "NOT_ATTEMPTED";
    }
    bool mandatoryOk = (s_hookStatus[0] == BYTEHOOK_STATUS_CODE_OK &&
                        s_hookStatus[1] == BYTEHOOK_STATUS_CODE_OK &&
                        s_hookStatus[2] == BYTEHOOK_STATUS_CODE_OK);
    char buf[512];
    int n = snprintf(buf, sizeof(buf),
            "shadowhook_init=%d bytehook_init=%d hook_all:%s=%d %s=%d %s=%d %s=%d installed=%d mandatory_ok=%d",
            s_shadowhookErr, s_bytehookErr,
            kHookSyms[0], s_hookStubNull[0] ? -1 : s_hookStatus[0],
            kHookSyms[1], s_hookStubNull[1] ? -1 : s_hookStatus[1],
            kHookSyms[2], s_hookStubNull[2] ? -1 : s_hookStatus[2],
            kHookSyms[3], s_hookStubNull[3] ? -1 : s_hookStatus[3],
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
    int shErr = shadowhook_init(SHADOWHOOK_MODE_SHARED, false);
    s_shadowhookErr = shErr;
    if (shErr != SHADOWHOOK_ERRNO_OK) {
        // Patch 41: was ALOGD + continue. A shadowhook failure is fatal
        // to this hook even if bytehook_init below returns OK, because
        // bytehook's dl-init/fini monitor registration needs shadowhook —
        // bh_task_manager_hook then fails with DLMTR and hooks nothing.
        // Logged at ERROR now, and the code is kept in s_shadowhookErr
        // for the detail string (logcat alone is not a reliable channel:
        // Diagnostics keeps only the last 500 lines).
        ALOGE("NativePropertyHook: shadowhook_init failed: %d (%s)",
              shErr, shadowhook_to_errmsg(shErr));
    }
    int bhErr = bytehook_init(BYTEHOOK_MODE_AUTOMATIC, false);
    s_bytehookErr = bhErr;
    if (bhErr != BYTEHOOK_STATUS_CODE_OK) {
        ALOGE("NativePropertyHook: bytehook_init failed: %d", bhErr);
        // hook_all is never reached, so all four stubs are NULL by
        // contract (bytehook_hook_all returns NULL while uninitialised).
        for (int i = 0; i < 4; i++) {
            s_hookStubNull[i] = true;
        }
        ALOGE("NativePropertyHook: install FAILED: %s",
              NativePropertyHookStatusDetail().c_str());
        return;
    }

    // Per-symbol hooked callback (was NULL: per-caller failures were
    // invisible). The symbol index travels as hooked_arg.
    void *kProxies[4] = {
        (void *)prop_get_proxy,
        (void *)prop_find_proxy,
        (void *)prop_read_proxy,
        (void *)prop_foreach_proxy,
    };
    bytehook_stub_t stubs[4];
    for (int i = 0; i < 4; i++) {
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

    if (stubs[0] == NULL || stubs[1] == NULL || stubs[2] == NULL) {
        ALOGE("NativePropertyHook: install FAILED: %s",
              NativePropertyHookStatusDetail().c_str());
        return;
    }
    s_installed = true;
    ALOGD("NativePropertyHook: installed (get/find/read/foreach, foreach=%s) %s",
          stubs[3] != NULL ? "yes" : "skipped",
          NativePropertyHookStatusDetail().c_str());
}
