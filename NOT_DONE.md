# NOT_DONE — এই প্যাচে যা করা হয়নি, আর কেন

ব্যবহারকারীর নির্দেশে নিচের ৫টা একদম করা হয়নি। বাকি যেগুলো করা
হয়নি, সেগুলোও এখানে কারণসহ লেখা আছে — অর্ধেক করে রাখা হয়নি।

## ১. targetSdk আপগ্রেড — করা হয়নি
`targetSdkVersion 30` যেমন ছিল তেমনই আছে। ৩১+ করলে
`android:exported`, স্টোরেজ, পারমিশন, ব্যাকগ্রাউন্ড — অনেক জায়গা
একসাথে বদলাতে হয়, আর Pine / BlackBox ইঞ্জিন Android 12+ আচরণে
পরীক্ষা ছাড়া ভাঙতে পারে। Manifest-এ `exported` শুধু ঘোষণা হিসেবে
ঠিক করা হয়েছে, targetSdk বাড়ানো হয়নি।

## ২. Pine নতুন করে লেখা — করা হয়নি
`Bcore/pine-core` (ART হুক, trampoline, 16KB page-size) ছোঁয়া
হয়নি। এটা নেটিভ C++ / ART ইন্টার্নাল — ভুল করলে সব ক্লোন অ্যাপ
ক্র্যাশ করবে, আর এই পরিবেশে Android ফোনে রান করে যাচাই করার উপায়
নেই।

## ৩. Per-clone ফিঙ্গারপ্রিন্ট / Android ID / টাইমজোন / ভাষা — করা হয়নি
- প্রতি ক্লোনের আলাদা ফিঙ্গারপ্রিন্ট, Android ID, ডিভাইস মডেল/
  ব্র্যান্ড — ইঞ্জিনে এর কোনো per-clone স্টোর বা UI নেই।
- প্রতি ক্লোনের টাইমজোন — অ্যাপ মডিউলে এর কোনো কোড নেই।
- প্রতি ক্লোনের ভাষা — ইঞ্জিন নিজেই এটা সমর্থন করে না:
  `ILocaleManagerProxy.java`-তে লেখা আছে কন্টেইনার per-app ভাষা
  সাপোর্ট করে না, `setApplicationLocales` ক্র্যাশ এড়াতে গিলে ফেলা
  হয়। UI বানিয়ে দিলেও ইঞ্জিন সেটা ফেলে দিত — সেটা আবার নামে-থাকা
  ফিচার হতো।
  আপডেট (Patch 4, 2026-12-01): `getApplicationLocales` *পড়া* এখন
  আর ক্র্যাশ করে না — খালি LocaleList ফেরত দেওয়া হয়, সিস্টেম
  ডিফল্ট ভাষা চলে। কিন্তু per-clone ভাষা *সেট* করা এখনো সমর্থিত নয়।
  আপডেট (Patch 5, 2026-12-01): প্রতি ইউজারের প্রোফাইল ভাষা এখন
  প্রসেস-লেভেলে লাগানো হয় (`Locale.setDefault()` + অ্যাপের resources-এ
  `updateConfiguration`, আর `getApplicationLocales` ওই ভাষা ফেরত দেয়)।
  এটা Java-লেভেলের সমাধান — `setApplicationLocales` দিয়ে সিস্টেমকে
  per-app ভাষা জানানো এখনো হয় না, আর টাইমজোনও শুধু Java-লেভেলে
  (`TimeZone.setDefault()`) কাজ করে, নেটিভ পড়ায় নয়।
  আপডেট (Patch 6, 2026-12-01): ব্যবহারকারী স্পষ্ট করে চাওয়ায় Android
  ID আর Wi-Fi MAC-এর নিষেধাজ্ঞা তুলে নেওয়া হয়েছে — এখন প্রতি
  ইউজারের প্রোফাইল থেকে দুটোই কাস্টমাইজ করা যায় (খালি রাখলে আসল
  Android ID / বিল্ট-ইন ভুয়া MAC)।
  আপডেট (Patch 7, 2026-12-01): ব্যবহারকারী স্পষ্ট করে চাওয়ায়
  IMEI-এর নিষেধাজ্ঞাও তুলে নেওয়া হয়েছে — এখন প্রতি ইউজারের
  প্রোফাইল থেকে IMEI কাস্টমাইজ করা যায় (খালি রাখলে ফিক্সড ভুয়া
  IMEI)।
  আপডেট (Patch 8, 2026-12-01): MEID, IMSI, ফোন নম্বর আর Wi-Fi
  SSID-ও এখন প্রতি ইউজারের প্রোফাইল থেকে কাস্টমাইজ করা যায়
  (খালি রাখলে আগের ফিক্সড ভুয়া মান / নম্বর নেই / BlackBox_Wifi)।
  ফোনের মডেলের নিষেধাজ্ঞা এখনো বহাল আছে।
  আপডেট (Patch 17, 2026-12-01): ডিভাইসের নাম আর স্ক্রিন
  সাইজ/রেজুলেশন এখন প্রতি ইউজারের প্রোফাইল থেকে কাস্টমাইজ
  করা যায় (নাম খালি রাখলে “Android”, স্ক্রিন System default
  রাখলে আসল স্ক্রিন)। একই প্যাচে ১১টা লিকের মধ্যে ৯টা বন্ধ
  করা হয়েছে — Wi-Fi স্ক্যান রেজাল্ট, সেভ করা নেটওয়ার্ক,
  SubscriptionManager, ডিভাইসের নাম, লোকাল IP, ব্লুটুথ,
  /sys MAC ফাইল, ফেক লোকেশন চালু, শেয়ার্ড স্টোরেজ। এখনো
  ফেক করা যায় না: native কোডের মডেল পড়া (system property)
  আর CPU /proc + লাইভ সেন্সর ভ্যালু — এগুলো মডেল-লেভেল,
  একা একটা ডিভাইস চেনা যায় না। ডিভাইস মডেল/ব্র্যান্ড/
  ফিঙ্গারপ্রিন্ট বদলানোর নিষেধাজ্ঞা এখনো বহাল আছে — শুধু
  ডিভাইসের *নাম* বদলানো যায়, মডেল নয়।
  আপডেট (Patch 24, 2026-12-03): মডেল/ব্র্যান্ড/ফিঙ্গারপ্রিন্ট/
  সিরিয়ালের নিষেধাজ্ঞা তুলে নেওয়া হয়েছে — এখন প্রতি ইউজারের
  প্রোফাইল থেকে ডিভাইস পরিচয় (মডেল, ব্র্যান্ড, ডিভাইস,
  ম্যানুফ্যাকচারার, প্রোডাক্ট, বিল্ড আইডি, ফিঙ্গারপ্রিন্ট,
  সিরিয়াল) কাস্টমাইজ করা যায়; খালি রাখলে প্রতি ইউজারে আলাদা
  derived মান যায় (৬টা ডিভাইসের টেবিল থেকে, userId দিয়ে বাছা)।
  WebView User-Agent-ও এখন একই ভুয়া মডেল থেকে derived হয়
  (getter আছে, প্রোফাইলে আলাদা ফিল্ড নেই)। তবে ইঞ্জিনের
  Build-ফিল্ড হুক এখনো অন্য স্লাইসের কাজ — হুক না বসা পর্যন্ত
  ক্লোন আসল Build ফিল্ডই দেখবে। নেটিভ মডেল/CPU পড়া আর
  নেটিভ ro.* property পড়া এখনো ফেক করা যায় না।

## ৪. VirtualProfile কে ইঞ্জিনে জোর করে পাঠানো — করা হয়নি
`VirtualProfileStore`-এর profileId শুধু অ্যাপের SharedPreferences-এ
থাকে। এটাকে জোর করে ইঞ্জিনের ডিভাইস-আইডি হিসেবে পাঠানো হয়নি —
ইঞ্জিনে এরকম কোনো API নেই, আর জোর করে পাঠালে সেটা আসল ডিভাইস
পরিচয় বদলানোর চেষ্টা হতো।
Patch 2-এ যা করা হয়েছে (ইঞ্জিনে পাঠানো নয়): `testToken` পুরো বাদ
দেওয়া হয়েছে, আর profileId-কে ব্যাকআপের মালিকানার পরিচয় হিসেবে
বাস্তব কাজ দেওয়া হয়েছে — ব্যাকআপ মার্কারে profileId লেখা হয় আর
রিস্টোরের সময় সেটা মেলানো হয়। ডায়ালগে এখন "Test token" আর দেখায়
না, শুধু Profile ID আর রিমার্ক দেখায়।

## ৫. ক্লোনের ভেতর থেকে APK ইনস্টল true করা — করা হয়নি
`BlackBoxLoader.requestInstallPackage()` ইচ্ছা করে `false`
রিটার্ন করে। `true` করলে ক্লোনের ভেতরের অ্যাপ হোস্টের অনুমতি
ছাড়া APK ইনস্টল করতে পারত — এটা নিরাপত্তা-সংক্রান্ত সিদ্ধান্ত,
তাই বদলানো হয়নি। শুধু কোডে পরিষ্কার কমেন্ট যোগ করা হয়েছে।

## ৬. Xposed প্রতি ক্লোনে আলাদা করে চালু/বন্ধ — করা হয়নি
Xposed enable এখন গ্লোবাল (`BXposedManager.setXPEnable`) — সব
ক্লোনের জন্য একসাথে। প্রতি ক্লোনে আলাদা scope বানাতে
`BXposedManager` / Bcore ইঞ্জিন নতুন করে লিখতে হয়। সেটা না যাচাই
করে করলে এখনকার কাজ-করা Xposed ভেঙে যাওয়ার ঝুঁকি ছিল।

## ৭. SDK / compileSdk এক করা — করা হয়নি
`app` 29, `Bcore` 28, বাকিগুলো 30 — এই অমিল যেমন ছিল তেমনই আছে।
`build.yml` ইতিমধ্যে তিনটি build-tools-ই ইনস্টল করে, তাই বিল্ড
হয়। compileSdk এক করতে গেলে পুরো Gradle বিল্ড চালিয়ে যাচাই
করতে হয় — এই পরিবেশে JDK 21 থাকায় Gradle 6.7.1 / AGP 4.0.1
দিয়ে সেই বিল্ড চালানো যায় না, তাই আন্দাজে বদলানো হয়নি।

## ৮. ৩২-বিট (CloneLab32) বিল্ড build.yml-এ যোগ করা — করা হয়নি
`build.yml` এখনো শুধু `assembleCloneLab64Debug` বানায়। ৩২-বিট
ফ্লেভার একই job-এ যোগ করলে ৩২-বিট বিল্ড ফেল করলে ৬৪-বিট APK-ও
আসত না — এখনকার কাজ-করা ডেলিভারি ঝুঁকিতে পড়ত। আলাদা job হিসেবে
যাচাই করে পরে যোগ করা উচিত।

## ৯. `build.yml`-এর JDK 17 → JDK 11 সুইচ সরানো — করা হয়নি
দুই ধাপের JDK সেটআপ ভঙ্গুর, কিন্তু এক ধাপে (শুধু JDK 11) করলে
নতুন sdkmanager চলবে কিনা তা GitHub Actions-এ চালিয়ে যাচাই করা
ছাড়া বলা যায় না। তাই যেমন ছিল তেমনই রাখা হয়েছে।

## ১০. WORKFLOW_PAT ছাড়া unzip চালানো — করা হয়নি
`unzip.yml` এখনো `secrets.WORKFLOW_PAT` চায়। `GITHUB_TOKEN`-এ
বদলালে push-এ আর অন্য workflow ট্রিগার হতো না (GitHub-এর নিয়ম),
তাই অটো-বিল্ড বন্ধ হয়ে যেত। সিক্রেটটা রেপোতে সেট করতেই হবে —
`unzip.yml`-এ কমেন্টে সেটা লিখে দেওয়া হয়েছে।

## ১১. System logcat — শুধু CloneLab-এর UID (Patch 3-এর সীমা)
Diagnostics-এর System logcat শুধু CloneLab-এর নিজের UID-র লগ দেখায়।
Android-এর নিয়মে কোনো সাধারণ অ্যাপ অন্য অ্যাপের logcat পড়তে পারে না
(READ_LOGS সিস্টেম পারমিশন)। ক্লোন অ্যাপগুলো CloneLab-এরই UID-তে চলে
বলে তাদের ক্র্যাশ আসে, কিন্তু হোস্টে ইনস্টল করা আসল অ্যাপের লগ আসে না।
এটা Android-এর সীমা, কোডের বাগ না।

## Patch 19-এ নেই (2026-12-02)
Audit 7-এর বাকি সব — ইচ্ছা করে এই প্যাচে নেওয়া হয়নি:
- মৃত `getDeviceId` আর `GetLastKnownLocation` হুক — যেমন ছিল
  তেমনই আছে (ক্ষতিকর নয়; আসল রুট `getDeviceIdWithFeature` /
  `getLastLocation` আগেই ফেক করা)।
- খালি প্রোফাইলে আসল Android ID / অপারেটর / GPS যাওয়া
  (S1-D1) — ডিজাইন সিদ্ধান্ত, হুকের ফিক্স নয়।
- সব ইউজারে একই ফিক্সড ভুয়া মান (একই MD5/MAC/IP/SIM
  সিরিয়াল) (S1-D2/S1-D3) — প্রতি ইউজারে আলাদা মান বানানো
  ডিজাইন বদল, এই প্যাচে নয়।
- MCC টেবিল শুধু ৩৩ দেশ (S2-D-06) — UI স্পিনারে ওই ৩৩টাই
  আছে, তাই পৌঁছানো যায় না।
- `RemoveUpdates` (S3-D9), সেভ-সময়ের re-apply ফাঁক (S3-D10),
  `getDhcpInfo` / `getPrivilegedConnectedNetwork` (S3-D12), BLE
  স্ক্যান (S3-D13), Pine-এর চুপচাপ fall-through লগ (S4-D5),
  `getWho()` null হলে চুপচাপ প্রক্সি মরা (S4-D6),
  BJobManagerService-এর unresolvable সার্ভিস (S4-D3)।
- ক্লিপবোর্ড প্রক্সি (S5-D2), হোস্ট সার্ভিসে fall-through
  (S5-D5), `copyAccountToUser` চেক (S5-D7), v2 ব্যাকআপ (S5-D8),
  আনইনস্টলে "ফ্রেশ প্রোফাইল" (S5-D9), ব্যাকআপ/ক্লিয়ার/লিস্টিং
  ছোটখাটো (S5-D10/D11/D12)।
- `NetworkInterface.getInetAddresses()` (আসল লোকাল IP),
  `MediaDrm.getPropertyString` (systemId), WebView User-Agent,
  সেন্সর, /proc/cpuinfo, Play Integrity / SafetyNet, প্রোফাইল
  প্রক্সির সীমা (S6) — আর same-UID ফাঁক (এক ক্লোন অন্য
  ইউজারের ডেটা পড়তে পারে) — ডিজাইনের কাজ, এই প্যাচে নয়।
- `getSingleScanResults` (যাচাই হয়নি বলে যোগ করা হয়নি),
  `getSubscriptionId(int)` (Android 13+, তালিকায় ছিল না),
  "iphonesubinfo"-র ServiceManager ক্যাশ বদল (BinderInvocationStub-এ
  বদলাতে হতো)।
- NOT FAKEABLE ৪টা (Build ফিল্ড, /proc/cpuinfo, নেটিভ system
  property, লাইভ সেন্সর) — এই আর্কিটেকচারে করা যায় না।

## Patch 20-এ নেই (2026-12-02)
Hook audit-এ ইচ্ছা করে নেওয়া হয়নি:
- প্রতি-অ্যাপ ফিল্টার UI (লাইনে package নাম আছেই, ফিল্টার পরে)।
- লাইভ auto-refresh (অন্য ভিউগুলোর মতো reopen/Refresh)।
- নেটিভ/সরাসরি পড়া রেকর্ড করা (Build ফিল্ড, /proc, সেন্সর —
  interception point-ই নেই)।
- identity ছাড়া অন্য binder কল রেকর্ড করা।
- `getCurrentLocation`-কে PROFILE হিসেবে দেখানো (মান listener
  দিয়ে যায় বলে EMPTY দেখায়)।
- `getSingleScanResults` হুক নিজে, `getSubscriptionId(int)`,
  `getDhcpInfo` হুক — তালিকায় আছে, হুক নেই।
- কোনো হুকের return মান বদলানো — Patch 20 শুধু রেকর্ড করে,
  এটাই ডিজাইন।
- same-UID ফাঁক, ক্লিপবোর্ড, BLE — আগের মতোই বাকি।

## Patch 21-এ নেই (2026-12-02)
- S5-D6 deny-by-default (পরিচয় ছাড়া অন্য মেথডও একই প্রক্সিতে থাকে — সব বন্ধ করলে টেলিফোনি স্টেটের মতো জরুরি কল ভেঙে যেত; identity মেথডগুলো আলাদা করে হুক করা হয়েছে)।
- WebView User-Agent (রেন্ডারার সব হুকের বাইরে চলে — ইঞ্জিনে ধরার জায়গা নেই)।
- সেন্সর তালিকা / লাইভ সেন্সর মান, নেটিভ timezone/locale (S1-D9), /proc/cpuinfo, নেটিভ system properties, Build ফিল্ড — NOT FAKEABLE / মডেল-স্তর মাত্র।
- Play Integrity / SafetyNet / App Set ID (ফেক করা যায় না, করাও উচিত নয়)।
- getNetworkInterfaces() fabrication (NetworkInterface অবজেক্ট বানানো যায় না; নাম পরিচয় নয় — getInetAddresses() হুক মানগুলো ঢাকে)।
- getSingleScanResults (Android 16-এর IWifiManager-এ আছে কিনা এখনো যাচাই হয়নি)।
- S5-D3 same-UID ছিদ্র: নিরাপদ in-engine নিয়ম নেই। ইঞ্জিনের নিজের পড়া (accounts.conf, user.conf, uid.conf, fake-location.conf, virtual_profile_store.xml) ক্লোনের একই প্রসেসে চলে — পথ দেখে ইঞ্জিনের পড়া আর ক্লোনের পড়া আলাদা করা যায় না; নিয়ম বদলালে ইঞ্জিন ভেঙে যেত (যেমন প্রোফাইল পড়া বন্ধ হয়ে সব fake হারিয়ে যেত)। আসল ফিক্স হলো ইঞ্জিন সার্ভিস আলাদা প্রসেসে নেওয়া — আর্কিটেকচার বদল, এই প্যাচের বাইরে। সাধারণ অ্যাপ নিজে থেকে absolute পথে অন্য ইউজারের ডেটা পড়ে না।
- SSID-র derived মান নেই — খালি থাকলে এখনো "BlackBox_Wifi" (সব ইউজারে একই); তবে দেশ সিলেক্টে এখন প্রতি ইউজারে আলাদা SSID তৈরি হয়।
- PendingIntent-ভিত্তিক লোকেশন ডেলিভারি fake ON থাকলে হয় না (swallow করা হয় — আসল GPS যায় না, তবে আপডেটও আসে না)।
- ল্যাট/লং রেঞ্জ চেক save-এ নেই (শুধু finite চেক)।

## Patch 22-এ নেই (2026-12-02)
- বিজ্ঞাপন ID (GAID) ফেক করা — GMS-এর দরজা বন্ধ, তাই GAID পাওয়া যায় না। ফোনের Settings → Google → Ads → Reset advertising ID দিয়ে ব্যবহারকারী নিজে বদলাতে পারেন।
- ক্যামেরা/মাইক ফেক (xCam) — পরের প্যাচে যাবে, এই প্যাচে ছোঁয়া হয়নি।
- অপারেটরের নাম বনাম numeric কোডের মিল, ১৪টা দেশে: numeric কোড সব দেশে MCC+"01", নাম সবচেয়ে বড় ক্যারিয়ারের। দুটো মেলাতে দেশ-অনুযায়ী MNC টেবিল লাগবে, যা শেয়ার করা numeric কোড (হুক + Diagnostics) বদলে দিত — ভুল MNC বসার ঝুঁকি নিয়ে এই প্যাচে করা হয়নি। Patch 21-এর SSID নোট আপডেট: স্ক্যান SSID এখন per-user derived (Patch 22), কিন্তু `GetConnectionInfo`-র SSID প্রোফাইল খালি থাকলে এখনো "BlackBox_Wifi" (সব ইউজারে একই)।
- প্রোফাইল UI-র নতুন অংশ (অপারেটরের নাম, স্ক্যান নেটওয়ার্ক, fake-SIM বিবরণ) programmatic — layout XML / strings.xml-এ নেওয়া হয়নি, লেবেলগুলো Kotlin-এ লেখা স্ট্রিং।
- `getSingleScanResults` হুক — IWifiScanner-এ এই মেথডই নেই (রেপোর AIDL অনুযায়ী), তাই হুক বসানোর জায়গা নেই; HookAudit-এ watch করা আছে, কেউ ডাকলে REAL দেখাবে (ডাকার পথ নেই)।
- Same-UID ছিদ্র, deny-by-default, WebView User-Agent, সেন্সর, Play Integrity, `getNetworkInterfaces()` fabrication — আগের মতোই বাকি (Patch 21-এর তালিকা দেখুন)।
- Meto-র অ্যাকাউন্ট লিংক খালি মান ছিল কিনা — এই প্যাচ সেটা প্রমাণ করে না; শেয়ারড স্টোরেজের টোকেন / IP এখনো সন্দেহভাজন, ফোনে টেস্টে যাচাই করতে হবে।

## Patch 24-এ নেই (2026-12-03)
- **Build.* static ফিল্ড সরাসরি পড়া (MODEL/BRAND/DEVICE/FINGERPRINT)** — Pine মেথড হুক করে, static-ফিল্ড পড়া হুক করতে পারে না। এই প্যাচের ro.* হুক SystemProperties দিয়ে পড়া অ্যাপকে ভুয়া মান দেয়, কিন্তু `Build.MODEL` সরাসরি পড়া অ্যাপ এখনো আসল মডেল দেখে। Static-final ফিল্ড reflection দিয়ে বদলানোর চেষ্টা করা হয়নি — Android ভার্সন ভেদে অনির্ভরযোগ্য, ক্র্যাশের ঝুঁকি।
- **Firebase Installation ID** — বানানো হয়নি, কারণ: FirebaseInstallations ক্লাস অ্যাপের dex-এ থাকে (অনেক অ্যাপে থাকেই না), আর হুক বসানোর সময়ে অ্যাপের classloader এখনো আসেনি (BActivityThread:179-190 হোস্ট loader-এ ফলব্যাক করে)। দরকারও নেই: FID প্রতি-installation মান, আর per-user ডেটা-ডিরেক্টরি রিডাইরেক্টে প্রতি ইউজারের FID এমনিতেই আলাদা হয়। ভুয়া FID-এর সার্ভারে valid টোকেন থাকতো না — Firebase ফিচার ভেঙে যেতো।
- **GAID (Advertising ID)** — বানানো হয়নি, কারণ: AdvertisingIdClient অ্যাপ-dex-এর Play Services ক্লাস, কোনো নির্ভরযোগ্য generic হুক পয়েন্ট নেই, আর হুক বসানোর সময়ে অ্যাপের classloader নেই। GMS ক্লোনে ইনস্টল নেই, তাই GAID কল সব ক্লোনে একইভাবে ফেইল করে (identical-empty — কোনো পরিচয় বহন করে না)। workaround আগের মতোই: ফোনের Settings → Google → Ads থেকে GAID রিসেট করুন।
- **পাবলিক IP / প্রতি-ক্লোন প্রক্সি** — কোনো হুকে ফোনের egress IP বদলায় না। প্রোফাইলের proxyHost/proxyPort আগের মতোই শুধু JVM প্রপার্টি (HttpURLConnection/OkHttp মানে; WebView আর raw socket উপেক্ষা করে)। পুরো per-clone রাউটিং OS-লেভেল per-clone VPN চায় — একসাথে একটাই VpnService সক্রিয় থাকে, আর সব ক্লোন হোস্ট UID শেয়ার করে বলে UID-ভিত্তিক রাউটিং ক্লোন আলাদা করতে পারে না। এই প্যাচে শুধু একটা বাগ সারানো হয়েছে: proxy ছাড়া ইউজারে পুরনো ইউজারের proxy আর আটকে থাকে না (BlackBoxLoader-এ clear)।
- **নেটিভ `__system_property_get` / `property_get` / ioctl হুক** — শুধু মূল্যায়ন করা হয়েছে, বসানো হয়নি: এগুলো framework startup-এও চলে, তাই global ফেক ক্লোন ভেঙে দিতে পারে। নিরাপদে scope করা (শুধু নির্দিষ্ট key, শুধু ক্লোন-প্রসেস) যায়নি।
- **`ro.boot.serialno`, `ro.build.version.*`, `ro.hardware`, `ro.product.board`, `ro.product.cpu.abi`** — ইচ্ছা করে হুক করা হয়নি (boot/framework-এর জন্য সত্য মান দরকার, আর এগুলোতে per-device পরিচয় থাকে না)।
- **MediaTek ccmni0 ইন্টারফেস** — rmnet হুকে শুধু rmnet0–9 + rmnet_data* আছে; vivo MediaTek হলে তার মোবাইল-ডেটা ইন্টারফেস (ccmni0) আসল local IP দিতে পারে। Patch 25-এর প্রশ্ন।
- **Client Hints (Sec-CH-UA-Model)** — নেটিভ থেকে আসে, আসল Build ফিল্ড ব্যবহার করে; UA হুক ঢাকে না। UA-র মডেল আর আসল `Build.MODEL` না মিললে সার্ভার ধরতে পারে।
- **`setUserAgentString(null)` / `("")` রিসেট** — abstract মেথড বলে intercept করা যায় না; অ্যাপ UA রিসেট করলে আসল default UA ফিরে আসে। অ্যাপ নিজে custom UA সেট করলেও ভুয়া UA overwrite হয়ে যায়।
- **ডিভাইস টেবিলে ৬টা ডিভাইস** — userId ৬ ব্যবধানে দুই ইউজার একই মডেল পায়; ফিঙ্গারপ্রিন্ট আর সিরিয়াল তখনো আলাদা। বৈচিত্র্য বাড়াতে টেবিলে সারি যোগ করতে হবে।
- `isActiveSubId` (Patch 23 থেকে বাকি) — ফলাফল শুধু true/false, classifier জানে না কোন sub id জিজ্ঞেস করা হয়েছে; true এখনো REAL দেখাবে।
- ক্যামেরা/মাইক ফেক (xCam), same-UID ছিদ্র, deny-by-default, Play Integrity, `getNetworkInterfaces()` fabrication (rmnet যোগ ছাড়া), public IP ফেক — আগের মতোই বাকি (Patch 21/22/23-এর তালিকা দেখুন)।

## Patch 23-এ নেই (2026-12-03)
- `isActiveSubId`-র classifier case — ফলাফল শুধু true/false, কোন sub id জিজ্ঞেস করা হয়েছে classifier জানে না (`record()`-এ args যায় না)। true এখনো REAL দেখাবে। ঠিক করতে `record()`-এর signature বদলে মেথডের args পাঠাতে হবে।
- Fake SIM বিবরণে ফোন খালি থাকলে "(none)" — derived নম্বর দেখায় না, কারণ derived line-1 নম্বরের parameterised getter নেই আর UI-তে derivation ডুপ্লিকেট করা হয়নি। ICCID-তে derived মান ঠিকই দেখায়।
- হাতে লেখা মান পুরনো দেশের auto আকৃতির সাথে হুবহু মিলে গেলে দেশ বদলে regenerate হয়ে যায় — auto-বানানো না হাতে লেখা, চেনা যায় না। per-field Generate বাটন দিয়ে ফিরিয়ে আনা যায়।
- বিজ্ঞাপন ID (GAID), ক্যামেরা/মাইক ফেক (xCam), same-UID ছিদ্র, deny-by-default, সেন্সর, Play Integrity, `getNetworkInterfaces()` fabrication — আগের মতোই বাকি (Patch 21/22-এর তালিকা দেখুন)। WebView User-Agent Patch 24-এ বানানো হয়েছে।

