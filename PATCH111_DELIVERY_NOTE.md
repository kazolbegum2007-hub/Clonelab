# CloneLab Patch 111 — delivery note

Base: Patch 110 tree. Install: unzip at repo root (files land in
place, no wrapper folder), push, GitHub Actions build, install APK.

**Honest limits first:** NOT compiled in the VM as a whole (no
generated AIDL/mirror sources there). What was checked: host
`g++ -fsyntax-only` of NativeIOHook.cpp and BoxCore.cpp with stub
headers (only pre-existing JDK-vs-Android jni.h warnings), a host
harness that compiled and ran the extracted netlink-MAC-rewrite
code (rewrite OK, malformed fail-open OK, RTM_NEWADDR untouched
OK), `javac` of the new Patch111NetworkCallbackHook.java against
stubs, brace/paren balance on every changed file, Kotlin
post-1.4 API scan (clean), no strings.xml/XML changed. Scans do
NOT prove compilation. **GitHub Actions green is the compile
proof.** Not phone-tested.

All items fail-open: any hook failure leaves the previous
behaviour in place. Call/video/camera paths untouched. IP
addresses are never rewritten anywhere in this patch (Agora /
WebRTC ICE uses the local IP for call setup).

## Item 1 — Native MAC profile value (ioctl / getifaddrs / netlink)

Slot investigation verdict: the GOT patcher was never broken.
Diagnostics #13's HookHealth header is
`pkg=com.google.android.webview:sandboxed_process16` — not Mako —
and its counts are an early snapshot (installs=4, libs
scanned=24) before Mako's own libs loaded. Mature Mako-process
exports show the slots land: installs=21, scanned=209,
ioctl=3, getifaddrs=2, netlink=6. "libs newly patched" counts
every newly processed lib, not slot-bearing libs, which made
"patched=16, slots=0" look like a failure. Slots exist only in
libs that import the symbol; dlopen rescans patch each lib as
it loads. Patch 111 adds per-lib `NativeIO.patchlib` lines for
ioctl/getifaddrs/sendmsg/recvmsg/recvfrom so the next export
proves which lib each slot landed in.

Rewrite (MAC bytes only, wlan0/wlan1 = profile MAC, p2p0/eth0 =
per-interface derived — the same
`VirtualUserSettings.effectiveMacAddressBytesForInterface`
bytes Java serves, pushed via new
`NativeCore.setNativeMacProfile` from BlackBoxLoader after
applyUserProfile; until pushed, no rewrite):
- `ioctl(SIOCGIFHWADDR)`: `ifr_hwaddr.sa_data` overwritten on
  success for Ethernet-family replies.
- `getifaddrs`: AF_PACKET `sockaddr_ll.sll_addr` overwritten
  (halen >= 6). AF_INET/AF_INET6 entries untouched.
- Netlink `RTM_NEWLINK` replies on recv/recvmsg/recvfrom
  (recvfrom is a new GOT entry): multipart walk, IFLA_IFNAME +
  IFLA_ADDRESS, every length bounds-checked, malformed =
  remaining bytes untouched. Only on verified NETLINK_ROUTE
  fds. RTM_NEWADDR (IP) never touched.
- Trace: rewritten calls log source NATIVE-FAKE with the
  profile MAC (the fake value, never the real one).
- Verify: HookHealth aggregate ioctl/getifaddrs/netlink slots
  in a Mako process after Mako fully loads (not the WebView
  sandboxed process), `NativeIO.patchlib` lines naming the
  libs, LiveTrace NATIVE-FAKE lines when Mako reads the MAC.

## Item 2 — Wi-Fi signal values + NetworkCallback delivery scrub

- `VirtualUserSettings.effectiveWifiFrequencyMhz/RssiDbm/
  LinkSpeedMbps/Tx/Rx`: deterministic per profile (Android ID +
  model seed, Patch 110 style). Frequency from real 2.4/5 GHz
  channels, RSSI -45..-65, link speed plausible for the band.
- Applied to `getConnectionInfo` WifiInfo and transport
  WifiInfo (reflection field sets, per-field fail-open). Scan
  result [0] (the connected AP) now reports the same
  frequency/RSSI.
- NetworkCallback deliveries: scrubbed at READ time by new
  `Patch111NetworkCallbackHook` — Pine hooks on WifiInfo
  getters (SSID/BSSID/MAC/IP/link speed/TX/RX/frequency/RSSI)
  and LinkProperties getters (link addresses = profile IP,
  DNS = Patch 94 order, routes = profile gateway). The
  callback binder is never wrapped, so
  register/unregister matching cannot break; no delivered
  object is mutated. Our own fake-building reads are guarded
  so they still see the real getters.
