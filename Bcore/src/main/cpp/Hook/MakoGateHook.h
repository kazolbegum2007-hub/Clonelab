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
// This file hooks 42 proven addresses in Mako's libapp.so with
// ShadowHook (intercept, NOT replace: the pre-callback runs and the
// original instruction then executes untouched) and logs which mode
// fires through the existing Diagnostics channel (LiveTrace +
// HookHealth). Log only — no behaviour change, no faking, no fix.
// 31 of the 42 are the login-gate hooks (installed 10 s after
// libapp verification, Patch 66); the other 11 are the startup
// markers (10 Patch 77 + 1 Patch 78, GSTOR-OPEN-DONE — installed
// main() runs ~0.6 s after verification, so the 10 s delay would
// make them dead code).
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
// confirm the delay (the "31/31 hooks installed" line records when
// the DELAYED install actually happened; Patch 77 adds a separate
// "11/11 startup markers installed" line for the early install).
// What was proved/disproved: the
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
// is EMPTY in CloneLab. Seven new intercepts (P67), all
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
// (RequestOptions, cid 3789 — baseUrl @0x48, path @0x5c, both
// compressed String pointers; Patch 69 corrects P67's 0x47/0x5b —
// the asm immediate is one less than the real offset because the
// register holds a tagged pointer) and logs the EFFECTIVE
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
// 0x7101931100) ~0.5 s after the hooks installed, inside the
// onRequest decode of the x2 RequestOptions. Worker A re-verified
// the asm: the addressing WAS correct (x2 = RequestOptions, cid
// 3789, baseUrl @0x48, path @0x5c), so the crash is NOT an
// addressing error — the root cause of the wrong pointer at hook
// time is NOT proven. The onRequest DECODE is therefore REMOVED:
// doOnRequest now only emits `[MAKO-BASE] ONREQ called` and reads
// no registers (the site stays in kSites[], count stays 25). The
// other P67 hooks are KEPT, with hardening: every heap read now
// also requires the page to be resident (mincore — msync alone
// passes on mapped-but-PROT_NONE pages, exactly what #44 hit),
// plus explicit null/Smi guards before decoding. ONREQ now only
// proves the interceptor ran; the baseUrl/path it carried is
// unanswerable from the export (see NOT_DONE.md, Patch 68).
//
// Patch 69 (measurement only): WHERE does onRequest stop?
// Diagnostics #45 proved onRequest (0xeb7ebc) DOES run for the
// failing requests but Api.baseUrl() (0x9e7b50) NEVER runs. Seven
// new ENTRY-ONLY marker hooks (hook count 15 -> 22) on the steps
// inside onRequest, all verified against the Blutter asm — every
// `bl` target inside onRequest matches its entry:
//   0xeb871c  AESKits::encrypt (api.dart:863) — 0xeb856c is the
//             CALL SITE inside onRequest, not the entry
//   0x718404  DeviceHelper.platformUid (device_utils.dart:694)
//   0x717d24  DeviceHelper.platformModel (device_utils.dart:85)
//   0x9acbfc  DeviceHelper.getTimeZone (device_utils.dart:903,
//             SYNCHRONOUS, not async)
//   0x9ac828  Locate.getTimeZoneIdentifier (location.dart:12886)
//   0x715eb4  DeviceHelper.getOsVersion (device_utils.dart:13)
//   0x9e7360  AppInterceptor.apiHeaders (api.dart:3094)
// Each marker is the P68 onRequest precedent: `(void) ctx;` + one
// emit, no register reads, no decoding. Branch analysis: NO
// conditional branch in onRequest 0xeb8288–0xeb8588 can skip the
// baseUrl() call and NO ret/exit exists there — only an EXCEPTION
// can stop it (encrypt Await 0xeb857c, `int::parse` 0xeb855c, or a
// getter/apiHeaders await). LAZY-INIT CACHING CAVEAT: each getter
// is skipped on repeat requests once its field is cached, so only
// a FIRST request's marker sequence is diagnostic. Patch 69 also
// corrects the RequestOptions offsets: baseUrl @0x48, path @0x5c
// (P67's 0x47/0x5b were the asm immediates — the register holds a
// tagged pointer, so the real offset is the immediate + 1).
// Call order: platformUid -> platformModel -> getTimeZone ->
// getTimeZoneIdentifier -> getOsVersion -> apiHeaders -> encrypt
// -> baseUrl.
//
// Patch 70 (measurement only): did platformUid RETURN, and did
// onRequest COMPLETE? Diagnostics #46 proved onRequest runs for
// the failing requests, platformUid (GAID fetch, 0x718404) is
// called, but the other six P69 steps + baseUrl() NEVER run, and
// the request's baseUrl is genuinely EMPTY. Three new entry-only
// markers (hook count 22 -> 25):
//   0x718438  platformUid RETURN, cached fast path
//             (ReturnAsyncNotFutureStub, x0 = stored uid)
//   0x71851c  platformUid RETURN, main/fresh path (same stub,
//             x0 = uid reloaded from static field 0x1d68)
//   0xeb86fc  onRequest handler.next() call site (single next()
//             site; no resolve()/reject() site exists)
// platformUid is ASYNC — no plain `ret`; if AdvertisingId::id
// (0x718484) throws or its Future errors at the AwaitStub
// (0x718490), NEITHER return site fires. The `ret` at 0x7183f8
// belongs to the previous function — never hook it.
// TRY/CATCH HYPOTHESIS REFUTED: no try/catch, no early return, no
// `ret` anywhere in onRequest (0xeb7ebc–0xeb901c); the only exit is
// the branch at 0xeb8704 after next(). If platformUid throws,
// onRequest's Future completes with error and next() never runs.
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
// Patch 69 gate markers ([MAKO-BASE], api Mako.Gate.BASE-*):
//   a getter fires but the NEXT one never does ON A FIRST REQUEST
//     -> onRequest stopped at the previous getter (it hangs or
//     throws there); on a repeat request an absent getter marker
//     proves NOTHING (lazy-init cache skips it)
//   GET-HDRS fires but ENCRYPT never does -> the stop is between
//     apiHeaders and encrypt (timestamp / options-map reads /
//     `int::parse` at 0xeb855c)
//   ENCRYPT fires but BASEURL-CALL never does -> the stop is the
//     encrypt Await at 0xeb857c (or `int::parse` just before it)
//   BASEURL-CALL fires -> onRequest reached the baseUrl() call;
//     read the BASEURL value
//   REQ now decodes (baseUrl=<value> path=<value>) -> (empty) =
//     the request's baseUrl really is empty; a real URL = the "No
//     host" error came from elsewhere; still (undecoded) = the
//     arbiter is still blind, report it plainly, do not guess
//
// Patch 70 return/completion markers ([MAKO-BASE], api
// Mako.Gate.BASE-*):
//   UID-RET fires -> platformUid RETURNED (GAID fetch completed)
//   UID-RET never fires while GET-UID fires -> platformUid hangs
//     or throws (its Future never completes with a value)
//   NEXT fires -> onRequest completed normally and proceeded (the
//     request reached URI construction legitimately — which
//     requires fall-through past encrypt and baseUrl(), so if NEXT
//     fires but BASEURL-CALL still never does, the baseUrl() call
//     itself or its hook is the suspect)
//   NEXT never fires while collapses happen -> onRequest never
//     completed; the failing request reached URI construction by
//     another path (or a different Dio/interceptor)
//   CORRECTION (Patch 71): the try/catch claim above is WITHDRAWN.
//     Blutter does not emit the exception table, so "no try/catch"
//     was never provable from the asm — and the Patch 71 audit
//     found a 0x50-byte block at 0xeb86a0-0xeb86f0 inside onRequest
//     that falls through to next(), is targeted by NO branch, and
//     is statically unreachable by normal control flow: exactly
//     the shape of a catch-and-continue handler. If platformUid
//     throws, onRequest MAY catch it there and proceed to next()
//     WITHOUT setting baseUrl — which is exactly the #47 signature.
//     The 0xeb86a0 hook (Patch 71) decides it on the phone.
//
// Patch 71 (FIX + measurement): ROOT CAUSE PROVEN by the audit
// chain. Mako's GAID fetch (AdvertisingIdClient.getAdvertisingIdInfo,
// called by the advertising_id plugin on a background thread) fails
// FAST inside a CloneLab clone: the GMS availability gate reads
// gms/vending PackageInfo WITH signature flags, CloneLab's fakes
// carry NULL signatures (FakeSystemPackages.java:53-54, deliberate),
// GoogleSignatureVerifier fails, availability = 9 (SERVICE_INVALID)
// -> IOException("Google Play services not available") in
// milliseconds -> the plugin posts the error -> platformUid throws
// at the AwaitStub (0x718490) -> onRequest catches it (0xeb86a0
// block) -> handler.next() WITHOUT baseUrl -> Dio builds the URI
// from baseUrl="" + a relative path -> ArgumentError "No host
// specified in URI" -> Api.proceed's catch-all -> ApiException(-1,
// "Network not stable...") -> toast. In MochiCloner the clone is a
// real installed app: getPackageInfo returns the REAL GMS/vending
// records WITH real Google signatures, the gate passes, the GAID
// returns, and login works. THE FIX (Java, BActivityThread):
// a Pine hook on AdvertisingIdClient.getAdvertisingIdInfo (verified
// in Mako's classes3.dex: getAdvertisingIdInfo(Context)->Info and
// Info.<init>(String, boolean)) returning
// `new AdvertisingIdClient.Info(<stable per-user GAID>, false)`
// without calling the real client — bypassing both the signature
// gate and the broken virtual-GMS bind. The GAID is a deterministic
// UUID derived from the profile Android ID (stable per virtual
// user, valid UUID format, never "0000-0000"). Six new native
// markers (hook count 25 -> 31) confirm the fix on the phone:
//   0xeb86a0  CATCH — suspect catch-block entry; fires only if the
//             handler path runs (fix did NOT take effect)
//   0x718494  UID-AWAIT — first instruction after the GAID await;
//             fires only if the GAID Future returned a value
//   0xeb856c  ENCRYPT-CALL — encrypt call site in onRequest
//   0xeb8588  BASEURL-CALLSITE — baseUrl() call site in onRequest
//   0xeb859c  BASEURL-SET — baseUrl=() call site in onRequest
//   0x7196e0  ADID — AdvertisingId::id entry (GAID fetch attempted)
// Success signature on the phone: ADID + UID-AWAIT + UID-RET +
// GET-MODEL/GET-TZ/GET-TZID/GET-OSVER/GET-HDRS + ENCRYPT-CALL +
// BASEURL-CALLSITE + BASEURL-SET + BASEURL-CALL + BASEURL
// (https://api.matchu.app/mako/) + NEXT + REQ baseUrl=<the URL>,
// CATCH x0, NO PROCEED-COLLAPSE for the login request.
//
// Patch 77 (MEASUREMENT ONLY — pin the Mako black-screen stall):
// Diagnostics #28: Mako stays BLACK after P76, profile-independent,
// zero FATAL, zero flutter exceptions, zero Mako.Gate events, zero
// Toast, zero SurfaceView. The stall is AFTER libapp.so loads and
// BEFORE any Dart activity (#48 explodes into Dart activity ~0.6 s
// after libapp verification; #28 never does). Ten new entry-only
// markers on Dart main()'s pre-runApp awaits + the splash build +
// GetStorage._fileDb (all re-verified against the Blutter asm):
//   0x9e15e0  ::main entry
//   0x9e1660  after setPreferredOrientations await returns
//   0x9e1670  after setEnabledSystemUIMode await returns
//   0x9e16d0  after CryptoWorker.init await returns
//   0x9e1704  after MkStore.init await returns
//   0x9e1780  runApp() call site
//   0xb64150  _SplashScreenState.build entry (control: first frame)
//   0x6a45cc  after _getImplicitDir await returns in _fileDb
//             (brief said 0x6a45c8 — that is the `bl AwaitStub`
//             itself; the return site is 0x6a45cc)
//   0x6a4558  _getFile existsSync==FALSE branch (createSync path)
//             — PATCH 78 CORRECTION: P77 named it GSTOR-EXISTS-YES
//             ("exists==TRUE"), INVERTED; now GSTOR-CREATE-PATH.
//   0x6a4578  _getFile RETURN site (both branches converge here)
//             — PATCH 78 CORRECTION: P77 named it GSTOR-EXISTS-NO
//             ("exists==FALSE, direct return"), INVERTED; now
//             GSTOR-CREATE-RET. On a fresh install fires iff
//             createSync returned (discriminator (a)).
//   0x6a5658  first instruction after the File.open await in
//             _getRandomFile — PATCH 78 discriminator (b):
//             GSTOR-OPEN-DONE, fires iff File.open completed.
// Each marker emits one LiveTrace line (api Mako.Gate.MAIN-* /
// SPLASH-BUILD / GSTOR-*) and records its own HookHealth row once
// (mako.Gate.MAIN-* etc.). Decision table — the LAST marker that
// fires names the stall: MAIN-ENTRY never fires -> the isolate
// never entered main(); MAIN-AFTER-CRYPTO fires but
// MAIN-AFTER-MKSTORE never does -> the stall is inside
// GetStorage._init; MAIN-RUNAPP fires but SPLASH-BUILD never does
// -> runApp ran but no first frame was built; SPLASH-BUILD fires
// -> a first frame WAS built, re-examine the black-screen report.
// Install split: the 11 markers install IMMEDIATELY after libapp
// verification (main() runs ~0.6 s later — the 10 s P66 delay
// would make them dead code); the 31 login-gate hooks still wait
// the full 10 s. A marker that does NOT fire is decisive ONLY if
// the "11/11 startup markers installed" line's timestamp precedes
// main()'s run; the watcher poll is tightened 500 ms -> 100 ms to
// shrink that race. This patch does NOT fix the black screen.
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
    // Patch 95 (Phase 2 F3c): main guest process only — install()
    // reads /proc/self/cmdline (argv[0], set by Process.setArgV0 in
    // VirtualRuntime.setupRuntime) and returns without starting a
    // watcher unless it is exactly "com.matchu.machat"; a secondary
    // Mako process records mako.Gate.libapp SKIPPED.
    static void install(JNIEnv *env);
};

// JNI entry point. Registered by Worker B in BoxCore.cpp gMethods as
// {"installMakoGateHook", "()V", (void*) installMakoGateHook} and
// declared in NativeCore.java as
//   public static native void installMakoGateHook();
void installMakoGateHook(JNIEnv *env, jclass clazz);

#endif //BLACKBOX_MAKOGATEHOOK_H
