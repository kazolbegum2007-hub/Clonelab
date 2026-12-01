# CloneLab Patch — কী বদলানো হয়েছে

বেস: `Clonelab-main__4__0_u1er.zip`-এর বাইরের (নতুন) কপি — `Clonelab-main/`।
এই প্যাচ জিপে শুধু বদলানো আর নতুন ফাইল আছে, Patch 1 + Patch 2 মিলিয়ে
একটাই জিপ। রেপো রুটে আনজিপ করলেই Replace / Add হয়ে যাবে। ভেতরে
`Clonelab-main/Clonelab-main/` নেস্টেড ফোল্ডার নেই।

## কীভাবে লাগাবেন
1. রেপো রুটে এই জিপ আনজিপ করুন (overwrite করুন)।
2. `DELETE_FILES.txt`-এর ৭টি ফাইল ডিলিট করুন (জিপ দিয়ে ডিলিট হয় না —
   ফাইলটাতেই নির্দেশনা আছে)।
3. GitHub-এ push করুন, অথবা `unzip-and-build.yml` চালান।
4. নতুন APK বানিয়ে আগেরটা uninstall করে ইনস্টল করুন, তারপর নিচের
   টেস্টগুলো করুন।

# Patch 3 — Diagnostics-এ আসল logcat (2026-12-01)

## কেন এই প্যাচ
Diagnostics আগে শুধু CloneLab-এর নিজের হাতে লেখা ঘটনা দেখাতো
(INSTALL, LAUNCH, UNINSTALL ইত্যাদি — মোট ২৯টা জায়গা)। ক্লোন অ্যাপ
মরতো অন্য প্রসেসে, তাই তার ক্র্যাশের কারণ ওখানে আসতো না। ইঞ্জিনের
লগ যেতো Android-এর logcat-এ, আর `BlackBoxCore.startLogcat()` যে
ফাইল লিখতো (`Downloads/com.clonelab.app_logcat.txt`) সেটা Android
10+ scoped storage-এ আটকে তৈরি হতোই না — Diagnostics সেটা পড়তোও না।

## কী বদলানো হয়েছে
- `app/src/main/java/com/clonelab/app/util/LogcatReader.kt` (নতুন) —
  `logcat -d -v threadtime` চালিয়ে এই অ্যাপের UID-র লগ পড়ে। Android
  শুধু নিজের UID-র logcat পড়তে দেয়, আর ক্লোন অ্যাপগুলো CloneLab-এরই
  UID-তে চলে — তাই তাদের `FATAL EXCEPTION`, "Process ... has died",
  আর BlackBox/Pine-এর লাইনগুলো এখানে আসে। ফিল্টার করে রাখে
  AndroidRuntime, BlackBox, CloneLabDiagnostics, FATAL, E/F লেভেলের
  লাইন (সর্বোচ্চ ৫০০ লাইন, ২০০ KB); কিছু না মরলে শেষ ১৫০ লাইন
  দেখায় যাতে স্ক্রিন খালি না থাকে। `logcat -c` কোথাও চালানো হয় না,
  তাই প্রমাণ মুছে যায় না। টোকেন/পাসওয়ার্ড `AppLogger.redact()` দিয়ে
  ঢাকা হয়। ১৫ সেকেন্ডে না শেষ হলে প্রসেস মেরে দেওয়া হয়।
- `app/src/main/java/com/clonelab/app/view/setting/LogsActivity.kt` —
  দুটো ভিউ: "App log" (আগের হাতে-লেখা লগ) আর "System logcat" (আসল
  logcat)। Refresh বর্তমান ভিউটাই রিলোড করে, logcat ব্যাকগ্রাউন্ড
  থ্রেডে পড়ে তাই UI আটকায় না। Export এখন দুটো অংশই এক .txt-এ লেখে।
  Clear শুধু App log মোছ; System log-এ চাপলে বলে দেয় এটা ফোনের লগ
  বাফার থেকে আসে, এখান থেকে মোছা যায় না।
- `app/src/main/java/com/clonelab/app/util/AppLogger.kt` — `redact()`
  এখন `internal`, যাতে LogcatReader একই ঢাকনা ব্যবহার করে।
- `app/src/main/java/com/clonelab/app/view/main/BlackBoxLoader.kt` —
  ক্লোন প্রসেস শুরুর আগেই AppLogger-এ "process starting" লাইন লেখে।
  এই লাইন এসে "initialized" লাইন না এলে বুঝবেন ক্লোন স্টার্টআপেই
  মরেছে, আর কারণ System logcat-এ দেখা যাবে।
- `Bcore/src/main/java/top/niunaijun/blackbox/BlackBoxCore.java` —
  `startLogcat()` এখন অ্যাপের প্রাইভেট `filesDir/diagnostics/logcat.txt`-এ
  লেখে (Downloads নয়), ১ MB করে ২টা ফাইলে rotate করে, আর `logcat -c`
  বাদ দেওয়া হয়েছে। অব্যবহৃত `Environment` ইমপোর্টও বাদ।
- স্ট্রিং: `diagnostics_app_log`, `diagnostics_system_log`,
  `diagnostics_system_log_loading`, `diagnostics_system_log_empty`,
  `diagnostics_system_log_failed`, `diagnostics_system_log_readonly` —
  ইংরেজি + চীনা (সরল ও ঐতিহ্যবাহী) দুটোতেই।

## সীমা (সৎ কথা)
System logcat শুধু CloneLab-এর UID-র লগ দেখায় — Android-এর নিয়মে
অন্য অ্যাপের লগ কোনো অ্যাপ পড়তে পারে না। হোস্টে ইনস্টল করা আসল অ্যাপের
ক্র্যাশ তাই এখানে আসবে না, শুধু ক্লোনেরটাই আসবে। এটা NOT_DONE.md-তেও
লেখা আছে।

## Patch 8 হটফিক্স (2026-12-01)
প্রথম বিল্ড GitHub Actions-এ Kotlin কম্পাইলে ফেল করেছে — ৩টা
এরর, সব একই কারণে: `UserProfileActivity.kt`-তে `lowercase()`
ব্যবহার করেছিলাম, কিন্তু এই প্রজেক্টে Kotlin 1.4.31, আর
`lowercase()` এসেছে Kotlin 1.5-এ। আমার ভুল — ১.৪-এর
`toLowerCase()` ব্যবহার করার কথা ছিল। ৩ জায়গাতেই
`toLowerCase()` বসানো হয়েছে, আর পুরো কোডে অন্য কোনো Kotlin
1.5+ API নেই (স্ক্যান করা হয়েছে)। আবার বিল্ড দিলে এই এরর
আসবে না; তবে এর পরের ধাপে আরও এরর আসতে পারে, কারণ এখানেই
বিল্ড থেমে গিয়েছিল।

## Patch 16 — NetworkInterface-এর wlan MAC-ও প্রোফাইলের MAC দেখাবে (2026-12-01)
Diagnostics #7 প্রমাণ করল Widevine হুক লাইভ (Pine লগে
MediaDrm হুক বসা দেখা গেছে) আর ES প্রোফাইলের সব মান
নতুন — তবু Meto পুরনো অ্যাকাউন্টেই ঢুকছে। বাকি আসল
পরিচয় একটাই: NetworkInterface দিয়ে পড়া আসল wlan
MAC। এটা এখন থেকে প্রোফাইলের MAC দেখাবে।

**নতুন হুক:** BActivityThread-এ fakeWlanMac() —
NetworkInterface.getHardwareAddress() হুক করা (Widevine
হুকের মতোই Pine দিয়ে)। wlan0-র MAC হিসেবে প্রোফাইলের
MAC (যেমন 4e:c1:86:f0:11:0d) ফেরত যায় — WifiInfo-র
MAC-এর সাথে একই মান, যাতে দুই জায়গায় ভিন্ন মান দেখে
অ্যাপ সন্দেহ না করে। প্রোফাইলে MAC না থাকলে আগের
বিল্ট-ইন ফেক ac:62:5a:82:65:c4। অন্য ইন্টারফেস
আর IP ঠিকানা ছোঁয়া হয়নি — IP বদলালে নেট চলবে না।
**ফোনে টেস্ট:** এই প্যাচে বিল্ড করুন → প্রোফাইলে ES
থাকতে দিন (MAC Generate করা থাকলে ভালো) → Meto
ক্লোনের ডেটা ক্লিয়ার করুন → পুরো বন্ধ করে আবার
খুলুন → Quick Start। নতুন অ্যাকাউন্ট চাইলে তবেই
কাজ করেছে। না হলে বাকি সন্দেহ: পাবলিক IP (VPN দিয়ে
অন্য দেশের IP-তে টেস্ট করুন) আর শেয়ার্ড স্টোরেজের
ফাইল।

