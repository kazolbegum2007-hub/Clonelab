# Patch209 (includes Patch166-208)
1. isDenyListedProperty hot path: static prefix table +
   bounded (512, clear) result cache. Same exemptions,
   prefixes, exact keys - results identical, no per-call
   array allocation. Chamet/Matemet startup CPU.
2. Patch209.Activity markers: create-start/create-done/
   resume-start/resume-done with activity class. Marker
   only, no behavior change. Black-screen diagnosis.
3. Qingshu Firebase: hook declared getToken/
   blockingGetToken and getAppInstanceId variants (any
   visibility/params, hierarchy), result by return type,
   fail-closed empty on error. Class absent = SKIPPED,
   no method = FAILED (gate blocks, no fake success).
   Marker Patch209.Firebase lists hooked methods.
Compile/device UNVERIFIED.
