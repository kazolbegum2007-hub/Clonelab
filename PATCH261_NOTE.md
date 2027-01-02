# Patch261
- IAppOpsManagerProxy.checkPackage returned MODE_IGNORED, so every
  AppOpsManager.checkPackage call in a clone threw SecurityException.
  Now answers ownership from the virtual package manager; non-clone
  packages go to the real service.
- Log-only: Patch261.Unresolved on a blocked GMS auth launch.
- Device build/run: UNVERIFIED.
