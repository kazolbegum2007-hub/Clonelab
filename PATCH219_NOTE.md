# Patch219 (includes Patch166-218)
Full log+code verify: crash a5.q does not identify client.
218 bug: LocationSettingsResponse ctor takes
LocationSettingsResult, not States -> null answer.
219: build Result(Status.SUCCESS,States)->Response, verify
getLocationSettingsStates non-null, honest marker.
Cover isGoogleLocationAccuracyEnabled, geofencing,
activity recognition, getLocationAvailability.
Markers Patch219.LocationPaths + Patch218.LocationSettings.
