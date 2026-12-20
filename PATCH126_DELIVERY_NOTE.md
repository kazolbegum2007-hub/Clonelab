# Patch 126 Delivery Note

ভিত্তি: Patch 125 tree। শুধু `Bcore/`-এর ভিতরে বদল; `app/` tree byte-identical,
keystore আর `app/build.gradle` অপরিবর্তিত। ManualClean / Stop / popup / tile UI,
Patch 124 Chromium আচরণ, DNS order, native IP, MediaCodec, WebView data dir ছোঁয়া হয়নি।

**Compile বা phone test করা হয়নি।** GitHub Actions compile green হওয়াই প্রথম প্রমাণের ধাপ,
তারপর ফোনে পরীক্ষা। সব hook fail-open; marker `Patch126.*` (served / fallback /
installed / deny / empty আলাদা, count deduped: প্রথমবার, তারপর 10/50/100/500/প্রতি 1000)।

## Claude Play/GMS signature fix

- Fake Play (`com.android.vending`) আর GMS (`com.google.android.gms`) record-এ আগে
  signature ছিল null, তাই flags=64 (GET_SIGNATURES) query-তে Claude-এর gate fail করত।
- এখন runtime-এ host-এর আসল vending/GMS PackageInfo থেকে signature আর signingInfo
  copy করে fake record-এ বসানো হয় (cache সহ)। ভুয়া signature বানানো হয় না; host
  record guest-কে ফেরত দেওয়া হয় না। ব্যর্থ হলে fake record signature ছাড়াই থাকে।
- Marker: `Patch126.PlaySignature.served` / `.fallback`, source `BY_DESIGN`
  (আসল Google certificate-ই দেওয়া হয়, profile বানানো মান নয়)। Android 14-এর
  long flags arg-এর type অপরিবর্তিত রাখা হয়, নইলে copy নীরবে ব্যর্থ হতো।

## Audit blocker fix (B1–B8 + সহজ major)

- **B1 LauncherApps own/virtual package**: caller-এর package host দিয়ে বদলানোর
  আগেই ধরা হয়। `isPackageEnabled`/`isActivityEnabled` virtual package-এ virtual
  PM থেকে enabled উত্তর দেয় (আগে own package disabled দেখাতো);
  `getActivityList`/`getShortcutConfigActivityList` virtual MAIN/LAUNCHER
  resolution থেকে entry বানিয়ে verify করে দেয়, all-package query-তে virtual
  entry system handler-এর আগে merge হয় (আগে own activity list খালি আসতো)।
  `getSuspendedPackageLauncherExtras` Bundle আকারে virtual/hidden-এ খালি Bundle।
  List/slice wrap type-safe, unfiltered original কখনো ফেরত যায় না।
- **B2 Provider external virtual পথ**: `getContentProviderExternal`-এ virtual
  provider এখন `getContentProvider`-এর একই পথে যায় — `initProcess`, provider
  binder acquire, real AMS-কে শুধু proxy authority, `ContentProviderStub`
  wrapper + virtual ProviderInfo। Real AMS-কে virtual authority সরাসরি আর
  দেওয়া হয় না। Contacts/calendar/SMS/call-log সহ unresolved authority deny-ই থাকে।
- **B3 checkSignatures**: সঠিক constant (MATCH 0, NEITHER -1, FIRST -2,
  SECOND -3, NO_MATCH -4, UNKNOWN -5; আগে -3-কে NO_MATCH বলা হতো)।
  Host/hidden package UNKNOWN। Vending বনাম GMS সহ দুই real package-এ আসল
  তুলনা। Virtual বনাম vending/GMS-এ virtual record signature বনাম host আসল
  signature তুলনা — মিললে MATCH, না মিললে NO_MATCH।
- **B4 UsageStats queryEvents**: কখনো null নয়। Empty `UsageEvents` সব
  constructor আকারে, তারপর field-injection দিয়ে বানিয়ে `hasNextEvent=false`
  verify করে দেওয়া হয়; সব ব্যর্থ হলে permission-gated আসল call চলে (REAL marker)।
