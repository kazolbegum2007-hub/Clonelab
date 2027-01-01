# Patch216 (includes Patch166-215)
Location timing: concrete zzbi (variants) resolved and hooked
early at install, before factory call; factory hook retained
fallback. Marker Patch216.LocationEarly class/timing.
libalog SIGSEGV (appender_open, SEGV_ACCERR tagged fault addr,
also 11:59 pre-existing): native logger mmap/file issue,
no safe Java fix identified; marker-only investigation,
not changed to avoid breaking.
