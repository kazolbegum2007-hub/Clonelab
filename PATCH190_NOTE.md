# Patch190 (includes Patch166-189)
Fixes the confirmed crash from log __21 22:49:57:
BPackageManager.isInstalled dereferenced a null service
(:black dead) -> NPE not caught by the RemoteException
catch -> FATAL via NotificationManager.cancel.
Fix follows the Patch95 pattern already used 9 times in
the same file: null service returns false, plus a
RuntimeException catch like countRunningPackagesAsUser.
No other behavior change. Compile/device test not run
here; build log is the proof.
Also note: Patch189's generic sensor roster only fires
for unknown/hand-typed models; all device-table models
already have sensor rows, so a normal profile shows no
visible change from 189.
