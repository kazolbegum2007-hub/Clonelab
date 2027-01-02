# Patch247
Web login not sticking: log-only, fail-open, values never logged.
- Patch247.Bridge: getAppUser result key names + string lengths
- Patch247.Auth: auth header names+lengths per api endpoint
- Patch247.Resp: code/msg/data-shape for exchange/withdraw/income/user-info
- Patch247.LsKeys: localStorage key names + auth value lengths
- Patch247.QuotaPath: Default subdirs + canonical tail; hex redact
Host JS test (node): bridge token(str:0) seen, header length only,
code/msg/shape captured, no secret value in any log line.
Compile/device UNVERIFIED.
- Amend: Timeline/Store/Env/Req/Equal/Cookie/Native markers (research checklist §6)
- Timeline offsets, bridge typeof/JSON/call count, sessionStorage, IDB databases(), localForage driver, Vuex key len/parse
- Equality bridge vs storage vs header (Bearer stripped), header names sorted, device/sign/ts/nonce, withCredentials, body len/type
- Response Set-Cookie attrs/CORS/Date delta, document.cookie names, UA/lang/tz/screen/SW, native cookie flags/suffix category/process/WebView version
- Caps in JS + console cap 300, dedup allowlist, redact cap 400

Build fix (log logs_144045199464): getDataDirectorySuffix not in compileSdk 28, now reflection-only; stray unary '+' before inject JS string removed. Compile/device still UNVERIFIED.
