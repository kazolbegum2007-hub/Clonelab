# Patch239 (includes Patch166-238)
Build fix: getifaddrs/freeifaddrs declared only API24+ in NDK
headers (minSdk 21); ::getifaddrs did not compile (CI log).
Resolve both via dlsym(RTLD_DEFAULT), fail-open if absent.
Other Patch232-238 native symbols already GOT/dlsym based.
