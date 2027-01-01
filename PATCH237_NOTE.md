# Patch237 (includes Patch166-236)
Research: WebView may ignore dns_over_https pref (DoH is
browser feature); UDP connect already ENETUNREACH by kernel,
so Patch236 alone unreliable. Command-line/variations not
available to production WebView app; proxy excluded.
More reliable: if no global IPv6 interface (probe cached
30s, fail-open), fail-fast all global IPv6 TCP/UDP
connect/sendto/sendmsg ENETUNREACH so Happy Eyeballs falls
to IPv4 immediately. IPv6-capable network untouched;
link-local/multicast/loopback untouched.
Marker Patch237.V6FailFast.
