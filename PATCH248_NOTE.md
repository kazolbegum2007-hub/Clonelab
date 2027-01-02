# Patch248
Bridge-empty store identification: log-only, fail-open, background
thread. Values/hashes NEVER logged: length/bool/key-name/file
name+size+mtime-age/exception class only. Host tree name+size only.
- Patch248.Bridge/Window (JS): late rescan t0/+2s/+5s/+10s/reinject,
  window candidate names (* = has callHandler/getAppUser), direct
  getAppUser call per candidate, field lengths over time.
- Patch248.Proc: pid, process category+suffix, virtual user id,
  activity/context class names, flutter flag.
- Patch248.Paths: filesDir/dataDir/sourceDir category
  (virtual/host/guest-physical-or-fake/apk/other) + tail.
- Patch248.StoreV/StoreH/StoreOtherU: shared_prefs,
  files/datastore, files/mmkv, databases, app_flutter, files
  inventory (name:size:ageSec), virtual+host+other virtual users.
- Patch248.PrefsKeys: virtual XML prefs key names + value-length
  bucket; encrypted prefs key count only.
- Patch248.Pm: versionName length, versionCode, signatures count,
  metaData key count, channel meta key+length, installer length.
- Patch248.Ids: ANDROID_ID length/zero, GAID length/zero/limit via
  reflection (unavailable:ExClass if absent, no GMS dependency),
  Build model/brand/manufacturer lengths.
- Patch248.KeyStore: AndroidKeyStore alias count + secure/master/
  tink-like pattern counts (no alias names).
- Patch248.InitErr: per-section exception class. Patch248.Build:
  stage=finish/late10/summary20.
Caps: probe max 6 runs/process (>=15s apart, late10 exempt),
JS console cap 120, marker lines ~380 chars, HookAudit dedup
allowlist Patch248.* (value-change writes).
Host node test: late-registered bridge found at +2s, empty->filled
field lengths seen, no secret value in any log line, reinject works.
Compile/device UNVERIFIED (compileSdk 28 audited by hand).
