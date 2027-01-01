# Patch218 (includes Patch166-217)
Log 21:36: internal.location.zzbi early-hooked hooked=15,
crash persisted same ApiException17 stack. Failing Task is
SettingsClient.checkLocationSettings, not fused.
Hook getSettingsClient factory + concrete checkLocationSettings,
completed Task all-present response, GMS not called.
Marker Patch218.LocationSettings.
