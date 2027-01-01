# Patch229 (includes Patch166-228)
Line audit 228 + surrounding merge methods. 228 diff itself
correct. Bugs fixed: (1) SQLite companion skipped whenever
main file existed, even empty/corrupt/non-DB main merging as
regular file - non-empty WAL/journal could be deleted with
legacy root; now skip only for real SQLite main, else orphan
rules (conflict-kept). (2) Replace deleted/overwrote
unprobed non-empty virtual WAL/journal beside absent/empty
main; now conflict, both trees untouched (probed empty-
schema virtual unchanged). (3) isEmptyLevelDb allowed
subdir/symlink/FIFO in virtual unit under size cap, replace
deleted it; now regular non-symlink files only, empty
.ldb/.sst allowed. (4) Scaffolding CURRENT/LOCK any size
superseded; now CURRENT<=4096, LOCK==0. (5) Staged copies
verified by size only; now hash/tree compare before replace.
