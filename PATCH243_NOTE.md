# Patch243 — one-build bundle (cumulative over Patch242)

User asked to stop building repeatedly: everything below ships
in ONE overlay. Unzip at repo root over the Patch242 tree
(241+242 included). Compile/device UNVERIFIED.

## Confirmed bug fixed (behaviour change, the only one)

- **Renderer seccomp crash (log __24) was CloneLab's own
  Patch241 regression.** `traceFlow242` peer discovery called
  `getpeername()` on untracked fds; Chromium's renderer
  seccomp policy does not allow it (arm64 nr=0xcd=205).
  First Mojo IPC after sandbox lockdown killed the renderer
  (cr_seccomp x16, onRenderProcessGone crashed=true x12;
  logs __19-__23 had none). Discovery removed entirely;
  :443/:53 flows are tracked from `my_connect`. No
  exemption (filter is Chromium's; weakening it would break
  isolation). dup()ed fds now copy flow tracking.

## Log-only layers (fail-open, behaviour unchanged)

Native (`NativeIOHook.cpp`):
- `Patch243.Build` install + first :443 connect.
- `Patch243.TlsStage` send1/recv1/send2/recv2 milestones:
  byte counts + msSinceConnect + via. send1 = ClientHello
  size, recv1 = ServerHello flight arrived.
- NetClose/NetStale now carry sendCalls/recvCalls,
  firstSendMs/firstRecvMs; NetClose adds `soError=` read
  only at close (earlier would eat the pending error
  before Chromium's own SO_ERROR check).
- `Patch243.TcpDone` on connect EISCONN (kernel proof TCP
  completed; bonus signal).
- Flood control: non-exempt native lines 100/sec native
  budget before JNI; `/proc/<pid>/task/<tid>/` sample key
  folds tid to `*`. Network markers keep bypass budget;
  `Patch243.` added to cap-exempt prefixes.

Java:
- `WebChromeClientWrapper` (new): JS console capture to
  export, capture-then-forward, original return value.
  Redact before HookAudit (URL host+path only, secrets
  masked, 24+ char runs `<redacted:len=N>`, cap 160),
  distinct/emit caps. `Patch243.Console.<LEVEL>`,
  `Patch243.ConsoleSummary5/35`, `Patch243.ChromeWrap`.
  Only app-set chrome clients wrapped (no safety-net).
- Intercept counting: `Patch243.InterceptFirst`,
  `Patch243.InterceptSummary5/35` (api/web/other counts,
  api paths; query/headers never logged).
- `Patch243.WebError` / `WebHttpError` / `WebSslError`
  (status/code/primary + host+path; handler proceed/cancel
  never called), `Patch243.RenderGone` with count.
- `Patch243.NetState5/35` clone-visible snapshot
  (validated/internet/wifi/cell/vpn, dnsCount+dnsPublic,
  httpProxy present/null, iface, privDns; raw DNS/proxy
  host never logged), `Patch243.DefaultProxy`
  present/absent hook.
- `Patch243.JsBridgeRegister` name+class only; bridge call
  names arrive via console capture.
- `Patch243.LocalStorageKeys5/35` key names + lengths.
- HookAudit value-change allowlist: `Patch243.` prefix.
- Prefs merge also writes `net.quic_allowed=false`,
  `async_dns.enabled=false` (`Patch243.Prefs`); WebView
  effect UNVERIFIED (feature-gated there, unknown keys
  harmless). Silent prefs-skip now markers ERROR.

## Deliberately NOT done

- No UDP/443 QUIC fail-fast (no QUIC traffic in logs;
  could break other clone UDP/443).
- No epoll/poll hook (MessagePump hot path).
- No LinkProperties DNS change (public DNS is intentional
  anti-leak; built-in resolver not using it per DnsUdp=0).
- No JS monkey-patch of bridge, no chrome safety-net,
  no SO_ERROR read before close.

## Test (one build)

Build 243, open Mako clone, login, open task page, wait
>=40s, export diagnostics. Decision table in chat report.
