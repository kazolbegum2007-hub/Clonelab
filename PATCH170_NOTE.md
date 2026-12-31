# Patch170 (includes Patch166+167+168+169)

- LiveTrace value preview 48 -> 160: blocked method names are no
  longer truncated anywhere in diagnostics.
- Delegates: IPackageManager.notifyDexLoad and
  IActivityManager.setRenderThread (framework bookkeeping, no
  identity return); IWindowManager.getWindowInsets (live layout
  state; empty insets break layout/keyboard).
- File/path blocks are labelled "file/path" in marker detail,
  separate from API-method blocks (method answered empty).
- Device-appropriate blocks stay blocked: brand methods for a
  different profile brand (Patch168/169 gate), isInstantApp
  false, accessibility lists empty, host prefs/symlink isolation,
  asBinder.
Compile/device test: UNVERIFIED in authoring environment.
