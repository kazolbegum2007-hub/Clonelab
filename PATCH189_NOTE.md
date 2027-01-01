# Patch189 (includes Patch166-188)
Sensor generic roster for unknown-model profiles: basic
near-universal types only (accel/gyro/magnetic/light/
proximity/gravity/linear/rotation), generic names, via
existing fabrication machinery. Known model lacking a
type stays lacking it. Skipped per user rule (break risk):
WebView PackageInfo rewrite (factory consumes record,
proven breakage), brand method invented values (unknown),
DNS real-resolution (resolver risk, presentation already
public DNS).
Checklist: new names defined once, anchors unique,
brace balance 0, known-model regression checked.
