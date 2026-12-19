# Patch 119 Delivery Note (2026-12-20)

Cumulative on Patch 118. One combined zip, changed/new files only, unzip at repo root. Signing keystore/build.gradle byte-identical to 118 — install OVER 118 without uninstall, profile/data must survive.
Built under user safety gate (approved 2026-12-20 02:31 +06, switch design 02:32): each item code-read first, unsafe parts dropped/narrowed below. vcam untouched (no vcam change proven needed; separate zip rule kept).
NOT compiled in VM, NOT phone-tested — GitHub Actions green is compile proof.
Context: Patch 118 watchdog proved main thread parks on WorkManager init future in Mako background_downloader while WM.task-* reconciles WorkDatabase. Old profile cold stall ~42 s; new profile 6-13 s smooth but growing. Accumulated WorkSpec/task records inferred. User1 persona broken 15/19 (stored Redmi/hi-IN UA + Asia/Kolkata beside SM-A546B/BD).

## Switch (user design, one patch, both modes)
Settings → Diagnostics category: "Auto-clean: আসল clean (ON) / শুধু নাম বদল (OFF)", default OFF, persists, no restart.
- OFF (rename-only): before launch, only when clone proven stopped, first run with a large WorkDB (≥256 KB or ≥100 WorkSpec rows) renames androidx.work.workdb* to .patch119.bak (recoverable A/B) + marker file. Small WorkDB: marker only. Later launches: log only, delete NOTHING.
- ON (real clean): before launch, only when clone proven stopped, prune ALL terminal (SUCCEEDED/FAILED/CANCELLED) WorkSpec rows regardless of age (revised 2026-12-20 02:43: accumulation within 1 day, 7-day threshold useless) + their tag/name/progress/dependency/system-id rows, and internal cache/ (files >1h deleted, then oldest-first to 20 MB cap, never <10min). Every action logged PATCH119 with mode.
- Restore quarantine: stop clone, delete fresh androidx.work.workdb*, rename .patch119.bak files back, KEEP patch119-autoclean.marker in databases/ (state=quarantined prevents re-quarantine; delete it only if you deliberately want quarantine to run again).
- NEVER touched: shared_prefs (login/token), files/, no_backup, app_webview cookies, code_cache, external cache, any DB except androidx.work.workdb, ENQUEUED/RUNNING/BLOCKED work. Fail-open: running-or-unknown clone = skip; any clean failure logs and launch proceeds.

## Persona fix (user1 15/19)
Root cause proven: country change IN→BD re-rolled device block/subscription but stranded old-country auto timezone + auto UA (fill-only-empty + UA never re-rolled in that path); runtime stale-UA check required model AND build id to already match, so divergent UA served verbatim. ro.build.id UP1A is SM-A546B row's own ID, not a leak.
1. Prevention (UserProfileActivity.applyCountryDefaults): timezone/language still equal to old country table default follow new country; auto-shape/blank UA regenerates after device re-roll. Hand-set values kept.
2. Runtime belt (VirtualUserSettings.isStaleDivergentAutoUserAgent): auto-skeleton UA naming another table model/build id or another country token re-derives coherent UA. Free-text hand UA kept. User0 tokens all match — untouched.
3. Existing-profile cluster auto-repair (VirtualProfileStore.getSettings, Patch 112 precedent): only full cluster (profile country C, stored timezone = table TZ of other country O, auto UA lang-country O + model mismatch) rewrites timezone to C and removes stored UA. Language/build id untouched. Lone timezone difference never touched.

## Diagnostics inventory
Export gains "PATCH119 DATA INVENTORY / AUTO-CLEAN": per user/package subdir file counts+bytes, WorkDB bytes/rows/terminal, quarantine .bak presence, marker line. Read-only, sizes/counts only, bounded scan, no contents.

## Dropped / narrowed at safety gate
- Deleting WorkDB outright: DROPPED — rename quarantine instead (recoverable).
- Pruning ENQUEUED/RUNNING/BLOCKED: DROPPED — never touched. Recent terminal rows: originally kept (7d), revised 2026-12-20 to prune all terminal regardless of age per user (1-day accumulation); finished-work history only, active work untouched.
- Cache external/code_cache, files/, shared_prefs, NIM DB: never touched.
- Single-field persona auto-repair (timezone alone): DROPPED — cluster-gated only.
- vcam change: none proven needed.

## Phone test
1. Actions green → install OVER 118, NO uninstall. Switch stays OFF first.
2. Old profile (user 0): Stop Mako, cold-open, time it (before ~42 s stall). Login/chat intact? Diagnostics export: PATCH119 inventory + marker/quarantine lines, mode=rename-only in app log.
3. New profile (user 1): open profile/persona check — expect timezone Asia/Dhaka, UA SM-A546B/en-BD coherent (cluster repair + runtime belt), persona toward 19/19. Call + immediate re-call, Task page.
4. After log review: flip switch ON, Stop clone, cold-open again — mode=real-clean(switch ON), prune/cache counts logged, login/chat intact.
5. Anything wrong: switch OFF; quarantine restore per above; report time + export + mylog.

## NOT_DONE
- Plugin synchronous WorkManager-init design itself not fixed; new profile cold 6-13 s floor remains.
- Quarantine pending downloads in renamed WorkDB do not run until restored (by design A/B; terminal history only matters for reconcile cost — verify no needed pending download before relying on it).
- NOT compiled in VM, NOT phone-tested.
