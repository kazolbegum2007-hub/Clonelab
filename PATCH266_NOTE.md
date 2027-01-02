# Patch266 — Google login inside the clone fails before the email screen

Build: UNVERIFIED (no Android SDK here, APK not built).
Device run: UNVERIFIED.

## Fixed
1. Virtual-provider calls sent host package (com.clonelab.app) + clone uid
   (10006). The provider's checkPackage threw "Package com.clonelab.app does
   not belong to 10006" and the caller got an empty Bundle. Such calls now
   carry the caller's clone package + clone uid, written into a COPY of the
   AttributionSource. Host-uid calls and real system providers are unchanged.
2. gservices was denied at acquisition, so the stub's profile/empty answer
   could never run. Google clone apps (GMS, Play, setupwizard, ...) may now
   acquire the CLONE's own gservices provider. The stub still answers every
   GSF operation; no real provider is queried. No host pass-through. Other
   apps and other identity providers stay denied.
   NOTE: that this blocks login is NOT proven.

## Log only
3. Blocked Binder transact now names stub, interface and code.
4. Add-account screens: intent extras in, result code/extras out.

## Checked, not changed
- vending:background "Cannot cast thp to ayrg/axwe": crashes in Play's own
  providers; also present long before the login attempts. No evidence found
  that it blocks login (not ruled out).
- BuildCompat reads SDK_INT, which is spoofed inside clones, so its Android 14
  branch may not run there. Observation only.

## Markers (search "Patch266" in Hook audit / Live trace; names end in .cN)
- Patch266.ProviderOk.<authority>      fix 1 worked
- Patch266.ProviderFail.<authority>    a provider call still failed (reason)
- Patch266.ProviderCopyFail.<authority> copy failed, old behaviour used
- Patch266.GservicesServed             fix 2 worked
- Patch266.GservicesFail               fix 2 could not apply (reason)
- Patch266.Binder.<interface>.<code>   blocked transact
- Patch266.<Activity>.in.*             extras the screen started with
- Patch266.<Activity>.out.*            result code / extras on finish
- Patch266.ProbeFail.in|out            the probe itself failed

## Risk
- First gservices use starts the clone's GSF process (possible short delay).

## Overlay content
Patch266 files plus files carrying Patch263/264/265 changes (as found by
their markers) and their notes, unchanged apart from Patch266.
