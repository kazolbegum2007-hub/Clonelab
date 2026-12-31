// Patch 61: Mako login-gate discriminator (MEASUREMENT ONLY).
//
// Hooks Mako's Dart login-gate functions in libapp.so with ShadowHook
// and logs which failure mode fires, through the existing Diagnostics
// channel (LiveTrace + HookHealth). Log only — no behaviour change,
// no faking, no fix. See MakoGateHook.h for the mode-reading guide.
//
// Ground truth (verified against the Blutter asm before writing —
// ~/workspace/mako-apk/blutter-out/asm/whisper/http/api.dart):
//   Api.proceed entry          0x65a060
//   Api.handleResponse entry   0x663938
//   proceed catch-all throw    0x65a324  (x0 = ApiException being thrown)
//   Gate 1 throw               0x664398
//   business-status throw      0x664274
//   handleResponse catch-all   0x6642cc
// At every throw site the asm is the same shape: AllocateApiException
// -> StoreField code -> StoreField message -> mov x0, x1 -> bl Throw.
//   code:    stur x0, [x1, #7]  -> real offset 8, 8-byte store
//   message: stur w0, [x1, #0xf] -> real offset 16, 32-bit compressed ptr
// (x1 is the TAGGED pointer = real address + 1, so #7 / #0xf land at
// real+8 / real+16.)
//
// WHY the code field is read as a RAW int64 (no Smi shift): the asm
// stores the already-decoded int — proceed/catch-all do `movn x0, #0`
// (-1), Gate 1 / business-status do `sbfx x0, x1, #1, #0x1f` (Smi
// decode) and THEN store the raw result. The Frida script's smiToInt()
// shift on this field is WRONG for positive codes (it would report
// 202 for a 404) and correct only for -1/0. The statusCode field IS a
// Smi (Gate 1: `ldur w1, [x0, #0x13]` — tagged+0x13 = real+20 —
// compared against 0x190 = 200<<1), so THAT one is shifted >> 1.
//
// Dart AOT arm64 registers (SDK constants_arm64.h, Dart 3.13.4):
//   x15 = SPREG (Dart stack pointer — args are uncompressed 64-bit
//        pointers at [x15 + 8*idx], mirroring the Frida getArg())
//   x28 = HEAP_BITS = write_barrier_mask << 32 | heap_base >> 32,
//        so heap_base = (uint64_t)(uint32_t)x28 << 32 (4GB-aligned)
// A tagged heap pointer has bit 0 set; real address = decompressed - 1.
// Compressed pointers are 32-bit: heap_base + (int32_t)low32 works for
// both register values and full 64-bit stack pointers, because the
// heap base is 4GB-aligned (low 32 bits of a full pointer ARE the
// compressed offset + tag).
//
// ShadowHook note: shadowhook_intercept_instr_addr installs a PRE
// callback only (intercept, NOT replace). After the callback returns,
// execution continues at the hooked instruction with registers and
// memory untouched — the callbacks below never modify ctx.
//
// Patch 64: log the ORIGINAL exception Api.proceed's catch-all
// swallows (MEASUREMENT ONLY — same channel, no behaviour change).
// Diagnostics #40 PROVED mode 1 (Dio post() threw) but the exact
// error is still hidden, because proceed's catch discards the
// original exception and replaces it with ApiException(-1, toast).
// Two new intercepts (hook count 6 -> 8):
//   A' 0x65a2e0  catch-handler entry of Api.proceed — on entry x0 is
//       the original exception (tagged pointer), x1 the stack trace.
//       Proven by 3 independent catch handlers in the Blutter asm
//       (handleResponse catch 0x66427c, IOHttpClientAdapter._fetch
//       catch 0x6b2604, CryptoWorker._isolateMain catch 0x9e8234),
//       all of which read the exception from x0 on handler entry.
//       The existing 0x65a324 hook CANNOT see it: the catch block
//       never saves the exception, and by 0x65a324 x0 is the new
//       ApiException only. This hook fires for EVERY failure mode
//       (modes 1-4), because handleResponse's ApiException is also
//       caught by proceed's catch-all — so its decoder handles
//       cid 431 (ApiException) as well as cid 2793 (DioException).
//   B  0x6a7bdc  DioException::DioException constructor — on entry
//       x1 is `this`, x2 is `error`, x3 is `requestOptions`. Proven
//       by the call sites (assureDioException 0x6a8740, the
//       connectionError factory 0x6a7aac, the connectionTimeout
//       factory 0x6b27d0). It fires for EVERY DioException
//       construction anywhere in the app, not just login — its lines
//       must be correlated with the PROCEED-COLLAPSE line (the last
//       constructor hit before a collapse is the relevant one).
//       Coverage gap (honest): a raw HandshakeException rethrown by
//       the adapter never passes the constructor (the fetch ->
//       assureDioException link is not verifiable in this Blutter
//       output) — which is exactly why the 0x65a2e0 hook is primary.
//   NOT decoded: DioException.type from the constructor's Dart stack
//       (the named-arg slot formula is unverified) — type is decoded
//       from the constructed object's fields only.
//
// Patch 65: decode the underlying ArgumentError's message and fix
// the null-message bug (MEASUREMENT ONLY — same channel, no
// behaviour change). Diagnostics #41 showed the login failure is a
// Dart ArgumentError (cid 6688) wrapped in a DioException, but both
// the Dio message and the ArgumentError message printed
// "(message-undecoded)":
//   * ArgumentError.message is at real+24, NOT @12 — proven by the
//     app's own ArgumentError construction asm (0x6b7b0c in
//     dio/src/options.dart: AllocateArgumentErrorStub, size 28;
//     _stackTrace @8, _hasValue @12, invalidValue @16, name @20,
//     message @24) and Dart 3.13.4 SDK field order (Error adds one
//     field, _stackTrace; ArgumentError declares _hasValue,
//     invalidValue, name, message — message is `dynamic`, so the
//     field is classified at runtime, never assumed to be a String).
//   * The Dio message printed "(message-undecoded)" because the VM
//     initialises pointer fields to the Null OBJECT (cid 172),
//     never to 0 — P64's decodeFieldString only treated a zero word
//     as null, so a null message fell through to the String-cid
//     check and failed. assureDioException wraps with no message
//     arg, so the Dio message IS null and now prints "-".
//   * Underlying-error class names now come from a static table
//     generated from the Blutter class table (132 Error/Exception
//     entries), replacing the hardcoded switch. The dynamic
//     Thread -> IsolateGroup -> class-table route was NOT
//     implemented: every offset in that chain exists in the VM
//     source only as OFFSET_OF(...), never as a number, and the
//     ClassTable layout is explicitly unstable — no offset there
//     may be guessed.
//   * TlsException-family message is @12 (type @8), NOT @8 — P64
//     would have printed e.g. "HandshakeException:
//     HandshakeException". _ClientSocketException @8 is a best
//     guess (UNPROVEN); a failed String-cid check still prints
//     "(message-undecoded)", never a wrong value.
//
// Patch 66: DEFER hook installation 10 s past startup (FIX, not
// measurement — the P63 splash hang). User-bisected: P62 opens Mako
// and reaches login, P63 hangs on the splash (logo + spinner) and
// then crashes out of CloneLab, P64 hangs too (it contains P63's
// watcher); Diagnostics #40 opened Mako 5x on P63, so the hang is
// intermittent, and it hits both phones. P62 -> P63 changed exactly
// 6 files: the watcher poll (dlopen(RTLD_NOLOAD) -> xdl_open) and
// the three log caps (2000/500 -> 5000). The watcher now waits
// kInstallDelayMs (10 s) after libapp.so is verified before calling
// installHooks(base), and logs the wait so the next Diagnostics
// export can confirm it. What the analysis proved and disproved:
// ShadowHook's patch is one atomic 4-byte store (island mode), so
// there is NO torn-instruction window — the "patching a running
// function corrupts it" mechanism is DISPROVED. What remains is the
// install TIMING: P63 is the first build in which the intercepts
// install at all, and they land the instant libapp.so appears,
// while the Dart isolate is starting; the callbacks are new JNI +
// file-I/O work on the Dart thread that never ran in P62. The xdl
// poll (find-only, 500 ms) and the caps (O(1) ring / counter /
// export-read) were ruled out as stall causes. The delay is also a
// bisect (see the kInstallDelayMs comment): if P66 still hangs,
// the callbacks themselves are the suspect. The P65 decoding
// (ArgumentError @24, cid-172 null fix, Tls @12, generated table)
// is INCLUDED unchanged — the toast diagnosis is not lost in the
// fix patch. A login tap inside the first 10 s after launch is
// NOT captured (hooks not installed yet) — tap again after the
// splash clears.

// Patch 67: WHY the Api Dio baseUrl is empty (MEASUREMENT ONLY —
// same channel, no behaviour change, no faking, no fix). Diagnostics
// #42/#43 PROVED the login failure is `ArgumentError: No host
// specified in URI user/check_email` / `channels/status` — the Dio
// request URI has NO host because the Api Dio's baseUrl is EMPTY in
// CloneLab, so the request fails at URI construction before any
// network I/O (DNS for api.matchu.app works in the same run, from
// OTHER components). Seven new intercepts (P67; P69 adds seven
// more, total 22), all verified against the Blutter asm before writing
// (~/workspace/mako-apk/blutter-out/asm/whisper/http/api.dart and
// domainName_manager.dart):
//   0xeb7ebc  AppInterceptor.onRequest entry — x2 is the
//             RequestOptions BEFORE the interceptor sets baseUrl.
//   0x9e7b50  Api.baseUrl() entry — proves the interceptor called it.
//   0x9e7bc0  Api.baseUrl() single return site (ret) — x0 is the
//             interpolated "https://api.<domain>/mako/" String.
//   0xa721a4  DomainNameManager.getBackupDomainName entry.
//   0xa721e8  "Has set domainName:" site — the domain String (static
//             field 0x1d5c) sits in [fp,-0x10] here.
//   0xa72284  "Success getBackupDomainName-->" site — same slot.
//   0xa727dc  DomainNameManager._setBackupDomainName entry — x1 is
//             the domain String being set.
// Plus the DioException constructor hook (0x6a7bdc) now also reads
// x3, the RequestOptions the failing request carried, and logs its
// EFFECTIVE baseUrl + path. RequestOptions: cid 3789, size 108;
// baseUrl is at real+0x48 and path at real+0x5c — both 32-bit
// compressed pointers to Strings. Patch 69 CORRECTION of the P67
// claim (0x47/0x5b were WRONG): the register holds a TAGGED
// pointer (real+1), so the asm immediate is one less than the real
// offset — the file's own proven convention (ApiException code @8
// from `stur x0,[x1,#7]`, message @16 from `stur w0,[x1,#0xf]`,
// Response statusCode @20 from `ldur w1,[x0,#0x13]`). The `_uri`
// getter loads baseUrl with `ldur w1,[x0,#0x47]` from `this` (x0,
// tagged) and path with `ldur w0,[x1,#0x5b]` from `this` (x1,
// tagged), so the real offsets are 0x48/0x5c; the ctor stores path
// at `stur w0,[x8,#0x5b]` into the tagged new object (x8 — the
// following `ldurb w16,[x8,#-1]` write-barrier tag read proves it
// is tagged), consistent. The P67 claim that "0x48 was the
// Field-METADATA offset" was wrong — a Blutter field-metadata
// offset IS a real offset (like `lenOffset:8`/`dataOffset:16`,
// which work), so metadata 0x48 AGREES with asm #0x47. Reading
// one byte low yields a shifted word that fails decompressTagged
// alignment/readability or the String-cid check -> `(undecoded)`
// for both fields, every time — exactly Diagnostics #45 (6/6),
// while the object-level cid-3789 check passed.
// Timing caveat (read the export with this in mind): the
// DomainNameManager most likely sets the domain at APP STARTUP,
// possibly BEFORE these hooks install (10 s delay) — so absent
// DOMAIN / DOMAIN-OK / SETBACKUP lines do NOT prove the domain
// was never set. The arbiters are the REQ line (the effective
// baseUrl the failing request carried), BASEURL (what baseUrl()
// returns per request), and ONREQ (whether onRequest ran at all —
// Patch 68: marker only, no value).
// Api.proceed uses Api._dio, NOT the pusle client — verified:
// _dio is an instance field, Api._internal builds it and adds
// AppInterceptor (0x788530); the pusle client (hardcoded
// "https://api.matchu.app/pusle/api/") is a separate Dio, never
// referenced in api.dart. The /mako/ baseUrl() is the relevant one.
//
// Patch 68 (REGRESSION FIX for the P67 crash — MEASUREMENT ONLY):
// Diagnostics #44: P67 crashed Mako with a native SIGSEGV
// (SEGV_ACCERR, fault addr 0x7101931100) ~0.5 s after the hooks
// installed — a 4-byte memcpy inside the onRequest decode, of a
// decompressed pointer landing in a mapped-but-unreadable
// (reserved-but-uncommitted heap) page. Zero [MAKO-BASE] lines:
// the crash happened during decode, before logging. Worker A
// re-verified the asm and the onRequest addressing WAS correct
// (x2 = RequestOptions, cid 3789, baseUrl @0x48, path @0x5c —
// `0xeb8588: bl baseUrl()` + `0xeb859c: bl baseUrl=` with the
// x2-slot object as receiver), so the crash is NOT an addressing
// error — the root cause of the wrong pointer at hook time is NOT
// proven. Therefore the onRequest DECODE is REMOVED (the site
// stays in kSites[], count stays 31 since P71): doOnRequest now only emits
// the `[MAKO-BASE] ONREQ called` marker and reads no registers.
// (Patch 77: the delayed group is still 31 — the 10 P77 startup
// markers install early in a separate group, see Patch 77 below.)
// The other P67 hooks are KEPT, with hardening: every heap read
// now also requires the page to be resident (mincore — msync
// alone passes on mapped-but-PROT_NONE pages, which is exactly
// what #44 hit), plus explicit null/Smi guards before decoding
// (x3 in doDioCtor, x0 in doBaseUrlRet, the slot value in
// decodeDomainSlot, x1 in doSetBackup). The arbiters are now
// BASE-REQ and BASEURL only; ONREQ proves the interceptor ran,
// nothing more. No heap-range check: no heap bounds exist in
// this code, and inventing them would be guessing. P66's 10 s
// P66's 10 s delay, the 8 original hooks, P65 decoding, the 5000-line caps
// and the install count are all unchanged.
//
// Patch 69 (MEASUREMENT ONLY — where does onRequest stop?):
// Diagnostics #45 PROVED AppInterceptor.onRequest (0xeb7ebc) DOES
// run for the failing Mako login requests but Api.baseUrl()
// (0x9e7b50) NEVER runs, so the request's baseUrl is never set.
// Seven new ENTRY-ONLY marker hooks (hook count 15 -> 22) on the
// steps inside onRequest, all verified against the Blutter asm
// (~/workspace/mako-apk/blutter-out/asm/whisper/http/api.dart,
// utils/device_utils.dart, utils/location.dart) — every `bl`
// target inside onRequest matches its entry (0xeb7f0c->0x718404,
// 0xeb7f4c->0x717d24, 0xeb7f8c->0x9acbfc, 0xeb7fe4->0x9ac828,
// 0xeb8048->0x715eb4, 0xeb80f4->0x9e7360, 0xeb856c->0xeb871c,
// 0xeb8588->0x9e7b50):
//   0xeb871c  AESKits::encrypt entry (api.dart:863) — the encrypt
//             call at 0xeb856c; its Await at 0xeb857c is the prime
//             suspect for the stop.
//   0x718404  DeviceHelper.platformUid (device_utils.dart:694)
//   0x717d24  DeviceHelper.platformModel (device_utils.dart:85)
//   0x9acbfc  DeviceHelper.getTimeZone (device_utils.dart:903,
//             SYNCHRONOUS — returns String, not async)
//   0x9ac828  Locate.getTimeZoneIdentifier (location.dart:12886)
//   0x715eb4  DeviceHelper.getOsVersion (device_utils.dart:13)
//   0x9e7360  AppInterceptor.apiHeaders (api.dart:3094)
// Each new hook is the P68 onRequest precedent: `(void) ctx;` +
// one emitMakoTrace marker, NO register reads, NO decoding — a
// P67-style crash must not happen again. Branch analysis (Worker
// A): there is NO conditional branch in onRequest 0xeb8288–
// 0xeb8588 that can skip the baseUrl() call, and NO ret/exit in
// that range — only an EXCEPTION can prevent 0xeb8588 from
// running (most plausibly the encrypt Await at 0xeb857c, or
// `int::parse` at 0xeb855c, or one of the getter/apiHeaders awaits
// before 0xeb8288). LAZY-INIT CACHING CAVEAT (read the export with
// this in mind): each getter is skipped entirely on repeat
// requests once its field is cached (LoadField + `b.ne` skip), so
// the ABSENCE of a getter marker on a 2nd/3rd request proves
// NOTHING about where onRequest stopped — only a FIRST request's
// marker sequence is diagnostic. Call order: platformUid ->
// platformModel -> getTimeZone -> getTimeZoneIdentifier ->
// getOsVersion -> apiHeaders -> encrypt -> baseUrl. Patch 69 also
// corrects the RequestOptions offsets (see the P67 paragraph
// above): kReqBaseUrlOff 0x47 -> 0x48, kReqPathOff 0x5b -> 0x5c —
// Diagnostics #45's 6/6 `(undecoded)` REQ lines were the off-by-
// one, not a decode failure. P66's 10 s delay, all 15 P68 hooks
// (onRequest stays marker-only), P65 decoding, the 5000-line caps
// and the mincore hardening are unchanged.
//
// Patch 70 (MEASUREMENT ONLY — did platformUid RETURN, and did
// onRequest COMPLETE?):
// Diagnostics #46 PROVED onRequest (0xeb7ebc) runs for the failing
// login requests, DeviceHelper.platformUid (GAID fetch, entry
// 0x718404) is called, but platformModel / getTimeZone /
// getTimeZoneIdentifier / getOsVersion / apiHeaders / encrypt /
// Api.baseUrl() NEVER run, and the request's baseUrl is genuinely
// EMPTY -> Dart "No host specified in URI" -> toast. Three new
// ENTRY-ONLY marker hooks (hook count 22 -> 25), all verified
// against the Blutter asm (Worker A):
//   0x718438  DeviceHelper.platformUid RETURN, cached fast path
//             (`b #0xf4de14 ; ReturnAsyncNotFutureStub`, x0 =
//             previously stored uid)
//   0x71851c  DeviceHelper.platformUid RETURN, main/fresh path
//             (same stub, x0 = uid String reloaded from static
//             field 0x1d68 after SpUtils::writeToBase at 0x718508)
//   0xeb86fc  onRequest handler.next() CALL SITE (`bl #0xeb745c ;
//             RequestInterceptorHandler::next`, x1 = handler,
//             x2 = options) — the single next() site; no
//             resolve()/reject() site exists in onRequest.
// platformUid is ASYNC: no plain `ret` exists, so the two
// ReturnAsyncNotFutureStub branches ARE the returns. If
// AdvertisingId::id (0x718484) throws or its Future errors at the
// AwaitStub (0x718490), NEITHER return site fires — entry without
// return is itself the signal for a throw. There is no catch
// block in platformUid. Do NOT hook the `ret` at 0x7183f8 — it
// belongs to the previous function.
// The next() pre-hook fires BEFORE the call: it proves onRequest
// REACHED handler.next(), not that next() returned. A return-site
// hook proves the getter RETURNED.
// TRY/CATCH HYPOTHESIS — CORRECTED IN PATCH 71 (was "REFUTED"
// in P70, wrongly): Worker A read only the linear instruction
// listing and concluded no try/catch exists. That is NOT provable
// from Blutter: Dart try/catch lives in the EXCEPTION TABLE, which
// Blutter does not emit. Worker B (Patch 71 audit) found positive
// evidence of handler-like code the linear reading missed: a
// 0x50-byte block at 0xeb86a0-0xeb86f0 (`sub SP, fp, #0x150`; a
// GDT dynamic call; `LogUtil._isDebug` late-init at 0xeb86d4) that
// falls through to 0xeb86f4 -> next(), is targeted by NO branch,
// and is statically unreachable by normal control flow — reachable
// only via the exception table (a catch handler) or the async
// machinery. Its position (immediately before next(), skipping
// the whole encrypt/baseUrl segment) is exactly that of a
// catch-and-continue handler. So the P70 reading is withdrawn:
// if platformUid throws, onRequest MAY catch it and proceed to
// next() WITHOUT setting baseUrl — which is exactly the #47
// signature (NEXT fires, UID-RET/ENCRYPT/BASEURL-CALL never do,
// 2-3 ms ONREQ->NEXT). The 0xeb86a0 hook in Patch 71 decides it
// on the phone: CATCH firing proves the catch path; NEXT firing
// with CATCH x0 kills it.
// Each marker is the P68 onRequest precedent: `(void) ctx;` + one
// emit, no register reads, no decoding. The two UID-RET sites
// share the api name Mako.Gate.BASE-UID-RET (BASE-GET-UID is
// already the entry hook) but are separate bodies so the site
// address is in the value string. P66's 10 s delay, all 22 P69
// hooks, P65 decoding, the 5000-line caps and the mincore
// hardening are unchanged. kReqBaseUrlOff / kReqPathOff stay
// 0x48 / 0x5c (phone-proven in #46) — do not touch.
//
// Patch 71 (FIX + measurement): the ROOT CAUSE is now proven by
// the audit chain (see CHANGES_BN.md): Mako's GAID fetch
// (AdvertisingIdClient.getAdvertisingIdInfo) fails FAST inside a
// CloneLab clone — the GMS availability gate reads gms/vending
// PackageInfo WITH signature flags, CloneLab's fakes carry NULL
// signatures, GoogleSignatureVerifier fails, availability = 9
// (SERVICE_INVALID) -> IOException("Google Play services not
// available") in milliseconds -> the plugin posts the error ->
// platformUid throws at the AwaitStub -> onRequest catches it
// (0xeb86a0 block) -> next() WITHOUT baseUrl -> ArgumentError
// "No host specified in URI" -> toast. In MochiCloner the clone
// is a real installed app, so getPackageInfo returns the REAL
// GMS/vending records WITH real Google signatures, the gate
// passes, the GAID returns, and login works. THE FIX (Java,
// BActivityThread.installPatch71GaidHook): a Pine hook on
// AdvertisingIdClient.getAdvertisingIdInfo (the exact method the
// plugin calls, verified in Mako's classes3.dex) that returns
// `new AdvertisingIdClient.Info(<stable per-user GAID>, false)`
// without ever calling the real client — so the signature gate
// and the broken virtual-GMS bind are both bypassed. The GAID is
// a deterministic UUID (UUID.nameUUIDFromBytes) derived from the
// profile Android ID, stable per virtual user, valid UUID format,
// never "0000-0000". If the app does not bundle GMS
// (ClassNotFoundException) the hook is SKIPPED, not failed —
// non-Mako apps are unaffected. Six new native markers (hook
// count 25 -> 31) confirm the fix's mechanism on the phone (see
// the kCatchSite comment below).
//
// Decision table (see CHANGES_BN.md, MakoGateHook.h, LiveTrace):
//   UID-RET fires -> platformUid RETURNED (GAID fetch completed).
//   UID-RET never fires while GET-UID fires -> platformUid hangs
//     or throws (its Future never completes with a value).
//   NEXT fires -> onRequest completed normally and proceeded (the
//     request reached URI construction legitimately — which
//     requires fall-through past encrypt and baseUrl(), so if NEXT
//     fires but BASEURL-CALL still never does, the baseUrl() call
//     itself or its hook is the suspect).
//   NEXT never fires while collapses happen -> onRequest never
//     completed; the failing request reached URI construction by
//     another path (or a different Dio/interceptor).
//   CATCH fires -> the catch-and-continue path ran (the GAID
//     error was caught inside onRequest); the fix did NOT take
//     effect for that request — read UID-AWAIT / ADID next.
//   UID-AWAIT fires -> the GAID Future returned a value.
//   ADID fires but UID-AWAIT never does -> the GAID Future
//     errored (or is still pending) — the fix did not answer it.
//   ENCRYPT-CALL / BASEURL-CALLSITE / BASEURL-SET fire ->
//     onRequest reached those calls; if they fire but the
//     ENCRYPT / BASEURL-CALL entry hooks never do, the entry
//     hooks are broken, not the flow.

