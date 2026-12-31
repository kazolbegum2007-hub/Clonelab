# Patch171 (includes Patch166+167+168+169+170)

- Bluetooth adapter MAC: already derived from the CURRENT
  profile Wi-Fi MAC (last octet +1, combo-chip style), so
  changing/regenerating the profile changes the Bluetooth MAC
  the clone receives; the 02:00 placeholder only remains as an
  exception fallback. Persona check now reports the derived
  adapter address instead of asserting the placeholder constant.
- Unknown file/path blocks are caught individually: BlackboxScope
  blocked/symlink, redirect-target and ProcSys.blocked markers
  now carry the exact path, so each unknown /proc//sys key and
  each blocked path is its own counted diagnostics line instead
  of one anonymous aggregate.
Compile/device test: UNVERIFIED in authoring environment.
