# Patch230 (includes Patch166-229)
Thorough line audit 229. Bugs fixed: (1) isEmptyLevelDb
allowed any unknown file and .log<=4096 under 32K cap;
a small .log can hold a login put and unknown files are
not scaffolding - replace deleted them. Now known names
only, .log must parse as zero WriteBatch entries, any
uncertainty keeps. (2) sameTree identical-through-symlink
blessed virtual symlink storage; now false. (3)
levelDbHasData counted dirs/symlinks named .ldb/.log;
now regular non-symlink files only.
