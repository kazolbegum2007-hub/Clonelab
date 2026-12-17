# Patch 112 — safe bundle (2026-12-17)

Base: Patch 111 tree. User-approved scope incl. existing BD number
auto-regenerate. All fail-open; call/video/Task paths untouched.
NOT compiled in VM — GitHub Actions green is the compile proof.
NOT phone-tested yet.

## Items
1. Fingerprint incremental consistency: effectiveIncremental() is
   fingerprint-first; server-seen fingerprint byte-identical;
   INCREMENTAL/DISPLAY/ro.* /build.prop/native now match it
   (TQ3A.23090162EB-style). Samsung bootloader (== incremental)
   derives the same way.
2. BlackBox_Wifi tell removed: 3 producing sites now use
   fakeSavedSsid() (BD-Home-xxxx style); diagnostics display and
   profile hint strings updated (en/zh-rCN/zh-rTW).
3. Chrome fake package version follows UA Chrome token (124.x for
   current profile) via existing WebView version machinery;
   generic 1.2.89-style hash fake gone for com.android.chrome.
4. BD phone: generators (profile screen + runtime derived) force
   Grameenphone prefix 013/017. Existing stored +8801x number with
   non-013/017 prefix auto-regenerates ONCE to the deterministic
   replacement and persists (VirtualProfileStore.getSettings);
   effectiveLine1Number belt covers unmigrated holder seeding.
   Other-carrier operator-name override respected; non-auto shapes
   untouched. IMSI/ICCID unchanged (already 47001-consistent).
5. /sys topology globals present/possible/kernel_max redirected
   (Patch 59 two-pass, persona CPU count; Pixel 7a 0-7/0-7/7);
   ProfileFakeCheck proves them. Early Chromium reads before
   redirect install can still show NATIVE-REAL (known window).
6. Diagnostics stale text: Firebase/GAID/FCM measured clone-side
   wording, installer/proc-sys proof pointers, Build.* host-only
   summary label, /proc/version table-kernel fallback, memory
   sampler empty-section truth, LiveTrace Patch 53/54 header
   corrections (WebView never faked since Patch 90; generic fake
   is common-packages only since Patch 73).

## NOT_DONE / out of scope
- cpuinfo early race, install-time backdate, host path, public
  IP/DNS, GMS phenotype, WebView real record, maps/fonts.
- Other common packages keep generic 1.x fake versions.
- Derived IMSI fallback MNC not forced to 01 (pre-existing).

## Phone test
Actions green -> install -> profile number now 013/017 (existing
profile auto-migrated) -> module OFF Mako opens -> module ON call
+ video + immediate re-call -> Task -> Diagnostics after Mako fully
loads: fingerprint vs incremental match, no BlackBox_Wifi,
Chrome version = UA, topology present/possible/kernel_max PROFILE
(files=51), phone prefix 013/017.
