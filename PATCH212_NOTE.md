# Patch212 (includes Patch166-211)
User rule: Firebase token/analytics NO SKIPPED when class present.
Either profile value served or FAILED -> gate blocks clone.
- Present, no candidate / ambiguous raw Task: FAILED + Patch212.FirebaseBlocked
- Partial candidate hook failure: FAILED (unhooked path could leak)
- deleteToken Task<Void> excluded from candidates (not a value path)
- Extra paths, same rule: GMS InstanceID.getToken,
  AppMeasurement.getAppInstanceId (delegate under FirebaseAnalytics)
- FirebaseInstallations.getId / legacy getId: existing Patch72 hooks,
  renamed method already FAILED there (CRITICAL_IF_PRESENT)
- Only wholly absent class = SKIPPED + Patch212.FirebaseAbsent
  (no Firebase API bundled = no token path through it)
- Method enumeration marker Patch211.FirebaseMethods retained
Limits: FirebaseInstallations.getToken(boolean) auth-token result type
and FirebaseMessagingService.onNewToken callback delivery are not
getter-hooked; internal token generation is not intercepted.
Compile/device UNVERIFIED.
