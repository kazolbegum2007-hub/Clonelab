# Patch250 — UA merge + mode markers

Log __31: token in base.gs, no JS bridge, app custom UA erased by UA guard.
Fix: profile UA (device part) + sanitized app suffix tokens only.
Dropped: device/browser tokens, host model/build/device/brand/manufacturer/
hardware/board/display substrings, long hex, @/URL tokens, >8 tokens/>200 chars.
Post-merge leak check: host identifier present and not in profile UA ->
fallback profile-only, marker leakHost=1.
Markers: Patch250.UaMerge (kept names:valueLen, drop counts, leak bool),
Patch250.Mode (page UA names, bridge globals, isNeedToken, ls count,
cookie names), Patch250.Build. Existing Patch247 Req/Resp and
Patch243 JsBridgeRegister show header fill / bridge registration.
Compile/device UNVERIFIED.
