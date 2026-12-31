# Patch187 (includes Patch166-186)
Instrumentation refinement: per-category sampled marker
(proc/fdinfo/task/fd/exe/other, first 2 each per process).
Patch186 marker proved /proc/<pid>/task and task/<tid>/stat
are opened; sampling hid other categories.
Checklist: new names defined once, anchor unique,
brace/paren balance 0.
