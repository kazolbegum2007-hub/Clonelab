# Patch166 — blocked-but-answerable getters (diagnostics __8)

Fixes, from the 2026-12-31 19:33 Mako log blocked list:
- IWindowManager.hasNavigationBar: functional delegate (layout state).
- INotificationManager.getNotificationDelegate: functional delegate;
  the package arg is already rewritten to the host package, so it
  answers the clone's own delegate (setNotificationDelegate already
  delegated the same way).
- IVibratorManagerService.getVibratorIds: functional delegate
  (hardware presence only).
- IUserManager.getProfileType: functional delegate (primary type).
- IActivityManager.getMemoryInfo: profile RAM fill (same formula as
  Patch125 public-API fake); never delegates host RAM.
- IJobScheduler.getAllPendingJobs / getPendingJob: delegate then
  filter to this clone slot's proxy job service and restore the
  guest's original service component from the job record; other
  clones'/host jobs are dropped, never leaked.
- Lifecycle delegates: refContentProvider, addPackageDependency,
  informActivityCreated (framework bookkeeping, no identity return).

Left blocked on purpose: host prefs/symlink isolation, asBinder raw
binder, Vivo-only methods on a Samsung profile, accessibility
service lists (empty is the clone-correct answer), display-info
getters (would contradict profile resolution), unknown AppOps/
autofill methods whose full names are truncated in the log.

Compile/device test: UNVERIFIED in the authoring environment
(no JDK/Android SDK); build and send a fresh diagnostics log.
