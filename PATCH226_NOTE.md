# Patch226 (includes Patch166-225)
Audit of 225 fixes: removal abort returns -1 not success;
virtual symlink never written through; orphan SQLite WAL
kept as conflict; identical DB requires identical companions;
non-empty small LevelDB legacy kept as conflict; cookie
flush in finally on pause/stop.
Remaining known: TOCTOU/stale-record gating, merge under
process lock latency, LWW diverged-file loss (conflict-kept
legacy is safe default in most paths).