## Patch 15 — দেশ বাছলেই ডিফল্ট লোকেশনও (রাজধানীর অক্ষাংশ-দ্রাঘিমাংশ) অটো বসে (2026-12-01)
Patch 14-এ লোকেশন ছিল না — দেশ বাছলে ভাষা, টাইমজোন,
ফোন, IMSI বসত, কিন্তু লোকেশন ম্যাপে হাতে বাছতে হতো।
এখন সেটাও অটো।

**দেশ বাছলেই লোকেশন:** সেই দেশের রাজধানীর লোকেশন
ডিফল্ট হিসেবে বসে যাবে — যেমন BD → ঢাকা (23.8103,
90.4125), ES → মাদ্রিদ (40.4168, -3.7038), US →
ওয়াশিংটন (38.9072, -77.0369)। ক্লোনে এই অক্ষাংশ-
দ্রাঘিমাংশই GPS লোকেশন হিসেবে যাবে; অ্যাপ চাইলে এই
কোঅর্ডিনেট থেকে শহর/দেশ বের করে নেয়। লোকেশনও
Save-র আগে বদলানো যায় — ম্যাপে অন্য পয়েন্ট বাছলে
সেটাই থাকবে।
**ফোনে টেস্ট:** এই প্যাচে বিল্ড করুন → প্রোফাইলে দেশ
বাছুন → "Default location"-এ রাজধানীর কোঅর্ডিনেট
দেখা যাচ্ছে কিনা দেখুন → চাইলে ম্যাপে অন্য জায়গা
বাছুন → Save।

## Patch 14 — দেশ সিলেক্ট করলেই সেই দেশের সবকিছু অটো বসে (ভাষা, টাইমজোন, ফোন, IMSI) + ফোন নম্বর Generate (2026-12-01)
**এই প্যাচে Patch 12 আর 13-এর সবকিছু ঢুকে আছে** (Widevine
হুক + প্রোফাইলে Widevine Generate + Diagnostics Identity)
— আলাদা করে ১২/১৩ লাগাতে হবে না।

**দেশ সিলেক্ট করলেই অটো-ফিল:**
- প্রোফাইলে দেশ বেছে নিলেই সেই দেশ অনুযায়ী বসে যাবে:
  ভাষা (যেমন BD → বাংলা, IN → হিন্দি, ES → Español),
  টাইমজোন (যেমন BD → Asia/Dhaka, US → America/New_York),
  ফোন নম্বর (সেই দেশের ডায়াল কোড সহ, যেমন BD → +880
  1XXXXXXXXX), আর IMSI (সেই দেশের MCC দিয়ে শুরু, যেমন
  BD → 47001...)। অপারেটর আর SIM সিরিয়াল আগেই দেশ/
  IMSI থেকে বানানো হতো — এখন তারাও মিলে যাবে।
- খালি থাকা পরিচয়ের ঘরগুলোও (Android ID, MAC, IMEI,
  MEID, Widevine) একসাথে Generate হয়ে যাবে — প্রোফাইল
  একবারে পুরো হয়ে যায়। ভরা ঘর হাত দেওয়া হয় না।
- দেশ বদলালে শুধু দেশের জিনিসগুলোই (ভাষা, টাইমজোন,
  ফোন, IMSI) নতুন দেশ অনুযায়ী আবার বসে; একই দেশ
  আবার বাছলে কিছুই বদলায় না, স্ক্রিন খুললেও না।
- **সবকিছু কাস্টমাইজ করা যায়:** অটো বসার পর যেকোনো
  ঘর হাতে বদলে নেওয়া যায়, Save-র আগে পর্যন্ত। ফোন
  নম্বরের পাশে এখন Generate বাটনও আছে — চাপলেই সেই
  দেশের নতুন নম্বর আসে; দেশ না বাছা থাকলে সাধারণ
  ১০ অঙ্কের নম্বর আসে।
- টাইমজোনের তালিকায় যে দেশের ঠিক জোনটা নেই (যেমন
  স্পেন, ইতালি, সৌদি), সেখানে একই অফসেটের জোন বসে।

**ফোনে টেস্ট:** এই প্যাচে বিল্ড করুন → প্রোফাইল খুলে
দেশ বাছুন (যেমন ES) → ভাষা Español, টাইমজোন
Europe/Paris, ফোন +34..., IMSI 21401... বসে গেছে কিনা
দেখুন → চাইলে কোনো ঘর বদলে Save করুন। Diagnostics →
Identity-তেও মানগুলো মিলিয়ে নিন।

## Patch 13 — Widevine ID এখন প্রোফাইল থেকে Generate করা যায় + Diagnostics-এ Identity দেখা যায় (2026-12-01)
ব্যবহারকারী ঠিক ধরেছেন: Patch 12-র Widevine আইডি প্রতি
ইউজারে আলাদা হলেও সেটা ছিল স্থির (userId থেকে বানানো) —
তাই ডেটা ক্লিয়ার করলেও একই আইডি আবার আসত, আর সার্ভার
আবার চিনে ফেলত। আর Diagnostics-এ সব তথ্য দেখা গেলে
যাচাই করাও সহজ হতো। দুটোই এই প্যাচে আছে।

**Widevine ID এখন প্রোফাইলের ফিল্ড:**
- প্রোফাইল স্ক্রিনে নতুন ফিল্ড "Widevine device ID" —
  32 hex অক্ষর, Generate বাটন আছে (আগের Android ID /
  IMEI-র মতোই)। খালি রাখলে আগের মতোই প্রতি ইউজারে
  আলাদা অটো আইডি (MD5) — আসল আইডি কখনোই আসে না।
- নতুন পরিচয় চাইলে: প্রোফাইলে Generate চাপুন → Save →
  ক্লোনের ডেটা ক্লিয়ার করে ক্লোন বন্ধ করে আবার খুলুন।
  এবার সার্ভারের চোখে সেটা একদম নতুন ডিভাইস।
- খেয়াল: শুধু Generate চাপলেই হবে না — ক্লোনের ডেটা
  ক্লিয়ার না করলে পুরনো লগইন টোকেনটাই আবার ঢুকবে।

**Diagnostics-এ নতুন "Identity" ট্যাব:**
- App log / System logcat-এর পাশে তৃতীয় ট্যাব — প্রতি
  ইউজারে ক্লোন আসলে কী দেখায়: ভাষা, টাইমজোন, দেশ,
  Android ID, MAC, IMEI, MEID, IMSI, ফোন নম্বর, SSID,
  অপারেটর, SIM সিরিয়াল, Widevine ID, প্রক্সি, ডিফল্ট
  লোকেশন। সাথে আসল মডেলটাও লেখা থাকে (যেটা ভুয়া করা
  যায় না) আর কী কী ভুয়া করা যায় না তার তালিকা।
- হিসাবের নিয়ম হুকের সাথে একটাই জায়গায় রাখা হয়েছে
  (`VirtualUserSettings.effective*`) — তাই Diagnostics-এ
  যা দেখবেন, ক্লোন ঠিক সেটাই রিপোর্ট করে। অপারেটর আর
  SIM সিরিয়ালের নিয়মও সেখানেই সরানো হয়েছে; আচরণ
  একদম আগের মতোই।
- Export (.txt)-এ Identity অংশটাও ঢুকে যায় — তাই
  সমস্যা জানাতে গেলে এই এক্সপোর্ট পাঠালেই সব তথ্য
  একসাথে যাবে।

**ফোনে টেস্ট:** এই প্যাচে বিল্ড করুন → প্রোফাইলে
Widevine ID-তে Generate চাপুন → Save → Meto ক্লোনের
ডেটা ক্লিয়ার করে আবার খুলুন → Quick Start — এবার
নতুন একাউন্ট আসা উচিত। Diagnostics → Identity খুলে
দেখুন প্রতিটি মান ঠিক আছে কিনা।

## Patch 12 — Widevine ডিভাইস আইডি এখন প্রতি ইউজারে আলাদা + Job cancel ফিক্স (2026-12-01)
ব্যবহারকারী জানালেন: ডেটা ক্লিয়ার + Patch 11 লাগানো
থাকলেও Quick Start-এ প্রথমে "the device info is not
reported" আসে, দ্বিতীয় ক্লিকে আগের আইডিই লগইন হয়।
আবার লাইন ধরে যাচাই করা হয়েছে — আসল ফোনের যে তথ্যটা
ঢুকছিল সেটা ধরা পড়েছে।

