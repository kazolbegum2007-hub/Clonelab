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