- **B5 Timezone/locale host leak বন্ধ**: locale শুধু loader-এর বসানো holder tag
  থেকে; zone শুধু loader বসালে (pre-loader host snapshot-এর সাথে বদল প্রমাণিত)
  অথবা configured profile থাকলে। নইলে country-derived zone host default-এর
  আগে priority পায় এবং Java default-ও তাতে align হয়। Profile setting ও country
  কোনোটাই না থাকলে কিছুই capture হয় না, marker REAL, host default-ই থাকে —
  host মান আর PROFILE বলে চালানো হয় না।
- **B6 SubscriptionInfo**: Builder-এর required setter না বসলে build বাদ;
  MCC/MNC zero-pad সহ string আকার (`001`/`01`, MNC-এর width অপরিবর্তিত);
  বানানো record serve করার আগে id/ICCID/MCC/MNC/ISO getter দিয়ে verify,
  ব্যর্থ হলে খালি উত্তর, আসল subscription কখনো নয়।
- **B7 IOCore hot path**: normalisation শুধু `//`, `/./`, `..` segment বা
  sensitive relative path থাকলেই চলে; সাধারণ path-এ allocation নেই।
  Prefix match directory boundary মেনে চলে (`com.foo` rule `com.foobar`-কে
  redirect করে না; Trie-তে boundary-তে শেষ হওয়া প্রথম rule, sibling-এর
  লম্বা rule-ও মিলতে পারে)।
- **B8 Fingerprint**: `getAuthenticatorId` fake বাদ — authenticator id আসলই
  থাকে, যাতে guest crypto/biometric activation না ভাঙে।
  `authenticate`/`hasEnrolledFingerprints`/`getEnrolledFingerprints` আসল
  service-এই যায়। Stub ঠিক করার অংশ থাকে; descriptor null হলে কোনো
  candidate-ই নেওয়া হয় না (proxy register হয় না, আসল service থাকে)।
  Bluetooth/Widevine আকার আগের মতোই থাকে।
- **সহজ major**: PM `getNameForUid` own uid-তে guest package নাম;
  `getApplicationEnabledSetting` own/virtual-এ ENABLED;
  `isPackageAvailable` real system package-এ true (host user app নয়);
  PackageInstaller session list খালি থাকে কিন্তু `createSession`/`openSession`
  SecurityException দিয়ে ঠিকভাবে fail করে (-1/null session নয়);
  implicit resolve-এ host user default browser হলে virtual/system handler
  fallback (link খোলা ভাঙে না); slice fallback type-safe;
  canonical hook double-install guard; `ro.baseband` = `gsm` (radio type,
  version নয় — version শুধু `gsm.version.baseband`-এ); cmdline-এ token
  scrub 0 হলে marker REAL; Bluetooth MAC placeholder হলে marker fallback/EMPTY।
- Safety-র জন্য বাদ/অপরিবর্তিত: authenticator id fake, PackageInstaller আসল
  session, fingerprint enrolled scrub — ঝুঁকিপূর্ণ বলে করা হয়নি।

## যা বসানো হয়েছে (Phase 1, group অনুযায়ী)

- **1.1 http.agent**: profile model/build/version দিয়ে Dalvik আকারের মান,
  `Patch126.HttpAgent.served/fallback`।
- **1.2 ভুল Stub proxy**: fingerprint / system_update / wifiscanner এখন descriptor
  মিলিয়ে সঠিক Stub; না মিললে SKIPPED, আসল service-ই থাকে।
  Fingerprint-এ hardware feature profile অনুযায়ী; authenticator id ও enrolled
  অবস্থা আসলই থাকে (biometric login বাঁচাতে, B8)।
- **1.3 Settings LIST scrub**: `LIST_secure/global/system` উত্তরে sensitive row
  profile মানে বদলে যায়; ব্যর্থ হলে খালি Bundle।
- **1.4 Sync empty**: current/periodic sync, adapter type, status খালি/false;
  master sync true।
