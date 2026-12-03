#include "NativePropertyHook.h"

#include <cstring>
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

} // namespace

bool NativePropertyHook::isInstalled() {
    return s_installed;
}

void NativePropertyHook::install() {
    if (s_installed) {
        return;
    }
    // Order is mandatory (PLAN.md §7): bytehook's dl-init/fini monitor
    // registers a shadowhook callback, so shadowhook must be initialised
    // first — reversed order fails hook setup on arm64 with
    // BYTEHOOK_STATUS_CODE_INITERR_DLMTR.
    int shErr = shadowhook_init(SHADOWHOOK_MODE_SHARED, false);
    if (shErr != SHADOWHOOK_ERRNO_OK) {
        ALOGD("NativePropertyHook: shadowhook_init failed: %d (%s)",
              shErr, shadowhook_to_errmsg(shErr));
    }
    int bhErr = bytehook_init(BYTEHOOK_MODE_AUTOMATIC, false);
    if (bhErr != BYTEHOOK_STATUS_CODE_OK) {
        ALOGE("NativePropertyHook: bytehook_init failed: %d", bhErr);
        return;
    }

    bytehook_stub_t getStub = bytehook_hook_all(
            "libc.so", "__system_property_get", (void *)prop_get_proxy, NULL, NULL);
    bytehook_stub_t findStub = bytehook_hook_all(
            "libc.so", "__system_property_find", (void *)prop_find_proxy, NULL, NULL);
    bytehook_stub_t readStub = bytehook_hook_all(
            "libc.so", "__system_property_read", (void *)prop_read_proxy, NULL, NULL);
    // __system_property_foreach exists only on API 26+. On older devices
    // the lookup fails with NOSYM — best effort, not fatal: the read proxy
    // still covers every enumerated reader that uses the public API.
    bytehook_stub_t foreachStub = bytehook_hook_all(
            "libc.so", "__system_property_foreach", (void *)prop_foreach_proxy, NULL, NULL);
    if (foreachStub == NULL) {
        ALOGD("NativePropertyHook: __system_property_foreach hook skipped "
              "(absent below API 26 or NOSYM)");
    }

    if (getStub == NULL || findStub == NULL || readStub == NULL) {
        ALOGE("NativePropertyHook: hook failed (get=%p find=%p read=%p foreach=%p)",
              getStub, findStub, readStub, foreachStub);
        return;
    }
    s_installed = true;
    ALOGD("NativePropertyHook: installed (get/find/read/foreach, foreach=%s)",
          foreachStub != NULL ? "yes" : "skipped");
}
