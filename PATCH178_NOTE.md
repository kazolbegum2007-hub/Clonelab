# Patch178 (includes Patch166-177)
Fixes Patch177 compile error: the readlinkat self-exe check
was inserted into my_openat (same resolveAtPath pattern,
first match) instead of my_readlinkat. Moved to the correct
function. No behavior change beyond Patch177 intent.