## Patch 25-এ নেই (2026-12-03)
- **MediaTek ccmni0 ইন্টারফেস — যোগ করা হয়নি** — প্রমাণ পাওয়া যায়নি: `~/workspace/user/files/CloneLab-diagnostics__*.txt` (সব এক্সপোর্ট, __1–__16) আর পুরো কোডবেসে `ccmni` খুঁজে ০টা হিট; এক্সপোর্টে `rmnet`-ও কোথাও নেই; Hook audit-এ `getInetAddresses()`-এ একমাত্র দেখা ইন্টারফেস `wlan0` (১৫টা লাইন)। vivo V2310 মোবাইল ডেটায় ccmni* ব্যবহার করে কিনা যাচাই হয়নি — নাম আন্দাজে যোগ করা হয়নি (যে ইন্টারফেস ফোনে নেই সেটা ফেক করলে ভুল আচরণ হবে)। যাচাইয়ের পথ: vivo-তে মোবাইল ডেটা চালু করে Termux-এ ইন্টারফেস তালিকা (`ip link` বা NetworkInterface তালিকা) দেখে মোবাইল-ডেটা ইন্টারফেসের নাম নিশ্চিত করা — Hook audit দিয়ে যাচাই করা যাবে না, কারণ pass-through হওয়া ইন্টারফেসের কোনো লাইনই লেখা হয় না। নাম নিশ্চিত হলে rmnet-এর মতোই `isRmnetInterface` প্যাটার্নে যোগ করা যাবে।
- **WebView না বানানো অ্যাপে UA লাইন আসে না** — এটা ফাঁক নয়, নকশা: `applyFakeUserAgent` শুধু WebView construction-এ চলে; অ্যাপ WebView না বানালে `WebView.UserAgent` লাইনই থাকবে না (Diagnostics #16-এ Meto-র ক্ষেত্রে এটাই হয়েছে)। লাইন না থাকা মানে হুক মিস হয়নি, মানে অ্যাপ ওই রানে WebView বানায়নি।
- **UA-র classifier case যোগ করা হয়নি** — দরকার নেই বলে: `WebView.UserAgent` আর `WebSettings.getDefaultUserAgent` দুটোই `HookAudit.recordPine` দিয়ে রেকর্ড হয়, যেখানে caller নিজেই source দেয়; `matchesProfile` শুধু binder-প্রক্সির `record()` পথে চলে। তাই classifier-এ নতুন case না থাকাটা বাদ পড়া নয়।
- **install-time UA রেকর্ড মুছে ফেলা হয়েছে, নতুন নামে বদলানো হয়নি** — পুরনো `Pine.WebView.UserAgent` api নাম নতুন এক্সপোর্টে আর আসবে না (ইচ্ছা করেই); পুরনো এক্সপোর্টের সাথে লাইন-সংখ্যা তুলনা করলে ওই api-র অনুপস্থিতি ভুল বুঝবেন না।
- **`getDefaultUserAgent`-এ দুই fallback-ই ফেল করলে কোনো রেকর্ড হয় না** — `effectiveUserAgent()` আর `syntheticFallbackUa()` দুটোই throw করলে হুক আসল UA-তে fall-through করে, আর তখন কী মান গেল হুক জানে না (আবার `getDefaultUserAgent()` ডেকে জানা যাবে না — re-entrancy হবে), তাই কিছু রেকর্ড করা হয় না। দুটো getter-ই derived মান বানায় বলে এটা কার্যত ঘটার কথা নয়, তবে নীরব fall-through হিসেবে এখানে লেখা থাকলো।
- `setUserAgentString(null)` / `("")` রিসেট, অ্যাপের নিজের custom UA overwrite, Client Hints (Sec-CH-UA-Model), Build.* static ফিল্ড সরাসরি পড়া, Firebase ID / GAID, পাবলিক IP, same-UID ছিদ্র, deny-by-default, Play Integrity, সেন্সর, ক্যামেরা/মাইক ফেক (xCam) — আগের মতোই বাকি (Patch 21/22/23/24-এর তালিকা দেখুন)।

## Patch 26-এ নেই (2026-12-03)
- **Dobby ইনলাইন `__openat` চোক-পয়েন্ট — বানানো হয়নি** — রিসার্চে লেখা ছিল Dobby ইতিমধ্যে vendored, কিন্তু এই working copy-তে `Bcore/src/main/cpp/Dobby/` নেই (যাচাই করা হয়েছে)। Patch 26-এর `__openat` সম্প্রসারণ GOT-স্তরের (NativeIOHook.cpp) — libc-র ভেতরের কল, `/apex` সিস্টেম লাইব্রেরি, স্ট্যাটিক লিংক করা কোড, `dlsym`-এ নেওয়া পয়েন্টার, হাতে লেখা syscall এখনো বাইপাস করে। Dobby আলাদা করে vendoring + ইনলাইন হুক পরের কাজ।
- **`ro.build.version.release` / `ro.hardware` / `ro.soc.*` নেটিভে fake হয়নি** — ওগুলোর কোনো VirtualUserSettings সোর্স নেই; শুধু নেটিভে fake করলে Java-র সাথে অমিল হতো (Java-তে আসল "16", নেটিভে নকল "14" — গবেষণার "সব চ্যানেলে একরকম, নইলে কোনোটাতেই নয়" নীতি ভাঙত)। Java + নেটিভ একসাথে fake করা পরের প্যাচের কাজ।
- **`find`/`foreach` transparent forwarder** — জাল `prop_info` বানানো নিরাপদ নয় (opaque struct, shared memory-র পেছনে); `prop_info` struct সরাসরি পড়া কোড আসল মানই দেখবে। Private property-area copy (YumyHook-এর দাবি) — মেকানিজম UNVERIFIED, চেষ্টা করা হয়নি।
- **`statx` হুক হয়নি** — compileSdk 28-এর NDK হেডারে `statx()` ঘোষণা বা `struct statx` নেই (API 30+ লাগে); হাতে kernel UAPI struct লেখা ABI-ড্রিফটের ঝুঁকি।
- **`read`/`pread`/`fread` ফিল্টার হয়নি, `/proc/self/maps` ফেক হয়নি** — fd-স্তর ফিল্টারে stateful ট্র্যাকিং + বাফারিং লাগে, `/proc` একসঙ্গে পড়ায় deadlock ঝুঁকি (NPatch নোট); maps পুরো ফেক করা userspace-এ প্রায় অসম্ভব (কার্নেল-তৈরি, মুহূর্তেই বাসি, ক্রস-চেকে ধরা পড়ে)।
- **`__open`/`__getcwd` আসলে bionic-এ export করে কিনা যাচাই হয়নি** — না করলে ওই এন্ট্রিগুলো নীরবে নিষ্ক্রিয় থাকে (ক্ষতি নেই, তবে কভারেজ দাবি করা যায় না)।
- **bhook v1.1.0 ব্যবহার করা হয়নি** — Android 16 সাপোর্টের দাবি নেই (README: Android 4.1–14) আর CMake 3.30.5 চায় (প্রজেক্টে 3.10.2); v1.1.2 ব্যবহার করা হয়েছে।
- Build.* static ফিল্ড সরাসরি পড়া, Play Integrity, পাবলিক IP, MediaStore/SAF, xCam/C Lab, same-UID ছিদ্র, deny-by-default, সেন্সর — আগের মতোই বাকি (Patch 21/22/23/24/25-এর তালিকা দেখুন)।

## Patch 27-এ নেই (2026-12-03)
- **হার্ডওয়্যার keybox / TEE-র আসল MediaDrm মান — ফেক করা যায় না** — `provisioningUniqueId` / `serviceCertificate` / `systemId`-র Java-স্তরের মান এই প্যাচে fake হয়, কিন্তু Widevine-এর হার্ডওয়্যার-ব্যাকড keybox (TEE-তে বাঁধা device key, attestation) userspace হুক দিয়ে বদলানো যায় না। Playback-এর সময় Widevine সার্ভার keybox যাচাই করলে fake পরিচয় আর আসল keybox-এর অমিল ধরা পড়তে পারে — এটা Patch 27-এর ডিজাইন-সীমা, কোড দিয়ে সারানো যাবে না (গবেষণা রিপোর্টের "genuinely impossible" তালিকা দেখুন)।
- **হাতে-লেখা মডেলে টেবিল systemId নেই** — মডেল টেবিলের বাইরে হলে `systemIdForModel` null দেয়; তখন stored auto systemId খালি করা হয় আর রানটাইমে MD5-derived স্থিতিশীল দশমিক (10000–99999) আসে। ওই derived মান মডেলের "আসল" systemId নয়, শুধু ফরম্যাট-সঠিক স্থিতিশীল মান — হাতে-লেখা মডেলের আসল systemId জানার কোনো উপায় নেই।
- **হাতে-লেখা systemId টেবিল মানের সাথে মিলে গেলে re-roll হয়** — auto-বানানো না হাতে লেখা, চেনা যায় না (Patch 23-এর subscription নিয়মের মতোই)। per-field Generate বাটন দিয়ে ফিরিয়ে আনা যায়।
- **টেবিলে ৬টা ডিভাইস** — userId ৬ ব্যবধানে দুই ইউজার একই মডেল আর একই systemId পায়; fingerprint/serial/provisioning/serviceCertificate তখনো আলাদা (userId-derived)। বৈচিত্র্য বাড়াতে টেবিলে সারি যোগ করতে হবে (এই প্যাচে করা হয়নি)।
- **systemId ১০ ডিজিটে সীমাবদ্ধ** (লেআউট maxLength 10) — এর চেয়ে বড় দশমিক টাইপ করা যায় না; তবে effective getter স্ট্রিং হিসেবেই ফেরত দেয়, int-এ parse করে না, তাই রানটাইমে সমস্যা নেই।
- **Diagnostics-এ service certificate পুরোটা দেখায় না** — লাইন ছোট রাখতে প্রথম ১৬ hex অক্ষর + "…" দেখানো হয়; পুরো ৩২ অক্ষর দেখতে Hook audit-এর `MediaDrm.getPropertyByteArray(serviceCertificate)` লাইনের bytes(16) রেকর্ড দেখুন।
- **অপারেটরের নাম বনাম numeric কোডের অমিল (১৪টা দেশে)** — Patch 22 থেকে বাকি, এই প্যাচে ছোঁয়া হয়নি।
- Build.* static ফিল্ড সরাসরি পড়া, Play Integrity, পাবলিক IP, MediaStore/SAF, xCam/C Lab, same-UID ছিদ্র, deny-by-default, সেন্সর, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21/22/23/24/25/26-এর তালিকা দেখুন)।

## Patch 28-এ নেই (2026-12-03)
- **Keystore alias-prefix — বাস্তবায়ন হয়নি** — (1) Bcore-এ Keystore হুক একটাও নেই; `java.security.KeyStore` ক্লাসগুলোর `setEntry`/`getEntry` Pine দিয়ে হুক করাই যায়নি। (2) Key generation পথ java KeyStore মেথড এড়িয়ে যায়: `KeyStore` অবজেক্ট KeyGenParameterSpec-এ alias বন্ধ হয়ে যায় (তৈরির সময় সেট, অপরিবর্তনীয়); alias `keystore2` ডেমন-টার্গেটের `java.util.Set` হিসাবে keystore2 SPI-র ভেতরে থাকে — হুকের কোনো এক জায়গায় alias রূপান্তর সম্ভব নয়। (3) `aliases()` enumeration করা হলে `u2:` prefix ফাঁস হয় — ক্লোন-চিহ্ন দৃশ্যমান হবে আর alias-তুলনা ভাঙবে। (4) attestation-এ ডিভাইস-শনাক্তকারী (keybox/TEE) তবুও সব ক্লোনে একই থাকে। উপসংহার: পরের প্যাচে Keystore SPI/UID-পর্যায়ে কোনো নিরাপদ হুক পয়েন্ট পাওয়া গেলে তবে করা যাবে — সেটা পরের প্যাচের গবেষণা।
- **MediaStore কার্সর ফিল্টার — বাস্তবায়ন হয়নি** — নিরাপদ পার্থক্য-নিয়ম নেই: ক্লোনের নিজের MediaStore ফাইলও আসল শেয়ার্ড স্টোরেজে থাকে; `OWNER_PACKAGE_NAME` আলাদা করে না (ক্লোনের ফাইলও একই প্যাকেজ-নামে থাকে); `_data`/`RELATIVE_PATH` অ্যাপের প্রজেকশনে নাও থাকতে পারে; `CursorWrapper` ফিল্টার `getCount()`/পেজিনেশন ভাঙবে। সেক্ষেত্রে MediaStore API-তে ফিল্টার না করে স্টোরেজ-স্তরের ফিল্টার লাগবে — পরের প্যাচে, Patch 32-এর আগে নয়।
- **DownloadManager রিডাইরেক্ট — বাস্তবায়ন হয়নি** — `DownloadManager.Request`-এর destination getter নেই (ডাউনলোড পথ জিজ্ঞাসা করা যায় না); ক্লোন প্রসেসে `mkdir` করলে ভার্চুয়াল sdcard-এ যায়, হোস্ট Download ফোল্ডারে নয়। DownloadManager ক্লাসে Pine হুক করে request intercept করা যাবে কিনা — পরের প্যাচে গবেষণা।
- **SAF পূর্ণ আইসোলেশন — অসম্ভব** — আউট-অফ-প্রসেস পিকার, UID-ভিত্তিক গ্রান্ট, স্টোরেজ-অ্যাকসেস ফ্রেমওয়ার্কে কোনো per-user হুক নেই। MediaStore/SAF পূর্ণ আইসোলেশন root ছাড়া অসম্ভব — এই প্যাচে মিটিগেশনও নেই (গবেষণা রিপোর্টের "genuinely impossible" তালিকা দেখুন)।
- **`ComponentResolver` null-*Info NPE ঝুঁকি — পরে** — তিনটি `newResult` মেথড প্যাকেজ ইনস্টল না থাকলে null activityInfo/serviceInfo/providerInfo-সহ non-null ResolveInfo ফেরত দেয় — NPE ঝুঁকি, হোস্ট লিক নয়। হোস্ট-লিক নয় বলে এই প্যাচে ছোঁয়া হয়নি; পরের প্যাচে।
- **`getAccountsFromCache` সব ইউজার জড়ো করে — পরে** — সব ইউজারের অ্যাকাউন্ট জড়ো করে, কিন্তু শুধু internal callers-ই ব্যবহার করে (ক্লোন-ফেসিং নয়); তাই এই প্যাচে ছোঁয়া হয়নি। পরের প্যাচে per-user-এ ভাগ করা যেতে পারে।
- **দূষিত লেগাসি accounts.conf — সুরক্ষা আছে, নিশ্চিত নয়** — মাইগ্রেশন ব্যর্থ হলে পুরনো ফাইল মুছে না, পরের স্টার্টে আবার চেষ্টা করে; কিন্তু দূষিত ফাইল বারবার parse ব্যর্থ হলে অ্যাকাউন্ট মাইগ্রেশন স্থায়ীভাবে আটকে যেতে পারে — ফোন-টেস্টে দেখা যাবে।
- **ফোন-টেস্টে যাচাই বাকি** — (1) Meto-র নিজের প্যাকেজে আসল version/signature (হোস্টে Meto থাকা অবস্থায়ও); (2) `getInstallSourceInfo` তিন ফিল্ডে vending/vending/null; (3) দুই ইউজারে আলাদা ও স্থির ইনস্টল-সময়; (4) দুই ইউজারে আলাদা অ্যাকাউন্ট (Identity এক্সপোর্ট + `accounts-<id>.conf` ফাইল); (5) ইউজার মুছে তার `accounts-<id>.conf` + `.bak` যায় কি না।
- **InstallSourceInfo কনস্ট্রাক্টর @hide** — কনস্ট্রাক্টর আর্গুমেন্ট-অর্ডার ওয়েব সোর্স থেকে যাচাই করা হয়নি (অর্ডার-অ্যাগনস্টিক কোড + getter যাচাই); Android 15/16-এ reflection ব্লক হলে fail-open পথে আসল PMS-এর উত্তর আসবে — ফোন-টেস্টে দেখা যাবে।
- **ডাউনগ্রেড সামঞ্জস্য (AOSP)** — AOSP কোডে `getInstallSourceInfo`/`getAccounts` লোড করা হয়নি; SDK 28 স্টাবে নেই, তাই reflection-এ বানানো হয়। কোনো AOSP-স্তরের ক্লাস নেই যা Patch 28-এ বদলানো হয়েছে।
- **Xposed মডিউল ইনস্টল-সময়** — Xposed মডিউল ইনস্টল-সময় ক্ষণস্থায়ী (Xposed মডিউল লোড হলে per-user ইনস্টল-সময় বদলায় না) — এটি Patch 30-এর স্কোপ (per-clone Xposed)।
- Build.* static ফিল্ড সরাসরি পড়া, Play Integrity, পাবলিক IP, MediaStore/SAF, xCam/C Lab, same-UID ছিদ্র, deny-by-default, সেন্সর, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21/22/23/24/25/26/27-এর তালিকা দেখুন)।

## Patch 29-এ নেই (2026-12-03)
- **JS ইনজেকশন — চারটি পথই শিপ-অযোগ্য (ধাপ ১-এ শুধু Client Hints করা হয়েছে)।** বিস্তারিত + seeded স্পুফ স্ক্রিপ্টের খসড়া: `~/workspace/clonelab-research/patch29-js-spoof-script-draft.md`।
  - (১) Pine দিয়ে `setWebViewClient` হুক + delegating wrapper — যান্ত্রিকভাবে সম্ভব (`Pine.CallFrame.args[0] = wrapper`), কিন্তু কোডবেসে Pine দিয়ে অ্যাপ-সাপ্লাইড কলব্যাক বদলানোর নজির একটিও নেই; wrapper-এ ~২৫টি `WebViewClient` মেথড override, `setWebViewClient(null)`, ডাবল-মোড়ানো, `getWebViewClient()`-এর identity-তুলনা — সব UNVERIFIED। ফোন-প্রমাণ ছাড়া শিপ নয়।
  - (২) `onPageStarted` + `evaluateJavascript` — ব্যবহার-অযোগ্য: শুধু মেইন ফ্রেমে ফায়ার হয় (iframe/fragment নয়), নেভিগেশন শুরুর মুহূর্তে ফায়ার হয় (তখন `window`/`document` নেই বলে স্ক্রিপ্ট নীরবে ড্রপ হয়), আর `evaluateJavascript` অ্যাসিঙ্ক — পেজ-স্ক্রিপ্টের আগে পৌঁছানোর গ্যারান্টি নেই।
  - (৩) Reflection দিয়ে `addDocumentStartJavaScript` — শিপ-অযোগ্য: Bcore `androidx.webkit` বান্ডল করে না, তাই `Class.forName("androidx.webkit.WebViewCompat")` ব্যর্থ হয় (`ClassNotFoundException`) যদি না গেস্ট অ্যাপ নিজে webkit বান্ডল করে (Meto করে কি না UNVERIFIED); ক্লাসলোডার ফাঁদ (Bcore হোস্ট loader-এ চলে, গেস্টের DexClassLoader আলাদা); গেস্টের webkit < 1.9 হলে মেথডই নেই; webkit ≥ 1.9 থাকলেও System WebView APK-র ভার্সনে `DOCUMENT_START_SCRIPT` ফিচার-গেট থাকে (ন্যূনতম WebView ভার্সন যাচাই হয়নি)।
  - (৪) `shouldInterceptRequest` HTML-rewrite — ব্ল্যাঙ্কেট হুক হিসেবে শিপ-অযোগ্য, ৮টি ভাঙন: কুকি (`Set-Cookie` প্রয়োগ হয় না, `areCookiesIncludedInShouldInterceptRequest` ফিচার-গেট ছাড়া সেশন মরে), HTTP auth হ্যান্ডশেক চলে না, 3xx রিডাইরেক্ট হাতে ফলো করতে হয়, POST বডি এক্সপোজ হয় না (ফর্ম/API POST পুনরায় পাঠানো যায় না), পুরো বডি বাফার করতে হয় (chunked/SSE/ভিডিও স্ট্রিম + Range ভাঙে), সাবরিসোর্স/iframe আলাদা করে শনাক্ত করতে হয়, Service Worker-নিয়ন্ত্রিত পেজে একইভাবে কাজ করে না, নিজে fetch করলে WebView-র নেটওয়ার্ক স্ট্যাকের বদলে অন্য স্ট্যাক চলে (সার্টিফিকেট পিনিং/ক্লায়েন্ট সার্ট/কুকি জার মেলে না)।
  - আনব্লকার ক্রমানুসারে: (১) Meto আদৌ WebView খোলে কি না যাচাই (Diagnostics #16-এ খোলেনি — না খুললে এই গ্রুপের কাজ বন্ধ রাখাই সঠিক); (২) `androidx.webkit:1.9.0+` Bcore-তে বান্ডল করে কম্পাইল-প্রমাণ (AGP 4.0.1 + compileSdk 28 + Kotlin 1.4.31); (৩) ফোনে `WebViewFeature.isFeatureSupported(DOCUMENT_START_SCRIPT)` যাচাই (iQOO Android 16 + vivo Android 15) + constructor হুকে `addDocumentStartJavaScript` কলের প্রমাণ; (৪) DEVICE_TABLE বাড়ানো (GPU vendor/renderer/caps, CPU cores, RAM, ফন্ট-সেট — নইলে WebGL/navigator দাবি `/proc/cpuinfo`/RAM-এর সঙ্গে মিলবে না); (৫) তারপর খসড়া স্ক্রিপ্ট + reduced UA একসঙ্গে।
  - খসড়া স্ক্রিপ্টে টেবিলে নেই এমন ১৩টি মান: `gpu_vendor`/`gpu_renderer`, `gpu_caps` (MAX_TEXTURE_SIZE ইত্যাদি), `cpu_cores`, `ram_gb`, `canvas_seed`/`audio_seed` (তবে ব্লকার নয় — `userId + model` থেকে MD5 দিয়ে derive করা যায়), `font_set`, `timezone` (VirtualUserSettings-এ ফিল্ডই নেই), `navigator.platform`-এর নির্ভুল মান (UNVERIFIED), `architecture`/`bitness`, `maxTouchPoints`, Screen ডিফল্ট (প্রোফাইল ফিল্ড আছে, টেবিলে ডিফল্ট নেই, `effective*` getter নেই), WebGL `VERSION` স্ট্রিং, Chrome মেজর (টেবিলে নেই — `effectiveUserAgent` MD5 থেকে derive করে)।
- **Reduced UA ("Android 10; K") — বদলানো হয়নি।** ভুয়া UA-তে এখনো আসল Android ভার্সন (13/14) আর মডেল থাকে। Reduced UA-তে বদলালে Meto UA থেকে মডেল পড়তে পারে কি না — ফোন-টেস্ট ছাড়া বদলানো হয়নি, কারণ Meto-র মডেল-পড়ার পথ যাচাই হয়নি।
- **Brand-তালিকার খোলা প্রশ্ন — প্রথম brand `"Android WebView"` হওয়া উচিত কি না যাচাই হয়নি।** Patch 29-এ `{"Chromium", …}, {"Google Chrome", …}, {"Not-A.Brand", …}` বসানো হয়েছে (webkit সোর্সের `convertUserAgentMetadataToMap` প্যাটার্ন অনুযায়ী); নির্ভুল বিষয়বস্তু শুধু ফোনের `getUserAgentMetadataMap()` round-trip পড়েই প্রমাণ হবে।
- **ডিপেন্ডেন্সি-পথ নেওয়া হয়নি — ইচ্ছা করে।** `androidx.webkit:webkit:1.9.0` সম্ভবত বিল্ড হতো (POM-এ compileSdk দাবি নেই; AAR-এর `minCompileSdk=34` AGP 7.0 থেকে কঠোরভাবে কার্যকর, AGP 4.0.1-এ `checkDebugAarMetadata` টাস্কটিই নেই), কিন্তু এটা যুক্তি, প্রমাণ নয় — একটাই ট্রায়াল GitHub Actions বিল্ডই চূড়ান্ত প্রমাণ হতো। Reflection-only পথে AAR-ঝুঁকি শূন্য বলে সেটাই নেওয়া হয়েছে।
- **ফোন-টেস্টে যাচাই বাকি** — (1) delegate-এর আসল ক্লাস-নাম (Slog লাইন — গবেষণা শুধু কোড-পাঠে বলে সম্ভবত `AwSettings`); (2) টেস্ট ফোনের System WebView-এ `USER_AGENT_METADATA` ফিচার আছে কি না; (3) সার্ভারে আসল `Sec-CH-UA-Model` / `Sec-CH-UA-Full-Version` কী যায় (fingerprinting পেজে); (4) brand-তালিকার round-trip মান; (5) Meto WebView না বানালে এই প্যাচ তার আচরণে কিছু বদলায় না — এটা ডিজাইন, বাগ নয়।
- Build.* static ফিল্ড সরাসরি পড়া, Play Integrity, পাবলিক IP, MediaStore/SAF, xCam/C Lab, same-UID ছিদ্র, deny-by-default, সেন্সর, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21/22/23/24/25/26/27/28-এর তালিকা দেখুন)।

## Patch 30-এ নেই (2026-12-03)
- **C Lab ফোর্ক APK — এই রাউন্ডে ডেলিভারি হয়নি।** কারণ: আপস্ট্রিম সোর্স যাচাই করা হয়েছে (hazbu/xCam, কমিট c0a8b1d, GPL-3.0, প্যাকেজ com.hazbu.xcam — সোর্স পড়ে যাচাইকৃত), কিন্তু ফোর্ক zip বানাতে আপস্ট্রিম সোর্স কপি করতে হয় — এই রাউন্ডে সেই কপি/প্যাকেজিং ধাপে execution-risk চেক বাধা দিয়েছে। ব্যবহারকারীর সম্মতি ছাড়া আপস্ট্রিম সোর্স কপি করে ফোর্ক zip বানানো হয়নি। যা দেওয়া হয়েছে: CloneLab-দিকের scope + UI + সেটিংস-পরিবহন, টেস্ট মডিউল, আর সম্পূর্ণ ফোর্ক রেসিপি (`c-lab-fork-recipe.md` — কোন ফাইল বদলাতে হবে, অ্যাডাপ্টারের নকশা, GPL চেকলিস্ট, টুলচেইন AGP 9.3.1 / compileSdk 37 / targetSdk 36)। ফোর্ক করতে হলে: রেসিপি অনুযায়ী xCam ক্লোন করে লেবেল "C Lab" করা, `CLabSettings` অ্যাডাপ্টার লেখা (SettingsProvider-query-র বদলে VirtualUserSettings পড়া + `getRemotePreferences("user_<id>")` ফলব্যাক), LICENSE + পরিবর্তন-চিহ্ন + UI অ্যাট্রিবিউশন রাখা, নিজের টুলচেইনে বিল্ড করা, তারপর XpActivity দিয়ে ইনস্টল করা। ফোর্ক ছাড়া "C Lab আছে" — এমন ভান করা হয়নি।
- **Slog টেস্ট-মডিউল প্রমাণ — ফোন-টেস্ট বাকি।** টেস্ট মডিউলের সোর্স + বিল্ড + ফোন-ধাপ দেওয়া হয়েছে, কিন্তু এখানে কম্পাইল হয়নি, ফোনেও চলেনি। `logcat -s CloneLabTest`-এ `PACKAGE-READY ... PROOF` লাইন না আসা পর্যন্ত per-clone scope ডিজাইন অপ্রমাণিত — লাইন না এলে C Lab ফোর্কের কোনো কাজ এগোনো উচিত নয়। scope-ফিল্টার, পুরনো পার্সেল মাইগ্রেশন, `setModuleScope`-এর materialise নিয়ম — সবই কোড-পাঠে যাচাই, ফোনে নয়।
- **xCam-এর সেটিংস-পরিবহন (ফোর্ক-দিক) — অপ্রমাণিত।** CloneLab-দিক লেখা হয়েছে (VirtualUserSettings ফিল্ড + হোস্ট-ডিরেক্টরিতে মিডিয়া কপি + remote prefs), কিন্তু ফোর্কের অ্যাডাপ্টার (`CLabSettings`) এখনো লেখা হয়নি — তাই ক্লোনের ক্যামেরায় C Lab কনটেন্ট আসে কি না, একদম অপ্রমাণিত। ফোর্ক ইনস্টল করে ক্লোনের ক্যামেরা খুলে তবেই প্রমাণ হবে (Diagnostics-এ `CLab.Module.loaded` লাইন আসবে — ওই লাইন ফোর্ক-দিকের, এই প্যাচে নেই)।
- **Phantom Mic — কোড কপি/ফোর্ক নিষিদ্ধ (রায়)।** GitHub API মেটাডেটায় `license: null` — কোনো LICENSE ফাইল নেই, অর্থাৎ ডিফল্টভাবে সর্বস্বত্ব সংরক্ষিত। Phantom Mic-এর কোড কপি, ফোর্ক বা পুনঃবিতরণ করা যাবে না যতক্ষণ না লেখক লাইসেন্স দেন বা অনুমতি দেন। ব্যবহারের পথ একটাই: ব্যবহারকারী নিজে আলাদা APK হিসেবে ইনস্টল করবে (USER_XPOSED-এ), CloneLab শুধু scope দেবে — C Lab-এর মিক সেকশনে "Phantom Mic (আলাদা মডিউল)" মোড হিসেবে নথিভুক্ত আছে। নিজস্ব AudioRecord-নেটিভ-হুক পুনরায় লেখা (ধারণা থেকে, কোড কপি না করে) এই প্যাচে নয় — পরের প্যাচের গবেষণা। আরও বাধা: নেটিভ `.so` BlackBox-এর GOT-হুক করা libc পরিবেশে কাজ করবে কি না UNVERIFIED; মডিউল classic API হলে `PineXposed.loadOpenedModule` পথে যাবে — ফোন-টেস্ট ছাড়া কিছু বলা যাবে না।
- **ক্যামেরা characteristics — এই প্যাচে নয় (Patch 32)।** C Lab ফ্রেমের বিষয়বস্তু বদলায়, ক্যামেরার পরিচয় নয় — `getCameraCharacteristics()` (lens facing, focal length, sensor size, supported sizes) এখনো আসল ফোনেরটাই দেখাবে। Diagnostics-এ ইচ্ছা করে এই ফাঁক দেখানো হয় (C Lab লাইনে "characteristics still real")। PRNU সিনথেসিস অসম্ভব (গবেষণা রিপোর্ট দেখুন)।
- **WebRTC ইনজেকশন — UNVERIFIED।** xCam কোন ক্লাসে WebRTC হুক করে, যাচাই হয়নি; Meto নিজের WebRTC স্ট্যাক ব্যবহার করলে হুক না-ও লাগতে পারে। ভিডিও-কল অ্যাপে পরীক্ষা ছাড়া দাবি করা যাবে না।
- **মিডিয়া কপি UI থ্রেডে — ব্যাকগ্রাউন্ড কপি হয়নি।** বড় ভিডিও ফাইল বাছলে পিকার/সেভে দেরি হতে পারে। পরের প্যাচে ব্যাকগ্রাউন্ড কপি + প্রগ্রেস দেখানো যেতে পারে।
- Build.* static ফিল্ড সরাসরি পড়া, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, সেন্সর, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21/22/23/24/25/26/27/28/29-এর তালিকা দেখুন)। নেটওয়ার্ক প্রক্সি Patch 31-এর কাজ — এই প্যাচে ছোঁয়া হয়নি।

