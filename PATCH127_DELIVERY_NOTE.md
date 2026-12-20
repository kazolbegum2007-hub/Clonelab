# Patch 127 Delivery Note

ভিত্তি: Patch 126 tree। শুধু `Bcore/`-এর ভিতরে বদল; `app/` tree byte-identical,
keystore আর `app/build.gradle` অপরিবর্তিত। ManualClean / Stop / Force Stop popup /
tile UI, Patch 109 isInit guard, Patch 124 Chromium carve-out, DNS order, native IP,
MediaCodec, WebView data dir ছোঁয়া হয়নি।

**Compile বা phone test করা হয়নি।** GitHub Actions compile green হওয়াই প্রথম প্রমাণের
ধাপ, তারপর ফোনে পরীক্ষা। সব পথ fail-open (bind/launch/call ভাঙবে না); marker
`Patch127.*` (served / fallback+reason / null / REAL আলাদা, count deduped:
প্রথমবার, তারপর 10/50/100/500/প্রতি 1000)।

## Audit blocker fix (একই Patch 127, পুনঃডেলিভারি)

স্বাধীন audit-এ ধরা তিনটি blocker ঠিক করা হয়েছে; ফাইল তালিকা একই 15টি,
`app/` tree এখনো byte-identical।

1. **Recycled re-init-এ ভুল user-এর tz/locale** — আগে
   `seedSnapshot` প্রথম seed-এর পর আর বসত না: bind-এর আগে process অন্য
   user-এর জন্য re-init হলে holder নতুন user-এর হতো, কিন্তু timezone/locale
   আগের user-এর থেকে যেত, marker তবু নতুন user-এর মান বলে চালাত। এখন
   bind/loader শেষ হওয়ার আগে re-seed হয় (holder + tz + locale একসাথে,
   আসল host default প্রথম seed-এই ধরা থাকে, re-seed-এ বদলায় না; নতুন
   user-এর zone/tag না থাকলে host default ফিরে আসে)। Seed read-back যাচাই
   হয়; marker-এ `reseeded`, `priorSeedUser`, `tzLocaleVerified` থাকে,
   যাচাই ব্যর্থ হলে served নয়, fallback REAL। Bound/loader-শেষ process
   মাঝপথে overwrite হয় না; কিন্তু সেখানে আগের user-এর মান থেকে গেলে
   marker এখন `Snapshot.preload.fallback` REAL-এ তা স্পষ্ট বলে
   (আগে BY_DESIGN skip বলে চালাত)। Re-seed ব্যর্থ হলেও marker-এ
   `priorSeedUser=... retained` থাকে।
2. **Transport WifiInfo reflection fail-এ আসল caps ফেরত** — সব fail পথ
   এখন fail-closed: `getTransportInfo` reflection ব্যর্থ হলে (API 31+)
   আসল capabilities আর ফেরত যায় না — transport null, neutral scrub,
   rebuilt, empty, শেষে null caps, এই ক্রমে। `transportInfoOf` ব্যর্থ
   হলে আগে null ফেরত দিয়ে মিথ্যা "null সফল" দেখাত; এখন failed read
   আলাদা sentinel, শুধু confirmed null-ই সফল, field দিয়ে দ্বিতীয়
   read channel-ও আছে। Rebuild/empty-ও ব্যর্থ হলে আসল caps নয়, null।
   Neutral scrub আর profile scrub দুটোতেই এখন IP ও signal field
   read-back যাচাই হয় (আগে set করেই সফল ধরা হতো); যাচাই ব্যর্থ হলে
   PROFILE marker নয়, fail-closed পথ। Profile scrub-এ BSSID/MAC/IP/
   signal হুবহু মিল আর SSID field-এ profile SSID আছে কিনা যাচাই হয়।
