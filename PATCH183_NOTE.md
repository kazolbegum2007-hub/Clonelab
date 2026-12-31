# Patch183 (includes Patch166-182)
Main-clone SIGABRT fix (diagnostics __17 21:58, twice):
LiveTrace writer thread -> getFilesDir -> OsStub ->
IOCore.redirectCanonical -> isHostCodeCaller ->
Thread.getStackTrace() aborted ART inside WalkStack
(Pine-hooked frames). CloneLab-* named threads now answer
host-code immediately, no stack walk. Other callers keep
the existing walk.
Compile/device test: UNVERIFIED in authoring environment.
