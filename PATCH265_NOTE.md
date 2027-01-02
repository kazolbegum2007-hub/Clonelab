# Patch265
- After Patch264 the Google authenticator connected but never answered.
- Suspected cause: ACCOUNT_MANAGER was granted only in checkPermission, not in
  checkPermissionForDevice (used by newer Android).
- Android build / device run: UNVERIFIED.
