package top.niunaijun.blackbox.app;

import android.content.Context;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Live Trace for CloneLab Patch 46 — the continuous, no-dedup
 * diagnostic the user asked for after Diagnostics #21 ruled the
 * host-Meto channel out: with tracing ON, EVERY intercepted call
 * is recorded — repeats included (camera opened twice = two lines)
 * — with its time, user, package, API name, value preview, source
 * (PROFILE / FAKE / REAL / EMPTY / BY_DESIGN / ERROR) and whether
 * the call succeeded or failed.
 *
 * Cross-process design: the host Diagnostics process and the clone
 * processes are separate processes, so a static flag cannot
 * propagate. The ON/OFF state is a flag file,
 * filesDir/diagnostics/live-trace.enabled — the host creates /
 * deletes it, every clone process polls it (cached, at most once
 * per second, so the hot path costs two volatile reads). A clone
 * started BEFORE tracing began picks it up within ~1 s, with no
 * restart; stopping works the same way, mid-run.
 *
 * Recording path: HookAudit.record / recordPine / recordFailedStat
 * forward every event here. The HookAudit first-only dedup is
 * untouched — the audit log keeps its small first-seen form, and
 * the trace file is the complete one. Worker 2's OsStub shared-path
 * lines (OsStub.open-shared.*) arrive via recordPine, so they are
 * traced too — except OsStub's own per-(method, path) first-sight
 * gate, which lives in OsStub.java and still drops repeats of the
 * SAME path before they reach here (see NOT_DONE.md).
 *
 * Volume control: high-frequency APIs are sampled 1/sec per key —
 * sensor APIs (per api string), OsStub.stat (one aggregate key) and
 * OsStub.open-shared (one aggregate key). A sampled call inside the
 * window only bumps a counter; the next written line carries
 * "x&lt;N&gt; calls" for the calls folded into it, with the LAST value.
 * Everything else is recorded on every call.
 *
 * Patch 116 — async writer: record() no longer opens/writes/
 * closes the file on the caller's thread (which can be the
 * clone's main thread — a synchronous file write there is an
 * ANR ingredient while tracing is ON). Lines go to a bounded
 * queue (2048) drained by one daemon writer thread per
 * process, in enqueue order, opening the file once per batch.
 * The caller never blocks: a full queue drops the line and
 * counts it, and the next batch writes a "# Patch116 async
 * writer dropped N lines" marker so the loss is visible, not
 * silent. The writer thread starts on the first recorded line,
 * so tracing OFF costs no thread. flush() lets the export
 * path wait (bounded) for this process's queue; clone
 * processes drain their own queues within milliseconds, but
 * no cross-process flush exists — export immediately after
 * stopping a clone can still miss its last queued lines.
 *
 * Memory is bounded: the in-memory ring holds the last 5000 lines
 * only; the file rotates at 2 MB like hook-audit.log. Values are
 * previews only (48 chars, newlines stripped) — never tokens, never
 * email content, never file contents, only paths / names / short
 * previews, exactly the policy HookAudit already applies. Error
 * reasons carry only the exception's simple class name, never its
 * message. Fail-open: every entry point catches Throwable and
 * returns silently — trace code can never fail a real hook call.
 *
 * Patch 49 — native entry point: NativeIOHook.cpp calls
 * recordSampled(api, source, value, ok, reason, sampleKey) via JNI
 * for native open/ioctl/getifaddrs/sensitive-stat calls (sources
 * NATIVE-REAL / NATIVE-REDIRECTED / NATIVE-ERROR). The caller supplies
 * its own sample key (per (api,path) for sensitive paths, one
 * aggregate key for mundane opens), and native values get a 120-char
 * preview cap so a "path -&gt; redirected path" value survives whole.
 * The sample map is capped at 1024 keys — past that, new native keys
 * fold into "NativeIO.overflow" instead of growing the map.
 */
public final class LiveTrace {

    public static final String FILE_NAME = "live-trace.log";
    public static final String FLAG_NAME = "live-trace.enabled";

    private static final String ROTATED_NAME = FILE_NAME + ".1";
    private static final long MAX_BYTES = 2 * 1024 * 1024L;
    // Patch 170: 48 truncated blocked method names in LiveTrace
    // (HookAudit was raised to 160 in Patch 167; this cap hid the
    // rest). 160 matches HookAudit and the marker detail cap.
    private static final int PREVIEW_MAX = 160;

    /** Native lines (Patch 49): value is "path -> redirected path", so the
     * 48-char cap would cut the redirect target off. 120 keeps both halves. */
    private static final int PREVIEW_MAX_NATIVE = 120;

    /** Native sample keys carry a distinct path per key (Patch 49), so the
     * sample map can grow with distinct paths. Past this many keys, new
     * native keys fold into one aggregate key instead of growing the map. */
    private static final int MAX_SAMPLE_KEYS = 1024;
    private static final String NATIVE_OVERFLOW_KEY = "NativeIO.overflow";

    /** Last 5000 trace lines, oldest first. */
    private static final int MAX_RING_LINES = 5000;

    /** High-frequency sample window: at most one line per key per second. */
    private static final long SAMPLE_WINDOW_MS = 1000L;

    /** Flag-file poll interval for clone processes (cached isEnabled). */
    private static final long FLAG_POLL_MS = 1000L;

