# Patch 116 Delivery Note (2026-12-19)

Cumulative on Patch 115. One combined zip, changed/new files only, unzip at repo root. Signing keystore/build.gradle byte-identical to 115 — install OVER 115 without uninstall, profile/data must survive.
Built under user safety gate (approved 2026-12-19 22:39 +06): each item code-read first, unsafe parts dropped/narrowed (listed below).
NOT compiled in VM, NOT phone-tested — GitHub Actions green is compile proof.
Context: Patch 115 on vivo Y17s, only Mako+vcam running, two ANR main-thread freezes in long sessions. This patch removes own-code burdens found in the audit; it does NOT guarantee the freezes stop (core load is Mako/Flutter/Agora RAM+CPU).

## Items (all fail-open; call/video/Task paths untouched; identity values unchanged)
1. Property gate (BActivityThread): isPatch110PropertyKey no longer rebuilds ~90 concatenated strings + 2 arrays on EVERY SystemProperties read. The 104-key set is built once at class load with the same generation loops and exact-key list; lookup is one HashSet.contains. Plus cheap prefix gates: fakeIdentityProperty returns null immediately for non-"ro." keys, fakeOperatorProperty for non-"gsm." keys (every answered key starts with those prefixes — verified by script: old set == new set, 104 keys, identity 15 + lcd all ro., operator 6 all gsm.). Every key returns the identical value as 115, including null.
2. LiveTrace async writer (LiveTrace + LogsActivity): record() no longer opens/writes/closes live-trace.log synchronously on the caller's thread (could be the clone main thread). Lines go to a bounded queue (2048) drained FIFO by one daemon writer thread per process, started on first recorded line (tracing OFF = no thread), one file open per batch (cap 256), same 2 MB rotation/header. Caller never blocks: full queue drops the line, counts it, next batch writes a "# Patch116 async writer dropped N lines" marker. flush(500ms) before the export/refresh read drains this process queue. Single writer also removes the old multi-thread append/rotation race.
3. Slog gate (Slog + LiveTrace): VERBOSE/DEBUG print only while live tracing is ON (LiveTrace pushes its flag into Slog on refresh/toggle; Slog itself has no new dependency, one volatile read). INFO/WARN/ERROR never gated — CrashHandler logs at ERROR and always prints. Saves the logd write + tee scan for per-call chatter (getService, account-proxy "call", "Hook in:"); the caller's message string is still built before the call.
4. Session-age warning (AppsFragment + strings): first-seen-running stamp per clone at the existing one-shot refresh points only — no polling, no handler, no auto-kill. At 20+ minutes the call-mode bar appends "X has been running N+ min. Long sessions can freeze: tap its red Stop button, then reopen it." Age is a lower bound (first seen by this screen); UI-process recreation understates it, never overstates.

## Dropped / narrowed at safety gate
- HookAudit async: NOT done. Its writeLine is deduped (first-seen/source-change only), so it is low-frequency; making proof lines droppable under queue overload was not worth it. LiveTrace (every call) was the synchronous-write risk.
- Slog INFO/WARN/ERROR gating: dropped — crash/failure-critical lines must always print. Only v/d gated.
- Slog gate flag source: the Bcore-visible flag is the LiveTrace flag file; the Settings Diagnostics master toggle is app-module SharedPreferences and not safely readable from clone processes. Consequence: Diagnostics ON + LiveTrace OFF diary loses v/d lines it had before; turn LiveTrace ON to get them back.
- Session-age true process start time: dropped — RunningAppProcessInfo carries no start time and /proc parsing was not worth the truth risk. First-seen lower bound shipped instead. No background toast/handler: warning shows on the Apps screen bar at existing refresh points (returning from the clone is exactly when it matters).
- Cross-process LiveTrace flush: impossible from the host; clone queues drain in milliseconds, but stop-clone-then-export in the same second can miss the last queued lines. A line queued in a clone across a stop/start trace toggle can land in the new trace file.

## Audit
Scans: see delivery report (XML well-formed, brace/paren balance vs 115, no post-1.4 Kotlin APIs in changed .kt, no new Android APIs — SystemClock.elapsedRealtime is public bootclasspath since API 1, java.util.concurrent is JDK, strings.xml new string has no apostrophe, keystore + build.gradle byte-identical to 115). Property-set equivalence proven by script (104 == 104, no diff).

## Phone test
1. Actions green -> install APK OVER 115, NO uninstall -> profile/Mako/data preserved.
2. Launch Mako, use 2-3 min, back to CloneLab -> red Stop shows, call-mode bar normal (no age warning yet).
3. Module ON call+video, hang up, immediate re-call. Task page opens. (Identity unchanged: profile model/operator still shown in clone.)
4. Diagnostics: turn LiveTrace ON, open Mako 1 min, back, Stop live trace, Refresh/Export -> live-trace lines present, newest last lines included; no "dropped" marker expected in normal use.
5. Long session: leave Mako running 20+ min, back to CloneLab -> bar shows "Mako has been running 20+ min..." -> red Stop -> reopen Mako fresh.
6. Freeze watch: normal browsing session; note any ANR and session length (this patch reduces own-code load; it does not promise no freeze).

## NOT_DONE
- HookAudit writeLine still synchronous (deduped, low-frequency — deliberate).
- Diagnostics ON + LiveTrace OFF: diary has no Slog v/d lines (by design, item 3).
- Session age is first-seen lower bound, warning only on Apps screen, no background alert, no auto-kill.
- No cross-process trace flush; last-second export can miss queued clone lines.
- ANR root cause (Mako/Flutter/Agora RAM+CPU) not fixed; vcam burdens are Fix 22 scope, separate zip.