- **1.5 LauncherApps**: host user app লুকানো, virtual/system handler থাকে;
  hidden package-এ isPackageEnabled/isActivityEnabled false।
- **1.6 UsageStats**: query খালি list/map, events খালি, standby bucket active,
  isAppInactive false।
- **1.7 DevicePolicy নাম**: device/profile owner নাম আর component null
  (unmanaged ফোনের উত্তর; plan-এর device-name-এর বদলে null বেছে নেওয়া হয়েছে
  যাতে component আর নাম একমত থাকে)। "BlackBox" আর যায় না।
- **1.8 Display.Mode (আংশিক)**: profile screen থাকলে mode/supportedModes/refreshRate
  আর DisplayInfo refresh/mode profile panel অনুযায়ী। HDR/cutout ছোঁয়া হয়নি।
- **1.9 UA template**: `; wv)` + `Version/4.0`, language token নেই, Chrome version
  আসল WebView থেকে capture করা (না থাকলে আগের derived)। পুরনো auto UA stored
  থাকলে নতুন আকারে regenerate হয়।
- **1.10 ZoneId/ICU/timezone props**: loader-এর বসানো timezone/locale capture করে
  ZoneId.systemDefault, ICU TimeZone/ULocale, `persist.sys.timezone/locale/language/
  country`, `ro.product.locale*` একই মান দেয়। Capture-এর আগে আসল মান + fallback marker।
- **1.11 Early WifiInfo**: profile load-এর আগে getConnectionInfo null, scan/saved
  খালি; empty-holder derived SSID/MAC আর যায় না।
- **1.12 Bluetooth**: public adapter + binder দুই পথেই profile নাম, seed-stable MAC
  (Wi-Fi MAC-এর শেষ octet +1), bonded list-এ একটা fake device; setName swallowed।
  অন্য remote device-এর আসল নাম অপরিবর্তিত।
- **1.13 Canonical path**: getCanonicalPath/File-এ জানা real prefix fake prefix-এ
  বদলায়; IO path অপরিবর্তিত। অজানা symlink target আগের মতোই দেখায়।
- **1.14 Path normalization**: IOCore-এ `//`, `/./`, `..` lexical normalize করে
  redirect match; match না হলে original spelling-ই থাকে। Prefix-only replace।
- **1.15 Partition build.prop**: vendor/odm/product/system_ext/default.prop যেগুলো
  ফোনে আছে শুধু সেগুলো redirect, profile মান + partition key।
- **1.16 cmdline/baseband**: /proc/cmdline-এ serial/bootloader/hardware token profile
  মানে, SKU token বাদ, বাকি verbatim (scrub 0 হলে marker REAL)।
  `gsm.version.baseband` manufacturer-আকারের seed-derived মান, `ro.baseband` = `gsm`।
- **1.17 Implicit resolve**: resolveIntent/resolveService-এ host user app handler
  আর ফেরত যায় না; virtual/system handler থাকে। Explicit target অপরিবর্তিত।
- **1.18 StorageStats**: total/free StatFs profile-এর হুবহু derivation (128/256 GiB),
  package/uid/user stats আকারে। Binder আর public দুই পথেই।
- **1.19 NFC consistency**: feature false হলে adapter null/isEnabled false; feature
  true হলে আসল পথ (host-এ NFC না থাকলে adapter বানানো যায় না, marker-এ বলা থাকে)।
- **1.20 Label honesty**: installed-only/derived মানে PROFILE দাবি নেই;
  PersonaConsistency-তে serviceCertificate এখন seed বলে চিহ্নিত।
- **1.21 Battery early**: profile load-এর আগেও mid-band level; plugged অবস্থা আসল।
  Load-এর পর level band-এর ভিতরে নড়তে পারে।
- **1.22 Input device**: শুধু touchscreen-এর name/descriptor/vendor/product profile
  অনুযায়ী; keyboard/gamepad অপরিবর্তিত।