## Patch 31-এ নেই (2026-12-03)
- **OkHttp-তে সরাসরি Pine হুক — করা হয়নি (যাচাই করা সিদ্ধান্ত)।** OkHttp app-dex (গেস্ট অ্যাপের ভেতরে বান্ডল) — Pine কোনো মেথড হুক করতে হলে `Method` অবজেক্ট লাগে, যার জন্য ক্লাস আগে লোড হতে হয়; Pine-এ ক্লাস-লোড হুক নেই, আর কোডবেসে app-dex ক্লাস হুক করার নজির একটিও নেই (সব হুক ফ্রেমওয়ার্ক ক্লাসে)। আন্দাজে হুক বসানো হয়নি। বদলে যা করা হয়েছে: per-process `ProxySelector` — OkHttp-র ডিফল্ট `proxySelector = ProxySelector.getDefault()`, তাই explicit `proxy()` না দেওয়া ক্লায়েন্ট এই সিলেক্টর দিয়েই রাউট হয়। আনব্লকার (পরের প্যাচের গবেষণা): `ClassLoader.loadClass` Pine-হুক করে okhttp3 ক্লাস লোডের মুহূর্ত ধরা — তত্ত্বে সম্ভব, কিন্তু loadClass প্রতি ক্লাস-লোডে ডাকা হয় (রিকারশন + পারফরম্যান্স ঝুঁকি), নজির নেই, ফোন-প্রমাণ ছাড়া শিপ নয়। একই কারণে `OkHttpClient.Builder.proxyAuthenticator` হুকও হয়নি।
- **OkHttp HTTP-প্রক্সি auth — কভার হয়নি।** OkHttp-র ডিফল্ট `proxyAuthenticator = Authenticator.NONE` (javadoc: "If unset, no authentication will be attempted") — `java.net.Authenticator.setDefault()` OkHttp-র HTTP-প্রক্সি 407-এ ডাকা হয় না। তাই ইউজার/পাসওয়ার্ড-ওয়ালা HTTP প্রক্সিতে OkHttp-ভিত্তিক অ্যাপ 407 পাবে; HttpURLConnection-ভিত্তিক অ্যাপ পাবে না (সেটা Authenticator দেখে)। SOCKS auth OkHttp JDK-কে দেয় বলে SOCKS-এ Authenticator কাজ করে — ওই পথ কভার আছে। সমাধান একটাই: উপরের OkHttp Pine-হুক (আনব্লকার একই)।
- **WebView প্রক্সি auth — কভার হয়নি।** `setProxyOverride`-এ ক্রেডেনশিয়ালের প্যারামিটার নেই; WebView-এ প্রক্সি 407-এর উত্তর যায় গেস্ট অ্যাপের নিজের `WebViewClient.onReceivedHttpAuthRequest` দিয়ে — সেটা ইনজেক্ট করা যায় না (Patch 29-এর WebViewClient-wrapper বিশ্লেষণ: নজির নেই, UNVERIFIED)। তাই WebView + auth-প্রক্সি 407 দেবে; WebView-এ auth-ছাড়া প্রক্সি চলে।
- **Cronet — হুক পয়েন্ট নেই, করা হয়নি।** `CronetEngine.Builder.setProxyOptions(ProxyOptions)` পাবলিক API হিসেবে আছে (বর্তমান Chromium — পুরনো ইমপ্লিমেন্টেশনে `UnsupportedOperationException`), কিন্তু (১) Cronet ক্লাস app-dex (বান্ডল করা AAR বা Play Services প্রোভাইডার) — OkHttp-র মতোই ক্লাস-লোড সমস্যা, Pine-হুকের পরিচ্ছন্ন পয়েন্ট নেই; (২) Cronet সিস্টেম-প্রক্সি কনফিগ নিজে পড়ে, JVM প্রপার্টি/`ProxySelector` দেখে না — তাই এই প্যাচের সিলেক্টর Cronet-কে ছোঁয় না; (৩) `ProxyOptions`-এ auth API নেই (CONNECT auth-এর জন্য `Proxy.HttpConnectCallback` আছে, কিন্তু সেটাও একই app-dex হুক-সমস্যায় আটকে)। আনব্লকার: OkHttp-র মতোই ক্লাস-লোড হুকের গবেষণা + ফোন-প্রমাণ। Meto Cronet ব্যবহার করে কি না UNVERIFIED।
- **VpnService + tun2socks — ASSESS ONLY, বানানো হয়নি (ইচ্ছা করে)।** রায় (গবেষণা রিপোর্ট গ্রুপ ৭ থেকে, এই প্যাচে পুনরায় নিশ্চিত): এক সময়ে একটাই VpnService চালানো যায় (যাচাইকৃত সীমা); সব ক্লোন এক UID শেয়ার করে বলে TUN লেয়ারে কোন প্যাকেট কোন ক্লোনের তা বোঝা যায় না; per-UID iptables অসম্ভব (এক UID + রুট লাগে); সোর্স-পোর্ট দিয়ে ক্লোন ট্যাগ করার ধারণা UNVERIFIED; ভার্চুয়াল IP রেঞ্জ দিয়ে ভাগ করার পদ্ধতি UNVERIFIED। per-clone ভাগের প্রমাণ ছাড়া VPN কোড লেখা হয়নি — এই প্যাচে VPN কোড এক লাইনও নেই। পরের ধাপ গবেষণা-প্রমাণ, বিল্ড নয়।
- **TLS JA4 / TCP JA4T / HTTP/2 JA4H — ছোঁয়া হয়নি (ইচ্ছা করে)।** পূর্ণ ClientHello বদলানো অ্যাপ প্রসেস থেকে অসম্ভব (গবেষণা গ্রুপ ৭), আর দরকারও নেই: একই OkHttp ভার্সন = একই JA4 — সব ক্লোনে একই JA4 থাকা স্বাভাবিক (আসল ফোনেও একই অ্যাপের সব ইনস্টল একই JA4 দেয়)। ConnectionSpec দিয়ে cipher subset বদলালে JA4 বদলে অসঙ্গতি তৈরি হবে — তাই করা হয়নি। পাবলিক IP-ও প্রক্সি/VPN ছাড়া বদলানো যায় না — প্রক্সি না থাকলে IP আসলটাই থাকে, কোনো ভান নেই।
- **নেটিভ সকেট (CURL/OpenSSL ডিরেক্ট connect) — কভার হয়নি।** প্রক্সি সমর্থন নেই — `connect()` নেটিভ হুক করে SOCKS করতে হয় (গবেষণা: কঠিন, UNVERIFIED)। এই প্যাচে নেটিভ হুক নেই।
- **গেস্ট অ্যাপ নিজের Authenticator বসালে প্রক্সি auth ভাঙবে — জানা সীমা।** `Authenticator.setDefault` JVM-সিঙ্গলটন: গেস্ট অ্যাপ নিজে একটা বসালে আমাদেরটা সরে যায়, আর প্রক্সি auth বন্ধ হয়ে যায়। একই কথা `ProxySelector.setDefault`-এর ক্ষেত্রেও — গেস্ট অ্যাপ নিজে সিলেক্টর বসালে আমাদের রাউটিং সরে যায়। এটা JVM ডিজাইন, হুক দিয়ে ঠেকানো যায় না।
- **WebView রুলের `{schemeFilter, url}` ক্রম — ফোন-প্রমাণ হয়নি।** ক্রমটি webkit-এর `ProxyControllerImpl` কোড-পাঠ থেকে নেওয়া (Patch 29-এর delegate-নামের মতোই); boundary-তে রুল ফেরত-পড়ার getter নেই বলে কোড-পাঠ ছাড়া যাচাইয়ের উপায় নেই — ফোনে WebView-র egress IP-ই একমাত্র প্রমাণ। ক্রম উল্টো হলে override নীরবে ভুল রাউট করবে বা ব্যর্থ হবে — ফোন-টেস্টে ধরা পড়বে (CHANGES_BN.md-এর টেস্ট তালিকা ৫)।
- **ফোন-টেস্টে যাচাই বাকি** — (1) প্রক্সি-সেট ক্লোনে প্রক্সির egress IP বনাম no-proxy ইউজারে আসল IP (per-clone রাউটিং-এর মূল প্রমাণ); (2) HttpURLConnection https + auth-প্রক্সি (407 ছাড়া + `Proxy.Auth` লাইন); (3) OkHttp https + auth-প্রক্সি (জানা সীমা অনুযায়ী 407 আসার কথা); (4) SOCKS5 + auth; (5) WebView egress IP + `WebView.ProxyOverride` লাইন + `PROXY_OVERRIDE` ফিচার টেস্ট ফোনে আছে কি না; (6) রিসাইকেল প্রসেসে আগের ইউজারের প্রক্সি/override লেগে থাকে কি না; (7) `jdk.http.auth.tunneling.disabledSchemes` Android-এ মানে কি না।
- Build.* static ফিল্ড সরাসরি পড়া, Play Integrity, পাবলিক IP (প্রক্সি ছাড়া), MediaStore/SAF, same-UID ছিদ্র, deny-by-default, সেন্সর, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21/22/23/24/25/26/27/28/29/30-এর তালিকা দেখুন)।

## Patch 32-এ নেই (2026-12-03)
- **PRNU সিনথেসিস — অসম্ভব (গবেষণা গ্রুপ ১০)।** ফটো-রেসপন্স non-uniformity সেন্সরের পিক্সেল-স্তরের নয়েজ-প্যাটার্ন; ভুয়া PRNU বানানোর (fingerprint-copy attack, Goljan et al.) গবেষণা-স্তরের কাজ আছে, কিন্তু Android-এ ইন-প্রসেস বাস্তবায়ন নেই, `prnucf` টুলকিটের রেপো-লিংকও UNVERIFIED। এই প্যাচে PRNU কোড এক লাইনও নেই। সবচেয়ে কাছের মিটিগেশন (আগের মতোই): হোস্টের তোলা ফাইল ক্লোনে ইনজেক্ট না করা — ইনজেক্ট করা ফাইলে তার নিজের PRNU থাকে, হোস্টের নয়।
- **মাইক frequency-response সিনথেসিস — অসম্ভব (গবেষণা গ্রুপ ১০)।** Stanford গবেষণায় ৫০টি একই মডেলের ফোনে ৯৮% শনাক্তকরণ — কিন্তু response-কার্ভ বানানোর কোনো ওপেন-সোর্স Android বাস্তবায়ন নেই। তাই `MicrophoneInfo.getFrequencyResponse()` / `getSensitivity()` / `getMaxSpl()` / `getMinSpl()` / `getPosition()` / `getOrientation()` / `getDirectionality()` হুক করা হয়নি — আসল মানই ফেরত যায়। ভুয়া কার্ভ বানিয়ে বসানো হতো বানানো পরিমাপ, ফেক নয়। Phantom Mic (আলাদা মডিউল) অডিও **কনটেন্ট** বদলায়, মাইকের হার্ডওয়্যার-রেসপন্স বদলায় না।
- **বিহেভিয়ারাল স্ট্রিম per-user ফেক — প্রমাণিত পদ্ধতি নেই (গবেষণা গ্রুপ ১০)।** ব্যবহারকারী আসল স্ক্রিনেই টাচ করে — টাচ/সোয়াইপ/কিবোর্ড/সেন্সর স্ট্রিম আসল ব্যবহারকারীর, আসল হার্ডওয়্যারের। `MotionEvent` Pine দিয়ে রি-রাইট করা যায় কি না UNVERIFIED (ফ্রেমওয়ার্ক `dispatchTouchEvent`-এর আগেই MotionEvent বানায়); শুধু টাচ বদলালে IMU-র সঙ্গে coupling ভাঙে। ActReal ২০২৬ (GAN/diffusion সিনথেসিস) গবেষণা-পেপার মাত্র, প্রস্তুত কোড নেই। এই প্যাচে behavioural কোড এক লাইনও নেই।
- **SCALER_STREAM_CONFIGURATION_MAP — ফেক করা যায়নি (কনস্ট্রাক্টর নেই)।** `CameraCharacteristics`-এর মতো `StreamConfigurationMap`-এরও public কনস্ট্রাক্টর নেই; তার ডেটা নেটিভ ক্যামেরা সার্ভিস থেকে আসে। তাই `get(SCALER_STREAM_CONFIGURATION_MAP)` আসলটাই ফেরত দেয় — আউটপুট-সাইজের তালিকায় আসল সেন্সরের রেজল্যুশন দেখা যাবে, যদিও `SENSOR_INFO_PIXEL_ARRAY_SIZE` ফেক করা হয়েছে। এটা জানা অমিল: কোনো অ্যাপ দুটো মিলিয়ে দেখলে ধরতে পারে। আনব্লকার নেই (public API-তে বানানোর পথ নেই) — শুধু `getOutputSizes()`-এর ফল পাল্টানোর জন্য `StreamConfigurationMap` ক্লাসের মেথড হুক করা যেত, কিন্তু সেটা প্রতিটি আউটপুট-ফরম্যাটে আলাদা ম্যাপ বানাতে হয়, আর ভুল ম্যাপে ক্যামেরা-সেশন খোলা ভাঙবে — ফোন-প্রমাণ ছাড়া শিপ নয়। `getRecommendedStreamConfigurationMap()`-ও একই কারণে ছোঁয়া হয়নি।
- **SENSOR_ORIENTATION — ফেক করা হয়নি (প্রকাশিত per-model মান নেই)।** এটা মাউন্ট-জ্যামিতি (সেন্সর কীভাবে বসানো), স্পেস-শিটে ছাপা হয় না; বেশিরভাগ ফোনে রিয়ার 90° / ফ্রন্ট 270° হলেও, আন্দাজে বসানো হতো ভুল দাবি। আসল মানই থাকে।
- **Ultrawide / telephoto / macro ক্যামেরার characteristics — ফেক করা হয়নি।** টেবিলে শুধু মূল রিয়ার + ফ্রন্ট; id "2" বা তার পরের ক্যামেরা (ultrawide/telephoto) `getCameraCharacteristics()`-এ আসল মান পায়। Camera1-এও একই (open(2+) ম্যাপে নেই → pass-through)। ভিডিও-কল/ক্যামেরা-ইনফো অ্যাপ সাধারণত মূল ক্যামেরাই খোলে, কিন্তু কোনো অ্যাপ সব id enumerate করলে আসল ফোনের অতিরিক্ত লেন্স দেখবে।
- **Camera1 ফোকাস/এক্সপোজার মোড-লিস্ট — ফেক করা হয়নি।** `getSupportedFocusModes()` / `getSupportedFlashModes()`-এর মধ্যে flash-টুকুই করা হয়েছে; ফোকাস-মোডের তালিকা (auto/macro/continuous-…/infinity) per-model প্রকাশিত নয়, আন্দাজে বসানো হয়নি। `getExposureCompensation()`-জাতীয় সেটিং-রিডও ছোঁয়া হয়নি (সেটিং, পরিচয় নয়)।
- **AudioRecord / MediaRecorder sample-rate ক্ষমতা — ফেক করা হয়নি।** কোনো capability-query API নেই: `AudioRecord.getMinBufferSize()` অ্যালোকেশনের ইনপুট (ভুল মান দিলে অডিও গ্লিচ হবে), আর MediaRecorder-এ ক্ষমতা জানার API-ই নেই। `PROPERTY_OUTPUT_FRAMES_PER_BUFFER` ডিভাইস-ভেদে বদলায় (192/256/…) আর per-model প্রকাশিত নয় বলে ফেক করা হয়নি — শুধু `PROPERTY_OUTPUT_SAMPLE_RATE` ("48000", জেনেরিক) করা হয়েছে। `MicrophoneInfo.getId()` / `getGroup()` / `getIndexInTheGroup()` ছোট per-boot ইনডেক্স — স্থিতিশীল cross-install শনাক্তকারী নয় বলে আসলই থাকে।
- **GPS: প্রোফাইলে লোকেশন না থাকলে আসল GPS-ই থাকে (ইচ্ছা করে)।** দেশ নেই + স্টোর করা পয়েন্ট নেই → seed কিছু করে না; ভুয়া লোকেশন বানিয়ে বসানো হয়নি। ম্যাপে বাছা কাস্টম পয়েন্টের দেশ অফলাইনে জানা যায় না — Diagnostics-এ CUSTOM লেখা হয়, MISMATCH নয় (ভুলভাবে MISMATCH লেখা হতো মিথ্যা অ্যালার্ম)। GPS-গতি (velocity) / ভ্রমণ-ইতিহাসের সঙ্গতি (এক শহর থেকে আরেক শহরে হঠাৎ লাফ) কোড দিয়ে সমাধান হয় না — অপারেশনাল নিয়ম (গবেষণা গ্রুপ ৭)।
- **ফোন-টেস্টে যাচাই বাকি** — (1) ক্যামেরা-ইনফো অ্যাপে প্রোফাইল মডেলের ক্যামেরা (রিয়ার + ফ্রন্ট); (2) Hook audit-এ `Pine.CameraCharacteristics.get` PROFILE লাইন; (3) ভিডিও-কলে ক্যামেরা না ভাঙা; (4) আগে ইনস্টল করা ক্লোনে প্রোফাইল দেশের কোঅর্ডিনেট + Diagnostics MATCH; (5) দেশ বদলে লোকেশন বদল; (6) per-app OFF টিকে থাকা; (7) কাস্টম ম্যাপ-পয়েন্টে CUSTOM; (8) মাইক description + `Pine.MicrophoneInfo.getDescription` PROFILE; (9) টেবিলের বাইরের মডেল-override-এ pass-through (REAL)।
- Build.* static ফিল্ড সরাসরি পড়া, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, সেন্সর, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21/22/23/24/25/26/27/28/29/30/31-এর তালিকা দেখুন)।

## Patch 33-এ নেই (2026-12-03)
- **পাবলিক IP — Persona চেকে REAL হিসেবেই থাকবে।** কোনো হুক egress IP বদলায় না; Diagnostics ফোনের ভেতর থেকে সার্ভার-দেখা IP জানতে পারে না। ফোন-টেস্ট: প্রক্সি-সেট ক্লোনে প্রক্সির egress IP, প্রক্সি ছাড়া আসল IP (Patch 31-এর ৭-ধাপের টেস্ট)।
- **Firebase Installation ID — REAL হিসেবেই থাকবে।** কোনো হুক নেই; Diagnostics থেকে মাপার পথ নেই (হোস্টের Firebase ID পড়লেও সেটা ক্লোনের মান প্রমাণ করে না)। সব ইউজারে একই হোস্ট মান — দাবিটি ফোন-টেস্ট ছাড়া যাচাই হয় না (যে অ্যাপ ID দেখায়, তাতে দুই ক্লোনে একই ID)।
- **GAID — REAL হিসেবেই থাকবে।** Firebase ID-এর মতোই — হুক নেই, Diagnostics থেকে মাপা যায় না।
- **WebView প্রক্সি rule order — UNVERIFIED হিসেবেই থাকবে।** `{schemeFilter, url}` pair-এর order webkit কোড-পাঠ থেকে জানা; boundary-তে কোনো read-back getter নেই (Patch 31-এর ফাঁক)। শুধু ফোন egress-IP টেস্টে প্রমাণ হয়।
- **Client Hints-এর আসল WebView-এ প্রয়োগ — UNVERIFIED হিসেবেই থাকবে।** Metadata মান derivation-এ MATCH, কিন্তু আসল WebView সেগুলো বহন করে কি না — শুধু Hook audit-এর `WebView.UserAgentMetadata` PROFILE লাইনে প্রমাণ হয়।
- **/proc + /sys redirect ইনস্টল — UNVERIFIED হিসেবেই থাকবে।** ফেক content যা লেখা হয় তা জানা যায়, কিন্তু ক্লোন-প্রসেসে redirect বসেছে কি না — শুধু Hook audit-এর `IOCore.addRedirect(...)` PROFILE লাইনে প্রমাণ হয়। Persona চেকের Model/Serial লাইনে "(same getter; redirect install UNVERIFIED)" লেখা আছে বলেই।
- **Installer (`com.android.vending`) — UNVERIFIED হিসেবেই থাকবে।** Diagnostics থেকে clean read-back পথ নেই; হুকটি ক্লোন-প্রসেসের PMS proxy-তে কনস্ট্যান্ট। হোস্ট PMS থেকে ডাকলে আসল installer আসবে, ফেক নয় — তাই Persona চেকে শুধু assert-only লাইন।
- **DHCP gateway/netmask/dns1/dns2/serverAddress/lease — UNVERIFIED।** IP মানটি যাচাই হয়, বাকিগুলোর Diagnostics read-back নেই (`DhcpInfo` অবজেক্ট শুধু ক্লোন-প্রসেসের proxy-র ভেতরে তৈরি হয়; `gatewayOf` private static)। প্রমাণ শুধু Hook audit-এর `getDhcpInfo` লাইন।
- **Camera `SCALER_STREAM_CONFIGURATION_MAP` / `SENSOR_ORIENTATION` / ultrawide/telephoto — REAL লাইন হিসেবে দেখানো হয়, কখনো MATCH নয়।** ফেক করা হয়নি (Patch 32 NOT_DONE — কনস্ট্রাক্টর নেই / প্রকাশিত per-model মান নেই / টেবিলে নেই)।
- **`/proc/version` kernel token — REAL-by-design।** ইচ্ছা করে আসল রাখা হয় (একই মডেল/বিল্ডের সব ফোনে এক; নেটিভ কোড feature-check করে)। Persona চেকে MISMATCH নয়, লাইনে লেখা আছে।
- **মাইক characteristics (frequency-response / sensitivity / SPL / position / orientation) — Persona চেকের scope-এর বাইরে।** ফেক করা হয়নি (Patch 32 NOT_DONE — সিনথেসিস অসম্ভব); আলাদা REAL লাইন যোগ করা হয়নি — এখানেই থাকবে।
- **নেটিভ `__system_property_get` / ioctl পঠন — ইনস্টল-প্রমাণ শুধু রানটাইমে।** একই `fakeSystemProperty` resolver ডাকে, কিন্তু নেটিভ হুক ইনস্টল হয়েছে কি না শুধু রানটাইমে প্রমাণ হয়।
- **Sub id দ্বিতীয় SIM / `isActiveSubId` classifier — এই চেকে নেই।** Patch 21/22-এর পুরনো বাকি আইটেম; Persona চেক শুধু প্রথম sub id + slot/state মেলায়।
- **Cross-user Firebase/GAID/পাবলিক-IP আলাদা কি না — যাচাই হয় না।** Diagnostics থেকে মাপা যায় না বলে cross-user ব্লকেও আসবে না — শুধু android_id / IP / MAC / Widevine ID cross-user যাচাই হয়।
- **Persona চেকে ধরা পড়া আসল হুক-বাগ থাকলে সেটা এই প্যাচে ঠিক করা হয়নি (ইচ্ছা করে)।** এই প্যাচ শুধু পড়ে আর রিপোর্ট করে — চেকটি কোনো MISMATCH দেখালে সেটা হুক-ফিক্সের নতুন প্যাচের কাজ, এখানে শুধু চ্যানেল-নাম + দুই মান NOT_DONE-তে লিখতে হবে।
- **ফোন-টেস্টে যাচাই বাকি** — (1) Persona check ট্যাবে প্রতি ইউজারের ব্লক + `N/N MATCH` সামারি; (2) দুই ইউজারে android_id / IP / MAC / Widevine ID আলাদা (cross-user ব্লক); (3) দেশ বদলে (ES → IT) Country MATCH, timezone বদলে MISMATCH; (4) হাতে-লেখা model override-এ Camera REAL, টেবিল-মডেলে camera আন্তঃসঙ্গতি MATCH; (5) Export .txt-এ `=== PERSONA CHECK ===` সেকশন + Clear-এ readonly toast (App log মোছে না); (6) Hook audit-এ `Pine.CameraCharacteristics.get` + `MediaDrm.getPropertyString(systemId)` PROFILE লাইন — persona-র দাবির সঙ্গে মেলে কি না।
- Build.* static ফিল্ড সরাসরি পড়া, Play Integrity, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, সেন্সর — আগের মতোই বাকি (Patch 21/22/23/24/25/26/27/28/29/30/31/32-এর তালিকা দেখুন)।

## Patch 34-এ নেই (2026-12-03)
- **Android 15/16-এ `Field.set` সত্যিই কাজ করে কি না — UNVERIFIED (ফোন-টেস্ট বাকি)।** গবেষণায় Spoofgalaxy-কোডের 15/16 টেস্ট পাওয়া যায়নি; ART 15/16 static-final লেখা আটকাতে পারে। Hook audit-এ `Build.<FIELD>` PROFILE লাইনই প্রমাণ — REAL এলে JNI ফলব্যাকও চেষ্টা করা হয়েছে (সেটাও 15/16-এ অপ্রমাণিত)। কোনো ফিল্ড দুই পথেই REAL হলে সেটা এই প্যাচে আর ঠিক করা হয়নি — পরের প্যাচের কাজ (নেটিভ property-area COW / Zygisk-ধরনের পথ গবেষণা-প্রমাণ ছাড়া নয়)।
- **BOARD / HARDWARE / USER / HOST-এর per-model মান আসল ডিভাইস থেকে যাচাই হয়নি।** চিপ নম্বর (S5E8835/GS201/SM6225/SM8550/SM7325) আর প্ল্যাটফর্ম codename (exynos1380/gs201/bengal/kalama/lahaina) পাবলিক স্পেক থেকে; USER/HOST ("dpi"/"21DJF", "android-build"/"abfarm-01", "builder"/"miui-ota-bd01" ইত্যাদি) build-server প্যাটার্নের constant। ছয় মডেলের প্রতিটির আসল ডিভাইসে `getprop ro.product.board` / `ro.hardware` / `Build.USER` / `Build.HOST` পড়ে মেলানো বাকি — ভুল মান নিজেই fingerprint-tell। বিশেষ করে Redmi Note 12-এর BOARD "bengal" (SD 680/685 ফ্যামিলি) আর Samsung USER/HOST নিশ্চিত নয়।
- **SDK_INT-এর cache-ঝুঁকি — সমাধান হয়নি।** `Build.VERSION.SDK_INT` লেখা হলেও ফ্রেমওয়ার্ক/অ্যাপ কোড আগেই পড়ে branch নিয়ে থাকলে (বা AOT-এ ধরা থাকলে) লেখা কাজ করে না। এটা ডিজাইন-সীমা, ফোন-টেস্টে (SDK-ভেদে আচরণ বদলায় এমন অ্যাপে) ধরা পড়বে।
- **Build.VERSION.SECURITY_PATCH — লেখা হয়নি।** Per-model security-patch তারিখের টেবিল নেই (টেবিলের build number থেকে আন্দাজ করা হয়নি); আসল patch তারিখই থাকে — মডেল/build-এর সঙ্গে অমিল হতে পারে। পরের প্যাচে per-model patch-তারিখ টেবিল যোগ করা যেতে পারে।
- **Build.SUPPORTED_ABIS / SUPPORTED_32_BIT_ABIS / SUPPORTED_64_BIT_ABIS / CPU_ABI / CPU_ABI2 — লেখা হয়নি।** এগুলো আসল ফোনের ABI (64-bit-only বিল্ড); টেবিলের ৬ মডেল সব 64-bit হলেও per-model ABI তালিকা যাচাই করে বসানো হয়নি। 32-bit অ্যাপের সমস্যা (Patch 21-এর নোট) এতে বদলায় না।
- **Build.SERIAL — ইচ্ছা করে লেখা হয়নি।** Android 10+ -এ `READ_PRIVILEGED_PHONE_STATE` ছাড়া serial পড়া যায় না; serial আগেই `getSerialForPackage`/effectiveSerial + /sys ফাইলে কভার। `Build.getSerial()`-ও ছোঁয়া হয়নি।
- **JNI `SetStatic*Field` ফলব্যাক — বানানো হয়েছে (এই প্যাচেই, "pending" নয়)।** `NativeCore.setBuildField` / `setBuildIntField` (Java decl, `NativeCore.java:64,71`) + `BoxCore.cpp`-এ `setBuildFieldImpl` (JNI `SetStaticObjectField` / `SetStaticIntField`, যা Java-র final-চেক বাইপাস করে) + `gMethods[]`-এ ২টা এন্ট্রি; নতুন নেটিভ ফাইল নেই, CMake/Gradle বদল নেই। শুধু reflection ব্যর্থ হওয়া ফিল্ডে ডাকা হয় (`BuildFields.writeField()`); যেকোনো JNI ব্যর্থতা (class/field নেই, exception, null আর্গুমেন্ট) false ফেরে → ওই ফিল্ড REAL। সীমা: Android 15/16-এ JNI ফলব্যাকও অপ্রমাণিত (reflection-এর মতোই — ফোন-প্রমাণ ছাড়া গ্যারান্টি নয়); Android 12-এর নিচে SOC_MODEL/SOC_MANUFACTURER ফিল্ডই নেই (`GetStaticFieldID` ব্যর্থ → false → REAL, ভুল নয়); JNI ফলব্যাক শুধু এই প্রসেসের Java ফিল্ড লেখে — নেটিভ `ro.*` পাঠক / system_server / আগের cache-এ কিছু বদলায় না (পরের বুলেট)।
- **final-modifier ছোঁয়া হয়নি (ইচ্ছা করে)।** `BuildFields` ART-র `Field.set`-এর ওপর ভরসা করে (accessible হলে লেখা মানে) — `Field` অবজেক্টের `modifiers` বদলানো হয়নি। Android 15/16-এ ART লেখা না মানলে JNI ফলব্যাক দ্বিতীয় সুযোগ — সেটাও অপ্রমাণিত (উপরের বুলেট)।
- **Build.* পড়ে এমন নেটিভ কোড — ছোঁয়া হয়নি।** নেটিভ লাইব্রেরি `__system_property_get` দিয়ে ro.* পড়ে (Patch 26-এর নেটিভ হুকের কাজ) বা JNI `GetStaticObjectField` দিয়ে Build ফিল্ড পড়ে — দ্বিতীয় পথে এই প্যাচের লেখা কাজ করে (একই প্রসেসের একই ফিল্ড), কিন্তু নেটিভে cache করা মান বদলায় না।
- **system_server / `apply()`-র আগে পড়ে cache করা মান — Java ফিল্ড-লেখায় সারা যায় না।** `apply()` শুধু এই ক্লোন প্রসেসের Java `Build` কপি বদলায় (per-process copy-on-write) — system_server-এর `Build` পড়া, আর `apply()`-র আগে `Build.*` পড়ে branch/cache করে রাখা ফ্রেমওয়ার্ক/অ্যাপ কোড (`handleBindApplication`-এ `onBeforeCreateApplication`-এর আগের ধাপগুলো, বা `makeApplication`-এর আগেই `Build.MODEL` কপি করে রাখা static initialiser) আসল মানই দেখতে থাকবে। কল সাইট (`onBeforeCreateApplication`-এর ঠিক পরে, `makeApplication`-এর আগে) এই জানালা ছোট করে, শূন্য করে না। একই প্রসেসের JNI `GetStaticObjectField` পড়া অবশ্য লেখা মানই দেখে (একই ফিল্ড — উপরের নেটিভ বুলেট দেখুন)। Persona-র MATCH লাইনে এই সীমা এক লাইনে লেখা আছে।
- **অজানা মডেলে BOARD / SoC / USER / HOST লেখা হয় না (REAL, ইচ্ছা করে)।** হাতে-লেখা মডেল `BUILD_TABLE`-এর বাইরে হলে ওই ৬ ফিল্ডের মান বানানো হয়নি — অজানা মডেলে আন্দাজে board/চিপ বসানো, আসল মান রাখার চেয়ে খারাপ। RELEASE/INCREMENTAL তখনো fingerprint থেকে parse হয় (ফিঙ্গারপ্রিন্টের সঙ্গে সঙ্গত থাকে); SDK_INT ভার্সন অচেনা হলে REAL থাকে (লেভেল আন্দাজ করা হয়নি)। Persona চেকে এগুলো NO SOURCE INFO লাইন হিসেবে আসে — MATCH নয়, ব্যর্থ লেখাও নয়।
- **Diagnostics হোস্ট প্রসেসে NOT APPLIED (ডিজাইন, বাগ নয়)।** Identity-র "Build fields:" লাইন আর Persona-র Build.\* ব্লক হোস্টে NOT APPLIED দেখায় — apply() শুধু ক্লোন প্রসেসে চলে। PROFILE/REAL-এর প্রমাণ শুধু ক্লোন-সাইডে (Hook audit `Build.*` লাইন, ক্লোনের ভেতরের অ্যাপে সরাসরি পড়া)।
- **ডিভাইস টেবিলে ৬টা ডিভাইস (আগের মতোই)।** userId ৬ ব্যবধানে দুই ইউজার একই মডেল আর একই BOARD/SoC পায়; fingerprint/serial তখনো আলাদা (userId-derived)। বৈচিত্র্য বাড়াতে টেবিলে সারি যোগ করতে হবে (এই প্যাচে করা হয়নি)।
- **ফোন-টেস্টে যাচাই বাকি** — (1) Hook audit-এ ২০টা `Build.<FIELD>` লাইন, PROFILE বনাম REAL গণনা; (2) Diagnostics Identity-র সঙ্গে Build মানের মিল; (3) টেবিলের বাইরের মডেলে BOARD/SOC/HOST REAL + ক্র্যাশ না হওয়া; (4) রিসাইকেল প্রসেসে নতুন ইউজারের মান; (5) ছয় মডেলের আসল ডিভাইসে BOARD/HARDWARE/USER/HOST যাচাই।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21/22/23/24/25/26/27/28/29/30/31/32/33-এর তালিকা দেখুন)।

