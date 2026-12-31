# Patch176 (includes Patch166-175)
Network profile consistency: isActiveNetworkMetered=false,
isWifiEnabled=true, getWifiState=ENABLED, matching the profile
Wi-Fi network already presented via WifiInfo/LinkProperties.
Host metered/Wi-Fi-switch state no longer leaks or contradicts
the profile. Live reachability (getActiveNetwork) untouched.
Sensor list (item 9) was already profile-fabricated by
SensorHook when a model row exists; unknown-model fallback and
NDK sensor paths remain real by design.
Camera/mic model tables intentionally not done (unsafe).
Compile/device test: UNVERIFIED in authoring environment.
