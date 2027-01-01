# Patch233 (includes Patch166-232)
Audit of Patch232 native DNS: relink logic, ownership
(freeaddrinfo), canonname move, >256 abort, errno restore,
marker sampling verified correct. Hardening only:
null out-param guard, explicit ai_family hint respected,
marker exception-proof + ASCII-sanitized host (no throw
across C caller, no invalid UTF-8 to NewStringUTF).