    private static final String HEADER =
            "# LiveTrace — every intercepted call while tracing is ON (no dedup).\n"
            + "# Columns: HH:MM:SS.mmm | user=<id> | pkg=<package> | api=<proxy>.<method> | source=<SOURCE> | ok=OK/FAIL | reason=<short> | value=<preview>\n"
            + "# Sources: PROFILE = profile fake, FAKE = fixed/empty fake, REAL = real phone value, EMPTY = null, BY_DESIGN = passes through, ERROR = hook threw.\n"
            + "# Native sources (Patch 49): NATIVE-REAL = native call served the real file/device, NATIVE-REDIRECTED = IO redirect served a fake file, NATIVE-ERROR = native call failed (errno in value). NATIVE-FAKE = native call was given profile-based fake values (Patch 72 statvfs; Patch 111 native MAC rewrite on ioctl SIOCGIFHWADDR / getifaddrs AF_PACKET / netlink RTM_NEWLINK — MAC only, IP addresses never rewritten).\n"
            + "# NativeIO.* (Patch 49, measurement only — nothing faked): NativeIO.open/openat/fopen/__open_2/__openat_2/__open/__openat/creat/freopen (open64 logs as .open, openat64 as .openat) = native file opens, value = path + \" -> fake\" when redirected; NativeIO.ioctl = SIOC* network ioctls incl. SIOCGIFHWADDR (real Wi-Fi MAC read — the MAC itself is NOT logged, only interface + request + fd target); NativeIO.getifaddrs = one line per interface with its real kernel address (the Java LinkProperties fake does not cover it); NativeIO.stat/access/fstatat = sensitive paths only (/proc /sys /dev /storage /sdcard /data/misc /data/system *.prop).\n"
            + "# Native sampling: sensitive paths 1/sec per (api,path); mundane opens share one aggregate key (one line/sec total, last path + folded count); native lines cap at 5000 per process.\n"
            + "# NativeIO.coverage (Patch 50, summary — not a call): emitted after the first install and whenever the patched-slot totals move (never sampled, never counted against the 5000 cap); value = installs/rescans/libs scanned+patched+skipped + per-symbol GOT slots (open/openat/fopen/ioctl/getifaddrs). ioctl=0 here + zero NativeIO.ioctl lines means the ioctl hook never landed in any loaded lib — not that Meto never calls ioctl.\n"
            + "# NativeIO.sendmsg/sendto/recvmsg/recv (Patch 51, measurement only — nothing faked): NETLINK_ROUTE socket traffic only. The fd was created as AF_NETLINK/NETLINK_ROUTE (socket() remembers it) AND still is one (re-verified with getsockopt SO_DOMAIN at log time), so ordinary TCP/UDP traffic never logs. Value = message type only — RTM_GETLINK=18 request / RTM_NEWLINK=16 reply, RTM_GETADDR=22 / RTM_NEWADDR=20, RTM_GETROUTE=26 / RTM_NEWROUTE=24, RTM_GETNEIGH=30 / RTM_NEWNEIGH=28 (numbers verified against linux/rtnetlink.h; the Patch 51 brief's 'RTM_GETLINK (16)' was wrong — 16 is NEWLINK) — + ifindex + interface name when resolvable; attributes and payloads are never logged, and the MAC/address itself is never logged. Sampled 1/sec per (api, type); same 5000/process cap as other native lines.\n"
            + "# NativeIO.coverage (Patch 51): value now also carries netlink=N (sendmsg+sendto+recvmsg+recv GOT slots) and uses the short labels resc (= rescans) and gif (= getifaddrs slots) so the line still fits the 120-char cap. netlink=0 here + zero NativeIO.sendmsg/recvmsg lines means the netlink hook never landed in any loaded lib — not that Meto never uses netlink. Patch 76 adds mkdir=N (mkdir+mkdirat slots) and fstatat=N (fstatat+fstatat64 slots) before gif the same way; the 120-char preview may cut the trailing gif on long lines, but both new counts also ride in full on the HookHealth native.NativeIOHook.install line. Patch 77 adds NativeIO.mkdir-entry / NativeIO.mkdirat-entry: one line per call, emitted at the top of the wrapper BEFORE tryRedirect, with its own per-(api,path) key - never folded into the mundane 1/sec bucket, so a single Dart mkdirat always produces a line (the post-call NativeIO.mkdirat line can still fold). Patch 77 also adds NativeIO.patchlib: one line per newly patched (lib, symbol) pair for mkdir/mkdirat/lstat64/fstatat64 (value \"<basename> <symbol>\", e.g. \"libflutter.so mkdirat\") - the coverage counts alone cannot say which lib a slot landed in; a missing \"libflutter.so mkdirat\" line + mkdir=0 means the slot never landed in libflutter, a present line settles it.\n"
            + "# ContentProvider.* (Patch 51, measurement only — nothing faked): IContentProvider calls intercepted in ContentProviderStub / SystemProviderStub (every provider the clone acquires — ContentProviderDelegate wraps them all, incl. MediaStore 'media', which goes to SystemProviderStub). Value = operation + content://authority/path ONLY (never row contents, column values, selection args or file bytes); source REAL = shared-storage authority (media / downloads / com.android.externalstorage.documents / com.android.providers.media.documents / com.android.providers.downloads.documents — the phone's shared store, outside the virtual redirect), BY_DESIGN = other providers (the call passes through unchanged). Sampled 1/sec per (operation, authority).\n"
            + "# Net.Http (Patch 52, measurement only — nothing faked, nothing blocked): every Java-stack HTTP(S) request seen by the per-process ProxySelector (HttpURLConnection + default OkHttp clients — both ask ProxySelector.getDefault() before connecting). Value = scheme + host + path + via=profile-proxy/direct. NEVER logged: query string values (?... is never read), headers, bodies, tokens, cookies. No method here — the selector never receives it (see Net.HttpURLConnection). Sampled 1/sec per (host, path).\n"
            + "# Net.HttpURLConnection (Patch 52, measurement only): Pine hook on the framework HttpURLConnection impl's connect() (beforeCall only, log-only). Value = METHOD + scheme + host + path (same never-logged list as Net.Http). HttpURLConnection only — OkHttp requests have no method line (its Request object lives in app dex, Pine cannot hook it), and WebView page loads have NEITHER line (Chromium's network stack never asks the ProxySelector). Sampled 1/sec per (method, host, path).\n"
            + "# NativeIO.connect (Patch 52, measurement only — nothing faked): TCP/UDP connect() from the app's own /data libs (GOT patcher scope — framework/libcore socket calls from /apex libs are NOT seen). Value = tcp/udp + destination IP:port (the socket's immediate destination — through the profile proxy it is the proxy's IP, not the origin's; combine with Net.Http via= to tell direct from proxied). Failed connects log too (errno= in value). Sampled 1/sec per (ip, port); same 5000/process cap as other native lines.\n"
            + "# NativeIO.coverage (Patch 52): value now also carries conn=N (connect GOT slots). conn=0 here + zero NativeIO.connect lines means the connect hook never landed in any loaded lib — not that the app never connects.\n"
            + "# NativeIO.getaddrinfo (Patch 55, measurement only — nothing faked): DNS hostname -> first resolved IP from the app's own /data libs (GOT patcher scope — framework/libcore DNS from /apex libs, e.g. Java InetAddress, is NOT seen). Value = hostname + \" -> \" + IP only (never query values, headers, bodies, tokens). On failure value = hostname + \" EAI_<name>\" (EAI_SYSTEM also carries the errno). node==null logs the service instead. Sampled 1/sec per hostname; same 5000/process cap as other native lines.\n"
            + "# NativeIO.coverage (Patch 55): value now also carries dns=N (getaddrinfo GOT slots). dns=0 here + zero NativeIO.getaddrinfo lines means the getaddrinfo hook never landed in any loaded lib — not that the app never resolves DNS.\n"
            + "# NativeIO.statvfs (Patch 72, FAKING — profile-based storage totals): statvfs()/statvfs64() from the app's own /data libs (GOT patcher scope — /apex libcore is NOT seen, so Java StatFs is covered by the Patch73.StatFs Pine hook instead) return profile-based totals for in-scope paths only (the clone's own data dir, /data, emulated storage): Patch 73 randomized per-profile total (128/256 GiB), base free 35-60% + fresh ±1% jitter per read, so every read shows a new free value. Out-of-scope paths (/system, /vendor, etc.) and relative paths keep their real totals and log nothing. The real call runs first, so a failing path still fails with the real errno. Value = path + total/free/avail; source = NATIVE-FAKE. Sampled 1/sec per path; same 5000/process cap as other native lines.\n"
            + "# NativeIO.coverage (Patch 72): value now also carries svfs=N (statvfs + statvfs64 GOT slots). svfs=0 here + zero NativeIO.statvfs lines means the statvfs hook never landed in any loaded lib — not that the app never reads storage totals.\n"
            + "# Patch73.StatFs (Patch 73, FAKING — Java storage totals): Pine afterCall hook on android.system.Os.statvfs (the single method every android.os.StatFs getter reads through — ctor/restat call doStat which calls Os.statvfs; all eleven getters read its StructStatVfs fields directly). Returns the same per-profile fake totals as the native statvfs hook (total 128/256 GiB, base free 35-60% + fresh ±1% jitter per read, seeded from the profile Android ID) for in-scope paths only (clone data dir, /data, emulated storage); out-of-scope paths pass through to the original and log nothing. The original runs first, so a bad path still throws and the real f_fsid/f_flag/f_namemax are copied into the fake struct. Value = path + total/free/avail; source = PROFILE. Sampled 1/sec per path.\n"
            + "# Patch80.FileSpace (Patch 80, FAKING — java.io.File storage totals): File.getFreeSpace/getTotalSpace/getUsableSpace do NOT route through android.system.Os.statvfs (they go File -> UnixFileSystem.getSpace -> native getSpace0 in libjavacore -> bionic statvfs directly), so the Patch73.StatFs hook never sees them — the same combined P72 MethodHook that swaps the File's thisObject to the real path now also overrides the result in afterCall with the same P73 profile values (total unjittered, free/avail one fresh jittered pair per call) for in-scope paths only; out-of-scope paths and a 0 original result (nonexistent path — File returns 0, never throws) pass through unforged. Scope is tested on the caller-visible (pre-swap) path, never the swapped real path, and no per-call line is ever written — only one install line per clone start (value = total/free + 3/3 count). Agreement with StatFs/native: total identical on every read; free/avail within [baseFree-1%, baseFree+1%] of total, so two reads can differ by up to 2% and a later getUsableSpace can exceed an earlier getFreeSpace by up to 1% (the accepted P73 band).\n"
            + "# Patch 53 (faking, not measurement): getPackageInfo for com.android.vending / com.google.android.gms returns a profile fake (PROFILE); com.google.android.webview is NEVER faked since Patch 90 (host fall-through, REAL) — Patch 112 header correction; /proc/meminfo, /proc/net/tcp, /system/build.prop, /proc/version (table fallback when unreadable) and the /sys CPU freq + topology files are served from per-profile fake files, so native opens of them read NATIVE-REDIRECTED instead of NATIVE-REAL / NATIVE-ERROR. The install lines are IOCore.addRedirect(...) PROFILE lines in the Hook audit.\n"
            + "# Patch 54: (1) the CPU-file install now verifies every fake file on disk after writing (summary is cpus=N files=M skipped=K failed=F, where files counts VERIFIED files only — a file that is not verifiably on disk is retried once, then an ERROR line naming its exact path); (2) getPackageInfo never answers EMPTY — a flag-0 retry first, then the deterministic generic fake for listed common packages only (Patch 73; Patch 112 header correction), so the own package can no longer flip PROFILE/EMPTY/REAL by flag; (3) the new PROFILE FAKE CHECK export section shows the generated fake values read back in the clone process (file contents + package versions), not the install summaries.\n"
            + "# Net.Dns (Patch 55, measurement only — nothing faked): Pine hooks on the static InetAddress.getByName / getAllByName (afterCall — Pine runs it even when the lookup throws, so failures log as FAIL with the exception's simple class name). Value = hostname -> first IP (getAllByName: up to 3 IPs, comma-separated) or hostname FAIL <exception>. Hostname + IP only — never anything else. Sampled 1/sec per hostname.\n"
            + "# NativeIO.redirectTarget (Patch 55, measurement only): one extra line after a failed redirected native open — the NATIVE-ERROR line's 'path -> fake' value caps each half at 48 chars, so this line carries the FULL redirect target path (tail, prefixed '...', if over the 120-char native cap), letting the exact file the native layer tried to open be compared with the Java self-check's resolved path (PROFILE FAKE CHECK section). Fires only on failed redirected opens (rare — the core_siblings ENOENTs, not every open).\n"
            + "# Patch 55 (measurement only — nothing faked, nothing blocked): the Machat \"Network not stable\" toast diagnostics. Toast.show / Toast.makeText (api Toast.show / Toast.makeText, BY_DESIGN): the toast text + timestamp — makeText reads the text from its argument (resId=N for the int overload, the string is never resolved), show() reads the Toast's mText field by reflection (\"text-unavailable\" where the field does not exist); ok=false + exception name if show()/makeText itself threw. Patch 58: Toast.setText (api Toast.setText, BY_DESIGN) reads the text from its argument (resId=N for the int overload, the string is never resolved) — Machat builds its toast with new Toast() + setText(), never makeText, so #33's makeText lines never appeared and show() read \"text-unavailable\"; setText is the only text source for that toast. Net.SocketConnect (BY_DESIGN): every java.net.Socket.connect (both overloads) + sun.nio.ch.SocketChannelImpl.connect, value = host:port only, ok=false + exception simple name on failure — one afterCall covers both (Pine runs afterCall even when the method throws, the throwable is on the frame); libcore's 1-arg connect() delegates to the 2-arg overload, so one 1-arg call logs twice and folds into \"x2 calls\". Net.ConnectivityManager.getActiveNetwork / .getNetworkCapabilities / .getActiveNetworkInfo / .getNetworkInfo (BY_DESIGN, sampled 1/sec per method): the app's own network check — value = active network id, \"validated=.. internet=.. wifi=.. cellular=.. vpn=..\", or \"connected=.. available=.. type=..\" (null result logs as \"null\"); Net.ConnectivityManager.callback (BY_DESIGN): the fact of a registerDefaultNetworkCallback / registerNetworkCallback call only (method name + timestamp — callback objects are NEVER wrapped). NEVER logged by any Patch 55 hook: query string values, headers, bodies, tokens, cookies, passwords, or any payload.\n"
            + "# Mako.Gate.* (Patch 61, measurement only): [MAKO-GATE] lines from the Mako Dart login-gate hooks — proceed/handleResponse entries (login only) and the 4 throw sites; only PROCEED-COLLAPSE = Dio post() threw, GATE-1 = HTTP status != 200, BUSINESS-STATUS = server business status != 200, CATCH-ALL = decrypt failure.\n"
            + "# Mako.Gate.DIO-ERROR / Mako.Gate.DIO-CTOR (Patch 64, measurement only): [MAKO-GATE] DIO-ERROR = the ORIGINAL exception swallowed by the Api.proceed catch-all (catch-handler entry 0x65a2e0, x0 — the 0x65a324 PROCEED-COLLAPSE line only ever shows the new ApiException(-1, toast)); type=DioException <name>(<index>) msg=<Dio message> error=<underlying type>: <message>, or type=ApiException code=<code> msg=<message> for modes 2-4; DIO-CTOR = every DioException construction (constructor 0x6a7bdc, error=x2) — fires for every DioException anywhere in the app, so correlate with the following PROCEED-COLLAPSE (the last DIO-CTOR before a collapse is the relevant one). A raw HandshakeException rethrown by the adapter never passes the constructor, so DIO-ERROR is the primary line. Patch 65: the underlying ArgumentError message (@24, asm-proven — NOT @12) is now decoded with runtime classification (message is dynamic: Smi/Mint/Double/Bool/null/String, else \"(message-not-a-string: <Class>)\"), the Dio message prints \"-\" instead of \"(message-undecoded)\" when null (the VM stores the Null object, cid 172, never 0), the TlsException-family message offset is corrected to @12 (type @8), and underlying-error names come from a generated static cid->name table (132 Error/Exception entries from the Blutter class table). Patch 66: the watcher waits 10s after libapp.so is verified before installing the intercepts (P63 splash-hang fix — installing during Dart-isolate startup intermittently hangs Mako on the splash; the torn-instruction race is disproved, the install timing is the suspect, and the delay doubles as a bisect); the wait is logged as \"[MAKO-GATE] libapp.so verified, waiting 10s before installing hooks (Patch 66 startup-delay)\" and the \"31/31 hooks installed\" line records the actual install time — a login tap inside the first 10s after launch is NOT captured, tap login again after the splash clears.\n"
            + "# Mako.Gate.BASE-* (Patch 67, measurement only): [MAKO-BASE] lines measure WHY the Api Dio baseUrl is empty — BASE-REQ = the EFFECTIVE baseUrl+path the failing request carried (DioException ctor 0x6a7bdc, x3 RequestOptions, cid 3789, baseUrl @0x48 path @0x5c); BASE-ONREQ = marker only ([MAKO-BASE] ONREQ called) at AppInterceptor.onRequest entry (0xeb7ebc) — Patch 68 removed the decode after the Diagnostics #44 SIGSEGV, so firing proves onRequest ran and carries no baseUrl/path value; BASEURL-CALL / BASEURL = Api.baseUrl() (0x9e7b50) called / returned value (ret 0x9e7bc0, \"https://api.<domain>/mako/\"); DOMAIN-MGR / DOMAIN / DOMAIN-OK / SETBACKUP = DomainNameManager.getBackupDomainName (0xa721a4) called / domain set (0xa721e8, 0xa72284, [fp,-0x10]) / _setBackupDomainName (0xa727dc, x1). The domain is most likely set at app startup BEFORE the 10s-delayed hooks install, so absent DOMAIN lines do NOT prove the domain was never set — the arbiters are BASE-REQ and BASEURL. (empty) = empty String, (null) = null field, (undecoded) = decode failed (never a wrong value). Patch 69: seven new entry-only markers inside onRequest — GET-UID (DeviceHelper.platformUid 0x718404), GET-MODEL (platformModel 0x717d24), GET-TZ (getTimeZone 0x9acbfc, synchronous), GET-TZID (getTimeZoneIdentifier 0x9ac828), GET-OSVER (getOsVersion 0x715eb4), GET-HDRS (apiHeaders 0x9e7360), ENCRYPT (AESKits::encrypt 0xeb871c) — each logs '[MAKO-BASE] <name> called' and reads no registers; the REQ offsets are corrected to baseUrl @0x48 path @0x5c (P67's 0x47/0x5b were the asm immediates, one less than the real offsets for a tagged pointer), so a decoded REQ now shows the real value. Lazy-init caching: each getter is skipped on repeat requests once its field is cached, so only a FIRST request's GET marker sequence (fresh install / cleared data) is diagnostic — an absent getter marker on a 2nd/3rd request proves nothing. Call order: platformUid -> platformModel -> getTimeZone -> getTimeZoneIdentifier -> getOsVersion -> apiHeaders -> encrypt -> baseUrl. Patch 70: three new entry-only markers — UID-RET (DeviceHelper.platformUid returns: cached path 0x718438, main/fresh path 0x71851c — fires only if platformUid RETURNED; GET-UID without UID-RET means it hangs or throws) and NEXT (onRequest handler.next() call site 0xeb86fc — fires only if onRequest completed normally; NEXT without BASEURL-CALL means the baseUrl() call or its hook is the suspect). Patch 70's claim that try/catch in onRequest is REFUTED is CORRECTED in Patch 71: Blutter does not emit the exception table, so no catch was ever provable from the asm — and the Patch 71 audit found a 0x50-byte block at 0xeb86a0-0xeb86f0 inside onRequest that falls through to next(), is targeted by NO branch, and is statically unreachable by normal control flow: exactly the shape of a catch-and-continue handler. If platformUid throws, onRequest MAY catch it there and proceed to next() WITHOUT setting baseUrl — which is exactly the #47 signature (NEXT fires, UID-RET/ENCRYPT/BASEURL-CALL never do, 2-3 ms ONREQ->NEXT). Patch 71: (FIX) a Pine hook on AdvertisingIdClient.getAdvertisingIdInfo (BActivityThread.installPatch71GaidHook) returns a stable per-user GAID without ever calling GMS — so the signature gate that made the GAID fetch throw in a clone is bypassed; (measurement) six new entry-only markers — CATCH (suspect catch-block entry 0xeb86a0 — fires only if the handler path runs), UID-AWAIT (first instruction after the GAID await in platformUid, 0x718494 — fires only if the GAID Future returned a value), ENCRYPT-CALL (encrypt call site 0xeb856c), BASEURL-CALLSITE (baseUrl() call site 0xeb8588), BASEURL-SET (baseUrl=() call site 0xeb859c), ADID (AdvertisingId::id entry 0x7196e0 — fires iff the GAID fetch was attempted). Success signature: ADID + UID-AWAIT + UID-RET + GET-MODEL/GET-TZ/GET-TZID/GET-OSVER/GET-HDRS + ENCRYPT-CALL + BASEURL-CALLSITE + BASEURL-SET + BASEURL-CALL + BASEURL (https://api.matchu.app/mako/) + NEXT + REQ baseUrl=<the URL>, CATCH x0, NO PROCEED-COLLAPSE for the login request. Fix did NOT land: ADID fires, UID-AWAIT x0, UID-RET x0, CATCH fires, NEXT fires, collapse. Patch 72 (clone-hiding): (1) DATA PATH — ten Context getters (getDataDir/getFilesDir/getCacheDir/getDatabasePath/getCodeCacheDir/getNoBackupFilesDir/getDir/getExternalFilesDir/getExternalCacheDir/getObbDir) return the real-looking /data/user/0/<pkg>/... path instead of the CloneLab path, fifteen java.io.File methods operate on the real path, and three SQLiteDatabase.openDatabase overloads rewrite their String path — each hook has its own HookHealth row fake.DataPath.* and one Patch72.DataPath LiveTrace line per clone start (fake=/data/user/0/<pkg>); getApplicationInfo().dataDir still shows the real path (field reads cannot be Pine-hooked — known gap). (2) FIREBASE ID — Pine hooks on FirebaseInstallations.getId() and the legacy FirebaseInstanceId.getId() return a completed Task carrying a stable per-user FID (22-char cdef-prefixed, derived from the profile Android ID, same style as the P71 GAID) without calling the Firebase SDK; HookHealth fake.FirebaseHook / fake.FirebaseIidHook (SKIPPED if the app has no Firebase); one Patch72.Firebase LiveTrace line shows only the first 8 chars of the fake ID. Patch 73: the FID is now a stored per-user profile value when one is saved (profile screen -> Firebase ID -> Generate; regenerating it changes ONLY the Firebase identity), falling back to the P72 derivation when no stored value exists — existing users keep the FID they already had; HookHealth fake.FirebaseId records stored vs derived. (3) STATVFS — see the NativeIO.statvfs header lines above. Patch 73 randomizes it (total 128/256 GiB, base free 35-60% + ±1% per-read jitter, the same scheme on the Java Os.statvfs hook and the native hook — see the Patch73.StatFs line above) and closes the Java StatFs hole. (4) R25 — clone-side IPackageManagerProxy no longer falls through to the host PackageManager: GetPackageUid answers from the virtual list only (-1 otherwise), ResolveContentProvider returns null on a virtual miss, GetPackageInfo/GetApplicationInfo return null for host packages (except the P53 vending/gms fakes and the real WebView record). (5) R28 — the fake UID is cached at initProcess (earliest point identity exists) and OsStub.getFakeUid() reads the cache instead of the real host UID before thread init; one BActivityThread.initProcess LiveTrace line (FAKE, fakeUid=<uid>) proves it. CANNOT be hidden (unchanged): /proc/self/maps (libblackbox.so stays visible) and the public IP. Patch 77 (measurement only - pin the Mako black-screen stall, Diagnostics #28: black after P76, profile-independent, zero FATAL/exceptions/Gate events/Toast/SurfaceView; stall is after libapp loads, before any Dart activity): ten new entry-only markers install IMMEDIATELY after libapp verification (main() runs ~0.6 s after verification - the 10 s P66 delay would make them dead code), so the export has TWO install lines: \"[MAKO-GATE] 10/10 startup markers installed\" (immediate) and \"[MAKO-GATE] 31/31 hooks installed\" (~10 s later; the 31 login-gate hooks still wait the full delay). Markers, in main() order: MAIN-ENTRY (::main entry 0x9e15e0), MAIN-AFTER-ORIENT (setPreferredOrientations await returned 0x9e1660), MAIN-AFTER-UIMODE (setEnabledSystemUIMode await returned 0x9e1670), MAIN-AFTER-CRYPTO (CryptoWorker.init await returned 0x9e16d0), MAIN-AFTER-MKSTORE (MkStore.init await returned 0x9e1704), MAIN-RUNAPP (runApp() call site 0x9e1780), SPLASH-BUILD (_SplashScreenState.build entry 0xb64150 - control: fires iff a first frame was built; the splash is WHITE, so black means no first frame), GSTOR-DIR-OK (_getImplicitDir await returned in _fileDb 0x6a45cc - the brief said 0x6a45c8, but that is the bl AwaitStub itself, the return site is 0x6a45cc), GSTOR-CREATE-PATH (_getFile existsSync FALSE, createSync path 0x6a4558) / GSTOR-CREATE-RET (_getFile return site 0x6a4578 — on a fresh install fires iff createSync returned). Patch 78 CORRECTION: P77 named these GSTOR-EXISTS-YES / GSTOR-EXISTS-NO with the branches INVERTED (0x6a4558 is the NOT-exists/create path, 0x6a4578 the return site); both are renamed, and an 11th marker GSTOR-OPEN-DONE (_getRandomFile File.open await returned 0x6a5658) is added, so the install line is now 11/11. Decision table - the LAST marker that fires names the stall: MAIN-ENTRY never fires -> isolate never entered main(); MAIN-AFTER-CRYPTO fires but MAIN-AFTER-MKSTORE never does -> stall inside GetStorage._init; MAIN-AFTER-MKSTORE fires but MAIN-RUNAPP never does -> stall in the sync stretch (FaceVerify.configure / Get.put / ThemeService.load); MAIN-RUNAPP fires but SPLASH-BUILD never does -> runApp ran but no first frame; SPLASH-BUILD fires -> a first frame WAS built, re-examine the black-screen report. RACE CAVEAT: a marker that does NOT fire is decisive ONLY if the \"11/11 startup markers installed\" line timestamp PRECEDES main() run (~0.6 s after libapp verification) - if the install landed after main() already ran, an absent early marker proves nothing (installed too late). Each marker also records its own HookHealth row once (mako.Gate.MAIN-* etc.); the watcher poll is tightened 500 ms -> 100 ms to shrink the race. This patch does NOT fix the black screen. Patch 78 (FIX for the black screen): the stall was Dart File.createSync(recursive: true) THROWING, not hanging — its existsSync re-check (Directory::Exists = one fstatat64 on the fake data dir) ran UNHOOKED because the GOT relocation scan bounded the symbol index by STRSZ (the string-table size) instead of the .dynsym count, so in libflutter.so (STRSZ 9227) every symbol with index >= 385 was silently skipped: fstatat64 (417), lstat64 (423), fstat64 (399), getifaddrs (408), sendmsg/sendto/recvmsg, readlinkat, unlink — while mkdirat (175) and openat (181) landed. The bound is now the true .dynsym count (layout + DT_HASH/DT_GNU_HASH, see dynSymCount), so the fstatat64/lstat64 slots land and the re-check sees the real dir. New lines: NativeIO.fstatat64-entry / NativeIO.fstatat64 (result + errno, data paths only — the old traceSensitivePath stays silent for /data/user/0/...) and NativeIO.openat-entry (data paths only, proves the base.gs open was attempted). Note: the xN on a NativeIO.mkdirat post-call line counts the whole NativeIO.mundane bucket (every mundane api folded into the last-write window), not mkdirat calls - Diagnostics #31's x227 was one mkdirat plus 226 other mundane calls. Decision table — GSTOR-CREATE-RET never fires (fresh install) -> createSync threw (H1, the fix did NOT land — read the fstatat64 lines for the errno); CREATE-RET fires + GSTOR-OPEN-DONE never fires -> H2 (File.open await never completed); both fire -> stall is later (lengthSync/flush/_readFile in _init). Success = CREATE-RET + OPEN-DONE + MAIN-AFTER-MKSTORE + RUNAPP + SPLASH-BUILD, then the login screen.\n"
            + "# Patch 73 (clone-hiding): COMMON PACKAGES — getPackageInfo / getApplicationInfo / getPackageUid no longer answer null for every non-virtual package (P72 R25) nor a generic fake for ANY package (P54 catch-all): only the per-user common-packages list is faked (stored per user in VirtualProfileStore, auto-populated with the built-in default of 22 packages — Play Services, Play Store, WebView, Chrome, YouTube, Gmail, Maps, Photos, Messages, Contacts, Calendar, Drive, GSF, Facebook, Instagram, WhatsApp, X, TikTok, Spotify, Netflix, Snapchat, Amazon — when nothing is stored; editable + regeneratable from the profile screen). P53 fakes take precedence where they overlap; host-visible packages (system packages + the user's host-apps.conf pass-through list) still fall through to the real record; unlisted packages answer null/-1. The fake record is deterministic per package + profile serial (versionCode 10000 + hash%90000, same hash rule as P54) with a deterministic fake appId (10000 + hash%40000) shared by getPackageUid and the fake ApplicationInfo, so the three queries agree. One HookHealth row (fake.CommonPackages, OK + count) and one Patch73.CommonPackages LiveTrace line per clone start prove the list was populated. Query-only fakes: the listed packages are NOT launchable — no APK behind the fictional sourceDir, no activities/services/providers, and ResolveContentProvider still answers null for their authorities.\n"
            + "# GOT-patch limit: only PLT calls from patched /data libs are seen — libc-internal calls, system libs, static code and raw syscalls still bypass.\n"
            + "# High-frequency APIs (sensors, stat) are sampled 1/sec — \"x<N> calls\" counts the calls folded into that line.";

