# Patch264
- getAuthenticatorTypes returned only types of accounts that already existed,
  so a clone with no account saw none and the add-account screen closed.
- Now lists all installed authenticators of the virtual user.
- Added Patch264.* logcat lines for the add-account flow.
- Android build / device run: UNVERIFIED.
