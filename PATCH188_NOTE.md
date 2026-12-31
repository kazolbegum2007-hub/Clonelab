# Patch188 (includes Patch166-187)
Close unneeded exemptions with marker evidence (log __20):
Patch187 per-category markers showed only /proc (kind0)
and task (kind2, incl task/<tid>/stat) exercised. fd,
fdinfo and exe-open exemptions closed in both Java IOCore
and native IO.cpp. Kept: /proc, task, exe readlink
(Patch177a), crashpad exec (177b, necessity unproven,
failure mode was main crash), LiveTrace thread fix.
Marker stays for one more verification log.
Checklist: anchors unique, brace/paren balance 0 both files.
