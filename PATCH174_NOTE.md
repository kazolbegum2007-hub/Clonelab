# Patch174 (includes Patch166-173)
Profile-default functional values instead of host state:
- hasNavigationBar: true (modern gesture-nav profile phones)
- getCurrentAnimatorScale: 1.0 platform default
- getVibratorIds: [0] (one vibrator)
- getRecommendedTimeoutMillis: caller's original timeout
  (no host accessibility timeout leak)
Still host/delegate: getWindowInsets (live layout; building a
profile InsetsState is unverified and can break layout/keyboard),
accessibility focus color/stroke (user settings, no profile
default defined), queryMotorInfo, rotation, network live state.
Compile/device test: UNVERIFIED in authoring environment.
