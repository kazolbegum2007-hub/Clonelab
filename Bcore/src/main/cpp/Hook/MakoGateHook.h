// Patch 61: Mako login-gate discriminator (MEASUREMENT ONLY).
//
// Mako (com.matchu.machat v2.4.3) shows the toast "Network not stable,
// please check." on login in CloneLab clones, but logs in fine on the
// real phone and in MochiCloner. Blutter decompilation PROVED the gate
// (see ~/workspace/mako-apk/blutter-run-report.md): Api.proceed wraps
// the login POST + Api.handleResponse in one catch-all that replaces
// EVERY failure with ApiException(-1, toast), so the toast alone cannot
// distinguish the failure mode:
//
//   (1) Dio post() throws (no Response at all)
//   (2) HTTP status != 200 (handleResponse Gate 1)
//   (3) decrypt/parse of the 200 response throws (ruled out as
//       CloneLab-specific by decrypt-report.md — the key is a pure
//       function of the server's timestamp header)
//   (4) server business "status" != 200
//
// This file hooks the 8 proven addresses in Mako's libapp.so with
// ShadowHook (intercept, NOT replace: the pre-callback runs and the
// original instruction then executes untouched) and logs which mode
// fires through the existing Diagnostics channel (LiveTrace +
// HookHealth). Log only — no behaviour change, no faking, no fix.
//
// Patch 64 adds two more intercepts (same channel, still log-only):
//   0x65a2e0  Api.proceed catch-handler entry — x0 is the ORIGINAL
//             exception the catch-all swallows (DioException or
//             ApiException); logged as Mako.Gate.DIO-ERROR.
//   0x6a7bdc  DioException::DioException constructor — x2 is the
//             underlying error; logged as Mako.Gate.DIO-CTOR. It fires
//             for every DioException construction in the app, so a
//             DIO-CTOR line is only meaningful next to the
//             PROCEED-COLLAPSE that follows it.
//
// How to read the log (lines appear in order):
//   only PROCEED-COLLAPSE                  -> mode 1
//   GATE-1 then PROCEED-COLLAPSE           -> mode 2
//   CATCH-ALL then PROCEED-COLLAPSE        -> mode 3
//   BUSINESS-STATUS then PROCEED-COLLAPSE  -> mode 4
//   handleResponse statusCode=200, no throw lines -> login succeeded
//
// Safety: a Mako update must never crash a clone, so the libapp.so
// BuildID / snapshot hash is verified BEFORE any hook is installed,
// and every Dart-heap read in an interceptor is guarded (null,
// alignment, msync page check). A hook must never crash the clone.

#ifndef BLACKBOX_MAKOGATEHOOK_H
#define BLACKBOX_MAKOGATEHOOK_H

#include <jni.h>

class MakoGateHook {
public:
    // Starts the libapp.so watcher thread and returns immediately
    // (never blocks the Java caller). Idempotent: a second call is a
    // no-op. Call only from the :pN (virtual-app) process path —
    // NativeCore.installMakoGateHook — never from main/server.
    static void install(JNIEnv *env);
};

// JNI entry point. Registered by Worker B in BoxCore.cpp gMethods as
// {"installMakoGateHook", "()V", (void*) installMakoGateHook} and
// declared in NativeCore.java as
//   public static native void installMakoGateHook();
void installMakoGateHook(JNIEnv *env, jclass clazz);

#endif //BLACKBOX_MAKOGATEHOOK_H