**ফাঁকটা — Widevine ডিভাইস আইডি (MediaDrm):**
- `MediaDrm.getPropertyByteArray(PROPERTY_DEVICE_UNIQUE_ID)`
  হার্ডওয়্যার থেকে বানানো প্রতি-ডিভাইসে-অনন্য একটা আইডি
  ফেরত দেয়। সব ক্লোনে আর মূল ফোনে একই, ডেটা ক্লিয়ার
  করলেও যায় না (হার্ডওয়্যার থেকে আসে, অ্যাপের ডেটায়
  থাকে না), আর কোনো পারমিশন ছাড়াই যেকোনো অ্যাপ পড়তে
  পারে। Meto ভিডিও অ্যাপ — MediaDrm ও ব্যবহার করেই।
- এটাই ব্যাখ্যা করে কেন প্রথম ক্লিকে "device info is not
  reported" আসে (সাধারণ আইডিগুলো ভুয়া/খালি পায়) আর
  দ্বিতীয় ক্লিকে আগের একাউন্ট লগইন হয় (এই চ্যানেল দিয়ে
  ডিভাইস চিনে ফেলে)।
- মডেল (iQOO I2302T) একা একটা একাউন্ট চিনতে পারে না —
  একই মডেলের হাজারো ফোন আছে; তবে IP-র সাথে মিলে fuzzy
  fingerprint-এ সাহায্য করে। মডেল বদলানো যায় না
  (static field), কিন্তু Widevine আইডিটা বদলানো যায়।

**ফিক্স:** `BActivityThread`-এ Pine হুক (আগের
`isExternalStorageManager` হুকের একই পদ্ধতি) —
`deviceUniqueId` চাইলে প্রতি ইউজারে আলাদা স্থির ভুয়া
আইডি (MD5, 16 বাইট) ফেরত দেয়; অন্য property আগের
মতোই যায়। সৎ সতর্কতা: DRM ভিডিও চালাতে সমস্যা হলে
প্রথম সন্দেহ এই হুকটাই হবে।

**আরো ঢুকেছে:** Diagnostics #6-এর Firebase cancel NPE
(`IJobServiceProxy.Cancel` — null job id-তে unbox) —
null হলে এখন কিছুই cancel করে না, fatal ছিল না আগেও।

**এখনো বাকি থাকতে পারে (পরের ধাপের জন্য):**
- wlan MAC (`NetworkInterface.getHardwareAddress`) — আসল
  MAC, binder দিয়ে ধরা যায় না (native method), তাই এই
  প্যাচে ধরিনি। Widevine-এ কাজ না হলে এটাই পরের সন্দেহ।
- পাবলিক IP (হটস্পট/VPN ছাড়া বদলায় না) আর শেয়ার্ড
  স্টোরেজে লেখা কোনো UUID (clear-data অ্যাপের নিজের
  ডিরেক্টরি মোছে, শেয়ার্ড জায়গা মোছে না)।

**ফোনে টেস্ট:** এই প্যাচে বিল্ড করুন → প্রোফাইল সেট
করুন → Meto ক্লোনের ডেটা ক্লিয়ার করে ক্লোন বন্ধ করে
আবার খুলুন → Quick Start — এবার নতুন একাউন্ট (বা
লগইন পেজে আটকে থাকা) আসা উচিত, আগেরটা নয়।

## Patch 11 — অপারেটর + SIM সিরিয়াল এখন প্রোফাইল অনুযায়ী + Job হটফিক্স (2026-12-01)
ব্যবহারকারী জানালেন: WhatsApp খোলে, ভাষা/দেশ প্রোফাইল
অনুযায়ী আসে — কিন্তু পুরনো আইডি আসে, আর নতুন একাউন্ট
করলেও বাংলাদেশের একাউন্ট হয় (হটস্পট ব্যবহারের সময়)।
পুরো প্রজেক্ট (Clonelab-main__6.zip) আবার লাইন ধরে যাচাই
করা হয়েছে — Patch 10 ঠিকমতো লাগানো ছিল, শুধু হটফিক্সটা
বাকি ছিল। আসল ফোন থেকে যা যা এখনো যাচ্ছিল:

**এই প্যাচে ঠিক হলো (কোডের ফাঁক):**
- `getSimOperator` হুকই ছিল না, `getNetworkOperator`
  আসলটা ফেরত দিত — MCC+MNC (470 = বাংলাদেশ) আসলটাই
  যেত। এখন প্রোফাইলের দেশ অনুযায়ী MCC ("01" MNC)
  ফেরত দেয়; দেশ না থাকলে কাস্টম IMSI-র প্রথম ৫ ডিজিট;
  কিছুই না থাকলে আগের মতো আসলটা।
- `getSimOperatorName` / `getNetworkOperatorName`
  হুক ছিল না — আসল অপারেটরের নাম (যেমন Grameenphone)
  যেত। এখন প্রোফাইল থাকলে "" (অজানা অপারেটর) ফেরত দেয়।
- `getSimSerialNumber` হুক ছিল না — আসল SIM সিরিয়াল
  (ICCID) যেত। এখন প্রোফাইল IMSI থেকে বানানো ভুয়া ICCID,
  না থাকলে নির্দিষ্ট ভুয়া মান; আসলটা কখনো নয়। (Android
  10+ এ সাধারণ অ্যাপ এমনিতেই আসল সিরিয়াল পড়তে পারে না,
  এটা শুধু সন্দেহ দূর করার জন্য।)
- Patch 10-এর হটফিক্সও ঢুকেছে: `BJobManagerService`
  এখন service-ছাড়া JobInfo পেলে null ফেরত দেয়।

**এই প্যাচে ঠিক হবে না — সৎভাবে (ইউজারের করণীয়):**
- **IP ঠিকানা:** হটস্পট মানে ফোনের নিজের কানেকশন —
  সার্ভার বাংলাদেশের IP দেখে, তাই নতুন একাউন্ট বাংলাদেশের
  হয়। প্রোফাইলের দেশ শুধু অ্যাপকে দেখায়, সার্ভারকে নয়;
  প্রোফাইলের প্রক্সিও WhatsApp/Meto-র সকেটে কাজ করে না।
  সমাধান: ফোনে VPN অ্যাপ চালু করুন (ক্লোনসহ সব ট্রাফিক
  VPN দিয়ে যাবে) বা অন্য দেশের নেটওয়ার্ক ব্যবহার করুন।
- **পুরনো লগইন টোকেন:** Android ID ফিক্সের (Patch 9)
  পরেও Meto-র ক্লোনের ডেটা ক্লিয়ার না করলে পুরনো
  একাউন্টের টোকেনই থেকে যায় — একই একাউন্ট আসবে। ক্লোনের
  ডেটা ক্লিয়ার করে আবার quick login করুন।
- **চলমান প্রসেস:** প্রোফাইল বদলালে চলমান ক্লোন পুরনো
  মানই ধরে রাখে — ক্লোনটা পুরো বন্ধ করে আবার খুলুন।
- **ফোন নম্বর:** WhatsApp একাউন্ট মানেই নম্বর — বাংলাদেশি
  নম্বরে রেজিস্টার করলে একাউন্ট বাংলাদেশেরই হবে।

**এখনো আসলটাই যাবে (বদলানো যায় না):**
- ডিভাইস মডেল (iQOO I2302T), WifiInfo-র লোকাল IP,
  NetworkInterface দিয়ে সরাসরি পড়া আসল MAC/IP,
  MediaDrm (Widevine) ডিভাইস আইডি (সম্ভাব্য, নিশ্চিত নয়),
  fake location বন্ধ থাকলে আসল সেল টাওয়ারের তথ্য।

**ফোনে টেস্ট:**
1. এই প্যাচ দিয়ে বিল্ড করুন।
2. প্রোফাইলে দেশ (BD ছাড়া) + আলাদা মান সেট করুন।
3. ফোনে VPN চালু করুন (যে দেশের একাউন্ট চান)।
4. Meto ক্লোনের ডেটা ক্লিয়ার করুন, ক্লোন পুরো বন্ধ করে
   আবার খুলে quick login করুন।

## Patch 10 — WhatsApp Business স্টার্টআপ ক্র্যাশ (2026-12-01)
Diagnostics export #4 (12:23, user 2 আর user 0 — দুই জায়গাতেই
একই ক্র্যাশ) থেকে দুটো আলাদা ক্র্যাশ ধরা পড়েছে, দুটোই
WhatsApp-এর স্টার্টআপ init (`AbstractAppShellDelegate`) চলার
সময়, দুটোই CloneLab-এর নিজের হুকের ভেতরে।

