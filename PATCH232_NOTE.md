# Patch232 (includes Patch166-231)
Root cause (log __19): API host resolves IPv4+IPv6, IPv6
connect errno101 (ENETUNREACH) repeated, caller burns full
30000ms WebView API timeout instead of prompt IPv4 fallback;
user/info never returns, so CookieNames none / no
localStorage auth. "indexeddb prevented" is app JS log.
Fix (NativeIOHook.cpp my_getaddrinfo): safer REORDER, not
filter. Dual-stack success result stable-partitioned
IPv4-first by relinking ai_next only; IPv6 retained as
fallback, v6-only/v4-only/explicit-family/already-v4-first
untouched, failure results untouched. No alloc/free: every
bionic node reachable exactly once, nullptr-terminated, so
freeaddrinfo frees exactly what getaddrinfo allocated (no
leak/double-free); ai_canonname moved (donor nulled) to new
head if needed. >256-node list aborts before relinking.
Marker: Patch232.Ipv4First <host> v4=N v6=M, sampled
1/sec/host export-visible native trace (NativeIO.getaddrinfo
NATIVE-FAKE), only on actual relink; reorder itself is
unconditional (traceGate gates only the line). Scope: GOT-
hooked getaddrinfo callers only — if marker absent and
timeout persists, resolver bypasses hook (system
WebView/libcore) and is next target. Host ASan/UBSan test
of extracted helper passed (stable order, canonname,
free counts, no-ops, >256 abort); device/build unverified.
