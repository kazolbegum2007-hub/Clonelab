# Patch234 (includes Patch166-233)
Log __20 audit: build was Patch225-era, Ipv4First absent.
API host already IPv4 in guest; errno101 was Chromium
built-in resolver/DoH IPv6, bypassing getaddrinfo.
Fix: android_getaddrinfofornetwork IPv4-first, Java
InetAddress/Network reorder, DnsResolver/res markers,
Patch234.DnsInstall install proof at bind (guest+renderer).
Limit: built-in resolver/DoH still bypasses reorder.