    private static final ArrayDeque<String> sRing = new ArrayDeque<String>();

    /** Per sample key: last written time + calls suppressed since. */
    private static final class SampleState {
        long lastWriteMs;
        int suppressed;
    }

    private static final ConcurrentHashMap<String, SampleState> sSamples =
            new ConcurrentHashMap<String, SampleState>();

    private static volatile boolean sFlagCached = false;
    private static volatile long sFlagCacheMs = 0L;

    /** Patch 116: bounded async-writer queue (String lines + flush latches). */
    private static final int QUEUE_CAPACITY = 2048;
    private static final ArrayBlockingQueue<Object> sQueue =
            new ArrayBlockingQueue<Object>(QUEUE_CAPACITY);
    private static final Object sWriterLock = new Object();
    private static boolean sWriterStarted = false;
    private static final AtomicLong sDroppedLines = new AtomicLong(0L);

    private LiveTrace() {
    }

    // ------------------------------------------------------------------
    // ON/OFF state (flag file — the cross-process channel)
    // ------------------------------------------------------------------

    /** Flag file: filesDir/diagnostics/live-trace.enabled. */
    public static File flagFile(Context ctx) {
        return new File(new File(ctx.getFilesDir(), "diagnostics"), FLAG_NAME);
    }

    /** Trace file: filesDir/diagnostics/live-trace.log. */
    public static File traceFile(Context ctx) {
        return new File(new File(ctx.getFilesDir(), "diagnostics"), FILE_NAME);
    }

