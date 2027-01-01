# Patch228 (includes Patch166-227)
Line audit 227: scaffolding check accepted directories/
symlinks named MANIFEST*/LOCK (hidden data could be
deleted) - now regular non-symlink files only, MANIFEST
must be MANIFEST-<digits>, LevelDB LOG/LOG.old allowed
(was permanent conflict). Orphan -shm superseded (volatile,
was permanent conflict); empty orphan only regular file.
