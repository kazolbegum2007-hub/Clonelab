# Patch172 (includes Patch166-171)

From diagnostics __11 full blocked names:
- getAllPendingJobsInNamespace: same delegate-filter-restore as
  getAllPendingJobs (API 34 namespace variant was still empty).
- getMyMemoryState: fills clone's own RunningAppProcessInfo
  (guest package, own pid, fake uid, foreground).
- Functional delegates: getTaskForActivity, getDisplayId,
  queryMotorInfo, accessibility getFocusColor/
  getFocusStrokeWidth/getRecommendedTimeoutMillis.
- Lifecycle delegates: reportStartInfoViewTimestamps,
  setProcessStateSummary, attachWindowContextToDisplayArea,
  autofill addClient, registerCallbackWithEventMask,
  unregisterContentObserver.
Stay blocked/empty (device-appropriate): Vivo methods on a
Samsung profile (getVivoXdrInfo, getVivoFreeformManagerService,
getVivoWindowPolicy, isInVivoMultiLandsConfig), /proc/fas/monitor
(Vivo FAS path, ENOENT on Samsung), isInstantApp false,
getSdkSandboxPackageName empty, getApplicationRestrictionsForUser
empty, checkOperationRawForDevice (empty int = MODE_ALLOWED).
Compile/device test: UNVERIFIED in authoring environment.
