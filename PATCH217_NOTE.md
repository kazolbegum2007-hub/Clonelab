# Patch217 (includes Patch166-216)
Audit of 216: zzbi proven in log (hooked=15). Bug: variant
names zzbj/zzbh may be unrelated classes; hooking them with
0 fused methods recorded FAILED -> gate would block clone.
Fix: early hook only if fused methods present, else skip
marker Patch217.LocationEarly, no FAILED. Factory fallback
unchanged (real concrete with 0 methods still FAILED).
Remaining: SettingsClient/checkLocationSettings not hooked
(no safe response construction); libalog SIGSEGV unchanged.