**ক্র্যাশ ১ — queryBroadcastReceivers NPE:**
- `IPackageManagerProxy$QueryBroadcastReceivers` লাইন ২৭৭:
  `queryBroadcastReceivers(intent, flags, ...)`-এ `flags` ছিল
  null Integer, আর সার্ভার পদ্ধতিটা primitive int নেয় — null
  unbox করতে গিয়ে NPE।
- মূল কারণ: `ArrayUtils.indexOfFirst` ক্লাস মেলাতো হুবহু
  (`type == one.getClass()`) — তাই `getFirstParam(args,
  Number.class)` Integer/Long কখনো খুঁজে পেত না, সবসময়
  null ফেরত দিত। এই হুক ডাকলেই ক্র্যাশ — WhatsApp স্টার্টআপে
  এটা ডাকে বলেই খুলেই বন্ধ হয়ে যেত।
- ফিক্স: `indexOfFirst` এখন `type.isInstance(one)` ব্যবহার
  করে (সুপারক্লাস/ইন্টারফেসও মেলে); হুকটাও এখন
  `toIntValue` দিয়ে primitive int নেয় (null হলে 0)।

**ক্র্যাশ ২ — JobScheduler NPE:**
- WhatsApp init-এ একটা Job schedule করতে গিয়ে ব্ল্যাক
  প্রসেসের `BJobManagerService.schedule`-এ `info.getService()`
  ডাকায় NPE — JobInfo null (বা service ছাড়া) এসেছিল।
- ফিক্স: সার্ভার এখন null JobInfo/service পেলে চুপচাপ
  ফেরত দেয়; `BJobManager.schedule` RuntimeException-ও ধরে;
  `schedule`/`enqueue` হুক দুটো proxy job null হলে আসল
  scheduler-কে null না দিয়ে `RESULT_FAILURE` ফেরত দেয় —
  অ্যাপ শুধু "job schedule হয়নি" দেখে, ক্র্যাশ করে না।

**টেস্ট:** এই প্যাচ দিয়ে বিল্ড করে WhatsApp Business খুলুন
— EULA/রেজিস্ট্রেশন স্ক্রিন আসা উচিত। নম্বর যাচাই (SMS)
আলাদা ধাপ — ক্লোনে SMS যাচাই নাও চলতে পারে, সেটা এই
ক্র্যাশ-ফিক্সের বাইরে।

## Patch 9 — Android ID হুকের আসল বাগ (2026-12-01)
ব্যবহারকারী পুরো প্রজেক্ট পাঠিয়ে লাইন ধরে ধরে যাচাই করতে
বলেছিলেন — প্রোফাইল অনুযায়ী ডাটা ঠিকমতো যায় কিনা। যাচাইয়ে
একটা আসল বাগ ধরা পড়েছে।

**যাচাইয়ের ফল — যা ঠিক ছিল:**
- প্রোফাইল সেভ: সব ঘর Save-এ বাঁধা, সব চাবি একই নামে
  সেভ/পড়া হয় (প্রতি ইউজারে আলাদা)।
- `applyUserProfile`: ক্লোনের প্রসেস চালু হওয়ার সময় ডাকা হয়,
  হোস্ট context দিয়ে প্রোফাইল পড়ে, holder-এ সব মান বসায়।
- IMEI/MEID/IMSI/নম্বর/MAC/SSID/দেশ/ভাষা: নাম-ভিত্তিক হুক,
  আর্গুমেন্টের জায়গা ধরে নেয় না — ঠিক আছে।

**বাগ — Android ID হুক কখনোই চলত না:**
- `SystemProviderStub` Android ID ধরত `args[1]` আর `args[2]`
  দেখে — Android 10 পর্যন্ত `call(callingPkg, method, arg)`
  ছিল, সেখানে এটা ঠিক ছিল।
- কিন্তু Android 11 থেকে `call` ৫টা আর্গুমেন্ট নেয়:
  `call(callingPkg, attributionSource, method, arg, extras)`।
  ফোন Android 16, তাই `args[1]` হলো AttributionSource,
  `args[2]` হলো "GET_secure" — শর্ত কখনো মেলেনি, হুক কখনো
  চলেনি, সব ক্লোনে ফোনের **আসল Android ID** গেছে।
- `query()`-র ক্ষেত্রেও একই: Android 11 থেকে সিলেকশন
  আর্গুমেন্ট Bundle-এর ভেতরে যায়, String[] আর্গুমেন্টে
  আর থাকে না।

**ফিক্স:** হুক এখন আর্গুমেন্টের জায়গা ধরে নেয় না —
`call`-এ "GET_secure"-এর ঠিক পরের আর্গুমেন্ট "android_id"
হলে ধরে; `query`-তে settings Uri আর Bundle-এর ভেতরের
সিলেকশন আর্গুমেন্টও দেখে। পুরনো Android-এও কাজ করবে।

**এটাই Meto-র একই একাউন্টের কারণ হওয়ার সম্ভাবনা সবচেয়ে
বেশি:** Meto quick login Android ID দিয়ে ডিভাইস চেনে
(সার্ভারের কোড দেখা যায় না, নিশ্চিত বলা যায় না) — আসল
Android ID তিন জায়গায়ই এক হওয়ায় একই একাউন্ট এসেছে।

**ফোনে টেস্ট:**
1. এই প্যাচ দিয়ে বিল্ড করে ইনস্টল করুন।
2. User 1 আর User 0-র প্রোফাইলে আলাদা Android ID Generate
   করে Save করুন।
3. Meto ক্লোনের ডেটা ক্লিয়ার করুন (আগের লগইন টোকেন মুছতে
   হবে), তারপর quick login করুন — এবার আলাদা একাউন্ট আসা
   উচিত।

## Patch 8 — বাকি সব কাস্টমাইজ + এক ইউজার, এক প্রোফাইল (2026-12-01)
দ্বিতীয় তালিকার বাকি ফিক্সড মানগুলোও এখন প্রোফাইল থেকে বদলানো
যায়, আর প্রোফাইলের নিয়মটা এখন পুরোপুরি পাকা: **এক ইউজারে এক
প্রোফাইল** — ইউজার ১-এ একবার প্রোফাইল সেট করলে ওই ইউজারে যত অ্যাপ
ক্লোন হবে সবাই একই প্রোফাইল পাবে; প্রোফাইল বদলালে ওই ইউজারের
সবার জন্য বদলে যাবে; ইউজার ২-এর প্রোফাইল আলাদা।

**নতুন ঘর:**
- **MEID** — নিজের ১৪ হেক্স অক্ষর লিখুন বা Generate চাপুন। খালি
  রাখলে আগের ফিক্সড ভুয়া MEID।
- **IMSI** — নিজের ১৫ সংখ্যা লিখুন বা Generate চাপুন। খালি রাখলে
  আগের ফিক্সড ভুয়া IMSI।
- **Phone number** — নিজের নম্বর লিখুন (+ সহ)। খালি রাখলে
  আগের মতো কোনো নম্বর যাবে না (null)।
- **Wi-Fi network name (SSID)** — নিজের নাম লিখুন। খালি রাখলে
  আগের `BlackBox_Wifi`।

**প্রোফাইল বদলালে সবার হবে — যেভাবে কাজ করে:**
- ভাষা/টাইমজোন/দেশ/Android ID/MAC/IMEI/MEID/IMSI/নম্বর/SSID/
  প্রক্সি: ক্লোনের প্রসেস চালু হওয়ার সময় পড়া হয়। তাই বদল
  করলে চলমান ক্লোনে সাথে সাথে নয় — অ্যাপটা বন্ধ করে আবার খুললে
  নতুন প্রোফাইল পাবে।
- ডিফল্ট লোকেশন: আগে শুধু নতুন ইনস্টলের সময় লাগত। এখন Save
  করলে পুরনো ডিফল্টে থাকা অ্যাপগুলোও নতুন লোকেশনে চলে যায়।
  তবে নিজের আলাদা লোকেশন বসানো অ্যাপ, বা লোকেশন বন্ধ করা
  অ্যাপ — ওগুলো ছোঁয়া হয় না।

**সৎ সীমা:**
- MEID/IMSI/নম্বর: Android 10+ এ সাধারণ অ্যাপ এগুলো এমনিতেই
  পড়তে পারে না — IMEI-র মতোই, হুক আছে কিন্তু অ্যাপ চাইতে
  পারে না।
