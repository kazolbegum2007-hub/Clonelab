# CloneLab upgrade audit (source review)

## Existing modules found in this source tree

- Virtual app install, launch, uninstall, clear-data and per-user clone pages (`AppsRepository`, `AppsFragment`, `BlackBoxCore`).
- Xposed module list/manager and enable/hide preferences (`XpRepository`, `XpActivity`, `SettingFragment`).
- Fake-location manager and map UI (`FakeLocationRepository`, `FakeManagerActivity`).
- Google Mobile Services environment manager (`GmsRepository`, `GmsManagerActivity`).
- Native libc hook preference/manager (`LibcHookActivity`, `LibcHookViewModel`).
- Per-app Java/Dex hot-fix patch picker, save, clear and restart-to-apply flow (`AppsRepository`, `AppsFragment`).
- App shortcuts, per-user remarks, process refresh and floating rocker overlay.

## Important gaps / verification limits

- The README explicitly says per-clone device fingerprint profiles are not implemented in this revision. No first-party fingerprint profile screen or per-clone profile persistence was found in the app module.
- The engine contains fake-device-info hooks and Xposed support inherited from upstream, but this source review does not prove every hook works on every Android release or target app.
- Play Integrity/SafetyNet attestation cannot be made valid merely by changing reported device properties. This project should not be modified to bypass app security, anti-fraud, account restrictions, or integrity checks. A clearly labelled test profile for apps owned by the developer is a safer scope.
- Runtime behavior requires device testing. This container has JDK 21, while this repository documents Gradle 6.7.1 / AGP 4.0.1 / JDK 11; a build was not run because the installed JDK is incompatible with the documented toolchain.

## Changes in this upgrade pass

- Refreshed the app palette to a premium navy + mint visual identity.
- Added a soft screen background, elevated toolbar, rounded app tiles, and clearer app-add accessibility text.
- Preserved the existing engine and feature flows; no fingerprint spoofing or security-check bypass logic was added.

## Suggested next engineering pass

1. Build with the documented JDK 11 toolchain and fix compile errors before changing engine internals.
2. Add automated tests around install/launch/clear/uninstall and persistence per virtual user.
3. Exercise Fake Location, GMS, Xposed, libc-hook and hot-fix independently on supported Android versions.
4. If device-profile emulation is needed, scope it to QA/testing of developer-owned apps, with explicit per-clone labels and no integrity/anti-fraud evasion.