3. **Stale timezone স্থায়ী হয়ে যাওয়া** — host write বাইপাস করে guest
   revive হলে, profile timezone host zone-এ বদলে বা মুছে ফেললেও
   `captureDefaults` পুরনো snapshot zone-ই রেখে দিত আর guest refresh
   সেটাই snapshot-এ আবার লিখে stale মান স্থায়ী করে ফেলত। মূল কারণ:
   holder-এ timezone field নেই, loader timezone মুছলে Java default
   reset করে না, তাই snapshot seed আর loader-এর মান আলাদা করা যেত না।
   এখন loader-ই authoritative: capture loader-এর profile prefs থেকে
   (একই ফাইল/কী, Patch 119 repair-সহ) timezone পড়ে। Loader timezone
   থাকলে সেটাই জেতে (host zone-এর সমান হলেও); মুছে ফেলা/না থাকলে
   snapshot zone বাদ — profile country থাকলে country-derived zone,
   না থাকলে host default ফিরে আসে আর কিছু capture হয় না। Refresh
   তখন সংশোধিত মান বা কোনো timezone-ই লেখে না, পুরনোটা আর ফিরে আসে
   না। Marker detail-এ `source=loader-prefs` /
   `country-loader-tz-cleared` / `none-loader-tz-cleared`,
   `loaderTz`, `snapshotTz`, `snapshotDiscarded` থাকে; host write আর
   guest refresh marker-এও `tz=` থাকে। Capture নিজে ব্যর্থ হলেও আগের
   seed captured থেকে যায় না, refresh পুরনো মান লিখতে পারে না।

## 1. Snapshot preload (early profile)

- সমস্যা: hook install হয় `handleBindApplication`-এ, profile load হয় তার পরে
  `onBeforeCreateApplication`-এ। ঐ early window-তে holder খালি থাকায় timezone
  host মানে fallback করত (এক launch-এ fallback count 50+), WifiInfo null করতে
  হতো, derived মান খালি user-0 holder থেকে আসত (XX placeholder)।
- Host লেখে: `BlackBoxCore.startActivity` (tile/shortcut সব host launch এই পথে
  যায়, main process-এ) guest শুরুর আগেই profile prefs থেকে per-user plain
  snapshot ফাইল লেখে: `blackbox/system/profile-snapshot-<userId>.txt`
  (Properties text, version + user_id + SHA-256 checksum, temp ফাইল + rename)।
  Profile save screen `app/` tree-তে, এই প্যাচে ছোঁয়া হয়নি — save-এর পর launch
  write-ই snapshot হালনাগাদ করে guest শুরুর আগে। Save মুহূর্তে লেখা হয় না
  (NOT_DONE দেখুন)।
- Guest পড়ে: `BActivityThread.initProcess`-এ, identity (userId) জানার প্রথম
  মুহূর্তে, bind ও hook install-এর আগে। শুধু plain file read — load-এর ভিতরে
  WebView/UA/PackageManager/binder কিছুই নেই। Holder seed হয়, timezone/locale
  snapshot আগেই seed হয় (Java default-সহ, loader যেভাবে বসায়)। Side effect
  (native MAC push, /proc-/sys redirect, location IPC seed, proxy install)
  আগের জায়গাতেই থাকে, loader-এর সময়েই হয়।
- Loader আগের মতোই `clear()` করে profile store থেকে আবার seed করে; snapshot
  শুধু early window-র জন্য, দ্বিতীয় profile store নয়। Loader শেষে
  `captureDefaults`-এর পর guest authoritative holder থেকে snapshot refresh
  করে, যাতে host write বাইপাস করা launch-এর পরেও পরের start হালনাগাদ পায়।
- Snapshot missing/corrupt/wrong-user/wrong-version/checksum mismatch হলে কিছুই
  seed হয় না, বর্তমান পথ হুবহু চলে, marker-এ reason থাকে
  (`Snapshot.preload.fallback` REAL)। Bind থেকে কখনো throw হয় না। Device-এর
  tzdb-তে নেই এমন timezone নাম থাকলে শুধু ঐ field বাদ যায়, পুরো snapshot নয়।