- এগুলো শুধু অ্যাপ যা দেখে সেটা বদলায়; মোবাইল নেটওয়ার্ক
  আসল পরিচয়ই দেখে।
- ফোনের মডেল এখনো কাস্টমাইজ করা যায় না (NOT_DONE.md)।

**ফোনে টেস্ট:**
1. ইউজার ১-এর প্রোফাইলে MEID/IMSI Generate করে Save করুন —
   ওই ইউজারের সব ক্লোনে একই মান আসবে, ইউজার ২-এর ক্লোনে
   আসবে না।
2. ডিফল্ট লোকেশন ঢাকা থেকে চট্টগ্রামে বদলে Save করুন — পুরনো
   অ্যাপগুলোর Fake Location চট্টগ্রাম হয়ে যাবে, কিন্তু নিজের
   আলাদা লোকেশন বসানো অ্যাপ বদলাবে না।

## Patch 7 — IMEI কাস্টমাইজ (2026-12-01)
এতদিন সব ক্লোনে একই ফিক্সড ভুয়া IMEI যেত (host package-এর MD5)।
এখন প্রোফাইল থেকে প্রতি ইউজারে আলাদা IMEI বসানো যায়।

**নতুন ঘর:**
- **IMEI** — নিজের ১৫ সংখ্যার IMEI লিখুন (Luhn চেক ডিজিট যাচাই
  করা হয় — ভুল হলে সেভ হবে না), বা Generate চাপলে বৈধ চেক
  ডিজিটসহ এলোমেলো IMEI বানিয়ে দেবে। খালি রাখলে আগের ফিক্সড
  ভুয়া IMEI-ই যাবে। ভেতরে: `getDeviceId`, `getImeiForSlot` আর
  `getDeviceIdWithFeature` — তিনটা হুকেই প্রোফাইলের মান ফেরত যায়।

**সৎ সীমা:**
- এটা শুধু অ্যাপ যা দেখে, সেটা বদলায়। মোবাইল নেটওয়ার্ক (অপারেটর)
  আসল IMEI-ই দেখে — রেডিও লেভেলে কিছু বদলায় না।
- Android 10+ এ সাধারণ অ্যাপ এমনিতেই IMEI পড়তে পারে না (সিস্টেম
  পারমিশন লাগে), তাই এই সেটিং বেশিরভাগ অ্যাপে কোনো পার্থক্য
  করবে না — হুক আছে, মান যায়, কিন্তু অ্যাপ চাইতে পারে না।
- MEID আর IMSI (subscriber ID) এখনো ফিক্সড ভুয়া মানেই আছে;
  চাইলে সেগুলোও পরে কাস্টমাইজ করা যাবে।
- ফোনের মডেলের নিষেধাজ্ঞা এখনো বহাল আছে।

**ফোনে টেস্ট:**
1. ইউজার ১-এর প্রোফাইলে IMEI Generate করে Save করুন, ক্লোনে
   Device Info অ্যাপ দিয়ে দেখুন ওই IMEI আসে কিনা।
2. ভুল IMEI (যেমন 123456789012345) লিখে Save চাপলে সেভ হবে না —
   "valid check digit" টোস্ট আসবে।

## Patch 6 — প্রোফাইল থেকে সবকিছু কাস্টমাইজ (2026-12-01)
Patch 5-এর প্রোফাইলে আরও তিনটা জিনিস যোগ হয়েছে — আর এখন কোনো
মান ফিক্সড না: প্রতিটা ঘর প্রোফাইল থেকেই বসানো, বদলানো বা খালি
করা যায়। খালি রাখা মানেই ডিফল্ট (আসল মান, বা বিল্ট-ইন ভুয়া MAC)।

**নতুন ঘর:**
- **Android ID** — নিজের মতো ১৬ হেক্স অক্ষর লিখুন, বা Generate
  চাপলে এলোমেলো একটা বানিয়ে দেবে। খালি রাখলে ফোনের আসল Android ID
  যাবে। ভেতরে: settings provider-এর গেটে হুক বসেছে — ক্লোন
  `android_id` চাইলে প্রোফাইলের মান ফেরত যায় (`call("GET_secure")`
  আর `query` দুই পথেই)।
- **Wi-Fi MAC** — নিজের MAC লিখুন বা Generate চাপুন (স্থানীয়
  administered MAC বানায়)। খালি রাখলে আগের বিল্ট-ইন ভুয়া MAC
  (`ac:62:5a:82:65:c4`) যাবে। আসল MAC কখনো যায় না।
- **Proxy (optional)** — host + port। ক্লোনের HTTP(S) ট্রাফিক ওই
  প্রক্সি দিয়ে যাবে। নিজের প্রক্সি সার্ভার লাগবে; পোর্ট না লিখলে
  8080 ধরা হয়।

**সৎ সীমা:**
- Android ID: ক্লোনের প্রসেসে settings ক্যাশে প্রথম পড়ার আগেই
  হুক বসে; তবু কোনো অ্যাপ Application তৈরির আগেই পড়ে ফেললে
  আসল মান ক্যাশে হতে পারে — বাস্তবে অ্যাপ কোড পরে পড়ে, তাই
  প্রোফাইলের মানই যাওয়া উচিত।
- Proxy শুধু HTTP(S) স্ট্যাকে কাজ করে (HttpURLConnection,
  OkHttp)। WebView আর সরাসরি সকেট এটা মানে না।
- IMEI আর ফোনের মডেল এখনো কাস্টমাইজ করা যায় না — ওটা ডিভাইস
  পরিচয়ের নিষিদ্ধ অংশই থাকল (NOT_DONE.md দেখুন)।
- মিডিয়া/SMS আলাদা রাখার টগল আর ক্লিপবোর্ড আলাদা রাখা — এগুলো
  ইঞ্জিনে নতুন প্রক্সি বানানোর কাজ, এই প্যাচে নেই; চাইলে পরের
  প্যাচে করা যাবে।

**ফোনে টেস্ট:**
1. ইউজার ১-এর প্রোফাইলে Android ID Generate করে Save করুন, ক্লোন
   খুলে (কোনো Device Info অ্যাপ দিয়ে) দেখুন ওই ID আসে কিনা।
2. MAC বদলে দেখুন WiFi তথ্যে নতুন MAC আসে কিনা।
3. Proxy host/port বসিয়ে দেখুন ক্লোনের নেটওয়ার্ক ওই প্রক্সি দিয়ে
   যায় কিনা (ভুল প্রক্সি দিলে নেট বন্ধ হবে — সেটাই প্রমাণ)।

## Patch 5 — প্রতি ইউজারের প্রোফাইল সেটিংস (2026-12-01)
প্রতি ভার্চুয়াল ইউজারের জন্য এখন ভাষা, টাইমজোন, দেশ আর ডিফল্ট
লোকেশন একবার সেট করা যায় — ওই ইউজারে ক্লোন করা সব অ্যাপ সেটাই পাবে।

**কীভাবে ব্যবহার করবেন:**
- নতুন ইউজারে (শেষ খালি পেজে) + চেপে ইনস্টল করতে গেলে আগে
  প্রোফাইল স্ক্রিন আসবে — সেট করে Save চাপুন, বা Skip চাপলে
  সিস্টেম ডিফল্টেই চলবে। Back চাপলে ইনস্টল হবে না, পরে আবার
  চাইলে প্রম্পট আসবে।
- পুরনো ইউজারের সেটিংস বদলাতে: টুলবার লং-প্রেস করে প্রোফাইল
  ডায়ালগ খুলুন → Profile settings।
- ডিফল্ট লোকেশন: প্রোফাইলে ম্যাপ থেকে বেছে নিন। এরপর ওই ইউজারে
  নতুন অ্যাপ ইনস্টল করলেই সেটা নিজে থেকে ওই লোকেশন পাবে (Fake
  Location-এ OWN হিসেবে দেখাবে)। আগে থেকে সেট করা প্রতি-অ্যাপ
  লোকেশন কখনো ওভাররাইট হয় না।

**ভেতরে কীভাবে কাজ করে:**
- `VirtualProfileStore`-এ প্রতি ইউজারের ভাষা (BCP 47 ট্যাগ),
  টাইমজোন, দেশ (ISO কোড) আর ডিফল্ট লোকেশন সেভ থাকে।
- ক্লোনের প্রসেস শুরু হওয়ার আগেই `BlackBoxLoader` ওই ইউজারের
  সেটিংস পড়ে `Locale.setDefault()` / `TimeZone.setDefault()`
  বসায়, আর অ্যাপের resources-এও ভাষা লাগায়। `getApplicationLocales`
  এখন ওই ভাষা ফেরত দেয় (না থাকলে আগের মতো খালি)।
