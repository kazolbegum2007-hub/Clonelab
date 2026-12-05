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
// This file hooks the 15 proven addresses in Mako's libapp.so with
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
// Patch 65 (measurement only): decode the underlying ArgumentError's
// message (@24 — asm-proven, NOT @12) with runtime classification
// (message is `dynamic`: Smi/Mint/Double/Bool/null/String, or
// "(message-not-a-string: <Class>)"), fix the null-message bug (the
// VM stores the Null OBJECT, cid 172, never 0 — so the Dio message
// now prints "-" instead of "(message-undecoded)"), correct the
// TlsException-family message offset to @12 (type @8), and replace
// the hardcoded underlying-error name switch with a generated static
// cid->name table (132 Error/Exception entries from the Blutter
// class table). No new hook, no new address, no behaviour change.
//
// Patch 66 (FIX for the P63 splash hang + P65's decoding kept):
// P62 opens Mako, P63/P64 hang it on the splash screen (logo +
// spinner) and then crash out of CloneLab — user-bisected; the
// hang is intermittent (#40 opened Mako 5x on P63, both phones
// affected). The watcher now waits 10 s after libapp.so is
// verified before installing the intercepts, so the install lands
// after Dart-isolate startup instead of in the middle of it, and
// logs "[MAKO-GATE] libapp.so verified, waiting 10s before
// installing hooks (Patch 66 startup-delay)" so the export can
// confirm the delay (the "15/15 hooks installed" line records when
// the install actually happened). What was proved/disproved: the
// torn-instruction patching race is DISPROVED (ShadowHook's patch
// is one atomic 4-byte store); the install TIMING during startup
// is the remaining suspect, and the delay doubles as a bisect —
// if P66 still hangs at the splash, the callbacks themselves are
// the suspect. A login tap inside the first 10 s after launch is
// NOT captured (hooks not installed yet) — tap login again after
// the splash clears. xdl watcher and 5000-line caps unchanged;
// no new hook, no new address.
//
// Patch 67 (measurement only): WHY the Api Dio baseUrl is empty.
// Diagnostics #42/#43 proved the login failure is ArgumentError
// "No host specified in URI user/check_email" / "channels/status"
// — the Dio request URI has no host because the Api Dio's baseUrl
// is EMPTY in CloneLab. Seven new intercepts (8 -> 15), all
// verified against the Blutter asm (api.dart, domainName_manager.dart):
//   0xeb7ebc  AppInterceptor.onRequest entry (x2 = RequestOptions,
//             before the interceptor sets baseUrl)
//   0x9e7b50  Api.baseUrl() entry
//   0x9e7bc0  Api.baseUrl() single return site (ret, x0 = the
//             interpolated "https://api.<domain>/mako/" String)
//   0xa721a4  DomainNameManager.getBackupDomainName entry
//   0xa721e8  "Has set domainName:" site (domain String at [fp,-0x10])
//   0xa72284  "Success getBackupDomainName-->" site (same slot)
//   0xa727dc  DomainNameManager._setBackupDomainName entry (x1 = domain)
// The DioException constructor hook (0x6a7bdc) now also reads x3
// (RequestOptions, cid 3789 — baseUrl @0x47, path @0x5b, both
// compressed String pointers; 0x47 NOT 0x48) and logs the EFFECTIVE
// baseUrl + path as Mako.Gate.BASE-REQ. Timing caveat: the domain
// is most likely set at app startup, possibly BEFORE these hooks
// install (10 s delay), so absent DOMAIN lines do NOT prove the
// domain was never set — the arbiters are BASE-REQ and BASEURL
// (ONREQ is a marker only since Patch 68). Api.proceed uses
// Api._dio, not the pusle client (verified — the pusle Dio is
// separate, never in api.dart).
//
// Patch 68 (REGRESSION FIX for the P67 crash): Diagnostics #44 —
// P67 crashed Mako with a native SIGSEGV (SEGV_ACCERR, fault addr
// 0x7101931100) ~0.5 s after the 15 hooks installed, inside the
// onRequest decode of the x2 RequestOptions. Worker A re-verified
// the asm: the addressing WAS correct (x2 = RequestOptions, cid
// 3789, baseUrl @0x47, path @0x5b), so the crash is NOT an
// addressing error — the root cause of the wrong pointer at hook
// time is NOT proven. The onRequest DECODE is therefore REMOVED:
// doOnRequest now only emits `[MAKO-BASE] ONREQ called` and reads
// no registers (the site stays in kSites[], count stays 15). The
// other P67 hooks are KEPT, with hardening: every heap read now
// also requires the page to be resident (mincore — msync alone
// passes on mapped-but-PROT_NONE pages, exactly what #44 hit),
// plus explicit null/Smi guards before decoding. ONREQ now only
// proves the interceptor ran; the baseUrl/path it carried is
// unanswerable from the export (see NOT_DONE.md, Patch 68).
//
// How to read the log (lines appear in order):
//   only PROCEED-COLLAPSE                  -> mode 1
//   GATE-1 then PROCEED-COLLAPSE           -> mode 2
//   CATCH-ALL then PROCEED-COLLAPSE        -> mode 3
//   BUSINESS-STATUS then PROCEED-COLLAPSE  -> mode 4
//   handleResponse statusCode=200, no throw lines -> login succeeded
//
// Patch 67 baseUrl lines ([MAKO-BASE], api Mako.Gate.BASE-*):
//   BASE-REQ baseUrl=(empty)             -> the failing request
//     really carried an empty baseUrl (the interceptor did not set
//     it, or set it to empty) — then read BASEURL to find why
//   BASE-REQ baseUrl=https://api.<domain>/mako/
//     -> the baseUrl was NOT empty for that request; the "No host"
//     error came from somewhere else (re-read the DIO-ERROR line)
//   ONREQ never fires                   -> AppInterceptor.onRequest
//     never ran for the request (the Dio call bypassed the
//     interceptor); ONREQ firing proves only that it ran — Patch 68
//     removed the decode, so it carries no baseUrl/path value
//   BASEURL https://api.<domain>/mako/   -> baseUrl() returns a
//     good value, so the empty baseUrl is in the interceptor path
//     (baseUrl=() never ran, or ran with an empty result)
//   BASEURL (empty)                     -> baseUrl() itself returns
//     empty — the domain is empty (then read DOMAIN / SETBACKUP)
//   DOMAIN / DOMAIN-OK / SETBACKUP absent -> the domain was set at
//     startup before the hooks installed, or never set — NOT proof
//     either way; BASE-REQ + BASEURL decide
//
// Safety: a Mako update must never crash a clone, so the libapp.so
// BuildID / snapshot hash is verified BEFORE any hook is installed,
// and every Dart-heap read in an interceptor is guarded (null,
// alignment, msync + mincore residency page check). A hook must
// never crash the clone.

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