- Verify: HookHealth `fake.Patch111NetworkCallbackHook.install`
  OK; Hook audit `Pine.WifiInfo.*` / `Pine.LinkProperties.*`
  PROFILE lines when Mako reads callback deliveries.

## Item 3 — Telephony scalars (1 fake SIM)

ITelephonyManagerProxy: getPhoneCount / getActiveModemCount /
getSimCount = 1; getDataNetworkType(+ForSubscriber),
getVoiceNetworkTypeForSubscriber, getNetworkType,
getNetworkTypeForSubscriber (was real passthrough) =
`effectiveDataNetworkType()` (NR=20 for 5G table models,
LTE=13 otherwise); isNetworkRoaming(+ForSubscriber) = false;
getDataState = DATA_CONNECTED; getServiceState(+ForSubscriber)
= in-service, not roaming, profile operator, radio tech =
same network type (real parcel copy scrubbed by reflection,
fresh state on failure); getSignalStrength(+ForSubscriber) =
good LTE reading (level 3) built by reflection, legacy-field
fallback. Binder names absent on a version never match.

## Item 4 — Property keys

- `ro.build.version.release_or_codename` = effective release
  (Java resolver + fake build.prop; native allowlist already
  covers `ro.build.`).
- `ro.sf.lcd_density` = effectiveScreenDensityDpi ONLY when a
  screen preset is set (model panel wins, Patch 110 rule);
  no preset = real value passes through, never "". Java
  resolver, fake build.prop, and native allowlist updated.
  Note: SystemProperties.getInt is not hooked (only the two
  get(String) overloads, as before).

## Item 5 — DhcpInfo DNS order

Aligned with LinkProperties (Patch 94): real DNS first
(dns1 = real primary/secondary), profile gateway appended
(dns2). Real DNS is never removed; gateway-only only when the
real reply had none. (Before: gateway was dns1, real was dns2.)

## Item 6 — Microphone generic identity getters

Builtin mic only, same rule as description/address:
getSensitivity -37 dBFS, getMaxSpl 130, getMinSpl 30,
getDirectionality OMNI, getPosition (0,0,0) fresh per call.
Recording path untouched (AudioRecord/MediaRecorder never
consult these). Frequency response / orientation stay real.

## Item 7 — Diagnostics display + legacy install spread

- Screen line shows the EFFECTIVE screen (Patch 110 rule), not
  the raw preset (1240x2772 preset on Pixel 7a now displays
  1080x2400 @ 420).
- Stale GAID/FID "no hook exists" text corrected in Identity
  header and Persona check: hooks exist (Patch 71/72/73/85),
  UNVERIFIED from host Diagnostics, proof is clone-side rows.
- Persona expected Build fields now include the Patch 110 set
  (BOOTLOADER, CPU_ABI/2, SECURITY_PATCH, BASE_OS, TIME,
  SUPPORTED_ABIS/32/64).
- Legacy install-time migration (stored value 0 only; stored
  times never rewritten): per-package deterministic spread
  over the 30 days before the base, so legacy packages no
  longer all migrate to the identical second.

## Phone test steps

1. Unzip at repo root, push, GitHub Actions green.
2. Install APK. Module OFF: open Mako clone — must open
   normally (logo, login/home).
3. Module ON: open Mako, start a video call — call connects,
   injected video shows, hang up and immediately call again —
   video starts immediately, no stutter regression.
4. Open Task/Credit page — loads (Patch 110 renderer fix
   intact).
5. Diagnostics export AFTER Mako has fully loaded and a call
   was made: check HookHealth NativeIOHook aggregate in the
   Mako process (ioctl/getifaddrs/netlink slots > 0 expected
   once Mako libs are loaded), NativeIO.patchlib lines,
   Screen line = effective panel, Persona GAID/FID =
   UNVERIFIED (not REAL), fake.Patch111NetworkCallbackHook
   row OK.

## NOT_DONE

- Native MAC: libc-internal calls, /apex system libs, static
  code and raw syscalls still bypass the GOT patcher (engine
  limit, unchanged). Multi-iov recvmsg netlink replies are
  not rewritten. Interfaces other than wlan0/wlan1/p2p0/eth0
  keep real MACs (same scope as Java).
- NetworkCallback: an app reading delivered WifiInfo/
  LinkProperties private fields by reflection still sees real
  values (getter reads are scrubbed).
- Telephony: PhoneStateListener / TelephonyCallback deliveries
  (ITelephonyRegistry) are not scrubbed; ServiceState fields
  that moved across versions may keep real values (each set
  is independent fail-open).
- ro.sf.lcd_density via SystemProperties.getInt and native
  readers that cached the value before the profile loaded.
- Microphone frequency response / orientation stay real.
- Public IP, camera stream-map/fake camera IDs, GPU/Widevine
  NDK, barometer/step synthetic, permission trim, audit fixes
  (allowBackup etc.) — out of scope, unchanged.