- **1.25 Settings rows**: boot_count, bluetooth_name/address, default_input_method
  (Gboard), enabled_accessibility_services, enabled_notification_listeners,
  lock_screen_owner_info, advertising_id, limit_ad_tracking, adb_enabled,
  development_settings_enabled — পড়ায় profile মান, লেখা blocked (host row অপরিবর্তিত)।
  Dump/multi-name query-তেও scrub। Accessibility/notification enabled flag ছোঁয়া হয়নি।
- **1.26 OAID/GAID paths (আংশিক)**: জানা OAID provider authority খালি উত্তর,
  GSF gservices android_id profile আকারে, settings advertising_id profile GAID।
  AdServices Topics/AdSelection API করা হয়নি।
- **1.27 NetworkInfo extraInfo**: Wi-Fi-তে profile SSID, mobile-এ "internet",
  toString summary। **Interface address ছোঁয়া হয়নি** (Agora ICE/call ঝুঁকি)।
- **1.28 Telephony toString/CarrierConfig**: SignalStrength/CellInfo/
  NetworkRegistrationInfo toString summary; CarrierConfig-এ শুধু আগে থেকে থাকা
  String key-তে carrier/SPN/operator নাম, GID খালি, MCC/MNC profile।
  মান আর callback অপরিবর্তিত।
- **1.29 SubscriptionInfo**: Android 15 Builder আকার আগে চেষ্টা, পুরনো constructor
  fallback; সব ব্যর্থ হলে খালি (আসল subscription কখনো নয়)।
- **1.30 Widevine cert shape**: serviceCertificate এখন DER-আকারের ~1–1.5 KB
  seed-derived bytes। বৈধ certificate নয়, license path অপরিবর্তিত।
- **1.33 eSIM block**: EuiccManager.isEnabled false, getEid null।
- **1.34 Accessibility list**: binder + public দুই পথে installed/enabled list খালি;
  enabled flag অপরিবর্তিত।
- **1.38 Provider external**: getContentProviderExternal-এ settings/media/telephony/
  documents আর virtual provider থাকে; contacts/calendar/SMS/call-log সহ বাকি null।
  Image picker-এর documents/media পথ খোলা।
- **1.39 PM host-deny (narrow)**: isPackageAvailable, getPackageGids,
  checkSignatures (B3: সঠিক constant, virtual বনাম vending/GMS signature তুলনা),
  getNameForUid (own uid-তে guest নাম), getPackagesHoldingPermissions,
  getPersistentApplications, queryInstrumentation, getApplicationEnabledSetting —
  host package আর host user app লুকানো। PackageInstaller session list খালি।
  Bind-এর আগে pass-through।
- **1.40 Android ID বাকি পথ**: multi-user settings URI-তেও setting নাম ধরা হয়;
  আগের copy-filter dump/OR/multi-name scrub চালু থাকে।

নতুন ফাইল: `Patch126Profile.java` (হালকা snapshot/derived helper, দ্বিতীয় profile
store নয়), `Patch126Marker.java`, `Patch126StubResolver.java`,
`Patch126IdentityHook.java`। Audit fix-এ `TrieTree.java`-ও বদলেছে
(boundary search)। মোট বদলানো/নতুন ফাইল 30টি (29 Java + এই note)।

## NOT_DONE (কারণ সহ)

