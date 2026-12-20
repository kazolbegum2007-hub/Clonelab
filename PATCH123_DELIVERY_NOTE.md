# Patch 123 — home screen tile jump + Call mode bar removal (2026-12-20)

User report: cloned-app tiles on CloneLab home screen move/jump up when
Manual Clean runs; the top force-stop ("Stop others" / Call mode) mode
stops other clones except the last-opened one and is no longer needed
because each tile now has its own red Stop button (Patch 114/121);
clean and the bar happen at the same time, causing the movement.

Root cause: the Call mode bar (Patch 115) sits above the RecyclerView
in fragment_apps.xml, GONE when no clone runs and VISIBLE when at
least one runs. Appearing pushes the whole grid down; disappearing
(e.g. clean force-stops the last running clone) pulls it up — the
jump the user saw. RecyclerView's default item animator also animated
notifyDataSetChanged refreshes after clean/stop.

Changes (3 files vs Patch 122):
- fragment_apps.xml: Call mode bar removed entirely; RecyclerView
  constrained to parent top. Grid position now never changes.
- AppsFragment.kt: stopOthersForCallMode / updateCallModeBar /
  appNameFor, lastLaunchedPackage, runningSinceMs session-age stamps
  and all call sites removed. itemAnimator = null and
  setHasFixedSize(true) so clean/stop refresh cannot move tiles.
  Manual Clean (blue, Patch 121/122 popup flow) and per-tile red
  Stop unchanged. Launch, long-press menu, drag-reorder unchanged.
- strings.xml: call_mode_* and session_age_warning strings removed
  (no other references; grep-verified).

Note: the 20-minute session-age warning lived in the removed bar, so
it is gone too. Manual Clean + red Stop are the replacement workflow.

Safety: UI-only removal, fail-open paths untouched, no data/identity/
call code touched. Keystore/build.gradle unchanged, installs over
Patch 122 without uninstall. NOT compiled in VM, NOT phone-tested;
GitHub Actions green is compile proof.

Phone test: install over 122; open home screen with a clone running
(no top bar); Manual Clean a running clone (popup -> Force Stop +
Clean) and a stopped clone — tiles must not move; red Stop still
works; tile tap still launches; drag-reorder still works.

User clarification 12:43: Stop or Clean, tile must keep exact
position/order, no re-sort by running state. Verified in code: tile
order comes only from the saved user sort list (AppsRepository /
AppsSortComparator); running state never sorts. Stop/Clean paths only
notifyDataSetChanged (red button hide/show), never setItems/reorder.
With bar removed + itemAnimator null, position/order is stable.
