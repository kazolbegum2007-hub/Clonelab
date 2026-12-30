# Patch 133 — Patch 132 gate splash-hang fix

## কারণ (Patch 132-তে splash আটকে থাকা)
- `Patch132Gate.checkOrBlock()` `BActivityThread.handleBindApplication`-এ
  **সব bind-এই** চলত — WebView renderer/sandboxed bind, secondary guest
  process, সবকিছুতে। Renderer-এ HookHealth suppressed হলেও FAILED key
  memory-তে record হতো, gate সেটা পড়ে process kill করত।
- CRITICAL তালিকা অতিরিক্ত বড় ছিল: Bluetooth/Locale/Accessibility/
  LauncherApps/ContentService/Clipboard/GAID/Firebase/AppSet/FCM/
  Analytics/camera/sensor ইত্যাদি normal start-এও FAILED হতে পারে।
  একটা FAILED মানেই guest slot process `makeApplication`-এর আগেই kill,
  toast মৃত slot থেকে দেখা যেত না, ProxyActivity splash ঝুলে থাকত,
  retry-তেও একই মৃত্যু।

## Fix
- Gate **শুধু guest main process** block করতে পারবে:
  `processName == packageName`, physical process BAppClient slot
  (`isBlackProcess()`), host package নয়, WebView/Trichrome infra নয়,
  HookHealth suppressed নয়। Host main, `:black` server, renderer/
  sandboxed, guest `:background`/secondary/custom-named process —
  কখনোই kill নয়, শুধু `Patch133.Gate.warning`/`Gate.skipped` marker।
  Secondary guest ইচ্ছা করে block করা হয়নি: kill করলে respawn loop,
  main process-এ একই core hook gate হয়েছে, আর ClassInvocationStub
  identity fail-closed সেখানে real value-র বদলে empty দেয়।
- CRITICAL ছোট করা হয়েছে core identity-তে (18 key): telephony/sub/
  wifi/connectivity/location/package/account/display proxy, OsStub,
  IOCore, native property, fakeSystemProperties, fakeProcIdentityFiles,
  Patch126Identity, ScreenMetrics, BuildFields। বাকি সব FAILED =
  warning marker only।
- Block হলে (শুধু guest main): marker + diary + toast, toast দেখার
  জন্য 2.5s অপেক্ষা, তারপর শুধু ঐ guest process kill।
- Eligibility-তে যেকোনো সন্দেহ (null, unknown process type, host
  lookup error) = block নয়। Gate error fail-closed শুধু eligible
  guest main-এ।

## Audit (ClassInvocationStub/HookManager/IOCore/HookHealth diff)
- Host hang পাওয়া যায়নি, তাই ঐ ফাইলগুলোতে Patch 133-এ বদল নেই:
  HookHealth suppressed path শুধু memory-তে লেখে (file IO কমেছে),
  `failedKeys()` ছোট synchronized snapshot; HookManager-এর
  `failedKeys()` check প্রতি injector-এ ছোট scan, host main-এ
  injector-ই নেই; ClassInvocationStub identity fail-closed empty
  return করে, marker count-gated; IOCore-এর nested try core redirect
  বাঁচায়, audit শুধু failure path-এ।

## NOT_DONE / সীমা
- এই environment-এ JDK নেই — compile/Gradle build চালানো হয়নি।
  Syntax/brace/import scan + eligibility truth-table (mirror) পাস।
- Phone test হয়নি: splash খোলে কিনা, clone main আসে কিনা,
  renderer/WebView, call — সবই phone-এ প্রমাণ বাকি।
- Guest-এর main process custom নামের হলে (processName != packageName)
  gate block করবে না, warning marker দেবে — splash-hang এড়াতে এই
  tradeoff ইচ্ছা করে নেওয়া।
- `fakeSystemProperties`/`fakeProcIdentityFiles` FAILED শুধু throw
  করলেই হয়; ভেতরের per-hook failure HookAudit line-এ থাকে
  (আগের semantics, Patch 133 বদলায়নি)।

## Test steps (phone)
1. Zip repo root-এ unzip করে build/install (keystore zip-এ নেই,
   আগেরটাই থাকবে)।
2. CloneLab খুলুন — splash-এ আটকায় কিনা দেখুন।
3. Clone (Mako) খুলুন — main screen আসে কিনা, WebView অংশ লোড হয় কিনা।
4. Diagnostics export-এ `Patch133.Gate.passed` বা
   `Gate.warning`/`Gate.skipped` marker আছে কিনা দেখুন;
   `Gate.blocked` থাকলে diary line-এ failed core key-র নাম থাকবে।
5. Call test: outgoing/incoming, profile থেকে, camera/mic।
