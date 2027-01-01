# Patch215 (includes Patch166-214)
Patch214 FAILED: FusedLocationProviderClient abstract,
Pine cannot hook abstract methods -> gate blocked.
Fix: hook LocationServices.getFusedLocationProviderClient
factory; on creation hook concrete client methods
(getLastLocation etc) -> profile Location or null Task.
Markers Patch215.LocationInstall (install success/fail
reason, concrete class+count) and Patch215.Location.