## Patch 35-এ নেই (2026-12-03)
- **DEVICE_TABLE-এর দুই পরিচয়-সংশোধন — করা হয়নি (ইচ্ছা করে, flagged follow-up)।** গবেষণা (`clonelab-patch35-sensor-research.md`) প্রমাণসহ দেখিয়েছে: (১) V2310 = vivo Y17s (NOT V29; V29 = PD2283) — Y17s আসলে Android 13 / Funtouch OS 13-এ লঞ্চ হয়েছে, অথচ DEVICE_TABLE-এর ৫ নম্বর সারিতে Android "14" ও build ID `V2310_13.1.8.1` লেখা; Y17s-এ আসল gyroscope নেই (virtual gyroscope — SENSOR_TABLE-এ ঠিক করা হয়েছে)। (২) CPH2487 = OnePlus 11R 5G (NOT OPPO Reno8; Reno8 5G = CPH2359) — আসল OnePlus 11R-এর Build.BRAND "OnePlus", অথচ টেবিলের ৬ নম্বর সারিতে brand "OPPO" লেখা; build ID `CPH2487_13.1.0.581` ও fingerprint-ও সম্ভবত Reno8 ধরে লেখা (OnePlus 11R = OxygenOS 13, Snapdragon 8+ Gen 1 হিসেবে যাচাই প্রয়োজন)। Patch 35-এ DEVICE_TABLE ছোঁয়া হয়নি — user 5-এর মাঝপথে Build.BRAND বদলে দেওয়া আলাদা সিদ্ধান্ত (চলমান ক্লোনে brand বদলে গেলে server-side-এ অসঙ্গতি দেখা যেতে পারে), আর build/fingerprint না যাচাই করে শুধরানো হতো দ্বিতীয় ভুল। SENSOR_TABLE-এর সারিগুলো ইতিমধ্যে সঠিক পরিচয় (Y17s / 11R) ধরে লেখা। পরের ধাপ: ছয় মডেলের আসল ডিভাইসে (বা নির্ভরযোগ্য সোর্সে) Android ভার্সন / build ID / fingerprint / brand যাচাই করে DEVICE_TABLE-এর দুই সারি একসঙ্গে শুধরানো — আলাদা প্যাচে, Patch 35-এর টেস্টের পরে।
- **SENSOR_TABLE-এর সংখ্যাগত মান — আসল ডাম্প থেকে যাচাই হয়নি।** maxRange/resolution/power/version/minDelay/maxDelay/fifo সব UNVERIFIED placeholder (কোড-কমেন্টে লেখা)। কোনো মডেলেরই পূর্ণ SensorManager ডাম্প পাবলিক ওয়েবে পাওয়া যায়নি। একমাত্র নির্ভরযোগ্য উপায়: প্রতিটি আসল ফোনে "Sensor List" অ্যাপ + `adb shell dumpsys sensorservice` চালিয়ে name/vendor/version/maxRange/resolution/power/minDelay নেওয়া (Samsung বিল্ডে ডাম্পে range/resolution/power ছাপে; Pixel-এ টেক্সট ডাম্পে ছাপে না — bytescope.dev নোট)। ডাম্প না পেলে টেবিলের সংখ্যা বদলানো হয়নি — আন্দাজে "ঠিক" করা, placeholder রাখার চেয়ে খারাপ।
- **IMU চিপের নাম (S23 / Redmi Note 12) — ভাই-মডেল থেকে GUESS।** S23-এর LSM6DSO (S23 Ultra dm3q থেকে) আর Note 12-এর lsm6dsoq (Note 12 Pro ruby থেকে) — আসল ডিভাইস ডাম্পে যাচাই হয়নি। Y17s ও 11R-এর চিপ একদম অজানা — generic নাম দেওয়া হয়েছে, অনুমান নয়।
- **Calibration-fingerprint synthesis — করা হয়নি (কোনো পদ্ধতি নেই)।** Per-axis gain/offset/bias + noise + cross-axis মডেল (Zhang et al. 2020, Bojinov et al.) গবেষণা-পেপারে আছে, কিন্তু সেটা সংশ্লেষণ করার কোনো ওপেন-সোর্স Android বাস্তবায়ন গবেষণায় পাওয়া যায়নি। এই প্যাচের seeded মান-মডেল plausible resting-মান দেয়, কিন্তু কোনো আসল ডিভাইসের calibration fingerprint নকল করে না — ফিঙ্গারপ্রিন্ট-তুলনা করা অ্যাপ (accel/gyro/mag-এর gain/offset মাপে) seeded মান থেকে কোনো আসল ডিভাইসের ছাপ পাবে না, শুধু একটা self-consistent ছাপ পাবে। সিনথেসিসের জন্য আসল ডিভাইসের পরিমাপ-ভিত্তিক distribution দরকার — গবেষণা-স্তরের কাজ, এই প্যাচের বাইরে।
- **নেটিভ / HAL সেন্সর পাঠ — ছোঁয়া হয়নি।** NDK `ASensorManager`, `SensorDirectChannel`, HAL/kernel ড্রাইভার থেকে পড়া অ্যাপ Java `SensorManager` হুক দেখে না — আসল মানই পায়। HideMyAndroid-ও নিজে স্বীকার করে Java sensor API মাত্র কভার করে। HAL-স্তরে ফেক করতে virtual sensor HAL / kernel মডিউল লাগে — এই প্যাচে এক লাইন নেটিভ কোড নেই।
- **Step counter / detector-এর মান — আসলই থাকে (ইচ্ছা করে)।** Cumulative count বানিয়ে বসানো হয়নি (সময়ের সঙ্গে মেলানো যায় এমন count বানানো যায় না — অ্যাপ সময় দেখে ধরতে পারে)। প্রোফাইল মডেলে step না থাকলে (Y17s/11R) তালিকায় নেই, কিন্তু আসল ফোনের step count-ও বদলানো হয় না।
- **অনুপস্থিত হার্ডওয়্যারের সিনথেটিক ইভেন্ট — বানানো হয়নি।** প্রোফাইল মডেলে barometer আছে কিন্তু আসল ফোনে নেই — এমন ক্ষেত্রে `registerListener` false ফেরে, কোনো ইভেন্ট আসে না। Timer দিয়ে ভুয়া `SensorEvent` বানিয়ে পাঠানো যেত (SensorEvent-এরও public কনস্ট্রাক্টর নেই — reflection-এ বানাতে হয়), কিন্তু তাতে sampling-rate / timestamp / sensor-fusion সঙ্গতি — সব নিজে বানাতে হয়; ফোন-প্রমাণ ছাড়া শিপ নয়।
- **Resting-ফোন মডেল মাত্র — আসল গতি মুছে ফেলা হয়।** Wrapper আসল accel/gyro-র মান ফেলে seeded resting-মান বসায়। ব্যবহারকারী ফোন নাড়াচ্ছে / হাঁটছে — এমন সময় accel/gyro-র মান আসল গতির সঙ্গে মিলবে না; motion-সচেতন অ্যাপ (step, গেম, AR) অমিল দেখতে পারে। আসল গতিকে persona-র calibration-এ রূপান্তর করা (real motion + per-user gain/offset) এই প্যাচে করা হয়নি — তার জন্য calibration synthesis-ই দরকার (উপরের বুলেট)।
- **`SensorEvent.sensor` বদলানো best-effort (UNVERIFIED)।** Final ফিল্ডে reflection ART 15/16-এ না মানলে ইভেন্টে আসল সেন্সর অবজেক্টই থাকে (মান তবু ফেক)। ফোন-টেস্টে `event.sensor.getName()` প্রোফাইল-নাম দেখায় কি না — সেটাই প্রমাণ।
- **Sensor fabrication Android 15/16-এ আটকাতে পারে (UNVERIFIED)।** `Sensor` private ফিল্ডে reflection-এর 15/16 টেস্ট গবেষণায় পাওয়া যায়নি; hidden-API নিয়মে `mFullSensorsList`-ধরনের ইনজেকশন ভাঙতে পারে (এই প্যাচে list-injection করা হয়নি — getSensorList/getDefaultSensor হুকই মূল পথ, সেটা public API)। আটকালে FAKE ফলব্যাক (filtered real list) চলে — Hook audit-এ ধরা পড়বে।
- **Y17s-এ game rotation vector / step, 11R-এ step / barometer — "অজানা" হিসেবে বাদ।** গবেষণায় এগুলো অজানা (Y17s-এ game RV সন্দেহজনক, step অজানা; 11R-এ barometer সম্ভবত নেই, step অজানা) — তাই টেবিলে ঢোকানো হয়নি। আসল Y17s/11R-এ ডাম্প চালিয়ে দেখা গেলে এগুলো আছে কি নেই — তখন টেবিল আপডেট (পরের প্যাচ)।
- **ফোন-টেস্টে যাচাই বাকি** — (1) ক্লোনে sensor-info অ্যাপে প্রোফাইল মডেলের সেন্সর (A54-তে barometer নেই, 7a-তে আছে; Y17s gyro virtual); (2) Hook audit-এ `Pine.SensorManager.getSensorList` / `getDefaultSensor` PROFILE বনাম FAKE (fabrication ব্যর্থ হলে কোন টাইপে); (3) দুই ইউজারে accel/gyro/light-এর মান আলাদা (seeded per-user) + একই ইউজারে |accel| ~9.8; (4) barometer-মডেলের ক্লোনে আসল ফোনে barometer থাকলে মান আসে কি না; (5) সেন্সর-অ্যাপে ক্র্যাশ না হওয়া + unregister-এর পর পুনরায় register; (6) Diagnostics Identity "Sensors:" লাইন + Persona check Sensors MATCH; (7) আসল ফোনের dumpsys ডাম্প দিয়ে SENSOR_TABLE-এর সংখ্যা মেলানো।
- Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21/22/23/24/25/26/27/28/29/30/31/32/33/34-এর তালিকা দেখুন)।

## Patch 39-এ নেই (2026-12-03)
- **Per-user মিডিয়া/সেটিংসের fork adapter — করা হয়নি (আলাদা fork-এর কাজ)।** বান্ডল xCam v1.2 APK সেটিংস পড়ে শুধু SettingsProvider (`content://com.hazbu.xcam.provider`) দিয়ে — `CLabSettingsWriter` যে VirtualUserSettings / remote-prefs (`xposed_remote_com.hazbu.xcam_user_<id>`, media_path / is_enabled / is_mirrored / rotation_angle) পথে লেখে, সেটা এই APK পড়ে না। অর্থাৎ প্রোফাইলে বাছা ক্যামেরা মিডিয়া ফাইল / মাইক অডিও / rotation / mirror এই বিল্ডে xCam-এ পৌঁছায় না — বান্ডল APK নিজের ডিফল্ট সেটিংস নিয়েই চলে। এটা ঠিক করতে xCam ফর্ক করে `refreshSettings()`-এ VirtualUserSettings পড়া যোগ করতে হবে (গবেষণায় চিহ্নিত আলাদা কাজ), তারপর সেই ফর্কের APK বান্ডল করতে হবে। এই প্যাচে ফর্কের সোর্স ছোঁয়া হয়নি, ভেন্ডরও করা হয়নি।
- **xCam ফর্ক বিল্ড করা হয়নি (ইচ্ছা করে, অসম্ভব এই টুলচেইনে)।** xCam-এর জন্য Gradle 9.5.0 / AGP 9.3.1 / JDK 17 লাগে; CloneLab-এর JDK 11 / AGP 4.0.1 দিয়ে বিল্ড করার চেষ্টা করা হয়নি — করলে ভাঙতই। প্রিবিল্ট v1.2 APK-ই বান্ডল করা হয়েছে।
- **Slog টেস্ট-মডিউলের ফোন-প্রমাণ — আগের মতোই বাকি।** C Lab-এর ফোন-প্রমাণও বাকি (Xposed পেজে xCam দেখা, scope চালু করে ক্লোনে ফেক ক্যামেরা ফিড) — GitHub Actions বিল্ড সবুজ হওয়ার পর ফোনে যাচাই করতে হবে।
- **Dynamic সেন্সরে `isDynamicSensor()` ফ্ল্যাগ — ফেক করা হয়নি।** `getDynamicSensorList()` এখন প্রোফাইল roster ফেরত দেয় (Patch 39 ফিক্স D1), কিন্তু `fabricateSensor()` সব ফেক সেন্সরে `mIsDynamicSensor = false` বসায় — dynamic কোয়েরিতে ফেরত সেন্সরও `isDynamicSensor() == false` দেখাবে। roster (উপস্থিতি/নাম/vendor) প্রোফাইলের, dynamic ফ্ল্যাগ নয়। ফ্ল্যাগ ফেক করতে `fakeSensorList`-এ dynamic-কোয়েরি আলাদা করে চেনা লাগত — এই প্যাচে করা হয়নি।
- **মাইকের frequency-response / sensitivity / SPL / position / orientation — আগের মতোই আসল (Patch 32 NOT_DONE)।** Patch 39 শুধু builtin-বনাম-নন-builtin গেট ঠিক করেছে; BT/USB মাইকের আসল description/address/type/location এখন pass-through (REAL) — সেটা ইচ্ছা করেই, ভুল builtin পরিচয় বসানোর চেয়ে সঠিক।
- **Camera1 `open()` (no-arg) — এখনো back ধরে নেওয়া হয়।** `Camera.open()`-এ কোনো id-ই নেই, তাই `getCameraInfo` পড়ার কিছু নেই — আগের মতোই back ধরা হয়। শুধু `open(int)`-এ আসল facing পড়া হয় (Patch 39 ফিক্স D4)।
- **Accounts legacy `accounts.conf` পড়া — AtomicFile নয় (ইচ্ছা করে)।** `migrateLegacyAccountsConf()`-এ `FileInputStream` যেমন ছিল তেমনই আছে — legacy ফাইলটি কখনো AtomicFile দিয়ে লেখা হয়নি, তাই তার `.bak` নেই; শুধু per-user `readUserAccountsFile()` AtomicFile হয়েছে (Patch 39 ফিক্স D5)।
- **`getCompleteVoiceMailNumber(ForSubscriber)` — হুক লাগে না (যাচাই করা)।** ফলো-আপ ওয়ার্কার এটাকে খোলা গ্যাপ ভেবেছিল — কোঅর্ডিনেটর যাচাই করেছে: বর্তমান AOSP master `IPhoneSubInfo.aidl`-এ এই মেথড নেই (পুরো ফাইল পড়ে দেখা হয়েছে — `getVoiceMailNumber(ForSubscriber)` আছে, `getCompleteVoiceMailNumber` নেই); পুরোনো AOSP-তে `TelephonyManager.getCompleteVoiceMailNumber()` ছিল @hide + CALL_PRIVILEGED — সাধারণ অ্যাপ (Meto-সহ) ডাকতে পারে না। তাই এই প্যাচে হুক যোগ করা হয়নি — ভুল নামের হুক এমনিতেও কখনো fire করত না।
- **নেটিভ হুকের per-call audit লাইন নেই।** `NativePropertyHook` / `NativeIOHook` পড়া/লেখার প্রতিটি কলে HookAudit লাইন লেখে না — শুধু install status Hook health-এ আসে (`native.*` ৬টি কী)। নেটিভ read-এর per-call প্রমাণের জন্য আলাদা ডিজাইন লাগবে।
- **PM installed-lists ব্রাঞ্চের perf নোট।** `matchesProfile`-এর installed-lists ব্রাঞ্চ প্রতিটি এন্ট্রির জন্য `getPackageInfo(pkg, 0, userId)` দিয়ে virtual PM আবার কোয়েরি করে — বড় লিস্টে dispatcher থ্রেডে চলে। ব্লকার নয়, পরের প্যাচে ক্যাশ করা যেতে পারে।
- **`HookManager.init()`-এর constructor-ঝুঁকি — বদলানো হয়নি।** injector constructor-গুলো `injectAll()`-র try/catch-এর বাইরে চলে — constructor-এ exception হলে init থামবে। এখনো লাইভ বাগ নয় (কোনো constructor-এ exception দেখা যায়নি), কাঠামোগত ঝুঁকি হিসেবে নোট করা থাকল।
- **Xposed scope RemoteException-এ fail-open true — বদলানো হয়নি।** `isModuleScoped` সার্ভিস এরর হলে scope আছে ধরে নেয় (service-স্তরে fail-closed নয়) — অডিটের সতর্কতা, এই প্যাচের স্কোপের বাইরে।
- **ProxyHook.clear() মৃত কোড — ছোঁয়া হয়নি।** কোনো caller নেই; মুছে ফেলা হয়নি (ইচ্ছা করে, স্কোপের বাইরে)।
- **৩২-বিট পোর্টের অযাচাইকৃত ধারণা** — Thumb interworking: hook ফাংশন পয়েন্টার কম্পাইলার যেভাবে দিয়েছে সেভাবেই GOT-এ লেখা হয় (Thumb bit সহ), তাই PLT caller সঠিকভাবে branch করবে — এটা গঠনগত যুক্তি, ফোন-প্রমাণ নয়। `stat64` / `faccessat2` ৩২-বিট bionic-এ dlsym-এ মেলে কি না, তাও বিল্ডেই প্রমাণ হবে (না মিললে ওই এন্ট্রি প্যাচ হয় না — fail-open)।
- **ফোন-টেস্টে যাচাই বাকি** — (1) Hook health ব্লকে ৬৭টি কী OK/SKIPPED, কোনো FAILED নেই; (2) Meto-তে installer/installed-list audit লাইন PROFILE (PM মার্জের পর); (3) user 1-র UA "Android 13; V2310 Build/TP1A.220905.001" + Persona `RELEASE=13 | UA Android=13`; (4) Xposed পেজে xCam auto-install + scope চালু করে ক্লোনে ফেক ক্যামেরা; (5) BT হার্ট-রেট সেন্সর জোড়া থাকলে `getDynamicSensorList()`-এ প্রোফাইল roster, Hook audit-এ PROFILE; (6) BT/USB মাইক জোড়া থাকলে তার description/type আসল থাকে (REAL), builtin মাইকে PROFILE; (7) ক্যামেরা-অ্যাপে picture/preview/video size list আসে (খালি list নয়) — reflection ব্যর্থ হলে আসল list; (8) id order ভিন্ন ডিভাইসে Camera1 facing সঠিক (হাতে টেস্ট করা কঠিন — দুই টেস্ট ফোনেই 0=back/1=front, তাই এই ফিক্সের প্রমাণ শুধু কোড-পাঠ); (9) সেভের মাঝে ক্র্যাশের পর অ্যাকাউন্ট ফিরে আসে (`.bak` restore — হাতে ক্র্যাশ করিয়ে টেস্ট করা ঝুঁকিপূর্ণ, জোর করে করা হয়নি); (10) fake location বন্ধ থাকলে `getAllProviders` আসল list দেয়, চালু থাকলে `[GPS, NETWORK]`; (11) `/sys` পথ না থাকলে Diagnostics-এ `IOCore.addRedirect(/sys/...)` BY_DESIGN লাইন, redirect থাকলে PROFILE; (12) ৩২-বিট ক্লোন প্রসেসে নেটিভ `/proc/cpuinfo` redirect (arm64 ফোনে ৩২-বিট-only অ্যাপ দিয়ে)।
- **DEVICE_TABLE, Play Integrity, পাবলিক IP, MediaStore/SAF — ছোঁয়া হয়নি (ইচ্ছা করে)।**
- সেন্সর step-counter আসল মান, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–38-এর তালিকা দেখুন)।

## Patch 38-এ নেই (2026-12-03)
- **x86 এমুলেটর সাপোর্ট — ইচ্ছা করে বাদ।** shadowhook 2.0.1-এ x86 নেই; x86 এমুলেটর বিল্ড দরকার হলে shadowhook-এর x86 পোর্ট লাগবে (upstream দেয় না)।
- **Dobby inline __openat choke-point — আগের মতোই বাকি (Patch 26)।** এই প্যাচ শুধু x86 বাদ দিয়েছে; GOT-স্তরের হুকের সীমা (libc-ভেতরের কল, /apex লাইব্রেরি, স্ট্যাটিক লিংক, dlsym পয়েন্টার, হাতে-লেখা syscall) অপরিবর্তিত।
- **Java কোড / CMakeLists.txt ছোঁয়া হয়নি (ইচ্ছা করে)।** Patch 36-র Java ফিক্স আর Patch 37-র bytesig ফিক্স যেমন আছে তেমনই আছে; DEVICE_TABLE, সেন্সর, Play Integrity, পাবলিক IP, xCam/C Lab — আগের মতোই বাকি।
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ + APK artifact; অ্যাপ খোলে কি না; Meto ক্লোনে নেটিভ হুক কাজ করে কি না।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–37-এর তালিকা দেখুন)।

## Patch 37-এ নেই (2026-12-03)
- **arm64-v8a লিংক এখনো চেষ্টা হয়নি।** বিল্ড প্রথম ফেইল করা ABI (armeabi-v7a)-তেই থামে; একই CMakeLists ফিক্স দুই ABI-তেই প্রযোজ্য, তবে arm64 ধাপে নতুন এরর আসতে পারে (যেমন arch-নির্দিষ্ট সোর্স)।
- **Dobby inline __openat choke-point — আগের মতোই বাকি (Patch 26)।** এই প্যাচ শুধু bytesig duplicate সরিয়েছে; GOT-স্তরের হুকের সীমা (libc-ভেতরের কল, /apex লাইব্রেরি, স্ট্যাটিক লিংক, dlsym পয়েন্টার, হাতে-লেখা syscall) অপরিবর্তিত।
- **Java কোড ছোঁয়া হয়নি (ইচ্ছা করে)।** Patch 36-র ফিক্স যেমন আছে তেমনই আছে; DEVICE_TABLE, সেন্সর, Play Integrity, পাবলিক IP, xCam/C Lab — আগের মতোই বাকি।
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ + arm64 পাস; অ্যাপ খোলে কি না; Meto ক্লোনে নেটিভ হুক কাজ করে কি না।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–36-এর তালিকা দেখুন)।

## Patch 36-এ নেই (2026-12-03)
- **V2310 build id TP1A.220905.001 — V2310-ডাম্পে সরাসরি দেখা যায়নি।** AOSP Android 13-এর standard build ID (T = 13); vivo-র Funtouch 13 fingerprint-এ এই ID-ই ব্যবহৃত হয় (অন্য vivo Android 13 ডিভাইসের প্যাটার্ন)। UP1A.231005.007 রাখা হয়নি — ওটা Android 14-এর ID, version "13"-র সঙ্গে অসামঞ্জস্য (নিজেই tell)। নিশ্চিত করতে আসল V2310 Android 13 build.prop/ফিঙ্গারপ্রিন্ট ডাম্প দরকার।
- **V2310 product (V2310T / V2204 / V2310_TR / V2310i) — PD2317F build-এর সঙ্গে কোনটি মেলে অজানা।** "V2310" রাখা হয়েছে।
- **CPH2487 device OP5961L1 বনাম "udon" — ডাম্প-প্রমাণ অনুসরণ করা হয়েছে।** দুটি আসল ডাম্প + UA স্ট্রিং বলছে stock `ro.product.device = OP5961L1`; "udon" কাস্টম-ROM (Lineage) কোডনেম। টাস্কে "udon" বলা ছিল — প্রমাণ ভিন্ন বলেছে বলে OP5961L1 বসানো হয়েছে। OP5961L1-র নিজস্ব build.prop ডাম্প দিয়ে পুনঃযাচাই বাকি।
- **CPH2487 board "taro" — Ace 2 (op5913l1) যমজ-ডাম্প + 11R XDA রিপোর্ট থেকে।** OP5961L1-র নিজস্ব ডাম্প থেকে নয়।
- **V2310 board k69v1_64_k510 — আগের রাউন্ডের যাচাই থেকে।** এই রাউন্ডে V2310-ডাম্প দিয়ে সরাসরি লিঙ্ক পুনঃযাচাই হয়নি।
- **BUILD user/host constants — অযাচাইকৃত (আগের মতোই)।**
- **ক্যামেরার focal mm / pixel array DERIVED।** টেবিল-ফর্মুলায় গণনা, ডিভাইস থেকে পড়া নয়; 11R front 4656x3492 DERIVED (16 MP 4:3 — Y17s front 3280x2464 DevCheck থেকে পাওয়া)।
- **SENSOR_TABLE-এর সংখ্যাগত মান এখনো UNVERIFIED placeholder।** শুধু roster/উপস্থিতি যাচাই হয়েছে (Y17s: lis2hh12_acc/pseudo-gyro/mmc5603; 11R: bmi26x/ak0991x/tcs3720 — চিপের নাম এখন জানা, ভবিষ্যতে generic নাম বদলাতে চাইলে ব্যবহার করা যায়)।
- **মাইগ্রেশন read-time guard মাত্র — stored prefs-এ পুরোনো মান থাকে।** প্রোফাইল স্ক্রিনে user 4/5-র পুরোনো মানই দেখাবে, যতক্ষণ না country change বা হাতে regenerate। Load-time rewrite করা হয়নি (সচেতন সিদ্ধান্ত — stored prefs লেখা আলাদা ঝুঁকি; প্রয়োজন হলে পরের প্যাচ)।
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; Meto-তে user 4/5-র নতুন fingerprint; ক্যামেরা-অ্যাপে picture-size list; প্রোফাইল স্ক্রিনে পুরোনো মান + country-change re-roll।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–35-এর তালিকা দেখুন)।

## Patch 40-এ নেই (2026-12-03)
- **xCam-এর ভেতরের মিডিয়া বাছাই/ফেকিং ইভেন্ট লগ করা যাবে না।** সেগুলো xCam অ্যাপ প্রসেসের ভেতরে ঘটে; per-user মিডিয়া/সেটিংস ফোর্ক অ্যাডাপ্টার (`refreshSettings`) P39-এ নেই, আর `CLabSettingsWriter`-এর remote-prefs পথ এই APK পড়ে না। ভুয়া লগ লাইন বানানো হয়নি — ইনস্টল/লোড ইভেন্ট (`CLab.install.*`, `xposed.module.*`) লগ হয়, xCam-এর ভেতরে কী ভিডিও/ছবি বাছা হলো তা নয়।
- **ডুয়াল-ইনস্টলের দুই পার্শ্বপ্রতিক্রিয়া (কোড থেকে প্রমাণিত, এই প্যাচের স্কোপের বাইরে)।** (1) FLAG_XPOSED + মডিউল এনেবল থাকলে `BPackageSettings.readUserState:80-84` সব ইউজারে xCam-কে installed দেখায় — তাই xCam সব ইউজারের অ্যাপ তালিকায় দেখাবে, এমনকি যেখানে স্পষ্ট অ্যাপ-ইনস্টল হয়নি। স্পষ্ট ইনস্টল তবু দরকার, কারণ সেটাই per-user ডেটা ডির তৈরি করে। (2) এক ক্লোন থেকে xCam অ্যাপ আনইনস্টল চুপচাপ ব্যর্থ হবে — `uninstallPackageAsUser` FLAG_XPOSED প্যাকেজে সাধারণ ইউজারের আনইনস্টল আগেই ফিরিয়ে দেয় (`BPackageManagerService.java:577`)। সরাতে হলে মডিউল গ্লোবালি আনইনস্টল করতে হবে। কারণ: Bcore-র একক-`BPackageSettings` ডিজাইন।
- **সেন্সরের সুপ্ত দুর্বলতা (Worker B-র নোট, এই অ্যানোমালির কারণ নয় — তাই P40-তে ঠিক করা হয়নি)।** `fakeSensorList`-এ ফ্যাব্রিকেশন ফেল + real counterpart না থাকলে ওই spec নীরবে বাদ পড়ে, কিন্তু `sFallbackTypes`-এ যোগ হয় না — ফলে রোস্টার ছোট হয়েও PROFILE লেখা হয়। ঠিক করতে হলে বাদ-পড়া spec-কে fallback হিসেবে চিহ্নিত করতে হবে।
- **XpActivity ব্যাকআপে নতুন ইউজার।** `ensureDualInstalledForAllUsers` শুধু তখনকার বিদ্যমান ইউজারদেরই অ্যাপ-ইনস্টল করে; পরে তৈরি ইউজারের জন্য প্রোফাইল স্ক্রিনই ট্রিগার।
- **দ্বিতীয় ক্লিকে পুরোনো অ্যাকাউন্ট ফেরার চ্যানেল — আগের মতোই খোলা।** ক্র্যাশ ফিক্স শুধু প্রথম ক্লিকের device-info ব্যর্থতা সারায়; পুরনো অ্যাকাউন্ট (Mahia2837) ফেরে public IP / Firebase+GAID / শেয়ার্ড স্টোরেজ দিয়ে — এগুলো এই প্যাচের বাইরে।
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; প্রথম লঞ্চে ক্র্যাশ নেই; সেন্সর লাইনে টাইপ লেবেল; xCam ক্লোনের অ্যাপ তালিকায় আসা + খোলা + ভিডিও/ছবি বাছাই; `CLab.install.*` লাইন।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–39-এর তালিকা দেখুন)।

## Patch 44-এ নেই (2026-12-03)
- **C Lab / xCam — ফিক্স করা হয়নি, সরিয়ে দেওয়া হয়েছে (ব্যবহারকারীর নির্দেশ)।** xCam সোর্স ট্রি, বিল্ড স্টেপ, SDK প্যাকেজ, C Lab UI, অটো-ইনস্টল, Bcore default-deny — সব মোছা। ক্যামেরা/মাইক কনটেন্ট (ভিডিও/ছবি/অডিও) ফেক করার কোনো উপায় এই প্যাচে নেই; Xposed পেজে C Lab মডিউলও নেই। Patch 43 (compileSdk 37→36 + JDK 21) halted — তার নম্বর স্কিপ করা হয়েছে।
- **GitHub-এ মুছে-ফেলা ফাইল থেকে যাওয়া (zip-এর সীমা, উপরে CHANGES-এ বিস্তারিত)।** `third_party/xcam/`, `app/src/main/assets/clab/`, `CLabInstaller.kt`, `CLabSettingsWriter.kt` P44 আপলোডের পরেও GitHub-এ থাকবে — zip দিয়ে ফাইল মোছা যায় না। `unzip.yml`-এ rm লাইন যোগ করা হয়েছে, তাই পরের আপলোডের extract-এ মুছে যাবে। বিল্ড/অ্যাপে এগুলোর কোনো প্রভাব নেই।
- **Dormant C Lab ডেটা-মডেল রয়ে গেছে (ইচ্ছাকৃত)।** `VirtualUserSettings`-এর camera/mic ফিল্ড + getter/setter, `VirtualProfileStore`-এর `_clab_*` স্টোর কী, `BlackBoxLoader`-এর camera/mic seed — মডিউল নেই বলে কিছু ফেক করে না, শুধু স্টোরড মান বসে থাকে। সরানো হয়নি: স্টোরড প্রোফাইল পড়া/লেখা ও Settings ডেটা-ক্লাস বদলালে পুরোনো প্রোফাইল ভাঙার ঝুঁকি; পরের প্যাচে ডেটা-মডেল পরিষ্কার করা যাবে।
- **দ্বিতীয় ক্লিকে পুরোনো অ্যাকাউন্ট ফেরার চ্যানেল — আগের মতোই খোলা।** এই প্যাচ শুধু প্রথম ক্লিকের ক্র্যাশ (P42) সারায়; পুরনো অ্যাকাউন্ট (Mahia2837) ফেরে public IP / Firebase+GAID / শেয়ার্ড স্টোরেজ দিয়ে — এগুলো এই প্যাচের বাইরে।
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #21-তে প্রথম ক্লিকে Meto LoginActivity/Home, `NativeLib.extract.*` PROFILE লাইন, 50 proxy OK, native-hook ধাপ-লাইন, `pkg=` লাইন, synthetic LinkProperties লাইন, C Lab UI/টোস্ট নেই।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–42-এর তালিকা দেখুন)।