// Patch 95 (Phase 2 F3c): MAIN guest process only. The Java-side gate
// (BActivityThread.installPatch61MakoGateDiagnostics) checks the PACKAGE
// name only ("com.matchu.machat"), and handleBindApplication runs in
// EVERY guest process of Mako — a secondary process (e.g. ":remote")
// would start its own watcher, poll for libapp.so and install a second
// set of intercepts. MakoGateHook::install now reads /proc/self/cmdline
// (first NUL-terminated field = argv[0]) and proceeds only when it is
// exactly "com.matchu.machat": VirtualRuntime.setupRuntime() calls
// Process.setArgV0(processName) in handleBindApplication BEFORE the
// MakoGate install call, so argv[0] is already the guest process name
// here. A secondary process records mako.Gate.libapp SKIPPED and never
// starts a watcher. Unreadable cmdline fails OPEN (old behaviour) so a
// read error can never block the main process. No JNI signature change
// (NativeCore.installMakoGateHook() takes no args) — the gate lives
// entirely in this file. C++ change, UNCOMPILED on this VM.

#include "MakoGateHook.h"

#include <atomic>
#include <cerrno>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <memory>
#include <string>
#include <thread>

#include <elf.h>
#include <fcntl.h>
#include <link.h>
#include <pthread.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#include "shadowhook.h"
#include "xdl.h"

#include "../BoxCore.h"
#include "../Log.h"

// ---------------------------------------------------------------------------
// Patch 61 constants — Mako libapp.so, Dart 3.13.4, v2.4.3 / versionCode 209
// ---------------------------------------------------------------------------

// BuildID verified against the real libapp.so on 2026-12-04:
//   readelf -n libapp.so -> Build ID: b204e8b0a140e419200a7a0858e91244
static const char *kLibappBuildIdHex = "b204e8b0a140e419200a7a0858e91244";
// Snapshot hash, present as ASCII in .rodata (verified in the same file).
static const char *kSnapshotHash = "0451907c2eaa8467e848c0067bfe8ed4";

// File offsets in libapp.so (NOT runtime addresses — base is added later).
// Patch 95 (Phase 2 F3c): the guest package name the watcher is for —
// the main-process gate compares /proc/self/cmdline (argv[0], set by
// Process.setArgV0 in VirtualRuntime.setupRuntime) against this.
static const char *kMakoPackage = "com.matchu.machat";
static const uintptr_t kProceedEntry = 0x65a060;
static const uintptr_t kHandleResponseEntry = 0x663938;
static const uintptr_t kProceedCollapse = 0x65a324;
static const uintptr_t kGate1 = 0x664398;
static const uintptr_t kBusinessStatus = 0x664274;
static const uintptr_t kCatchAll = 0x6642cc;

// Patch 64: the original exception Api.proceed's catch-all swallows.
//   0x65a2e0  catch-handler entry of Api.proceed (x0 = original
//             exception, x1 = stack trace on entry).
//   0x6a7bdc  DioException::DioException constructor (x1 = this,
//             x2 = error, x3 = requestOptions on entry).
static const uintptr_t kDioErrorEntry = 0x65a2e0;
static const uintptr_t kDioExceptionCtor = 0x6a7bdc;

// Patch 67: WHY the Api Dio baseUrl is empty (all file offsets in
// libapp.so, base added later — verified against the Blutter asm,
// see the header comment). The ret site 0x9e7bc0 is a single 4-byte
// `ret` like any other intercepted instruction; the pre-hook there
// reads x0 just before it returns (ShadowHook has no onLeave).
//   0xeb7ebc  AppInterceptor.onRequest entry (x2 = RequestOptions)
//   0x9e7b50  Api.baseUrl() entry
//   0x9e7bc0  Api.baseUrl() single return site (x0 = String)
//   0xa721a4  DomainNameManager.getBackupDomainName entry
//   0xa721e8  "Has set domainName:" site (domain at [fp,-0x10])
//   0xa72284  "Success getBackupDomainName-->" site (same slot)
//   0xa727dc  DomainNameManager._setBackupDomainName entry (x1 = domain)
static const uintptr_t kOnRequestEntry = 0xeb7ebc;
static const uintptr_t kBaseUrlEntry = 0x9e7b50;
static const uintptr_t kBaseUrlRet = 0x9e7bc0;
static const uintptr_t kDomainMgrEntry = 0xa721a4;
static const uintptr_t kDomainHasSetSite = 0xa721e8;
static const uintptr_t kDomainSuccessSite = 0xa72284;
static const uintptr_t kSetBackupEntry = 0xa727dc;

// Patch 69: the steps INSIDE AppInterceptor.onRequest (all file
// offsets in libapp.so, base added later — verified against the
// Blutter asm, see the header comment). All seven are entry-only
// markers (P68 onRequest precedent): no register is read, no value
// is decoded. The `bl` targets inside onRequest (0xeb7f0c,
// 0xeb7f4c, 0xeb7f8c, 0xeb7fe4, 0xeb8048, 0xeb80f4, 0xeb856c) match
// these entries exactly.
//   0xeb871c  AESKits::encrypt entry (`// ** addr: 0xeb871c,
//             size: 0x120`, api.dart:863, normal EnterFrame
//             prologue; 0xeb856c is the CALL SITE inside
//             onRequest, NOT the entry)
//   0x718404  DeviceHelper.platformUid (`// ** addr: 0x718404`,
//             device_utils.dart:694, async getter)
//   0x717d24  DeviceHelper.platformModel (`// ** addr: 0x717d24`,
//             device_utils.dart:85, async getter)
//   0x9acbfc  DeviceHelper.getTimeZone (`// ** addr: 0x9acbfc`,
//             device_utils.dart:903, SYNCHRONOUS)
//   0x9ac828  Locate.getTimeZoneIdentifier (`// ** addr: 0x9ac828`,
//             location.dart:12886, async)
//   0x715eb4  DeviceHelper.getOsVersion (`// ** addr: 0x715eb4`,
//             device_utils.dart:13, async)
//   0x9e7360  AppInterceptor.apiHeaders (`// ** addr: 0x9e7360`,
//             api.dart:3094, async)
static const uintptr_t kEncryptEntry = 0xeb871c;
static const uintptr_t kPlatformUidEntry = 0x718404;
static const uintptr_t kPlatformModelEntry = 0x717d24;
static const uintptr_t kGetTimeZoneEntry = 0x9acbfc;
static const uintptr_t kGetTimeZoneIdEntry = 0x9ac828;
static const uintptr_t kGetOsVersionEntry = 0x715eb4;
static const uintptr_t kApiHeadersEntry = 0x9e7360;

// Patch 70: platformUid RETURN sites + onRequest handler.next()
// call site (all file offsets in libapp.so, base added later —
// verified against the Blutter asm, see the header comment).
// platformUid is ASYNC: no plain `ret` exists. Exactly TWO exit
// sites, both `b #0xf4de14 ; ReturnAsyncNotFutureStub`:
//   0x718438  cached fast path (x0 = previously stored uid)
//   0x71851c  main/fresh path (x0 = uid String reloaded from
//             static field 0x1d68 after SpUtils::writeToBase
//             at 0x718508)
// If AdvertisingId::id (0x718484) throws or its Future errors at
// the AwaitStub (0x718490), NEITHER site fires — entry without
// return is itself the signal. No catch block in this function.
// The `ret` at 0x7183f8 belongs to the previous function — do NOT
// hook it.
//   0xeb86fc  handler.next() call site in onRequest
//             (`bl #0xeb745c ; RequestInterceptorHandler::next`,
//             x1 = handler, x2 = options) — the single next()
//             site; no resolve()/reject() site exists in
//             onRequest. A pre-hook here fires BEFORE the call:
//             it proves onRequest REACHED next(), not that next()
//             returned.
static const uintptr_t kPlatformUidRetCached = 0x718438;
static const uintptr_t kPlatformUidRetMain = 0x71851c;
static const uintptr_t kNextSite = 0xeb86fc;

// Patch 71: six new entry-only markers (hook count 25 -> 31).
// Diagnostics #47 PROVED the contradiction the P70 decision table
// could not resolve: NEXT fires (onRequest reached handler.next())
// but UID-RET, ENCRYPT and BASEURL-CALL never fire — while the
// onRequest asm shows no branch that can skip encrypt/baseUrl().
// Worker B (Patch 71 audit) found the missing piece: a 0x50-byte
// block at 0xeb86a0-0xeb86f0 inside onRequest that falls through
// to 0xeb86f4 -> next(), is targeted by NO branch, and is
// statically unreachable by normal control flow — reachable only
// via the exception table (a catch handler) or the async
// machinery, which Blutter does not emit. Its position (immediately
// before next(), skipping the whole encrypt/baseUrl segment) is
// exactly that of a catch-and-continue handler. The P70 claim
// "try/catch is REFUTED by the asm" is therefore WITHDRAWN —
// Blutter cannot prove the absence of a catch. These six sites
// decide it on the phone:
//   0xeb86a0  suspect catch-block entry (`sub SP, fp, #0x150`,
//             first instruction of the 0xeb86a0 block). Fires
//             ONLY if the handler path runs — the single most
//             decisive measurement: CATCH firing proves the
//             catch hypothesis; NEXT firing with CATCH x0 kills it.
//   0x718494  first instruction AFTER the GAID await in
//             platformUid (`cmp w0, NULL`, right after the
//             AwaitStub call at 0x718490). Fires ONLY if the GAID
//             Future RETURNED a value (on error the function does
//             not resume here — the error propagates instead).
//   0xeb856c  AESKits::encrypt CALL SITE inside onRequest
//             (`bl #0xeb871c`). A call-site hook, not an entry
//             hook: it fires iff execution REACHES the call,
//             regardless of whether the callee's entry hook
//             (ENCRYPT, 0xeb871c) works.
//   0xeb8588  Api.baseUrl() CALL SITE inside onRequest
//             (`bl #0x9e7b50`). Same reasoning as ENCRYPT-CALL.
//   0xeb859c  baseUrl=() CALL SITE inside onRequest
//             (`bl #0x6b76c4`). Fires iff baseUrl() returned and
//             the result is being assigned to the options.
//   0x7196e0  AdvertisingId::id entry (`// ** addr: 0x7196e0`,
//             advertising_id.dart, bare MethodChannel
//             invokeMethod("getAdvertisingId") + await at
//             0x719734, no timeout, no catch). Fires iff the GAID
//             fetch was attempted at all.
static const uintptr_t kCatchSite = 0xeb86a0;
static const uintptr_t kUidAwaitRet = 0x718494;
static const uintptr_t kEncryptCallSite = 0xeb856c;
static const uintptr_t kBaseUrlCallSite = 0xeb8588;
static const uintptr_t kBaseUrlSetSite = 0xeb859c;
static const uintptr_t kAdvertisingIdEntry = 0x7196e0;

// Patch 77 (MEASUREMENT ONLY — pin the Mako black-screen stall):
// Diagnostics #28: Mako stays BLACK after P76, profile-independent
// (user 1 PROFILE-SKIPPED still black), zero FATAL, zero flutter
// exceptions, zero Mako.Gate events, zero Toast, zero SurfaceView.
// The stall is AFTER libapp.so loads and BEFORE any Dart activity:
// #48 (P71, known-good) explodes into Dart activity ~0.6 s after
// libapp verification; #28 never does. P76's GetStorage crash fix
// WORKED (#28:729: a GOT-hooked mkdir/mkdirat fires on the data
// dir returning EEXIST; coverage mkdir=1 at install #5) and all
// P76 changes were ruled OUT as hang causes from code reading.
// The P72 data-path fake is the prime suspect region (the #27
// crash proved Dart's first file op targets the fake path), but
// the EXACT await that hangs is NOT proven — hence measurement,
// not a fix. Ten new ENTRY-ONLY markers (same P68/P69/P70/P71
// precedent: `(void) ctx;` + one emit, no register reads, no
// decoding), all re-verified against the Blutter asm
// (~/workspace/mako-apk/blutter-out/asm/whisper/main.dart and
// get_storage/src/storage/io.dart):
//   0x9e15e0  ::main entry (EnterFrame, `// ** addr: 0x9e15e0`)
//             — proves the Dart isolate entered main().
//   0x9e1660  first instruction AFTER the setPreferredOrientations
//             await (AwaitStub at 0x9e165c) — `bl
//             setEnabledSystemUIMode`. Fires iff that await
//             returned. (P71 UID-AWAIT precedent: an await-return
//             marker is the first instruction AFTER the `bl
//             AwaitStub`, never the `bl` itself.)
//   0x9e1670  first instruction AFTER the setEnabledSystemUIMode
//             await (AwaitStub at 0x9e166c) — SystemUiOverlayStyle
//             load. Fires iff that await returned.
//   0x9e16d0  first instruction AFTER the CryptoWorker.init await
//             (AwaitStub at 0x9e16cc) — MkStore static-field load.
//             Fires iff CryptoWorker.init returned.
//   0x9e1704  first instruction AFTER the MkStore.init await
//             (AwaitStub at 0x9e1700) — `bl FaceVerify::configure`.
//             Fires iff MkStore.init (GetStorage.init x2) returned.
//   0x9e1780  runApp() call site (`bl #0x9e5f08`) — fires iff
//             main() reached runApp (everything after MkStore.init
//             is sync/fire-and-forget until here).
//   0xb64150  _SplashScreenState.build entry (EnterFrame,
//             `// ** addr: 0xb64150`, whisper/main.dart) — CONTROL:
//             fires iff a first frame was built. The splash is
//             WHITE (Container colour all-1.0 + app icon), so a
//             hang after the first frame would show white, not
//             black — black means no first frame.
//   0x6a45cc  first instruction AFTER the _getImplicitDir await in
//             StorageImpl._fileDb (AwaitStub at 0x6a45c8, io.dart).
//             CORRECTION to the brief's 0x6a45c8: 0x6a45c8 IS the
//             `bl AwaitStub` — hooking it would fire when the
//             await is ENTERED, before _getImplicitDir returns,
//             which cannot distinguish "platform channel never
//             replied" from "create never returned". The return
//             site is 0x6a45cc (the P71 UID-AWAIT convention).
//             Fires iff _getImplicitDir returned.
//   0x6a4558  GetStorage _getFile existsSync==FALSE branch
//             (fall-through of `tbz w0, #4, #0x6a4578` at 0x6a4554,
//             io.dart) — the file does NOT exist, so _getFile calls
//             createSync(recursive: true) (GDT -0xacf, 0x6a4568–
//             0x6a4574). PATCH 78 CORRECTION: P77 named this
//             GSTOR-EXISTS-YES ("exists==TRUE, create() path") —
//             INVERTED. A fresh install fired it at #30:25.203 while
//             the file demonstrably did not exist, and the
//             fall-through calls createSync with r2=true
//             (recursive) — the create path, i.e. the NOT-exists
//             branch. Renamed GSTOR-CREATE-PATH.
//   0x6a4578  _getFile RETURN site (both branches converge here:
//             `ldur x0, [fp, #-0x10]; b ReturnAsyncStub`) — fires
//             iff _getFile returned. PATCH 78 CORRECTION: P77 named
//             this GSTOR-EXISTS-NO ("exists==FALSE, direct return")
//             — INVERTED twice over: it is the exists==TRUE branch
//             target (tbz jumps here when bit #4 is CLEAR, i.e.
//             existsSync returned true) AND the create-path return.
//             On a FRESH install it fires iff createSync returned
//             (discriminator (a) for the H1/H2 decision: never fires
//             -> createSync threw; fires -> createSync returned).
//             Renamed GSTOR-CREATE-RET.
//   0x6a5658  first instruction AFTER the File.open await in
//             StorageImpl._getRandomFile (AwaitStub at 0x6a5654,
//             io.dart) — `mov x2, x0`, then field_13 is stored.
//             PATCH 78 discriminator (b): fires iff File.open(mode:
//             append) COMPLETED. (a) fires + (b) never -> H2 (the
//             open await never completed); both fire -> the stall is
//             later (lengthSync/flush/_readFile in _init 0x93b04c).
// The flutter_callback_cache.json ENOENT in #28 is BENIGN (fresh
// install, also in #27 where Dart continued past it).
// INSTALL SPLIT (why the 31-count does NOT become 41): the 10 s
// P66 delay stays for the 31 login-gate hooks, but main() runs
// ~0.6 s after libapp verification — a 10 s-delayed install would
// land AFTER main() finished, so NONE of these 11 markers could
// ever fire. The 11 startup markers therefore install IMMEDIATELY
// after libapp verification (installStartupMarkers, same verify +
// same shadowhook-init preamble), and the 31 delayed hooks are
// untouched (still 31/31, still after the 10 s delay). Two install
// lines in the export: "[MAKO-GATE] 11/11 startup markers
// installed" (immediate) and "[MAKO-GATE] 31/31 hooks installed"
// (~10 s later). The early install re-enters the P63 question
// (install during isolate startup intermittently hung Mako on the
// splash) — but P66's own analysis DISPROVED the torn-instruction
// mechanism (one atomic 4-byte store), the callbacks are the
// lightest possible (one emit, no register reads), and the
// alternative (delayed install) is markers that provably never
// fire. If P77 hangs at the splash where P76 opened, the early
// install itself is the suspect — report the install line time.
// RACE CAVEAT (read the export this way): a marker that FIRES is
// decisive; a marker that does NOT fire is decisive ONLY if the
// "11/11 startup markers installed" line's timestamp PRECEDES
// main()'s run (~0.6 s after libapp verification). If the install
// line lands after main() already ran, an absent early marker
// proves nothing (installed too late) — only the markers after
// the install time are readable. The watcher poll is tightened
// 500 ms -> 100 ms (kWatcherPollMs) to shrink this race; the 10 s
// delay for the 31 gate hooks is unchanged.
static const uintptr_t kMainEntry = 0x9e15e0;
static const uintptr_t kMainAfterOrient = 0x9e1660;
static const uintptr_t kMainAfterUiMode = 0x9e1670;
static const uintptr_t kMainAfterCrypto = 0x9e16d0;
static const uintptr_t kMainAfterMkStore = 0x9e1704;
static const uintptr_t kMainRunApp = 0x9e1780;
static const uintptr_t kSplashBuildEntry = 0xb64150;
static const uintptr_t kGstorDirOk = 0x6a45cc;
static const uintptr_t kGstorCreatePath = 0x6a4558;  // Patch 78: was kGstorExistsYes (inverted name)
static const uintptr_t kGstorCreateRet = 0x6a4578;   // Patch 78: was kGstorExistsNo (inverted name)
static const uintptr_t kGstorOpenDone = 0x6a5658;    // Patch 78: _getRandomFile File.open await returned

