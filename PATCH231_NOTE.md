# Patch231 (includes Patch166-230)
Exhaustive audit, two parallel line audits + own.
Fixed: log parser CRC32C/block-boundary/exact batch;
small .log/unknown/.dbtmp has-data; scaffolding proven
empty; dstEmpty unreadable not empty; copyTree FIFO/
dst-symlink/tmp leak; deletePrefixed per-child;
sameContent/dirSize symlink; LevelDB detection strict;
deleteDir link-check fail-closed; sqlite companion
type/symlink gates, checked stale delete, regular path
never replaces DB main with companions, header exact,
meta/sqlite_ table filter, per-root isolation, legacy
root dir + same-path guard, tmp leftover supersede.
Remaining known: both-rows/unreadable DB conflict-keep
(intentional), LWW regular files, partial rename crash
window (legacy kept).