## Patch 42-এ নেই (2026-12-03)
- **প্রথম-লঞ্চ race পুরোপুরি বন্ধ হয়েছে কিনা — শুধু Diagnostics #21-ই প্রমাণ করবে।** এখানে কম্পাইল করা হয়নি; পরের সবুজ GitHub Actions বিল্ড + #21 এক্সপোর্টই প্রমাণ (প্রথম ক্লিকে UnsatisfiedLinkError নেই, `NativeLib.extract.libmmkv.so` PROFILE লাইন)। কোড-পড়া যুক্তি: atomic write + sync extraction + launch gate একসঙ্গে torn-read-এর তিনটি পথই বন্ধ করে — কিন্তু ফোনে না দেখা পর্যন্ত এটা যুক্তি, প্রমাণ নয়।
- **bind-এর সময় container dir-এ কীভাবে পৌঁছেছিল, সেটা সরাসরি দেখা যায়নি — টাইমিং থেকে অনুমান।** #20-তে ক্র্যাশ-পাথ container lib dir, অথচ marker লেখা হয় extraction শেষে — 1.2s-এর মধ্যে extraction শেষ হয়ে marker লেখা, নাকি দুই প্রসেসে একসঙ্গে কপি (scheduler dedup per-process মাত্র), নাকি আগের ইনস্টলের marker — লগ থেকে আলাদা করা যায় না। P42 তিনটি পথই বন্ধ করে (unique temp নাম, atomic rename, verify-then-mark), কিন্তু কোনটি আসল পথ ছিল তা #21-এর আগের লগে ফিরে দেখা যাবে না।
- **দ্বিতীয় ক্লিকে পুরোনো অ্যাকাউন্ট ফেরার চ্যানেল — আগের মতোই খোলা।** এই প্যাচ শুধু প্রথম ক্লিকের ক্র্যাশ সারায়; পুরনো অ্যাকাউন্ট (Mahia2837) ফেরে public IP / Firebase+GAID / শেয়ার্ড স্টোরেজ দিয়ে — এগুলো এই প্যাচের বাইরে।
- **Launch gate-এর 10s অপেক্ষা — বড় অ্যাপে প্রথম লঞ্চ 10s পর্যন্ত দেরি হতে পারে।** extraction চলতে থাকলে gate সর্বোচ্চ 10s অপেক্ষা করে; তারপর host dir-এ fallback করে (লঞ্চ হয়, শুধু container .so নয়)। খুব বড় .so-সহ অ্যাপে প্রথম লঞ্চে এই দেরি দেখা গেলে timeout বাড়ানো/কমানো পরের প্যাচের সিদ্ধান্ত — #21-তে লঞ্চ-সময় দেখতে হবে।
- **Sync extraction ইনস্টল ধীর করতে পারে।** FLAG_SYSTEM ইনস্টলে এখন সব `.so` ইনস্টল চলাকালীন কপি হয় — বড় গেম/APK-তে ইনস্টল-সময় বাড়বে। fail-open আছে (কপি ফেল করলে ইনস্টল ফেল করে না), কিন্তু ইনস্টল-সময়ের পরিমাপ #21-তে দেখতে হবে।
- **CrashHandler ডায়াগনস্টিক শুধু container lib dir-এর `.so` পাথেই চলে।** host dir বা অন্য পাথের UnsatisfiedLinkError-এ `NativeLib.crash.*` লাইন আসবে না (সাধারণ UNCAUGHT_EXCEPTION লাইনই থাকবে) — সচেতন সীমা, এই প্যাচের ফিক্সের প্রমাণের জন্য container পাথই দরকার।
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #21-তে প্রথম ক্লিকে Meto LoginActivity/Home, `NativeLib.extract.*` PROFILE লাইন, দ্বিতীয় ইউজার ইনস্টলে প্রথম ইউজারের Meto অক্ষত।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–41-এর তালিকা দেখুন)।

## Patch 41-এ নেই (2026-12-03)
- **xCam সোর্স-বিল্ড — এখানে কম্পাইল করা হয়নি; বিল্ড-অনুমান বাকি।** prebuilt APK মোছা হয়েছে, সোর্স `third_party/xcam/`-এ vendored (v1.2, কমিট 8ae5b34b), build.yml-এ বিল্ড + কপি স্টেপ যোগ হয়েছে — কিন্তু প্রমাণ শুধু পরের সবুজ GitHub Actions বিল্ড + Diagnostics #20 (missing-asset টোস্ট না আসা, C Lab ইনস্টল হওয়া)। ঝুঁকি: `build-tools 36.0.0` / `platforms;android-37` যোগ করা AGP 9.3.1 থেকে অনুমান; xCam-এর foojay toolchain 21 ডাউনলোড + `configuration-cache=true` রানারে চলবে কিনা বিল্ডই প্রমাণ করবে। বিল্ড ফেল করলে বিল্ড লগ দেখে ঠিক করতে হবে — এই প্যাচে prebuilt APK-তে ফেরা হয়নি (ব্যবহারকারীর নির্দেশ)। রুট `.gitignore` ছোঁয়া হয়নি — negation যোগ করা হয়নি; APK এখন বিল্ড আউটপুট।
- **getPackageInfo-র webview REAL ফেক করা হয়নি (সচেতন সিদ্ধান্ত)।** `com.google.android.webview` host-visible by-design (AppSystemEnv:66) — আসল WebView version + Google signature ফেরে; ডিভাইস-নির্দিষ্ট নয়, আর Chrome ভার্সন UA-তেই বেরিয়ে যায়। ভার্চুয়াল webview রেকর্ড বানানো এই প্যাচের বাইরে।
- **getPackageInfo null-এর প্যাকেজ-পরিচয় #19 থেকে জানা যায়নি — ফলো-আপ #20-তে।** null ফেরাটা চুক্তি-সঠিক (NameNotFoundException = "ইনস্টল নেই"), তাই fail-open দেওয়া হয়নি। P41-র `pkg=` context #20-তে দেখাবে Meto কোন প্যাকেজ খুঁজছিল (GMS প্রোব? অন্য কিছু?) — তখনই সিদ্ধান্ত নেওয়া যাবে কিছু করতে হবে কিনা।
- **getLinkProperties synthetic-এর সীমা।** synthetic-এ একটাই link address (profile IP), একটাই DNS (gateway), একটাই route (প্রথম আসল route-র destination, না থাকলে 0.0.0.0/0) — আসল অবজেক্টের সব route/address কপি করা হয় না। আসল সার্ভিস null দিলে (নেটওয়ার্ক নেই) synthetic "নেটওয়ার্ক আছে" বলে — ইচ্ছাকৃত fail-open (Worker C-র র‍্যাঙ্কিং অনুযায়ী null-ই সন্দেহভাজন), কিন্তু এটা একটা মিথ্যা নেটওয়ার্ক-দাবি — Meto তাতে কী করে, #20-তে দেখতে হবে।
- **k2b ইমেইল ব্যর্থতার মূল কারণ এখনো অজানা — শুধু পাথ-লগ যোগ হয়েছে।** OsStub এখন ব্যর্থ stat-এর পাথ রেকর্ড করে; #20-তে পাথ দেখে তবে বোঝা যাবে Meto কোন ফাইল খুঁজছিল। পাথ না জেনে ইমেইল seed করা হয়নি — সেটা এই প্যাচে নয়।
- **NativePropertyHook-র আসল সাব-স্টেপ এখনো অজানা — #20-র detail string-ই প্রথমবার বলবে।** JNI রেজিস্ট্রেশন আছে (BoxCore.cpp gMethods + `NativeCore.getNativePropertyHookStatus()`), HookHealth reflection-এ ডাকে। ফেল করা সাব-স্টেপ linker/CFI সিম্বল-সংক্রান্ত হলে আসল ফিক্স vendored `third_party/bytehook` বা `shadowhook`-এ লাগবে — এই প্যাচে ছোঁয়া হয়নি। native রিড এখনো যেসব ক্ষেত্রে আসল value দেয়: libc-র ভেতরের সরাসরি কল, `dlsym`-করা ফাংশন পয়েন্টার, install-এর আগে cache করা পয়েন্টার, `prop_info` struct / `/dev/__properties__` সরাসরি পড়া; `foreach=255` মানে install-সময়ে কোনো loaded caller সিম্বলটি import করেনি — ভবিষ্যৎ load মনিটরের ওপর নির্ভরশীল।
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #20-তে 50 proxy OK, getPackageInfo `pkg=` লাইন, getLinkProperties synthetic লাইন, OsStub.stat পাথ-লাইন, native ধাপ-লাইন।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–40-এর তালিকা দেখুন)।

## Patch 45-এ নেই (2026-12-03)
- **synthetic-LinkProperties reflection পথ — এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ GitHub Actions বিল্ড।** ৬টি direct hidden কল reflection হেল্পারে বদলানো হয়েছে, grep-এ ০ হিট ও বন্ধনী-ব্যালান্স OK — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। বিল্ড সবুজ হলে তবেই প্রমাণ হবে `syntheticLinkProperties()`-এর reflection সেট (no-arg ctor + add* মেথড) SDK 28 stub-এর বিরুদ্ধে কম্পাইল হয়। বিল্ড আবার ফেল করলে বিল্ড লগের এরর লাইন দেখে ঠিক করতে হবে।
- **ফোনে reflection-রানটাইম যাচাই বাকি।** reflection রানটাইমে আসল framework ক্লাসের hidden মেথড খুঁজে পাবে বলে ধরা হয়েছে (`fakeLinkProperties()`-এর set*/copy reflection আগেই ফোনে চলেছে) — কিন্তু synthetic-এর add*/no-arg ctor পথ ফোনে চলেছে কিনা, #21-র getLinkProperties synthetic লাইনই বলবে। কোনো reflective ধাপ ফেল করলে মেথড null ফেরে (পুরোনো আচরণ — EMPTY, ক্র্যাশ নয়)।
- **Patch 41-র "PUBLIC API ONLY" যুক্তি বাতিল — synthetic এখন fake-এর মতোই reflection-নির্ভর।** আগে দাবি ছিল fake-এর reflection ফেল করলেও synthetic public API-তে চলবে; এখন দুই পথই reflection — তবে ভিন্ন সেট (copy/set* বনাম no-arg/add*) বলে এক পথের ব্যর্থতা অন্য পথকে মারবে না। দুই পথের reflection একসঙ্গে ফেল করলে (যেমন hidden-API ব্লক) getLinkProperties null ফেরে — সেটা এই প্যাচের বাইরে।
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #21-তে getLinkProperties synthetic লাইন, প্রথম ক্লিকে Meto LoginActivity/Home, `NativeLib.extract.*` PROFILE লাইন, 50 proxy OK, native-hook ধাপ-লাইন, `pkg=` লাইন।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–44-এর তালিকা দেখুন)।

## Patch 52-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + Diagnostics #28।** মার্কার, brace balance, hidden-API স্ক্যান সব পাস — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। বিশেষ করে নতুন জিনিসগুলো (`connect` GOT wrapper + `getsockopt` SO_TYPE যাচাই, Pine hook `HttpURLConnectionImpl.connect`-এ, `ProxyHook.select()`-এর wrapper, coverage লাইনের নতুন ফরম্যাট) বিল্ডেই প্রথমবার প্রমাণ হবে। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **TLS payload-এর ভেতরটা দেখা যায় না — ইচ্ছা করেই।** এই প্যাচ শুধু host/path/method/IP:port লগ করে — request/response body, header, টোকেন, কুকি কখনো লগ হয় না। HTTPS-এ body এমনিতেই TLS-এ encrypt করা — CloneLab দিয়ে body পড়তে হলে TLS intercept (MITM) লাগবে, যা এই প্যাচে করা হয়নি (নিরাপত্তা + আস্থার সিদ্ধান্ত, আর TLS pinning থাকলে সেটা ভাঙতও)। তাই endpoint-তালিকা দিয়েই শুধু বলা যায় Meto কোথায় গেছে — সেখানে কী পাঠিয়েছে, সেটা এই প্যাচ দিয়ে বলা যায় না।
- **OkHttp-র method লগ হয় না।** OkHttp-র Request object অ্যাপের dex-এ থাকে — Pine সেটা নির্ভরযোগ্যভাবে হুক করতে পারে না (Patch 31-র class comment-এর একই কারণ)। OkHttp request Net.Http-তে host/path/via-সহ আসে, method ছাড়া। Method-সহ OkHttp লাইন পেতে হলে OkHttp-র `RealCall`/`Request` ক্লাস লোডের মুহূর্তে ধরতে হয় — CloneLab-এ class-load hook নেই, তাই এই প্যাচে করা হয়নি।
- **WebView পেজ লোড দুই HTTP লাইনের কোনোটাতেই আসে না।** Chromium-এর network stack ProxySelector-কে জিজ্ঞেস করে না (WebView-র proxy আসে `WebViewUserAgentHook.applyProxyOverride` দিয়ে) — WebView-র পেজ লোড Net.Http / Net.HttpURLConnection — কোনোটাতেই লগ হয় না। WebView ট্রাফিক দেখতে Chromium-স্তরের (Cronet / `libwebviewchromium.so` — /system lib, GOT patcher-এর /data scope-এর বাইরে) হুক লাগবে — এই প্যাচের বাইরে।
- **Java stack-এর TCP connect NativeIO.connect-এ আসে না।** `Socket.connect` libcore দিয়ে যায় (/apex lib — GOT patcher শুধু /data lib প্যাচ করে), তাই Java-র connect-গুলো native লাইনে আসে না — ওগুলো Net.Http / Net.HttpURLConnection-এ host/path হিসেবে আসে। NativeIO.connect শুধু অ্যাপের নিজের `.so`-র সরাসরি connect() ধরে। তাই `conn=N>0` + `NativeIO.connect` লাইন ০ থাকলে "Meto নেটওয়ার্কে যায়নি" বলা যায় না — Net.Http লাইনও দেখতে হয়।
- **Connectionless UDP (sendto/sendmsg — connect ছাড়া) লগ হয় না।** UDP connect() একই wrapper-এ ধরা পড়ে, কিন্তু connect না করে সরাসরি `sendto`/`sendmsg` দিয়ে UDP পাঠালে (যেমন QUIC / DNS-জাতীয় ট্রাফিক) এই প্যাচ তা লগ করে না — `sendto`/`sendmsg` হুক শুধু NETLINK_ROUTE fd-তেই লগ করে (Patch 51)। UDP endpoint দেখতে হলে sendto/sendmsg-এ AF_INET ফিল্টার যোগ করতে হবে (পরের প্যাচের কাজ)।
- **Raw syscall এখনো GOT-এর বাইরে।** Meto হাতে-লেখা syscall দিয়ে `connect`/`sendmsg` ডাকলে (PLT নয়) কোনো GOT প্যাচ তা ধরতে পারে না — coverage `conn=0` + পুরোনো অ্যাকাউন্ট ফেরা মানেই "কিছু নেই" নয়; syscall-পথ এই প্যাচের বাইরে (CANNOT তালিকার অংশ নয়, কিন্তু GOT-সীমা)।
- **Hardware keybox / sensor calibration / camera unfaked keys — আগের মতোই CANNOT তালিকায়।** Net.Http / NativeIO.connect-এ restore-জাতীয় endpoint না থাকলে বাকি প্রধান সন্দেহভাজন এগুলোই (Widevine L1 keybox — ঠিক করা যায় না)।
- **Second-phone টেস্ট — এখনো খোলা, বন্ধ হয়নি।** ব্যবহারকারী এই প্যাচটাকে second-phone টেস্টের আগে বেছে নিয়েছেন, কিন্তু টেস্টটা বাতিল হয়নি: অন্য ফোনে (Android 15) ফ্রেশ CloneLab + ফ্রেশ Meto-তে পুরোনো অ্যাকাউন্ট এলে hardware বাতিল হয়; না এলে hardware-ই চ্যানেল বলে প্রমাণ হয়। এই প্যাচের ফল যাই হোক, ওই টেস্ট hardware-প্রশ্নের চূড়ান্ত রায় দেবে — আর vcam provider-ব্লকের (2026-12-04 MEMORY আপডেট) ফিক্স Patch 53-র প্রার্থী, এই প্যাচের বাইরে।
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #28-তে `NativeIO.coverage` লাইন (`conn=N`), HookHealth-এ `native.NativeIOHook.connect` live totals + `net.HttpURLConnection.connect` OK/SKIPPED, `Net.Http` / `Net.HttpURLConnection` / `NativeIO.connect` লাইন, আর প্রথম রানের endpoint-তালিকা।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–51-এর তালিকা দেখুন)।

## Patch 51-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + Diagnostics #27।** মার্কার, brace balance, hidden-API স্ক্যান সব পাস — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। বিশেষ করে নতুন জিনিসগুলো (`socket`/`sendmsg`/`recvmsg` GOT wrapper, `getsockopt` SO_DOMAIN যাচাই, `if_indextoname`, `ContentProviderStub.traceProviderCall` + `LiveTrace.recordSampled` Java-কল, coverage লাইনের নতুন ফরম্যাট) বিল্ডেই প্রথমবার প্রমাণ হবে। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **এই প্যাচ কিছু ফেক করে না — শুধু মাপে।** netlink লগে `RTM_GETLINK ifindex=3 (wlan0)` ধরা পড়লেও সেটা ফেক করার কোড এই প্যাচে নেই; ফেক করতে হলে netlink reply-র attributes পুনর্লেখা লাগবে — সেটা পরের প্যাচের সিদ্ধান্ত, #27-র ফল দেখে। MediaStore লগে `content://media/...` REAL লাইন ধরা পড়লেও রেজাল্ট ফেক করা হয়নি।
- **public IP ruled out — দাবি করা হয়নি।** এই প্যাচে IP নিয়ে কিছু মাপা হয়নি; ভিন্ন-নেটওয়ার্ক টেস্টের পদ্ধতি যাচাইয়ের প্রশ্ন আগের মতোই খোলা (NOT_DONE.md Patch 49 দেখুন) — এখানে IP বাতিল বলে লেখা হয়নি।
- **MediaStore শূন্যের প্রমাণ netlink শূন্যের মতো শক্ত নয় — provider stub-এর আলাদা HookHealth কী যোগ হয়নি।** netlink-এর শূন্য `netlink=N>0` coverage দিয়ে প্রমাণিত (হুক বসেছে, Meto ডাকে না); ContentProvider-এর শূন্যের পাশে এমন কোনো সংখ্যা নেই — stub বসেছে কিনা তার পরোক্ষ প্রমাণ শুধু একই export-এ যেকোনো `ContentProvider.*` লাইন বা provider-সংক্রান্ত HookAudit লাইন থাকা। একটাও না থাকলে "Meto provider কোয়েরি করেনি" আর "stub-ই বসেনি" আলাদা করা যায় না। পরের প্যাচে `wrapper()` থেকে HookHealth OK লাইন যোগ করা যায় (এই প্যাচে করা হয়নি — stub install-এর প্রমাণের জন্য health-লাইন যোগ করা scope-এর বাইরে রাখা হয়েছে, কারণ wrapper() clone প্রসেসের provider-acquire পথে চলে আর সেখানে health ফাইলের user/pkg তখনো নাও থাকতে পারে)।
- **SAF / DocumentsProvider-এর ফাইল খোলা (openFileDescriptor) পুরোপুরি দেখা যায় না।** `openFile`/`openAssetFile` কল লগ হয় (URI-সহ), কিন্তু তারপর fd দিয়ে কী পড়া হলো, সেটা দেখা যায় না — fd-স্তরের read কনটেন্ট এই প্যাচে লগ হয়নি (Patch 49-র read-content সীমাই বহাল)। SAF দিয়ে টোকেন ফাইল খুলে পড়লে শুধু খোলার ঘটনাটা দেখা যাবে, ভেতরের টোকেন নয়।
- **ContentResolver-এর `call()`-এ URI থাকে না — শুধু মেথড নাম লগ হয়।** IContentProvider.call-এ Uri প্যারামিটারই নেই, তাই `call GET_secure` লাইনে কোন authority-তে কল গেল, সেটা জানা যায় না (settings-এর android_id/device-name intercept-এর PROFILE লাইন আলাদা — সেগুলো আগেই লগ হয়)।
- **Direct syscall এখনো GOT-এর বাইরে।** Meto হাতে-লেখা syscall দিয়ে `sendmsg`/`socket` ডাকলে (PLT নয়) কোনো GOT প্যাচ তা ধরতে পারে না — coverage `netlink=0` + পুরোনো অ্যাকাউন্ট ফেরা মানেই "কিছু নেই" নয়; syscall-পথ এই প্যাচের বাইরে।
- **নেটওয়ার্ক request-এর বডি দেখা যায় না।** এই প্যাচ শুধু netlink হেডার আর provider URI মাপে — Meto সার্ভারে কী payload পাঠায় (আগের টোকেন/ফিঙ্গারপ্রিন্ট সেখানে থাকলে), সেটা CloneLab দিয়ে দেখা যায় না।
- **Hardware keybox / sensor calibration / camera unfaked keys — আগের মতোই CANNOT তালিকায়।** netlink আর MediaStore দুটোই বাতিল হলে বাকি প্রধান সন্দেহভাজন এগুলোই (Widevine L1 keybox — ঠিক করা যায় না)।
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #27-তে `NativeIO.coverage` লাইন (`netlink=N`), HookHealth-এ `native.NativeIOHook.netlink` live totals, `NativeIO.sendmsg`/`recvmsg` লাইন, আর `ContentProvider.query` REAL লাইন আছে কিনা।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–50-এর তালিকা দেখুন)।

## Patch 50-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + Diagnostics #26।** মার্কার, brace balance, hidden-API স্ক্যান সব পাস — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। বিশেষ করে নতুন JNI মেথড (`getNativeIOHookCoverageStatus`, সিগনেচার `(Ljava/lang/String;)Ljava/lang/String;`), `std::atomic<int>` অ্যারে, আর `emitCoverageTrace`-এর null sample-key JNI কল বিল্ডেই প্রথমবার প্রমাণ হবে। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **এই প্যাচ ioctl-র MAC ফেক করে না — শুধু মাপে।** `NativeIO.coverage`-এ `ioctl=N>0` + `wlan0 SIOCGIFHWADDR` লাইন ধরা পড়লেও সেটা ফেক করার কোড এই প্যাচে নেই; ফেক করতে হলে `ioctl` রিটার্ন-মান বদলানো / `getifaddrs` লিস্ট পুনর্লেখা লাগবে — সেটা পরের প্যাচের সিদ্ধান্ত, #26-র ফল দেখে (SIOCGIFHWADDR লাইন আসলে দেখা গেলেই)।
- **Rescan chain ফোন-প্রমাণ এখনো বাকি — কোড-পড়া যাচাই মাত্র।** libart/libnativeloader dlopen প্যাচ → `my_dlopen` → rescan chain কোডে সুস্থ দেখা গেছে, কিন্তু ফোনে সত্যিই চলছে কিনা #26-র `rescans: R>0` + `ioctl slots patched: N>0`-ই বলবে। `rescans=0` থাকলে chain-এর কোনো ধাপ ফোনে ভেঙেছে — তখন logcat-এ `NativeIOHook: scanned` লাইন + libart-এর dlopen প্যাচ আলাদা করে দেখতে হবে (এই প্যাচের বাইরে)।
- **যে lib প্যাচ করা যায় না, তার নাম export-এ যায় না — শুধু সংখ্যা যায়।** `libs skipped: K` aggregate-ই আছে; কোন lib-এর dynamic section নেই, সেটা জানতে logcat লাগবে (hookCallback-এ per-lib ALOGD নেই — ইচ্ছাকৃত, volume)। per-lib নাম লাগলে পরের প্যাচে যোগ করতে হবে।
- **Coverage লাইন tracing বন্ধ থাকলে আসে না।** HookHealth refresh সবসময় চলে (export-এ live totals থাকবেই), কিন্তু `NativeIO.coverage` Live Trace লাইন শুধু tracing চালু থাকলে লেখা হয় — tracing না চালিয়ে Meto খুললে ওই লাইন থাকবে না, HookHealth-ই একমাত্র প্রমাণ।
- **Direct syscall এখনো GOT-এর বাইরে।** Meto হাতে-লেখা syscall দিয়ে `ioctl`/`open` ডাকলে (PLT নয়) কোনো GOT প্যাচ তা ধরতে পারে না — coverage `ioctl=0` + পুরোনো অ্যাকাউন্ট ফেরা মানেই "কিছু নেই" নয়; syscall-পথ এই প্যাচের বাইরে (CANNOT তালিকার অংশ নয়, কিন্তু GOT-সীমা)।
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #26-তে `NativeIO.coverage` লাইন (`ioctl=N`), HookHealth-এ live totals (`install-time` বনাম `total`, `rescans`), আর `NativeIO.ioctl` লাইন আছে কিনা।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–49-এর তালিকা দেখুন)।

## Patch 49-এ নেই (2026-12-03)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + Diagnostics #25।** মার্কার, brace balance, hidden-API স্ক্যান সব পাস — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। বিশেষ করে নতুন জিনিসগুলো (JNI up-call `LiveTrace.recordSampled`, `ioctl` variadic proxy, `getifaddrs` লিস্ট-ওয়াক, `<net/if.h>`/`<ifaddrs.h>` include) বিল্ডেই প্রথমবার প্রমাণ হবে। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **এই প্যাচ কিছু ফেক করে না — শুধু মাপে।** Native লগে `SIOCGIFHWADDR` বা আসল LAN IP ধরা পড়লেও সেটা ফেক করার কোড এই প্যাচে নেই; ফেক করতে হলে `ioctl` রিটার্ন-মান বদলানো / `getifaddrs` লিস্ট পুনর্লেখা লাগবে — সেটা পরের প্যাচের সিদ্ধান্ত, #25-র ফল দেখে।
- **public IP ruled out — দাবি করা হয়নি।** ব্যবহারকারীর ভিন্ন-নেটওয়ার্ক টেস্টের পদ্ধতি এখনো যাচাই হয়নি (আগে-ইনস্টল-করা Meto খুললে পুরোনো অ্যাকাউন্ট এমনিতেই আসে) — তাই এই প্যাচের কোথাও IP বাতিল বলে লেখা হয়নি।
- **Native লগে কিছু না দেখালে তার মানে:** চ্যানেল হয় hardware keybox (Widevine L1 — CANNOT তালিকা, ঠিক করা যায় না), নয়তো নেটওয়ার্ক payload-এর ভেতর (সার্ভার-সাইড লিংক — CloneLab দিয়ে দেখা যায় না), নয়তো GOT patching-এর বাইরের কিছু (libc-ভেতরের কল, সিস্টেম lib, static কোড, হাতে-লেখা syscall)। "কিছু দেখা গেল না" মানেই "কিছু নেই" নয় — শুধু এই মাপযন্ত্রের বাইরে।
- **read-content লগিং — করা হয়নি।** `read`/`pread`/`fread`-এর কনটেন্ট লগ করা হয়নি (ভলিউম + Patch 26-র নোট: `/proc` concurrent read-এ fd-ট্র্যাকিং deadlock-এর ঝুঁকি)। শুধু কোন পাথ খোলা হলো, সেটাই লগ হয় — ভেতরে কী পড়া হলো, সেটা নয়।
- **MediaStore / content:// কোয়েরি — এখনো NOT_DONE।** ComponentResolver আগের মতোই বাকি; এই প্যাচ শুধু libc পথ (open/ioctl/getifaddrs/stat/access) মাপে, binder দিয়ে যাওয়া MediaStore/SAF কোয়েরি দেখে না।
- **non-SIOC ioctl — ইচ্ছাকৃতভাবে বাদ (brief-এর "or" ধারা সংকীর্ণ করা হয়েছে)।** socket fd-তে non-SIOC ioctl (যেমন FIONBIO/FIONREAD) লগ হয় না — সেগুলো থেকে ঠিকানা/MAC পড়া যায় না, আর binder ioctl (প্রতি IPC-তে একবার) সব লগ করলে trace ডুবে যেত। শুধু SIOC* (0x89xx/0x8Bxx) লগ হয়।
- **JNI attach-ঝুঁকি (আগের property hook-এর মতোই)।** unattached native thread-এ up-call-এর জন্য `AttachCurrentThread` করা হয় (thread process-জীবনের জন্য attached থাকে — `BoxCore::ensureEnvCreated`-এরই precedent)। fork+exec-এর মাঝখানে কোনো wrapped কল JNI-তে ঢুকলে — তাত্ত্বিক ঝুঁকি, আগের property-hook up-call-এর সমান; এই প্যাচে নতুন করে কমানো হয়নি।
- **x86 বিল্ডে warning আসতে পারে (এরর নয়)।** `recordNativeSymbolHealth` শুধু arm64/32-bit ARM ব্রাঞ্চ থেকে ডাকা হয় — x86 বিল্ডে unused-static-function warning আসতে পারে। রেপোতে `-Werror` নেই, তাই বিল্ড আটকাবে না।
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #25-তে `NativeIO.ioctl`/`getifaddrs`/`open` লাইন, HookHealth-এ `native.NativeIOHook.trace/ioctl/getifaddrs` OK, আর পুরোনো অ্যাকাউন্ট এলে সেটা কোন লাইনের সঙ্গে মেলে।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–48-এর তালিকা দেখুন)।

## Patch 48-এ নেই (2026-12-03)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + Diagnostics #24।** `setRoutes` → `addRoute` লুপ + `sameFamily` গার্ড — মার্কার, brace balance, hidden-API স্ক্যান সব পাস — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **`removeRoute` ফোনে আছে বলে ধরা হয়েছে — ফোন-প্রমাণ বাকি।** `removeRoute(RouteInfo)` public API since 21, তাই থাকার কথা; কিন্তু `setRoutes`-ও "থাকার কথা" ছিল আর এই ফোনে নেই — তাই reflection-এ ডাকা হয়েছে (না থাকলে fake fail-open হয়ে synthetic সার্ভ করবে)। #24-তে fakeFailed-এর কারণে `NoSuchMethodException: ...removeRoute` দেখা গেলে fake পথে field-clear fallback লাগবে (এই প্যাচে নেই)।
- **IPv6 route ইচ্ছাকৃতভাবে বাদ যায়।** fake ও synthetic — দুই পথেই IPv4 gateway-এর সঙ্গে শুধু IPv4 destination-এর route থাকে; IPv6 destination-এর gateway-route skip হয়। IPv6 route পড়া অ্যাপ (যেমন IPv6 DNS/route চেক) খালি দেখবে — এটা ডিজাইন-সীমা, বাগ নয়; per-clone IPv6 gateway দেওয়া এই প্যাচের বাইরে।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–47-এর তালিকা দেখুন)।

## Patch 47-এ নেই (2026-12-03)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + Diagnostics #23।** এক লাইনের import ফিক্স — লগে ঠিক ১টি এররই ছিল, মার্কার ও brace balance OK — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায় — P46-র প্রথম রান P45 বানিয়েছিল); extract-triggered রান সবুজ হতে হবে।
- **P46-র বাকি যাচাই এখনো বাকি** — Live Trace, native-hook ফিক্স, LinkProperties — সবই #23-র ওপর নির্ভরশীল (Patch 46 সেকশন দেখুন)।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–46-এর তালিকা দেখুন)।

