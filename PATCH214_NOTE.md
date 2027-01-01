# Patch214 (includes Patch166-213)
Cause: FusedLocationProviderClient GMS bind unavailable in clone
(fake gms/vending signatures, same root as Patch71 GAID) ->
ApiException 17 API_UNAVAILABLE; Mako getResult() unhandled -> crash.
No location hook existed before; profile location only fed
LocationManager path, not GMS fused client.
Fix: hook getLastLocation/getCurrentLocation -> completed Task
with profile Location (effective lat/lon) or null if unset;
request/remove/flush/mock -> completed Task null. GMS never
called, no real location. Marker Patch214.Location.
