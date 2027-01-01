# Patch210 (includes Patch166-209) markers only, no behavior change
- Patch210.System.exit/Runtime.exit/halt/Process.killProcess/sendSignal/sendSignalQuiet/Activity.finish* : beforeCall marker, stack top 3 guest frames, original runs unchanged
- Patch210.AppClass packer wrapper class, AppOnCreate start/done, Provider start/done per provider
- Patch210.HookInstalled/HookFailed per hook
- Patch210.GaidDenied alongside GaidPaths.blocked
- Installer/signature query markers via ApplicationPackageManager hooks
- Native: Patch210.NativeExit/NativeKill in syscall() for exit/exit_group/kill/tgkill, fall through unchanged. Direct libc exit/_exit/abort GOT hook NOT added (risk, source warns packer hooks those); syscall path + Java cover most, inline svc still invisible.