// Dart class ids (Blutter Classes table for this snapshot).
static const uint32_t kCidApiException = 431;   // {fbitmap:12, sid:45, size:20}
static const uint32_t kCidResponse = 2778;      // {fbitmap:0, size:44}
static const uint32_t kCidOneByteString = 94;   // {lenOffset:8, dataOffset:16}
static const uint32_t kCidTwoByteString = 95;   // {lenOffset:8, dataOffset:16}
static const uint32_t kCidNull = 172;

// Patch 64 class ids (Blutter Classes table for this snapshot).
static const uint32_t kCidDioException = 2793;          // size 36
static const uint32_t kCidDioExceptionType = 7132;
static const uint32_t kCidSocketException = 5898;
static const uint32_t kCidHandshakeException = 5911;
static const uint32_t kCidTlsException = 5909;
static const uint32_t kCidCertificateException = 5910;
static const uint32_t kCidOSError = 5964;
static const uint32_t kCidClientSocketException = 1643;

// Patch 65 class ids (Blutter Classes table for this snapshot).
static const uint32_t kCidArgumentError = 6688;  // size 28
static const uint32_t kCidMint = 61;     // {valOffset:8} — raw int64 @8
static const uint32_t kCidDouble = 62;   // {valOffset:8} — double @8
static const uint32_t kCidBool = 63;     // {valOffset:8} — bool byte @8

// Patch 67 class id (Blutter Classes table for this snapshot).
static const uint32_t kCidRequestOptions = 3789;  // size 108

// DioException layout (size 36, field offset 8, all fields 4-byte
// compressed object pointers):
//   requestOptions @8, response @12 (nullable), type @16 (ptr to
//   DioExceptionType, never null), error @20 (nullable),
//   stackTrace @24 (nullable), message @28 (nullable String ptr).
static const size_t kDioTypeOff = 16;
static const size_t kDioErrorOff = 20;
static const size_t kDioMsgOff = 28;
// DioExceptionType layout: index raw int64 at real 8 (NO Smi shift),
// name compressed String ptr at real 16.
static const size_t kDioTypeIndexOff = 8;
static const size_t kDioTypeNameOff = 16;
// Underlying error objects — message-offset dispatch (Patch 65):
//   @8  default: SocketException (proven by the objs.txt const
//       instance), OSError (SDK field order, String-cid checked),
//       _ClientSocketException (BEST GUESS — UNPROVEN; size 20,
//       sid 1642; a failed String-cid check prints
//       "(message-undecoded)", never a wrong value).
//   @12 TlsException family (HandshakeException, CertificateException
//       extend TlsException, same layout): `type` @8, `message` @12
//       (SDK secure_socket.dart declaration order type, message,
//       osError). P64's @8 was WRONG here — it would print e.g.
//       "HandshakeException: HandshakeException".
//   @24 ArgumentError: asm-proven (see the header comment); decoded
//       by decodeArgumentErrorMessage, NOT as a plain String field,
//       because message is `dynamic`.
// OSError.errorCode is a raw int64 at real 12 (no shift).
static const size_t kUnderlyingMsgOff = 8;
static const size_t kTlsMsgOff = 12;
static const size_t kArgErrMsgOff = 24;
static const size_t kOSErrorCodeOff = 12;

// ApiException layout (size 0x14 = 20 bytes):
//   code    real offset 8,  raw int64 (NO Smi shift — see header comment)
//   message real offset 16, 32-bit compressed pointer to a String
static const size_t kExCodeOff = 8;
static const size_t kExMsgOff = 16;
// Response.statusCode: real offset 20, 32-bit Smi (>> 1).
static const size_t kRespStatusOff = 20;
// Patch 67: RequestOptions layout (cid 3789, size 108, superclass
// id 3788 — the _MixinApplication295&_RequestConfig&OptionsMixin
// mixin). baseUrl @0x48 and path @0x5c are 32-bit compressed
// pointers to Strings. Patch 69 CORRECTION: P67 said 0x47/0x5b,
// but the asm immediates are one less than the real offsets
// because the register holds a TAGGED pointer (real+1) — the
// file's own proven convention (ApiException code @8 from
// `stur x0,[x1,#7]`, message @16 from `stur w0,[x1,#0xf]`,
// Response statusCode @20 from `ldur w1,[x0,#0x13]`). The `_uri`
// getter reads baseUrl at `ldur w1,[x0,#0x47]` from `this` (x0,
// tagged) and path at `ldur w0,[x1,#0x5b]` from `this` (x1,
// tagged), with a sentinel check branching to the `_baseUrl`
// late-error stub; the ctor stores path at `stur w0,[x8,#0x5b]`
// into the tagged new object (x8 — `ldurb w16,[x8,#-1]` tag read
// follows); the `_uri` getter reads field_5b and tests
// startsWith("https?:"). So the real offsets are 0x48/0x5c. A hook
// reading 0x47/0x5b reads a shifted/garbage pointer — exactly the
// 6/6 `(undecoded)` REQ lines in Diagnostics #45.
static const size_t kReqBaseUrlOff = 0x48;
static const size_t kReqPathOff = 0x5c;
// String layout: tag at real+0, len (Smi) at real+8, data at real+16.
static const size_t kStrLenOff = 8;
static const size_t kStrDataOff = 16;

// LiveTrace value cap (matches LiveTrace.PREVIEW_MAX_NATIVE = 120).
static const size_t kValueMax = 120;
// Per-process cap on Mako-Gate lines (own counter, Patch 61).
static const int kMakoTraceCap = 500;

// Watcher: poll every 100 ms, up to 10 minutes. Patch 77: 500 ms ->
// 100 ms — the 11 startup markers (10 P77 + 1 P78) must install BEFORE main()
// runs (~0.6 s after libapp verification), so a 500 ms poll could
// land the install after main() already started. The 10 s P66
// delay for the 31 gate hooks is unchanged (the wait starts from
// verification, not from the poll).
static const int kWatcherTries = 6000;
static const int kWatcherPollMs = 100;

// Patch 66: delay between libapp.so being verified and the intercepts
// being installed (milliseconds). The watcher used to call
// installHooks(base) the instant libapp.so appeared — which is while
// the Flutter engine is still starting the Dart isolate and the Dart
// thread is beginning to execute those very functions (Api.proceed
// for the startup config fetch). P63 was the first build in which the
// intercepts actually installed (P62's dlopen could never find
// libapp.so), and P63/P64 intermittently hang Mako on the splash
// screen and then crash out of CloneLab (user-bisected: P62 opens,
// P63 hangs, P64 hangs; Diagnostics #40 opened Mako 5x on P63, so
// the hang is intermittent, and P64 also hung on the other phone).
// The code-level analysis (Patch 66) DISPROVED the torn-instruction
// mechanism: ShadowHook's patch is a single atomic 4-byte store
// (island mode, sh_util.c __atomic_store_n SEQ_CST), so patching a
// running function cannot corrupt its execution — but the install
// landing during isolate startup is the only new P63 work on the
// app's critical startup path, and the intercept callbacks are brand-
// new JNI + file-I/O work on the Dart thread (AttachCurrentThread +
// LiveTrace.recordSampled + per-line file open/write/close) that
// never ran in P62. The xdl poll and the log caps were ruled out
// (find-only poll every 500 ms; O(1) ring append / counter gate /
// export-time read — none can stall startup for minutes).
// 10 s: the startup config fetch runs in the first ~1-2 s after
// libapp.so appears and the user reaches the login screen ~2-5 s
// after process start, so 10 s is safely past startup with margin
// for a cold start on a mid-range phone. Tradeoff (honest): a login
// tap inside the first 10 s after launch is NOT captured by the
// gate hooks (they are not installed yet) — tap login again after
// the splash clears, or wait ~10 s after launch before tapping.
// The delay also doubles as a bisect: if P66 still hangs at the
// splash, the install-timing theory is wrong and the callbacks
// themselves are the suspect; if the splash passes and login
// diagnostics appear, the startup-window install was the cause.
// The xdl watcher is KEPT (no revert to dlopen — that would make
// the hooks never install) and the 5000-line caps are KEPT.
static const int kInstallDelayMs = 10000;

// ---------------------------------------------------------------------------
// Patch 61: HookHealth from native — copy of BoxCore.cpp's
// recordHookHealth (same fail-silent pattern: fresh FindClass per call,
// ExceptionClear everywhere). Keys used here: "mako.Gate.libapp" and
// "mako.Gate.hooks" only.
// ---------------------------------------------------------------------------

// Patch 165: cached HookHealth class/method, resolved in
// initTrace() on the Java caller thread. The old per-call
// FindClass ran on the watcher pthread / Dart thread, where
// FindClass resolves against the boot loader and never finds
// the app class -- every native-recorded HookHealth row
// (libapp/hooks/startup/MAIN-*/GSTOR-*) stayed SKIPPED even
// when the marker demonstrably fired in LiveTrace.
static jclass g_makoHookHealthClass = nullptr;  // global ref
static jmethodID g_makoHookHealthRecordMid = nullptr;

static void recordHookHealth(JNIEnv *env, const char *key,
                             const char *status, const char *reason) {
    if (env == nullptr || key == nullptr || status == nullptr) {
        return;
    }
    jclass cls = g_makoHookHealthClass;
    jmethodID mid = g_makoHookHealthRecordMid;
    bool localCls = false;
    if (cls == nullptr || mid == nullptr) {
        // Fallback for a Java-thread caller before initTrace
        // cached the class; still fail-silent on native threads.
        cls = env->FindClass("top/niunaijun/blackbox/app/HookHealth");
        if (cls == nullptr) {
            env->ExceptionClear();
            return;
        }
        localCls = true;
        mid = env->GetStaticMethodID(cls, "record",
                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V");
        if (mid == nullptr) {
            env->ExceptionClear();
            env->DeleteLocalRef(cls);
            return;
        }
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
    if (localCls) env->DeleteLocalRef(cls);
}

#if defined(__aarch64__)

// ---------------------------------------------------------------------------
// Patch 61: own LiveTrace plumbing — copy of the NativeIOHook pattern
// (initTrace / emitNativeTrace / getTraceEnv / traceGate), with SEPARATE
// file-scope globals so the two emitters never share state.
// ---------------------------------------------------------------------------

thread_local bool s_inMakoLog = false;
static std::atomic<int> s_makoEmitted{0};
static std::string g_makoDiagDir;            // <filesDir>/diagnostics
static std::string g_makoTraceFlagPath;      // <filesDir>/diagnostics/live-trace.enabled
static std::atomic<long> s_makoTracePollMs{0};
static std::atomic<bool> s_makoTraceFlagOn{false};
static std::atomic<bool> s_makoTraceReady{false};
static jclass g_makoLiveTraceClass = nullptr;  // global ref, set by initTrace
static jmethodID g_makoRecordSampledMid = nullptr;

// Cheap off-gate: poll the flag file at most once per second (the file
// itself is the cross-process switch — the host creates/deletes it).
static bool traceGate() {
    if (!s_makoTraceReady.load(std::memory_order_acquire)) return false;
    struct timespec ts{};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    long nowMs = static_cast<long>(ts.tv_sec) * 1000L + ts.tv_nsec / 1000000L;
    long last = s_makoTracePollMs.load(std::memory_order_relaxed);
    if (nowMs - last < 1000) {
        return s_makoTraceFlagOn.load(std::memory_order_relaxed);
    }
    s_makoTracePollMs.store(nowMs, std::memory_order_relaxed);
    bool on = !g_makoTraceFlagPath.empty() &&
              ::access(g_makoTraceFlagPath.c_str(), F_OK) == 0;
    s_makoTraceFlagOn.store(on, std::memory_order_relaxed);
    return on;
}

// JNIEnv for the calling thread. Follows BoxCore::ensureEnvCreated's
// precedent: an unattached native thread is attached and stays attached
// for the process lifetime (the Dart isolate thread is a native thread
// not attached to the JVM). Fail-silent: null means "skip this line".
static JNIEnv *getTraceEnv() {
    JavaVM *vm = BoxCore::getJavaVM();
    if (vm == nullptr) return nullptr;
    JNIEnv *env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) == JNI_OK) {
        return env;
    }
    if (vm->AttachCurrentThread(&env, nullptr) == JNI_OK) {
        return env;
    }
    return nullptr;
}

// One Mako-Gate line into LiveTrace.recordSampled. Never throws, never
// blocks the hooked Dart call beyond one JNI round-trip. sampleKey may
// be nullptr (= record every call — LiveTrace.recordInternal skips
// sampling for a null key); a non-null key folds at 1/sec on the Java
// side. Source is always "BY_DESIGN": log-only observation, as Patch
// 55's Toast/Socket lines use.
static void emitMakoTrace(const char *api, const char *source,
                          const std::string &value, bool ok,
                          const char *reason, const char *sampleKey) {
    if (s_inMakoLog) return;
    if (!traceGate()) return;
    if (s_makoEmitted.load(std::memory_order_relaxed) >= kMakoTraceCap) {
        return;
    }
    s_inMakoLog = true;
    int savedErrno = errno;
    JNIEnv *env = getTraceEnv();
    if (env != nullptr && g_makoLiveTraceClass != nullptr &&
        g_makoRecordSampledMid != nullptr) {
        // Keep values within the 120-char native preview cap, and strip
        // NULs (NewStringUTF stops at the first NUL — a Dart string
        // containing one would otherwise truncate the value silently).
        std::string v;
        v.reserve(value.size());
        for (size_t i = 0; i < value.size() && v.size() < kValueMax; ++i) {
            if (value[i] != '\0') v.push_back(value[i]);
        }
        jstring japi = env->NewStringUTF(api);
        jstring jsource = env->NewStringUTF(source);
        jstring jvalue = env->NewStringUTF(v.c_str());
        jstring jreason = env->NewStringUTF(reason == nullptr ? "ok" : reason);
        jstring jkey = sampleKey == nullptr ? nullptr
                                            : env->NewStringUTF(sampleKey);
        if (japi != nullptr && jsource != nullptr && jvalue != nullptr &&
            jreason != nullptr && (sampleKey == nullptr || jkey != nullptr)) {
            env->CallStaticVoidMethod(g_makoLiveTraceClass, g_makoRecordSampledMid,
                                      japi, jsource, jvalue,
                                      ok ? JNI_TRUE : JNI_FALSE, jreason, jkey);
        }
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (japi != nullptr) env->DeleteLocalRef(japi);
        if (jsource != nullptr) env->DeleteLocalRef(jsource);
        if (jvalue != nullptr) env->DeleteLocalRef(jvalue);
        if (jreason != nullptr) env->DeleteLocalRef(jreason);
        if (jkey != nullptr) env->DeleteLocalRef(jkey);
        s_makoEmitted.fetch_add(1, std::memory_order_relaxed);
    }
    errno = savedErrno;
    s_inMakoLog = false;
}