## Patch 46-এ নেই (2026-12-03)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ GitHub Actions বিল্ড + Diagnostics #22।** ৬টি worker-এর কাজ + কোঅর্ডিনেটরের integration — মার্কার, brace balance, apostrophe/Kotlin/hidden-API স্ক্যান সব পাস — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। বিশেষ করে নতুন জিনিসগুলো (LiveTrace.java, dummy `libshadowhook_nothing.so` target, HookAudit→LiveTrace forward, LogsActivity viewMode 6) বিল্ডেই প্রথমবার প্রমাণ হবে।
- **Native hook ফিক্স — দুটোই ফোন-প্রমাণ বাকি।** bytesig one-liner + nothing.so target — দুটোর কারণ ভেন্ডর সোর্স থেকে নিশ্চিত, কিন্তু `shadowhook_init=0 bytehook_init=0 hook_all=0` না দেখা পর্যন্ত ফিক্স প্রমাণিত নয়। আংশিক ফল পড়ার নিয়ম: `shadowhook_init=0, bytehook_init=9` থাকলে bytesig ফিক্স কাজ করেনি; `shadowhook_init=12` থাকলে nothing.so প্যাকেজ হয়নি / dlopen এখনো ফেল (`nothing_so` probe দেখুন — `ctors:1/dtors:1 nothing_so=0` মানে symbol আছে, dlopen ধাপে ফেল; `nothing_so=1` + এখনো 12 মানে hook/soinfo-scan ধাপে ফেল — তখন আরও গভীর native debugging লাগবে); `hook_all=10` (DLMTR) বা `-1` থাকলে init OK কিন্তু dl-monitor/hook_all ধাপে আলাদা সমস্যা — এই প্যাচের বাইরে। APK-তে `libshadowhook_nothing.so` আছে কিনা APK খুলে দেখা — বিল্ড-পরের যাচাই।
- **Live Trace-এর কভারেজ ফাঁক (জানা সীমা):** (a) নেটিভ পথ (NativeIOHook/bytehook) — নেটিভ কোডের সরাসরি open() syscall Libcore Os proxy-কে bypass করে, তাই Meto-র নেটিভ লাইব্রেরির (যেমন MMKV) shared-পাথ পড়া trace-এ আসবে না। (b) MediaStore / ContentProvider / SAF — binder দিয়ে যায়, Os দিয়ে নয়। (c) `mmap` (path arg নেই), relative পাথ (`/` ছাড়া), `/mnt/sdcard`, `/storage/<UUID>` (physical SD) — OsStub shared-তালিকায় নেই। (d) একই সেকেন্ডে একই sensor/stat API বহুবার ডাকলে সেটা ১ লাইনে ভাঁজ হয় (`x<N> calls` + শেষ মান) — আলাদা লাইন নয়। (e) UI পলিশ কম — ৭টি view বোতাম এক সারিতে, trace চলাকালীন auto-refresh নেই (Refresh চাপতে হয়), per-app/per-API ফিল্টার নেই, pause নেই।
- **পুরোনো অ্যাকাউন্ট — #22-র Live Trace-ই রায় দেবে, এই প্যাচে কোনো দাবি নেই।** host-Meto চ্যানেল বাতিল (ব্যবহারকারী নিশ্চিত করেছেন: আসল Meto-তে কোনো ID লগইন নেই), storage বাতিল (#21 প্রমাণ), FID নতুন, GAID খালি — বাকি পাবলিক IP + native ফিঙ্গারপ্রিন্ট + shared-ফাইল পড়া। Live Trace-এ Meto কোনো REAL source লাইন (বিশেষ করে `OsStub.open-shared.*`, native ro.* REAL, WebView/package REAL) দেখালে সেটাই চ্যানেল; কিছু না দেখালে চ্যানেল Live Trace-এর কভারেজের বাইরে (উপরের ফাঁকগুলো) বা পাবলিক IP — যেটা CloneLab দিয়ে বদলানো যাবে না (NOT_DONE আগের তালিকা দেখুন)।
- **LinkProperties IPv6-prefix সন্দেহ — কোডে গার্ড দেওয়া হয়েছে, ফোন-প্রমাণ বাকি।** IPv4-only + prefix clamp এখন আছে; #22-তে wlan0/ccmni0 PROFILE না হলে `shortCause()`-এর cause চেইনই আসল কারণ বলবে (এই প্যাচে যোগ করা হয়েছে)।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–45-এর তালিকা দেখুন)।

## Patch 53-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + Diagnostics #29।** মার্কার, brace balance, hidden-API স্ক্যান সব পাস — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। বিশেষ করে নতুন জিনিসগুলো (`FakeSystemPackages` নতুন ফাইল, `CPU_TABLE` getter, `BActivityThread`-এ ৪ নতুন redirect + `/proc/version` টেবিল-ফলব্যাক, `HookAudit`-এ fake-ম্যাচ শাখা) বিল্ডেই প্রথমবার প্রমাণ হবে। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **/proc/self/maps আর /proc/self/auxv ফেক করা হয়নি — ইচ্ছা করেই বাদ।** maps ফেক করলে libc-র লোডেড-lib তালিকা মিথ্যা হয় আর auxv হুক চলার আগেই libc পড়ে — দুটোতেই অ্যাপ ক্র্যাশের ঝুঁকি। এই দুই ফাইল আগের মতোই আসল থাকে।
- **পাবলিক IP ফেক করা হয়নি — হুক দিয়ে অসম্ভব।** per-profile প্রক্সি আলাদা কাজ (এই প্যাচের বাইরে); IP-র প্রশ্নে ভিন্ন-নেটওয়ার্ক টেস্টের রায়ই (NOT_DONE.md Patch 49 দেখুন) বহাল।
- **/dev/__properties__ সরাসরি-পড়া redirect করা হয়নি — ইচ্ছা করেই বাদ।** prop-area বাইনারি ফরম্যাট; `__system_property_get` হুকই স্ট্যান্ডার্ড পথ ঢাকে। native open দিয়ে prop ফাইল সরাসরি পড়লে এখনো আসল বাইট দেখা যাবে — এই প্যাচের বাইরে।
- **vcam provider UID-চেক ফিক্স আর DNS/getaddrinfo লগিং — এই প্যাচে নেই।** দুটোই Patch 54+ প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **CPU/RAM ডেটা — যাচাই করা বনাম যাচাই-না-করা (সব মডেলের নামসহ):** max freq আর মোট RAM — **যাচাই করা public chipset/device spec** (সব ৬ মডেল: SM-A546B, Pixel 7a, Redmi Note 12, SM-S911B, V2310, CPH2487 — cluster clock আর সাধারণ ভ্যারিয়েন্টের RAM)। min freq 400000 kHz, kernel স্ট্রিংয়ের patch-স্তর (যেমন 5.15.94, 5.10.157, 4.19.191), `core_siblings` single-bit mask, `scaling_cur_freq`-এর মাঝামাঝি মান, meminfo-র MemFree/MemAvailable-সহ সব লাইন, আর /proc/net/tcp-র দ্বিতীয় এন্ট্রি — **যাচাই-না-করা plausible মান, কোনো মডেলের আসল sysfs dump থেকে পড়া নয়**। আসল ফোনে ওই মডেলের `/sys` + `/proc/meminfo` + `/proc/version` পড়ে মিলিয়ে দেখা এখনো বাকি। Redmi Note 12, V2310 (vivo Y17s) আর CPH2487 (OnePlus 11R) একাধিক RAM ভ্যারিয়েন্টে বিক্রি হয় — টেবিলে সাধারণ ভ্যারিয়েন্ট (8 GB / 4 GB / 8 GB) ধরা হয়েছে; অন্য ভ্যারিয়েন্টের প্রোফাইলে টেবিলের সাইজই দেখাবে।
- **WebView versionCode-র variant (শেষ ২ ডিজিট) ধ্রুবক 30 — আসল build-এর variant নয়।** Chromium সূত্র (build×100000 + patch×100 + variant) APKMirror তালিকা দিয়ে যাচাই, কিন্তু variant ABI/API ভেদে 10–40 বদলায় আর UA থেকে জানা যায় না। হোস্টের আসল WebView build-এর variant জানতে হলে আসল ফোনে `dumpsys webviewupdate` / PackageInfo পড়ে মিলাতে হবে (এই প্যাচে করা হয়নি)।
- **ফেক PackageInfo-তে signatures নেই (null) আর firstInstallTime/lastUpdateTime 0।** ভুয়া signature দেওয়ার চেয়ে null ভালো; ইনস্টলের আসল তারিখ ক্লোনে নেই। কোনো অ্যাপ signature/installed-time-এর ওপর নির্ভর করলে ফেক ধরা পড়তে পারে — এই প্যাচে তার সমাধান নেই।
- **getApplicationInfo ফেক করা হয়নি।** শুধু getPackageInfo ফেক — একই প্যাকেজে getApplicationInfo ডাকলে আগের আচরণই থাকে (WebView-তে host-visible fall-through → আসল ApplicationInfo)। দুই API-র উত্তর মিলিয়ে দেখলে অসঙ্গতি ধরা পড়তে পারে — পরের প্যাচে একই builder থেকে ApplicationInfo ফেরানো যায়।
- **ফেক প্যাকেজগুলো installed-তালিকায় (getInstalledPackages/getInstalledApplications) যোগ হয়নি।** virtual PM-এর তালিকা আগের মতোই — webview/gms সেখানে দেখা যাবে না। তালিকা আর getPackageInfo-র উত্তর মিলিয়ে দেখলে অসঙ্গতি ধরা পড়তে পারে; তালিকায় Google প্যাকেজ যোগ করলে HookAudit-এর installed-তালিকা চেক (Google app থাকলে PROFILE নয়) ভাঙত — তাই এই প্যাচে ইচ্ছা করেই যোগ হয়নি।
- **meminfo / scaling_cur_freq স্থির মান, লাইভ নয়।** আসল kernel এই মানগুলো প্রতি মুহূর্তে বদলায়; ফেক শুধু সীমা/মোট-টা প্রোফাইল-সঠিক দেয়। সময়ের সঙ্গে ওঠানামা দেখে ফেক ধরা পড়তে পারে — লাইভ মান বানানো এই প্যাচের বাইরে।
- **হাতে-টাইপ করা মডেল (টেবিলের বাইরে) কোনো CPU/meminfo/version-ফেক পায় না।** অজানা মডেলের CPU ডেটা বানানোর চেয়ে আসল ফাইল রাখাই ভালো — এটা ডিজাইন-সিদ্ধান্ত, বাগ নয়। ওই প্রোফাইলে redirect লাইনে BY_DESIGN + "no CPU table row" দেখাবে।
- **Hardware keybox / sensor calibration / camera unfaked keys — আগের মতোই CANNOT তালিকায়।** এই প্যাচের ফেকগুলো সব PROFILE দেখালেও পুরোনো অ্যাকাউন্ট ফিরলে বাকি সন্দেহভাজন এগুলোই (Widevine L1 keybox — ঠিক করা যায় না) + নেটওয়ার্ক payload + raw syscall।
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #29-তে WebView/vending/GMS getPackageInfo PROFILE, cpuinfo_max_freq/scaling_cur_freq + meminfo + build.prop + version + tcp NATIVE-REDIRECTED, আর `IOCore.addRedirect` PROFILE লাইন (cpus=8 files=40)।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–52-এর তালিকা দেখুন)।

## Patch 54-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + Diagnostics #30।** মার্কার, brace balance, hidden-API স্ক্যান সব পাস — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। বিশেষ করে নতুন জিনিসগুলো (`ProfileFakeCheck` নতুন ফাইল, LogsActivity-তে নতুন সেকশন, `getGenericFakePackageInfo`, flag-0 retry, verify-after-write, IOCore parent-only mkdirs, IO.cpp memset ফিক্স) বিল্ডেই প্রথমবার প্রমাণ হবে। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **core_siblings-এর ঠিক কোন ধাপে ফাইল হারিয়েছে — স্ট্যাটিক যাচাইয়ে প্রমাণ হয়নি।** রেজিস্ট্রি কোড ৫ ফাইলের জন্য হুবহু এক, redirect ম্যাচিং হুবহু rule-ই ধরে (পুরো rule-তালিকা ধরে হাঁটা হয়েছে), fake পাথে কোনো redirect key prefix নয় — তবু প্রথম open-এ ফাইল নেই। একমাত্র নীরব-ক্ষতির পথ (`IOCore.addRedirect`-এর `FileUtils.mkdirs(redirectPath)` — ফাইলের পাথে directory বানানো) তুলে দেওয়া হয়েছে + প্রতিটা ফাইল ডিস্কে যাচাই করা হয় + সেলফ-চেক ফোনেই খুলে দেখায় — #30-তে `failed=0` + core_siblings NATIVE-REDIRECTED + PROFILE FAKE CHECK-এ `core_siblings | 01` না দেখা পর্যন্ত ফিক্স প্রমাণিত নয়।
- **OsStub.stat .prof EMPTY-ই থাকে — ইচ্ছা করেই, এটা ব্যতিক্রম।** #29-তে ১১ বার .prof ফাইল stat EMPTY — ওই ফাইল virtual space-এ আসলেই নেই; না-থাকা ফাইলকে "আছে" বানালে পরের read-ই ভাঙত (stat true → open ENOENT — আরও খারাপ অসঙ্গতি)। getPackageInfo-র মতো ফেক করা যায় না, কারণ stat-এর উত্তর ফাইলের অস্তিত্বের সত্য। ব্যবহারকারীর "কিছুই ফাঁকা নয়" নিয়ম এই এক জায়গায় প্রযোজ্য নয় — সচেতন সিদ্ধান্ত, বাগ নয়।
- **generic ফেক "ইনস্টল আছে" বলে — সচেতন trade-off।** "is X installed?" ব্রাঞ্চ করা অ্যাপ এখন সব X-কেই ইনস্টলড দেখবে (katana-সহ)। ব্যবহারকারী স্পষ্ট নিয়ম দিয়েছেন (কিছুই ফাঁকা নয়), তাই এটাই সঠিক — কিন্তু ফেক ইনস্টলড-তালিকা (getInstalledPackages) নয়, শুধু getPackageInfo-র উত্তর; তালিকা আর single-query-র উত্তর মিলিয়ে দেখলে অসঙ্গতি ধরা পড়তে পারে (Patch 53-র মতোই, তালিকায় Google প্যাকেজ যোগ করলে HookAudit-এর installed-তালিকা চেক ভাঙত)।
- **flag-0 retry-তে signatures null থাকে।** GET_SIGNATURES চেয়ে null signature-সহ PackageInfo পাওয়া — null PackageInfo (ক্র্যাশ) বা host REAL-এর চেয়ে ভালো, কিন্তু signature-নির্ভর অ্যাপের কাছে ধরা পড়তে পারে। আসল signature ফেক করা হয় না (P53-র সিদ্ধান্ত বহাল)।
- **generic ফেকের versionName/versionCode আসল রিলিজের নয়।** (packageName + profile serial)-এর hash থেকে বানানো — শুধু স্থিতিশীলতা আর plausibility-র জন্য। নিজের প্যাকেজে flag-0 virtual lookup সফল হলে আসল ভার্সনই ফেরে; generic শুধু শেষ উপায়।
- **সেলফ-চেক Java IO দিয়ে fake ফাইল পড়ে — native open দিয়ে নয়।** Java IO GOT হুক bypass করে, তাই আসল পাথ খুললে আসল ফাইল পড়ত। resolve (IOCore.redirectPath — native হুকেরই rule table) + fake ফাইল পড়া — এই জোড়াই দেখায় native open কী পায়; LiveTrace-র NATIVE-REDIRECTED লাইন native দিকের প্রমাণ। সেলফ-চেক শুধু clone start-এ চলে — পরে redirect বদলালে (যেমন নতুন clone প্রসেসে) ফাইল পুরোনোই থাকে, পরের clone start-এ নতুন লেখা হয়।
- **vcam provider UID-চেক ফিক্স আর DNS/getaddrinfo লগিং — এই প্যাচেও নেই।** দুটোই Patch 55+ প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **/proc/self/maps, /proc/self/auxv, পাবলিক IP, /dev/__properties__ redirect — আগের মতোই বাদ।** P53-র কারণগুলো বহাল (maps/auxv ক্র্যাশ-ঝুঁকি, IP হুক দিয়ে অসম্ভব, properties বাইনারি ফরম্যাট)।
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #30-তে PROFILE FAKE CHECK সেকশন (সব PROFILE), CPU summary `failed=0`, core_siblings NATIVE-REDIRECTED, getPackageInfo কখনো EMPTY নয়।
- সেন্সর, Play Integrity, পাবলিক IP, MediaStore/SAF, same-UID ছিদ্র, deny-by-default, `isActiveSubId` classifier — আগের মতোই বাকি (Patch 21–53-এর তালিকা দেখুন)।

## Patch 55-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া Diagnostics #33।** মার্কার, brace balance, log-only স্ক্যান (setResult ০), hidden-API স্ক্যান সব পাস — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। বিশেষ করে নতুন জিনিসগুলো (Toast/Socket/ConnectivityManager/DNS Pine হুক, native getaddrinfo GOT হুক, redirectTarget লাইন, `dns=N` coverage) বিল্ডেই প্রথমবার প্রমাণ হবে। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **কোনো হুক/ফেক/ফিচার বদলানো হয়নি — ব্যবহারকারীর নির্দেশে ইচ্ছা করেই।** এটা শুধু মাপার প্যাচ: GMS no-EMPTY exception নেই, virtual GMS-এ কিছু নেই, core_siblings-এর redirect আচরণে কিছু নেই — toast-এর কারণ ধরা পড়ার পরেই ফিক্সের সিদ্ধান্ত হবে।
- **GMS onException / null-check ডায়াগনস্টিক — এই প্যাচে নেই (deferred)।** GMS এখন বন্ধ, toast-ই সমস্যা — GMS null-Application রহস্যের ডায়াগনস্টিক পরের প্যাচের প্রার্থী।
- **core_siblings-এর behavior ফিক্স — এই প্যাচে নেই; শুধু diagnostic।** স্ট্যাটিক পড়ায় পাথ-তত্ত্ব মৃত (native target আর Java সেলফ-চেকের resolved পাথ হুবহু একই স্ট্রিং) — কিন্তু ফাইলটা native-open মুহূর্তে কেন নেই (অস্তিত্ব/দৃশ্যমানতা, process/timing), সেটা স্ট্যাটিক পড়ায় প্রমাণ হয়নি। `redirectTarget` লাইন ফোনে মীমাংসা করবে; ফিক্স তার পরে।
- **MITM / TLS interception নেই।** লগইন request-এর ভেতরটা (payload) এখনো অদেখা — কখনো লগ হয় না: query value, header, body, টোকেন, কুকি, পাসওয়ার্ড। Hostname + IP + host:port + validated flag — এই সীমাটুকুই মাপা হয়।
- **NetworkCallback wrap করা হয়নি — ইচ্ছা করেই।** Callback wrap করলে unregister মিলত না (অ্যাপ নিজের object-ই unregister করে, wrapper নয়) — আচরণ বদলাত। শুধু registration-এর ঘটনা লগ হয়; onAvailable/onLost/onCapabilitiesChanged-এর ভেতরটা দেখা যায় না।
- **SocketChannel abstract বলে Pine হুক করতে দেয় না** — concrete `sun.nio.ch.SocketChannelImpl` হুক করা হয়েছে; ওই ক্লাস না থাকলে (অন্য Android ভার্সনে rename হলে) NIO connect লগ হবে না, `net.SocketChannel.connect` সৎভাবে SKIPPED থাকবে।
- **Toast int-overload makeText-এ শুধু resId লগ হয়** — স্ট্রিং resolve করা হয় না (অ্যাপের Resources দরকার হতো); resId নম্বরটাই স্ট্রিং চেনার উপায়। `mText` ফিল্ড না থাকলে (পুরোনো Android) show() লাইনে `text-unavailable` — তখন makeText লাইনেই text আছে।
- **Native getaddrinfo শুধু GOT-প্যাচ করা /data lib-গুলো দেখে** — framework/libcore DNS (/apex lib) এখানে আসে না; ওটার জন্য আলাদা `Net.Dns` Pine হুক আছে। bionic-এর ভেতরের `__getaddrinfo` ইচ্ছা করে হুক করা হয়নি। `EAI_*` নামের টেবিলে নতুন/ঐচ্ছিক কোডগুলো `#ifdef`-guard-এ আছে (NDK API 28); অচেনা কোড `EAI_<number>` হিসেবে লগ হয়।
- **vcam provider UID-চেক ফিক্স এখনো নেই।** Patch 55+ প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #33-তে toast-এর মুহূর্তে `Toast.show` লাইন + তার আগের DNS/Socket/ConnectivityManager লাইন, Hook Health-এ সব net.* OK, coverage-এ `dns=N > 0`, `NativeIO.redirectTarget` লাইনে core_siblings-এর full target।

## Patch 56-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া Diagnostics #33।** মার্কার, brace balance, import-অনুপস্থিতি স্ক্যান সব পাস — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **P55-র আর কোনো আচরণ বদলানো হয়নি — ইচ্ছা করেই।** এটা শুধু বিল্ড-ফিক্স: NetworkCallback-এর import reflection-এ বদলানো হয়েছে, হুকের লজিক/লগিং একই আছে। নতুন ডায়াগনস্টিক নেই, GMS নেই, core_siblings ফিক্স নেই, vcam ফিক্স নেই।
- **stub jar-এ NetworkCallback কেন নেই, সেটা প্রমাণ হয়নি।** শুধু এটুকু যাচাই করা: SDK 28 android.jar javac-কে ক্লাসটা দেয় না, NetworkRequest দেয় — কারণ বানানো হয়নি।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #33-তে toast-এর মুহূর্তে `Toast.show` লাইন + তার আগের DNS/Socket/ConnectivityManager লাইন, Hook Health-এ `net.ConnectivityManager.callbacks` OK, coverage-এ `dns=N > 0`।

## Patch 57-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া Diagnostics #33।** মার্কার, brace balance, final-ঘোষণা-অনুপস্থিতি স্ক্যান সব পাস — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **P55/P56-র আর কোনো আচরণ বদলানো হয়নি — ইচ্ছা করেই।** এটা শুধু বিল্ড-ফিক্স: একটা ভেরিয়েবল ঘোষণার প্যাটার্ন বদলানো হয়েছে, হুকের লজিক/লগিং একই আছে। নতুন ডায়াগনস্টিক নেই, GMS নেই, core_siblings ফিক্স নেই, vcam ফিক্স নেই।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #33-তে toast-এর মুহূর্তে `Toast.show` লাইন + তার আগের DNS/Socket/ConnectivityManager লাইন, Hook Health-এ `net.ConnectivityManager.callbacks` OK, coverage-এ `dns=N > 0`।

## Patch 59-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + Diagnostics #36।** মার্কার, brace balance, দুই-ধাপ/null-গার্ড/classloader-probe স্ক্যান সব পাস — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **কোন প্যাকেজের getPackageInfo null ফেরে, তা এখনো জানা নেই — পরের এক্সপোর্টে জানা যাবে।** P59 শুধু null-টা ধরে (ডায়াগনস্টিক + graceful bind-fail); কেন null (প্যাকেজ ভার্চুয়াল ইউজারে নেই? রেস? PM-এর বাগ?) — তার উত্তর HookAudit-এর package নাম দেখে মিলবে।
- **GMS onException / null-check ডায়াগনস্টিক — এই প্যাচেও নেই (deferred)।** GMS এখন বন্ধ; toast-ই সমস্যা — GMS null-Application রহস্যের ডায়াগনস্টিক পরের প্যাচের প্রার্থী।
- **native prefix-match লজিক বদলানো হয়নি।** ফিক্সটা শুধু দুই ধাপে চেক আর বসানো আলাদা করা — native রুল আর IOCore TrieTree আগের মতোই prefix-ম্যাচ করে; prefix-ম্যাচ নিজে বদলালে অন্য redirect-এ প্রভাব পড়ত।
- **MITM / TLS interception নেই।** লগইন request-এর ভেতরটা (payload) এখনো অদেখা — কখনো লগ হয় না: query value, header, body, টোকেন, কুকি, পাসওয়ার্ড।
- **Machat toast-এর টেক্সট ধরা হয়নি এই প্যাচে।** Machat কাস্টম view দিয়ে toast বানায় (makeText/setText কিছুই ডাকে না) — টেক্সটটা স্ক্রিনশটেই জানা, তাই setView হুক যোগ করা হয়নি।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #36-তে Chamet-এ :356 FATAL নেই + HookAudit-এ null প্যাকেজের নাম, CPU summary `cpus=8 files=48 skipped=0 failed=0`, PROFILE FAKE CHECK-এ `core_siblings_list` PROFILE ("0"), callbacks ERROR লাইনে classloader chain + control ফল।

## Patch 58-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া Diagnostics #34।** মার্কার, brace balance, setText/core_siblings_list/callbacks-ধাপ স্ক্যান সব পাস — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **GMS onException / null-check ডায়াগনস্টিক — এই প্যাচেও নেই (deferred)।** GMS এখন বন্ধ, toast-ই সমস্যা — GMS null-Application রহস্যের ডায়াগনস্টিক পরের প্যাচের প্রার্থী।
- **core_siblings-এর native prefix-match লজিক বদলানো হয়নি।** ফিক্সটা শুধু _list ফাইল যোগ করা — native রুল আগের মতোই prefix-ম্যাচ করে target বানায়; এখন target ফাইলটা ডিস্কে থাকে বলে ENOENT যাবে। prefix-ম্যাচ নিজে বদলালে অন্য redirect-এ প্রভাব পড়ত।
- **MITM / TLS interception নেই।** লগইন request-এর ভেতরটা (payload) এখনো অদেখা — কখনো লগ হয় না: query value, header, body, টোকেন, কুকি, পাসওয়ার্ড। Hostname + IP + host:port + validated flag + toast টেক্সট — এই সীমাটুকুই মাপা হয়। Toast.setText-এ শুধু toast-এর টেক্সটই লগ হয়।
- **NetworkCallback wrap করা হয়নি — ইচ্ছা করেই।** Callback wrap করলে unregister মিলত না — আচরণ বদলাত। শুধু registration-এর ঘটনা আর ফেল-ধাপ লগ হয়।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #34-তে Live Trace-এ `Toast.setText` লাইনে toast-এর আসল টেক্সট, PROFILE FAKE CHECK-এ `core_siblings_list` PROFILE ("0"), Hook audit-এ CPU summary `cpus=8 files=48 skipped=0 failed=0`, Live Trace-এ core_siblings_list-এর NATIVE-ERROR ENOENT আর নেই, Hook Health-এ `net.Toast.setText` OK আর callbacks SKIPPED হলে ERROR লাইনে ধাপের নাম।

## Patch 60-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + Diagnostics #36।** মার্কার, brace balance, ro.* key / header-অনুপস্থিতি / null-গার্ড / newResult স্ক্যান সব পাস — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **রিভিউয়ের বাকি ফলাফল (R5, R7–R32) এই প্যাচে নেই — সারিবদ্ধ, পরের প্রার্থী।** HookHealth re-seed (R5), com.clonelab.app পাথ (R7), enableRedirect-এর swallowed NPE (R8), void native install-এ OK (R9), aggregate wrapper-এ OK (R10), VPN লিক (R11), native নেটওয়ার্ক রিডে আসল মান (R12), Java shortest-prefix বনাম native first-match (R13), PID 22778-এর নীরব থামা (R14), createService-এ serviceInfo চেক (R15 — P60-তে শুধু R6-র সাইটগুলো গার্ড করা হয়েছে), R16–R32 — কোনোটাই এই প্যাচের scope নয়।
- **Machat toast-এর trigger প্রমাণ নয়।** P60 toast-এর সবচেয়ে সম্ভাব্য ফিডটা সরিয়েছে (ro.* অমিল + CloneLab হেডার) — কিন্তু সিদ্ধান্ত Machat-এর বন্ধ SDK-এর ভেতরে; toast থামবে কিনা #36-তেই জানা যাবে। toast-এর টেক্সট ধরার setView হুকও যোগ করা হয়নি (টেক্সট স্ক্রিনশটেই জানা)।
- **GMS onException / null-check ডায়াগনস্টিক — এই প্যাচেও নেই (deferred)।** GMS এখন বন্ধ; toast-ই সমস্যা।
- **MITM / TLS interception নেই।** লগইন request-এর ভেতরটা (payload) এখনো অদেখা — কখনো লগ হয় না: query value, header, body, টোকেন, কুকি, পাসওয়ার্ড।
- **ro.product.board / ro.product.cpu.abi ফেক করা হয়নি — ইচ্ছা করেই।** এগুলো framework/native কোডের ওপর নির্ভরশীল হার্ডওয়্যার ডেটা, আলাদাভাবে per-phone পরিচয় নয়; P60-র scope-এ ছিল না।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; #36-তে PERSONA CHECK-এ `ro.* version` MATCH (মোট 19/19), PROFILE FAKE CHECK-এ build.prop-এ CloneLab হেডার নেই, Chamet-এ :356/:361/:372 FATAL নেই, Machat লগইনে toast আসে কিনা তার ফল।

## Patch 61-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** মার্কার, brace balance, LiveTrace HEADER-এ apostrophe-অনুপস্থিতি স্ক্যান সব পাস — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)। বিশেষ করে নতুন জিনিসগুলো (JNI `installMakoGateHook` রেজিস্ট্রেশন, MakoGateHook.cpp/.h, watcher থ্রেড, ৬টা Dart intercept) বিল্ডেই প্রথমবার প্রমাণ হবে।
- **আগের অননুমোদিত P61 আইটেমগুলো এই প্যাচে নেই — ইচ্ছা করেই।** Classloader-probe short lines, R13 longest-prefix, R5 HookHealth re-seed — কোনোটাই অন্তর্ভুক্ত নয়; এগুলো আলাদা প্রার্থী, এই প্যাচের scope নয়।
- **toast-এর কোনো ফিক্স নেই — শুধু মাপা।** এটা measurement-only প্যাচ: মোড জানা গেলেই (PROCEED-COLLAPSE / GATE-1 / BUSINESS-STATUS / CATCH-ALL) ফিক্সের সিদ্ধান্ত হবে, পরের প্যাচে। toast থামবে কিনা এই প্যাচে আশা করা যায় না।
- **MITM / TLS interception নেই।** লগইন request-এর ভেতরটা (payload) এখনো অদেখা — কখনো লগ হয় না: query value, header, body, টোকেন, কুকি, পাসওয়ার্ড। শুধু কোন গেট-মোড ফায়ার করেছে, সেটুকুই মাপা হয়।
- **Frida/gadget পথ নেই — ব্যবহারকারীর PC নেই বলে, আর এই প্যাচেই সেই পথ অপ্রয়োজনীয় হয়ে গেছে।** Frida split APK (166 MB) Drive-এ তোলা আছে, কিন্তু Patch 61-র native হুক একই জায়গা (Dart গেট) ক্লোন প্রসেসের ভেতর থেকেই ধরে — gadget/PC/adb ছাড়াই। Split APK-টা আর ইনস্টল করার দরকার নেই।
- **MicroG/GAID টেস্ট এই প্যাচের অংশ নয়।** ওটা ব্যবহারকারীর আলাদা ফোন-পরীক্ষা (MicroG CloneLab-র ভেতরে ইনস্টল করে GAID চেক + লগইন টেস্ট) — এই প্যাচের কোডের সঙ্গে সম্পর্ক নেই।
- **Mako আপডেট হলে libapp.so বদলে যাবে — তখন BuildID/snapshot যাচাই হুক বসাবে না, লগ লাইন লিখে ছেড়ে দেবে।** এটা by design, বাগ নয় — ভুল বিল্ডে ভুল অফসেটে হুক বসানো বিপজ্জনক। নতুন Mako ভার্সনে নতুন অফসেট + BuildID লাগবে (নতুন প্যাচ)।
- **vcam provider UID-চেক ফিক্স এখনো নেই।** Patch 61-র scope নয়; আলাদা প্যাচের প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; toast-এর পরপরই নেওয়া এক্সপোর্টে Live Trace-এ `[MAKO-GATE]` throw-সাইট লাইন (মোড), Hook Health-এ `mako.Gate.install` OK + `mako.Gate.libapp` / `mako.Gate.hooks`-এর status/reason, অন্য অ্যাপে তিনটেই SKIPPED।

