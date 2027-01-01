# Patch211 (includes Patch166-210)
Firebase hook FAILED on Mako Patch210 (20:24 gate blocked):
class present, no declared getToken/getAppInstanceId
(obfuscated Firebase build), Patch209 exact-name only.
Fix: enumerate all declared methods, marker
Patch211.FirebaseMethods lists names/signatures (no values),
hook exact-name, token/instanceid-hint, and obfuscated
no-arg Task<String> variants; single raw-Task no-arg only
when unambiguous. No candidate = SKIPPED with evidence
list, gate passes. Legacy FirebaseInstanceId same path.
Compile/device UNVERIFIED.
