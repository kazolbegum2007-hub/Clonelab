# Patch236 (includes Patch166-235)
WebView API 30000ms timeout, log __21: DnsInstall present,
Chromium built-in resolver DoH IPv6 UDP 443 errno=101,
API IPv4 TCP EINPROGRESS. CookieNames none is effect.
- Native: IPv6 UDP 443/853 fail-fast ENETUNREACH,
  marker Patch236.DohV6FailFast. TCP/IPv4 untouched.
- Java: before WebView use merge dns_over_https.mode=off
  into Default/Preferences (temp+rename, only that key,
  unparseable left alone), marker Patch236.DohOff.
Honest limit: if timeout is server/token side, this will
not fix it; markers + timeout presence in next log decide.