- Capture reconciliation: loader-এর holder-এর locale/country snapshot-এর সাথে
  মিললে snapshot zone থাকে (loader নতুন zone বসালে সেটাই জেতে); না মিললে
  snapshot stale ধরে বাদ, seed-এর আগের host default ফিরিয়ে normal capture চলে।
- Snapshot-এ নেই: proxy credentials, camera/mic media setting, backup profileId।
- `isIdentityReady()` = profileLoaded অথবা snapshotSeeded। Identity উত্তর
  (Wifi, timezone/locale, Bluetooth/display/input/storage/battery/fingerprint
  feature ইত্যাদি) early-তেই profile মান দেয়। DNS gateway append-এর timing
  আগের মতোই `isProfileLoaded` দিয়েই হয় — DNS order অপরিবর্তিত।
- Marker: `Patch127.Snapshot.write.served/fallback`,
  `Snapshot.preload.served/fallback/skipped`, `Timezone.served/fallback`।

## 2. Transport WifiInfo null-fail fix

- মূল কারণ: `nullTransportInfo` reflection-এ `setTransportInfo(Object)` খুঁজত,
  কিন্তু API 31+ থেকে আসল signature `setTransportInfo(TransportInfo)` — মিলত
  না, null ব্যর্থ হতো, early window-তে আসল SSID/BSSID ফেরত যেত।
- এখন ক্রম: সঠিক `TransportInfo` signature (reflection, hidden API সরাসরি
  নয়), তারপর Object/WifiInfo আকার, তারপর `mTransportInfo` field — প্রতিবার
  read-back যাচাই। Null না হলে WifiInfo neutral scrub (SSID/BSSID null, MAC
  `02:00:00:00:00:00`, IP 0.0.0.0, signal unknown) read-back যাচাইসহ। তাও
  ব্যর্থ হলে transport/capability/bandwidth copy করে transport-ছাড়া নতুন
  NetworkCapabilities; শেষ fallback খালি capabilities। Early/pre-profile
  উত্তর null বা neutral বা profile — আসল SSID/BSSID কখনো নয়, throw-ও নয়।
- Profile scrub ব্যর্থ হলেও একই নিরাপদ পথ (আগে আসলটাই ফেরত যেত)।
- WifiInfo getter hook (NetworkCallback delivery): early-তে derived XX
  placeholder-এর বদলে neutral unknown (`<unknown ssid>`, BSSID null, MAC
  placeholder, IP 0, signal -1/-127); supplier ব্যর্থ হলেও neutral, আসল নয়।
  `WifiInfo.toString` summary-ও একই মান দেয়। Snapshot থাকলে প্রথম call থেকেই
  profile SSID/BSSID/MAC/IP।
- `getConnectionInfo`: identity setter ব্যর্থ হলে null (আগে আসল SSID/BSSID
  সহ object ফেরত যেতে পারত); scan/saved/factory-MAC early-তে empty/placeholder,
  snapshot থাকলে profile।
- Marker: `Patch127.TransportWifi.served/null/fallback`,
  `WifiGetter.served/fallback/null`, `EarlyWifi.served/null/fallback`।

## 3. SystemProperties Java path persist timezone/locale

- মূল কারণ: Java `SystemProperties.get/getWithDefault` hook শুধু operator আর
  ro.* resolver ডাকত; Patch 126-এর persist resolver শুধু native আর typed
  পথে (`fakeSystemProperty`) চলত। তাই Java পথে `persist.sys.timezone`,
  `persist.sys.locale/language/country`, `ro.product.locale*` সবসময় আসল
  host মান দিত।
- এখন Java পথও একই resolver ডাকে (hot-path prefix gate সহ)। Snapshot seed
  থাকায় প্রথম call থেকেই profile timezone/locale। Profile মান না থাকলে আসল
  মানই থাকে, marker REAL — profile বলে চালানো হয় না। Exception হলে covered
  key-তে `""`, আসল মান নয়।
- Marker: `Patch127.SystemProp.served` PROFILE / `.fallback` REAL বা EMPTY+reason।

