# CloneLab Patch 110 — safe fingerprint hooks (delivery note)

Base: Patch 109 tree. Install: unzip at repo root (files land in place,
no wrapper folder), push, GitHub Actions build, install APK.

**Honest limits first:** NOT compiled in the VM (no generated
AIDL/mirror sources there; a host `g++ -fsyntax-only` check of
NativePropertyHook.cpp with stub headers passed, and Java/Kotlin
mandatory scans passed — see below). Scans do NOT prove compilation.
**GitHub Actions green is the compile proof.** Not phone-tested.

All seven items are fail-open: any hook failure leaves the previous
behaviour in place; nothing here may break app open / call / video.

## Item 1 — Screen metrics consistency
- `VirtualUserSettings.effectiveScreenWidth/Height/DensityDpi()` is
  now the single source: no preset set (System default) = real screen
  (opt-out preserved); a preset set + known profile model = the MODEL
  panel wins (1440x3200 preset on a Pixel 7a profile now reports
  1080x2400@420 everywhere); preset + unknown model = preset as before.
  Panel table: A54/S23 1080x2340@420, Pixel 7a 1080x2400@420,
  Redmi Note 12 1080x2400@440, Y17s 720x1612@320, OnePlus 11R
  1240x2772@480 (panel sizes verified spec; density buckets plausible).
- Read paths aligned: `IDisplayManagerProxy.getDisplayInfo` (switched
  to the effective getters) + new Pine hooks in
  `Patch110IdentityHook` on `Resources.getDisplayMetrics`,
  `Resources.getConfiguration`, `Display.getRealMetrics/getMetrics/
  getSize/getRealSize/getWidth/getHeight`, and
  `WindowManager.getCurrentWindowMetrics/getMaximumWindowMetrics`
  (API 30+, reflection only). Density relations stay consistent
  (density=dpi/160, scaledDensity keeps real fontScale, xdpi=ydpi=dpi,
  Configuration dp = px/density). Multi-window (aspect far from panel)
  is density-scaled instead of stretched, preserving dp layout.
- Profile screen spinner gained the missing model panels
  (1080x2400@440, 1240x2772@480, 720x1612@320).
- Verify: Diagnostics screen line + HookAudit
  `Pine.Resources.getDisplayMetrics PROFILE 1080x2400@420dpi`
  (for a Pixel 7a profile with any preset set).

## Item 2 — Build fields
- `BuildFields` now also writes BOOTLOADER, CPU_ABI, CPU_ABI2,
  SECURITY_PATCH, BASE_OS (""), TIME (long, derived from the
  security-patch date), SUPPORTED_ABIS / SUPPORTED_32_BIT_ABIS /
  SUPPORTED_64_BIT_ABIS (arm64 family), same reflection-first +
  JNI-fallback pattern (new `NativeCore.setBuildLongField` /
  `setBuildStringArrayField`, BoxCore.cpp registration + VERSION
  owner routing for SECURITY_PATCH/BASE_OS).
- Values: profile table (bootloader/security-patch are plausible
  constants consistent with the build id, NOT read from real devices).
  Unknown model: BOOTLOADER skipped (REAL), SECURITY_PATCH derived
  from the build-id date token when it parses, else skipped.
- Verify: Diagnostics HookAudit `Build.BOOTLOADER` etc. PROFILE lines.

## Item 3 — App Set ID / FCM token / Analytics app_instance_id
- Pine hooks (guest dex, ClassNotFound = SKIPPED, same pattern as
  GAID P71 / FID P72): `AppSet.getClient` returns a proxy client
  serving a per-profile UUID, scope=app; `FirebaseMessaging.getToken`
  (+ legacy `FirebaseInstanceId.getToken`) returns a per-profile
  format-valid token (22 chars + `:APA91b` + 134 chars);
  `FirebaseAnalytics.getAppInstanceId` returns a per-profile 32-hex id.
  All deterministic from profile Android ID + model: same profile =
  same value across restarts, profile/model change = new value.
- **Risk, stated plainly:** the FCM token was never issued by
  Firebase. An app that registers it with its server will not receive
  pushes on it (background call-wake via FCM may break; foreground
  call/video do not use it). This is the cost of a per-profile token;
  the real token is a cross-clone correlator.