// Patch 61: native Live Trace setup — copy of NativeIOHook::initTrace
// (BlackBoxCore.getContext -> getFilesDir -> diagnostics dir +
// live-trace.enabled flag path; cache LiveTrace.recordSampled).
// Every step fail-silent: a null anywhere leaves tracing off
// (s_makoTraceReady == false) and the hooks still install, with
// HookHealth as the only channel. The ready flag is set only on full
// success, so a failed first attempt can be retried by a later
// install() call.
static void initTrace(JNIEnv *env) {
    if (env == nullptr) return;
    // Patch 165: cache HookHealth first, on this Java thread,
    // even if LiveTrace setup below bails out.
    if (g_makoHookHealthClass == nullptr) {
        jclass hh = env->FindClass(
                "top/niunaijun/blackbox/app/HookHealth");
        if (hh == nullptr) {
            env->ExceptionClear();
        } else {
            jmethodID hhMid = env->GetStaticMethodID(hh, "record",
                    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V");
            if (hhMid == nullptr) {
                env->ExceptionClear();
            } else {
                g_makoHookHealthClass =
                        (jclass) env->NewGlobalRef(hh);
                if (g_makoHookHealthClass == nullptr) {
                    env->ExceptionClear();
                } else {
                    g_makoHookHealthRecordMid = hhMid;
                }
            }
            env->DeleteLocalRef(hh);
        }
    }
    if (s_makoTraceReady.load(std::memory_order_acquire)) return;
    jclass bbClass = env->FindClass("top/niunaijun/blackbox/BlackBoxCore");
    if (bbClass == nullptr) {
        env->ExceptionClear();
        return;
    }
    jmethodID getCtx = env->GetStaticMethodID(bbClass, "getContext",
                                              "()Landroid/content/Context;");
    if (getCtx == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(bbClass);
        return;
    }
    jobject ctx = env->CallStaticObjectMethod(bbClass, getCtx);
    if (ctx == nullptr || env->ExceptionCheck()) {
        env->ExceptionClear();
        env->DeleteLocalRef(bbClass);
        return;
    }
    jclass ctxClass = env->GetObjectClass(ctx);
    jmethodID getFilesDir = env->GetMethodID(ctxClass, "getFilesDir",
                                             "()Ljava/io/File;");
    jobject dir = nullptr;
    if (getFilesDir != nullptr) {
        dir = env->CallObjectMethod(ctx, getFilesDir);
    }
    if (dir == nullptr || env->ExceptionCheck()) {
        env->ExceptionClear();
        env->DeleteLocalRef(ctx);
        env->DeleteLocalRef(bbClass);
        return;
    }
    jclass fileClass = env->GetObjectClass(dir);
    jmethodID getAbs = env->GetMethodID(fileClass, "getAbsolutePath",
                                        "()Ljava/lang/String;");
    jstring path = nullptr;
    if (getAbs != nullptr) {
        path = (jstring) env->CallObjectMethod(dir, getAbs);
    }
    if (path == nullptr || env->ExceptionCheck()) {
        env->ExceptionClear();
        env->DeleteLocalRef(dir);
        env->DeleteLocalRef(ctx);
        env->DeleteLocalRef(bbClass);
        return;
    }
    const char *chars = env->GetStringUTFChars(path, nullptr);
    if (chars == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(path);
        env->DeleteLocalRef(dir);
        env->DeleteLocalRef(ctx);
        env->DeleteLocalRef(bbClass);
        return;
    }
    g_makoDiagDir = std::string(chars) + "/diagnostics";
    g_makoTraceFlagPath = g_makoDiagDir + "/live-trace.enabled";
    env->ReleaseStringUTFChars(path, chars);
    env->DeleteLocalRef(path);
    env->DeleteLocalRef(dir);
    env->DeleteLocalRef(ctx);
    env->DeleteLocalRef(bbClass);
    // Cache the up-call (class + method id) now, not per hooked call.
    // Signature verified against LiveTrace.java:
    //   recordSampled(String api, String source, String value,
    //                 boolean ok, String reason, String sampleKey)
    jclass local = env->FindClass("top/niunaijun/blackbox/app/LiveTrace");
    if (local == nullptr) {
        env->ExceptionClear();
        return;
    }
    jmethodID mid = env->GetStaticMethodID(local, "recordSampled",
            "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;ZLjava/lang/String;Ljava/lang/String;)V");
    if (mid == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(local);
        return;
    }
    g_makoLiveTraceClass = (jclass) env->NewGlobalRef(local);
    env->DeleteLocalRef(local);
    if (g_makoLiveTraceClass == nullptr) {
        env->ExceptionClear();
        return;
    }
    g_makoRecordSampledMid = mid;
    s_makoTraceReady.store(true, std::memory_order_release);
}

// ---------------------------------------------------------------------------
// Patch 61: guarded Dart-heap reads. A hook must never crash the clone:
// every dereference goes through these helpers — null check, alignment
// check, and an msync page check before touching heap memory. On ANY
// decode failure the caller logs the failure and continues.
// ---------------------------------------------------------------------------

static long pageSizeCached() {
    static long ps = 0;
    if (ps <= 0) {
        ps = sysconf(_SC_PAGESIZE);
        if (ps <= 0) ps = 4096;
    }
    return ps;
}

// Patch 68: WHY msync alone was insufficient (Diagnostics #44).
// P67 crashed Mako with SIGSEGV code 2 (SEGV_ACCERR), fault addr
// 0x7101931100 — a 4-byte memcpy inside the onRequest decode, of a
// decompressed pointer that landed in a mapped-but-unreadable page
// (reserved-but-uncommitted Dart heap region / guard page). msync
// CANNOT catch that: msync(MS_ASYNC) only asks whether the address
// range belongs to a mapped VMA — it returns 0 for ANY mapped page,
// regardless of its permissions, so it passes on a PROT_NONE page
// and the next memcpy faults with SEGV_ACCERR. mincore CAN: it
// reports, per page, whether the page is actually resident in
// memory (vec bit 0). A live Dart heap object's page is always
// resident — anonymous heap pages are never swapped, and the page
// was written when the object was allocated — so a non-resident
// page here means the decompressed pointer is garbage, not a real
// object. No heap-range check is added: no heap bounds exist in
// this code (only heapBase from x28), and inventing bounds would
// be guessing. The decompression formula itself is unchanged —
// P64/P65 decodes proved it correct in Diagnostics #41/#42/#43.
static bool isResidentReadable(uintptr_t addr, size_t len) {
    if (addr == 0 || len == 0) return false;
    if (addr + len - 1 < addr) return false;  // wrap
    long ps = pageSizeCached();
    uintptr_t firstPage = addr & ~(uintptr_t)(ps - 1);
    uintptr_t lastPage = (addr + len - 1) & ~(uintptr_t)(ps - 1);
    unsigned char vec = 0;
    // Patch 97 (F6): check EVERY page in [addr, addr+len), not only
    // first+last — a bad middle page used to pass and fault later.
    // firstPage/lastPage are page-aligned and lastPage is reachable
    // by ps-sized steps, so the loop always terminates at lastPage.
    for (uintptr_t page = firstPage; ; page += (uintptr_t) ps) {
        if (::mincore((void *) page, (size_t) ps, &vec) != 0) {
            return false;  // unmapped
        }
        if ((vec & 1) == 0) return false;  // page not resident
        if (page == lastPage) break;
    }
    return true;
}

// True iff every byte in [addr, addr+len) sits on a mapped page.
// msync(MS_ASYNC) touches no data — it only faults the page tables —
// so a bad address fails here instead of segfaulting the Dart isolate.
static bool isReadable(uintptr_t addr, size_t len) {
    if (addr == 0 || len == 0) return false;
    if (addr + len - 1 < addr) return false;  // wrap
    long ps = pageSizeCached();
    uintptr_t firstPage = addr & ~(uintptr_t)(ps - 1);
    uintptr_t lastPage = (addr + len - 1) & ~(uintptr_t)(ps - 1);
    if (::msync((void *) firstPage, 1, MS_ASYNC) != 0) return false;
    if (lastPage != firstPage &&
        ::msync((void *) lastPage, 1, MS_ASYNC) != 0) return false;
    // Patch 68: msync alone is NOT enough — it passes on mapped-
    // but-unreadable (PROT_NONE) pages (#44 SEGV_ACCERR). Also
    // require the pages to be resident (mincore) — every existing
    // isReadable call site gets the hardening for free.
    return isResidentReadable(addr, len);
}

static bool readU32(uintptr_t addr, uint32_t &out) {
    if (!isReadable(addr, sizeof(uint32_t))) return false;
    std::memcpy(&out, (const void *) addr, sizeof(out));
    return true;
}

static bool readI64(uintptr_t addr, int64_t &out) {
    if (!isReadable(addr, sizeof(int64_t))) return false;
    std::memcpy(&out, (const void *) addr, sizeof(out));
    return true;
}

// Heap base from the Dart HEAP_BITS register (x28):
//   HEAP_BITS = write_barrier_mask << 32 | heap_base >> 32
// The low 32 bits are heap_base >> 32, so the base is recovered by
// shifting them back up. 0 means "not a Dart thread / not initialised".
static uint64_t heapBaseFrom(shadowhook_cpu_context_t *ctx) {
    if (ctx == nullptr) return 0;
    return ((uint64_t)(uint32_t) ctx->regs[28]) << 32;
}

// Decompress a tagged Dart pointer to the real object address.
// tagged: the 64-bit register/stack value. Its low 32 bits are the
// compressed tagged pointer (bit 0 set for heap objects); adding the
// 4GB-aligned heap base reconstructs the full address, then the tag
// bit is removed. Returns false when the value is not a tagged heap
// object or the object header is unreadable.
static bool decompressTagged(uint64_t tagged, uint64_t heapBase,
                             uint64_t &realOut) {
    if ((tagged & 1) == 0) return false;  // Smi (or null) — not an object
    if (heapBase == 0) return false;
    uint64_t decompressed = heapBase + (int64_t)(int32_t)(uint32_t) tagged;
    if (decompressed == 0) return false;
    uint64_t real = decompressed - 1;
    if ((real & 7) != 0) return false;  // Dart objects are 8-byte aligned
    if (!isReadable(real, 8)) return false;
    realOut = real;
    return true;
}

// Class id from the object tag word: cid = (tag >> 12) & 0xFFFFF.
static bool getCid(uint64_t real, uint32_t &cidOut) {
    uint32_t tag = 0;
    if (!readU32(real, tag)) return false;
    cidOut = (tag >> 12) & 0xFFFFF;
    return true;
}

static void appendUtf8(std::string &out, uint32_t cp) {
    if (cp < 0x80) {
        out.push_back((char) cp);
    } else if (cp < 0x800) {
        out.push_back((char) (0xC0 | (cp >> 6)));
        out.push_back((char) (0x80 | (cp & 0x3F)));
    } else {
        out.push_back((char) (0xE0 | (cp >> 12)));
        out.push_back((char) (0x80 | ((cp >> 6) & 0x3F)));
        out.push_back((char) (0x80 | (cp & 0x3F)));
    }
}

// Decode a Dart String (cid 94 OneByteString / 95 TwoByteString) from a
// tagged pointer. Mirrors the Blutter Frida decoder (getDartString /
// getDartTwoByteString): len at real+8 is a Smi (>> 1), data at real+16.
// OneByteString bytes are Latin-1 (converted to UTF-8); TwoByteString
// units are UTF-16 (BMP converted to UTF-8, surrogates / unpaired
// units become '?'). len sanity cap 512; at most maxChars code points
// are copied into the log value. Returns false on any decode failure.
static bool decodeDartString(uint64_t tagged, uint64_t heapBase,
                             std::string &out, size_t maxChars) {
    uint64_t real = 0;
    if (!decompressTagged(tagged, heapBase, real)) return false;
    uint32_t cid = 0;
    if (!getCid(real, cid)) return false;
    if (cid != kCidOneByteString && cid != kCidTwoByteString) return false;
    uint32_t lenRaw = 0;
    if (!readU32(real + kStrLenOff, lenRaw)) return false;
    uint32_t len = lenRaw >> 1;  // Smi
    if (len > 512) return false;
    if (len == 0) {
        out.clear();
        return true;
    }
    size_t dataBytes = (cid == kCidOneByteString) ? (size_t) len
                                                  : (size_t) len * 2;
    if (!isReadable(real + kStrDataOff, dataBytes)) return false;
    // Copy the data region first, then decode from the local copy.
    std::string buf(dataBytes, '\0');
    std::memcpy(&buf[0], (const void *) (real + kStrDataOff), dataBytes);
    out.clear();
    size_t chars = 0;
    if (cid == kCidOneByteString) {
        for (uint32_t i = 0; i < len && chars < maxChars; ++i, ++chars) {
            appendUtf8(out, (uint8_t) buf[i]);  // Latin-1 -> UTF-8
        }
    } else {
        uint32_t i = 0;
        while (i < len && chars < maxChars) {
            uint16_t u = 0;
            std::memcpy(&u, buf.data() + (size_t) i * 2, sizeof(u));
            ++i;
            ++chars;
            if (u >= 0xD800 && u <= 0xDBFF && i < len) {
                // High surrogate: consume a following low surrogate as
                // one '?' (a lone high surrogate is also '?').
                uint16_t u2 = 0;
                std::memcpy(&u2, buf.data() + (size_t) i * 2, sizeof(u2));
                if (u2 >= 0xDC00 && u2 <= 0xDFFF) ++i;
                out.push_back('?');
            } else if (u >= 0xD800 && u <= 0xDFFF) {
                out.push_back('?');  // lone / unpaired surrogate
            } else {
                appendUtf8(out, u);
            }
        }
    }
    return true;
}

// Scan Dart-stack args 0-3 (from x15 = SPREG, 8 bytes each) for an
// object whose cid is in cids[], mirroring the Frida script's
// findArgByClassName (which tolerates the hidden type-args slot by
// scanning instead of assuming a fixed slot). Returns the tagged value
// and real address of the first match.
static bool findArgByCid(shadowhook_cpu_context_t *ctx, uint64_t heapBase,
                         const uint32_t *cids, size_t nCids,
                         uint64_t &taggedOut, uint64_t &realOut) {
    if (ctx == nullptr || heapBase == 0 || cids == nullptr || nCids == 0) {
        return false;
    }
    uint64_t sp = ctx->regs[15];  // x15 = SPREG
    if (!isReadable(sp, 8 * 4)) return false;
    for (int idx = 0; idx < 4; ++idx) {
        uint64_t arg = 0;
        std::memcpy(&arg, (const void *) (sp + (uintptr_t) idx * 8),
                    sizeof(arg));
        if ((arg & 1) == 0) continue;  // Smi — not an object
        uint64_t real = 0;
        if (!decompressTagged(arg, heapBase, real)) continue;
        uint32_t cid = 0;
        if (!getCid(real, cid)) continue;
        for (size_t k = 0; k < nCids; ++k) {
            if (cid == cids[k]) {
                taggedOut = arg;
                realOut = real;
                return true;
            }
        }
    }
    return false;
}

// Patch 65: forward declaration — peekCid is defined in the Patch
// 64 section below; decodeApiException's message branch needs it
// for the null-object check (the VM stores the Null OBJECT, cid
// 172, never 0 — see decodeFieldString).
static bool peekCid(uint64_t tagged, uint64_t heapBase, uint32_t &cidOut);

// Decode the ApiException in x0 at a throw site. Returns true when the
// code was read (the message is best-effort: on failure msgOut is
// "(message-undecoded)" but the code is still valid). Returns false
// with failOut naming the problem when the exception itself cannot be
// decoded — the caller logs failOut and continues.
static bool decodeApiException(uint64_t x0, uint64_t heapBase,
                               int64_t &codeOut, std::string &msgOut,
                               std::string &failOut) {
    if ((x0 & 1) == 0) {
        failOut = "(x0 not a tagged object)";
        return false;
    }
    uint64_t real = 0;
    if (!decompressTagged(x0, heapBase, real)) {
        failOut = "(ApiException unreadable)";
        return false;
    }
    uint32_t cid = 0;
    if (!getCid(real, cid)) {
        failOut = "(cid unreadable)";
        return false;
    }
    if (cid != kCidApiException) {
        failOut = "(cid!=431)";
        return false;
    }
    // code at real+8: RAW int64 — the asm stores the already-decoded
    // int (see the header comment). Do NOT shift: shifting would turn
    // a 404 into 202. Only -1/0 survive a shift, and those are raw too.
    int64_t code = 0;
    if (!readI64(real + kExCodeOff, code)) {
        failOut = "(code unreadable)";
        return false;
    }
    codeOut = code;
    uint32_t msgCompressed = 0;
    if (!readU32(real + kExMsgOff, msgCompressed)) {
        msgOut = "(message-undecoded)";
        return true;
    }
    if (msgCompressed == 0) {
        msgOut = "(message-null)";
        return true;
    }
    // message at real+16: 32-bit compressed pointer to a String.
    uint64_t msgTagged = heapBase + (int64_t)(int32_t) msgCompressed;
    // Patch 65: same null-object fix as decodeFieldString — the VM
    // initialises pointer fields to the Null OBJECT (cid 172), never
    // to 0, so the `== 0` test above is dead for a real null field.
    // A null message used to fall through to decodeDartString, fail
    // the String-cid check, and print "(message-undecoded)".
    uint32_t msgCid = 0;
    if (peekCid(msgTagged, heapBase, msgCid) && msgCid == kCidNull) {
        msgOut = "(message-null)";
        return true;
    }
    std::string msg;
    if (!decodeDartString(msgTagged, heapBase, msg, 100)) {
        msgOut = "(message-undecoded)";
        return true;
    }
    msgOut = msg;
    return true;
}

// ---------------------------------------------------------------------------
// Patch 64: DioException decoding. Same guarded-read discipline as
// above (msync page check before every dereference, cid verified
// before any field is read). On ANY decode failure the caller logs
// the failure and continues — a hook must never crash the clone.
// ---------------------------------------------------------------------------

// Class id of a tagged Dart pointer, without decoding the object.
static bool peekCid(uint64_t tagged, uint64_t heapBase, uint32_t &cidOut) {
    uint64_t real = 0;
    if (!decompressTagged(tagged, heapBase, real)) return false;
    return getCid(real, cidOut);
}

// Read a compressed-pointer String field at real+off. Returns true
// and sets out when a String decoded (possibly empty); returns false
// when the field is null (isNull=true), unreadable, or not a String
// (decodeDartString itself checks the String cid 94/95).
static bool decodeFieldString(uint64_t real, size_t off, uint64_t heapBase,
                              std::string &out, size_t maxChars,
                              bool &isNull) {
    isNull = false;
    uint32_t compressed = 0;
    if (!readU32(real + off, compressed)) return false;
    if (compressed == 0) {
        isNull = true;
        return false;
    }
    uint64_t tagged = heapBase + (int64_t)(int32_t) compressed;
    // Patch 65: the Dart VM initialises pointer fields to the Null
    // OBJECT (cid 172), never to 0 (runtime/vm/raw_object.h,
    // runtime/vm/object.h: "Used to initialize object pointer fields
    // to Object::null() instead of 0") — so a null field is a real
    // heap object here, not a zero word. The `compressed == 0` check
    // above is dead for a real null field and stays only as
    // belt-and-braces. Without this check a null message fell
    // through to decodeDartString, failed the String-cid check
    // (172 != 94/95), and printed "(message-undecoded)" with
    // isNull=false. peekCid failing (unreadable object) is NOT
    // null — decodeDartString then fails the same way as before.
    uint32_t fieldCid = 0;
    if (peekCid(tagged, heapBase, fieldCid) && fieldCid == kCidNull) {
        isNull = true;
        return false;
    }
    return decodeDartString(tagged, heapBase, out, maxChars);
}

// DioExceptionType index -> name (Dio's own enum order).
static const char *dioTypeName(int64_t index) {
    switch (index) {
        case 0: return "connectionTimeout";
        case 1: return "sendTimeout";
        case 2: return "receiveTimeout";
        case 3: return "badCertificate";
        case 4: return "badResponse";
        case 5: return "cancel";
        case 6: return "connectionError";
        case 7: return "unknown";
        default: return "invalid-index";
    }
}

// Patch 65: generated static cid->name table (table-driven, NOT
// dynamic — the dynamic Thread -> IsolateGroup -> class-table route
// was NOT implemented: every numeric offset in that chain exists in
// the VM source only as OFFSET_OF(...), never as a number, and the
// ClassTable is a std::tuple whose layout the source explicitly says
// is unstable, so NO offset in that chain may be guessed).
// Generated from the Blutter class table in mako-login-hook.js
// (snapshot hash 0451907c2eaa8467e848c0067bfe8ed4,
//  libapp.so BuildID b204e8b0a140e419200a7a0858e91244).
// REGENERATE if libapp.so changes — cids are snapshot-specific.
// Every entry whose name ends in Error or Exception (132 entries,
// sorted by cid, deduplicated by cid — first wins; duplicate names
// kept as separate cid-keyed entries, e.g. ApiException at cids 431
// and 603).
struct CidName { uint32_t cid; const char* name; };
static const CidName kCidNames[] = {
    {181, "VideoCompressTimeoutException"},
    {182, "VideoUploadCancelledException"},
    {183, "VideoResolutionException"},
    {184, "VideoFileTooLargeException"},
    {431, "ApiException"},
    {468, "WebResourceError"},
    {469, "AndroidWebResourceError"},
    {488, "SslError"},
    {513, "WebResourceError"},
    {525, "WebSocketChannelException"},
    {585, "UnsupportedSchemeError"},
    {586, "UriContentError"},
    {603, "ApiException"},
    {629, "DatabaseException"},
    {630, "SqfliteDatabaseException"},
    {811, "RegistryFactoryException"},
    {833, "InvalidCipherTextException"},
    {851, "MissingPlatformDirectoryException"},
    {852, "PathException"},
    {861, "OpenStoreException"},
    {862, "CantLaunchPageException"},
    {962, "NIMError"},
    {1126, "JsonEncodingException"},
    {1127, "JsonDataException"},
    {1374, "IAPError"},
    {1446, "CacheRetrievalError"},
    {1462, "HandleError"},
    {1468, "ImageException"},
    {1642, "ClientException"},
    {1643, "_ClientSocketException"},
    {1668, "_EncodingRangeException"},
    {1675, "ReparseException"},
    {1676, "SourceSpanException"},
    {1677, "SourceSpanFormatException"},
    {1678, "StringScannerException"},
    {1679, "ParseError"},
    {1811, "PositionUpdateException"},
    {1812, "PermissionRequestInProgressException"},
    {1813, "PermissionDeniedException"},
    {1814, "PermissionDefinitionsNotFoundException"},
    {1815, "LocationServiceDisabledException"},
    {1816, "InvalidPermissionException"},
    {1817, "AlreadySubscribedException"},
    {1818, "ActivityMissingException"},
    {2152, "MissingPluginException"},
    {2153, "PlatformException"},
    {2285, "NetworkImageLoadException"},
    {2693, "FirebaseException"},
    {2718, "FacePhotoException"},
    {2726, "FaceVerificationApiException"},
    {2793, "DioException"},
    {2928, "SecretBoxPaddingError"},
    {2932, "SecretBoxAuthenticationError"},
    {3011, "TaskException"},
    {3012, "TaskHttpException"},
    {3013, "TaskResumeException"},
    {3014, "TaskConnectionException"},
    {3015, "TaskUrlException"},
    {3016, "TaskFileSystemException"},
    {3043, "AudioPlayerException"},
    {3420, "AgoraRtcException"},
    {3512, "PictureRasterizationException"},
    {4987, "_HelperError"},
    {5894, "StdinException"},
    {5895, "StdoutException"},
    {5898, "SocketException"},
    {5909, "TlsException"},
    {5910, "CertificateException"},
    {5911, "HandshakeException"},
    {5921, "ProcessException"},
    {5945, "FileSystemException"},
    {5946, "PathNotFoundException"},
    {5947, "PathExistsException"},
    {5948, "PathAccessException"},
    {5964, "OSError"},
    {5971, "WebSocketException"},
    {6008, "RedirectException"},
    {6009, "IOException"},
    {6010, "HttpException"},
    {6101, "RemoteError"},
    {6107, "IsolateSpawnException"},
    {6114, "IterableElementError"},
    {6355, "_ZoneHandleUncaughtError"},
    {6377, "_DelayedError"},
    {6460, "TimeoutException"},
    {6462, "DeferredLoadException"},
    {6470, "AsyncError"},
    {6508, "_InternalError"},
    {6645, "IntegerDivisionByZeroException"},
    {6646, "FormatException"},
    {6647, "ArchiveException"},
    {6648, "ArchivePasswordException"},
    {6649, "ArchiveLimitException"},
    {6650, "ArchiveChecksumException"},
    {6651, "ArchiveMacException"},
    {6652, "ZstdSequencesEncoderException"},
    {6653, "ZstdSequencesException"},
    {6654, "ZstdLiteralsException"},
    {6655, "ZstdHuffmanEncoderException"},
    {6656, "ZstdHuffmanException"},
    {6657, "ZstdFseEncoderException"},
    {6658, "ZstdFseException"},
    {6659, "ZstdFrameException"},
    {6661, "ZstdBlockException"},
    {6662, "_Exception"},
    {6663, "Exception"},
    {6664, "StackOverflowError"},
    {6665, "OutOfMemoryError"},
    {6666, "Error"},
    {6668, "CompressError"},
    {6671, "FlutterError"},
    {6672, "AbstractClassInstantiationError"},
    {6673, "FieldAccessError"},
    {6674, "ReachabilityError"},
    {6675, "LateError"},
    {6677, "JsonUnsupportedObjectError"},
    {6678, "JsonCyclicError"},
    {6679, "_DeferredNotLoadedError"},
    {6680, "_CompileTimeError"},
    {6681, "_TypeError"},
    {6682, "_AssertionError"},
    {6683, "ConcurrentModificationError"},
    {6684, "StateError"},
    {6685, "UnimplementedError"},
    {6686, "UnsupportedError"},
    {6687, "NoSuchMethodError"},
    {6688, "ArgumentError"},
    {6689, "IndexError"},
    {6690, "RangeError"},
    {6691, "TypeError"},
    {6692, "AssertionError"},
    {6924, "PingError"},
};
static const char* classNameForCid(uint32_t cid) { for (size_t i = 0; i < sizeof(kCidNames)/sizeof(kCidNames[0]); ++i) if (kCidNames[i].cid == cid) return kCidNames[i].name; return nullptr; }

// Underlying error object cid -> display name. Any other cid is
// reported as its number — never guessed.
static std::string underlyingErrorName(uint32_t cid) {
    const char* name = classNameForCid(cid);
    if (name != nullptr) return std::string(name);
    return "cid=" + std::to_string(cid);
}

// Patch 65: decode the `message` field of an ArgumentError (cid
// 6688) at real+24. The field is `dynamic`, so a non-String is
// legitimate — classify BEFORE trusting it, same guarded-read
// discipline as P64 (isReadable/msync first, never crash):
//   Smi (bit 0 clear) -> the decoded integer (value >> 1);
//   null (cid 172) -> "(message-null)";
//   String (cid 94/95) -> decodeDartString (failure ->
//     "(message-undecoded)");
//   Mint (cid 61) -> raw int64 @+8 (valOffset:8 in the class table);
//   Double (cid 62) -> the double @+8 (valOffset:8);
//   Bool (cid 63) -> the bool byte @+8 (valOffset:8);
//   any other cid -> "(message-not-a-string: <ClassName>)" (name
//     from the generated table, else "cid=NNNN").
// Unreadable field -> "(message-unreadable)" (distinct from
// "(message-undecoded)"). NEVER prints a wrong value. The
// `compressed == 0` check is belt-and-braces (the VM never stores 0
// in a pointer field — it stores the Null object).
static std::string decodeArgumentErrorMessage(uint64_t real,
                                              uint64_t heapBase) {
    uint32_t compressed = 0;
    if (!readU32(real + kArgErrMsgOff, compressed)) {
        return "(message-unreadable)";
    }
    if (compressed == 0) {
        return "(message-null)";
    }
    if ((compressed & 1) == 0) {
        // Smi: the integer message itself, shifted (31-bit Smi in
        // the 32-bit compressed slot).
        return std::to_string((int32_t) compressed >> 1);
    }
    uint64_t tagged = heapBase + (int64_t)(int32_t) compressed;
    uint32_t cid = 0;
    if (!peekCid(tagged, heapBase, cid)) {
        return "(message-undecoded)";
    }
    if (cid == kCidNull) {
        return "(message-null)";
    }
    if (cid == kCidOneByteString || cid == kCidTwoByteString) {
        std::string s;
        if (decodeDartString(tagged, heapBase, s, 40)) return s;
        return "(message-undecoded)";
    }
    uint64_t valReal = 0;
    if (cid == kCidMint) {
        int64_t v = 0;
        if (decompressTagged(tagged, heapBase, valReal) &&
            readI64(valReal + 8, v)) {
            return std::to_string(v);
        }
        return "(message-undecoded)";
    }
    if (cid == kCidDouble) {
        double d = 0;
        if (decompressTagged(tagged, heapBase, valReal) &&
            isReadable(valReal + 8, sizeof(double))) {
            std::memcpy(&d, (const void *) (valReal + 8), sizeof(d));
            char buf[32];
            std::snprintf(buf, sizeof(buf), "%g", d);
            return std::string(buf);
        }
        return "(message-undecoded)";
    }
    if (cid == kCidBool) {
        uint8_t b = 0;
        if (decompressTagged(tagged, heapBase, valReal) &&
            isReadable(valReal + 8, sizeof(b))) {
            std::memcpy(&b, (const void *) (valReal + 8), sizeof(b));
            return b != 0 ? "true" : "false";
        }
        return "(message-undecoded)";
    }
    const char* clsName = classNameForCid(cid);
    if (clsName != nullptr) {
        return std::string("(message-not-a-string: ") + clsName + ")";
    }
    return "(message-not-a-string: cid=" + std::to_string(cid) + ")";
}

// Describe the underlying `error` object (one level only, cid-checked):
// "<Type>: <message>" with a best-effort message (String-cid
// checked); OSError also carries " errorCode=<n>". Null -> "none".
// Patch 65 message-offset dispatch: @8 default (SocketException,
// OSError, _ClientSocketException — the last is a best guess,
// UNPROVEN), @12 for the TlsException family (type @8, message @12
// — P64's @8 was wrong there), @24 for ArgumentError via
// decodeArgumentErrorMessage (message is `dynamic`).
static void describeUnderlyingError(uint64_t tagged, uint64_t heapBase,
                                    std::string &out) {
    if (tagged == 0) {
        out = "none";
        return;
    }
    if ((tagged & 1) == 0) {
        out = "(error-not-an-object)";
        return;
    }
    uint64_t real = 0;
    if (!decompressTagged(tagged, heapBase, real)) {
        out = "(error-unreadable)";
        return;
    }
    uint32_t cid = 0;
    if (!getCid(real, cid)) {
        out = "(error-cid-unreadable)";
        return;
    }
    if (cid == kCidNull) {
        out = "none";
        return;
    }
    std::string name = underlyingErrorName(cid);
    if (cid == kCidArgumentError) {
        std::string msg = decodeArgumentErrorMessage(real, heapBase);
        if (msg == "(message-null)") {
            out = name + " (message-null)";
        } else {
            out = name + ": " + msg;
        }
    } else {
        size_t msgOff = kUnderlyingMsgOff;
        if (cid == kCidTlsException || cid == kCidHandshakeException ||
            cid == kCidCertificateException) {
            msgOff = kTlsMsgOff;
        }
        bool msgNull = false;
        std::string msg;
        if (decodeFieldString(real, msgOff, heapBase, msg, 40,
                              msgNull)) {
            out = name + ": " + msg;
        } else if (msgNull) {
            out = name + " (message-null)";
        } else {
            out = name + " (message-undecoded)";
        }
    }
    // OSError also carries a raw int64 errorCode @12 (no Smi shift —
    // fbitmap-proven native field, like ApiException.code).
    if (cid == kCidOSError) {
        int64_t code = 0;
        if (readI64(real + kOSErrorCodeOff, code)) {
            out += " errorCode=" + std::to_string(code);
        }
    }
}

// Decode a DioException (cid 2793) from a tagged pointer. typeOut is
// the DioExceptionType name (the object's own name string when it
// decodes, else the index table), typeIndexOut the raw index,
// msgOut the Dio message ("-" when null/empty), errorOut the
// one-level underlying-error description. Returns false with failOut
// naming the problem when the exception itself cannot be decoded.
static bool decodeDioException(uint64_t tagged, uint64_t heapBase,
                               std::string &typeOut, int64_t &typeIndexOut,
                               std::string &msgOut, std::string &errorOut,
                               std::string &failOut) {
    uint64_t real = 0;
    if (!decompressTagged(tagged, heapBase, real)) {
        failOut = "(DioException unreadable)";
        return false;
    }
    uint32_t cid = 0;
    if (!getCid(real, cid)) {
        failOut = "(cid unreadable)";
        return false;
    }
    if (cid != kCidDioException) {
        failOut = "(cid!=2793)";
        return false;
    }
    // type @16: compressed ptr to DioExceptionType (never null).
    uint32_t typeCompressed = 0;
    if (!readU32(real + kDioTypeOff, typeCompressed) ||
        typeCompressed == 0) {
        failOut = "(type unreadable)";
        return false;
    }
    uint64_t typeTagged = heapBase + (int64_t)(int32_t) typeCompressed;
    uint64_t typeReal = 0;
    if (!decompressTagged(typeTagged, heapBase, typeReal)) {
        failOut = "(type unreadable)";
        return false;
    }
    uint32_t typeCid = 0;
    if (!getCid(typeReal, typeCid) || typeCid != kCidDioExceptionType) {
        failOut = "(type cid!=7132)";
        return false;
    }
    // index at real+8: RAW int64 — the enum stores the already-decoded
    // int, like ApiException.code. Do NOT shift.
    int64_t index = 0;
    if (!readI64(typeReal + kDioTypeIndexOff, index)) {
        failOut = "(type index unreadable)";
        return false;
    }
    typeIndexOut = index;
    // name @16 (compressed String ptr); fall back to the index table.
    bool nameNull = false;
    std::string name;
    if (decodeFieldString(typeReal, kDioTypeNameOff, heapBase, name, 40,
                          nameNull) && !name.empty()) {
        typeOut = name;
    } else {
        typeOut = dioTypeName(index);
    }
    // message @28 (nullable String ptr).
    bool msgNull = false;
    std::string m;
    if (decodeFieldString(real, kDioMsgOff, heapBase, m, 40, msgNull)) {
        msgOut = m.empty() ? "-" : m;
    } else {
        msgOut = msgNull ? "-" : "(message-undecoded)";
    }
    // error @20 (nullable): recurse one level, cid-checked.
    uint32_t errCompressed = 0;
    if (!readU32(real + kDioErrorOff, errCompressed)) {
        errorOut = "(error-unreadable)";
    } else if (errCompressed == 0) {
        errorOut = "none";
    } else {
        uint64_t errTagged = heapBase + (int64_t)(int32_t) errCompressed;
        describeUnderlyingError(errTagged, heapBase, errorOut);
    }
    return true;
}

// ---------------------------------------------------------------------------
// Patch 61: interceptors (pre callbacks). Execution continues at the
// hooked instruction automatically after the callback returns — the
// callbacks NEVER modify registers or memory. Each body is wrapped in
// try/catch(...) and saves/restores errno around the JNI up-call, so
// no C++ exception and no errno clobber can ever escape into Dart.
// ---------------------------------------------------------------------------

static void doProceedEntry(shadowhook_cpu_context_t *ctx) {
    uint64_t heapBase = heapBaseFrom(ctx);
    if (heapBase == 0) return;
    static const uint32_t kStringCids[] = {kCidOneByteString, kCidTwoByteString};
    uint64_t tagged = 0, real = 0;
    if (findArgByCid(ctx, heapBase, kStringCids, 2, tagged, real)) {
        std::string path;
        if (!decodeDartString(tagged, heapBase, path, 100)) {
            emitMakoTrace("Mako.Gate.proceed", "BY_DESIGN",
                          "[MAKO-GATE] proceed path=(path-undecoded)",
                          true, "ok", "MakoGate.entry");
            return;
        }
        // Mako makes many non-login API calls — only login paths are
        // logged, to keep the ring buffer for the toast moment.
        if (path.find("login") == std::string::npos) return;
        emitMakoTrace("Mako.Gate.proceed", "BY_DESIGN",
                      "[MAKO-GATE] proceed path=" + path,
                      true, "ok", "MakoGate.entry");
    } else {
        emitMakoTrace("Mako.Gate.proceed", "BY_DESIGN",
                      "[MAKO-GATE] proceed path=(path-undecoded)",
                      true, "ok", "MakoGate.entry");
    }
}

static void doHandleResponseEntry(shadowhook_cpu_context_t *ctx) {
    uint64_t heapBase = heapBaseFrom(ctx);
    if (heapBase == 0) return;
    static const uint32_t kRespCids[] = {kCidResponse};
    uint64_t tagged = 0, real = 0;
    bool hasResp = false;
    int statusCode = 0;
    if (findArgByCid(ctx, heapBase, kRespCids, 1, tagged, real)) {
        uint32_t scRaw = 0;
        // statusCode at real+20 is a 32-bit Smi (>> 1) — proven by the
        // Gate-1 check itself: ldur w1, [x0, #0x13] (tagged+0x13 =
        // real+20) compared against 0x190 = 200<<1.
        if (readU32(real + kRespStatusOff, scRaw)) {
            hasResp = true;
            statusCode = (int32_t) scRaw >> 1;
        }
    }
    if (!hasResp) {
        emitMakoTrace("Mako.Gate.handleResponse", "BY_DESIGN",
                      "[MAKO-GATE] handleResponse "
                      "(Response not found in args 0-3)",
                      true, "ok", "MakoGate.entry");
        return;
    }
    static const uint32_t kStringCids[] = {kCidOneByteString, kCidTwoByteString};
    std::string path;
    bool hasPath = false;
    if (findArgByCid(ctx, heapBase, kStringCids, 2, tagged, real)) {
        hasPath = decodeDartString(tagged, heapBase, path, 100);
    }
    // Log login calls, plus calls whose path could not be decoded but
    // which DID carry a Response (the statusCode is still evidence).
    // A decoded non-login path is skipped (ring-buffer noise).
    if (hasPath && path.find("login") == std::string::npos) return;
    std::string value = "[MAKO-GATE] handleResponse statusCode=" +
                        std::to_string(statusCode) + " path=" +
                        (hasPath ? path : "(path-undecoded)");
    emitMakoTrace("Mako.Gate.handleResponse", "BY_DESIGN", value,
                  true, "ok", "MakoGate.entry");
}

// tag: short tag for the value ("PROCEED-COLLAPSE", "GATE-1",
// "BUSINESS-STATUS", "CATCH-ALL"); api: the LiveTrace api name.
static void doThrowSite(shadowhook_cpu_context_t *ctx,
                        const char *tag, const char *api) {
    uint64_t heapBase = heapBaseFrom(ctx);
    if (heapBase == 0 || ctx == nullptr) return;
    // x0 holds the ApiException being thrown at every throw site.
    int64_t code = 0;
    std::string msg;
    std::string fail;
    std::string value;
    if (decodeApiException(ctx->regs[0], heapBase, code, msg, fail)) {
        value = std::string("[MAKO-GATE] ") + tag + " code=" +
                std::to_string(code) + " message=" + msg;
    } else {
        value = std::string("[MAKO-GATE] ") + tag + " " + fail;
    }
    // Throw sites are rare — record every call (null sampleKey).
    emitMakoTrace(api, "BY_DESIGN", value, true, "ok", nullptr);
}

static void onProceedEntry(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doProceedEntry(ctx); } catch (...) { /* never escape into Dart */ }
    errno = savedErrno;
}

