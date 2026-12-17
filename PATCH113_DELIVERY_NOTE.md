# Patch 113 (cumulative: includes Patch 112) — delivery note
Date: 2026-12-17. Base for applying: Patch 111 tree (this zip contains 112 + 113 files; unzip at repo root).
NOT compiled in VM, NOT phone-tested. GitHub Actions green (assembleCloneLab64Debug) is the compile proof.

## A. Signing fix (main)
Problem: Actions built debug APK with a fresh auto-generated debug key on every runner, so every
build had a different signature; Android refused update-install, forcing uninstall + data/profile loss.
Fix: one fixed debug keystore committed at repo root: clonelab-debug.keystore
(JKS, alias androiddebugkey, standard public debug credentials android/android,
cert SHA-256 C6:39:E1:CA:90:71:1B:71:0C:FF:2F:34:A4:27:15:15:66:2E:16:A1:D7:F1:B6:5E:83:39:76:B8:10:D6:3D:FC,
valid to 2054). app/build.gradle debug signingConfig uses it when present (missing file = old
auto-key fallback, build stays green). .gitignore exception !/clonelab-debug.keystore so the
unzip workflow's git add -A commits it. versionCode unchanged (16).
WARNING 1: ONE final uninstall is still needed: the first fixed-key build cannot update over the
currently installed random-key build. Uninstall once, install 113, and every later build updates
in place preserving data/profiles.
WARNING 2: this is a DEBUG key with public credentials — anyone with the repo can sign a
same-signature APK. Never use it for release/Play Store. Release signing (keystore.properties)
is untouched.
WARNING 3: zip must keep BOTH clonelab-debug.keystore and updated .gitignore, else fix is silent no-op.

## B. Small display=delivery fixes
1. Persona /proc/version now UNVERIFIED (not counted MATCH); Firebase/GAID recording wording corrected
   (first-serve only, legacy getToken unrecorded).
2. Unset IMEI/MEID/IMSI via IPhoneSubInfoProxy now use same per-user derived values Diagnostics shows
   (was shared MD5 of host package for all users).
3. Bluetooth bonded device name delivered via getRemoteName/getRemoteAlias hooks (fake address only,
   null otherwise, never real service; deliver() never throws to real fallback).
4. Diagnostics location section shows per-app fake-location state; OFF apps warn REAL GPS,
   differing per-app point shown.
5. getAccounts() null-type bug fixed (null = all types, visibility-filtered, this user only);
   display-side ArrayStoreException fixed. Note: accounts with no visibility entry resolve
   NOT_VISIBLE (AOSP-correct), so they will not appear in getAccounts().
6. SystemProperties getInt/getLong/getBoolean hooked for same covered keys as get();
   unparseable covered value returns caller default, never real.

## Includes Patch 112
Fingerprint incremental consistency, BlackBox_Wifi removal, Chrome fake = UA 124,
BD Grameenphone 013/017 + existing number auto-regenerate, /sys topology redirect,
Diagnostics stale text. See PATCH112_DELIVERY_NOTE.md.

## NOT_DONE / unchanged
Camera stream-map, native bypasses (raw syscall), public IP/DNS, host path visibility,
early cpuinfo race — unchanged by design/scope.

## Phone test
1. Actions green. 2. Uninstall old CloneLab once, install 113 build. 3. Set profile, clone Mako,
module ON call+video+immediate re-call, Task page. 4. Build again (any later patch) and install
OVER 113 without uninstall — must succeed and keep profile/data (signing proof).
5. Diagnostics: Persona /proc/version UNVERIFIED, per-app location lines, Accounts count;
existing BD number 013/017 (112), fingerprint/incremental match, no BlackBox_Wifi.
