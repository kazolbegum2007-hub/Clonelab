# Patch249
Bridge-empty store identification round 2: log-only, fail-open.
Values/hashes NEVER logged: key name + length bucket/type/bool,
file name+size+mtime-age, exception class only. Host tree untouched
(name+size only, as Patch248); .gs/prefs contents read from the
virtual tree only.
- PrefsKeys priority (Patch248.PrefsKeys, p249prio=1): deviceId.sp.xml
  first, com.matchu.machat_preferences.xml second, then *.sp.xml /
  *preferences*, then rest; priority files never capped away (old
  first-16 cap ate them, log __30). Auth-like keys sort first inside
  a file; scan cap 500, shown cap 60, total/shown reported, stage
  label prefix.
- Patch249.GsKeys: every .gs in virtual app_flutter/ + files/,
  base.gs first, cap 8. GetStorage container parsed as JSON map
  (org.json, API 1+): key names + value type/length bucket, nested
  object subkeys, JSON-string values opened one level. Parse fail:
  exception class + first-char category (brace/bracket/quote/other/
  empty) + size/trunc. No .gs: none=1 + dir counts.
- Patch249.Console (JS): console.log/info/warn/error/debug hooked;
  getAppUser/appUser strings and objects carrying token/deviceId/
  channel/appVersion/userId keys reported as field lengths only,
  original console call forwarded unchanged, dedup by shape, cap 80.
  armed line reports hooked=N (verified, frozen console = 0).
- Patch249.Flutter (JS): direct read-only
  window.flutter_inappwebview.callHandler('getAppUser') at t0/+2s/
  +5s/+10s, on flutterInAppWebViewPlatformReady, and on reinject;
  field lengths, absent=1, rejected=<errName>, pending3s=1.
- Patch249.Hydration: base.gs, machat_preferences, deviceId.sp
  exists/size/ageSec/chg at stage=finish/late10 (probe) and
  plus2s/plus10s/plus25s (lightweight, cap 12/process).
- Patch249.InitErr per section; Patch249.Build stage=finish/late10/
  summary20. HookAudit dedup allowlist Patch249.* (value-change
  writes); WebChrome capture own cap 160 + redact247.
Caps: probe unchanged (<=6/process), JS emit <=80/page,
flutter calls <=12/page, marker lines ~380 chars.
Host tests: node ran the shipped JS (empty/filled/absent/rejected/
JSON-string/reinject/frozen-console; no secret value in any line);
python simulation of prefs priority+cap, auth-key sort, .gs desc,
redact247 sample lines, dedup value-change.
Compile/device UNVERIFIED (no JDK here; compileSdk 28 / minSdk 21
audited by hand, no new imports, brace balance checked).