- দেশ: TelephonyManager প্রক্সিতে `getSimCountryIso` /
  `getNetworkCountryIso` হুক যোগ হয়েছে — সেট করা থাকলে ওই দেশ
  ফেরত দেয়, না থাকলে আসল মান।
- ফোনের মডেল / ফিঙ্গারপ্রিন্ট এখানে ইচ্ছা করে নেই — per-clone
  ডিভাইস পরিচয় এখনো করা হয় না (NOT_DONE.md দেখুন)।

**সৎ সীমা (ফোনে যাচাই করবেন):**
- ভাষা/টাইমজোন Java-লেভেলে কাজ করে (`Locale.getDefault()`,
  `TimeZone.getDefault()`, অ্যাপের strings)। নেটিভ কোড দিয়ে
  সিস্টেম টাইমজোন সরাসরি পড়া অ্যাপ, বা নিজে থেকে ভাষা জোর করে
  সেট করা অ্যাপ আলাদা আচরণ করতে পারে।
- ভাষা সেট করা (`setApplicationLocales`) এখনো ইঞ্জিন গিলে ফেলে —
  প্রোফাইলের ভাষা মানে ক্লোন *পড়বে* ওই ভাষা, সিস্টেমকে জানানো
  হয় না যে per-app ভাষা বদলানো হয়েছে।

**ফোনে টেস্ট:**
1. ইউজার ১-এর প্রোফাইলে ভাষা বাংলা, টাইমজোন Asia/Dhaka, দেশ BD,
   লোকেশন ঢাকা সেট করে Save করুন।
2. ওই ইউজারে নতুন অ্যাপ ইনস্টল করুন — Fake Location-এ ঢাকা OWN
   হিসেবে থাকা উচিত।
3. ক্লোন খুলে দেখুন ভাষা/সময় সেটিংস অনুযায়ী আসে কিনা।

## Patch 4 — Meto ক্র্যাশের আসল কারণ ও ফিক্স (2026-12-01)
ফোনের Diagnostics এক্সপোর্ট থেকে ধরা গেছে — Patch 3-এর System logcat
কাজ করেছে, এটাই প্রমাণ।

**ক্র্যাশটা কী ছিল:**
- অ্যাপ: `com.metokj.meto` (Meto) — 10:42:13-এ দুইবার FATAL EXCEPTION,
  একই কারণে (10:42:05-এ আগের চেষ্টাটাও একইভাবে মরেছিল)।
- লাইন: `java.lang.SecurityException: getApplicationLocales: Neither user
  10742 nor current process has android.permission.READ_APP_SPECIFIC_LOCALES.`
- পথ: Meto-র লগইন পেজ (Compose) `LocaleManager.getApplicationLocales()`
  ডাকে → BlackBox প্রক্সি আসল সিস্টেম সার্ভিসে পাঠিয়ে দেয় → সিস্টেম
  `READ_APP_SPECIFIC_LOCALES` পারমিশন নেই বলে SecurityException ছোড়ে →
  main থ্রেডে FATAL EXCEPTION → প্রসেস মরে → অটো ব্যাক।
- এটা Meto-র একার দোষ না: Android 13+ টার্গেট করা যে কোনো অ্যাপ
  লগইন/স্টার্টআপে per-app locale পড়তে গেলেই একইভাবে মরবে।

**ফিক্স:**
- `ILocaleManagerProxy`-তে `getApplicationLocales` হুক যোগ করা হয়েছে:
  আর আসল সার্ভিসে পাঠানো হয় না, সরাসরি খালি `LocaleList` ফেরত দেয়
  (মানে "per-app ভাষা সেট করা নেই", সিস্টেম ডিফল্ট ভাষা চলবে)।
  এতে ক্র্যাশ থামে, কিন্তু per-clone ভাষা সেট করা এখনো সম্ভব না —
  `setApplicationLocales` আগের মতোই উপেক্ষা করা হয়।
- App log খালি থাকলে এখন এক্সপোর্টে কারণ খোঁজার হদিস লেখা থাকবে
  (`AppLogger.read` — Clear করা হয়েছিল, নাকি লেখা ফেল করেছে
  System logcat-এ `Unable to write diagnostic log` খুঁজে দেখতে হবে)।

**ফোনে টেস্ট:**
1. Meto ক্লোন খুলুন — লগইন পেজ আসা উচিত, অটো ব্যাক হওয়া উচিত না।
2. Diagnostics > System logcat-এ আর `READ_APP_SPECIFIC_LOCALES`
   SecurityException থাকা উচিত না।
3. অন্য যে অ্যাপগুলো লগইন/স্টার্টআপে মরত, সেগুলোও আবার চেষ্টা করুন —
   একই কারণ হলে এখন খুলবে।

## Patch 3 হটফিক্স (2026-12-01, বিল্ড লগ থেকে ধরা)
প্রথম Patch 3 বিল্ড GitHub Actions-এ `mergeCloneLab64DebugResources`-এ
ফেল করেছিল — AAPT: `strings.xml`-এ ৩টা unescaped apostrophe (লাইন ৬৮, ৯৭,
১০৪: `user's`, `phone's` x২)। Android-এর স্ট্রিংয়ে `'` লিখতে `\'` লিখতে
হয়। এই জিপে ওই ৩টা ঠিক করা আছে। এটা আমার লেখা স্ট্রিংয়ের ভুল ছিল —
XML পার্সার এটা ধরে না, AAPT ধরে। আবার বিল্ড চালান।

## Patch 3 টেস্ট করার তালিকা (ফোনে)
1. Settings > Diagnostic Logs খুলুন — "App log" আগের মতো দেখায় কিনা।
2. "System logcat" চাপুন — লোডিংয়ের পর CloneLab-এর লগ লাইন আসে কিনা।
3. একটা ক্লোন অ্যাপ খুলুন (যেটা চলে), তারপর System logcat Refresh করুন —
   ওই অ্যাপের নাম / `VIRTUAL_APP_LIFECYCLE` লাইন আসে কিনা।
4. একটা না-খোলা অ্যাপ খুলে অটো ব্যাক হলে সঙ্গে সঙ্গে System logcat
   Refresh করুন — `FATAL EXCEPTION` আর কারণের লাইন আসে কিনা, আর
   App log-এ "process starting" লাইন এসে "initialized" লাইন আসেনি কিনা।
5. Export .txt চাপুন — ফাইলে App log আর System logcat দুটো অংশই আছে কিনা।

# Patch 2 — ডেমো/টেস্ট সরিয়ে বাস্তব কাজ (2026-12-01)

## ১. VirtualProfile — টেস্ট টোকেন বাদ, profileId এখন ব্যাকআপের পরিচয়
- `app/src/main/java/com/clonelab/app/data/profile/VirtualProfileStore.kt` —
  `testToken` ফিল্ড পুরো বাদ। এখন প্রোফাইলে শুধু `profileId` আর
  `createdAt` থাকে। পুরনো ইনস্টলে থেকে যাওয়া `*_test_token` মান
  `getOrCreate` / `createFresh` চালালেই SharedPreferences থেকে মুছে যায়।
  profileId কখনো ইঞ্জিনে বা ক্লোন অ্যাপে পাঠানো হয় না — NOT_DONE.md-র
  নিষেধ এখনো বহাল। এর একটাই বাস্তব কাজ: ব্যাকআপের মালিকানা।
- `app/src/main/java/com/clonelab/app/data/AppsRepository.kt` —
  ব্যাকআপ মার্কার এখন `CloneLab backup v3`: ভেতরে `userId`,
  `packageName` আর `profileId` থাকে। রিস্টোরের সময় মার্কারের profileId
  বর্তমান প্রোফাইলের সঙ্গে মেলানো হয় — না মিললে
  `Backup does not match this clone profile` দিয়ে রিস্টোর থামে। পুরনো
  v2 মার্কারের ব্যাকআপ (Patch 1-এর আগের) এখনো রিস্টোর হয়, কারণ
  সেগুলোতে profileId ছিল না। "Fresh profile next install" করলে
  profileId নতুন হয়, তাই পুরনো ব্যাকআপ আর ওই ফ্রেশ প্রোফাইলে রিস্টোর
  হয় না — এটাই ফ্রেশ মানে।
- `app/src/main/java/com/clonelab/app/view/main/MainActivity.kt` —
  টুলবার লং-প্রেসে আগে "Profile ID / Test token" দেখাতো। এখন আসল
  প্রোফাইল ডায়ালগ দেখায়: Profile ID, রিমার্ক, আর এই ID কী কাজে লাগে
  (ব্যাকআপের মালিকানা) — নতুন স্ট্রিং `virtual_profile_title`,
  `virtual_profile_message`।
