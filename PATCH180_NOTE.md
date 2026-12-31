# Patch180 (includes Patch166-179)
Native mirror of Patch179: IO.cpp default-deny now also
exempts own /proc/self/fd[/n], /proc/<pid>/fd[/n], exe.
Patch179 fixed only Java IOCore; renderer opens are native,
so proc_util abort persisted (diagnostics __16).
Compile/device test: UNVERIFIED in authoring environment.