static void onHandleResponseEntry(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doHandleResponseEntry(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

enum ThrowSite {
    kSiteProceedCollapse = 0,
    kSiteGate1 = 1,
    kSiteBusinessStatus = 2,
    kSiteCatchAll = 3,
};

static void onThrowSite(shadowhook_cpu_context_t *ctx, void *data) {
    int savedErrno = errno;
    try {
        switch ((uintptr_t) data) {
            case kSiteProceedCollapse:
                doThrowSite(ctx, "PROCEED-COLLAPSE",
                            "Mako.Gate.PROCEED-COLLAPSE");
                break;
            case kSiteGate1:
                doThrowSite(ctx, "GATE-1", "Mako.Gate.GATE-1");
                break;
            case kSiteBusinessStatus:
                doThrowSite(ctx, "BUSINESS-STATUS",
                            "Mako.Gate.BUSINESS-STATUS");
                break;
            case kSiteCatchAll:
                doThrowSite(ctx, "CATCH-ALL", "Mako.Gate.CATCH-ALL");
                break;
            default:
                break;
        }
    } catch (...) { /* never escape into Dart */ }
    errno = savedErrno;
}

// Patch 64 (primary): catch-handler entry of Api.proceed, 0x65a2e0.
// On entry x0 is the ORIGINAL exception the catch-all swallows
// (x1 is the stack trace) — the 0x65a324 PROCEED-COLLAPSE line only
// ever shows the NEW ApiException(-1, toast). Fires for EVERY
// failure mode (modes 1-4): handleResponse's ApiException is also
// caught by proceed's catch-all, so an ApiException here is decoded
// with the existing decoder. Never modifies x0/x1 or any register.
static void doDioError(shadowhook_cpu_context_t *ctx) {
    if (ctx == nullptr) return;
    uint64_t heapBase = heapBaseFrom(ctx);
    if (heapBase == 0) return;
    uint64_t x0 = ctx->regs[0];
    std::string value;
    if ((x0 & 1) == 0) {
        value = "[MAKO-GATE] DIO-ERROR (x0 not a tagged object)";
        emitMakoTrace("Mako.Gate.DIO-ERROR", "BY_DESIGN", value, true,
                      "ok", nullptr);
        return;
    }
    uint32_t cid = 0;
    if (!peekCid(x0, heapBase, cid)) {
        value = "[MAKO-GATE] DIO-ERROR (x0 unreadable)";
        emitMakoTrace("Mako.Gate.DIO-ERROR", "BY_DESIGN", value, true,
                      "ok", nullptr);
        return;
    }
    if (cid == kCidApiException) {
        // Modes 2-4: the original exception IS an ApiException
        // (thrown by handleResponse, re-caught here).
        int64_t code = 0;
        std::string msg;
        std::string fail;
        if (decodeApiException(x0, heapBase, code, msg, fail)) {
            value = "[MAKO-GATE] DIO-ERROR type=ApiException code=" +
                    std::to_string(code) + " msg=" + msg;
        } else {
            value = "[MAKO-GATE] DIO-ERROR type=ApiException " + fail;
        }
        emitMakoTrace("Mako.Gate.DIO-ERROR", "BY_DESIGN", value, true,
                      "ok", nullptr);
        return;
    }
    if (cid != kCidDioException) {
        value = "[MAKO-GATE] DIO-ERROR type=cid=" +
                std::to_string(cid) + " (not DioException/ApiException)";
        emitMakoTrace("Mako.Gate.DIO-ERROR", "BY_DESIGN", value, true,
                      "ok", nullptr);
        return;
    }
    std::string typeName;
    int64_t typeIndex = -1;
    std::string dioMsg;
    std::string errorDesc;
    std::string fail;
    if (!decodeDioException(x0, heapBase, typeName, typeIndex, dioMsg,
                            errorDesc, fail)) {
        value = "[MAKO-GATE] DIO-ERROR type=DioException " + fail;
        emitMakoTrace("Mako.Gate.DIO-ERROR", "BY_DESIGN", value, true,
                      "ok", nullptr);
        return;
    }
    // One line: type name + index, Dio message, underlying error
    // type + message. The 120-char native cap (emitMakoTrace) may
    // truncate the tail of a long error message — the type, which is
    // the decisive part, comes first.
    value = "[MAKO-GATE] DIO-ERROR type=DioException " + typeName +
            "(" + std::to_string(typeIndex) + ") msg=" + dioMsg +
            " error=" + errorDesc;
    emitMakoTrace("Mako.Gate.DIO-ERROR", "BY_DESIGN", value, true,
                  "ok", nullptr);
}

// Patch 67: RequestOptions field display. decodeFieldString
// returns false for null (isNull=true) and for unreadable /
// not-a-String (isNull=false) — the display distinguishes the
// three, and an empty String prints "(empty)" so it cannot be
// confused with a missing value in the log.
static std::string formatReqField(uint64_t real, size_t off,
                                  uint64_t heapBase) {
    bool isNull = false;
    std::string s;
    if (decodeFieldString(real, off, heapBase, s, 100, isNull)) {
        return s.empty() ? "(empty)" : s;
    }
    return isNull ? "(null)" : "(undecoded)";
}

// Patch 67: "baseUrl=<...> path=<...>" for a RequestOptions tagged
// pointer, or a "(requestOptions-...)" reason when the object itself
// is not a RequestOptions. The cid check IS the verification of the
// x3 = requestOptions claim (UNVERIFIED in the Frida script — it
// has no DioException-ctor hook): a wrong register would show up
// here as a cid mismatch, never as a silently wrong baseUrl.
static std::string decodeRequestOptions(uint64_t tagged,
                                        uint64_t heapBase) {
    if ((tagged & 1) == 0) return "(requestOptions-not-an-object)";
    uint64_t real = 0;
    if (!decompressTagged(tagged, heapBase, real)) {
        return "(requestOptions-unreadable)";
    }
    uint32_t cid = 0;
    if (!getCid(real, cid)) return "(requestOptions-cid-unreadable)";
    if (cid != kCidRequestOptions) {
        return "(requestOptions-cid=" + std::to_string(cid) + ")";
    }
    return "baseUrl=" + formatReqField(real, kReqBaseUrlOff, heapBase) +
           " path=" + formatReqField(real, kReqPathOff, heapBase);
}

// Patch 64 (complement): DioException::DioException constructor,
// 0x6a7bdc. On entry x1 is `this`, x2 is `error`, x3 is
// `requestOptions`. Only the error (x2) is logged, decoded the same
// way as above — DioException.type is NEVER decoded from the
// constructor's Dart stack (the named-arg slot formula is
// unverified); it is decoded from the constructed object's fields
// only, by the 0x65a2e0 hook. This fires for EVERY DioException
// construction anywhere in the app, not just login — correlate with
// the following PROCEED-COLLAPSE line (the last DIO-CTOR before a
// collapse is the relevant one). Never modifies any register.
// Patch 67 also logs x3 (RequestOptions) as Mako.Gate.BASE-REQ —
// the EFFECTIVE baseUrl + path the failing request carried;
// cid-checked (3789), so a wrong register logs
// (requestOptions-cid=N) instead of a wrong value.
static void doDioCtor(shadowhook_cpu_context_t *ctx) {
    if (ctx == nullptr) return;
    uint64_t heapBase = heapBaseFrom(ctx);
    if (heapBase == 0) return;
    std::string errorDesc;
    describeUnderlyingError(ctx->regs[2], heapBase, errorDesc);
    std::string value = "[MAKO-GATE] DIO-CTOR error=" + errorDesc;
    emitMakoTrace("Mako.Gate.DIO-CTOR", "BY_DESIGN", value, true,
                  "ok", nullptr);
    // Patch 67: the EFFECTIVE baseUrl the failing request carried
    // (after the interceptor ran). Every construction is logged
    // (null sampleKey), like DIO-CTOR — DioException constructions
    // are rare enough, and the REQ line next to the DIO-CTOR line
    // is what the next export is read from.
    // Patch 68: explicit null/Smi guard on x3 before decoding —
    // a null or Smi register must log as such, never be decoded.
    uint64_t x3 = ctx->regs[3];
    std::string req;
    if (x3 == 0) {
        req = "(requestOptions-null)";
    } else if ((x3 & 1) == 0) {
        req = "(requestOptions-not-a-pointer)";
    } else {
        req = decodeRequestOptions(x3, heapBase);
    }
    std::string baseValue = "[MAKO-BASE] REQ " + req;
    emitMakoTrace("Mako.Gate.BASE-REQ", "BY_DESIGN", baseValue, true,
                  "ok", nullptr);
}

static void onDioError(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doDioError(ctx); } catch (...) { /* never escape into Dart */ }
    errno = savedErrno;
}

static void onDioCtor(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doDioCtor(ctx); } catch (...) { /* never escape into Dart */ }
    errno = savedErrno;
}

