# Patch 117 Delivery Note (2026-12-20)

Cumulative on Patch 116. One combined zip, changed/new files only, unzip at repo root. Signing keystore/build.gradle byte-identical to 116 — install OVER 116 without uninstall, profile/data must survive.
Built under user safety gate (approved 2026-12-20): each item code-read first, unsafe parts dropped/narrowed (listed below). Identity/profile serving values unchanged; Patch 116 property gate (104-key set) untouched.
NOT compiled in VM, NOT phone-tested — GitHub Actions green is compile proof.
Context: Patch 116 on vivo Y17s, ANR main-thread freezes 6.5-7.5 s, cold display 39-52 s, and one proven vcam FATAL NPE (2026-12-19 23:48). This patch fixes the FATAL, removes own-code load during clone foreground, and instruments so the next log answers where the main thread sticks and where cold time goes. It does NOT promise the freezes stop (core load is Mako/Flutter/Agora RAM+CPU).

## Items (all fail-open; call/video/Task paths untouched; identity values unchanged)
1. FATAL NPE fix (PendingTargetIntents + ProxyActivityRecord + HCallbackProxy): stash TTL 60 s -> 10 min, and an expired-but-present entry is now served stale (UUID token is never reused, so it is still the exact target Intent) instead of returning null. On a true stash-miss, ProxyActivityRecord synthesizes a bare component Intent for the activity named in the stub record (extras lost, activity launches) and logs "Patch117 stash-miss" at WARN. HCallbackProxy additionally refuses to ever write a null intent into LaunchActivityItem/ActivityClientRecord (leaves the proxy intent, degraded not fatal) and synthesizes when getLaunchIntentForPackage returns null. Root cause was: launch transaction arriving >60 s after stash under cold/ANR pressure -> null mTarget -> framework LaunchActivityItem.hashCode NPE.
2. ANR watchdog (new Bcore Patch117Watchdog, armed in BActivityThread.initProcess, before bind): main-looper heartbeat stamp 1/s, one below-normal-priority daemon thread checks age every 500 ms; at ~2 s and ~4 s stall it dumps the main thread stack (same stack twice = blocked, changing = CPU-busy) plus a recovery line with total stall. Dumps write DIRECTLY to filesDir/diagnostics/patch117-anr.log (512 KB rotation) and to logcat ERROR as "Patch117 ANR-WATCHDOG", so the tee pause (item 3) cannot lose them; Diagnostics export gains a PATCH117 ANR WATCHDOG section. Gated by the Settings Diagnostics toggle via flag file filesDir/diagnostics/patch117.enabled (app module syncs it on main start + toggle change; absent file = ON fail-open, explicit "0" = OFF; re-read every 10 s, so toggling mid-session arms/disarms within ~10 s).
3. Tee pause even with Diagnostics ON (LogcatTee, reverses Patch 114 item 6): the existing pause toggle (default ON) now pauses the logcat tee scan while a clone is foreground even during a Diagnostics session — that scan is own-code load exactly when freezes happen. The crash window is still captured: watchdog file (item 2) + mylog full logcat. Diary loses only clone-foreground lines; turn the pause toggle off in Settings for a full diary. Pine debug reduction: throttled handleCall/Pine.log summary lines now every 10,000 calls (was 1,000); first-occurrence proof lines unchanged, hooks untouched.
4. Cheap instrumentation (all "Patch117" prefixed, Diagnostics-gated, fail-open): cold-start stage marks initProcess / bind-start / hooks-installed / makeApplication-start / providers-installed / app-onCreate-done / launch-swap:<activity> / renderer-service:<name>, each with elapsed + deltaFromFirstMs (logcat INFO + watchdog file); session sampler every 60 s into the watchdog file only (own-process PSS, Java heap, thread count, /proc/self/stat CPU-tick delta).

## Dropped / narrowed at safety gate
- Davey/skipped-frame correlation: NOT done. Reading it needs a Choreographer/frame hook inside the guest — per-frame own code in the exact hot path being measured, for data the watchdog stall dump already brackets. Correlate by wallMs against mylog Davey lines instead.
- Call timing summary: NOT done. CloneLab cannot see Agora join/leave safely from outside the guest; guessing from surface/service events would produce untruthful lines.
- System "Displayed" timestamp: not reachable from clone code; launch-swap mark + mylog Displayed line bracket the guest-side gap by wallMs.
- Pine per-call bookkeeping sampling (skip the ConcurrentHashMap count on most calls): dropped — it would delay/lose first-occurrence proof lines; the 10x summary reduction + tee pause already cut the logd/tee load, and bookkeeping is one map lookup + synchronized increment only while Pine debug (LiveTrace) is ON.
- Watchdog in host/:black processes: not armed — the freezes are in the guest process; host main-thread stalls would be a different investigation and extra always-on threads.
- Tee pause during background call (clone not foreground): not added — foreground check is the proven Patch 107 mechanism; widening it risks pausing the diary when no clone is actually in use. A background-call session still gets watchdog stacks.

## Audit
Scans: see delivery report (brace/paren balance on changed files, no post-1.4 Kotlin APIs in changed .kt, no new hidden APIs — Debug.getPss/SystemClock/Looper/Handler are public bootclasspath, strings.xml untouched, keystore + build.gradle byte-identical to 116, property-gate code untouched).

## Phone test
1. Actions green -> install APK OVER 116, NO uninstall -> profile/Mako/data preserved.
2. Settings: Diagnostics ON (this arms the watchdog; tee-pause toggle stays ON/default). Open Mako cold, use normally, make a call + immediate re-call, open Task page. Identity unchanged.
3. If a freeze happens: note the clock time, wait for recovery (do not force-stop immediately if avoidable), then CloneLab -> Diagnostics -> Export. The PATCH117 section must show ANR-WATCHDOG 2s/4s stacks + recovered stallMs; COLD lines show stage deltas; SAMPLE lines show PSS growth. Send export + mylog.
4. No freeze: export anyway once — COLD stage deltas + SAMPLE lines are the cold-start evidence; diary should show the "Patch117 logcat tee paused" line and no clone-foreground diary lines (expected now).
5. Regression watch: any "Patch117 stash-miss" / "stale pending target" / "mTarget null" line in mylog = item 1 fired; report it with the time. App must still open (that is the fix working, not a new bug).

## NOT_DONE
- ANR root cause (Mako/Flutter/Agora RAM+CPU) not fixed; this patch captures the stack and removes own-code load.
- Davey/skipped correlation, call timing, Displayed timestamp: see dropped list.
- Watchdog gated by Diagnostics toggle: a freeze with Diagnostics OFF records no stack (by design; turn it ON before test sessions).
- Multiple clone processes append to one watchdog file; pid/pkg/process on every line separates them, but simultaneous dumps can interleave at block level.
- Tee diary no longer contains clone-foreground lines while the pause toggle is ON, even with Diagnostics ON (deliberate, item 3).
