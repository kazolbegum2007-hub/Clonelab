# CloneLab — Step 1 (Fork + Rebrand + GitHub Actions build)

CloneLab is an Android app-cloning tool (run several accounts of the same
app on one phone, no root) built on the open-source BlackBox virtual engine.

**Base:** ZiTanIOI/BlackBox, pinned at commit
`c994edf21fdecbf22196f9e2b0d447af97140f2e`
(`HEAD is now at c994edf` — the Android 16 launch/WebView fix fork of
FBlackBox/BlackBox, itself descended from VirtualApp).
License: Apache License 2.0 — see `LICENSE`. Upstream credits (VirtualApp,
VirtualAPK, BlackReflection, FreeReflection, Pine) are retained in the
original `README_EN.md`.

## What Step 1 changed (and what it did NOT change)

Changed — app module only:

- App name **CloneLab**, `applicationId` **`com.clonelab.app`**
  (beta flavors: `com.clonelab.app.beta`).
- Java/Kotlin package moved `top.niunaijun.blackboxa` → `com.clonelab.app`
  (all imports, the manifest package, and the `RockerView` layout reference).
- Product flavors renamed `BlackBox32/64` → `CloneLab32/64`
  (build task is now `assembleCloneLab64Debug`).
- Theme `Theme.BlackBox` → `Theme.CloneLab`, teal brand colours
  (`#00695C` / `#004D40` / `#26A69A`), new CloneLab launcher icon
  (teal square + white clone glyph, incl. adaptive icon for Android 8+).
- `gradle.properties`: removed the Windows-only
  `org.gradle.java.home=D:/JDK/jdk11` line (it breaks Linux CI);
  CI sets JDK 11 itself.
- Removed `.github/workflows/upstream.yml` (it posted to the upstream
  AutoBlackBox merge endpoint and is not wanted in this fork).

**NOT changed:** the `Bcore` engine module — zero Bcore files modified.
No new fingerprint-spoofing code was added in this step; the engine's
built-in Xposed-module support and fake-device-info hooks are used
exactly as upstream shipped them. Per-clone fingerprint profiles are
Step 2, not this build.

## ⚠️ Toolchain correction — read this before building

The plan for this step originally said AGP 8.13.2 / JDK 21 / NDK 29.
**That does not match this pinned commit.** The actual toolchain of
`c994edf` is:

| | |
|---|---|
| Android Gradle Plugin | **4.0.1** |
| Gradle wrapper | **6.7.1** |
| JDK | **11** (Gradle 6.7.1 does not support JDK 17+) |
| compileSdk / targetSdk | **30** |
| Build-tools | 29.0.2 (app) / 28.0.2 (Bcore) |
| NDK (native code via CMake) | **21.4.7075529** (r21e) |
| CMake | 3.10.2 |

The workflow in `.github/workflows/build.yml` uses exactly this
toolchain. Do **not** "upgrade" AGP/JDK/NDK to the newer versions —
that will break this old codebase. If you ever move to the
ALEX5402/NewBlackbox base (which really does use AGP 8.x / JDK 21),
that is a separate migration step.

## Build the APK (GitHub Actions — not on the phone)

This project cannot be built in AndroidIDE on a phone (no NDK support
there). Build it with GitHub Actions:

1. Create a **new private repo** on GitHub (e.g. `CloneLab`).
2. Unzip `clonelab-step1.zip` and push its contents to the repo root —
   `settings.gradle`, `build.gradle`, `app/`, `Bcore/` and `.github/`
   must be at the repo root, with **no extra wrapper folder**.
3. Open the repo's **Actions** tab → **Build CloneLab debug APK** →
   **Run workflow** (it also runs automatically on push to
   `master`/`main`).
4. Wait for the green tick (a few minutes on first run — the SDK/NDK
   download is the slow part). If it fails, copy the first error
   block from the log and send it back — do not guess-edit the code.
5. Download the artifact **`CloneLab-debug-apk`** and install the APK
   on your phone. Allow "install unknown apps" for the browser / file
   manager when asked.

Local build was **not** verified here: this machine has no Java
toolchain, so no local APK was produced. The APK is built by
GitHub Actions only.

## Test — Android 15 first, then Android 16

Test on the Android 15 phone first (the engine is more stable there),
then on the Android 16 phone (this fork's Android 16 fixes are what
you are checking there).

1. Open CloneLab → grant the permissions it asks for.
2. Clone **Telegram** → launch the clone → log in with a second
   account. Original Telegram and the clone must run side by side.
3. On Android 16, also check: the clone launches without looping,
   and a WebView page inside the clone (e.g. a login page) loads
   without `net::ERR_CACHE_MISS`.
4. Check: clearing the clone's data leaves the original app untouched;
   the clone survives a phone restart.
5. Do **not** test with banking/payment apps or competitive games
   first — they actively detect virtual environments and may ban
   the account. Test with WhatsApp / Telegram / Facebook / Instagram.

If something fails, report these three things: **phone model,
Android version (15 or 16), and which app failed** — plus the
Actions log excerpt if the build failed.

## Known limits of this build

- Upstream itself says stability "has not been tested extensively"
  and the fork is for learning/communication — some apps will crash
  or refuse to run inside the container. That is not a Step 1 bug
  until the same app works in the upstream demo.
- Play Integrity / SafetyNet attestation cannot be passed from a
  virtual container; apps that require it will refuse to log in.
- No per-clone fingerprint profiles yet — that is Step 2.
- The old 32-bit (`CloneLab32`) variant still exists; the workflow
  builds the 64-bit one (`assembleCloneLab64Debug`), which is what
  modern phones need. For a 32-bit phone, run
  `./gradlew assembleCloneLab32Debug` instead.

## Next step (Step 2)

Per-clone fingerprint profiles (random Android ID, brand/model/
manufacturer, preset devices: Galaxy S23, Pixel 8, Xiaomi 13,
OnePlus 12) wired into the engine's existing fake-device-info hooks.
