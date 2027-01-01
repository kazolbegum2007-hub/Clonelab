# Patch244 — one-build bundle over Patch243

Log __25 verdict: Patch243 renderer-crash fix works (RenderGone=0,
cr_seccomp=0). Web resources really load, CORS preflight succeeds
(OPTIONS -> GET/POST ~100ms later), but no page lived 30s, so the
30000ms timeout never reproduced in that log and +35s summaries
never fired. One :443 flow sent ClientHello (1796B) with no byte
back; sent=0 counters had confirmed tracking holes.

## Behavior fix layer
- Patch244.MssClamp: TCP_MAXSEG=1200 before connect on IPv4 TCP
  :443 (PMTU-blackhole layer: large ServerHello flight dropped).
  Fail-open, sampled marker.

## Honest counters / definitive markers (log-only)
- Byte counting outside traceGate; repeat-connect keeps counters;
  connErr/repeat/fd in NetClose; TCP_INFO (state/retrans/unacked/
  sndMss/rtt) instead of SO_ERROR (dup pending-error eating);
  fclose summary; dup2 stale-flow clear; 64-slot eviction of
  summarised/>60s slots; patchlib proof for sendto/recv/read/
  close/socket/dup.
- Patch244.InterceptReturn: api shouldInterceptRequest return
  null-network vs nonnull+status.
- Patch244.Settings snapshot; IndexedDB/localStorage live test
  via Patch244.ConsoleKey; console keyword bypass (timeout/
  login/expire never deduped away); SafeBrowsingHit marker;
  +20s Intercept/Console summaries (export before +35s still
  captures the window); Patch244.Build proof.

Compile/device UNVERIFIED.

## Amend (before first 244 build): "network error try again"
User saw that UI in log __25; neither string reached any log
channel. Timeline: app_error_report POST fired <1s after the
page API burst (fail-fast, not 30s timeout); TypeError reading
'filter' ~4s later; only WebErrors were two images code=-1.
Cause NOT proven from __25. Added log-only markers:
- Patch244.AppErrorReport: n, sincePageMs, sincePrevApiMs,
  prevApi (body invisible by Android design).
- Patch244.VisibleError2/5/20 + VisibleErrorOnReport (+0.8s
  after error report): read-only innerText keyword probe,
  snippet redacted+capped, no DOM mutation.
- ConsoleKey keywords widened (network/try again/offline/
  failed/fail/error) with hard cap 80.
- Patch244.JsDialog: JS alert/confirm/prompt text redacted
  (native Flutter toasts do not pass here).

## Amend #2 — DNS verification layer (log-only, fail-open)
User asked whether DNS could cause the WebView network error.
Main DNS is proven working (api.matchu.app resolves repeatedly,
OPTIONS preflight succeeds = DNS+TCP+TLS to api host works), but
these markers close the remaining DNS-adjacent suspects in the
same build:
- Patch244.DnsAnswer (native path=native/fornet, Java
  path=java/javaAll/javaNet): host, elapsed ms, v4/v6 counts,
  unique IP list (capped), zero=1 for 0.0.0.0/:: answers,
  err=EAI_*/exception on failure. matchu hosts + failures
  unsampled (native bounded 200/process, then sampled; Java via
  recordPine), other hosts sampled per host+answer. Comparing
  java vs native answers for one host shows resolver divergence
  (e.g. different CDN edge from the faked public DNS list).
- NetClose dnsMatch=<host>|none: whether the connect IP was in
  a native DNS answer seen in this process. none = Chromium
  resolved via a path we never saw (netd/DoH) or answer evicted
  from the 16-host cache.
- NetState gains dnsV4/dnsV6 counts (server IPs still never
  logged raw; dnsPublic boolean + privDns already there).
No new syscall (inet_ntop/clock only, already used), no
renderer surface, answer cache updates with tracing off.
Compile/device UNVERIFIED.
