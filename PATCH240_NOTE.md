# Patch240 (includes Patch166-239)
Log __22 evidence: Patch238.V6Probe="global ipv6 present"
while global IPv6 TCP connect kept errno=101. Address
exists (SLAAC) but no IPv6 route, so Patch237 fail-fast
never armed; Patch237.V6FailFast absent in all 4 logs.
CookieNames none is not proof: onPageFinished fires before
SPA login XHR, HookAudit dedup swallowed later values.
Layers, each own marker, fail-open:
1. Patch240.V6Route routability probe (UDP connect route
   lookup, no packet); addr+no-route = no usable IPv6.
2. Patch240.V6LatchSet/V6Latch observed-ENETUNREACH latch
   120s, cleared by successful/EINPROGRESS v6 connect.
3. Patch236.DohV6FailFast now gated on no-usable-IPv6
   (was unconditional, broke QUIC/DoH on working IPv6).
4. Patch240.DnsUdpSend/DnsUdpReply log-only UDP/53 proof
   of Chromium resolver path (8.8.8.8/1.1.1.1 from
   LinkProperties); send without reply = DNS blackhole.
5. Patch240.CookieRecheck5/35 cookie names/lengths at
   +5s/+35s; HookAudit value-change write for login
   markers (Patch223.CookieNames/LocalStorageKeys).
Honest limit: root cause of the 30000ms timeout itself is
still unproven (log __22 run too short, no timeout line,
no success proof). Next log decides: V6Route/Latch +
DnsUdp reply presence + CookieRecheck35 + timeout line.
Compile/device UNVERIFIED (host syntax test of new native
helpers only).