// ---------------------------------------------------------------------------
// Patch 67: baseUrl measurement. All seven sites are pre-hooks on
// VERIFIED addresses (see the header comment); every field read is
// cid-verified and guarded through the existing helpers (msync +
// mincore residency — Patch 68, see isResidentReadable); any decode
// failure logs the reason and continues; no register or memory is
// ever modified. Tag is [MAKO-BASE], api prefix Mako.Gate.BASE-.
// All lines use a null sampleKey (record every call): onRequest /
// baseUrl() fire once per Api request, and the domain hooks fire at
// most a few times per process — none of them can flood the 500-line
// Mako cap, and sampling at 1/sec could fold away exactly the login
// attempt the export is for. AppInterceptor is added only to
// Api._dio (Api._internal), so onRequest fires only for Api
// requests — never for other Dio clients in the app.
// Timing caveat: the domain hooks (DOMAIN-MGR / DOMAIN / DOMAIN-OK
// / SETBACKUP) may legitimately never fire — the domain is most
// likely set at app startup, before these hooks install (10 s
// delay). Absence of those lines does NOT prove the domain was
// never set; the arbiters are BASE-REQ and BASEURL. Patch 68:
// ONREQ is a marker only (the onRequest decode was removed after
// Diagnostics #44) — it proves the interceptor ran, nothing more.
// Patch 69: seven more entry-only markers inside onRequest (GET-UID
// / GET-MODEL / GET-TZ / GET-TZID / GET-OSVER / GET-HDRS / ENCRYPT)
// find WHERE onRequest stops before baseUrl(); the REQ offsets are
// corrected to baseUrl @0x48 / path @0x5c (P67's 0x47/0x5b were the
// asm immediates). Lazy-init caching: only a FIRST request's GET
// marker sequence is diagnostic.
// ---------------------------------------------------------------------------

// Patch 68: AppInterceptor.onRequest entry (0xeb7ebc) — MARKER
// ONLY, no decode. Diagnostics #44 proved the P67 decode here is
// unsafe as shipped: the hook crashed Mako with SIGSEGV
// (SEGV_ACCERR, fault addr 0x7101931100) ~0.5 s after install,
// inside the decode of the x2 RequestOptions — before it could
// log a single [MAKO-BASE] line. Worker A re-verified the asm and
// the addressing WAS correct (x2 = RequestOptions, cid 3789,
// baseUrl @0x48, path @0x5c — `0xeb8588: bl baseUrl()` with the
// x2-slot object as receiver, `0xeb859c: bl baseUrl=`), so the
// crash is NOT an addressing error — the root cause of the wrong
// pointer at hook time is NOT proven. The decode is therefore
// REMOVED, not repaired: this callback reads NO registers and
// calls NO decode function. Firing alone proves onRequest ran for
// the request; the baseUrl/path it carried is now unanswerable
// from the export (see NOT_DONE.md, Patch 68). The site stays in
// kSites[] so the install count stays 25.
static void doOnRequest(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-ONREQ", "BY_DESIGN",
                  "[MAKO-BASE] ONREQ called", true, "ok", nullptr);
}

// Api.baseUrl() entry (0x9e7b50): a one-line "called" marker —
// proves the interceptor actually invoked baseUrl(). No value to
// decode here; the return value is captured at 0x9e7bc0.
static void doBaseUrlCall(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-BASEURL-CALL", "BY_DESIGN",
                  "[MAKO-BASE] BASEURL-CALL", true, "ok", nullptr);
}

// Api.baseUrl() return site (0x9e7bc0): the `ret` instruction —
// x0 is the interpolated "https://api.<domain>/mako/" String
// (LeaveFrame at 0x9e7bb8-0x9e7bbc, then ret; the stack-overflow
// stub at 0x9e7bc4 jumps back and never returns, so 0x9e7bc0 is
// the single return site). A pre-hook at the ret site reads x0
// just before it returns (ShadowHook has no onLeave; this is the
// equivalent). A `ret` is a single 4-byte instruction like any
// other intercepted site, and the throw-site precedent shows
// mid-function hooks work.
static void doBaseUrlRet(shadowhook_cpu_context_t *ctx) {
    if (ctx == nullptr) return;
    uint64_t heapBase = heapBaseFrom(ctx);
    if (heapBase == 0) return;
    uint64_t x0 = ctx->regs[0];
    std::string value;
    if (x0 == 0) {
        value = "[MAKO-BASE] BASEURL (null)";
    } else if ((x0 & 1) == 0) {
        value = "[MAKO-BASE] BASEURL (not-a-pointer)";
    } else {
        std::string s;
        if (decodeDartString(x0, heapBase, s, 100)) {
            value = "[MAKO-BASE] BASEURL " +
                    (s.empty() ? std::string("(empty)") : s);
        } else {
            value = "[MAKO-BASE] BASEURL (undecoded)";
        }
    }
    emitMakoTrace("Mako.Gate.BASE-BASEURL", "BY_DESIGN", value, true,
                  "ok", nullptr);
}

// DomainNameManager.getBackupDomainName entry (0xa721a4): a
// one-line "called" marker. No value is readable on entry — the
// domain is read inside, at the 0xa721e8 / 0xa72284 sites.
static void doDomainMgr(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-DOMAIN-MGR", "BY_DESIGN",
                  "[MAKO-BASE] DOMAIN-MGR getBackupDomainName called",
                  true, "ok", nullptr);
}

// The domain String at the two print sites (0xa721e8 "Has set
// domainName:" and 0xa72284 "Success getBackupDomainName-->"):
// the static field 0x1d5c was saved in the frame slot [fp,-0x10]
// (stored at 0xa721d0 / 0xa72244, reloaded at 0xa721f4 / 0xa72290)
// — read the tagged pointer from that slot and decode it. Both
// sites fire ONLY when the domain is non-empty (a `cbz` on the
// length at 0xa721d8 / `cbnz` at 0xa7224c skips the print when it
// is empty), so absence of these lines means "never set while
// hooks were installed OR set before install OR empty" — never
// "definitely never set". x29 is FP (ctx->regs[N] is xN — the
// existing code uses regs[15] as SP and regs[28] as heap base).
static std::string decodeDomainSlot(shadowhook_cpu_context_t *ctx,
                                    uint64_t heapBase) {
    if (ctx == nullptr) return "(no-context)";
    uint64_t fp = ctx->regs[29];  // x29 = FP
    if (fp < 0x10) return "(fp-unreadable)";
    uintptr_t slot = (uintptr_t) (fp - 0x10);
    if (!isReadable(slot, sizeof(uint64_t))) return "(slot-unreadable)";
    uint64_t tagged = 0;
    std::memcpy(&tagged, (const void *) slot, sizeof(tagged));
    if (tagged == 0) return "(null)";
    if ((tagged & 1) == 0) return "(not-a-pointer)";
    std::string s;
    if (!decodeDartString(tagged, heapBase, s, 100)) return "(undecoded)";
    return s.empty() ? "(empty)" : s;
}

enum DomainSite {
    kDomainHasSet = 0,
    kDomainSuccess = 1,
};

static void doDomainSite(shadowhook_cpu_context_t *ctx,
                         const char *tag, const char *api) {
    if (ctx == nullptr) return;
    uint64_t heapBase = heapBaseFrom(ctx);
    if (heapBase == 0) return;
    std::string value = std::string("[MAKO-BASE] ") + tag + " " +
                        decodeDomainSlot(ctx, heapBase);
    emitMakoTrace(api, "BY_DESIGN", value, true, "ok", nullptr);
}

// DomainNameManager._setBackupDomainName entry (0xa727dc): x1 is
// the domain String being set (SetupParameters: `dynamic _ /*
// r1 => r2, fp-0x10 */`). Captures every attempted set — even if
// the store is skipped because the static is already non-empty.
static void doSetBackup(shadowhook_cpu_context_t *ctx) {
    if (ctx == nullptr) return;
    uint64_t heapBase = heapBaseFrom(ctx);
    if (heapBase == 0) return;
    uint64_t x1 = ctx->regs[1];
    std::string value;
    if (x1 == 0) {
        value = "[MAKO-BASE] SETBACKUP (null)";
    } else if ((x1 & 1) == 0) {
        value = "[MAKO-BASE] SETBACKUP (not-a-pointer)";
    } else {
        std::string s;
        if (decodeDartString(x1, heapBase, s, 100)) {
            value = "[MAKO-BASE] SETBACKUP " +
                    (s.empty() ? std::string("(empty)") : s);
        } else {
            value = "[MAKO-BASE] SETBACKUP (undecoded)";
        }
    }
    // Patch 165: sampled (1/sec fold). Unsampled, this one
    // marker filled 429 of the 500-line trace cap in
    // diagnostics and blinded later DIO-ERROR /
    // PROCEED-COLLAPSE evidence.
    emitMakoTrace("Mako.Gate.BASE-SETBACKUP", "BY_DESIGN", value, true,
                  "ok", "Mako.Gate.BASE-SETBACKUP");
}

// Patch 69: the steps inside AppInterceptor.onRequest — ENTRY-ONLY
// markers (P68 onRequest precedent). Each callback reads NO
// registers and calls NO decode function; firing alone proves the
// step was entered. Lazy-init caching caveat: on a repeat request
// a getter may be skipped entirely (its field is cached), so an
// absent marker on a 2nd/3rd request proves nothing — only a
// FIRST request's marker sequence is diagnostic. Call order:
// platformUid -> platformModel -> getTimeZone ->
// getTimeZoneIdentifier -> getOsVersion -> apiHeaders -> encrypt
// -> baseUrl.
static void doPlatformUid(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-GET-UID", "BY_DESIGN",
                  "[MAKO-BASE] GET platformUid called", true, "ok",
                  nullptr);
}

static void doPlatformModel(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-GET-MODEL", "BY_DESIGN",
                  "[MAKO-BASE] GET platformModel called", true, "ok",
                  nullptr);
}

static void doGetTimeZone(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-GET-TZ", "BY_DESIGN",
                  "[MAKO-BASE] GET getTimeZone called", true, "ok",
                  nullptr);
}

static void doGetTimeZoneId(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-GET-TZID", "BY_DESIGN",
                  "[MAKO-BASE] GET getTimeZoneIdentifier called", true,
                  "ok", nullptr);
}

static void doGetOsVersion(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-GET-OSVER", "BY_DESIGN",
                  "[MAKO-BASE] GET getOsVersion called", true, "ok",
                  nullptr);
}

static void doApiHeaders(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-GET-HDRS", "BY_DESIGN",
                  "[MAKO-BASE] GET apiHeaders called", true, "ok",
                  nullptr);
}

static void doEncrypt(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-ENCRYPT", "BY_DESIGN",
                  "[MAKO-BASE] ENCRYPT called", true, "ok", nullptr);
}

// Patch 70: platformUid RETURN sites — entry-only markers (same
// P68 onRequest precedent: `(void) ctx;` + one emit, no register
// reads, no decoding). Two separate bodies so the two sites are
// distinguishable in the export: the site address is in the value
// string. Both share the api name Mako.Gate.BASE-UID-RET (the
// BASE-GET-UID name is already taken by the entry hook).
static void doPlatformUidRetCached(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-UID-RET", "BY_DESIGN",
                  "[MAKO-BASE] UID-RET platformUid returned (0x718438)",
                  true, "ok", nullptr);
}

static void doPlatformUidRetMain(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-UID-RET", "BY_DESIGN",
                  "[MAKO-BASE] UID-RET platformUid returned (0x71851c)",
                  true, "ok", nullptr);
}

// Patch 70: onRequest handler.next() call site (0xeb86fc) —
// entry-only marker. Firing proves onRequest REACHED next()
// (fall-through past encrypt 0xeb856c and baseUrl() 0xeb8588),
// i.e. onRequest completed normally.
static void doNext(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-NEXT", "BY_DESIGN",
                  "[MAKO-BASE] NEXT onRequest proceeded", true, "ok",
                  nullptr);
}

// Patch 71: six entry-only markers (same P68/P69/P70 precedent:
// `(void) ctx;` + one emit, no register reads, no decoding).
// CATCH is the suspect catch-and-continue block entry (0xeb86a0);
// UID-AWAIT fires only if the GAID Future returned a value
// (0x718494, right after the AwaitStub at 0x718490); the three
// CALL-SITE markers (0xeb856c / 0xeb8588 / 0xeb859c) fire iff
// execution reaches those `bl` instructions inside onRequest,
// regardless of whether the callee entry hooks work; ADID fires
// iff the GAID fetch (AdvertisingId::id, 0x7196e0) was attempted.
static void doCatch(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-CATCH", "BY_DESIGN",
                  "[MAKO-BASE] CATCH onRequest catch-path entered (0xeb86a0)",
                  true, "ok", nullptr);
}

static void doUidAwaitRet(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-UID-AWAIT", "BY_DESIGN",
                  "[MAKO-BASE] UID-AWAIT platformUid GAID await returned (0x718494)",
                  true, "ok", nullptr);
}

static void doEncryptCall(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-ENCRYPT-CALL", "BY_DESIGN",
                  "[MAKO-BASE] ENCRYPT-CALL encrypt called (0xeb856c)",
                  true, "ok", nullptr);
}

static void doBaseUrlCallSite(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-BASEURL-CALLSITE", "BY_DESIGN",
                  "[MAKO-BASE] BASEURL-CALLSITE baseUrl() called (0xeb8588)",
                  true, "ok", nullptr);
}

static void doBaseUrlSet(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-BASEURL-SET", "BY_DESIGN",
                  "[MAKO-BASE] BASEURL-SET baseUrl=() called (0xeb859c)",
                  true, "ok", nullptr);
}

static void doAdvertisingId(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.BASE-ADID", "BY_DESIGN",
                  "[MAKO-BASE] ADID AdvertisingId::id called (0x7196e0)",
                  true, "ok", nullptr);
}

