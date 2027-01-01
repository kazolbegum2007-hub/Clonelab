# Patch227 (includes Patch166-226)
Re-audit 226: -shm volatile, excluded from identical-set
check (was permanent conflict); zero-length orphan companion
superseded; LevelDB scaffolding-only (CURRENT/MANIFEST/LOCK,
empty .log) superseded instead of permanent conflict.
Non-empty WAL/journal/.log still conflict-kept, never deleted.
