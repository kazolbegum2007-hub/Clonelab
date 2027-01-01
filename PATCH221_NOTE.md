# Patch221 (includes Patch166-220)
Audit of 220: cookie flush missing (login loss on force-stop)
-> flush in onPageFinished, marker Patch221.CookieFlush.
Prefs allow tightened seg==6 Java+native (no subpath).
Overlay op24 noteOperation delegates like checkOperation.
Fix2/3/4/6 audited OK. Compile/device UNVERIFIED.
