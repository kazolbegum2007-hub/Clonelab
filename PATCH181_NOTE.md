# Patch181 (includes Patch166-180)
Renderer proc_util root cause, verified against Chromium
source: ProcUtil::OpenProc() opens "/proc/" itself
(OpenDirectory), line ~39 CHECK. Patch179/180 exempted
/proc/self/fd and exe but not "/proc" itself, so the abort
persisted (diagnostics __17). Both Java IOCore and native
IO.cpp now exempt canonical "/proc" directory open.
Unknown /proc/<key> still sinks.
Compile/device test: UNVERIFIED in authoring environment.