- **1.23 Camera key/active array** — camera/call ঝুঁকি।
- **1.24 Audio device productName** — Agora/call device-selection ঝুঁকি।
- **1.27 NetworkInterface address / tun0 লুকানো** — ICE/call ঝুঁকি; শুধু extraInfo/toString।
- **1.31 Sensor roster/wake-up** — FaceUnity/Agora ঝুঁকি।
- **1.32 GPU Java + font list** — JS/WebGL mismatch Phase 3 সিদ্ধান্ত।
- **1.35 DownloadManager virtual** — download-flow ঝুঁকি।
- **1.36 Volume merge** — storage IO ঝুঁকি।
- **1.37 SAF grant list + MediaStore cross-clone** — image-picker ঝুঁকি।
- **1.8 HDR/cutout** — null দিলে NPE/insets বিরোধ হতে পারে; শুধু mode/refresh।
- **1.26 AdServices API** — provider/settings পথ হয়েছে, Topics/AdSelection নয়।
- **Fingerprint enrolled scrub** — biometric login বাঁচাতে enrolled আসল থাকে।
- **NFC adapter বানানো** — profile-এ NFC থাকলেও host-এ না থাকলে নিরাপদে বানানো যায় না।
- **Canonical অজানা symlink** — জানা prefix-এর বাইরে আংশিক।
- **Full ProfileSnapshot + preset catalog + migration** — হালকা helper হয়েছে, `app/` অপরিবর্তিত।
- **Sync-এ guest-এর নিজের account দেখানো** — সব sync খালি।
- **PM broad method** (preferred-activities out-list, shared-user, system shared
  libraries, default browser/dialer নাম) — narrow deny-ই করা হয়েছে।
- **Per-app SSAID** — system_server ceiling।
- **Accessibility enabled flag** — guest accessibility function বাঁচাতে অপরিবর্তিত।

## Scan যা চালানো হয়েছে

- Changed/new ফাইল তালিকা p125-এর সাথে diff করে; `app/` tree-তে কোনো বদল নেই,
  XML/Kotlin/gradle/keystore ফাইল বদলায়নি।
- Brace/paren/bracket balance (lexer দিয়ে) সব বদলানো Java ফাইলে ঠিক।
- JDK parser দিয়ে 29টি Java ফাইল parse — syntax error 0। এটা compile নয়:
  Android SDK দিয়ে compile করা হয়নি, type/API যাচাই Actions-এই হবে।
- Duplicate import নেই; Patch126 reference সব resolve হয় (PmDenyHook inner class)।
- Marker call সব 3-argument; string literal-এ odd-quote সমস্যা শুধু পুরনো comment-এ।

- **Compile fix (Actions log, 2026-12-20):** প্রথম Actions run-এ 3 error —
  `Display.Mode(int,int,int,float)` constructor x2 (Patch126IdentityHook,
  IDisplayManagerProxy) আর `UserHandle.of(int)` (ILauncherAppsProxy)।
  তিনটাই hidden API, SDK stub-এ নেই (Mode-এর শুধু Parcel constructor,
  UserHandle.of অনুপস্থিত)। এখন `Patch126Profile.makeDisplayMode()` /
  `userHandleFor()` reflection দিয়ে বানায়; ব্যর্থ হলে Mode null (real
  mode pass-through) আর UserHandle-এ `Process.myUserHandle()` fallback।
  আচরণ অপরিবর্তিত, শুধু compile পথ বদলেছে। এই zip আগের Patch 126 zip-কে
  supersede করে; আবার Actions green-ই compile প্রমাণ।

## ফোনে পরীক্ষার ক্রম

1. GitHub Actions compile green।
2. Patch 125-এর ওপর uninstall ছাড়া install; profile/login/data থাকে কিনা।
3. Mako cold launch + login অবস্থা।
4. Task H5 load/login।
5. Claude login page + Play/GMS signature gate; Diagnostics-এ
   `Patch126.PlaySignature.served` আছে কিনা।
6. Call + সাথে সাথে re-call; camera বেজে বেজে করে কিনা, video সাথে সাথে শুরু হয়
   কিনা, remote audio/video recording দিয়ে প্রমাণ।
7. Share/browser/link খোলা (default browser user app হলেও system fallback);
   LauncherApps own package enabled + activity list, resolve marker।
7ক. Fingerprint/biometric login (authenticator id আসল); UsageStats queryEvents
   null নয়; profile timezone না থাকলে marker REAL, country থাকলে country zone।
8. Image picker/download; keyboard (default_input_method scrub-এর পর)।
9. Bluetooth নাম/address/bonded; profile model অনুযায়ী NFC।
10. Manual Clean, Stop, tile UI অপরিবর্তিত; Force Stop popup flow।
11. পুরো Diagnostics export; `Patch126.*` served/fallback/REAL marker দেখে বিচার।
