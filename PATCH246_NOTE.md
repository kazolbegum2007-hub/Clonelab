# Patch246 (cumulative 241-246)
Research-based: Chromium quota DB is Default/WebStorage/QuotaManager;
Patch245 checked Default/QuotaManager only (confirmed bug).
- QuotaState/Quarantine correct modern+legacy paths, flag v2,
  rename-only, clone-stopped, symlink guards, partial-retry,
  healthy-recreated DB never renamed.
- Default/WebStorage pre-created at bind; Patch246.DataDir marker.
- InterceptEntry/InterceptTiming (nanoTime, capped) splits
  callback stall from network stall.
- Persist probe (SPA origin only, write-once) + keyword bypass.
- HookAudit dedup narrow allowlist for value-change markers.
5 audit passes + re-audit; bugs found and fixed each pass.
Compile/device UNVERIFIED.
Test: build, clone fully stopped then open, login, income page,
leave error 40s, export. Read wsQuota, Idb ok/err, ApiStatus,
InterceptEntry vs Timing, lsPrevSec after restart.