// Patch 77: ten entry-only startup markers (Patch 78 adds an
// eleventh, GSTOR-OPEN-DONE — same P68/P69/P70/P71
// precedent: `(void) ctx;` + one emit, no register reads, no
// decoding). Each marker ALSO records its own HookHealth row once
// (first fire) — so Hook Health shows which markers fired even if
// a LiveTrace line was folded by the ring. One JNI up-call per
// marker per process; the LiveTrace line carries the address, the
// HookHealth reason repeats it. Sample key is null (record every
// fire — each marker fires at most a few times per process).
static void recordMarkerHealthOnce(std::atomic<bool> &fired,
                                   const char *key, const char *reason) {
    bool expected = false;
    if (!fired.compare_exchange_strong(expected, true)) return;
    recordHookHealth(getTraceEnv(), key, "OK", reason);
}

static std::atomic<bool> s_firedMainEntry{false};
static void doMainEntry(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.MAIN-ENTRY", "BY_DESIGN",
                  "[MAKO-MAIN] MAIN-ENTRY main() entered (0x9e15e0)",
                  true, "ok", nullptr);
    recordMarkerHealthOnce(s_firedMainEntry, "mako.Gate.MAIN-ENTRY",
                           "fired 0x9e15e0");
}

static std::atomic<bool> s_firedMainAfterOrient{false};
static void doMainAfterOrient(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.MAIN-AFTER-ORIENT", "BY_DESIGN",
                  "[MAKO-MAIN] MAIN-AFTER-ORIENT setPreferredOrientations await returned (0x9e1660)",
                  true, "ok", nullptr);
    recordMarkerHealthOnce(s_firedMainAfterOrient, "mako.Gate.MAIN-AFTER-ORIENT",
                           "fired 0x9e1660");
}

static std::atomic<bool> s_firedMainAfterUiMode{false};
static void doMainAfterUiMode(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.MAIN-AFTER-UIMODE", "BY_DESIGN",
                  "[MAKO-MAIN] MAIN-AFTER-UIMODE setEnabledSystemUIMode await returned (0x9e1670)",
                  true, "ok", nullptr);
    recordMarkerHealthOnce(s_firedMainAfterUiMode, "mako.Gate.MAIN-AFTER-UIMODE",
                           "fired 0x9e1670");
}

static std::atomic<bool> s_firedMainAfterCrypto{false};
static void doMainAfterCrypto(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.MAIN-AFTER-CRYPTO", "BY_DESIGN",
                  "[MAKO-MAIN] MAIN-AFTER-CRYPTO CryptoWorker.init await returned (0x9e16d0)",
                  true, "ok", nullptr);
    recordMarkerHealthOnce(s_firedMainAfterCrypto, "mako.Gate.MAIN-AFTER-CRYPTO",
                           "fired 0x9e16d0");
}

static std::atomic<bool> s_firedMainAfterMkStore{false};
static void doMainAfterMkStore(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.MAIN-AFTER-MKSTORE", "BY_DESIGN",
                  "[MAKO-MAIN] MAIN-AFTER-MKSTORE MkStore.init await returned (0x9e1704)",
                  true, "ok", nullptr);
    recordMarkerHealthOnce(s_firedMainAfterMkStore, "mako.Gate.MAIN-AFTER-MKSTORE",
                           "fired 0x9e1704");
}

static std::atomic<bool> s_firedMainRunApp{false};
static void doMainRunApp(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.MAIN-RUNAPP", "BY_DESIGN",
                  "[MAKO-MAIN] MAIN-RUNAPP runApp() called (0x9e1780)",
                  true, "ok", nullptr);
    recordMarkerHealthOnce(s_firedMainRunApp, "mako.Gate.MAIN-RUNAPP",
                           "fired 0x9e1780");
}

static std::atomic<bool> s_firedSplashBuild{false};
static void doSplashBuild(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.SPLASH-BUILD", "BY_DESIGN",
                  "[MAKO-SPLASH] SPLASH-BUILD _SplashScreenState.build entered (0xb64150)",
                  true, "ok", nullptr);
    recordMarkerHealthOnce(s_firedSplashBuild, "mako.Gate.SPLASH-BUILD",
                           "fired 0xb64150");
}

static std::atomic<bool> s_firedGstorDirOk{false};
static void doGstorDirOk(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.GSTOR-DIR-OK", "BY_DESIGN",
                  "[MAKO-GSTOR] GSTOR-DIR-OK _getImplicitDir await returned (0x6a45cc)",
                  true, "ok", nullptr);
    recordMarkerHealthOnce(s_firedGstorDirOk, "mako.Gate.GSTOR-DIR-OK",
                           "fired 0x6a45cc");
}

static std::atomic<bool> s_firedGstorCreatePath{false};
static void doGstorCreatePath(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.GSTOR-CREATE-PATH", "BY_DESIGN",
                  "[MAKO-GSTOR] GSTOR-CREATE-PATH _getFile existsSync FALSE, createSync(recursive:true) path (0x6a4558)",
                  true, "ok", nullptr);
    recordMarkerHealthOnce(s_firedGstorCreatePath, "mako.Gate.GSTOR-CREATE-PATH",
                           "fired 0x6a4558");
}

static std::atomic<bool> s_firedGstorCreateRet{false};
static void doGstorCreateRet(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.GSTOR-CREATE-RET", "BY_DESIGN",
                  "[MAKO-GSTOR] GSTOR-CREATE-RET _getFile returned (0x6a4578) — on a fresh install fires iff createSync returned",
                  true, "ok", nullptr);
    recordMarkerHealthOnce(s_firedGstorCreateRet, "mako.Gate.GSTOR-CREATE-RET",
                           "fired 0x6a4578");
}

// Patch 78: discriminator (b) — _getRandomFile File.open await
// returned (see the address comment block above). Same pattern as
// the other markers: (void) ctx + one emit, no register reads.
static std::atomic<bool> s_firedGstorOpenDone{false};
static void doGstorOpenDone(shadowhook_cpu_context_t *ctx) {
    (void) ctx;
    emitMakoTrace("Mako.Gate.GSTOR-OPEN-DONE", "BY_DESIGN",
                  "[MAKO-GSTOR] GSTOR-OPEN-DONE _getRandomFile File.open await returned, field_13 stored (0x6a5658)",
                  true, "ok", nullptr);
    recordMarkerHealthOnce(s_firedGstorOpenDone, "mako.Gate.GSTOR-OPEN-DONE",
                           "fired 0x6a5658");
}

static void onOnRequest(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doOnRequest(ctx); } catch (...) { /* never escape into Dart */ }
    errno = savedErrno;
}

