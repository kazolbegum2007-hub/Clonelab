# Patch 114 Delivery Note (2026-12-19)

Cumulative on Patch 113. One combined zip, changed/new files only, unzip at repo root. Signing keystore/build.gradle untouched — install OVER 113 without uninstall is the signing proof; profile/data must survive.

## Items
1. Scan BSSID + Bluetooth bonded MAC + Cafe/Guest scan SSIDs now per-profile seeded (Android ID + model). Unset Android ID keeps exact old values; set ID re-rolls once on upgrade. Diagnostics display seeds Android ID (display=delivery).
2. Early SSID guard: before profile load, NetworkCapabilities transport WifiInfo is nulled instead of derived XX-Home SSID.
3. FGS fix: MainKeepAliveService + DaemonService startForeground() in onCreate, stopSelf() on failure.
4. Cold-start lighten: watchdog arming/link deferred 30s grace (WorkManager enqueue is inside CloneSessionWatchdog.arm, so deferring arm defers enqueue past first frame).
5. Crash recorder: handler in attachBaseContext, writes stack to filesDir/diagnostics/crash-recorder.log, always chains.
6. Tee: Diagnostics ON => diary pause not effective (crash evidence preserved during clone).
7. package.conf/uid.conf read via AtomicFile.openRead with old-read fallback.
8. One-tap Stop: small red corner button on clone app tiles only while running, tap stops immediately (no confirmation), tile tap launches as before, no polling (refresh on resume/list/launch/stop).

## Audit
Independent adversarial audit PASS, no blockers. Scans: XML well-formed, brace/paren balanced, no post-1.4 Kotlin APIs, keystore + build.gradle byte-identical to 113.
NOT compiled in VM, NOT phone-tested — GitHub Actions green is compile proof.

## Phone test
1. Actions green -> install APK OVER 113, NO uninstall -> profile/Mako/data preserved? (signing proof)
2. Mako tile: launch Mako -> back to CloneLab -> red stop button visible on Mako only -> tap it -> toast, button gone, Mako actually stopped (message does not arrive / reopen is fresh) -> tap tile -> launches/enters as before.
3. Module ON call+video, hang up, immediate re-call. Task page opens.
4. Force-stop CloneLab -> reopen -> wait 30-60s -> Mako opens (cold-start kill check).
5. Diagnostics: scan BSSID/BT MAC changed vs 113 export, no XX-Home SSID, identity display matches.

## NOT_DONE / notes
- Early-holder-load root fix still separate (other early paths can derive empty-holder values).
- SharedUserSetting/BUserManagerService conf reads same torn-write bug, untouched.
- crash-recorder.log not yet included in Diagnostics export.
- Stop button state refreshes on resume/stop only (no polling by design).
