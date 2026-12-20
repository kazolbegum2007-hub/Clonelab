# Patch 128 — transport WifiInfo profile delivery

Root cause of Patch 127 null transport: verification checked
field names `mTxLinkSpeedMbps` / `mRxLinkSpeedMbps`, which do
not exist in AOSP WifiInfo. The real fields are `mTxLinkSpeed`
/ `mRxLinkSpeed` (Mbps is only in the getter names). Writing
and verifying the suffixed names silently failed, read-back
always mismatched, and the fail-closed path nulled the
transport info instead of delivering the profile SSID.

Changes (cumulative on Patch 127, changed/new files only):
- IWifiManagerProxy: signal write/neutral/verify accept both
  field spellings; Wi-Fi 7 MLO identity fields
  (mApMldMacAddress, mAffiliatedMloLinks) scrubbed to the fake
  BSSID / empty in transport, neutral and getConnectionInfo
  paths.
- IConnectivityManagerProxy: read-back verification names the
  exact mismatched fields in the marker
  (`fields=mTxLinkSpeed,...`), never logs a real value.
  Verified profile SSID/BSSID/MAC/IP/signal/MLD is delivered;
  any mismatch still fails closed to null transport, never
  the real SSID/BSSID.
- Patch128Marker: `Patch128.TransportWifi.served/fallback`.

Untouched: app/ tree (Manual Clean/Stop/popup/tile), keystore,
app/build.gradle, Patch 109 guard, Patch 124 Chromium, DNS
order, native IP, MediaCodec, WebView data dir.

NOT_DONE: NetworkCallback private-field reflection path
(Patch 111 getter hooks unchanged); DHCP early derived IP;
Patch 126/127 NOT_DONE lists unchanged.

Compile/phone test not done in VM; GitHub Actions green is
compile proof. Phone test: install over 127 without
uninstall, Mako cold launch, Diagnostics should show
Patch128.TransportWifi.served and no read-back mismatch;
Task/login, call + immediate re-call, Manual Clean/Stop.
