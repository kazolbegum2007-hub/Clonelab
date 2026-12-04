//
// NativePropertyHook — native __system_property_* hook (Patch 26).
//
// Why this exists: the Java Pine hook in BActivityThread.fakeSystemProperties
// only covers SystemProperties.get() — the Java path. Native code (app .so,
// fingerprint libs, libbase CachedProperty) reads the same keys through
// libc's __system_property_get/find/read/foreach, which never touches Java.
// Without this hook a clone's native reader still sees the real phone's
// model / fingerprint / serial / operator.
//
// How it works: bytehook PLT hooks on "libc.so" for all four functions
// (PLAN.md §8). All four are required — hooking only get leaks real values
// through libbase's CachedProperty, which caches a prop_info pointer from
// find and re-reads it through read. The fake values come from the SAME
// Java source as the Pine hook: BoxCore::fakeSystemProperty() calls back
// into NativeCore.getFakeSystemProperty() -> BActivityThread.fakeSystemProperty(),
// i.e. the exact helpers (fakeOperatorProperty + fakeIdentityProperty) the
// Java hook calls — per-user VirtualUserSettings effective values, never a
// fixed shared fake. Values are resolved lazily on every call (no native
// caching): the hooks are installed in enableIO, before applyUserProfile
// populates the holder, and caching an early read would pin user-0's
// derived values for the whole process.
//
// Per-key allowlist (research Group 2): only ro.product.*, ro.build.id /
// .fingerprint / .version.release / .version.sdk / .version.incremental /
// .tags / .type, ro.hardware, ro.soc.*, ro.serialno, ro.boot.serialno and
// gsm.* are ever considered. NEVER faked: ro.secure, ro.debuggable,
// ro.boot.* (other than ro.boot.serialno), persist.sys.*. Note the
// allowlist is a ceiling, not a promise: today the Java resolver only
// returns values for the 21 keys the Pine hook fakes (15 ro.* + 6 gsm.*);
// every other allowlisted key passes through to the real value until a
// data slice exists for it (ro.soc.* has no VirtualUserSettings source
// yet). Patch 60: ro.build.version.sdk and ro.boot.serialno joined the
// faked set (their effective* sources exist now).
//
// Fail-open: any exception / JNI failure inside a proxy returns the REAL
// value through BYTEHOOK_CALL_PREV — a hook must never crash the clone.
//
// Limits (honest): bytehook hooks PLT/GOT calls only. Direct calls inside
// libc, dlsym'd function pointers, pointers cached before install, and
// direct reads of the prop_info struct / property shared memory are NOT
// covered. __system_property_find returns the REAL prop_info (returning
// NULL would make callers fall back to defaults instead of the fake);
// substitution happens in the read proxy, which every legitimate reader
// must call to get a value out of a prop_info. __system_property_foreach
// forwards its callback unchanged — the callback's own read calls go
// through the read proxy. __system_property_foreach only exists on
// API 26+; on older devices that one hook is skipped (warned, not fatal).
// Dobby is NOT vendored in this patch (out of scope); __openat inline
// hooking is Worker B's NativeIOHook expansion, not this file.
//
// Known failure (Patch 46, Diagnostics #21 — both users, Android 16):
// shadowhook_init=12 (INIT_LINKER) + bytehook_init=9 (INITERR_SIG).
// Diagnosed from the vendored sources, not fixed in Patch 46 (both
// fixes lie outside this patch's file scope / constraints): (1) the
// single shared bytesig.c (Patch 37 merge) makes bytehook's
// bytesig_init fail as a double-registration after shadowhook's;
// (2) shadowhook's linker init dlopens libshadowhook_nothing.so,
// which this repo never builds or packages. See
// NativePropertyHook.cpp (Patch 46 block) and the detail string —
// #22's hook-health line names the failing sub-step via the probes.
//

#ifndef BLACKBOX_NATIVEPROPERTYHOOK_H
#define BLACKBOX_NATIVEPROPERTYHOOK_H

class NativePropertyHook {
public:
    // shadowhook_init() FIRST, then bytehook_init(), then hook all four
    // __system_property_* functions. Idempotent; safe to call again after
    // a partial failure. Call only from the :pN (virtual-app) process
    // path — BoxCore.enableIO() — never from main/server.
    static void install();

    static bool isInstalled();
};

#endif //BLACKBOX_NATIVEPROPERTYHOOK_H