নতুন ফাইল: `Patch127Snapshot.java`, `Patch127Marker.java`। মোট বদলানো/নতুন
ফাইল 15টি (14 Java + এই note)।

## NOT_DONE (কারণ সহ)

- **Profile save মুহূর্তে snapshot write** — save screen `app/` tree-তে, এই
  প্যাচে app অপরিবর্তিত রাখার শর্ত। Save-এর পরের launch write guest শুরুর
  আগেই snapshot হালনাগাদ করে, তাই save-then-launch পথে early মান হালনাগাদই
  থাকে। Host write বাইপাস করে guest revive হলে early window আগের
  snapshot-ই preload করে (শুধু timezone/model বদলে locale/country একই
  থাকলে early window পুরনো মান দিতে পারে — আসল মান কখনো নয়), কিন্তু
  loader-এর পর capture loader prefs থেকে সংশোধন করে আর refresh
  সংশোধিত snapshot লেখে, তাই stale timezone আর স্থায়ী হয় না;
  পরের start থেকে early মানও হালনাগাদ।
- **Proxy/camera/mic early seed** — proxy credential snapshot-এ রাখা হয়নি,
  ProxyHook আর media side effect loader-এর সময়েই থাকে (নিরাপত্তা + আচরণ
  অপরিবর্তিত রাখতে)।
- **NetworkCallback delivered object-এর private field** — getter/toString
  scrub হয়েছে; reflection দিয়ে field পড়লে আসল মান দেখা যেতে পারে
  (Patch 111-এর আগের সীমা, অপরিবর্তিত)।
- **`getConnectionInfo` IP field reflection ব্যর্থ হলে** — SSID/BSSID/MAC
  profile থাকে, আসল local IP থেকে যেতে পারে (আগের আচরণ, ERROR marker থাকে)।
- **DHCP early IP** — snapshot না থাকলে early DHCP derived IP দেয়; DNS order
  ছোঁয়ার ঝুঁকিতে বদলানো হয়নি।
- **Bound recycled process-এ আগের user** — bind হয়ে যাওয়া process অন্য
  user-এর জন্য re-init হলে holder/tz/locale মাঝপথে বদলানো হয় না
  (live clone ভাঙার ঝুঁকি; bind/loader-ও আবার চলে না, এটা আগের
  আচরণ)। এখন marker fallback REAL-এ তা স্পষ্ট বলে; ঠিক হতে process
  মরতে হয়। Bind-এর আগের re-init re-seed হয়ে ঠিক হয়।
- **Loader অসম্পূর্ণ বা prefs অপঠনীয় হলে capture** — snapshot zone
  বাদ যায়; holder country থেকে derived zone দাঁড়াতে পারে
  (`source=country-loader-unfinished` /
  `country-prefs-unreadable`)। Loader অসম্পূর্ণ থাকলে refresh কিছু
  লেখে না, তাই derived মান snapshot-এ স্থায়ী হয় না; পরের সফল
  launch-এ loader timezone আবার জেতে।
- **Rebuilt capabilities-এর copy** — transport ছাড়া rebuild-এ
  transports/capabilities/bandwidth/signal copy-র কোনো ধাপ ব্যর্থ
  হলে ঐ অংশ default থাকে; আসল WifiInfo কখনো ফেরত যায় না, marker-এ
  rebuilt/empty/null কোনটা গেল তা থাকে।
- Patch 126-এর NOT_DONE তালিকা (camera key, audio productName, sensor roster,
  GPU/font, DownloadManager, SAF/MediaStore, interface address ইত্যাদি)
  আগের মতোই বাকি।

## Scan যা চালানো হয়েছে

- Changed/new ফাইল তালিকা p126-এর সাথে diff করে; `app/` tree-তে কোনো বদল
  নেই, XML/Kotlin/gradle/keystore ফাইল বদলায়নি।
- Brace/paren/bracket balance (lexer দিয়ে) সব বদলানো Java ফাইলে ঠিক।
- JDK parser দিয়ে 14টি Java ফাইল parse — syntax error 0। এটা compile নয়:
  Android SDK দিয়ে compile করা হয়নি, type/API যাচাই Actions-এই হবে।