- `fresh_profile_confirm_message` স্ট্রিং থেকে "test profile token"
  লেখা বাদ — এখন "profile ID will be regenerated"।

## ২. ম্যাপের হাংঝো ডিফল্ট বাদ — ট্যাপ না করলে কিছু সেভ হয় না
- `app/src/main/java/com/clonelab/app/view/fake/FollowMyLocationOverlay.kt` —
  আগে কোনো লোকেশন না থাকলে ম্যাপ চীনের হাংঝো (30.2736, 120.1563)-তে
  খুলতো, আর ট্যাপ না করে ব্যাক চাপলেও ওই হাংঝোকেই বেছে নেওয়া লোকেশন
  হিসেবে ফেরত দিতো। এখন: লোকেশন না থাকলে ম্যাপ ওয়ার্ল্ড ভিউতে খোলে
  (zoom 3.0, কেন্দ্র 0,0), কোনো মার্কার থাকে না, কিছুই বাছা হয় না।
  ট্যাপ বা লং-প্রেস করলে তবেই জায়গা বাছা হয় (`pickLocation`)। ব্যাক
  চাপলে বাছা থাকলে সেই জায়গা ফেরে, না থাকলে `RESULT_CANCELED` ফেরে —
  FakeManagerActivity তখন কিছু সেট করে না। পুরনো কমেন্ট-করা লাইনগুলোও
  বাদ দেওয়া হয়েছে। আগের লোকেশন থাকলে সেটাই দেখায় (zoom 12.5)।

## ৩. TODO, কমেন্ট-কোড, (Preview) — সব বাদ
- `app/src/main/res/layout/activity_xp.xml` — ফ্লোটিং বাটনের
  `contentDescription="TODO"` বাদ, এখন `@string/add_xposed_module`
  ("Add Xposed module")।
- `app/src/main/res/layout/base_empty.xml` — খালি-ছবির
  `contentDescription="TODO"` বাদ, এখন `@string/empty_empty`।
- `app/src/main/java/com/clonelab/app/view/main/MainActivity.kt` —
  `// toast("Still Developing")` কমেন্ট বাদ।
- `app/src/main/java/com/clonelab/app/data/FakeLocationRepository.kt` —
  সিস্টেম অ্যাপ / ABI ফিল্টারের কমেন্ট-করা কোড বাদ। ফিল্টার ফিরিয়ে আনা
  হয়নি ইচ্ছা করে: এই লিস্টে শুধু user-এর ক্লোন করা অ্যাপই থাকে, তাই
  প্রতিটি এন্ট্রিই বাস্তব ক্লোন — কারণটা কমেন্টে লেখা আছে।
- `fake_location` স্ট্রিং — ইংরেজি `Fake Location(Preview)` এখন
  `Fake Location`, চীনা `(预览版)` / `（預覽）` বাদ।

