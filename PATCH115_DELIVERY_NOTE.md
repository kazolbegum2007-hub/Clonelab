# Patch 115 Delivery Note (2026-12-19)

Cumulative on Patch 114. One combined zip, changed/new files only, unzip at repo root. Signing keystore/build.gradle byte-identical to 114 — install OVER 114 without uninstall, profile/data must survive.
Built under user safety gate (2026-12-19 20:50 +06): each item code-read first, unsafe parts dropped (listed below).
NOT compiled in VM, NOT phone-tested — GitHub Actions green is compile proof.

## Items (all fail-open; call/video/Task paths untouched)
1. Stop resurrection: killPackageAsUser stopService(ProxyService$PN) before killProcess (AMS record removed, no sticky restart scheduled) + remembered slot so a second Stop cancels a pending restart (only while slot unowned). ProxyService null-intent sticky restart: stopSelf(startId) + START_NOT_STICKY; non-null starts keep START_STICKY (Patch 95).
2. Tee stuck/duplication: per-attempt heartbeat grace stamp (restart attempts no longer inherit stale lastSeen and get destroyed mid-dump); restart attempts tail-start logcat -T 500 (first attempt keeps full crash backfill; zero-line tail falls back to plain command); watermark dedupe seeded from diary tail (kept lines older than last written skipped, heartbeat bookkeeping before skip). Patch 114 rule preserved: Diagnostics ON => clone-foreground pause not effective.
3. Early-DNS guard: before profile load, empty-holder gateway 192.168.173.1 no longer appended to DNS in fake/synthetic LinkProperties or Patch111 getDnsServers getter. Real DNS stays first untouched (Patch 94, WebView). Link address/route early derivation unchanged (returning real would leak, returning null could break connectivity).
4. File.exists/isDirectory/isFile fast-path: paths outside /data/user/ and /storage/emulated/ skip rewrite check (provably unchanged result); NO result caching. Pine handleCall log bookkeeping skipped for those three methods even with diagnostics ON (install proven by HookHealth); other methods keep Patch 104 throttled logging.
5. Call mode / resident warning: bar above tiles while a clone of this user runs (same one-shot snapshot as red stop buttons, no polling, count only, no RAM measurement). Keeps last-opened clone, one-tap stops others of this user; button disabled until a clone is opened from this screen, so it never guesses the call clone.
6. Cold-start diary timestamps: COLD_START stage=attach/appManager/onCreate durations (elapsedRealtime) in AppLogger diary, every process (pid on line).

## Dropped / deferred at safety gate
- File.exists result caching: dropped — would change semantics (file created between calls).
- Early LinkProperties null/real return: dropped — null risks connectivity/WebView, real leaks real IP. DNS-only guard shipped.
- Removing START_STICKY globally: dropped — Patch 95 keep-alive for unintentional kills preserved.
- Call-mode keep-target guessing / cross-user stop: dropped — same-user only, keep = last opened here.
- RAM measurement for resident warning: dropped — count only, truthful and cheap.

## Audit
Independent adversarial diff audit vs 114: no blockers. Scans: XML well-formed (layout+strings), brace balance 0 all changed files, paren delta identical to 114 (pre-existing string/comment counts), no post-1.4 Kotlin APIs in changed .kt, no new hidden APIs (stopSelf(int)/stopService/SystemClock/RandomAccessFile are public bootclasspath), strings.xml added strings have no apostrophes, keystore + build.gradle (root/app/Bcore) byte-identical to 114.

## Phone test
1. Actions green -> install APK OVER 114, NO uninstall -> profile/Mako/data preserved.
2. Launch Mako -> back -> red Stop once -> wait 5s -> Mako stays stopped (no resurrection, message does not arrive) -> tap tile -> fresh launch works.
3. Module ON call+video, hang up, immediate re-call. Task page opens.
4. Launch Mako + another clone -> back to CloneLab -> bar shows 2 running, keeps last opened -> Stop others -> other stopped, kept clone still opens/enters.
5. Diagnostics ON -> use clone, export -> diary has no duplicated blocks, heartbeat lines continue, COLD_START stage lines present, first getLinkProperties dns has no 192.168.173.1.
6. Force-stop CloneLab -> reopen -> Mako opens (cold-start check).

## NOT_DONE
- Early link address/route still empty-holder derived before profile load (DNS only fixed).
- killAllProcesses/killAllByPackageName not given stopService treatment (Stop path only).
- Call mode same-user only; other profiles not counted/stopped.
- Tee watermark year-rollover edge: one restart window may dedupe wrongly (diagnostics only).
- Cold-start freeze root cause not fixed; item 6 only instruments it.
