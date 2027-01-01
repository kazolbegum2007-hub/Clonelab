# Patch245 — one-build bundle over Patch244

Log __26 verdict: DNS innocent, first task page ran 35s+
clean, second income/recharge page failed fast
(app_error_report 843ms after page start, 231ms after
exchange_convert POST, visible "Network error, please
try later"). IndexedDB broken (UnknownError) with
Chromium "Could not open the quota database / Failed to
reset" -- QuotaManager failure, localStorage fine.
Which API call failed and what status/body returned
remain unknown; stale-token theory untested.

## Layers
- Patch245.ApiStatus: in-page fetch/XHR wrapper logs
  method+path+status+ms for api.matchu.app only (no
  body/header/token/query), originals forwarded with
  identical this/arguments/return, fail-open, own
  console cap (80). Injected onPageStarted + re-armed
  onPageFinished, __cl245 guard. Timing limit: a
  request fired before injection lands is missed; SPA
  axios XHRs are created at call time and covered.
- Patch245.TokenAge: cookie token length + first-seen
  age + changed flag, value held in memory only for
  equality, never logged. JS-bridge token itself is
  not observable from here (stated limit).
- Patch245.QuotaState / QuotaQuarantine: server-side,
  only when no clone process runs (Patch225 gate),
  after the legacy sweep. Reports QuotaManager +
  IndexedDB size in legacy and virtual trees, then
  one-time rename-quarantine of the QuotaManager file
  set in both trees (flag file; never delete; cookies,
  Local Storage, IndexedDB data untouched; symlink
  and canonical-parent guards). Chromium recreates a
  fresh quota DB; quarantine is rename-reversible.
- Patch245.Build proof at +20s summary.

Compile/device UNVERIFIED. JS wrapper host-tested in
node (fetch 401 + XHR 200 logged, query stripped,
non-api ignored, re-inject no-op).