## ৪. GMS — কিছু না বসলেও "Installed Successfully" বাদ
- `Bcore/src/main/java/top/niunaijun/blackbox/core/GmsCore.java` —
  `installPackages()` এখন বসা প্যাকেজ গোনে। হোস্টে গুগল প্যাকেজ না
  থাকলে বা একটাও না বসলে `installError` ফেরত দেয় ("No Google
  packages are installed on this phone...")। আগে `InstallResult`
  `success` ডিফল্ট `true` থাকায় খালি রানেও সাকসেস দেখাতো। GMS
  রিপোজিটরি আগে থেকেই `!success` হলে `install_fail` দেখায়, তাই
  এখন আসল ফেল মেসেজটাই দেখাবে। আংশিক ফেল হলে আগের মতোই সেই ফেল ফেরে,
  আর ফেল হলে `installGApps` আগের মতো GMS আনইনস্টল করে পরিষ্কার করে।

## ৫. টুলবারের `getChildAt(1)` হ্যাক বাদ
- `MainActivity.kt` — `initToolbarSubTitle()` এখন টুলবারের ওপরেই
  `setOnClickListener` / `setOnLongClickListener` ধরে — চাইল্ড নম্বর
  দিয়ে নয়। ক্লিক করলে রিমার্ক এডিট ডায়ালগ খোলে (`openRemarkDialog`,
  আগের কোডটাই, শুধু আলাদা ফাংশনে), লং-প্রেস করলে প্রোফাইল ডায়ালগ
  খোলে। কোনো ফোনে টুলবারের চাইল্ড অর্ডার বদলালেও আর ভাঙবে না।

## ৬. মেনুর আপস্ট্রিম লিংক বাদ
- `app/src/main/res/menu/menu_main.xml`, `MainActivity.kt` —
  `main_git` (github.com/FBlackBox/BlackBox) আর `main_tg`
  (t.me/fvblackbox) মেনু আইটেম বাদ। এগুলো আপস্ট্রিম লেখকের পেজ,
  CloneLab-এর না। `open_source_path` / `tg_group` স্ট্রিং তিন ভাষা
  থেকেই বাদ দেওয়া হয়েছে। `android.net.Uri` ইমপোর্টও আর লাগে না
  বলে বাদ দেওয়া হয়েছে।

## ৭. অব্যবহৃত ফাইল — ডিলিটের তালিকা
- `DELETE_FILES.txt` (নতুন, রেপো রুট) — ৭টি ফাইল:
  `assets/multiw.gif` (৫.৭ MB, কোডে কোথাও ব্যবহার হয় না),
  `assets/banner.png`, `android-mirror/.../ExampleUnitTest.java`
  (২+২=৪ টেস্ট), Pine xz-এর ৪টি টেস্ট `.c` ফাইল। CMakeLists শুধু
  ৩টি xz সোর্স (`xz_crc32`, `xz_dec_lzma2`, `xz_dec_stream`) বিল্ড
  করে, তাই টেস্ট ফাইলগুলো APK-তে যায় না — তবু রেপোতে থাকা মানে
  ডেমো/টেস্ট থাকা। জিপ দিয়ে ডিলিট হয় না বলে ফাইলটাতে GitHub ওয়েব
  আর টার্মিনাল — দুইভাবেই ডিলিটের নির্দেশনা আছে।

## Patch 2 টেস্ট করার তালিকা (ফোনে)
1. টুলবারে ট্যাপ করলে রিমার্ক এডিট খোলে কিনা; লং-প্রেস করলে প্রোফাইল
   ডায়ালগে Profile ID আর রিমার্ক আসে কিনা, "Test token" লেখা আর
   কোথাও নেই কিনা।
2. অ্যাপ আনইনস্টল করে `Keep data` দিয়ে আবার ইনস্টল করলে আগের ডেটা
   ফেরে কিনা (v3 ব্যাকআপ); `Fresh profile next install` দিয়ে
   ইনস্টল করলে ডেটা খালি শুরু হয় কিনা।
3. Fake Location ম্যাপ খুলে কিছু না ট্যাপ করে ব্যাক চাপলে ক্লোন
   অ্যাপের লোকেশন বদলায় না কিনা; ট্যাপ করলে সেই জায়গাই সেট হয় কিনা।
4. GMS নেই এমন ফোনে GMS ইনস্টল চাপলে এখন "Installed Successfully"
   না এসে আসল ফেল মেসেজ আসে কিনা।
5. মেনুতে Open Source / Telegram Group আর নেই কিনা; Settings,
   Fake Location, Refresh process আগের মতো কাজ করে কিনা।

# Patch 1 — বাগ ফিক্স আর অসম্পূর্ণ ফিচার (2026-12-01)

## বাগ ফিক্স

- `app/build.gradle` — `CloneLab64Beta`-র `APP_ICON` ভুল ছিল
  (`@mipmap/ic_launcher_round_beta`)। এখন `@mipmap/ic_launcher_beta`,
  যেমন `CloneLab32Beta`-তে ছিল।
- `app/src/main/res/values-zh-rCN/strings.xml`,
  `app/src/main/res/values-zh-rTW/strings.xml` — `restore_data_failed`
  স্ট্রিং যোগ করা হয়েছে। আগে চীনা ভাষায় এই মেসেজ ছিল না।
- `app/src/main/AndroidManifest.xml` — সব activity-তে
  `android:exported` স্পষ্ট করে দেওয়া হয়েছে। `WelcomeActivity`
  `exported="true"` (লঞ্চার), বাকিগুলো `exported="false"`।
  targetSdk না বাড়িয়েও ভবিষ্যতের জন্য সঠিক ঘোষণা।
- `app/src/main/java/com/clonelab/app/app/App.kt` — `base!!` বাদ।
  `base` null হলে এখন নিরাপদে ফেরত যায়, আর `getContext()` attach-এর
  আগে ডাকলে পরিষ্কার `IllegalStateException` দেয়, রহস্যময়
  `lateinit` ক্র্যাশ নয়। `isAttached()` যোগ করা হয়েছে।
- `app/src/main/java/com/clonelab/app/view/main/ShortcutActivity.kt` —
  শর্টকাট থেকে খোলার আগে যাচাই করে: `pkg` খালি হলে বা ওই user-এ
  অ্যাপ ইনস্টল না থাকলে লঞ্চ করে না, `start_fail` দেখিয়ে বন্ধ হয়।
  লঞ্চ ফেল করলেও এখন টোস্ট দেখায়।
- `.github/workflows/unzip-and-build.yml` — কমিট মেসেজ এখন
  `Auto extracted zip files (unzip-and-build)`। তাই `unzip.yml`-এর
  গার্ড (`Auto extracted` থাকলে skip) এটাকে আর আবার ট্রিগার করবে না,
  লুপ বন্ধ হলো।
- `.github/workflows/unzip.yml` — শুধু কমেন্ট যোগ: `WORKFLOW_PAT`
  সিক্রেট রেপোতে থাকতেই হবে, নইলে checkout/push ফেল করবে।

## নামে-ছিল / অসম্পূর্ণ ফিচার — এখন সম্পূর্ণ

- **ফেক লোকেশনের জয়স্টিক (Rocker)** —
  `app/src/main/java/com/clonelab/app/view/main/BlackBoxLoader.kt` —
  `afterApplicationOnCreate`-এ `RockerManager.init(application, userId)`
  আনকমেন্ট করা হয়েছে। ফেক লোকেশন চালু থাকলে ক্লোন করা অ্যাপের ভেতরে
  এখন ভাসমান জয়স্টিক আসবে, যেটা দিয়ে লোকেশন সরানো যাবে।
- **খালি ফাংশন** — `app/src/main/java/com/clonelab/app/app/AppManager.kt`
  থেকে খালি `initThirdService()` আর তার কল বাদ দেওয়া হয়েছে।
- **ডেড কোড** — `app/src/main/java/com/clonelab/app/view/fake/FakeManagerActivity.kt`
  থেকে কখনো ডাকা হয় না এমন `finishWithResult()` বাদ দেওয়া হয়েছে।
- **Fake Location — প্রতি user আর Global মোড** —
  - `app/src/main/java/com/clonelab/app/view/main/MainActivity.kt`:
    ফেক লোকেশন মেনু এখন সবসময় user 0 নয়, বর্তমান user (`currentUser`)
    পাঠায়।
  - `app/src/main/java/com/clonelab/app/view/fake/FakeManagerActivity.kt`,
    `FakeLocationViewModel.kt`, `data/FakeLocationRepository.kt`:
    মেনুতে `Set global location` যোগ হয়েছে। ম্যাপে জায়গা বেছে নিলে
    `BLocationManager.setGlobalLocation()` দিয়ে গ্লোবাল লোকেশন সেভ
    হয়, আর ওই user-এর সব ক্লোন অ্যাপ `GLOBAL_MODE`-এ যায়। আগে
    GLOBAL_MODE ইঞ্জিনে ছিল, কিন্তু UI থেকে সেট করার কোনো পথ ছিল না।
  - `app/src/main/res/values/strings.xml`: `fake_global_location`,
    `fake_global_hint`, `fake_global_applied` যোগ হয়েছে।
- **Hide Root / Hide Xposed / Daemon / Xposed enable — রিস্টার্ট** —
  - `app/src/main/java/com/clonelab/app/view/setting/SettingFragment.kt`:
    টগলগুলো এখন শুধু টোস্ট দেয় না। বদলালে `Restart CloneLab?`
    ডায়ালগ আসে — `Restart now` চাপলে অ্যাপ সত্যিই রিস্টার্ট হয়,
    `Later` চাপলে আগের মতো টোস্ট দেখায়।
  - `app/src/main/java/com/clonelab/app/util/AppRestart.kt` (নতুন):
    লঞ্চার intent AlarmManager দিয়ে ২০০ ms পরে শিডিউল করে প্রসেস
    শেষ করে — এই সেটিংগুলো `attachBaseContext`-এ একবারই পড়া হয় বলে
    রিস্টার্ট ছাড়া এগুলোর এফেক্ট হতো না।
  - সুইচের অবস্থা এখন `setDefaultValue` দিয়ে নয়, লোডার যে মান
    আসলে ব্যবহার করে (`hideRoot()` / `hideXposed()` /
    `daemonEnable()`) সেটা দিয়ে `isChecked` বসানো হয়।
- **GMS Manager — বন্ধ দরজার বদলে ব্যাখ্যা** —
  `SettingFragment.kt`: হোস্ট ফোনে GMS না থাকলে বাটন ডিসেবল হয়ে
  থাকত। এখন ট্যাপ করলে ডায়ালগে বলা হয় CloneLab GMS ডাউনলোড করতে
  পারে না, আগে ফোনে Google Play services ইনস্টল করতে হবে
  (`gms_not_available_hint`)।
- **Hotfix — ভ্যালিডেশন** —
  `app/src/main/java/com/clonelab/app/data/AppsRepository.kt`:
  প্যাচ সেভ করার আগে ফাইলের magic যাচাই করে — `.dex` হলে `dex` +
  `0x0A`, `.apk`/`.jar` হলে ZIP `PK 03 04`। ভুল ফাইল হলে সেভ করে
  না, `Invalid patch file` মেসেজ দেয়। `openInputStream(uri)!!`
  আর `parentFile!!` বাদ — null হলে পরিষ্কার IOException।
  (`hotfix_invalid` স্ট্রিং যোগ হয়েছে।)
- **ম্যাপের পারমিশন** —
  `app/src/main/java/com/clonelab/app/view/fake/FollowMyLocationOverlay.kt`:
  পুরনো `onRequestPermissionsResult` সব পারমিশন আবার চেয়ে লুপে
  ফেলত। এখন Android 10+-এ কোনো পারমিশন চাওয়া হয় না (ম্যাপে
  লোকেশন পারমিশন লাগে না, টাইল ক্যাশ অ্যাপ-প্রাইভেট), Android 9 ও
  তার নিচে শুধু স্টোরেজ পারমিশন চাওয়া হয়, আর deny হলে একবার টোস্ট
  দেখায়। লং-প্রেসেও এখন ট্যাপের মতোই জায়গা বেছে নেওয়া যায়
  (আগে লং-প্রেস কিছু করত না)।
- **ক্লোনের ভেতর থেকে ইনস্টল** — ইচ্ছা করে `false`-ই রাখা হয়েছে
  (NOT_DONE.md দেখুন), তবে `BlackBoxLoader.kt`-এ এখন পরিষ্কার কমেন্ট
  আছে কেন false, আর `file` null / ফাইল না থাকলে আগেই false ফেরে।

## Patch 1 টেস্ট করার তালিকা (ফোনে)
1. অ্যাপ খোলে কিনা, Telegram ক্লোন হয় কিনা (আগের মতো)।
2. Settings > Hide Root / Daemon বদলে `Restart now` চাপলে অ্যাপ
   রিস্টার্ট হয় কিনা, আর সেটিং টিকে থাকে কিনা।
3. মেনু > Fake Location — User 1-এ গিয়ে লোকেশন সেট করলে শুধু
   User 1-এর অ্যাপে প্রযোজ্য হয় কিনা; মেনুর `Set global location`
   দিয়ে গ্লোবাল লোকেশন সেট করলে সব অ্যাপে একই লোকেশন আসে কিনা।
4. ফেক লোকেশন চালু থাকা অ্যাপ খুললে ভাসমান জয়স্টিক আসে কিনা।
5. ক্লোন অ্যাপে Hotfix-এ ভুল ফাইল (যেমন .txt) বাছলে
   `Invalid patch file` আসে কিনা, আর সঠিক .dex বাছলে সেভ হয় কিনা।
6. GMS নেই এমন ফোনে GMS Manager ট্যাপ করলে ব্যাখ্যার ডায়ালগ আসে কিনা।
7. Beta 64-bit বিল্ড করলে আইকন আর গোল না হয়ে সঠিক Beta আইকন
   দেখায় কিনা (শুধু Beta ফ্লেভার বিল্ড করলে)।
