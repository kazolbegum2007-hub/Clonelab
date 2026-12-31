# Patch175 (includes Patch166-174)
Profile insets: getWindowInsets delegates live state, then
rewrites status-bar (24dp) and gesture navigation-bar (16dp)
source frames at the profile density, so bar heights follow
the profile phone. Best-effort reflection; failure returns the
delegated state unchanged (no crash path).
Not done: camera/mic/sensor model tables (exact per-model
values unknown, wrong values can break camera), accessibility
focus color/stroke (user settings, no profile default).
Compile/device test: UNVERIFIED in authoring environment.
