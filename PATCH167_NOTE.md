# Patch167 (includes Patch166 changes)

Profile values are dynamic: every profile answer reads the CURRENT
profile's effective getters at call time (model panel row wins over
preset), so changing the profile changes the values; nothing is
hardcoded to one device.

Patch167:
- HookAudit value preview 48 -> 160 chars: unknown-method markers
  now show the full declaring class + method name instead of
  truncating (IWindowManager.getDefaultDi...). Next log identifies
  the exact AppOps/autofill/accessibility methods still blocked.
- IWindowManager.getInitialDisplaySize / getBaseDisplaySize and
  IDisplayManager.getStableDisplaySize: out Point filled from
  VirtualUserSettings.effectiveScreenWidth/Height (same getters as
  getDisplayInfo); no profile screen or non-default display
  delegates to the real service.
- getDefaultDisplayRotation / getRotation: functional delegates
  (live rotation state, not profile, not identity).

Patch166 (kept, same overlay):
- Functional delegates: hasNavigationBar, getNotificationDelegate
  (package arg already rewritten to host), getVibratorIds,
  getProfileType.
- IActivityManager.getMemoryInfo: profile RAM fill, never host RAM.
- IJobScheduler.getAllPendingJobs/getPendingJob: delegate, filter
  to this clone slot's proxy job service, restore guest service
  component; other clones'/host jobs dropped.
- Lifecycle delegates: refContentProvider, addPackageDependency,
  informActivityCreated.

Still empty/blocked on purpose: accessibility service lists (empty
is correct), Vivo methods on a non-Vivo profile, asBinder, host
prefs/symlink isolation, getWindowInsets and other truncated-name
methods until the next log names them exactly.

Compile/device test: UNVERIFIED in authoring environment.