## Patch 63-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** xdl-র suffix-match `xdl.c` থেকে পড়ে যাচাই করা হয়েছে (`xdl_find_iterate_cb`: `xdl_util_ends_with(info->dlpi_name, filename)`; `XDL_DEFAULT` = 0x00 মানে find-only, force-load নয়), আর diff দেখিয়েছে শুধু poll-loop ব্লক + তিনটে cap (ring ২০০০→৫০০০, এক্সপোর্ট ৫০০→৫০০০, native cap ২০০০→৫০০০) বদলেছে — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **toast-এর কোনো ফিক্স নেই — শুধু মাপা।** Patch 63 শুধু P62-র watcher lookup সারায়; গেটের মোড-লগিং P61-র মতোই। মোড জানা গেলেই ফিক্সের সিদ্ধান্ত হবে, পরের প্যাচে।
- **MITM / TLS interception নেই।** লগইন request-এর ভেতরটা (payload) এখনো অদেখা — কখনো লগ হয় না: query value, header, body, টোকেন, কুকি, পাসওয়ার্ড। শুধু কোন গেট-মোড ফায়ার করেছে, সেটুকুই মাপা হয়।
- **Mako আপডেট হলে libapp.so বদলে যাবে — তখন BuildID/snapshot যাচাই হুক বসাবে না, লগ লাইন লিখে ছেড়ে দেবে।** এটা by design, বাগ নয় — ভুল বিল্ডে ভুল অফসেটে হুক বসানো বিপজ্জনক।
- **vcam provider UID-চেক ফিক্স এখনো নেই।** Patch 63-র scope নয়; আলাদা প্যাচের প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; toast-এর পরপরই নেওয়া এক্সপোর্টে Hook Health-এ `mako.Gate.libapp` আর SKIPPED নয় (OK বা FAILED, reason-সহ), Live Trace-এ `[MAKO-GATE]` throw-সাইট লাইন (মোড) + ৫০০-র বেশি লাইন থাকলে ৫০০০-লাইন cap কাজ করছে, অন্য অ্যাপে তিনটেই SKIPPED।

## Patch 62-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** xdl API-র প্রতিটা বিবরণ xdl.h/xdl.c থেকে পড়ে যাচাই করা হয়েছে (XDL_DEFAULT = 0x00, XDL_DI_DLINFO = 1, xdl_info 0 = success / -1 = failure, dli_fbase = load_bias, dli_fname = pathname), আর diff দেখিয়েছে শুধু dlinfo→xdl ব্লকটাই বদলেছে — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **toast-এর কোনো ফিক্স নেই — শুধু মাপা।** Patch 62 শুধু P61-র বিল্ড-এরর সারায়; গেটের মোড-লগিং P61-র মতোই। মোড জানা গেলেই ফিক্সের সিদ্ধান্ত হবে, পরের প্যাচে।
- **আগের অননুমোদিত P61 আইটেমগুলো (classloader-probe short lines, R13 longest-prefix, R5 HookHealth) এই প্যাচেও নেই।**
- **MITM / TLS interception নেই।** লগইন request-এর ভেতরটা (payload) এখনো অদেখা — কখনো লগ হয় না: query value, header, body, টোকেন, কুকি, পাসওয়ার্ড। শুধু কোন গেট-মোড ফায়ার করেছে, সেটুকুই মাপা হয়।
- **Mako আপডেট হলে libapp.so বদলে যাবে — তখন BuildID/snapshot যাচাই হুক বসাবে না, লগ লাইন লিখে ছেড়ে দেবে।** এটা by design, বাগ নয় — ভুল বিল্ডে ভুল অফসেটে হুক বসানো বিপজ্জনক।
- **vcam provider UID-চেক ফিক্স এখনো নেই।** Patch 62-র scope নয়; আলাদা প্যাচের প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; toast-এর পরপরই নেওয়া এক্সপোর্টে Live Trace-এ `[MAKO-GATE]` throw-সাইট লাইন (মোড), Hook Health-এ `mako.Gate.install` OK + `mako.Gate.libapp` / `mako.Gate.hooks`-এর status/reason, অন্য অ্যাপে তিনটেই SKIPPED।

## Patch 78-এ নেই (2026-12-05)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako খুলে লগইন স্ক্রিন পর্যন্ত যাওয়া + fresh Diagnostics এক্সপোর্ট।** এই VM-এ JDK/Android SDK/NDK নেই। "ফিক্স কাজ করে" দাবি করা হয়নি — দাবি শুধু "কোড লেখা, স্ক্যান করা, zip যাচাই করা"। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **H1 (createSync throw) ফোন-প্রমাণ ছাড়া নিশ্চিত নয় — শুধু mechanism-টা প্রমাণিত।** যা প্রমাণিত: (1) call-টা synchronous createSync (Blutter asm), (2) fstatat64/lstat64 slot libflutter-এ পড়েনি (patchlib + readelf, ফোনের আসল libflutter.so), (3) guard-টা ভুল টেবিলের সাইজ ব্যবহার করত (কোড-পড়া), (4) wrapper-গুলো redirect করে (কোড-পড়া), (5) mkdirat ফিরেছে (দুটো JNI round-trip)। যা প্রমাণিত নয়: createSync আসলেই throw করেছিল কিনা — সেটা শুধু P78 export-ই বলবে (GSTOR-CREATE-RET ফায়ার + লগইন স্ক্রিন = হ্যাঁ, ফিক্স কাজ করেছে; CREATE-RET না ফায়ার করলে H1 ভুল বা ফিক্স বসেনি — তখন fstatat64 লাইনের errno-ই পরের সাক্ষী)।
- **dynSymCount-র layout ধারণা (`.dynsym` `.dynstr`-এর আগে থাকে) সব lib-এর জন্য যাচাই করা হয়নি — শুধু libflutter-এ।** ধারণা ভুল হলে (strtab ≤ symtab) layout বাদ পড়ে, GNU-hash/DT_HASH পথ নেয় — GNU-hash walk trailing undefined symbol কয়েকটা undercount করতে পারে (hash-এ ওরা থাকে না)। libflutter-এ walk exact (553 == 553)। কোনো lib-এ তিনটে উৎসই ব্যর্থ হলে count 0 হয় আর পুরোনো strsz guard-ই থাকে (P77-র আচরণ, খারাপ নয় — কিন্তু ওই lib-এর high-index symbol আবার skip হবে, নীরবে)। Corrupt `.dynamic` (মিথ্যা hash header) পড়লে এখনো fault হতে পারে — আগের কোডেও একই শ্রেণির ঝুঁকি ছিল, এই প্যাচে signal guard যোগ করা হয়নি।
- **৪ MB RELA cap অপরিবর্তিত।** `scan()`-এ `totalBytes > 4 MB` হলে ওই relocation table-টাই skip হয় — libflutter-র RELASZ 790,104 byte, তাই এখানে প্রযোজ্য নয়; কিন্তু কোনো বড় lib-এর .rela.dyn ৪ MB ছাড়ালে তার slot কখনো বসবে না, আর `upsertPatched` তাকে sentinelGot=0 দিয়ে cache করে ফেলবে (rescan-এও skip)। এই প্যাচে cap বাড়ানো হয়নি — অপ্রমাণিত lib-এর জন্য আচরণ বদলানো ঝুঁকি মনে হয়েছে।
- **Sentinel cache-এর আচরণ বদলানো হয়নি।** একবার scan হওয়া lib rescan-এ skip হয় (sentinel GOT slot এখনো hook-এর দিকে তাকিয়ে থাকলে)। P78-র fresh process-এ প্রথম scan-ই সব symbol বসায়, তাই এটা সমস্যা নয় — কিন্তু কোনো lib-এর scan মাঝপথে abort করলে (৪ MB cap বা dyn==nullptr) ওই lib আংশিক patch-সহ cache হয়ে যেতে পারে; সেটা এই প্যাচের scope নয়।
- **openat64 / stat64 libflutter import করে না — LP64 alias-যুক্তি ফোন-যাচাই ছাড়া।** Dart-এর `openat64` কল libflutter-এ `openat` (index 181, guard পাস) দিয়ে যায় বলে ধরা হয়েছে — NDK header-এ LP64-তে openat64 → openat alias হয়। ফোনের `NativeIO.openat-entry` / `NativeIO.openat` লাইন (base.gs পথে) এটা নিশ্চিত করবে; না এলে পরের প্যাচে `__openat` পথ দেখতে হবে। `stat64`-ও import নেই — এই chain-এ দরকার নেই।
- **fstatat64 trace শুধু data পথে।** Redirected non-data পথ (যেমন /proc) আগের মতো `traceSensitivePath` দিয়েই দেখা যায়; `/data/user/` বা `/data/data/`-র বাইরে কোনো redirect rule-র fstatat64 এই নতুন লাইনে আসবে না। `NativeIO.openat-entry`-ও একই সীমা (dirfd-relative পথ resolve ব্যর্থ হলে entry লাইন আসে না — Dart এখানে absolute পথ দেয়)।
- **LiveTrace-র synchronous file I/O (appendToFile open/write/close, IO thread-এ) সারানো হয়নি।** Worker B-র latent আইটেমগুলোর মধ্যে শুধু দুটো ছোট + নিরাপদ ফিক্স করা হয়েছে (relocate_rule lock, addIORule leak)। File I/O-টা async করা বড় rework — ঝুঁকি/লাভ এই প্যাচে নেওয়া হয়নি।
- **IO mutex শুধু C++ list-টাকে গার্ড করে।** Java-side IOCore TrieTree (redirect rule-র Java কপি) এই lock-এর বাইরে — ওটা আলাদা thread-safety মডেল, এই প্যাচে ছোঁয়া হয়নি। `addIORule` leak-ফিক্স ধরে নিয়েছে `IO::addRule` string copy করে — যাচাই করা হয়েছে (`IO.cpp`-তে `std::string` assignment)।
- **P76-র NOT_DONE-র একটা প্রশ্নের উত্তর এখন ফোনে মিলবে, এখনো মেলেনি:** "Dart-এর `Exists()` কোন symbol ডাকে" — P78-র `NativeIO.fstatat64` লাইন (data পথে, result + errno-সহ) সেটা সরাসরি দেখাবে। Export না আসা পর্যন্ত ওটা অপ্রমাণিতই থাকে।
- বাকি সব P77/P76/P73-র NOT_DONE-ই বহাল (maps/libblackbox.so CANNOT, public IP CANNOT, ApplicationInfo.dataDir এখনো real, `java.io.File.getFreeSpace()` / `getTotalSpace()` / `getUsableSpace()` এখনো আসল host totals, statfs/fstatfs/fstatvfs হুক হয়নি, Firebase `getToken()` যাচাই হয়নি, vcam provider UID-চেক ফিক্স নেই, xCam HALTED, Dart HttpClient DNS divergence এখনো পরের blocker, Chamet :356 phone proof এখনো বাকি)।

## Patch 77-এ নেই (2026-12-05)
- **এই প্যাচ MEASUREMENT ONLY — black screen-এর কোনো ফিক্স নেই।** শুধু ১০টা marker + mkdir entry trace + per-lib patch লাইন। কোন marker ফায়ার করে সেটা দেখে পরের প্যাচে ফিক্সের সিদ্ধান্ত হবে; এখানে কোনো await, redirect বা fake বদলানো হয়নি।
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে fresh Diagnostics এক্সপোর্ট (marker sequence)।** এই VM-এ JDK/Android SDK/NDK নেই। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **GSTOR-DIR-OK ঠিকানা সংশোধন:** ব্রিফের 0x6a45c8 ব্যবহার করা হয়নি — ওটা `bl AwaitStub` নিজেই (await ENTER-এ ফায়ার করত, ফেরার পরে নয়)। Return site 0x6a45cc ব্যবহার করা হয়েছে (P71 UID-AWAIT নজির)। কোনো marker drop করা হয়নি — ১০টার ১০টাই asm-যাচাই করা।
- **Install split — ব্রিফের "31 → 41 সব জায়গায়" নির্দেশ থেকে সরে আসা:** 10 s delay রেখে 41-count করলে ১০টা মার্কারই মৃত কোড হতো (main() verify-র ~০.৬ সেকেন্ড পরে চলে)। তাই ১০টা marker verify-র পরপরই বসে, ৩১টা gate হুক আগের মতো 10 s পরে — count আলাদা (10/10 + 31/31)। Early install P63-র install-timing প্রশ্নটা আবার তোলে — P77-তে splash-এ hang হলে early install-ই প্রথম সন্দেহভাজন।
- **Race caveat:** না-ফায়ার করা marker নির্ণায়ক শুধু তখনই, যখন "10/10 startup markers installed" লাইনের timestamp main()-এর run-এর আগে। Install দেরিতে পড়লে আগের marker-এর অনুপস্থিতি কিছুই প্রমাণ করে না। Poll 500 ms → 100 ms করা হয়েছে race ছোট করতে — কিন্তু ০.৬ সেকেন্ডের window-টা পুরোপুরি নির্মূল করা যায়নি; ধীর/cold-start ফোনে window বড়, দ্রুত ফোনে ছোট।
- **Per-lib patch লাইন ALOGD দিয়ে নয়, LiveTrace দিয়ে:** #28-এ একটাও `NativeIOHook:` logcat লাইন নেই — ALOGD export-এ পৌঁছাত না। তাই `NativeIO.patchlib` LiveTrace লাইন ব্যবহার করা হয়েছে।
- **HookHealth marker row-গুলো শুধু প্রথম fire-এ লেখা হয়।** Marker কখনো না ফায়ার করলে row "not attempted yet"-ই থাকে — সেটা ইচ্ছাকৃত (অনুপস্থিতিই diagnosis), কিন্তু LiveTrace ring-এ marker লাইন fold হয়ে গেলে শুধু HookHealth-ই ভরসা।
- বাকি সব P76/P73-র NOT_DONE-ই বহাল (maps/libblackbox.so CANNOT, public IP CANNOT, ApplicationInfo.dataDir এখনো real, `java.io.File.getFreeSpace()` / `getTotalSpace()` / `getUsableSpace()` এখনো আসল host totals, statfs/fstatfs/fstatvfs হুক হয়নি, Firebase `getToken()` যাচাই হয়নি, vcam provider UID-চেক ফিক্স নেই, xCam HALTED, Dart HttpClient DNS divergence এখনো পরের blocker, Chamet :356 phone proof এখনো বাকি)।

## Patch 76-এ নেই (2026-12-05)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako খুলে login screen পর্যন্ত যাওয়া + fresh Diagnostics এক্সপোর্ট।** Mako black screen সারে কিনা, তা কোড-পড়া দিয়ে প্রমাণ করা যায় না — দাবি শুধু "কোড লেখা, স্ক্যান করা, zip যাচাই করা", "কাজ করে" নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **dlopen trigger-টা libflutter-র load ধরে — এটা কোড + পুরোনো export-এর প্রমাণ, ফোনে সরাসরি প্রমাণ নয়।** #48-এ লগইনের সময় installs 13→20 বেড়েছে (dlopen-triggered rescan-ই একমাত্র ব্যাখ্যা) আর `System.loadLibrary` পথ libflutter-র জন্যও একই — কিন্তু libflutter-র load-টা যে patched slot দিয়ে গেছে, তা পরের logcat-এ নতুন ALOGD লাইন (`NativeIOHook: android_dlopen_ext ...flutter... -> rescan`) দেখেই নিশ্চিত হবে। ওই লাইন না থাকলে trigger-তত্ত্ব ভুল, আর তখন MakoGate watcher-এ rescan যোগ করতে হবে।
- **MakoGate watcher-এ rescan যোগ করা হয়নি।** উপরের প্রমাণ যথেষ্ট মনে হয়েছে বলে defense-in-depth বাদ দেওয়া হয়েছে — ভুল প্রমাণিত হলে পরের প্যাচে যোগ করতে হবে (watcherMain-এ `xdl_open` সফল হওয়ার ঠিক পরে, 10 s sleep-এর আগে)।
- **Dart-এর `Exists()` কোন symbol ডাকে, তা ফোনে যাচাই হয়নি — শুধু readelf + কোড-পড়া।** libflutter `fstatat64` import করে (plain `fstatat` নয়), আর `fstatat64` redirect করে — এটা কোডে যাচাই করা। কিন্তু Dart VM-র `Exists()` আসলে `fstatat64` ডাকে কিনা (নাকি `stat`/`lstat64` দিয়ে), তা ফোনের trace ছাড়া নিশ্চিত নয়। তিনটেই এখন redirect করে, তাই যেটাই ডাকুক ঢাকা আছে — তবে কোনটা আসলে ব্যবহৃত হয়, সেটা export-এর `NativeIO.fstatat64` / `NativeIO.stat` / `NativeIO.lstat64` লাইন দেখে জানা যাবে।
- **Raw syscall `mkdirat` দুই হুককেই bypass করে — সব native হুকের আগের সীমা।** Dart libc `mkdirat` PLT symbol ডাকে (তাই GOT হুক ধরে), কিন্তু হাতে লেখা syscall ধরত না — এই প্যাচে raw-syscall হুক যোগ করা হয়নি (Dobby/bhook vendored নেই)।
- **Java `File.mkdir()` / `mkdirs()`-র fake পথের parent-creation এই প্যাচে নেই।** P72-র Java File হুক শুধু `thisObject`-কে real পথে swap করে; Java-তে fake data dir-এর parent না থাকলে সেখানেও একই ENOENT হতে পারে — তবে Java কলগুলো #27-এ crash-এর পরে এসেছিল, Dart-ই প্রথম ছিল, তাই Java পথ এই প্যাচের scope নয়।
- **Chamet :356 phone proof এখনো বাকি; Dart HttpClient DNS divergence এখনো পরের blocker।** এই প্যাচে DNS-এ কিছু বদলানো হয়নি।
- বাকি সব P75/P73-র NOT_DONE-ই বহাল (maps/libblackbox.so CANNOT, public IP CANNOT, ApplicationInfo.dataDir এখনো real, `java.io.File.getFreeSpace()` / `getTotalSpace()` / `getUsableSpace()` এখনো আসল host totals, statfs/fstatfs/fstatvfs হুক হয়নি, Firebase `getToken()` যাচাই হয়নি, vcam provider UID-চেক ফিক্স নেই, xCam HALTED)।

## Patch 75-এ নেই (2026-12-05)
- **এই ফিক্সটা শুধু native কম্পাইল error-র — P74/P73-র কোনো আচরণ বদলানো হয়নি।** বদলেছে ১টা ফাংশন ডেফিনিশনের জায়গা (anonymous namespace-র ভেতর থেকে global scope-এ); বডি একদম এক।
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako খুলে Diagnostics এক্সপোর্ট।** Build log-এ এই namespace error ছাড়া আর error ছিল না। কিন্তু Java task পেরিয়ে native task-এ পৌঁছনোই এই প্রথম (P73/P74 Java-তে থেমেছিল) — তাই native-এ আরো লুকানো error থাকলে পরের বিল্ডে ধরা পড়বে।
- **শিক্ষা (P74-র মতোই):** C++-এ qualified member ডেফিনিশন (`ClassName::method`) সবসময় ওই class-এর namespace-এ (বা global scope-এ) লিখতে হয় — anonymous namespace-র ভেতরে নয়। পরের প্যাচ থেকে native ফাইলে নতুন member ডেফিনিশন যোগ করলে জায়গাটা হাতে যাচাই করতে হবে।
- বাকি সব P74/P73-র NOT_DONE-ই বহাল (maps CANNOT, public IP CANNOT, dataDir real, File.getFreeSpace real, fstatvfs/statfs হুক হয়নি, getToken যাচাই হয়নি, PersonaConsistency FID লেখা পুরোনো, vcam ফিক্স নেই, xCam HALTED)।

## Patch 74-এ নেই (2026-12-05)
- **এই ফিক্সটা শুধু কম্পাইল error-র — P73-র তিনটে আইটেমে কোনো আচরণ বদলানো হয়নি।** বদলেছে ৩টা লাইন (১টা import মুছে, ২টা `CursorFactory.class` → `SQLiteDatabase.CursorFactory.class`)।
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako খুলে Diagnostics এক্সপোর্ট।** Build log-এ এই ৩টা ছাড়া আর error ছিল না, আর Kotlin ফাইলের cross-reference (FID/common-packages method, layout ID, strings) হাতে যাচাই করা হয়েছে — কিন্তু Kotlin কম্পাইল এখনো হয়নি (বিল্ড Java task-এ থেমেছিল), তাই Kotlin-এ লুকানো error থাকলে পরের বিল্ডে ধরা পড়বে।
- **Parse-check কম্পাইল-check নয় — শিক্ষা।** P72/P73-তে Java parse ঠিক ছিল, কিন্তু ভুল import শুধু কম্পাইলে ধরা পড়ে। পরের প্যাচ থেকে সব import-এর symbol হাতে যাচাই করতে হবে (nested class-এর ক্ষেত্রে enclosing class দিয়ে লিখতে হবে)।
- বাকি সব P73-র NOT_DONE-ই বহাল (maps CANNOT, public IP CANNOT, dataDir real, File.getFreeSpace real, fstatvfs/statfs হুক হয়নি, getToken যাচাই হয়নি, PersonaConsistency FID লেখা পুরোনো, vcam ফিক্স নেই, xCam HALTED)।

## Patch 73-এ নেই (2026-12-05)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako খুলে Diagnostics এক্সপোর্ট।** তিনটে আইটেম (FID stored-value, StatFs Java হুক + randomized free, common-packages) — কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)। Native jitter গণিত g++ harness-এ ২০০,০০০ read-এ পরীক্ষা করা হয়েছে (total সবসময় exact, free ±1%-এর ভেতরে, ২০০,০০০/২০০,০০০ বার নতুন মান) — কিন্তু সেটা harness, ফোন নয়।
- **`/proc/self/maps` লুকানো যায় না — CANNOT (সত্যিই অসম্ভব)।** libblackbox.so maps-এ দেখা যাবেই (P72-র মতোই)।
- **public IP লুকানো যায় না — CANNOT (VPN/proxy ছাড়া অসম্ভব)।**
- **ApplicationInfo.dataDir (আর deviceProtectedDataDir / credential*DataDir / nativeLibraryDir / sourceDir) এখনো real পথ দেখায় — জানা gap (P72-র মতোই)।**
- **`java.io.File.getFreeSpace()` / `getTotalSpace()` / `getUsableSpace()` এখনো আসল host totals ফেরত দেয় — জানা gap।** P72-র File হুক শুধু `thisObject`-কে real পথে swap করে, ফেরত মান fake করে না; আর ওই পথ libjavacore-র `UnixFileSystem.getSpace0` দিয়ে যায় — `Os.statvfs` বা GOT-patched `statvfs` নয়। তাই অ্যাপ `new File(...).getFreeSpace()` ডাকলে real মান পায়, আর `StatFs` ডাকলে fake মান — দুটো মিলবে না। পরের প্যাচের প্রার্থী (afterCall-এ ফেরত মান বদলানো)।
- **`Os.fstatvfs(fd)` / native `fstatvfs` / `statfs` / `fstatvfs64` এখনো হুক করা হয়নি — P72-র gap-ই আছে।** fd-based, path নেই বলে scope করা যায় না।
- **Java আর native-র jitter আলাদা প্রতি read-এ — cross-side free সর্বোচ্চ ~2% তফাত হতে পারে।** Brief-এর "একই jitter range" মেনে নেওয়া হয়েছে; খুব tight threshold-এ মেলালে অ্যাপ ধরতে পারে। Shared per-second jitter epoch বানানো হয়নি (প্রতি read-এ JNI call লাগত)।
- **Raw-syscall `statvfs` দুই হুককেই bypass করে — সব native হুকের আগের সীমা।**
- **P54-র unconditional catch-all এখন list-gated — তালিকায় নেই এমন package আবার null/-1 ফেরে।** এটা brief-এর নির্দেশ (সিদ্ধান্ত ৫: common package-র বদলে null নয়) — কিন্তু P54-র "কিছুই EMPTY রাখা যাবে না" নিয়মের উল্টো: unlisted package-এ getPackageInfo null ফেরে, এমনকি clone-র নিজের package-ও যদি flag-0 virtual lookup miss করে (P54-র belt-and-braces আর নেই)। Virtual lookup-ই নিজের package-র প্রধান পথ।
- **Common-packages fake শুধু query-only — launch করা যায় না।** তালিকার package আসলে install করা নয়: কোনো APK নেই, activity/service/provider নেই, `ResolveContentProvider` ওদের authority-তে null ফেরে। `getInstalledPackages`/`getInstalledApplications` enumeration-এও ওরা নেই (getPackageInfo-তে "installed" কিন্তু তালিকায় নেই)।
- **খালি common-packages তালিকা বলা যায় না।** blank সবসময় built-in default ২২-এ ফেরে; host pass-through তালিকার ওপরে জেতে (যে package তালিকায়ও আছে আবার host-apps.conf-এও আছে, তার real host record ফেরে)। দুটো package-র fake uid hash collision-এ এক হতে পারে (mod 40000) — query-only fake-এ ক্ষতিকর নয়।
- **Firebase `getToken()` chaining + backend acceptance এখনো যাচাই হয়নি।** FID হুক শুধু `getId()` ফেরে; FCM token-এর chain আর Firebase backend নতুন FID মেনে নেয় কিনা, ফোনে যাচাই বাকি।
- **`PersonaConsistency.java`-র FID লেখা এখনো পুরোনো (P72 থেকে)।** "Firebase ID: no hook exists; every user reports the same host value" — P72 থেকেই ভুল, এই প্যাচে ঠিক করা হয়নি; পরের প্যাচের প্রার্থী।
- **FID regenerate শুধু profile screen দিয়ে save করলে restart-এর পর টেকে।** `regenerateFirebaseId()` নিজে process-local; country re-pick-এ খালি FID থাকলে `fillEmptyIdentityFields` নতুন generate করে (derived থেকে stored-এ একমুখী বদল)।
- **vcam provider UID-চেক ফিক্স এখনো নেই।** Patch 73-র scope নয়; আলাদা প্যাচের প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; Mako খোলে; Hook Health-এ `fake.FirebaseId` / `fake.StatFsHook` / `fake.CommonPackages` OK; Live Trace-এ `Patch73.StatFs` install + per-call লাইন, `Patch73.CommonPackages` লাইন; FID regenerate করলে `Patch72.Firebase` লাইনের প্রথম ৮ অক্ষর বদলায়; দুবার storage পড়লে free-র মান আলাদা হয় আর Java/native total মেলে; Mako-তে chrome/whatsapp-র fake PackageInfo আসে।

## Patch 72-এ নেই (2026-12-05)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako splash পেরিয়ে খোলা (crash ছাড়া) + fresh Diagnostics এক্সপোর্ট।** ৫টা নতুন আইটেম (data path, Firebase ID, statvfs, R25, R28) — কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **`/proc/self/maps` লুকানো যায় না — CANNOT (সত্যিই অসম্ভব)।** libblackbox.so maps-এ দেখা যাবেই; fake maps বানালে xhook-এর নিজের ELF parsing ভেঙে যায় আর kernel-এর VMA list মুহূর্তে পুরোনো হয়ে যায়। এই প্যাচে চেষ্টাই করা হয়নি।
- **public IP লুকানো যায় না — CANNOT (VPN/proxy ছাড়া অসম্ভব)।** এই প্যাচে চেষ্টাই করা হয়নি।
- **ApplicationInfo.dataDir (আর deviceProtectedDataDir / credential*DataDir / nativeLibraryDir / sourceDir) এখনো real পথ দেখায় — জানা gap।** field read Pine দিয়ে হুক করা যায় না; dataDir বদলানো হয়নি কারণ IOCore.enableRedirect ওটাকেই redirect target হিসেবে ব্যবহার করে আর framework ওটা থেকে mDataDir বানায় — বদলালে BlackBox-র নিজের file access ভাঙত। Context getter-ই একমাত্র পথ।
- **Java `android.os.StatFs` এখনো host totals দেখায় — জানা gap।** StatFs /apex libcore-এর `Linux.statvfs` ডাকে, GOT patcher ওই lib দেখে না। শুধু native .so caller-রাই fake totals পায়।
- **`statfs` / `fstatfs` / `fstatvfs` / `fstatvfs64` হুক করা হয়নি — জানা gap।** statfs আলাদা struct (আলাদা fill লাগবে); fstatvfs/fstatvfs64-এ শুধু fd থাকে, পথ নেই — scope আলাদা করা যায় না, global fake করলে /system-এর totals-ও বদলে যেত।
- **Firebase FID: `getToken()` chaining আর backend acceptance যাচাই হয়নি।** fake FID token registration-এ যায় কিনা (dex থেকে প্রমাণ হয়নি), আর সার্ভার synthetic `cdef`-prefixed FID মেনে নেয় কিনা (হুক ওই ID দিয়ে কখনো register করে না) — দুটোই ফোন-প্রমাণ ছাড়া অজানা। **NOT_DONE.md লাইন ১৯৮-র পুরোনো সিদ্ধান্ত (FID fake না করা) এই প্যাচে বদলানো হয়েছে** — ব্যবহারকারীর Patch 72 অনুমোদন অনুযায়ী; ওই লাইনটা এখন stale, পরের প্যাচে আপডেট করতে হবে।
- **R28 early-window probe নেই।** fake UID cache initProcess-এ বসে, কিন্তু ProfileFakeCheck bind-এ চলে (window বন্ধ হওয়ার পরে) — window-র ভেতরে কেউ real UID দেখেছে কিনা, তার কোনো diagnostic probe নেই।
- **ResolveContentProvider → null সবচেয়ে কম-প্রমাণিত R25 বদল।** virtual miss-এ null ফেরানো host invoke বাদ দেয় — কোনো অ্যাপ content provider resolve-এ host-র ওপর নির্ভর করলে সেটা ভাঙতে পারে; ফোনে দেখতে হবে।
- **user > 0-এ R28 appId বনাম full-UID trade-off।** appId নেওয়া হয়েছে যাতে Process.myUid() আর ApplicationInfo.uid-এর সঙ্গে মেলে; full per-user UID (`BUserHandle.getUid(userId, appId)`) হলে user > 0-এ ApplicationInfo.uid-এর সঙ্গে মিলত না — এক লাইনে বদলানো যায় (`sFakeUid = BUserHandle.getUid(appConfig.userId, appConfig.buid)`), কিন্তু সেটা এই প্যাচে করা হয়নি।
- **Dart HttpClient DNS divergence — পরের blocker, এই প্যাচে নেই।** ping request-গুলো (`https://api.<hash>.com/vchat/ping`, `_pingDio`, interceptor ছাড়া) Dart-এ `SocketException: Failed host lookup` দেয়, অথচ native getaddrinfo একই host resolve করে।
- **vcam provider UID-চেক ফিক্স এখনো নেই।** Patch 72-র scope নয়; আলাদা প্যাচের প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; Mako splash পেরিয়ে লগইন স্ক্রিনে যায়, কোনো crash নেই; Hook Health-এ ২৬টা `fake.DataPath.*` OK + `fake.FirebaseHook` OK + `native.NativeIOHook.statvfs` OK; Live Trace-এ `Patch72.DataPath` লাইন (`fake=/data/user/0/<pkg>`) + `Patch72.Firebase` লাইন (শুধু ৮ অক্ষর) + `NativeIO.statvfs` লাইন (`total=128GiB`) + `BActivityThread.initProcess` FAKE `fakeUid=<uid>` লাইন।