static void onBaseUrlCall(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doBaseUrlCall(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onBaseUrlRet(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doBaseUrlRet(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onDomainMgr(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doDomainMgr(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onDomainSite(shadowhook_cpu_context_t *ctx, void *data) {
    int savedErrno = errno;
    try {
        switch ((uintptr_t) data) {
            case kDomainHasSet:
                doDomainSite(ctx, "DOMAIN", "Mako.Gate.BASE-DOMAIN");
                break;
            case kDomainSuccess:
                doDomainSite(ctx, "DOMAIN-OK", "Mako.Gate.BASE-DOMAIN-OK");
                break;
            default:
                break;
        }
    } catch (...) { /* never escape into Dart */ }
    errno = savedErrno;
}

static void onSetBackup(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doSetBackup(ctx); } catch (...) { /* never escape into Dart */ }
    errno = savedErrno;
}

static void onPlatformUid(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doPlatformUid(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onPlatformModel(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doPlatformModel(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onGetTimeZone(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doGetTimeZone(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onGetTimeZoneId(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doGetTimeZoneId(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onGetOsVersion(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doGetOsVersion(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onApiHeaders(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doApiHeaders(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onEncrypt(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doEncrypt(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onPlatformUidRetCached(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doPlatformUidRetCached(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onPlatformUidRetMain(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doPlatformUidRetMain(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onNext(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doNext(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onCatch(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doCatch(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onUidAwaitRet(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doUidAwaitRet(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onEncryptCall(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doEncryptCall(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onBaseUrlCallSite(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doBaseUrlCallSite(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onBaseUrlSet(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doBaseUrlSet(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onAdvertisingId(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doAdvertisingId(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

// Patch 77: wrappers for the startup markers (same pattern as
// the P69/P70/P71 wrappers above: save errno, try/catch, restore).
static void onMainEntry(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doMainEntry(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onMainAfterOrient(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doMainAfterOrient(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onMainAfterUiMode(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doMainAfterUiMode(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onMainAfterCrypto(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doMainAfterCrypto(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onMainAfterMkStore(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doMainAfterMkStore(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onMainRunApp(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doMainRunApp(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onSplashBuild(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doSplashBuild(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onGstorDirOk(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doGstorDirOk(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onGstorCreatePath(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doGstorCreatePath(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onGstorCreateRet(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doGstorCreateRet(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

static void onGstorOpenDone(shadowhook_cpu_context_t *ctx, void *data) {
    (void) data;
    int savedErrno = errno;
    try { doGstorOpenDone(ctx); } catch (...) { /* never escape */ }
    errno = savedErrno;
}

// ---------------------------------------------------------------------------
// Patch 61: libapp.so build verification. A Mako update changes the
// offsets, so hooking an unverified build could crash the clone —
// verify BEFORE any intercept is installed.
//   1. Parse .note.gnu.build-id from the ELF at the loaded path and
//      compare its hex to the known BuildID.
//   2. If the file cannot be read as an ELF (or has no build-id note),
//      fall back to searching the file for the ASCII snapshot hash —
//      it is in .rodata. This also covers the extractNativeLibs=false
//      case, where the loaded path may be the APK itself (base.apk)
//      rather than an extracted .so: the hash is still findable in it.
// Returns 1 (build-id), 2 (snapshot hash), 0 (neither), -1 (unreadable).
// ---------------------------------------------------------------------------

static bool hexEncodeLower(const uint8_t *bytes, size_t n,
                           std::string &out) {
    static const char kHex[] = "0123456789abcdef";
    out.clear();
    out.reserve(n * 2);
    for (size_t i = 0; i < n; ++i) {
        out.push_back(kHex[(bytes[i] >> 4) & 0xF]);
        out.push_back(kHex[bytes[i] & 0xF]);
    }
    return true;
}

static bool elfBuildIdMatches(int fd, const char *wantHex) {
    if (lseek(fd, 0, SEEK_SET) < 0) return false;
    Elf64_Ehdr ehdr{};
    if (::read(fd, &ehdr, sizeof(ehdr)) != (ssize_t) sizeof(ehdr)) {
        return false;
    }
    if (std::memcmp(ehdr.e_ident, ELFMAG, SELFMAG) != 0) return false;
    if (ehdr.e_ident[EI_CLASS] != ELFCLASS64) return false;
    if (ehdr.e_phnum == 0 || ehdr.e_phnum > 128) return false;
    if (lseek(fd, (off_t) ehdr.e_phoff, SEEK_SET) < 0) return false;
    std::string phdrs(sizeof(Elf64_Phdr) * ehdr.e_phnum, '\0');
    if (::read(fd, &phdrs[0], phdrs.size()) != (ssize_t) phdrs.size()) {
        return false;
    }
    for (uint16_t i = 0; i < ehdr.e_phnum; ++i) {
        Elf64_Phdr ph{};
        std::memcpy(&ph, phdrs.data() + (size_t) i * sizeof(ph),
                    sizeof(ph));
        if (ph.p_type != PT_NOTE) continue;
        if (ph.p_filesz == 0 || ph.p_filesz > 1024 * 1024) continue;
        if (lseek(fd, (off_t) ph.p_offset, SEEK_SET) < 0) continue;
        std::string notes((size_t) ph.p_filesz, '\0');
        if (::read(fd, &notes[0], notes.size()) != (ssize_t) notes.size()) {
            continue;
        }
        // Walk notes: namesz / descsz / type (u32, little-endian —
        // arm64 is LE), name (4-aligned), desc (4-aligned).
        size_t off = 0;
        while (off + 12 <= notes.size()) {
            uint32_t namesz = 0, descsz = 0, type = 0;
            std::memcpy(&namesz, notes.data() + off, 4);
            std::memcpy(&descsz, notes.data() + off + 4, 4);
            std::memcpy(&type, notes.data() + off + 8, 4);
            size_t nameOff = off + 12;
            // Patch 97 (F5): compute the aligned sizes in size_t —
            // namesz/descsz are u32, so (namesz + 3) & ~3u in u32
            // arithmetic could wrap before the bounds check below.
            size_t nameAligned = ((size_t) namesz + 3) & ~(size_t) 3;
            size_t descOff = nameOff + nameAligned;
            if (descOff + (size_t) descsz > notes.size()) break;
            // NT_GNU_BUILD_ID (3), name "GNU". The nameOff + 3 check
            // guarantees the memcmp below stays inside notes.
            if (type == NT_GNU_BUILD_ID && namesz >= 4 &&
                nameOff + 3 <= notes.size() &&
                std::memcmp(notes.data() + nameOff, "GNU", 3) == 0) {
                std::string hex;
                hexEncodeLower((const uint8_t *) notes.data() + descOff,
                               descsz, hex);
                return hex == wantHex;
            }
            size_t next = descOff + (((size_t) descsz + 3) & ~(size_t) 3);
            if (next <= off) break;
            off = next;
        }
    }
    return false;
}

static bool fileContainsString(int fd, const char *needle) {
    if (fd < 0 || needle == nullptr) return false;
    size_t nlen = std::strlen(needle);
    if (nlen == 0) return false;
    if (lseek(fd, 0, SEEK_SET) < 0) return false;
    std::string window;
    // Patch 97 (F1 — root cause of the Diagnostics #12 SIGSEGV): the
    // old `char chunk[1024 * 1024]` was a 1 MiB STACK array on the
    // MakoGate watcher thread, whose default stack is ~1 MiB — the
    // array alone exhausted the stack (SEGV_ACCERR, fault addr =
    // sp+0x58 in both tombstones). Heap-allocate a 64 KiB chunk
    // instead; plenty for a hash scan. The window/overlap logic is
    // unchanged.
    std::unique_ptr<char[]> chunk(new char[64 * 1024]);
    for (;;) {
        ssize_t r = ::read(fd, chunk.get(), 64 * 1024);
        if (r < 0) return false;
        if (r == 0) return false;
        window.append(chunk.get(), (size_t) r);
        if (window.find(needle) != std::string::npos) return true;
        // Keep only the overlap so a match split across chunks is seen.
        if (window.size() > nlen - 1) {
            window.erase(0, window.size() - (nlen - 1));
        }
    }
}

static int verifyLibappBuild(const char *path) {
    int fd = ::open(path, O_RDONLY);
    if (fd < 0) {
        // Patch 96: split-APK path. When Mako is installed as split
        // APKs (base + config.arm64_v8a) with extractNativeLibs=false,
        // the loader maps libapp.so from inside the config APK, so
        // dli_fname is
        //   ".../split_config.arm64_v8a.apk!/lib/arm64-v8a/libapp.so"
        // That is not a real file path, so open() fails and the build
        // check used to fail every time (mylog #2, 20:03:18.171:
        // "build check failed for ...split_config.arm64_v8a.apk!
        // /lib/arm64-v8a/libapp.so, not hooking") — MakoGate never
        // installed, so Diagnostics saw 0 ONREQ and the login-gate
        // hooks were blind. The .so must be stored uncompressed in
        // the APK (the loader can only mmap it that way), so the
        // snapshot hash is literally in the APK bytes — scan the
        // container file (the part before "!/") for it. The ELF
        // build-id check is meaningless on a ZIP container, so only
        // the hash scan runs here; a hit still means "verified (2)".
        const char *bang = std::strstr(path, "!/");
        if (bang == nullptr) return -1;
        std::string container(path, (size_t) (bang - path));
        fd = ::open(container.c_str(), O_RDONLY);
        if (fd < 0) return -1;
        int result = fileContainsString(fd, kSnapshotHash) ? 2 : 0;
        ::close(fd);
        return result;
    }
    if (elfBuildIdMatches(fd, kLibappBuildIdHex)) {
        ::close(fd);
        return 1;
    }
    if (fileContainsString(fd, kSnapshotHash)) {
        ::close(fd);
        return 2;
    }
    ::close(fd);
    return 0;
}

// ---------------------------------------------------------------------------
// Patch 61: hook installation (runs on the watcher thread, after the
// build check passed).
// ---------------------------------------------------------------------------

struct SiteDef {
    uintptr_t offset;
    shadowhook_interceptor_t pre;
    void *data;
    const char *name;
};

// Patch 77: the startup markers install IMMEDIATELY after
// libapp verification — main() runs ~0.6 s after verification, so
// the 10 s P66 delay would make every one of them dead code. Same
// shadowhook-init preamble as installHooks below (duplicated, not
// shared: a failure here is attributed to mako.Gate.startup, a
// failure there to mako.Gate.hooks), same intercept-not-replace
// semantics, same entry-only marker callbacks. Runs on the watcher
// thread; the Dart thread is never blocked by this.
static void installStartupMarkers(uintptr_t base) {
    int initErrno = shadowhook_get_init_errno();
    if (initErrno != SHADOWHOOK_ERRNO_OK) {
        if (initErrno == SHADOWHOOK_ERRNO_UNINIT) {
            shadowhook_init(SHADOWHOOK_MODE_SHARED, false);
            initErrno = shadowhook_get_init_errno();
        }
        if (initErrno != SHADOWHOOK_ERRNO_OK) {
            char buf[96];
            std::snprintf(buf, sizeof(buf),
                          "shadowhook init failed, init_errno=%d", initErrno);
            emitMakoTrace("Mako.Gate.install", "BY_DESIGN",
                          "[MAKO-GATE] startup markers not installed: shadowhook not initialised",
                          false, buf, nullptr);
            recordHookHealth(getTraceEnv(), "mako.Gate.startup", "FAILED", buf);
            return;
        }
    }

    static const SiteDef kStartupSites[] = {
        {kMainEntry, &onMainEntry, nullptr, "MAIN-ENTRY"},
        {kMainAfterOrient, &onMainAfterOrient, nullptr, "MAIN-AFTER-ORIENT"},
        {kMainAfterUiMode, &onMainAfterUiMode, nullptr, "MAIN-AFTER-UIMODE"},
        {kMainAfterCrypto, &onMainAfterCrypto, nullptr, "MAIN-AFTER-CRYPTO"},
        {kMainAfterMkStore, &onMainAfterMkStore, nullptr, "MAIN-AFTER-MKSTORE"},
        {kMainRunApp, &onMainRunApp, nullptr, "MAIN-RUNAPP"},
        {kSplashBuildEntry, &onSplashBuild, nullptr, "SPLASH-BUILD"},
        {kGstorDirOk, &onGstorDirOk, nullptr, "GSTOR-DIR-OK"},
        {kGstorCreatePath, &onGstorCreatePath, nullptr, "GSTOR-CREATE-PATH"},
        {kGstorCreateRet, &onGstorCreateRet, nullptr, "GSTOR-CREATE-RET"},
        {kGstorOpenDone, &onGstorOpenDone, nullptr, "GSTOR-OPEN-DONE"},
    };
    int okCount = 0;
    std::string failed;
    for (size_t i = 0; i < sizeof(kStartupSites) / sizeof(kStartupSites[0]); ++i) {
        void *stub = shadowhook_intercept_instr_addr(
            (void *) (base + kStartupSites[i].offset), kStartupSites[i].pre,
            kStartupSites[i].data, SHADOWHOOK_INTERCEPT_DEFAULT);
        if (stub != nullptr) {
            ++okCount;
        } else {
            if (!failed.empty()) failed += ",";
            failed += kStartupSites[i].name;
        }
    }
    if (okCount == 11) {
        emitMakoTrace("Mako.Gate.install", "BY_DESIGN",
                      "[MAKO-GATE] 11/11 startup markers installed",
                      true, "ok", nullptr);
        recordHookHealth(getTraceEnv(), "mako.Gate.startup", "OK",
                         "11/11 startup markers installed");
        ALOGD("MakoGateHook: 11/11 startup markers installed");
    } else {
        std::string reason = "failed: " + failed;
        emitMakoTrace("Mako.Gate.install", "BY_DESIGN",
                      "[MAKO-GATE] startup markers partial " +
                      std::to_string(okCount) + "/11 failed: " + failed,
                      false, reason.c_str(), nullptr);
        recordHookHealth(getTraceEnv(), "mako.Gate.startup", "FAILED",
                         reason.c_str());
        ALOGD("MakoGateHook: %d/11 startup markers installed, failed: %s",
              okCount, failed.c_str());
    }
}

static void installHooks(uintptr_t base) {
    // ShadowHook must already be initialised: NativePropertyHook::install()
    // calls shadowhook_init(SHADOWHOOK_MODE_SHARED, false) during
    // enableIO, which runs before this JNI call. Only initialise here
    // if it never ran (UNINIT). Any other errno is sticky (a retry
    // returns the same code) — including the Diagnostics #21
    // INIT_LINKER failure — so do not retry; fail without hooking.
    int initErrno = shadowhook_get_init_errno();
    if (initErrno != SHADOWHOOK_ERRNO_OK) {
        if (initErrno == SHADOWHOOK_ERRNO_UNINIT) {
            shadowhook_init(SHADOWHOOK_MODE_SHARED, false);
            initErrno = shadowhook_get_init_errno();
        }
        if (initErrno != SHADOWHOOK_ERRNO_OK) {
            char buf[96];
            std::snprintf(buf, sizeof(buf),
                          "shadowhook init failed, init_errno=%d", initErrno);
            emitMakoTrace("Mako.Gate.install", "BY_DESIGN",
                          "[MAKO-GATE] shadowhook not initialised, not hooking",
                          false, buf, nullptr);
            recordHookHealth(getTraceEnv(), "mako.Gate.hooks", "FAILED", buf);
            return;
        }
    }

    static const SiteDef kSites[] = {
        {kProceedEntry, &onProceedEntry, nullptr, "proceed"},
        {kHandleResponseEntry, &onHandleResponseEntry, nullptr, "handleResponse"},
        {kProceedCollapse, &onThrowSite,
         (void *) (uintptr_t) kSiteProceedCollapse, "PROCEED-COLLAPSE"},
        {kGate1, &onThrowSite,
         (void *) (uintptr_t) kSiteGate1, "GATE-1"},
        {kBusinessStatus, &onThrowSite,
         (void *) (uintptr_t) kSiteBusinessStatus, "BUSINESS-STATUS"},
        {kCatchAll, &onThrowSite,
         (void *) (uintptr_t) kSiteCatchAll, "CATCH-ALL"},
        // Patch 64: the original exception (catch-handler entry) and
        // the DioException constructor (underlying error).
        {kDioErrorEntry, &onDioError, nullptr, "DIO-ERROR"},
        {kDioExceptionCtor, &onDioCtor, nullptr, "DIO-CTOR"},
        // Patch 67: WHY the Api Dio baseUrl is empty (measurement
        // only — the BASE-REQ line rides on the DIO-CTOR hook above,
        // no extra site). 8 gate hooks + 7 base hooks + 7 gate
        // hooks (P69) + 3 (P70) + 6 (P71) = 31. Patch 77: this table
        // is the DELAYED group only — the 11 startup markers live
        // in kStartupSites[] below and install immediately after
        // libapp verification (see the Patch 77 comment at the
        // kMainEntry constants), so the 31/31 line below is still
        // the delayed group's count, not 41.
        {kOnRequestEntry, &onOnRequest, nullptr, "ONREQ"},
        {kBaseUrlEntry, &onBaseUrlCall, nullptr, "BASEURL-CALL"},
        {kBaseUrlRet, &onBaseUrlRet, nullptr, "BASEURL-RET"},
        {kDomainMgrEntry, &onDomainMgr, nullptr, "DOMAIN-MGR"},
        {kDomainHasSetSite, &onDomainSite,
         (void *) (uintptr_t) kDomainHasSet, "DOMAIN"},
        {kDomainSuccessSite, &onDomainSite,
         (void *) (uintptr_t) kDomainSuccess, "DOMAIN-OK"},
        {kSetBackupEntry, &onSetBackup, nullptr, "SETBACKUP"},
        // Patch 69: the steps inside onRequest — entry-only markers
        // (call order: platformUid -> platformModel -> getTimeZone
        // -> getTimeZoneIdentifier -> getOsVersion -> apiHeaders
        // -> encrypt -> baseUrl). Lazy-init caching: on a repeat
        // request a getter may be skipped (field cached) — only a
        // FIRST request's marker sequence is diagnostic.
        {kPlatformUidEntry, &onPlatformUid, nullptr, "GET-UID"},
        {kPlatformModelEntry, &onPlatformModel, nullptr, "GET-MODEL"},
        {kGetTimeZoneEntry, &onGetTimeZone, nullptr, "GET-TZ"},
        {kGetTimeZoneIdEntry, &onGetTimeZoneId, nullptr, "GET-TZID"},
        {kGetOsVersionEntry, &onGetOsVersion, nullptr, "GET-OSVER"},
        {kApiHeadersEntry, &onApiHeaders, nullptr, "GET-HDRS"},
        {kEncryptEntry, &onEncrypt, nullptr, "ENCRYPT"},
        // Patch 70: platformUid RETURN sites + onRequest
        // handler.next() call site. UID-RET fires only if
        // platformUid RETURNED; NEXT fires only if onRequest
        // completed normally through next().
        {kPlatformUidRetCached, &onPlatformUidRetCached, nullptr, "UID-RET-CACHED"},
        {kPlatformUidRetMain, &onPlatformUidRetMain, nullptr, "UID-RET-MAIN"},
        {kNextSite, &onNext, nullptr, "NEXT"},
        // Patch 71: catch-block entry + GAID-await return + three
        // onRequest call sites + AdvertisingId::id entry. CATCH
        // fires only if the handler path runs; UID-AWAIT fires
        // only if the GAID Future returned a value; the call-site
        // markers fire iff execution reaches those `bl`
        // instructions, regardless of the callee entry hooks.
        {kCatchSite, &onCatch, nullptr, "CATCH"},
        {kUidAwaitRet, &onUidAwaitRet, nullptr, "UID-AWAIT"},
        {kEncryptCallSite, &onEncryptCall, nullptr, "ENCRYPT-CALL"},
        {kBaseUrlCallSite, &onBaseUrlCallSite, nullptr, "BASEURL-CALLSITE"},
        {kBaseUrlSetSite, &onBaseUrlSet, nullptr, "BASEURL-SET"},
        {kAdvertisingIdEntry, &onAdvertisingId, nullptr, "ADID"},
    };
    int okCount = 0;
    std::string failed;
    for (size_t i = 0; i < sizeof(kSites) / sizeof(kSites[0]); ++i) {
        // Intercept, NOT replace: the pre-callback runs, then the
        // original instruction executes. Non-null stub = success.
        void *stub = shadowhook_intercept_instr_addr(
            (void *) (base + kSites[i].offset), kSites[i].pre,
            kSites[i].data, SHADOWHOOK_INTERCEPT_DEFAULT);
        if (stub != nullptr) {
            ++okCount;
        } else {
            if (!failed.empty()) failed += ",";
            failed += kSites[i].name;
        }
    }
    if (okCount == 31) {
        emitMakoTrace("Mako.Gate.install", "BY_DESIGN",
                      "[MAKO-GATE] 31/31 hooks installed",
                      true, "ok", nullptr);
        recordHookHealth(getTraceEnv(), "mako.Gate.hooks", "OK",
                         "31/31 intercepts installed");
        ALOGD("MakoGateHook: 31/31 intercepts installed");
    } else {
        std::string reason = "failed: " + failed;
        emitMakoTrace("Mako.Gate.install", "BY_DESIGN",
                      "[MAKO-GATE] hooks partial " +
                      std::to_string(okCount) + "/31 failed: " + failed,
                      false, reason.c_str(), nullptr);
        recordHookHealth(getTraceEnv(), "mako.Gate.hooks", "FAILED",
                         reason.c_str());
        ALOGD("MakoGateHook: %d/31 intercepts installed, failed: %s",
              okCount, failed.c_str());
    }
}

// Watcher thread: polls for libapp.so (Mako loads it lazily via the
// Flutter engine, after CloneLab's own init), verifies the build,
// installs the 10 Patch 77 startup markers IMMEDIATELY (main() runs
// ~0.6 s after verification — the 10 s delay below would make them
// dead code), waits kInstallDelayMs (Patch 66: past Dart-isolate
// startup — installing the instant libapp.so appears intermittently
// hangs Mako on the splash screen, P63 regression), then installs
// the 31 delayed intercepts. Exits after the 10-minute timeout with
// a log line if libapp.so never appeared (e.g. Mako is not installed
// in this virtual user — the common case, not an error).
static void watcherMain() {
    // Patch 97 (F3 — fail-safe): the whole watcher body runs inside
    // try/catch. ANY exception here must mean "skip hooking + log",
    // NEVER a process death. Every existing early-return path is
    // unchanged — a return inside the try just exits the function.
    try {
    // Patch 63: the watcher polls with xdl_open, not dlopen(RTLD_NOLOAD).
    // Diagnostics #39 proved dlopen can never match: libapp.so has no
    // DT_SONAME (readelf -d shows 6 dynamic entries, no SONAME) and the
    // Flutter engine loads it by full path, so bionic's bare-name lookup
    // never finds it. xdl_find (xdl.c: xdl_find_iterate_cb) suffix-matches
    // the requested name against each loaded object's dlpi_name
    // (xdl_util_ends_with), so "libapp.so" matches
    // ".../lib/arm64/libapp.so". XDL_DEFAULT = 0x00 means find-only
    // (no force-load). The handle from the successful poll is reused
    // for xdl_info below — no second open.
    void *xdlHandle = nullptr;
    for (int i = 0; i < kWatcherTries; ++i) {
        xdlHandle = xdl_open("libapp.so", XDL_DEFAULT);
        if (xdlHandle != nullptr) break;
        std::this_thread::sleep_for(
            std::chrono::milliseconds(kWatcherPollMs));
    }
    if (xdlHandle == nullptr) {
        emitMakoTrace("Mako.Gate.install", "BY_DESIGN",
                      "[MAKO-GATE] libapp.so not found after 10 min, "
                      "watcher exiting",
                      false, "timeout", nullptr);
        recordHookHealth(getTraceEnv(), "mako.Gate.libapp", "FAILED",
                         "libapp.so not found after 10 min");
        return;
    }
    // Patch 62: bionic has no dlinfo(RTLD_DI_LINKMAP) (glibc-only —
    // the P61 extract-triggered build failed on exactly this line),
    // so the load base + pathname come from the vendored xdl
    // (ShadowHook's dependency, already compiled into the build).
    // xdl_info(XDL_DI_DLINFO) fills dli_fbase (== link_map l_addr)
    // and dli_fname (== link_map l_name). The handle is the one from
    // the poll above (Patch 63) — it is already open, so xdl_info
    // is called on it directly.
    xdl_info_t info;
    if (xdl_info(xdlHandle, XDL_DI_DLINFO, &info) != 0) {
        xdl_close(xdlHandle);
        emitMakoTrace("Mako.Gate.install", "BY_DESIGN",
                      "[MAKO-GATE] libapp.so dlinfo failed, not hooking",
                      false, "dlinfo failed", nullptr);
        recordHookHealth(getTraceEnv(), "mako.Gate.libapp", "FAILED",
                         "dlinfo failed");
        return;
    }
    // Patch 97 (F4 — use-after-free): info.dli_fname points into the
    // handle's storage, so it must be copied BEFORE xdl_close — the
    // old code read it after closing the handle. dli_fbase is a plain
    // copied value and is safe as-is.
    std::string pathStr = info.dli_fname ? info.dli_fname : "";
    uintptr_t base = (uintptr_t) info.dli_fbase;
    xdl_close(xdlHandle);
    if (base == 0 || pathStr.empty()) {
        emitMakoTrace("Mako.Gate.install", "BY_DESIGN",
                      "[MAKO-GATE] libapp.so has no base/path, not hooking",
                      false, "no base/path", nullptr);
        recordHookHealth(getTraceEnv(), "mako.Gate.libapp", "FAILED",
                         "no base/path");
        return;
    }
    int verified = verifyLibappBuild(pathStr.c_str());
    if (verified <= 0) {
        emitMakoTrace("Mako.Gate.install", "BY_DESIGN",
                      "[MAKO-GATE] libapp.so build mismatch, not hooking",
                      false, "build mismatch", nullptr);
        recordHookHealth(getTraceEnv(), "mako.Gate.libapp", "FAILED",
                         "build mismatch");
        ALOGD("MakoGateHook: build check failed for %s, not hooking",
              pathStr.c_str());
        return;
    }
    emitMakoTrace("Mako.Gate.install", "BY_DESIGN",
                  std::string("[MAKO-GATE] libapp.so build verified (") +
                  (verified == 1 ? "build-id" : "snapshot-hash") + ")",
                  true, "ok", nullptr);
    recordHookHealth(getTraceEnv(), "mako.Gate.libapp", "OK",
                     verified == 1 ? "build-id verified"
                                   : "snapshot-hash verified");
    ALOGD("MakoGateHook: libapp.so build verified (%s), base=%p",
          verified == 1 ? "build-id" : "snapshot-hash", (void *) base);
    // Patch 77: install the 11 startup markers NOW, before the 10 s
    // delay below. main() runs ~0.6 s after this verification line;
    // waiting would install the markers after main() finished, so
    // none of them could ever fire. The 31 delayed hooks still wait
    // the full 10 s (P66) — only the startup markers are early.
    installStartupMarkers(base);
    // Patch 66: do NOT install the intercepts yet. libapp.so has
    // just appeared, which is while the Flutter engine is starting
    // the Dart isolate — installing here intermittently hangs Mako
    // on the splash screen (P63 regression, user-bisected: P62
    // opens, P63/P64 hang). Wait kInstallDelayMs so the app is
    // past startup; only the watcher thread sleeps, the app threads
    // are never blocked by this. The wait is logged so the export
    // shows it; the existing "31/31 hooks installed" line (from
    // installHooks) records when the delayed install actually
    // happened — the gap between the two lines IS the delay. (Patch
    // 77: the "11/11 startup markers installed" line is BEFORE this
    // wait — it records the early install, not the delayed one.)
    // A login tap inside the delay is not captured (see the
    // kInstallDelayMs comment) — the user taps login again after
    // the splash clears.
    emitMakoTrace("Mako.Gate.install", "BY_DESIGN",
                  "[MAKO-GATE] libapp.so verified, waiting " +
                  std::to_string(kInstallDelayMs / 1000) +
                  "s before installing hooks (Patch 66 startup-delay)",
                  true, "ok", nullptr);
    ALOGD("MakoGateHook: waiting %d ms before installing hooks",
          kInstallDelayMs);
    std::this_thread::sleep_for(
        std::chrono::milliseconds(kInstallDelayMs));
    installHooks(base);
    } catch (...) {
        // Patch 97 (F3): the watcher must never kill the process.
        // Log + record FAILED so Diagnostics shows what happened.
        ALOGD("MakoGateHook: watcherMain threw, not hooking");
        emitMakoTrace("Mako.Gate.install", "BY_DESIGN",
                      "[MAKO-GATE] watcher threw, not hooking",
                      false, "exception", nullptr);
        recordHookHealth(getTraceEnv(), "mako.Gate.libapp", "FAILED",
                         "watcher threw, not hooking");
        return;
    }
}

static std::atomic<bool> s_watcherStarted{false};

// Patch 97 (F2): pthread entry for the watcher thread. pthread_create
// needs a `void *(*)(void *)` function; watcherMain takes no argument.
static void *watcherThreadEntry(void *arg) {
    (void) arg;
    watcherMain();
    return nullptr;
}

// Patch 95 (Phase 2 F3c): is this the MAIN guest process?
// Reads /proc/self/cmdline and compares its first NUL-terminated field
// (argv[0]) with kMakoPackage. argv[0] is the guest process name here:
// VirtualRuntime.setupRuntime() calls Process.setArgV0(processName) in
// BActivityThread.handleBindApplication BEFORE the MakoGate install call
// (line ~517 vs ~592), so the main process reads "com.matchu.machat"
// and a secondary process reads "com.matchu.machat:<suffix>". The
// std::string(const char*) constructor stops at the first NUL, so
// trailing bytes after argv[0] can never affect the comparison.
// Unreadable cmdline (open/read failure) fails OPEN: returns true so a
// read error never blocks the main process (old behaviour preserved).
// On false, outName (if given) holds the actual process name for the
// SKIPPED HookHealth reason.
static bool isMainGuestProcess(std::string *outName) {
    int fd = ::open("/proc/self/cmdline", O_RDONLY);
    if (fd < 0) return true;
    char buf[256];
    ssize_t n = ::read(fd, buf, sizeof(buf) - 1);
    ::close(fd);
    if (n <= 0) return true;
    buf[n] = '\0';
    std::string name(buf);
    if (outName != nullptr) *outName = name;
    return name == kMakoPackage;
}

void MakoGateHook::install(JNIEnv *env) {
    // Patch 97 (F3 — fail-safe): the whole install path runs inside
    // try/catch. Any exception means "skip hooking + log", never a
    // process death. Every existing early-return path is unchanged.
    try {
    // Patch 95 (Phase 2 F3c): main guest process only — a secondary Mako
    // process must not start its own watcher (duplicate libapp.so
    // polling + a second set of intercepts). Checked BEFORE
    // s_watcherStarted so a skipped process leaves no state behind.
    std::string procName;
    if (!isMainGuestProcess(&procName)) {
        if (env != nullptr) {
            std::string reason = "not main process (" + procName +
                                 ") — Mako-gate watcher is main-process-only";
            recordHookHealth(env, "mako.Gate.libapp", "SKIPPED",
                             reason.c_str());
        }
        return;
    }
    if (env != nullptr) initTrace(env);
    bool expected = false;
    if (!s_watcherStarted.compare_exchange_strong(expected, true)) {
        return;  // already started — one watcher per process
    }
    try {
        // Patch 97 (F2 — defence in depth): give the watcher thread an
        // explicit 4 MiB stack via pthread_create. std::thread's
        // default stack is ~1 MiB, and that is exactly what the old
        // 1 MiB stack array in fileContainsString exhausted
        // (Diagnostics #12 SIGSEGV). If pthread_create fails for any
        // reason, fall back to std::thread — spawning must never fail
        // the install. (No thread primitive exists elsewhere in this
        // codebase outside third_party; the pthread header is used
        // here and only here.)
        pthread_t watcherThread;
        pthread_attr_t attr;
        bool spawned = false;
        if (pthread_attr_init(&attr) == 0) {
            if (pthread_attr_setstacksize(&attr, 4 * 1024 * 1024) == 0) {
                spawned = pthread_create(&watcherThread, &attr,
                                         watcherThreadEntry,
                                         nullptr) == 0;
            }
            pthread_attr_destroy(&attr);
        }
        if (!spawned) {
            std::thread(watcherMain).detach();
        }
    } catch (...) {
        s_watcherStarted.store(false);
        if (env != nullptr) {
            recordHookHealth(env, "mako.Gate.libapp", "FAILED",
                             "watcher thread spawn failed");
        }
    }
    } catch (...) {
        s_watcherStarted.store(false);
        ALOGD("MakoGateHook: install threw, not hooking");
        if (env != nullptr) {
            recordHookHealth(env, "mako.Gate.libapp", "FAILED",
                             "install threw, not hooking");
        }
    }
}

#else  // !defined(__aarch64__)

// Non-arm64 (e.g. the armeabi-v7a build): the Dart AOT register layout
// and the ShadowHook intercept path in this file are arm64-only.
// Log SKIPPED and return — a hook must never run on the wrong arch.
void MakoGateHook::install(JNIEnv *env) {
    // Patch 97 (F3 — fail-safe): same rule as the arm64 install —
    // an exception here must never kill the process.
    try {
        if (env != nullptr) {
            recordHookHealth(env, "mako.Gate.libapp", "SKIPPED",
                             "not arm64");
        }
    } catch (...) {
        ALOGD("MakoGateHook: install threw, not hooking");
    }
}

#endif  // defined(__aarch64__)

// JNI entry point (see MakoGateHook.h — registered by Worker B).
void installMakoGateHook(JNIEnv *env, jclass clazz) {
    (void) clazz;
    MakoGateHook::install(env);
}
