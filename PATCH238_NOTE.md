# Patch238 (includes Patch166-237)
Audit Patch237 + independent layers, each own marker,
no conflict (order: reorder -> DoH off -> fail-fast):
1. Patch232.Ipv4First / Patch234.Ipv4FirstNet native DNS
   reorder; Patch234.JavaIpv4First Java reorder.
2. Patch236.DohOff WebView dns_over_https=off pref.
3. Patch236.DohV6FailFast IPv6 UDP 443/853.
4. Patch237.V6FailFast all global IPv6 connect/send when
   no global IPv6 interface (30s probe, fail-open).
Patch238 hardening: ULA fc00::/7 not counted global and
ULA/IPv4-mapped destinations exempt; probe failure not
cached 30s; Patch238.V6Probe marker shows probe result.
IPv6-capable network: fail-fast layers inert, reorder
only. Compile/device UNVERIFIED.