    /** Host-side check: read the flag file directly (Diagnostics calls rarely). */
    public static boolean isEnabled(Context ctx) {
        try {
            if (ctx == null) {
                return false;
            }
            boolean on = flagFile(ctx).exists();
            // Patch 116: keep the Slog VERBOSE/DEBUG gate in step
            // with the trace flag in this process.
            Slog.setDebugEnabled(on);
            return on;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Clone-side check: cached, re-reads the flag file at most once
     * per second. Called from HookAudit on every watched call, so it
     * must stay cheap when tracing is off (two volatile reads).
     */
    public static boolean isEnabled() {
        try {
            long now = System.currentTimeMillis();
            if (now - sFlagCacheMs < FLAG_POLL_MS) {
                return sFlagCached;
            }
            sFlagCacheMs = now;
            Context ctx = null;
            try {
                ctx = BlackBoxCore.getContext();
            } catch (Throwable ignored) {
                // Fall through to false.
            }
            sFlagCached = ctx != null && flagFile(ctx).exists();
            // Patch 116: Slog v/d chatter follows the trace flag
            // (refreshed at most once per second, here).
            Slog.setDebugEnabled(sFlagCached);
            return sFlagCached;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Host-side toggle, called from Diagnostics. Enabling deletes the
     * previous trace file FIRST and only then creates the flag, so a
     * new session starts clean and a clone can never write a line
     * before the flag exists. Disabling deletes the flag only — the
     * file stays for export. Updates the in-process cache at once.
     * Never throws.
     */
    public static void setEnabled(Context ctx, boolean enabled) {
        try {
            if (ctx == null) {
                return;
            }
            File flag = flagFile(ctx);
            if (enabled) {
                File log = traceFile(ctx);
                if (log.exists()) {
                    log.delete();
                }
                File dir = flag.getParentFile();
                if (dir != null && !dir.exists()) {
                    dir.mkdirs();
                }
                if (!flag.exists()) {
                    FileOutputStream out = new FileOutputStream(flag);
                    try {
                        out.close();
                    } catch (Throwable ignored) {
                        // Flag creation already succeeded.
                    }
                }
                sFlagCached = true;
                sFlagCacheMs = System.currentTimeMillis();
                Slog.setDebugEnabled(true);
                synchronized (sRing) {
                    sRing.clear();
                }
                // Patch 116: drop this process's still-queued lines
                // from the previous session so they cannot land in
                // the fresh trace file just deleted above. (Clone
                // processes drain their own queues in milliseconds;
                // a line queued there across a stop/start toggle
                // can still appear in the new file — known limit.)
                sQueue.clear();
            } else {
                if (flag.exists()) {
                    flag.delete();
                }
                sFlagCached = false;
                sFlagCacheMs = System.currentTimeMillis();
                Slog.setDebugEnabled(false);
                // Queued lines recorded while ON still drain to the
                // file by the writer thread — disabling stops new
                // recording, it does not discard recorded lines.
            }
        } catch (Throwable ignored) {
            // Never throw out of the toggle path.
        }
    }

    // ------------------------------------------------------------------
    // Recording (called from HookAudit only)
    // ------------------------------------------------------------------

    /**
     * Record one intercepted call. No-op when tracing is off. Sampled
     * APIs (sensors, stat) write at most one line per second per key
     * and fold the rest into a counter. Never throws, never blocks
     * the hook call — the hook already returned by the time this runs.
     *
     * @param api    full api id, e.g. "ITelephonyManagerProxy.getImeiForSlot"
     * @param source one of PROFILE / FAKE / REAL / EMPTY / BY_DESIGN / ERROR
     * @param value  short preview of the returned value (may be null)
     * @param ok     false iff the hook call failed
     * @param reason short reason, e.g. "ok" or an exception simple class name
     */
    public static void record(String api, String source, String value, boolean ok, String reason) {
        try {
            if (api == null || source == null) {
                return;
            }
            if (!isEnabled()) {
                return;
            }
            recordInternal(api, source, value, ok, reason, sampleKey(api), PREVIEW_MAX);
        } catch (Throwable ignored) {
            // Never throw out of the trace path.
        }
    }

    /**
     * Patch 49: native entry point, called from NativeIOHook.cpp via JNI
     * (cached class + method id — no class loading on the hot path).
     * Same contract as record(), except the caller supplies the sample
     * key itself (native keys are per (api,path); the mundane aggregate
     * key is "NativeIO.mundane") and values get the longer native
     * preview cap (120) so a "path -&gt; redirected path" value survives
     * whole. Never throws, never blocks the hook call.
     *
     * @param sampleKey 1/sec sample key, e.g. "NativeIO.open|/proc/cpuinfo"
     *                  or "NativeIO.mundane"; null = record every call
     */
    public static void recordSampled(String api, String source, String value,
                                     boolean ok, String reason, String sampleKey) {
        try {
            if (api == null || source == null) {
                return;
            }
            if (!isEnabled()) {
                return;
            }
            String key = sampleKey;
            // Patch 52: Net.* keys are per (host, path) too, so the
            // same flood guard applies — distinct paths must not
            // grow the sample map without bound. Folded keys share
            // the overflow aggregate key (the api on the line is
            // unchanged — only the sample key folds).
            if (key != null && (key.startsWith("NativeIO.")
                    || key.startsWith("Net."))
                    && !sSamples.containsKey(key) && sSamples.size() >= MAX_SAMPLE_KEYS) {
                // Distinct-path key flood: fold into one aggregate key
                // instead of growing the sample map without bound.
                key = NATIVE_OVERFLOW_KEY;
            }
            recordInternal(api, source, value, ok, reason, key, PREVIEW_MAX_NATIVE);
        } catch (Throwable ignored) {
            // Never throw out of the trace path.
        }
    }

    /** Shared write path for record() and recordSampled(). Never throws. */
    private static void recordInternal(String api, String source, String value,
                                       boolean ok, String reason, String key,
                                       int previewMax) {
        try {
            int folded = 0;
            if (key != null) {
                folded = sampleFold(key);
                if (folded < 0) {
                    return;
                }
            }
            String line = formatLine(api, source, value, ok, reason, folded, previewMax);
            synchronized (sRing) {
                sRing.addLast(line);
                while (sRing.size() > MAX_RING_LINES) {
                    sRing.pollFirst();
                }
            }
            enqueueLine(line);
        } catch (Throwable ignored) {
            // Never throw out of the trace path.
        }
    }

    /** Copy of the ring buffer (oldest first), for in-process readers. */
    public static List<String> snapshot() {
        try {
            synchronized (sRing) {
                return new ArrayList<String>(sRing);
            }
        } catch (Throwable ignored) {
            return new ArrayList<String>();
        }
    }

    // ------------------------------------------------------------------
    // Sampling
    // ------------------------------------------------------------------

    /**
     * Sample key, or null when the api is recorded on every call.
     * Sensor APIs fire at Hz rates (values, listeners); OsStub.stat
     * and OsStub.open-shared can flood with many distinct paths, so
     * they share one aggregate key each — the written line carries
     * the LAST value and the folded count.
     */
    private static String sampleKey(String api) {
        if (api.indexOf("OsStub.stat") >= 0) {
            return "OsStub.stat";
        }
        if (api.indexOf("OsStub.open-shared") >= 0) {
            return "OsStub.open-shared";
        }
        if (api.indexOf("Sensor") >= 0) {
            return api;
        }
        return null;
    }

    /**
     * Returns the number of calls folded into this write (0 = first
     * in the window), or -1 when the call is suppressed (inside the
     * 1/sec window — only the counter moves).
     */
    private static int sampleFold(String key) {
        SampleState state = sSamples.get(key);
        if (state == null) {
            SampleState fresh = new SampleState();
            SampleState existing = sSamples.putIfAbsent(key, fresh);
            state = existing == null ? fresh : existing;
        }
        synchronized (state) {
            long now = System.currentTimeMillis();
            if (now - state.lastWriteMs < SAMPLE_WINDOW_MS) {
                state.suppressed++;
                return -1;
            }
            int folded = state.suppressed;
            state.suppressed = 0;
            state.lastWriteMs = now;
            return folded;
        }
    }

    // ------------------------------------------------------------------
    // Formatting + file write
    // ------------------------------------------------------------------

    private static String formatLine(String api, String source, String value,
                                     boolean ok, String reason, int folded,
                                     int previewMax) {
        String userId;
        try {
            userId = String.valueOf(BActivityThread.getUserId());
        } catch (Throwable ignored) {
            userId = "-";
        }
        String pkg;
        try {
            String p = BActivityThread.getAppPackageName();
            pkg = p == null ? "-" : p;
        } catch (Throwable ignored) {
            pkg = "-";
        }
        String time = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
        String line = time + " | user=" + userId + " | pkg=" + pkg
                + " | api=" + oneLine(api)
                + " | source=" + oneLine(source)
                + " | ok=" + (ok ? "OK" : "FAIL")
                + " | reason=" + oneLine(reason == null ? "?" : reason)
                + " | value=" + preview(value, previewMax);
        if (folded > 0) {
            line += " | x" + (folded + 1) + " calls";
        }
        return line;
    }

    /** Truncate to 48 chars, strip newlines so one call is one line. */
    private static String preview(String value) {
        return preview(value, PREVIEW_MAX);
    }

    /** Same, with an explicit cap (Patch 49: native values use 120). */
    private static String preview(String value, int max) {
        try {
            if (value == null) {
                return "null";
            }
            String s = oneLine(value);
            if (s.length() > max) {
                return s.substring(0, max);
            }
            return s;
        } catch (Throwable ignored) {
            return "?";
        }
    }

    private static String oneLine(String s) {
        if (s == null) {
            return "?";
        }
        return s.replace('\n', ' ').replace('\r', ' ');
    }

    /**
     * Patch 116: hand one formatted line to the async writer.
     * Never blocks the caller: offer() on a full queue drops the
     * line and counts it (the writer reports the count in the
     * file). Fail-open like every other trace entry point.
     */
    private static void enqueueLine(String line) {
        try {
            ensureWriter();
            if (!sQueue.offer(line)) {
                sDroppedLines.incrementAndGet();
            }
        } catch (Throwable ignored) {
            // Never throw out of the trace path.
        }
    }

    /** Patch 116: start the single daemon writer thread, once, on first use. */
    private static void ensureWriter() {
        synchronized (sWriterLock) {
            if (sWriterStarted) {
                return;
            }
            sWriterStarted = true;
            Runnable writerTask207 = new Runnable() {
                @Override
                public void run() {
                    writerLoop();
                }
            };
            // Patch207Fix3: IOCore creates, registers (by
            // identity, Patch202Fix3) and starts the writer;
            // the register method itself is package-private
            // so guest code cannot register its own thread.
            Thread writer207 = top.niunaijun.blackbox.core
                    .IOCore.startHostWriter207(writerTask207);
            if (writer207 == null) {
                // Verification failed (marker in IOCore):
                // writer still runs, unregistered -- no
                // host exemption, diagnostics only degraded.
                Thread writer = new Thread(writerTask207,
                        "CloneLab-LiveTraceWriter");
                writer.setDaemon(true);
                writer.start();
            }
        }
    }

    /**
     * Patch 116: writer loop. Takes one item, drains whatever
     * else is already queued (batch cap 256), writes the batch
     * with one file open, then releases any flush latches in it.
     * A batch failure is swallowed and the loop continues — the
     * writer must never die silently with lines still queued,
     * and flush() is bounded by its timeout regardless.
     */
    private static void writerLoop() {
        ArrayList<Object> batch = new ArrayList<Object>(256);
        while (true) {
            try {
                batch.clear();
                batch.add(sQueue.take());
                sQueue.drainTo(batch, 255);
                writeBatch(batch);
            } catch (Throwable ignored) {
                // Keep draining; a lost batch is a diagnostics
                // loss only, never a clone failure.
                try {
                    Thread.sleep(50L);
                } catch (Throwable ignoredSleep) {
                    // Ignore.
                }
            }
        }
    }

    /**
     * Patch 116: wait (bounded) until every line queued so far
     * in THIS process has been written. Called by the export /
     * refresh path before reading the trace file. Returns true
     * when the queue is drained, false on timeout or a full
     * queue. Never throws. Clone processes have their own
     * queues; this cannot flush those (see class doc).
     */
    public static boolean flush(long timeoutMs) {
        try {
            if (sQueue.isEmpty()) {
                return true;
            }
            ensureWriter();
            CountDownLatch latch = new CountDownLatch(1);
            if (!sQueue.offer(latch)) {
                return false;
            }
            return latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Patch 116: write one drained batch (writer thread only —
     * the single writer also removes the old multi-thread
     * append/rotation race). Same file, same 2 MB rotation and
     * header-on-new-file rule as the old per-line append; the
     * rotation check runs once per batch instead of per line,
     * so the file can overshoot the cap by one batch.
     */
    private static void writeBatch(List<Object> batch) {
        // Collect flush latches FIRST so every waiter is released
        // in the finally below even if the file write fails.
        ArrayList<CountDownLatch> latches = null;
        for (int i = 0; i < batch.size(); i++) {
            Object item = batch.get(i);
            if (item instanceof CountDownLatch) {
                if (latches == null) {
                    latches = new ArrayList<CountDownLatch>();
                }
                latches.add((CountDownLatch) item);
            }
        }
        try {
            Context ctx = null;
            try {
                ctx = BlackBoxCore.getContext();
            } catch (Throwable ignored) {
                // No context: lines are dropped, latches released.
            }
            if (ctx == null) {
                return;
            }
            File dir = new File(ctx.getFilesDir(), "diagnostics");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File file = traceFile(ctx);
            boolean isNew = !file.exists();
            if (file.exists() && file.length() > MAX_BYTES) {
                File old = new File(dir, ROTATED_NAME);
                if (old.exists()) {
                    old.delete();
                }
                file.renameTo(old);
                isNew = true;
            }
            BufferedWriter writer = null;
            try {
                writer = new BufferedWriter(new FileWriter(file, true));
                if (isNew) {
                    writer.write(HEADER);
                    writer.newLine();
                }
                long dropped = sDroppedLines.getAndSet(0L);
                if (dropped > 0L) {
                    writer.write("# Patch116 async writer dropped "
                            + dropped + " lines (queue full)");
                    writer.newLine();
                }
                for (int i = 0; i < batch.size(); i++) {
                    Object item = batch.get(i);
                    if (item instanceof String) {
                        writer.write((String) item);
                        writer.newLine();
                    }
                }
            } finally {
                if (writer != null) {
                    try {
                        writer.close();
                    } catch (Throwable ignored) {
                        // Skip silently.
                    }
                }
            }
        } catch (Throwable ignored) {
            // Any file failure -> skip silently; flush waiters are
            // still released below so export never hangs on us.
        } finally {
            if (latches != null) {
                for (int i = 0; i < latches.size(); i++) {
                    latches.get(i).countDown();
                }
            }
        }
    }
}
