# Patch 165 — Compatibility Audit Fix Note

ভিত্তি: Clonelab-main__29.zip + CloneLab-diagnostics__7.txt (Patch136 header,
কিন্তু .patch137-absent sink ইতিমধ্যে আছে; source আরও নতুন, Patch152/163/164
comment পর্যন্ত)। শুধু Confirmed Bug + নিরাপদ compatibility fix করা হয়েছে।
Blackbox ENOENT, host/other-app private prefs isolation, descriptor-strict
Stub resolution, symlink-escape sink — অপরিবর্তিত।

**Compile বা phone test করা হয়নি** (এই environment-এ JDK/Android SDK/NDK নেই)।
GitHub Actions compile green + ফোনে Diagnostics export-ই প্রথম প্রমাণ।
যে test চালানো হয়নি তা PASS বলা হয়নি।

## মূল সিদ্ধান্ত

- `Patch126.BlackboxScope.blocked.c1000…c7000` আলাদা API নয়: একই counter-এর
  threshold marker (1/10/50/100/500/প্রতি 1000, Patch126Marker)। Diagnostics-এ
  path/caller/errno নেই, তাই কোন path probe হয়েছিল তা export থেকে বলা যায় না।
- তবু count-টা inflated ছিল: alias-root marker host-code exemption check-এর
  আগেই fired হতো, আর guest alias block দুই detail key-তে double-count হতো।
  এখন একবার, exemption-এর পরে, আসল reason সহ mark হয়।
- Blackbox path আসল ফোনে নেই ⇒ ENOENT-ই সঠিক, রাখা হয়েছে। কিন্তু sink নিজে
  guest data dir-এর direct child ছিল বলে create/write করে sink বানিয়ে ফেলা
  যেত; diagnostics-এ sunk `/proc/<pid>/status` access আর `/proc/self/statm`
  fopen OK দেখাচ্ছে, অর্থাৎ sink তৈরি হয়ে গিয়েছিল এবং তারপর সব blocked
  path exists()==true হয়ে যায়। Fix: sink এখন never-created parent-এর child
  (`.patch137-absent/absent`, stat/open/open(O_CREAT)/mkdir সব ENOENT, local
  fs simulation-এ যাচাই), clone start-এ stale sink tree মুছে ফেলা হয়, এবং
  Java Os + native wrapper দুই layer-এই creating/mutating op sink-এ গেলে
  ENOENT দিয়ে refuse করে, sink ছোঁয় না।
- `/proc/sys`: কোনো redirect-ই ছিল না, সব key ENOENT। Diagnostics-এ প্রমাণিত
  reader: `/proc/sys/vm/max_map_count` (Chromium/V8/Dart memory sizing)।
  এখন known key: `vm/max_map_count=65530` (Linux/Android default, identity
  নয়), `kernel/osrelease`=profile kernel (effectiveKernelVersion, /proc/version-এর
  একই token; profile-এ না থাকলে redirect নেই)। অজানা key আগের মতোই ENOENT,
  arbitrary success দেওয়া হয়নি।
- Own-process `/proc/self/{stat,statm,status}` + `/proc/<pid>/{...}`: আসল ফোনে
  owning app পড়তে পারে, ENOENT ভুল ছিল। এখন profile-consistent static file:
  pid=Process.myPid(), uid=fake buid, memory=effectiveTotalRamMB (meminfo-র
  একই total), comm=process name (15 char), stat 52 field। Live variation
  দাবি করা হয়নি।
- `/proc/tty/drivers`, `/sys/qemu_trace`, `/sys/devices/virtual/dmi/id/*`:
  আসল ফোনে নেই ⇒ ENOENT সঠিক, অপরিবর্তিত।

## Mako Gate

Measurement-only (intercept, log-only) — আচরণ বদলানো হয়নি, diagnostics ঠিক
করা হয়েছে:

- HookHealth-এর সব native-recorded row SKIPPED ছিল অথচ GSTOR marker LiveTrace-এ
  fired: কারণ recordHookHealth native thread থেকে fresh FindClass করত, যা boot
  loader-এ app class খুঁজে পায় না। এখন initTrace() Java thread-এ HookHealth
  class+method global ref cache করে।
- BASE-SETBACKUP unsampled ছিল: 500-line trace cap-এর 429 লাইন একাই ভরে
  পরের DIO-ERROR/PROCEED-COLLAPSE অদৃশ্য করে দিয়েছিল। এখন 1/sec sampled।
- Status (diagnostics অনুযায়ী): install SUCCESS; libapp/hooks/startup SUCCESS
  (health row stale ছিল); GSTOR-DIR-OK SUCCESS, GSTOR-CREATE-PATH SUCCESS,
  GSTOR-OPEN-DONE SUCCESS; MAIN-*/SPLASH-BUILD/GSTOR-CREATE-RET UNVERIFIED
  (fire হয়নি, কিন্তু main/runApp চলেছে প্রমাণিত — install-too-late race বনাম
  offset, আলাদা run ছাড়া FAILED বলা যাবে না); DIO-CTOR fired কিন্তু decode
  FAILED (error=none, BASE-REQ not-a-pointer); DIO-ERROR/PROCEED-COLLAPSE
  NOT OBSERVED (cap exhaustion-এর পর দেখা সম্ভবই ছিল না)।