## Patch 71-এ নেই (2026-12-05)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako splash পেরিয়ে খোলা (crash ছাড়া) + লগইন attempt-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** GAID Pine হুক + ৬টা নতুন entry-only মার্কার — কোড/dex/asm-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **GAID হুকের ফোন-প্রমাণ বাকি।** `Pine.hook(getId, MethodReplacement.returnConstant(info))` আর guest-loader resolution কোড-পড়া যাচাই — ফোনে `fake.GaidHook` OK + `Patch71.Gaid` লাইন + login success-ই প্রমাণ। হুক FAILED হলে ফোনের লাইনেই কারণ থাকবে (Hook Health reason + Slog + HookAudit ERROR)।
- **catch ব্লক (0xeb86a0) এখনো hypothesis — ফোনে CATCH লাইনই সিদ্ধান্ত দেবে।** 0xeb86a0 ব্লকের আকৃতি handler-এর মতো (asm-পড়া প্রমাণ), কিন্তু ফোন-প্রমাণ নয়। CATCH ফায়ার করলে hypothesis সত্য; NEXT ফায়ার করে CATCH ×0 হলে hypothesis মরে — তখন NEXT-এর ব্যাখ্যা আবার খুলবে।
- **Patch 70-র try/catch "বাতিল" দাবি এই প্যাচে সংশোধন করা হয়েছে — P70-র রিপোর্টে ওই দাবি আর বৈধ নয়।** Blutter exception table ছাপে না, তাই "catch নেই" asm থেকে প্রমাণ করা যায়নি; 0xeb86a0 ব্লকই তার বিপরীত প্রমাণ। এই সংশোধন MakoGateHook.cpp header, MakoGateHook.h, LiveTrace.java HEADER তিন জায়গায় লেখা হয়েছে।
- **Worker C-র audit রিপোর্ট নেই (gap, সৎভাবে)।** Patch 71 audit-এর dependencies/config/toolchain + Xposed/hook architecture অংশের worker-র রিপোর্ট safety classifier সরিয়ে দিয়েছে — ওই অংশের কোনো usable রিপোর্ট নেই, তাই এই প্যাচে ওই এলাকার নতুন finding নেই। জানা toolchain তথ্যই বহাল (Kotlin 1.4.31, AGP 4.0.1, JDK 11, NDK 21.4.7075529, targetSdk 30 — আপগ্রেড করা হয়নি)।
- **Dart HttpClient DNS divergence — পরের blocker, এই প্যাচে নেই।** #47-তে ping request-গুলো (`https://api.<hash>.com/vchat/ping`, `_pingDio`, interceptor ছাড়া) Dart-এ `SocketException: Failed host lookup` দেয়, অথচ native getaddrinfo একই host resolve করে। লগইন gate ঠিক হলে এটাই পরের ধাপের audit — এই প্যাচে ওই পথে কিছু করা হয়নি।
- **toast-এর টেক্সট read-back gap (#47-তে ধরা) — এই প্যাচে নেই।** #47-তে ৩টা Toast.show লাইনই `text-unavailable`, আর কোনো runtime Toast.setText/makeText লাইন আসেনি যদিও হুক installed-OK — Machat 2.4.3 এই toast অন্যভাবে বানাতে পারে। PROCEED-COLLAPSE লাইনই toast-এর প্রমাণ হিসেবে যথেষ্ট, তাই এটা low priority।
- **real cloned GMS-এর PackageInfo-তে আসল Google signature থাকে কিনা — যাচাই হয়নি, এই ফিক্সে প্রাসঙ্গিক নয়।** Worker A §2.4-র প্রশ্ন (GET_SIGNATURES/GET_SIGNING_CERTIFICATES flag-এ virtual PackageInfo-তে আসল signature আসে কিনা) কোড থেকে pin করা যায়নি; ফিক্স হুক original method-কে ডাকেই না, তাই gate-এর signature-চেক আর চলেই না।
- **vcam provider UID-চেক ফিক্স এখনো নেই।** Patch 71-র scope নয়; আলাদা প্যাচের প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; Mako splash পেরিয়ে লগইন স্ক্রিনে যায়, কোনো crash নেই; Hook Health-এ `fake.GaidHook` OK (reason-এ gaid=<uuid>) আর `mako.Gate.hooks` OK (\"31/31 intercepts installed\"); fresh install / clear data-র পর প্রথম লগইন attempt-এর পরপরই নেওয়া এক্সপোর্টে login request-এ **কোনো PROCEED-COLLAPSE নেই** (toast নেই), আর `[MAKO-BASE]` লাইনগুলো success signature মেলায় (ADID → UID-AWAIT → UID-RET → GET-* → ENCRYPT-CALL → BASEURL-CALLSITE → BASEURL-SET → BASEURL-CALL → BASEURL `https://api.matchu.app/mako/` → NEXT → REQ baseUrl=<URL>, CATCH ×0)।

## Patch 70-এ নেই (2026-12-05)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako splash পেরিয়ে খোলা (crash ছাড়া) + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** ৩টা নতুন entry-only মার্কার (UID-RET ×২, NEXT ×১) — asm-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **platformUid hang না throw — এই প্যাচ আলাদা করতে পারে না।** GET-UID ফায়ার করে UID-RET না ফায়ার করলে দুটো ব্যাখ্যাই খোলা থাকে (GAID fetch hang করছে, বা AdvertisingId::id throw করছে / তার Future AwaitStub-এ error হচ্ছে)। আলাদা করতে হলে পরের ধাপে AwaitStub (0x718490) বা AdvertisingId::id (0x718484)-কে মাপতে হবে — এই প্যাচে সেই হুক নেই, ইচ্ছা করেই (এক ধাপে এক প্রশ্ন)।
- **NEXT ফায়ার করেও BASEURL-CALL না এলে baseUrl() call-টা না তার হুক — এই প্যাচ আলাদা করতে পারে না।** NEXT শুধু বলে onRequest next()-এ পৌঁছেছে; BASEURL-CALL-এর অনুপস্থিতি baseUrl() call-এর (0xeb8588) সমস্যা হতে পারে, বা BASEURL-CALL হুকের (0x9e7b50) সমস্যা হতে পারে — দুটো একসঙ্গে আলাদা করা যায় না।
- **নতুন ৩টা হুকের কোনোটাই ফোনে যাচাই হয়নি।** Return site দুটো আর next() call site Blutter asm থেকে নেওয়া — কিন্তু ফোনে UID-RET/NEXT লাইন না এলে (বা crash হলে) ওই হুকই প্রথম সন্দেহভাজন। নতুন হুকগুলো entry-only মার্কার (কোনো register পড়ে না, কোনো decode ডাকে না — P68-র onRequest precedent), তাই P67-ধরনের decode-crash হওয়ার কথা নয় — তবু crash হলে সেটাই প্রথম সন্দেহভাজন, আর তখন GET/ENCRYPT/REQ + BASEURL + ONREQ-ই যথেষ্ট হবে।
- **toast-এর কোনো ফিক্স নেই — শুধু মাপা।** Patch 70 platformUid ফিরেছে কিনা আর onRequest শেষ হয়েছে কিনা মাপে; উত্তর জানা গেলেই ফিক্সের সিদ্ধান্ত হবে, পরের প্যাচে।
- **vcam provider UID-চেক ফিক্স এখনো নেই।** Patch 70-র scope নয়; আলাদা প্যাচের প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; Mako splash পেরিয়ে লগইন স্ক্রিনে যায়, কোনো crash নেই; Live Trace-এ `[MAKO-GATE] 25/25 hooks installed`; fresh install / clear data-র পর প্রথম লগইন attempt-এর toast-এর পরপরই নেওয়া এক্সপোর্টে PROCEED-COLLAPSE-র কাছে `[MAKO-BASE] GET platformUid called` → `[MAKO-BASE] UID-RET platformUid returned (0x718438)` বা `(0x71851c)` + `[MAKO-BASE] NEXT onRequest proceeded` + `[MAKO-BASE] REQ baseUrl=... path=user/check_email` + `[MAKO-BASE] BASEURL ...` / `[MAKO-BASE] ONREQ called`, Hook Health-এ `mako.Gate.hooks` OK (\"25/25 intercepts installed\")।

## Patch 69-এ নেই (2026-12-05)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako splash পেরিয়ে খোলা (crash ছাড়া) + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** ৭টা নতুন entry-only মার্কার + REQ অফসেট-সংশোধন (0x48/0x5c) — asm-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **onRequest ঠিক কোথায় থামে, তা এখনো অজানা — এই প্যাচ শুধু মাপার যন্ত্র বসায়।** Branch analysis বলছে exception ছাড়া 0xeb8588 এড়ানো যায় না (encrypt Await 0xeb857c, `int::parse` 0xeb855c, বা getter/apiHeaders await-গুলোই সন্দেহভাজন) — কিন্তু কোনটা আসল, তা শুধু ফোনের এক্সপোর্টের FIRST-request মার্কার sequence-ই বলবে। মার্কার sequence না এলে (বা সব মার্কার এসেও BASEURL-CALL না এলে) পরের ধাপ হবে ওই জায়গার await/exception-কে আরও সূক্ষ্মভাবে মাপা — কোড-পড়া দিয়ে আর এগোনো যাবে না।
- **REQ decode ফোনে যাচাই বাকি।** অফসেট-সংশোধন asm-যুক্তি দিয়ে প্রমাণিত (`uri` getter + ctor store এই ধাপে নিজে পড়ে মিলিয়েছি; tagged-pointer convention ফাইলের নিজের প্রমাণিত ApiException/Response অফসেটের সঙ্গে মেলে) — কিন্তু ফোনের এক্সপোর্টে REQ এখনো `(undecoded)` থাকলে ধরে নিতে হবে decode-এ আরও কিছু ভুল আছে; তখন অফসেট-সংশোধন যথেষ্ট নয়, আর অনুমান করে আরেকটা অফসেট বসানো হবে না।
- **getter মার্কার sequence শুধু FIRST request-এ diagnostic — এটা সীমা, বাগ নয়।** Lazy-init caching-এর কারণে fresh install / clear data ছাড়া লগইন করলে getter-গুলো cache থেকে skip হবে — মার্কার না থাকা মানেই থামা নয়। এই সীমা CHANGES_BN.md-র সিদ্ধান্ত-তালিকা, LiveTrace HEADER আর কোড-কমেন্ট — তিন জায়গাতেই লেখা আছে।
- **নতুন ৭টা হুকের কোনোটাই ফোনে যাচাই হয়নি।** entry ঠিকানা `// ** addr:` লাইন থেকে নেওয়া আর onRequest-এর `bl` target-এর সঙ্গে মিলানো — কিন্তু ফোনে GET/ENCRYPT লাইন না এলে (বা crash হলে) ওই হুকই প্রথম সন্দেহভাজন। নতুন হুকগুলো entry-only মার্কার (কোনো register পড়ে না, কোনো decode ডাকে না — P68-র onRequest precedent), তাই P67-ধরনের decode-crash হওয়ার কথা নয় — তবু crash হলে সেটাই প্রথম সন্দেহভাজন, আর তখন REQ + BASEURL + ONREQ-ই যথেষ্ট হবে।
- **toast-এর কোনো ফিক্স নেই — শুধু মাপা।** Patch 69 onRequest কোথায় থামছে তা মাপে আর REQ decode সারায়; থামার জায়গা জানা গেলেই ফিক্সের সিদ্ধান্ত হবে, পরের প্যাচে।
- **vcam provider UID-চেক ফিক্স এখনো নেই।** Patch 69-র scope নয়; আলাদা প্যাচের প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; Mako splash পেরিয়ে লগইন স্ক্রিনে যায়, কোনো crash নেই; Live Trace-এ `[MAKO-GATE] 22/22 hooks installed`; fresh install / clear data-র পর প্রথম লগইন attempt-এর toast-এর পরপরই নেওয়া এক্সপোর্টে PROCEED-COLLAPSE-র কাছে `[MAKO-BASE] GET ... called` লাইনগুলো (কোনটা পর্যন্ত এল) + `[MAKO-BASE] REQ baseUrl=... path=user/check_email` (decode করা) + `[MAKO-BASE] BASEURL ...` / `[MAKO-BASE] ONREQ called`, Hook Health-এ `mako.Gate.hooks` OK ("22/22 intercepts installed")।

## Patch 68-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako splash পেরিয়ে খোলা (crash ছাড়া) + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** mincore hardening + null/Smi guard + onRequest marker-only — কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **ONREQ-র baseUrl/path এখন এক্সপোর্ট থেকে জানা যাবে না — ইচ্ছা করেই বাদ।** onRequest decode বাদ দেওয়ায় interceptor entry-তে request-এর baseUrl কেমন ছিল, তা আর মাপা হয় না। আবার জানতে হলে যা লাগবে: (১) hook-সময়ে x2-তে ভুল pointer এল কেন, তার root cause খুঁজে বের করা — asm বলছে addressing ঠিক (x2=RequestOptions, cid 3789, baseUrl [x2,#0x47], path [x2,#0x5b]), তবু #44-তে decompressed pointer-টা reserved heap region-এ গিয়েছিল; (২) decode-কে Worker A-র প্যারামিটারের বিরুদ্ধে আবার যাচাই করা — cid পড়ার আগে কোনো field পড়া যাবে না, আর msync-একা-ভরসা চলবে না (mincore লাগবে)। এই দুটো না হলে decode ফেরানো যাবে না — অনুমান করে ফেরানো হয়নি।
- **hook-সময়ে ভুল pointer-এর রহস্য অমীমাংসিত।** mincore hardening crash-টা আটকায় (garbage pointer-এ memcpy-র আগেই false ফেরায়), কিন্তু কেন x2-তে garbage pointer এসেছিল তা বলে না। সম্ভাব্য কারণ (প্রমাণ নেই): hook-সময়ে register-এ এখনো RequestOptions বসেনি, অথবা heapBase (x28) ওই মুহূর্তে stale — দুটোই অনুমান, যাচাই হয়নি।
- **heap-range চেক নেই — বানানো হয়নি, কারণ ব্যবহার করার মতো bound কোডে নেই।** heapBase ছাড়া (x28 থেকে) heap-এর শুরু/শেষ কোথাও নেই; bound অনুমান করে বসালে ভুল bound-এ ভালো pointer-ও বাদ পড়ত। mincore residency-ই একমাত্র range-নিরপেক্ষ যাচাই।
- **mincore ফোনে যাচাই বাকি।** bionic-এ `mincore` `sys/mman.h`-এ declare করা (ইতিমধ্যে include করা আছে) — কিন্তু এই VM-এ কম্পাইল হয়নি, তাই ফোন-রানে প্রথম প্রমাণ হবে: Mako splash পেরিয়ে খোলে কিনা + `[MAKO-BASE]` লাইন আসে কিনা। Mako খুলতে গিয়ে crash হলে বা BASEURL/REQ লাইন না এলে এই hardening-ই প্রথম সন্দেহভাজন।
- **toast-এর কোনো ফিক্স নেই — শুধু মাপা + crash-ফিক্স।** Patch 68 P67-র crash সারায় আর বাকি মাপা শক্ত করে; baseUrl কোথায় খালি হচ্ছে জানা গেলেই ফিক্সের সিদ্ধান্ত হবে, পরের প্যাচে।
- **vcam provider UID-চেক ফিক্স এখনো নেই।** Patch 68-র scope নয়; আলাদা প্যাচের প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; Mako splash পেরিয়ে লগইন স্ক্রিনে যায়, কোনো crash নেই; Live Trace-এ `[MAKO-GATE] 15/15 hooks installed`; toast-এর পরপরই নেওয়া এক্সপোর্টে PROCEED-COLLAPSE-র কাছে `[MAKO-BASE] REQ baseUrl=... path=user/check_email` + `[MAKO-BASE] BASEURL ...` + `[MAKO-BASE] ONREQ called`, Hook Health-এ `mako.Gate.hooks` OK ("15/15 intercepts installed")।

## Patch 67-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** সাতটা নতুন ঠিকানা + অফসেট (0xeb7ebc / 0x9e7b50 / 0x9e7bc0 / 0xa721a4 / 0xa721e8 / 0xa72284 / 0xa727dc; baseUrl @0x47, path @0x5b; cid 3789) Worker A-র দেওয়া, আর এই ধাপে `api.dart` / `domainName_manager.dart` asm ফাইল পড়ে আবার মিলিয়ে নেওয়া — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **toast-এর কোনো ফিক্স নেই — শুধু মাপা।** Patch 67 শুধু baseUrl কোথায় খালি হচ্ছে তা মাপে; কোন জায়গা দোষী জানা গেলেই ফিক্সের সিদ্ধান্ত হবে, পরের প্যাচে।
- **DomainNameManager-এর domain startup-এ সেট হলে এই প্যাচ তা ধরতে পারবে না — by design নয়, timing-সীমা।** হুক বসে libapp.so verify-র ১০ সেকেন্ড পরে; domain তার আগেই সেট হয়ে থাকলে DOMAIN / DOMAIN-OK / SETBACKUP লাইন কখনো আসবে না — এটা "domain সেট হয়নি"-র প্রমাণ নয়। বিচারক REQ + BASEURL + ONREQ।
- **DioException ctor-এর x3 = RequestOptions — Frida script-এ যাচাই হয়নি।** cid-চেক (3789) যাচাই হিসেবে বসানো — register ভুল হলে REQ লাইনে `(requestOptions-cid=<n>)` ছাপবে, ভুল baseUrl নয়। ফোন-রানে REQ লাইনে cid 3789 না দেখা গেলে এই দাবি ভুল।
- **ret-site হুক (0x9e7bc0) ফোনে যাচাই বাকি।** `ret` একটাই 4-byte instruction আর throw-site precedent আছে — তাই বসানো হয়েছে; কিন্তু ফোনে BASEURL লাইন না এলে (বা crash হলে) এই হুকই প্রথম সন্দেহভাজন, আর তখন REQ + ONREQ-ই যথেষ্ট হবে (BASEURL-RET বাদ দেওয়া যাবে)।
- **pusle client মাপা হয়নি — ইচ্ছা করেই।** `Api.proceed` `Api._dio` ব্যবহার করে, pusle client (hardcoded `"https://api.matchu.app/pusle/api/"`) আলাদা Dio, api.dart-এ কখনো আসে না — তাই failing request-এর পথে ওটা নেই। pusle request-এর baseUrl আলাদা করে মাপার দরকার পড়লে সেটা আলাদা প্যাচের কাজ।
- **MITM / TLS interception নেই।** লগইন request-এর ভেতরটা (payload) এখনো অদেখা — কখনো লগ হয় না: query value, header, body, টোকেন, কুকি, পাসওয়ার্ড। শুধু baseUrl + path মাপা হয়।
- **Mako আপডেট হলে libapp.so বদলে যাবে — তখন BuildID/snapshot যাচাই হুক বসাবে না, লগ লাইন লিখে ছেড়ে দেবে।** এটা by design, বাগ নয় — ভুল বিল্ডে ভুল অফসেটে হুক বসানো বিপজ্জনক।
- **vcam provider UID-চেক ফিক্স এখনো নেই।** Patch 67-র scope নয়; আলাদা প্যাচের প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; Mako splash পেরিয়ে লগইন স্ক্রিনে যায়; Live Trace-এ `[MAKO-GATE] 15/15 hooks installed`; toast-এর পরপরই নেওয়া এক্সপোর্টে PROCEED-COLLAPSE-র কাছে `[MAKO-BASE] REQ baseUrl=... path=user/check_email` + `[MAKO-BASE] BASEURL ...` + `[MAKO-BASE] ONREQ ...` লাইন, Hook Health-এ `mako.Gate.hooks` OK ("15/15 intercepts installed")।

## Patch 66-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + ফোনে Mako খুলে লগইন পর্যন্ত যাওয়া + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** Delay-টা (10s sleep + log লাইন) আর P65 ডিকোডিং অপরিবর্তিত — diff দেখিয়েছে শুধু Patch 66-র বদলগুলোই আছে — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **Splash আটকানোর আসল mechanism অপ্রমাণিত — delay-টা bisect হিসেবেও কাজ করে।** Torn-instruction race কোড থেকে ভুল প্রমাণিত; install-timing-ই বাকি সন্দেহভাজন। P66-তেও splash আটকালে install-timing তত্ত্ব ভুল — তখন callback-গুলোই (Dart thread-এ JNI attach + LiveTrace file I/O) সন্দেহভাজন, আর পরের ধাপ হবে আটকানোর সময়/পরে নেওয়া Diagnostics export (Mako লাইন এসেছে কিনা, install লাইন এসেছে কিনা) — কোড-পড়া দিয়ে আর এগোনো যাবে না।
- **Lifecycle-gated install (প্রথম frame / Activity resume-র পর হুক) করা হয়নি।** `BActivityThread`-এ প্রমাণযোগ্য resume-callback জায়গা পাওয়া যায়নি — অনুমান করে বসানো হয়নি।
- **toast-এর কোনো ফিক্স নেই — শুধু মাপা + splash-ফিক্স।** Patch 66 splash-আটকানো সারায় (যদি install-timing-ই কারণ হয়) আর P65-র ArgumentError ডিকোডিং রাখে; কোন argument invalid জানা গেলেই toast-ফিক্সের সিদ্ধান্ত হবে, পরের প্যাচে।
- **launch-এর প্রথম ১০ সেকেন্ডের ভেতরে লগইন চাপলে ওই attempt ধরা পড়বে না।** Hook তখনো বসেনি — splash পেরিয়ে গেলে আবার লগইন চাপতে হবে। এটা delay-র জেনেশুনে নেওয়া trade-off, বাগ নয়।
- **MITM / TLS interception নেই।** লগইন request-এর ভেতরটা (payload) এখনো অদেখা — কখনো লগ হয় না: query value, header, body, টোকেন, কুকি, পাসওয়ার্ড। শুধু exception-এর type + message মাপা হয়।
- **Mako আপডেট হলে libapp.so বদলে যাবে — তখন BuildID/snapshot যাচাই হুক বসাবে না, লগ লাইন লিখে ছেড়ে দেবে।** এটা by design, বাগ নয় — ভুল বিল্ডে ভুল অফসেটে হুক বসানো বিপজ্জনক।
- **vcam provider UID-চেক ফিক্স এখনো নেই।** Patch 66-র scope নয়; আলাদা প্যাচের প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; Mako splash পেরিয়ে লগইন স্ক্রিনে যায়; Live Trace-এ `[MAKO-GATE] libapp.so verified, waiting 10s before installing hooks (Patch 66 startup-delay)` লাইন, ~১০ সেকেন্ড পরে `[MAKO-GATE] 8/8 hooks installed`; toast-এর পরপরই নেওয়া এক্সপোর্টে `[MAKO-GATE] DIO-ERROR` লাইন (`msg=- error=ArgumentError: <message>`) PROCEED-COLLAPSE-র কাছে, Hook Health-এ `mako.Gate.hooks` OK ("8/8 intercepts installed")।

## Patch 65-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** নতুন decoder-গুলো (ArgumentError @24, §(2) classification, null-object ফিক্স, Tls @12, generated cid→name table) টাস্কের analysis রিপোর্ট থেকে নেওয়া — asm/pp.txt/objs.txt নিজে এই ধাপে আবার পড়া হয়নি; diff দেখিয়েছে শুধু Patch 65-র বদলগুলোই আছে — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **toast-এর কোনো ফিক্স নেই — শুধু মাপা।** Patch 65 শুধু ArgumentError message-টা ডিকোড করে; কোন argument invalid জানা গেলেই ফিক্সের সিদ্ধান্ত হবে, পরের প্যাচে।
- **Dynamic class-name route UNPROVEN — করা হয়নি।** Thread → IsolateGroup → class-table chain-এর কোনো numeric offset VM source-এ সংখ্যা হিসেবে নেই (`OFFSET_OF(...)` মাত্র), আর ClassTable layout unstable — তাই static generated table-ই ব্যবহার করা হয়েছে; libapp.so বদলালে table REGENERATE করতে হবে, নইলে নাম ভুল হবে (কোড-কমেন্টে লেখা)।
- **_ClientSocketException message @8 best guess — UNPROVEN।** size 20 / sid 1642 ছাড়া প্রমাণ নেই; ভুল হলে `(message-undecoded)` ছাপবে, ভুল মান নয়।
- **ArgumentError message-এর আসল টেক্সট ফোন-রান ছাড়া অজানা।** কোন argument invalid, তা শুধু toast-এর পরপরই নেওয়া Diagnostics-ই বলবে।
- **MITM / TLS interception নেই।** লগইন request-এর ভেতরটা (payload) এখনো অদেখা — কখনো লগ হয় না: query value, header, body, টোকেন, কুকি, পাসওয়ার্ড। শুধু exception-এর type + message মাপা হয়।
- **Mako আপডেট হলে libapp.so বদলে যাবে — তখন BuildID/snapshot যাচাই হুক বসাবে না, লগ লাইন লিখে ছেড়ে দেবে।** এটা by design, বাগ নয় — ভুল বিল্ডে ভুল অফসেটে হুক বসানো বিপজ্জনক।
- **vcam provider UID-চেক ফিক্স এখনো নেই।** Patch 65-র scope নয়; আলাদা প্যাচের প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; toast-এর পরপরই নেওয়া এক্সপোর্টে Live Trace-এ `[MAKO-GATE] DIO-ERROR` লাইন (`msg=- error=ArgumentError: <message>`) PROCEED-COLLAPSE-র কাছে, collapse-র ঠিক আগের `DIO-CTOR` লাইন, Hook Health-এ `mako.Gate.hooks` OK ("8/8 intercepts installed")।

## Patch 64-এ নেই (2026-12-04)
- **এখানে কম্পাইল করা হয়নি; প্রমাণ শুধু পরের সবুজ extract-triggered GitHub Actions বিল্ড + toast-এর পরপরই নেওয়া fresh Diagnostics এক্সপোর্ট।** নতুন decoder-গুলো (DioException/DioExceptionType/underlying error field layout, cid, অফসেট) টাস্কের analysis রিপোর্ট থেকে নেওয়া — asm/pp.txt/objs.txt নিজে এই ধাপে আবার পড়া হয়নি; diff দেখিয়েছে শুধু Patch 64-র বদলগুলোই আছে — কিন্তু এটা কোড-পড়া যাচাই, কম্পাইল-প্রমাণ নয়। Upload-triggered রানের সবুজ বিল্ড প্রমাণ নয় (ওটা পুরোনো কোড বানায়)।
- **toast-এর কোনো ফিক্স নেই — শুধু মাপা।** Patch 64 শুধু আসল exception-টার নাম লগ করে; মোড ১-এর কারণ জানা গেলেই ফিক্সের সিদ্ধান্ত হবে, পরের প্যাচে।
- **কনস্ট্রাক্টরের Dart stack থেকে `DioException.type` ডিকোড করা হয়নি — ইচ্ছা করেই।** named-arg slot-এর ফর্মুলা যাচাই করা যায়নি বলে অনুমান করে ডিকোড করা হয়নি; type শুধু বানানো অবজেক্টের field থেকেই পড়া হয় (0x65a2e0 হুকে)।
- **Raw HandshakeException কনস্ট্রাক্টর দিয়ে যায় না — coverage gap।** adapter-এর fetch যদি HandshakeException সরাসরি rethrow করে, DIO-CTOR লাইন আসবে না; তখন DIO-ERROR-ই (0x65a2e0) একমাত্র সাক্ষী। fetch→assureDioException লিংক এই Blutter output-এ যাচাই করা যায়নি।
- **Underlying error-এর message @8 ছাড়া আর কোনো field-অর্ডার প্রমাণিত নয়।** SocketException-এর message @8 objs.txt-র const instance দিয়ে প্রমাণিত; HandshakeException/TlsException/CertificateException/OSError-এর message @8 SDK field-order অনুযায়ী, String-cid চেক দিয়ে প্রতিরক্ষামূলকভাবে ডিকোড করা — ভুল হলে `(message-undecoded)` লেখা হবে, ভুল মান নয়।
- **DIO-CTOR লাইন একা প্রমাণ নয়।** এটা অ্যাপের যেকোনো DioException বানালেই ফায়ার করে (শুধু লগইন নয়) — collapse-র ঠিক আগের DIO-CTOR-ই প্রাসঙ্গিক; অন্য সময়ের DIO-CTOR লাইন লগইনের সঙ্গে মেলানো যাবে না।
- **MITM / TLS interception নেই।** লগইন request-এর ভেতরটা (payload) এখনো অদেখা — কখনো লগ হয় না: query value, header, body, টোকেন, কুকি, পাসওয়ার্ড। শুধু exception-এর type + message মাপা হয়।
- **Mako আপডেট হলে libapp.so বদলে যাবে — তখন BuildID/snapshot যাচাই হুক বসাবে না, লগ লাইন লিখে ছেড়ে দেবে।** এটা by design, বাগ নয় — ভুল বিল্ডে ভুল অফসেটে হুক বসানো বিপজ্জনক।
- **vcam provider UID-চেক ফিক্স এখনো নেই।** Patch 64-র scope নয়; আলাদা প্যাচের প্রার্থী (ব্যবহারকারীর সিদ্ধান্ত অনুযায়ী)।
- **xCam / C Lab — HALTED, কখনো নয়।**
- **ফোন-টেস্টে যাচাই বাকি** — বিল্ড সবুজ; toast-এর পরপরই নেওয়া এক্সপোর্টে Live Trace-এ `[MAKO-GATE] DIO-ERROR` লাইন (type + underlying error) PROCEED-COLLAPSE-র কাছে, collapse-র ঠিক আগের `DIO-CTOR` লাইন, Hook Health-এ `mako.Gate.hooks` OK ("8/8 intercepts installed")।