- Verify: HookHealth `fake.AppSetIdHook` / `fake.FcmTokenHook` /
  `fake.AnalyticsInstanceIdHook` OK or SKIPPED (not bundled).

## Item 4 — Camera ID list + system features
- `CameraManager.getCameraIdList` returns a SUBSET OF REAL IDS sized
  to the profile model (Pixel 7a = 2: main rear + main front; A54/
  Redmi/S23/11R = 4; Y17s = 3), selected by real lens facing.
  Every returned id opens exactly as before, so vcam/Camera2 is
  untouched. A profile wanting more cameras than the phone has is
  capped at the real count — ids are never invented (NOT_DONE below).
  `Camera.getNumberOfCameras` capped the same way.
- `PackageManager.hasSystemFeature` / `getSystemAvailableFeatures`:
  only model-discriminating features overridden (nfc, nfc.hce,
  consumerir, sensor.barometer, telephony.cdma, camera.level.full,
  fingerprint); everything else passes through real. Unknown model =
  no opinion, real answers stand.
- Verify: HookAudit `Pine.CameraManager.getCameraIdList PROFILE`,
  `Pine.PackageManager.hasSystemFeature PROFILE`.

## Item 5 — Wi-Fi scrub
- `NetworkCapabilities.getTransportInfo()` WifiInfo (API 31+) now
  scrubbed in `IConnectivityManagerProxy`: profile SSID, fake AP
  BSSID, profile MAC, profile IP — matching `IWifiManagerProxy`,
  whose BSSID also changed from device MAC to the fake AP BSSID
  (scan/saved/connection paths now agree). Informational fields only;
  routing never uses them. LinkProperties routes already carried the
  profile gateway.
