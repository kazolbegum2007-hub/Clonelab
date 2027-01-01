# Patch235 (includes Patch166-234)
Audit of 234: core DNS/marker code correct (libblackbox
never GOT-patched, so lazy dlsym cannot recurse into
my_dlsym; relink/memory/marker verified).
Fixes: res_nsend/nquery null-real returns -1/ENOSYS
(fd convention, was -ENOSYS); ResNsend marker string
construction exception-proof; DnsResolver hook public
overloads only.