## Binder/AIDL

- StubResolver ঠিক ছিল: fingerprint + wifiscanner served, system_update absent
  ⇒ SKIPPED intentional (unsupported, gap নয়)। শুধু served marker-এর source
  PROFILE→BY_DESIGN (real binder wrap হয়, profile value নয়)।
- getServiceOrThrow missing service-এ null দিত ⇒ এখন ServiceNotFoundException
  (reflection; বানানো না গেলে পুরনো null fallback)।
- getIServiceManager guard কখনো install হয়নি (non-public method, getMethod
  NoSuchMethodException) ⇒ getDeclaredMethod পথ; HookHealth এখন install
  attempt-এর পরে আসল count (6/6) লেখে, আগে থেকে OK নয়।
- BinderInvocationStub.queryLocalInterface যেকোনো descriptor-এ proxy দিত ⇒
  এখন descriptor mismatch-এ null (Android contract); null base binder-এ
  NPE-র বদলে dead-binder আচরণ। Raw transact/dump refusal intentional, রাখা।

## অন্য confirmed fix

- NetworkInterface.getInterfaceAddresses সবসময় empty list দিত অথচ
  getInetAddresses profile IP দিত ⇒ এখন reflection দিয়ে InterfaceAddress
  (IPv4 /24 + broadcast, IPv6 /64), ব্যর্থ হলে empty।
- AppWidget: getAppWidgetIdsForHost null→int[0], getAppWidgetOptions
  null→empty Bundle, getInstalledProvidersForProfile null→empty slice
  (generic fail-closed); emptyValue() এখন Bundle return type-এ empty Bundle।
  Widget unsupported-ই থাকে, শুধু shape ঠিক।
- IStorageManager.mkdirs fake-success (0 ফেরত, কিছু তৈরি নয়) ⇒ এখন
  IOCore-redirected path তৈরি করে, out-of-scope হলে ENOENT, raw host path কখনো নয়।
- Os.readlink/realpath/getcwd result raw blackbox path leak করত ⇒ reverse-rewrite।
- IWindowManager.getCurrentAnimatorScale fail-closed 0.0 (animation freeze) ⇒
  functional delegate (identity value নেই, diagnostics-এ blocked প্রমাণিত)।
- Native own-maps exemption Java-র সঙ্গে align: /proc/self/task/<tid>/maps।

## বদলানো ফাইল (13 + এই note)

Bcore/src/main/cpp/Hook/MakoGateHook.cpp, Hook/NativeIOHook.cpp, IO.cpp, IO.h,
java/.../app/BActivityThread.java, core/IOCore.java,
fake/hook/BinderInvocationStub.java, ClassInvocationStub.java,
Patch126IdentityHook.java, Patch126StubResolver.java,
fake/service/IAppWidgetManagerProxy.java, IStorageManagerProxy.java,
fake/service/libcore/OsStub.java

## যা করা হয়নি (Confirmed কিন্তু device/design ছাড়া ঝুঁকিপূর্ণ)

AlarmManager.set no-op, WakeLock no-op + power getter false, PendingIntent.send
fake-success, component enabled state no-op, ContentObserver/permission listener
কখনো fire নয়, shortcut set/get inconsistency, generic unknown-method empty
(getPendingJob সহ — job-id remap ছাড়া delegate করলে অন্য clone-এর job leak),
native symbol gap (symlink/link/renameat2/statx/utimensat/realpath/chdir),
syscall() blanket EPERM, DIO/BASE decode offset। এগুলো Needs Investigation /
আলাদা patch-এর কাজ, অনুমানে delegate করা হয়নি।

## Test status

- Local: sink ENOENT semantics fs simulation PASS (stat/open/O_CREAT/mkdir/
  createNewFile সব ENOENT, exists false থাকে); /proc stat field count 52 যাচাই;
  বদলানো ফাইলে brace/paren balance original-এর সঙ্গে মিলিয়ে দেখা।
- Compilation: UNVERIFIED (JDK/SDK/NDK নেই)। CI: JDK11 + SDK 28/29/30 +
  NDK 21.4.7075529 + cmake 3.22.1, `./gradlew assembleCloneLab64Debug`।
- Phone/regression (startup, clone launch, WebView, PM, binder, isolation,
  Mako): UNVERIFIED, ফোনে চালাতে হবে। প্রত্যাশিত Diagnostics পরিবর্তন:
  mako.Gate.* health row আসল status, BlackboxScope.blocked count অনেক কম
  (host-exempt আর গোনা হয় না), ProcSys.blocked-এ max_map_count আর নয়,
  ServiceManager guard 6/6।
