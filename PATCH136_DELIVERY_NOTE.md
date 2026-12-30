# Patch 136 — delivery note

Cumulative over Patch 129–135, root-ready (unzip at repo root, no wrapper), uninstall not needed.

Steps 1–14 + audit bug fixes: location OFF never real GPS/cell; media/documents/downloads query empty and non-query ops blocked except picker-granted file; GAID/GSF fail-closed; gate honest inner results, strict 30 + conditional 5 critical, secondary warning; profile-change wipe confirm incl. GMS/WebView; Keystore alias filter (full prefix NOT_DONE); unknown identity method log-only; getprop Java fail-closed; GPU Java renderer generic; blackbox path scope narrowed with .. / alias escape blocked.

Verified in code/harness only. Compile proof = GitHub Actions green; phone proof pending: launch, login, Task, call + re-call, picker, profile save.
Known limits: public IP/DNS without VPN, WebView real version, /proc/self/maps, native syscall/exec, Vulkan/native GPU, legacy KeyStore keys, signing key in repo + debuggable build.
