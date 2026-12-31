# Patch179 (includes Patch166-178)
Renderer white-screen fix (diagnostics __15): Chromium
sandbox proc_util opens own /proc/self/fd at renderer
startup; Patch163 default-deny ENOENT aborted the renderer
(SIGTRAP, page never paints). Own-process /proc/self/fd[/n],
/proc/<pid>/fd[/n] and exe now pass; all other unknown
/proc//sys still sink. MD audit: renderer rendered before
default-deny (CHANGES_BN Patch105 era), no ready solution
in repo notes for proc_util.
Compile/device test: UNVERIFIED in authoring environment.
