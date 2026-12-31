# Patch182 (includes Patch166-181)
Renderer sandbox next blockers exempted before device test
(full audit 2026-12-31): own /proc/self/task[/tid],
/proc/<pid>/task[/tid] (Chromium ThreadHelpers single-
thread check via openat on /proc fd) and fdinfo[/n], both
Java IOCore and native IO.cpp. Own-process info only;
unknown /proc keys still sink. Stale Patch179 comment
corrected (root cause was /proc/ itself).
Compile/device test: UNVERIFIED in authoring environment.