- **DNS deliberately NOT scrubbed:** Patch 94 proved Chromium's
  resolver reads DNS from LinkProperties and fake gateway DNS broke
  WebView (Diagnostics #30). Real DNS stays (NOT_DONE).
- Verify: HookAudit
  `IConnectivityManagerProxy.getNetworkCapabilities PROFILE`.

## Item 6 — Property gaps (native, last)
- Java resolver (`BActivityThread.fakeIdentityProperty`) now answers
  partition keys (`ro.product.<partition>.model/brand/device/
  manufacturer/name`, `ro.<partition>.product.*`,
  `ro.<partition>.build.fingerprint/version.*/security_patch/id/tags/
  type` for vendor/odm/system/product/system_ext), `ro.soc.model`,
  `ro.soc.manufacturer`, `ro.board.platform`, `ro.product.board`,
  `ro.bootloader`, `ro.boot.hardware`, `ro.build.version.
  security_patch/base_os/codename/all_codenames`,
  `ro.build.display.id/description/flavor/date.utc`,
  `ro.product.cpu.abi/abilist/abilist32/abilist64` — all from the
  same effective* sources as Build.*.
- Native allowlist widened to the matching prefixes (ceiling only;
  resolver decides, unknown keys pass through real) and
  `__system_property_read_callback` hooked (bytehook, same patterns,
  best-effort like foreach, fail-open) so modern libbase reads get
  profile values. Status detail now lists all five symbols.
- Not faked on purpose: `ro.product.first_api_level` (framework
  compat), `ro.secure`, `ro.debuggable`, `persist.*`.

## Item 7 — Task/Credit H5 pages spin after fresh install (WebView renderer pool)
- Root cause (log-proven): Mako Task/Credit are H5 WebView pages.
  After a fresh CloneLab install the virtual resolver knew only
  WebView renderer services 0-1 of 40 (diagnostics: "renderer
  resolver state: 2/40 (missing=2..39)"), so the renderer bind to
  SandboxedProcessService12/13 fail-closed ("Patch101 BindService:
  virtual bind returned NON-STUB intent ...Service12 — real AMS NOT
  called; fail-closed return 0", "cr_ChildProcessConn: Failed to
  establish the service connection"), JS never ran, page spun.
  Module ON/OFF was irrelevant.
- Why: `BPackageManagerService.checkWebViewRendererServices()` runs
  from `systemReady()` and `ensureWebViewRendererServices()` from
  `BlackBoxSystem.startup()` — both cover EXISTING users. But on a
  fresh install startup has no users yet (ensure no-ops, no WebView
  record), then `BUserManagerService.createUser()` pre-installs
  WebView (only Service0/1 registered) WITHOUT re-running the
  ensure, so the resolver stayed 2/40 for the whole session.
- Fix: one call — `BPackageManagerService.get().
  ensureWebViewRendererServices()` in `BUserManagerService.
  createUser()`, right after `installPreInstallPackagesForUser()`,
  in its own try/catch (fail-open: it can never break user creation;
  the ensure method also guards itself internally). Idempotent.
  Placed in createUser, not inside the shared
  `installPreInstallPackagesForUser()` helper: startup already calls
  ensure after its per-user install loop, so the helper placement
  would only re-run it per user during startup with no new coverage.
- Note: an already-broken install likely repairs itself with a
  force-stop + reopen of CloneLab alone (startup then has user 0 and
  runs the ensure) — no reinstall needed to recover Task/Credit.

## NOT_DONE
- DNS scrub in LinkProperties/DhcpInfo (Patch 94 evidence above).
- NetworkCallback `onCapabilitiesChanged` deliveries bypass the
  proxy return path; transport WifiInfo there is not scrubbed.
- Camera count above the real count (invented ids would break
  openCamera/vcam); extra-lens characteristics unchanged (existing).
- FCM token server acceptance / push delivery (impossible for a
  fabricated token — see Item 3 risk).
- Bootloader/security-patch/density-bucket constants are plausible,
  not verified on real devices of each model.
- Out of scope untouched: native MAC/IP, Widevine NDK, GPU string,
  public IP/proxy, mic list, SCALER_STREAM_CONFIGURATION_MAP,
  MakoGateHook wait, permission trim, allowBackup, vcam files.

## Mandatory scans (run pre-delivery)
- strings.xml unescaped apostrophes: no XML file changed in this
  patch (scan of changed set = none); no XML to validate.
- Kotlin post-1.4 API scan on the changed .kt diff: none (only
  Triple/listOf literals added).
- Unresolved-reference review: every new symbol cross-checked
  definition/use; all direct Android API references exist at
  compileSdk 28 (Bcore) / 29 (app); newer APIs (WindowMetrics,
  getTransportInfo, ApplicationPackageManager, GMS/Firebase) are
  reflection/string-only. Brace/paren balance deltas self-consistent
  in all 13 changed/new code files. Item 7 adds no new symbol:
  `BPackageManagerService` was already imported/used in
  `BUserManagerService` and `ensureWebViewRendererServices()` is the
  existing public method `BlackBoxSystem.startup()` already calls;
  no XML/Kotlin file is touched by item 7, so the strings.xml and
  Kotlin scans above are unaffected.
- `g++ -fsyntax-only` on NativePropertyHook.cpp (stub headers): pass.
  Full Java compile not possible in VM (generated AIDL/mirror absent).

## Phone test steps
1. GitHub Actions green (compile proof), install APK.
2. Module OFF: Mako opens, login/home normal.
3. Module ON: call + video both ways (camera open, remote sees/hears).
4. Diagnostics: screen line matches profile model panel; HookAudit
   PROFILE lines for Build.BOOTLOADER/SECURITY_PATCH/TIME/
   SUPPORTED_ABIS, Pine.Resources.getDisplayMetrics,
   Pine.CameraManager.getCameraIdList, getNetworkCapabilities;
   HookHealth fake.AppSetIdHook/FcmTokenHook/AnalyticsInstanceIdHook/
   SystemFeatures/ScreenMetrics OK or SKIPPED with reason.
5. Task page / identity channels no worse than Patch 109; check
   background incoming call (FCM risk, Item 3) and WebView page load
   (DNS unchanged, should be as before).
6. Item 7: after install (fresh install is the real test), open Mako
   Task and Credit pages — both must load, not spin. Diagnostics
   renderer state should show resolver 40/40 (missing=none). If an
   older broken install still spins, force-stop CloneLab and reopen
   (startup ensure repairs it) before reinstalling anything.