- Duplicate import নেই; added line-এ apostrophe-ওয়ালা string literal নেই।
- Hidden API সরাসরি ব্যবহার নেই: TransportInfo/setTransportInfo/
  getTransportInfo/mTransportInfo সব reflection string দিয়ে; SystemProperties
  সরাসরি ডাকা হয়নি।
- Independent self-audit-এ ধরা পড়ে ঠিক করা: অজানা timezone-এ পুরো snapshot
  বাতিলের বদলে field-drop, snapshot temp ফাইল per-process (host/guest একই
  tmp নামে race), Wifi getter supplier ব্যর্থতায় real-এর বদলে neutral,
  SystemProperties hot-path prefix gate।
- Audit blocker fix-এর পর re-scan: changed/new ফাইল তালিকা আগের মতোই
  15টি (14 Java + এই note), `app/` tree byte-identical, JDK parser-এ
  14টি Java ফাইল syntax error 0, duplicate import নেই, added line-এ
  apostrophe-ওয়ালা string literal নেই, TransportInfo/setTransportInfo/
  getTransportInfo/mTransportInfo এখনো শুধু reflection string দিয়ে,
  SystemProperties সরাসরি ডাকা হয়নি। Compile এখনো হয়নি — Actions-ই
  প্রথম প্রমাণ।

## ফোনে পরীক্ষার ক্রম

1. GitHub Actions compile green।
2. Patch 126-এর ওপর uninstall ছাড়া install; profile/login/data থাকে কিনা।
3. Mako cold launch (tile থেকে) + login অবস্থা। Diagnostics-এ
   `Patch127.Snapshot.write.served` (host-launch) আর
   `Snapshot.preload.served` (tz/locale/country সহ) আছে কিনা।
4. Timezone: `Patch127.Timezone.served` প্রথম দিকেই, `Timezone.fallback`
   count আগের 50+ থেকে কমে কিনা; `SystemProp.served`
   persist.sys.timezone=profile zone কিনা।
5. Wifi: `TransportWifi.served` profile SSID, early-তে আসল SSID/BSSID কোথাও
   নেই কিনা; `WifiGetter.served` profile মান।
6. Profile বদলে (timezone/country) save করে আবার launch: early মান নতুন
   profile-এর কিনা। Snapshot ফাইল মুছে/নষ্ট করে launch: fallback marker +
   আগের আচরণ, crash নয়।
   Audit fix যাচাই: timezone মুছে বা host zone বসিয়ে save করে launch —
   capture marker-এ `source=country-loader-tz-cleared` বা
   `loaderTz=<host zone>`, `snapshotDiscarded=true` আর refresh
   marker-এ নতুন `tz=` (পুরনো zone নয়) আছে কিনা; আবার launch-এ
   early timezone-ও সংশোধিত কিনা। অন্য user-এর clone একই process-এ
   re-init হলে preload marker-এ `reseeded=true` নাকি bound বলে
   fallback REAL তা দেখা।
7. Task H5 load/login; Claude login page + Play/GMS gate।
8. Call + সাথে সাথে re-call; camera বেজে বেজে করে কিনা, video সাথে সাথে
   শুরু হয় কিনা, remote audio/video recording দিয়ে প্রমাণ।
9. Image picker/download; keyboard; Bluetooth নাম/address।
10. Manual Clean, Stop, tile UI অপরিবর্তিত; Force Stop popup flow।
11. পুরো Diagnostics export; `Patch127.*` served/fallback/REAL marker দেখে বিচার।

## Compile fix (supersedes first 127 zip)
GitHub Actions failed with 3 errors: the no-arg `NetworkCapabilities()` constructor is hidden API (SDK stub exposes only the copy constructor) at IConnectivityManagerProxy lines 926/944/967. Fixed by building the empty capabilities object through reflection (`newEmptyCapabilities()`); on any reflection failure callers fail closed with null capabilities, never the real object. Behaviour otherwise unchanged.
